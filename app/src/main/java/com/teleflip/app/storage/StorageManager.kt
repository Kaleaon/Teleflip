package com.teleflip.app.storage

import android.content.Context
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Environment
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import com.teleflip.app.model.AccountSlotPolicy
import com.teleflip.app.report.CoroutineFailureHandler
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

enum class StorageLocationType {
    INTERNAL,
    SD_CARD,
}

enum class AutoDownloadMode(val label: String) {
    WIFI_ONLY("Wi-Fi Only"),
    ALWAYS("Always (Cellular & Wi-Fi)"),
    NEVER("Never (Manual Download)"),
}

const val DAYS_IN_MONTH = 30
const val DAYS_IN_WEEK = 7
const val DAYS_IN_3_DAYS = 3

enum class KeepMediaDuration(val days: Int, val label: String) {
    FOREVER(0, "Forever (No Auto-Delete)"),
    MONTH_1(DAYS_IN_MONTH, "1 Month"),
    WEEK_1(DAYS_IN_WEEK, "1 Week"),
    DAYS_3(DAYS_IN_3_DAYS, "3 Days"),
}

data class StorageOption(
    val type: StorageLocationType,
    val title: String,
    val description: String,
    val path: File,
    val freeBytes: Long,
    val totalBytes: Long,
    val isRemovable: Boolean,
    val isAvailable: Boolean,
)

private const val BYTES_PER_KB = 1024L
private const val BYTES_PER_MB = 1024L * 1024L
private const val BYTES_PER_GB = 1024L * 1024L * 1024L

object StorageManager {
    private const val PREFS_NAME = "teleflip_prefs"
    private const val PREF_STORAGE_LOCATION = "pref_storage_location"
    private const val PREF_AUTO_DOWNLOAD = "pref_auto_download_media"
    private const val PREF_KEEP_MEDIA = "pref_keep_media_days"
    private const val PREF_MEDIA_CACHE_MAX_BYTES = "pref_media_cache_max_bytes"
    private const val PREF_SAVE_TO_DOWNLOADS = "pref_save_to_downloads"

    private fun getPrefs(context: Context): SharedPreferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    const val SECONDS_PER_DAY = 86400
    const val DEFAULT_CACHE_TTL_MS = 15_000L
    internal const val NETWORK_TYPE_CACHE_TTL_MS = 2_000L

    private data class SdCardCache(
        val directory: File?,
        val isAvailable: Boolean,
        val timestamp: Long,
    )

    private data class CachedFilesDir(
        val baseDirPath: String,
        val telegramDir: File,
    )

    @Volatile
    private var sdCardCache: SdCardCache? = null

    @Volatile
    private var cachedAutoDownloadConfig: AutoDownloadConfig? = null

    @Volatile
    private var cachedAutoSaveGalleryConfig: AutoSaveGalleryConfig? = null

    private val activeNetworkTypeCache = ActiveNetworkTypeCache()

    private val sdRefreshInFlight = AtomicBoolean(false)

    // Bumped by invalidateCache() so a background refresh
    // scheduled before the invalidation cannot publish its
    // stale result over the cleared cache afterwards (the
    // CI #2202 StorageManagerTest flake: a prior refresh
    // landed after setUp and cold populate read its null).
    private val sdCacheGeneration = AtomicInteger(0)

    private val sdRefreshScope =
        CoroutineScope(
            SupervisorJob() + Dispatchers.IO +
                CoroutineFailureHandler.handler("StorageManager"),
        )

    internal var sdRefreshDispatcher: CoroutineDispatcher = Dispatchers.IO

    // A cache entry is only valid for the detector and clock
    // that produced it. Swapping either hook (tests do; prod
    // never does) must drop the entry and generation-block any
    // background refresh scheduled before the swap, or a fresh
    // null published under the old hooks hides the new
    // detector's result until TTL expiry (CI #3274: cold
    // populate read a null a delayed warm refresh had just
    // published under the pre-swap detector and fake clock).
    private fun invalidateSdCardCacheForHookSwap() {
        sdCacheGeneration.incrementAndGet()
        sdCardCache = null
        sdRefreshInFlight.set(false)
    }

    internal var sdCardDetector: (Context) -> File? = ::performSdCardDetection
        set(value) {
            field = value
            invalidateSdCardCacheForHookSwap()
        }

    private val internalFilesDirCache = ConcurrentHashMap<Int, File>()
    private val sdFilesDirCache = ConcurrentHashMap<Int, CachedFilesDir>()

