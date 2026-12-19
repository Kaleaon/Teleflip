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

object StorageManager {
    private const val PREFS_NAME = "teleflip_prefs"
    private const val PREF_STORAGE_LOCATION = "pref_storage_location"
    private const val PREF_AUTO_DOWNLOAD = "pref_auto_download_media"
    private const val PREF_KEEP_MEDIA = "pref_keep_media_days"
    private const val PREF_SAVE_TO_DOWNLOADS = "pref_save_to_downloads"
    private const val PREF_SYNC_CONTACTS = "pref_sync_contacts"

    private fun getPrefs(context: Context): SharedPreferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private const val BYTES_PER_KB = 1024L
    private const val BYTES_PER_MB = 1024L * 1024L
    private const val BYTES_PER_GB = 1024L * 1024L * 1024L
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

    private val activeNetworkTypeCache = ActiveNetworkTypeCache()

    private val sdRefreshInFlight = AtomicBoolean(false)

    private val sdRefreshScope =
        CoroutineScope(
            SupervisorJob() + Dispatchers.IO +
                CoroutineFailureHandler.handler("StorageManager"),
        )

    internal var sdRefreshDispatcher: CoroutineDispatcher = Dispatchers.IO

    internal var sdCardDetector: (Context) -> File? = ::performSdCardDetection

    private val internalFilesDirCache = ConcurrentHashMap<Int, File>()
    private val sdFilesDirCache = ConcurrentHashMap<Int, CachedFilesDir>()

    private val cacheMigrationScheduled = AtomicBoolean(false)

    internal var cacheMigrator: (File, File) -> Int = ::migrateInternalCacheTo

    private val migratedDownloadSources = mutableSetOf<String>()

    internal var timeProvider: () -> Long = System::currentTimeMillis

