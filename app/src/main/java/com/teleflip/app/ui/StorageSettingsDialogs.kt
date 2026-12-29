package com.teleflip.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.teleflip.app.R
import com.teleflip.app.model.UiText
import com.teleflip.app.storage.AppDataRoot
import com.teleflip.app.storage.AppDataRootKind
import com.teleflip.app.storage.AppDataUsage
import com.teleflip.app.storage.AppDataUsageFormat
import com.teleflip.app.storage.ChatCacheSizeOptions
import com.teleflip.app.storage.ChatStorageUsage
import com.teleflip.app.storage.KeepMediaDuration
import com.teleflip.app.storage.MediaCacheSizeOptions
import com.teleflip.app.storage.SdPublicDownloads
import com.teleflip.app.storage.StorageLocationType
import com.teleflip.app.storage.StorageManager
import com.teleflip.app.storage.StorageMediaCategory
import com.teleflip.app.storage.StorageUsagePolicy
import com.teleflip.app.storage.StorageUsageSummary
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Storage / media settings dialogs for the Settings screen.
 *
 * CODE-01 slice 1 (standards gap list §5): the first extraction out of
 * `MainActivity` — the storage-location, auto-download, chat-cache-size
 * and keep-media dialogs plus the public-downloads permission request,
 * moved verbatim. The dialogs keep the same behaviour: each option row
 * writes through `StorageManager` / `TelegramManager` and reports back
 * through [notify], and `onChanged` refreshes the Settings labels.
 * `MainActivity` keeps the permission-result handling for
 * [storagePermissionRequestCode] (it toasts the outcome there).
 */