    private val fallbackWarningShown = AtomicBoolean(false)
    private val fallbackCachePruneScheduled = AtomicBoolean(false)

    internal var timeProvider: () -> Long = System::currentTimeMillis
        set(value) {
            field = value
            invalidateSdCardCacheForHookSwap()
        }

    @Synchronized
    fun invalidateCache() {
        FallbackMediaResolver.clearResolvedPathCache()
        sdCacheGeneration.incrementAndGet()
        sdCardCache = null
        cachedAutoDownloadConfig = null
        cachedAutoSaveGalleryConfig = null
        activeNetworkTypeCache.invalidate()
        sdRefreshInFlight.set(false)
        internalFilesDirCache.clear()
        sdFilesDirCache.clear()
        fallbackWarningShown.set(false)
    }

    /**
     * Warms the SD card detection cache asynchronously on [sdRefreshDispatcher],
     * and optionally pre-warms [ProxyStorage], [McpStorage], and active [ChatCacheStore]
     * metadata off the main thread.
     */
    fun warmCacheAsync(
        context: Context,
        warmConfigs: Boolean = true,
        warmChatCacheMaxBytes: (() -> Long)? = null,
    ) {
        val appContext = context.applicationContext ?: context
        scheduleBackgroundSdRefresh(appContext)
        if (warmConfigs) {
            sdRefreshScope.launch(sdRefreshDispatcher) {
                runCatching { ProxyStorage.getProxies(appContext) }
                runCatching { McpStorage.getConfig(appContext) }
                runCatching {
                    warmChatCacheMaxBytes?.invoke()
                        ?: com.teleflip.app.telegram.TelegramManager.getInstanceOrNull()?.getChatCacheMaxBytes()
                }
                runCatching { VideoNoteCachePruner.pruneCache(appContext) }
                runCatching { VoiceRecordingCachePruner.pruneCache(appContext) }
                runCatching { StagedUploadCachePruner.pruneCache(appContext) }
            }
        }
    }

    fun formatStorageSize(bytes: Long): String = formatStorageSizeBytes(bytes)

    suspend fun getStorageOptions(
        context: Context,
        dispatcher: CoroutineDispatcher = Dispatchers.IO,
    ): List<StorageOption> =
        withContext(dispatcher) {
            val options = mutableListOf<StorageOption>()

            // 1. Internal Storage
            val internalDir = context.getExternalFilesDir(null) ?: context.filesDir
            val intFree = internalDir.freeSpace
            val intTotal = internalDir.totalSpace
            options.add(
                StorageOption(
                    type = StorageLocationType.INTERNAL,
                    title = "Internal Storage",
                    description = "${formatStorageSize(intFree)} available of ${formatStorageSize(intTotal)}",
                    path = internalDir,
                    freeBytes = intFree,
                    totalBytes = intTotal,
                    isRemovable = false,
                    isAvailable = true,
                ),
            )

            // 2. MicroSD Card / Removable External Storage
            val sdCardDir = detectSdCardDirectorySyncIfExpired(context)
            if (sdCardDir != null && sdCardDir.exists() && sdCardDir.canWrite()) {
                val sdFree = sdCardDir.freeSpace
                val sdTotal = sdCardDir.totalSpace
                options.add(
                    StorageOption(
                        type = StorageLocationType.SD_CARD,
                        title = "MicroSD Card (Removable)",
                        description = "${formatStorageSize(sdFree)} available of ${formatStorageSize(sdTotal)}",
                        path = sdCardDir,
                        freeBytes = sdFree,
                        totalBytes = sdTotal,
                        isRemovable = true,
                        isAvailable = true,
                    ),
                )
            } else {
                options.add(
                    StorageOption(
                        type = StorageLocationType.SD_CARD,
                        title = "MicroSD Card",
                        description = "Not detected or not mounted",
                        path = File("/storage"),
                        freeBytes = 0L,
                        totalBytes = 0L,
                        isRemovable = true,
                        isAvailable = false,
                    ),
                )
            }

            options
        }

    fun detectSdCardDirectory(
        context: Context,
        forceRefresh: Boolean = false,
    ): File? = getSdCardCacheEntry(context, forceRefresh, allowStaleAsync = true).directory

    private fun detectSdCardDirectorySyncIfExpired(context: Context): File? {
        return getSdCardCacheEntry(context, forceRefresh = false, allowStaleAsync = false).directory
    }

