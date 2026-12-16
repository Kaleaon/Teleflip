package com.teleflip.app.storage

import android.content.Context
import android.util.Log
import com.teleflip.app.model.BoundedCache
import com.teleflip.app.report.CoroutineFailureHandler
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

private fun File.isNonEmptyFile(): Boolean = exists() && isFile && length() > 0

private fun isInsideDirectory(
    file: File,
    dir: File,
): Boolean =
    try {
        file.canonicalPath.startsWith(dir.canonicalPath)
    } catch (_: Exception) {
        file.absolutePath.startsWith(dir.absolutePath)
    }

private fun resolveInActiveDirectory(
    activeTelegramDir: File,
    originalFile: File,
    relativeSubPath: String?,
): String? {
    if (relativeSubPath != null) {
        val activeCandidate = File(activeTelegramDir, relativeSubPath)
        if (activeCandidate.isNonEmptyFile()) {
            return activeCandidate.absolutePath
        }
    } else if (originalFile.exists() && isInsideDirectory(originalFile, activeTelegramDir)) {
        return originalFile.absolutePath
    }
    return null
}

private fun resolveInFallbackDirectories(
    ctx: Context,
    activeTelegramDir: File,
    originalFile: File,
    relativeSubPath: String?,
): String? {
    val fallbackDirs = FallbackMediaResolver.getFallbackTelegramDirectories(ctx, activeTelegramDir)
    for (fallbackDir in fallbackDirs) {
        val fallbackCandidate =
            when {
                relativeSubPath != null -> File(fallbackDir, relativeSubPath)
                originalFile.exists() && isInsideDirectory(originalFile, fallbackDir) -> originalFile
                else -> null
            }
        if (fallbackCandidate != null && fallbackCandidate.isNonEmptyFile()) {
            if (relativeSubPath != null) {
                FallbackMediaResolver.triggerLazyMigration(fallbackCandidate, File(activeTelegramDir, relativeSubPath))
            }
            return fallbackCandidate.absolutePath
        }
    }
    return null
}

/**
 * Thread-safe file transfer locks retained for compatibility with callers/tests.
 */
object FileTransferLocks {
    private const val STRIPE_COUNT = 64

    private val stripes = Array(STRIPE_COUNT) { Any() }

    fun getLock(fileName: String): Any = stripes[(fileName.hashCode() and Int.MAX_VALUE) % STRIPE_COUNT]

    /** No retained per-name state to clear; kept for callers/tests. */
    fun clear() = Unit
}

/**
 * Resolves media file paths using a dual-path fallback strategy.
 * Checks the active storage directory first; if the file is not yet migrated,
 * gracefully falls back to the prior/internal storage directory and lazily migrates the file.
 */
object FallbackMediaResolver {
    private const val TAG = "FallbackMediaResolver"
    private const val TELEGRAM_DIR_NAME = "Telegram"
    private const val RESOLVED_PATH_CACHE_SIZE = 256
    private const val NEGATIVE_CACHE_SIZE = 256
    internal const val NEGATIVE_CACHE_TTL_MS = 5_000L

    private data class MissingPathEntry(
        val fallbackPath: String,
        val timestampMs: Long,
    )

    private data class ResolveOutcome(
        val path: String,
        val exists: Boolean,
    )

    private val resolverScope =
        CoroutineScope(
            SupervisorJob() + Dispatchers.IO +
                CoroutineFailureHandler.handler("FallbackMediaResolver"),
        )

    @Volatile
    var applicationContext: Context? = null

    internal var timeProvider: () -> Long = System::currentTimeMillis

    internal var ioDispatcher: CoroutineDispatcher = Dispatchers.IO

    internal var onResolvePathInvoked: ((String) -> Unit)? = null

    internal var lazyMigrationCopyAction: (File, File) -> Unit = { source, dest ->
        source.copyTo(dest, overwrite = true)
    }

    internal val inFlightMigrations: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /**
     * Bounded positive resolution cache. Cache hits return immediately without
     * calling File.exists(); Coil error listeners evict stale entries via [invalidatePath].
     */
    private val resolvedPathCache = BoundedCache<String, String>(RESOLVED_PATH_CACHE_SIZE)

    /**
     * Bounded short-TTL negative cache so missing paths skip repeated fallback scans.
     * Cleared on [clearResolvedPathCache], [clearNegativeCache], and TDLib download completion.
     */
    private val missingPathCache = BoundedCache<String, MissingPathEntry>(NEGATIVE_CACHE_SIZE)

    fun clearResolvedPathCache() {
        resolvedPathCache.clear()
        missingPathCache.clear()
    }

    fun clearNegativeCache() {
        missingPathCache.clear()
    }

    fun invalidatePath(path: String?) {
        if (path.isNullOrBlank()) return
        resolvedPathCache.remove(path)
        missingPathCache.remove(path)
    }

    /**
     * Resolves the given file path off the main thread on [ioDispatcher] (defaults to [Dispatchers.IO]).
     */
    suspend fun resolvePathAsync(
        context: Context?,
        path: String?,
    ): String? {
        if (path.isNullOrBlank()) return null
        return withContext(ioDispatcher) {
            resolvePath(context, path)
        }
    }