    @Synchronized
    fun invalidateCache() {
        FallbackMediaResolver.clearResolvedPathCache()
        sdCardCache = null
        cachedAutoDownloadConfig = null
        activeNetworkTypeCache.invalidate()
        sdRefreshInFlight.set(false)
        internalFilesDirCache.clear()
        sdFilesDirCache.clear()
        cacheMigrationScheduled.set(false)
        migratedDownloadSources.clear()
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
            }
        }
    }

    fun formatStorageSize(bytes: Long): String {
        return if (bytes >= BYTES_PER_GB) {
            String.format(Locale.US, "%.1f GB", bytes.toDouble() / BYTES_PER_GB.toDouble())
        } else if (bytes >= BYTES_PER_MB) {
            String.format(Locale.US, "%.1f MB", bytes.toDouble() / BYTES_PER_MB.toDouble())
        } else {
            String.format(Locale.US, "%d KB", bytes / BYTES_PER_KB)
        }
    }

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
                if (allowStaleAsync) {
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
        sdRefreshScope.launch(sdRefreshDispatcher) {
            try {
                refreshSdCardCache(appContext, forceRefresh = true)
            } finally {
                sdRefreshInFlight.set(false)
            }
        }
    }

    private fun refreshSdCardCache(
        context: Context,
        forceRefresh: Boolean = false,
    ): SdCardCache {
        synchronized(this) {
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
            sdCardCache = newCache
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
                if (dir != null && dir.exists() && dir.canWrite()) {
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
                            if ((appDir.mkdirs() || appDir.exists()) && appDir.canWrite()) {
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

    fun isSdCardAvailable(
        context: Context,
        forceRefresh: Boolean = false,
    ): Boolean = getSdCardCacheEntry(context, forceRefresh, allowStaleAsync = true).isAvailable

    fun getSelectedStorageType(context: Context): StorageLocationType {
        val prefs = getPrefs(context)
        val value = prefs.getString(PREF_STORAGE_LOCATION, "sd_card")
        return if (value == "sd_card" && isSdCardAvailable(context)) {
            StorageLocationType.SD_CARD
        } else {
            StorageLocationType.INTERNAL
        }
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
            if (sdDir != null) {
                val sdBasePath = sdDir.absolutePath
                sdFilesDirCache[slot]?.let { cached ->
                    if (cached.baseDirPath == sdBasePath) return cached.telegramDir
                }
                val telegramDir = ensureTelegramDir(sdDir, slot)
                sdFilesDirCache[slot] = CachedFilesDir(sdBasePath, telegramDir)
                return telegramDir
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
        return getFilesDirectoryForType(context, getSelectedStorageType(context))
    }

    /**
     * Joe-reported 1.0.7 bug (j): downloads go to the phone's real
     * public Downloads folder (or the SD card's public Download folder
     * when SD storage is selected), so files survive the app being
     * erased. Falls back to the old app-private folder when the public
     * one cannot be created or written (no storage grant on Android
     * 8.1 Go, card gone, scoped storage on newer Android) — downloads
     * keep working, they just do not survive the app until then. The
     * first call that lands on the public folder moves the legacy
     * folder's contents over once per process, so what Joe already
     * downloaded survives too.
     */
    fun getDownloadDirectory(context: Context): File {
        val legacy = legacyDownloadDirectory(context)
        val resolved = DownloadDirectory.resolveDownloadDirectory(publicDownloadDirectory(context), legacy)
        if (resolved != legacy) {
            migrateLegacyDownloadsOnce(legacy, resolved)
            // Dec 12, 2026: downloads used to land in a
            // TeleFlip_Downloads subfolder inside public Downloads;
            // move those files up into Downloads itself too.
            legacyPublicDownloadDirectory(context)?.let { oldPublic ->
                if (oldPublic != resolved) migrateLegacyDownloadsOnce(oldPublic, resolved)
            }
        }
        return resolved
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
        val useSdCard = getSelectedStorageType(context) == StorageLocationType.SD_CARD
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
     * unavailable). The caller falls back to the legacy folder.
     */
    private fun publicDownloadDirectory(context: Context): File? {
        val useSdCard = getSelectedStorageType(context) == StorageLocationType.SD_CARD
        val (phonePublic, sdRoot) = publicStorageRoots(context, useSdCard) ?: return null
        return DownloadDirectory.publicDownloadDirectory(useSdCard, phonePublic, sdRoot)
    }

    /** The old `TeleFlip_Downloads` subfolder inside public Downloads (migration source only). */
    private fun legacyPublicDownloadDirectory(context: Context): File? {
        val useSdCard = getSelectedStorageType(context) == StorageLocationType.SD_CARD
        val (phonePublic, sdRoot) = publicStorageRoots(context, useSdCard) ?: return null
        return DownloadDirectory.legacyPublicDownloadDirectory(useSdCard, phonePublic, sdRoot)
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
            @Suppress("DEPRECATION")
            val phonePublic =
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS) ?: return null
            val sdRoot =
                if (needSdRoot) {
                    detectSdCardDirectory(context)?.let { DownloadDirectory.sdVolumeRootFrom(it) }
                } else {
                    null
                }
            phonePublic to sdRoot
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * The pre-fix download folder: `TeleFlip_Downloads` under the
     * app-private external files dir (internal storage or the SD card's
     * app dir). Kept as the fallback and as the migration source.
     */
    private fun legacyDownloadDirectory(context: Context): File {
        val currentType = getSelectedStorageType(context)
        val baseDir =
            if (currentType == StorageLocationType.SD_CARD) {
                detectSdCardDirectory(context) ?: context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
            } else {
                context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
            }
        val target = File(baseDir, DOWNLOAD_FOLDER_NAME)
        if (!target.exists()) {
            target.mkdirs()
        }
        return target
    }

    private fun migrateLegacyDownloadsOnce(
        legacyDir: File,
        targetDir: File,
    ) {
        synchronized(this) {
            if (!migratedDownloadSources.add(legacyDir.absolutePath)) return
            try {
                DownloadDirectory.migrateLegacyDownloads(legacyDir, targetDir)
            } catch (ignored: Throwable) {
            }
        }
    }

    fun getExportDirectory(
        context: Context,
        type: StorageLocationType? = null,
    ): File {
        val targetType = type ?: getSelectedStorageType(context)
        val baseDir =
            if (targetType == StorageLocationType.SD_CARD) {
                detectSdCardDirectory(context) ?: context.getExternalFilesDir(null) ?: context.filesDir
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
     * null; the dir is created. The first SD-targeted call migrates the
     * known internal-cache contents over (once per process).
     */
    fun getCacheDirectory(context: Context): File {
        val internalCacheDir = context.cacheDir ?: context.filesDir
        val target = resolveSdCacheDirectory(context) ?: internalCacheDir
        if (!target.exists()) {
            target.mkdirs()
        }
        if (target != internalCacheDir) {
            migrateCacheOnce(internalCacheDir, target)
        }
        return target
    }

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

    private fun migrateCacheOnce(
        internalCacheDir: File,
        target: File,
    ) {
        if (!cacheMigrationScheduled.compareAndSet(false, true)) return
        sdRefreshScope.launch(sdRefreshDispatcher) {
            cacheMigrator(internalCacheDir, target)
        }
    }

    /**
     * Returns existing internal and SD cache root directories for read-only
     * maintenance tasks (such as background cache pruning) without mutating
     * [sdCardCache] or triggering a synchronous SD detection scan.
     */
    internal fun getKnownCacheDirectories(context: Context): List<File> {
        val dirs = LinkedHashMap<String, File>()
        val internal = context.cacheDir ?: context.filesDir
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
     * SD cache dir, first hit wins: a non-primary `getExternalCacheDirs`
     * entry, else the `cache` sibling of the detected SD files dir.
     * Null when the storage type is not SD or no SD cache dir resolves.
     */
    private fun resolveSdCacheDirectory(context: Context): File? {
        if (getSelectedStorageType(context) != StorageLocationType.SD_CARD) return null
        try {
            val dirs = ContextCompat.getExternalCacheDirs(context)
            for (i in 1 until dirs.size) {
                val dir = dirs[i]
                if (dir != null && dir.exists() && dir.canWrite()) {
                    return dir
                }
            }
        } catch (ignored: Throwable) {
        }
        val sdFilesDir = detectSdCardDirectory(context)
        if (sdFilesDir != null) {
            val derived = cacheDirForFilesDir(sdFilesDir)
            if ((derived.mkdirs() || derived.exists()) && derived.canWrite()) {
                return derived
            }
        }
        return null
    }

    fun getAutoDownloadMode(context: Context): AutoDownloadMode {
        val prefs = getPrefs(context)
        val raw = prefs.getString(PREF_AUTO_DOWNLOAD, AutoDownloadMode.WIFI_ONLY.name)
        return try {
            AutoDownloadMode.valueOf(raw ?: AutoDownloadMode.WIFI_ONLY.name)
        } catch (_: Exception) {
            AutoDownloadMode.WIFI_ONLY
        }
    }

    fun setAutoDownloadMode(
        context: Context,
        mode: AutoDownloadMode,
    ) {
        val prefs = getPrefs(context)
        prefs.edit().putString(PREF_AUTO_DOWNLOAD, mode.name).apply()
        val migrated = AutoDownloadPolicy.migrateLegacyMode(mode)
        AutoDownloadPolicy.writeConfig(prefs, migrated)
        cachedAutoDownloadConfig = migrated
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
        val profile = getActiveNetworkType(context).toProfile() ?: return false
        return getNetworkAutoDownloadPolicy(context, profile).isAnyEnabled()
    }

    fun shouldAutoDownloadMedia(
        context: Context,
        mediaType: AutoDownloadMediaType,
        fileBytes: Long,
    ): Boolean {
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

    fun isSaveToDownloadsEnabled(context: Context): Boolean {
        val prefs = getPrefs(context)
        return prefs.getBoolean(PREF_SAVE_TO_DOWNLOADS, false)
    }

    fun setSaveToDownloadsEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        val prefs = getPrefs(context)
        prefs.edit().putBoolean(PREF_SAVE_TO_DOWNLOADS, enabled).apply()
    }

    fun isSyncContactsEnabled(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(PREF_SYNC_CONTACTS, true)
    }

    fun setSyncContactsEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putBoolean(PREF_SYNC_CONTACTS, enabled).apply()
    }

    fun copyMediaFiles(
        fromDir: File,
        toDir: File,
    ): Int {
        if (!fromDir.exists() || !fromDir.isDirectory) return 0
        if (!toDir.exists()) toDir.mkdirs()
        var count = 0
        fromDir.walkTopDown().forEach { file ->
            if (file.isFile) {
                val relPath = file.relativeTo(fromDir).path
                val destFile = File(toDir, relPath)
                destFile.parentFile?.mkdirs()
                if (!destFile.exists() || destFile.length() != file.length()) {
                    file.copyTo(destFile, overwrite = true)
                    count++
                }
            }
        }
        return count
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