    private fun getSdCardCacheEntry(
        context: Context,
        forceRefresh: Boolean,
        allowStaleAsync: Boolean,
    ): SdCardCache {
        if (!forceRefresh) {
            val cache = sdCardCache
            if (cache != null) {
                val age = timeProvider() - cache.timestamp
                if (age in 0 until DEFAULT_CACHE_TTL_MS) {
                    return cache
                }
                // A negative age means the entry was stamped
                // ahead of the current clock (clock moved
                // backwards, or a refresh landed under a
                // different time source): its freshness is
                // unknowable, so re-detect synchronously
                // instead of serving it as stale -- serving a
                // stale null hid a present card until the
                // background refresh landed (CI #2417 flake).
                if (allowStaleAsync && age >= 0) {
                    scheduleBackgroundSdRefresh(context)
                    return cache
                }
            }
        }
        return refreshSdCardCache(context, forceRefresh)
    }

    private fun scheduleBackgroundSdRefresh(context: Context) {
        if (!sdRefreshInFlight.compareAndSet(false, true)) return
        val appContext = context.applicationContext ?: context
        val generation = sdCacheGeneration.get()
        sdRefreshScope.launch(sdRefreshDispatcher) {
            try {
                refreshSdCardCache(appContext, forceRefresh = true, expectedGeneration = generation)
            } finally {
                sdRefreshInFlight.set(false)
            }
        }
    }

    private fun refreshSdCardCache(
        context: Context,
        forceRefresh: Boolean = false,
        expectedGeneration: Int? = null,
    ): SdCardCache {
        synchronized(this) {
            // A background refresh scheduled before an
            // invalidateCache() must neither run the (possibly
            // swapped) detector nor publish over the cleared
            // cache; the next read re-detects synchronously.
            if (expectedGeneration != null && expectedGeneration != sdCacheGeneration.get()) {
                return sdCardCache ?: SdCardCache(null, false, timeProvider())
            }
            if (!forceRefresh) {
                val cache = sdCardCache
                if (cache != null) {
                    val age = timeProvider() - cache.timestamp
                    if (age in 0 until DEFAULT_CACHE_TTL_MS) {
                        return cache
                    }
                }
            }
            val prevDir = sdCardCache?.directory?.absolutePath
            val dir = sdCardDetector(context)
            val available = dir != null && dir.exists() && dir.canWrite()
            val newCache = SdCardCache(dir, available, timeProvider())
            if (expectedGeneration == null || expectedGeneration == sdCacheGeneration.get()) {
                sdCardCache = newCache
            }
            if (dir?.absolutePath != prevDir) {
                sdFilesDirCache.clear()
            }
            return newCache
        }
    }

    private fun performSdCardDetection(context: Context): File? {
        var resultDir: File? = null
        try {
            val externalDirs = ContextCompat.getExternalFilesDirs(context, null)
            for (i in 1 until externalDirs.size) {
                val dir = externalDirs[i]
                if (dir != null && dir.canWrite() && isMountedRemovable(dir)) {
                    resultDir = dir
                    break
                }
            }
        } catch (_: Throwable) {
        }
        if (resultDir == null) {
            try {
                val storageRoot = File("/storage")
                if (storageRoot.exists() && storageRoot.isDirectory) {
                    val list = storageRoot.listFiles() ?: emptyArray()
                    for (sub in list) {
                        val name = sub.name.lowercase(Locale.ROOT)
                        if (name != "emulated" && name != "self" && name != "knox-emulated") {
                            val appDir = File(sub, "Android/data/${context.packageName}/files")
                            val usable = isMountedRemovable(sub) && (appDir.mkdirs() || appDir.exists())
                            if (usable && appDir.canWrite()) {
                                resultDir = appDir
                                break
                            }
                        }
                    }
                }
            } catch (_: Throwable) {
            }
        }
        return resultDir
    }

    private fun isMountedRemovable(dir: File): Boolean =
        runCatching {
            val mounted = Environment.getExternalStorageState(dir) == Environment.MEDIA_MOUNTED
            val removable = Environment.isExternalStorageRemovable(dir)
            val primary = Environment.getExternalStorageDirectory().canonicalPath
            val distinct = dir.canonicalPath != primary && !dir.canonicalPath.startsWith("$primary/")
            dir.isDirectory && mounted && removable && distinct
        }.getOrDefault(false)

    fun isSdCardAvailable(
        context: Context,
        forceRefresh: Boolean = false,
    ): Boolean =
        getSdCardCacheEntry(context, forceRefresh, allowStaleAsync = true).let {
            it.isAvailable && it.directory?.let { dir -> dir.isDirectory && dir.canWrite() } == true
        }