class StorageSettingsDialogs(
    private val activity: AppCompatActivity,
    private val telegramManager: TelegramManager,
    private val notify: (String, Boolean) -> Unit,
    private val storagePermissionRequestCode: Int,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val grantSdDownloads: () -> Unit = { notify(SdPublicDownloads.GRANT_HELP, true) },
) {
    /**
     * Joe-reported 1.0.7 bug (j): the public Downloads folder needs
     * the WRITE_EXTERNAL_STORAGE runtime grant on Android 8.1 Go (Joe's
     * phone). Without it, downloads fall back to the app-private
     * folder, so ask the moment Joe turns automatic saving on. On
     * Android 10+ the File-based public path is scoped-storage blocked
     * anyway, so there is nothing to ask for there.
     */
    fun requestPublicDownloadsPermission() {
        if (StorageManager.getRequestedStorageType(activity) == StorageLocationType.SD_CARD) {
            grantSdDownloads()
            return
        }
        if (Build.VERSION.SDK_INT > Build.VERSION_CODES.P) return
        if (ContextCompat.checkSelfPermission(activity, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED) return
        ActivityCompat.requestPermissions(activity, arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), storagePermissionRequestCode)
    }

    fun showStorageLocationDialog(onChanged: () -> Unit) {
        val dialog =
            OptionsMenuDialog(
                activity,
                "💾 Storage Location (Downloads + Media)",
                listOf(MenuOption(1, UiText.resource(R.string.menu_storage_settings_dialogs_scanning_storage)) {}),
            )
        dialog.show()
        val loadJob =
            activity.lifecycleScope.launch {
                val storageOptions = StorageManager.getStorageOptions(activity, ioDispatcher)
                val currentType =
                    withContext(ioDispatcher) {
                        StorageManager.getRequestedStorageType(activity)
                    }
                if (!dialog.isShowing || activity.isFinishing || activity.isDestroyed) return@launch
                val menuOptions =
                    storageOptions.mapIndexed { idx, opt ->
                        val check = if (opt.type == currentType) "✓ " else ""
                        val status = if (opt.isAvailable) opt.description else "Not Mounted"
                        MenuOption(idx + 1, UiText.resource(R.string.menu_storage_settings_dialogs_option, check, opt.title, status)) {
                            if (!opt.isAvailable) {
                                notify("MicroSD Card is not detected. Please insert an SD card.", true)
                            } else {
                                telegramManager.switchStorageLocation(opt.type) { ok, msg ->
                                    notify(msg, !ok)
                                    onChanged()
                                }
                            }
                        }
                    }
                dialog.updateOptions(
                    menuOptions +
                        MenuOption(menuOptions.size + 1, UiText.resource(R.string.menu_storage_settings_dialogs_grant_sd_downloads_folder)) {
                            grantSdDownloads()
                        },
                )
            }
        dialog.setOnDismissListener { loadJob.cancel() }
    }

    private val autoDownloadDialogs by lazy {
        AutoDownloadSettingsDialogs(
            activity = activity,
            telegramManager = telegramManager,
            notify = notify,
        )
    }

    private val autoSaveDialogs by lazy {
        AutoSaveSettingsDialogs(
            activity = activity,
            telegramManager = telegramManager,
            notify = notify,
            requestPublicDownloadsPermission = { requestPublicDownloadsPermission() },
        )
    }

    private val networkUsageDialogs by lazy {
        NetworkUsageSettingsDialogs(
            activity = activity,
            telegramManager = telegramManager,
            notify = notify,
        )
    }

    fun showAutoDownloadDialog(onChanged: () -> Unit) {
        autoDownloadDialogs.showAutoDownloadDialog(onChanged)
    }

    fun showSaveToDownloadsDialog(onChanged: () -> Unit) {
        autoSaveDialogs.showSaveToDownloadsDialog(onChanged)
    }

    fun showNetworkUsageDialog() {
        networkUsageDialogs.showNetworkUsageDialog()
    }

    fun showChatCacheSizeDialog(onChanged: () -> Unit) {
        AsyncOptionsMenu.show(
            activity = activity,
            config =
                AsyncMenuConfig(
                    title = "💬 Chat Cache Size",
                    loadingLabel = "⏳ Calculating chat cache size...",
                    loadingSubtitle = "Measuring cached chat media...",
                ),
        ) { complete ->
            telegramManager.getChatCacheUsageBytes { used ->
                val current = ChatCacheSizeOptions.optionFor(telegramManager.getChatCacheMaxBytes())
                val menuOptions =
                    ChatCacheSizeOptions.ALL.mapIndexed { idx, opt ->
                        val check = if (opt == current) "✓ " else ""
                        MenuOption(idx + 1, UiText.resource(R.string.menu_storage_settings_dialogs_option_2, check, opt.label)) {
                            telegramManager.setChatCacheMaxBytes(opt.bytes) { freed ->
                                val cleaned = if (freed > 0) " (${freed / BYTES_PER_MB} MB cleaned)" else ""
                                notify("Chat cache size: ${opt.label}$cleaned", false)
                                onChanged()
                            }
                        }
                    }
                complete(
                    AsyncMenuResult.Loaded(
                        options = menuOptions,
                        title = "💬 Chat Cache Size (${ChatCacheSizeOptions.formatBytes(used)} used)",
                    ),
                )
            }
        }
    }

    fun showMediaCacheLimitDialog(onChanged: () -> Unit) {
        val currentOption = MediaCacheSizeOptions.optionFor(StorageManager.getMediaCacheMaxBytes(activity))
        val keepMedia = StorageManager.getKeepMediaDuration(activity)
        val keepMediaShort =
            if (keepMedia == KeepMediaDuration.FOREVER) "Forever" else keepMedia.label
        val menuOptions =
            MediaCacheSizeOptions.ALL.mapIndexed { idx, opt ->
                val check = if (opt == currentOption) "✓ " else ""
                MenuOption(idx + 1, UiText.resource(R.string.menu_storage_settings_cache_option, check, opt.pickerLabel)) {
                    StorageManager.setMediaCacheMaxBytes(activity, opt.bytes)
                    onChanged()
                    telegramManager.pruneMediaCacheByPolicy(
                        maxBytes = opt.bytes,
                        ttlDays = keepMedia.days,
                        immunityDelaySeconds = -1,
                    ) { _, freed ->
                        val cleaned = if (freed > 0L) " (${ChatCacheSizeOptions.formatBytes(freed)} cleaned)" else ""
                        notify("Media Cache Limit: ${opt.label}$cleaned", false)
                        onChanged()
                    }
                }
            }
        val dialog =
            OptionsMenuDialog(
                context = activity,
                title = "Media Cache Limit",
                options = menuOptions,
            ).apply {
                subtitleBanner = "Auto-prune daily • Keep Media: $keepMediaShort"
                secondaryHint = "Offline chat text cache is managed separately"
            }
        var cancelled = false
        dialog.setOnDismissListener { cancelled = true }
        dialog.show()

        telegramManager.getStorageStatistics { summary, _ ->
            if (!isDialogActive(dialog, cancelled) || summary == null) return@getStorageStatistics
            dialog.updateOptions(
                newOptions = menuOptions,
                newTitle = "Media Cache Limit (${ChatCacheSizeOptions.formatBytes(summary.totalBytes)} used)",
                preserveFocus = true,
            )
        }
    }

    fun showKeepMediaDialog(onChanged: () -> Unit) {
        val durations = KeepMediaDuration.values()
        val currentDur = StorageManager.getKeepMediaDuration(activity)
        val menuOptions =
            durations.mapIndexed { idx, dur ->
                val check = if (dur == currentDur) "✓ " else ""
                MenuOption(idx + 1, UiText.resource(R.string.menu_storage_settings_dialogs_option_3, check, dur.label)) {
                    StorageManager.setKeepMediaDuration(activity, dur)
                    if (dur == KeepMediaDuration.FOREVER) {
                        notify("Keep Media: ${dur.label} (0 MB cleaned)", false)
                        onChanged()
                    } else {
                        telegramManager.pruneMediaCacheByPolicy(
                            maxBytes = StorageManager.getMediaCacheMaxBytes(activity),
                            ttlDays = dur.days,
                            immunityDelaySeconds = -1,
                        ) { _, freed ->
                            val mb = freed / BYTES_PER_MB
                            notify("Keep Media: ${dur.label} ($mb MB cleaned)", false)
                            onChanged()
                        }
                    }
                }
            }
        OptionsMenuDialog(activity, "⏳ Keep Media Duration", menuOptions).show()
    }

    fun showStorageUsageDialog(onChanged: () -> Unit) {
        AsyncOptionsMenu.show(
            activity = activity,
            config =
                AsyncMenuConfig(
                    title = "📊 Storage Usage",
                    loadingLabel = "⏳ Loading storage usage...",
                    loadingSubtitle = "Calculating cached media...",
                ),
        ) { complete ->
            telegramManager.getStorageStatistics { summary, error ->
                val result =
                    when {
                        error != null || summary == null ->
                            AsyncMenuResult.Error(error?.takeIf { it.isNotBlank() } ?: "Unable to load storage usage")
                        summary.totalBytes <= 0L && summary.byChat.isEmpty() ->
                            AsyncMenuResult.Empty(
                                message = "✓ No cached media",
                                title = StorageUsagePolicy.formatOverviewTitle(summary.totalBytes),
                                extraOptions = listOf(appDataBreakdownOption(2, onChanged)),
                            )
                        else ->
                            AsyncMenuResult.Loaded(
                                options = buildOverviewOptions(summary, onChanged),
                                title = StorageUsagePolicy.formatOverviewTitle(summary.totalBytes),
                            )
                    }
                complete(result)
            }
        }
    }

    private fun buildOverviewOptions(
        summary: StorageUsageSummary,
        onChanged: () -> Unit,
    ): List<MenuOption> {
        val options = mutableListOf<MenuOption>()
        if (summary.byMediaType.isNotEmpty()) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_storage_settings_dialogs_media_types, summary.byMediaType.size)) {
                    showMediaTypesDialog(summary, onChanged)
                },
            )
        }
        options.add(
            MenuOption(
                options.size + 1,
                UiText.resource(R.string.menu_storage_settings_dialogs_clear_all_cached_media, ChatCacheSizeOptions.formatBytes(summary.totalBytes)),
            ) {
                runScopedCleanup(
                    chatIds = longArrayOf(),
                    mediaCategories = emptyList(),
                    scopeLabel = "all cached media",
                    onChanged = onChanged,
                )
            },
        )
        summary.byChat.forEach { chat ->
            options.add(
                MenuOption(options.size + 1, StorageUsagePolicy.formatChatRow(chat)) {
                    showChatStorageDialog(chat, onChanged)
                },
            )
        }
        options.add(appDataBreakdownOption(options.size + 1, onChanged))
        return options
    }

    /**
     * Joe, Dec 24 2026: Android showed 2.67 GB of TeleFlip user data
     * and this dialog's TDLib-media total could not explain it. The
     * breakdown scans the app's own folders (phone + SD) and names
     * every part; display only, nothing is deleted from here.
     */
    private fun appDataBreakdownOption(
        id: Int,
        onChanged: () -> Unit,
    ): MenuOption =
        MenuOption(id, UiText.resource(R.string.menu_storage_settings_dialogs_app_data_breakdown_all_folders)) {
            showAppDataBreakdownDialog(onChanged)
        }

    private fun showAppDataBreakdownDialog(onChanged: () -> Unit) {
        val dialog =
            OptionsMenuDialog(
                activity,
                "📦 App Data Breakdown",
                listOf(MenuOption(1, UiText.resource(R.string.menu_storage_settings_dialogs_scanning_app_folders)) {}),
                onCancel = { showStorageUsageDialog(onChanged) },
                dismissOnSelect = false,
                centerSoftkeyLabel = "Info",
            )
        var cancelled = false
        dialog.setOnDismissListener { cancelled = true }
        dialog.show()
        activity.lifecycleScope.launch {
            val summary =
                withContext(ioDispatcher) {
                    AppDataUsage.scan(appDataRoots())
                }
            if (!isDialogActive(dialog, cancelled)) return@launch
            val options =
                if (summary.buckets.isEmpty()) {
                    listOf(MenuOption(1, UiText.resource(R.string.menu_storage_settings_dialogs_no_app_data_found)) {})
                } else {
                    summary.buckets.mapIndexed { idx, usage ->
                        MenuOption(idx + 1, AppDataUsageFormat.formatRow(usage)) {
                            notify(usage.bucket.note, false)
                        }
                    }
                }
            dialog.updateOptions(options, newTitle = AppDataUsageFormat.formatTitle(summary))
        }
    }

    private fun appDataRoots(): List<AppDataRoot> {
        val roots = mutableListOf<AppDataRoot>()
        roots.add(AppDataRoot(activity.filesDir, AppDataRootKind.FILES))
        activity.cacheDir?.let { roots.add(AppDataRoot(it, AppDataRootKind.CACHE)) }
        ContextCompat.getExternalFilesDirs(activity, null).forEach { dir ->
            if (dir != null) roots.add(AppDataRoot(dir, AppDataRootKind.EXTERNAL_FILES))
        }
        ContextCompat.getExternalCacheDirs(activity).forEach { dir ->
            if (dir != null) roots.add(AppDataRoot(dir, AppDataRootKind.EXTERNAL_CACHE))
        }
        // Data-dir siblings (app_webview, databases, shared_prefs);
        // files/cache are already roots above and must not recount.
        activity.filesDir.parentFile?.let { dataDir ->
            roots.add(
                AppDataRoot(dataDir, AppDataRootKind.DATA_DIR, excludeTopLevel = setOf("files", "cache")),
            )
        }
        return roots
    }

    private fun showMediaTypesDialog(
        summary: StorageUsageSummary,
        onChanged: () -> Unit,
    ) {
        val menuOptions =
            summary.byMediaType.mapIndexed { idx, usage ->
                MenuOption(idx + 1, StorageUsagePolicy.formatMediaTypeRow(usage)) {
                    runScopedCleanup(
                        chatIds = longArrayOf(),
                        mediaCategories = listOf(usage.category),
                        scopeLabel = usage.category.label.lowercase(),
                        onChanged = onChanged,
                    )
                }
            }
        OptionsMenuDialog(
            context = activity,
            title = StorageUsagePolicy.formatMediaTypesTitle(summary.totalBytes),
            options = menuOptions,
            onCancel = { showStorageUsageDialog(onChanged) },
        ).show()
    }

    private fun showChatStorageDialog(
        chat: ChatStorageUsage,
        onChanged: () -> Unit,
    ) {
        val options = mutableListOf<MenuOption>()
        chat.byMediaType.forEach { usage ->
            options.add(
                MenuOption(options.size + 1, StorageUsagePolicy.formatMediaTypeRow(usage)) {
                    runScopedCleanup(
                        chatIds = longArrayOf(chat.chatId),
                        mediaCategories = listOf(usage.category),
                        scopeLabel = "${usage.category.label} in ${chat.title}",
                        onChanged = onChanged,
                    )
                },
            )
        }
        options.add(
            MenuOption(
                options.size + 1,
                UiText.resource(R.string.menu_storage_settings_dialogs_clear_all_media_in_chat, ChatCacheSizeOptions.formatBytes(chat.sizeBytes)),
            ) {
                runScopedCleanup(
                    chatIds = longArrayOf(chat.chatId),
                    mediaCategories = emptyList(),
                    scopeLabel = chat.title,
                    onChanged = onChanged,
                )
            },
        )
        OptionsMenuDialog(
            context = activity,
            title = StorageUsagePolicy.formatChatTitle(chat),
            options = options,
            onCancel = { showStorageUsageDialog(onChanged) },
        ).show()
    }

    private fun runScopedCleanup(
        chatIds: LongArray,
        mediaCategories: List<StorageMediaCategory>,
        scopeLabel: String,
        onChanged: () -> Unit,
    ) {
        val progressDialog =
            OptionsMenuDialog(
                activity,
                "🧹 Clearing Cache",
                listOf(MenuOption(1, UiText.resource(R.string.menu_storage_settings_dialogs_clearing, scopeLabel)) {}),
            )
        var cancelled = false
        progressDialog.setOnDismissListener { cancelled = true }
        progressDialog.show()

        telegramManager.optimizeStorageCache(chatIds, mediaCategories) { ok, freedBytes, error ->
            val wasCancelled = cancelled
            progressDialog.setOnDismissListener(null)
            if (progressDialog.isShowing) {
                progressDialog.dismiss()
            }
            if (activity.isFinishing || activity.isDestroyed) return@optimizeStorageCache
            if (ok) {
                notify(StorageUsagePolicy.formatFreedMessage(scopeLabel, freedBytes), false)
                onChanged()
            } else {
                notify(error?.takeIf { it.isNotBlank() } ?: "Unable to clear cache", true)
            }
            if (!wasCancelled) {
                showStorageUsageDialog(onChanged)
            }
        }
    }

    private fun isDialogActive(
        dialog: OptionsMenuDialog,
        cancelled: Boolean,
    ): Boolean {
        val activityAlive = !activity.isFinishing && !activity.isDestroyed
        return !cancelled && dialog.isShowing && activityAlive
    }

    companion object {
        private const val BYTES_PER_MB = 1024 * 1024L
    }
}