    /**
     * Resolves the given file path to an accessible local file path, checking the active
     * storage directory first and falling back to alternative storage locations if needed.
     */
    fun resolvePath(
        context: Context?,
        path: String?,
    ): String? {
        if (path.isNullOrBlank()) return null
        onResolvePathInvoked?.invoke(path)
        resolvedPathCache[path]?.let { cached ->
            return cached
        }
        missingPathCache[path]?.let { missing ->
            val age = timeProvider() - missing.timestampMs
            if (age in 0 until NEGATIVE_CACHE_TTL_MS) {
                return missing.fallbackPath
            }
            missingPathCache.remove(path)
        }
        val outcome = resolvePathUncached(context, path)
        if (outcome.exists) {
            missingPathCache.remove(path)
            resolvedPathCache[path] = outcome.path
        } else {
            missingPathCache[path] = MissingPathEntry(outcome.path, timeProvider())
        }
        return outcome.path
    }

    private fun resolvePathUncached(
        context: Context?,
        path: String,
    ): ResolveOutcome {
        val ctx = context?.applicationContext ?: applicationContext
        val originalFile = File(path)

        if (ctx == null) {
            val exists = originalFile.exists()
            return ResolveOutcome(if (exists) originalFile.absolutePath else path, exists)
        }

        val activeTelegramDir = StorageManager.getFilesDirectory(ctx)
        val relativeSubPath = extractRelativeTelegramPath(originalFile, ctx)

        // 1. Check active storage directory first (lock-free)
        resolveInActiveDirectory(activeTelegramDir, originalFile, relativeSubPath)?.let {
            return ResolveOutcome(it, exists = true)
        }

        // 2. Check fallback storage directories (lock-free)
        resolveInFallbackDirectories(ctx, activeTelegramDir, originalFile, relativeSubPath)?.let {
            return ResolveOutcome(it, exists = true)
        }

        // 3. Fallback: If original file exists at its literal path anywhere, return it
        if (originalFile.isNonEmptyFile()) {
            return ResolveOutcome(originalFile.absolutePath, exists = true)
        }

        // If target file was constructed, return target path or original path
        val fallbackPath =
            if (relativeSubPath != null) {
                File(activeTelegramDir, relativeSubPath).absolutePath
            } else {
                path
            }
        return ResolveOutcome(fallbackPath, exists = false)
    }

    /**
     * Resolves a File instance using the dual-path fallback strategy.
     */
    fun resolveFile(
        context: Context?,
        file: File?,
    ): File? {
        if (file == null) return null
        val resolved = resolvePath(context, file.absolutePath) ?: return file
        return File(resolved)
    }

    /**
     * Extracts the relative path after the 'Telegram' directory.
     */
    internal fun extractRelativeTelegramPath(
        file: File,
        context: Context,
    ): String? {
        val path = file.absolutePath
        val marker = "/$TELEGRAM_DIR_NAME/"
        val idx = path.indexOf(marker)
        if (idx != -1) {
            return path.substring(idx + marker.length)
        }

        val activeDir = StorageManager.getFilesDirectory(context)
        val relActive = file.relativeToOrNull(activeDir)?.path
        if (relActive != null && !relActive.startsWith("..")) {
            return relActive
        }

        val internalDir = StorageManager.getFilesDirectoryForType(context, StorageLocationType.INTERNAL)
        val relInternal = file.relativeToOrNull(internalDir)?.path
        if (relInternal != null && !relInternal.startsWith("..")) {
            return relInternal
        }

        if (StorageManager.isSdCardAvailable(context)) {
            val sdDir = StorageManager.getFilesDirectoryForType(context, StorageLocationType.SD_CARD)
            val relSd = file.relativeToOrNull(sdDir)?.path
            if (relSd != null && !relSd.startsWith("..")) {
                return relSd
            }
        }

        return null
    }

    /**
     * Retrieves alternative Telegram storage directories to inspect during fallback.
     */
    internal fun getFallbackTelegramDirectories(
        context: Context,
        activeDir: File,
    ): List<File> {
        val candidates = mutableListOf<File>()

        // 1. Internal storage Telegram directory
        val internalDir = StorageManager.getFilesDirectoryForType(context, StorageLocationType.INTERNAL)
        if (internalDir.absolutePath != activeDir.absolutePath) {
            candidates.add(internalDir)
        }

        // 2. SD Card storage Telegram directory (if available)
        if (StorageManager.isSdCardAvailable(context)) {
            val sdDir = StorageManager.getFilesDirectoryForType(context, StorageLocationType.SD_CARD)
            if (sdDir.absolutePath != activeDir.absolutePath) {
                candidates.add(sdDir)
            }
        }

        return candidates
    }

    /**
     * Asynchronously and safely copies a file from source to target storage
     * without blocking readers, deduplicating concurrent writers per target path.
     */
    internal fun triggerLazyMigration(
        sourceFile: File,
        targetFile: File,
    ) {
        if (sourceFile.absolutePath == targetFile.absolutePath) return
        val migrationKey = targetFile.absolutePath
        if (!inFlightMigrations.add(migrationKey)) return
        resolverScope.launch {
            try {
                if (!sourceFile.exists()) return@launch
                if (targetFile.exists() && targetFile.length() == sourceFile.length()) return@launch
                targetFile.parentFile?.mkdirs()
                val uniqueSuffix = "${Thread.currentThread().id}_${System.nanoTime()}"
                val tempTarget = File(targetFile.parentFile, "${targetFile.name}.$uniqueSuffix.tmp")
                try {
                    lazyMigrationCopyAction(sourceFile, tempTarget)
                    if (!tempTarget.renameTo(targetFile)) {
                        tempTarget.delete()
                    }
                } catch (e: Exception) {
                    tempTarget.delete()
                    throw e
                }
            } catch (e: Exception) {
                Log.w(TAG, "Lazy migration failed for ${sourceFile.name}: ${e.message}")
            } finally {
                inFlightMigrations.remove(migrationKey)
            }
        }
    }
}