    /** Stored selection is independent of removable-volume availability. Fresh installs auto-detect. */
    fun getRequestedStorageType(context: Context): StorageLocationType {
        val prefs = getPrefs(context)
        val value = prefs.getString(PREF_STORAGE_LOCATION, null)
        if (value != null) return if (value == "sd_card") StorageLocationType.SD_CARD else StorageLocationType.INTERNAL
        return if (isSdCardAvailable(context)) StorageLocationType.SD_CARD else StorageLocationType.INTERNAL
    }

    fun getSelectedStorageType(context: Context): StorageLocationType =
        if (getRequestedStorageType(context) == StorageLocationType.SD_CARD && isSdCardAvailable(context)) {
            StorageLocationType.SD_CARD
        } else {
            StorageLocationType.INTERNAL
        }

    fun isSelectedSdUnavailable(context: Context): Boolean {
        if (getRequestedStorageType(context) != StorageLocationType.SD_CARD) return false
        val sd = detectSdCardDirectory(context) ?: return true
        if (!sd.isDirectory || !sd.canWrite()) return true
        val media = File(sd, AccountSlotPolicy.filesDirName(AccountSlots.activeSlot(context)))
        return media.exists() && (!media.isDirectory || !media.canWrite())
    }

    // A TDLib client retains its initial filesDirectory even if a card is reinserted.
    // Do not reopen downloads into the old phone path until TDLib is restarted.
    @Volatile
    private var tdMediaDirectory: File? = null

    internal fun rememberTdMediaDirectory(directory: File) {
        tdMediaDirectory = directory
    }

    internal fun isTdMediaStorageBlocked(context: Context): Boolean {
        if (isSelectedSdUnavailable(context)) return true
        if (getRequestedStorageType(context) != StorageLocationType.SD_CARD) return false
        val selected = detectSdCardDirectory(context) ?: return true
        val active = tdMediaDirectory ?: return false
        val expected = File(selected, AccountSlotPolicy.filesDirName(AccountSlots.activeSlot(context)))
        return active.absolutePath != expected.absolutePath
    }

    fun setSelectedStorageType(
        context: Context,
        type: StorageLocationType,
        telegramManager: com.teleflip.app.telegram.TelegramManager? = null,
        onComplete: ((Boolean, String) -> Unit)? = null,
    ): Boolean {
        invalidateCache()
        if (type == StorageLocationType.SD_CARD && !isSdCardAvailable(context)) {
            return false
        }
        val prefs = getPrefs(context)
        val value = if (type == StorageLocationType.SD_CARD) "sd_card" else "internal"
        prefs.edit().putString(PREF_STORAGE_LOCATION, value).apply()
        invalidateCache()
        telegramManager?.switchStorageLocation(type, onComplete ?: { _, _ -> })
        return true
    }

    fun getFilesDirectoryForType(
        context: Context,
        type: StorageLocationType,
    ): File {
        val slot = AccountSlots.activeSlot(context)
        if (type == StorageLocationType.SD_CARD) {
            val sdDir = detectSdCardDirectory(context)
            if (sdDir != null && sdDir.isDirectory && sdDir.canWrite()) {
                val sdBasePath = sdDir.absolutePath
                sdFilesDirCache[slot]?.let { cached ->
                    if (cached.baseDirPath == sdBasePath && cached.telegramDir.isDirectory && cached.telegramDir.canWrite()) return cached.telegramDir
                }
                val telegramDir = ensureTelegramDir(sdDir, slot)
                if (telegramDir.isDirectory && telegramDir.canWrite()) {
                    sdFilesDirCache[slot] = CachedFilesDir(sdBasePath, telegramDir)
                    return telegramDir
                }
                warnSdFallback(context)
            }
        }
        internalFilesDirCache[slot]?.let { return it }
        val baseDir = context.getExternalFilesDir(null) ?: context.filesDir
        val telegramDir = ensureTelegramDir(baseDir, slot)
        internalFilesDirCache[slot] = telegramDir
        return telegramDir
    }

    private fun ensureTelegramDir(
        baseDir: File,
        slot: Int,
    ): File {
        // Multi-account (B12): the active slot's files directory;
        // slot 1 is the original "Telegram", later slots are
        // siblings so TDLib file ids cannot collide across accounts.
        val telegramDir = File(baseDir, AccountSlotPolicy.filesDirName(slot))
        if (!telegramDir.exists()) {
            telegramDir.mkdirs()
        }
        return telegramDir
    }

    fun getFilesDirectory(context: Context): File {
        if (isSelectedSdUnavailable(context)) warnSdFallback(context)
        return getFilesDirectoryForType(context, getSelectedStorageType(context))
    }

    internal fun warnSdFallback(context: Context) {
        if (!fallbackWarningShown.compareAndSet(false, true)) return
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            android.widget.Toast.makeText(
                context.applicationContext ?: context,
                "SD storage unavailable for media. Downloads paused. Insert SD and restart TeleFlip, or change Storage settings.",
                android.widget.Toast.LENGTH_LONG,
            ).show()
        }
    }

    /** Public path only. Never create or migrate to the old app-private download folder. */
    fun getDownloadDirectory(context: Context): File = getDownloadDirectoryForType(context, getRequestedStorageType(context))

    fun getDownloadDirectoryForType(
        context: Context,
        type: StorageLocationType,
    ): File {
        val directory = DownloadDirectory.resolveDownloadDirectory(publicDownloadDirectory(context, type))
        if (directory != null) return directory
        throw java.io.IOException(
            if (type == StorageLocationType.SD_CARD) {
                "SD card Downloads unavailable. Insert the card or grant access to its Download folder in Storage settings."
            } else {
                "Public Downloads unavailable. Grant storage access or free space, then retry."
            },
        )
    }

    /**
     * The SD-card session backup folder for the selected storage
     * (parity A1): public storage only, NO app-private fallback — a
     * backup inside the app's own folder would be erased with the
     * app. Null when the public folder cannot be resolved (SD
     * selected but no card root, public Downloads unavailable); the
     * caller refuses the backup and says why. The folder is not
     * created here; the backup engine creates it on write.
     */
    fun getSessionBackupDirectory(
        context: Context,
        slot: Int = AccountSlotPolicy.PRIMARY_SLOT,
    ): File? {
        val useSdCard = getRequestedStorageType(context) == StorageLocationType.SD_CARD
        val (phonePublic, sdRoot) = publicStorageRoots(context, useSdCard) ?: return null
        return DownloadDirectory.sessionBackupDirectory(useSdCard, phonePublic, sdRoot, slot)
    }

    /**
     * Every folder a session backup may already sit in, for the
     * first-run restore offer: the stored storage choice dies with
     * an erased app, so both the phone and the SD card are checked
     * regardless of the current selection.
     */
    fun getSessionBackupCandidates(
        context: Context,
        slot: Int = AccountSlotPolicy.PRIMARY_SLOT,
    ): List<File> {
        val (phonePublic, sdRoot) = publicStorageRoots(context, needSdRoot = true) ?: return emptyList()
        return DownloadDirectory.sessionBackupCandidates(phonePublic, sdRoot, slot)
    }

    /**
     * The public download folder for the selected storage, or null
     * when it cannot be resolved (no SD volume root, public Downloads
     * unavailable). A write caller refuses this instead of falling back.
     */
    private fun publicDownloadDirectory(
        context: Context,
        type: StorageLocationType,
    ): File? {
        val useSdCard = type == StorageLocationType.SD_CARD
        val (phonePublic, sdRoot) = publicStorageRoots(context, useSdCard) ?: return null
        return DownloadDirectory.publicDownloadDirectory(useSdCard, phonePublic, sdRoot)
    }

    /**
     * The phone's public Downloads folder and, when [needSdRoot],
     * the SD volume root (null when no card is detected); null when
     * public Downloads itself is unavailable. SD detection is only
     * run when a caller actually needs the card root.
     */
    private fun publicStorageRoots(
        context: Context,
        needSdRoot: Boolean,
    ): Pair<File, File?>? {
        return try {
            val phonePublic =
                LegacyPublicStorage.publicDirectory(Environment.DIRECTORY_DOWNLOADS) ?: return null
            val sdRoot =
                if (needSdRoot) {
                    detectSdCardDirectory(context)?.takeIf { it.isDirectory && it.canWrite() }?.let { DownloadDirectory.sdVolumeRootFrom(it) }
                } else {
                    null
                }
            phonePublic to sdRoot
        } catch (_: Throwable) {
            null
        }
    }

    fun getExportDirectory(
        context: Context,
        type: StorageLocationType? = null,
    ): File {
        val targetType = type ?: getRequestedStorageType(context)
        val baseDir =
            if (targetType == StorageLocationType.SD_CARD) {
                detectSdCardDirectory(context)?.takeIf { it.isDirectory && it.canWrite() }
                    ?: throw java.io.IOException("SD card unavailable for export. Insert the card or change Storage settings.")
            } else {
                context.getExternalFilesDir(null) ?: context.filesDir
            }
        val target = File(baseDir, "TeleFlip_Exports")
        if (!target.exists()) {
            target.mkdirs()
        }
        return target
    }

    /**
     * App cache dir: the SD external-cache dir when the selected storage
     * type is SD and one is present, else the internal cacheDir. Never
     * null; the dir is created. Existing cache contents are not moved or deleted on switch.
     */
    fun getCacheDirectory(context: Context): File {
        val internalCacheDir = context.cacheDir ?: File(context.filesDir, "cache")
        val target = resolveSdCacheDirectory(context) ?: internalCacheDir
        if (target == internalCacheDir && getRequestedStorageType(context) == StorageLocationType.SD_CARD) {
            warnSdFallback(context)
            scheduleFallbackCachePrune(internalCacheDir)
        }
        if (!target.exists()) {
            target.mkdirs()
        }
        return target
    }

    /** Only derived, re-creatable cache entries; never recordings, exports, chat DB or user files. */
    private fun scheduleFallbackCachePrune(root: File) {
        if (!fallbackCachePruneScheduled.compareAndSet(false, true)) return
        sdRefreshScope.launch(sdRefreshDispatcher) {
            try {
                pruneFallbackCacheDirectory(root)
            } finally {
                fallbackCachePruneScheduled.set(false)
            }
        }
    }

    internal fun pruneFallbackCacheDirectory(
        root: File,
        nowMs: Long = timeProvider(),
        maxTotalBytes: Long = 64L * BYTES_PER_MB,
    ) = pruneFallbackCacheFiles(root, nowMs, maxTotalBytes)

    /** Named cache subdir (e.g. "voice_recordings", "tts", "vision"), created. */
    fun getCacheSubdirectory(
        context: Context,
        name: String,
    ): File {
        val dir = File(getCacheDirectory(context), name)
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }

    /**
     * Returns existing internal and SD cache root directories for read-only
     * maintenance tasks (such as background cache pruning) without mutating
     * [sdCardCache] or triggering a synchronous SD detection scan.
     */
    internal fun getKnownCacheDirectories(context: Context): List<File> {
        val dirs = LinkedHashMap<String, File>()
        val internal = context.cacheDir ?: File(context.filesDir, "cache")
        dirs[internal.absolutePath] = internal
        try {
            val externalDirs = ContextCompat.getExternalCacheDirs(context)
            for (i in 1 until externalDirs.size) {
                val dir = externalDirs[i]
                if (dir != null && dir.exists() && dir.canWrite()) {
                    dirs.putIfAbsent(dir.absolutePath, dir)
                }
            }
        } catch (ignored: Throwable) {
        }
        val cachedSd = sdCardCache
        if (cachedSd != null && cachedSd.isAvailable && cachedSd.directory != null) {
            val derived = cacheDirForFilesDir(cachedSd.directory)
            if (derived.exists() && derived.canWrite()) {
                dirs.putIfAbsent(derived.absolutePath, derived)
            }
        }
        return dirs.values.toList()
    }

    /**
     * SD cache dir derived from the same selected volume as TDLib media.
     * Null when the storage type is not SD or no SD cache dir resolves.
     */
    private fun resolveSdCacheDirectory(context: Context): File? {
        if (getRequestedStorageType(context) != StorageLocationType.SD_CARD) return null
        val sdFilesDir = detectSdCardDirectory(context)
        if (sdFilesDir != null && sdFilesDir.isDirectory && sdFilesDir.canWrite()) {
            val derived = cacheDirForFilesDir(sdFilesDir)
            if ((derived.mkdirs() || derived.exists()) && derived.canWrite()) {
                return derived
            }
        }
        return null
    }

    /** Preserve existing phone snapshots when SD is selected but its cache cannot be opened. */
    internal fun canWriteChatCache(
        context: Context,
        actualBase: File? = null,
    ): Boolean {
        if (getRequestedStorageType(context) != StorageLocationType.SD_CARD) return true
        val selected = resolveSdCacheDirectory(context) ?: return false
        if (actualBase == null) return true
        return actualBase.absolutePath == selected.absolutePath
    }

    fun getAutoDownloadConfig(context: Context): AutoDownloadConfig {
        cachedAutoDownloadConfig?.let { return it }
        val config = AutoDownloadPolicy.readConfig(getPrefs(context), PREF_AUTO_DOWNLOAD)
        cachedAutoDownloadConfig = config
        return config
    }

    fun getNetworkAutoDownloadPolicy(
        context: Context,
        network: AutoDownloadNetwork,
    ): NetworkAutoDownloadPolicy = getAutoDownloadConfig(context).policyFor(network)

    fun setNetworkAutoDownloadPolicy(
        context: Context,
        network: AutoDownloadNetwork,
        policy: NetworkAutoDownloadPolicy,
    ) {
        AutoDownloadPolicy.writeNetworkPolicy(getPrefs(context), network, policy)
        cachedAutoDownloadConfig = cachedAutoDownloadConfig?.withPolicy(network, policy)
    }

    fun resetAutoDownloadConfig(context: Context): AutoDownloadConfig {
        val defaults = AutoDownloadPolicy.defaultConfig()
        AutoDownloadPolicy.writeConfig(getPrefs(context), defaults)
        cachedAutoDownloadConfig = defaults
        return defaults
    }

    fun shouldAutoDownloadMedia(context: Context): Boolean {
        if (isTdMediaStorageBlocked(context)) return false
        val profile = getActiveNetworkType(context).toProfile() ?: return false
        return getNetworkAutoDownloadPolicy(context, profile).isAnyEnabled()
    }

    fun shouldAutoDownloadMedia(
        context: Context,
        mediaType: AutoDownloadMediaType,
        fileBytes: Long,
    ): Boolean {
        if (isTdMediaStorageBlocked(context)) return false
        val profile = getActiveNetworkType(context).toProfile() ?: return false
        return getNetworkAutoDownloadPolicy(context, profile).shouldAutoDownload(mediaType, fileBytes)
    }

    fun getActiveNetworkType(context: Context): ActiveNetworkType = activeNetworkTypeCache.get(context, timeProvider)

    fun getKeepMediaDuration(context: Context): KeepMediaDuration {
        val prefs = getPrefs(context)
        val days = prefs.getInt(PREF_KEEP_MEDIA, 0)
        return KeepMediaDuration.values().find { it.days == days } ?: KeepMediaDuration.FOREVER
    }

    fun setKeepMediaDuration(
        context: Context,
        duration: KeepMediaDuration,
    ) {
        val prefs = getPrefs(context)
        prefs.edit().putInt(PREF_KEEP_MEDIA, duration.days).apply()
    }

    fun getMediaCacheMaxBytes(context: Context): Long {
        val prefs = getPrefs(context)
        val raw = prefs.getLong(PREF_MEDIA_CACHE_MAX_BYTES, MediaCacheSizeOptions.DEFAULT_MAX_BYTES)
        return MediaCacheSizeOptions.normalizeBytes(raw)
    }

    fun setMediaCacheMaxBytes(
        context: Context,
        maxBytes: Long,
    ) {
        val prefs = getPrefs(context)
        val normalized = MediaCacheSizeOptions.normalizeBytes(maxBytes)
        prefs.edit().putLong(PREF_MEDIA_CACHE_MAX_BYTES, normalized).apply()
    }

    fun isSaveToDownloadsEnabled(context: Context): Boolean = getAutoSaveGalleryConfig(context).isAnyEnabled()

    fun setSaveToDownloadsEnabled(
        context: Context,
        enabled: Boolean,
    ) = setAutoSaveGalleryConfig(context, AutoSaveGalleryPolicy.migrateLegacyEnabled(enabled), markPendingSync = true)

    fun getAutoSaveGalleryConfig(context: Context): AutoSaveGalleryConfig =
        cachedAutoSaveGalleryConfig ?: AutoSaveGalleryPolicy.readConfig(getPrefs(context), PREF_SAVE_TO_DOWNLOADS).also {
            cachedAutoSaveGalleryConfig = it
        }

    fun setAutoSaveGalleryConfig(
        context: Context,
        config: AutoSaveGalleryConfig,
        markPendingSync: Boolean = true,
    ) {
        val prefs = getPrefs(context)
        AutoSaveGalleryPolicy.writeConfig(prefs, config, PREF_SAVE_TO_DOWNLOADS)
        AutoSaveGalleryPolicy.setPendingSync(prefs, markPendingSync)
        cachedAutoSaveGalleryConfig = config
    }

    fun updateAutoSaveGalleryConfig(
        context: Context,
        transform: (AutoSaveGalleryConfig) -> AutoSaveGalleryConfig,
    ): AutoSaveGalleryConfig = transform(getAutoSaveGalleryConfig(context)).also { setAutoSaveGalleryConfig(context, it, true) }

    fun hasPendingAutoSaveSync(context: Context): Boolean = AutoSaveGalleryPolicy.hasPendingSync(getPrefs(context))

    fun setPendingAutoSaveSync(
        context: Context,
        pending: Boolean,
    ) = AutoSaveGalleryPolicy.setPendingSync(getPrefs(context), pending)
}

private fun formatStorageSizeBytes(bytes: Long): String {
    return if (bytes >= BYTES_PER_GB) {
        String.format(Locale.US, "%.1f GB", bytes.toDouble() / BYTES_PER_GB.toDouble())
    } else if (bytes >= BYTES_PER_MB) {
        String.format(Locale.US, "%.1f MB", bytes.toDouble() / BYTES_PER_MB.toDouble())
    } else {
        String.format(Locale.US, "%d KB", bytes / BYTES_PER_KB)
    }
}

private fun pruneFallbackCacheFiles(
    root: File,
    nowMs: Long,
    maxTotalBytes: Long,
) {
    val cutoff = nowMs - 120_000L
    val files =
        listOf("image_cache", "tts", "vision", StagedUploadCachePruner.SUBDIR_NAME).flatMap { name ->
            File(root, name).listFiles()?.filter { it.isFile && !java.nio.file.Files.isSymbolicLink(it.toPath()) }.orEmpty()
        }
    var total = files.sumOf { it.length() }
    for (file in files.sortedBy { it.lastModified() }) {
        if (total <= maxTotalBytes) break
        if (StagedUploadCachePruner.isActive(file)) continue
        val bytes = file.length()
        if (file.lastModified() < cutoff && file.delete()) total -= bytes
    }
}

private class ActiveNetworkTypeCache {
    private data class Entry(
        val type: ActiveNetworkType,
        val timestamp: Long,
    )

    @Volatile
    private var cached: Entry? = null

    private val callbackLock = Any()

    @Volatile
    private var registeredCm: ConnectivityManager? = null

    @Volatile
    private var registeredCallback: ConnectivityManager.NetworkCallback? = null

    @Volatile
    private var attemptedCm: ConnectivityManager? = null

    fun get(
        context: Context,
        timeProvider: () -> Long,
    ): ActiveNetworkType {
        val now = timeProvider()
        val entry = cached
        if (entry != null && now - entry.timestamp in 0 until StorageManager.NETWORK_TYPE_CACHE_TTL_MS) {
            return entry.type
        }
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        if (cm != null) {
            ensureCallbackRegistered(cm)
        }
        val resolved = resolveActiveNetworkType(context, cm)
        cached = Entry(resolved, now)
        return resolved
    }

    fun invalidate() {
        cached = null
        synchronized(callbackLock) {
            unregisterCallbackLocked()
            attemptedCm = null
        }
    }

    private fun ensureCallbackRegistered(cm: ConnectivityManager) {
        if (attemptedCm == cm) return
        synchronized(callbackLock) {
            if (attemptedCm == cm) return
            unregisterCallbackLocked()
            attemptedCm = cm
            val callback =
                object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) {
                        cached = null
                    }

                    override fun onLost(network: Network) {
                        cached = null
                    }

                    override fun onCapabilitiesChanged(
                        network: Network,
                        networkCapabilities: NetworkCapabilities,
                    ) {
                        cached = null
                    }
                }
            try {
                cm.registerDefaultNetworkCallback(callback)
                registeredCm = cm
                registeredCallback = callback
            } catch (ignored: Throwable) {
                // Fall back to the short TTL when callback registration fails.
            }
        }
    }

    private fun unregisterCallbackLocked() {
        val callback = registeredCallback
        val cm = registeredCm
        registeredCallback = null
        registeredCm = null
        if (callback != null && cm != null) {
            try {
                cm.unregisterNetworkCallback(callback)
            } catch (ignored: Throwable) {
                // Ignore cleanup failures if already unregistered.
            }
        }
    }

    private fun resolveActiveNetworkType(
        context: Context,
        cm: ConnectivityManager?,
    ): ActiveNetworkType {
        val caps = cm?.activeNetwork?.let { cm.getNetworkCapabilities(it) }
        return if (caps == null || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
            ActiveNetworkType.OFFLINE
        } else if (
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        ) {
            ActiveNetworkType.WIFI
        } else if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) {
            val isRoamingByCaps =
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
                    !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING)
            val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
            if (isRoamingByCaps || tm?.isNetworkRoaming == true) {
                ActiveNetworkType.ROAMING
            } else {
                ActiveNetworkType.MOBILE
            }
        } else {
            ActiveNetworkType.OFFLINE
        }
    }
}
