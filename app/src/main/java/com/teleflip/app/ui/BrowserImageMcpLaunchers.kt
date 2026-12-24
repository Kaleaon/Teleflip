package com.teleflip.app.ui

import android.content.Context
import android.content.Intent
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.teleflip.app.browser.BrowserActivity
import com.teleflip.app.media.ImageBrowserHelper
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MiniAppPolicy
import com.teleflip.app.storage.McpStorage
import com.teleflip.app.storage.StorageManager

/**
 * Launchers for the in-app browser (incl. mini-apps), the SD-card
 * image browser (synthetic viewer models, playlist stepping) and
 * the MCP test dialog. Extracted verbatim from `MainActivity`
 * (CODE-01 slice 54); the stubs there delegate here, and the
 * media-viewer action plus keypad timeout arrive as providers so
 * constructing this holder forces nothing early.
 */
class BrowserImageMcpLaunchers(
    private val activity: AppCompatActivity,
    private val openMediaViewer: (MessageModel, List<MessageModel>, Int) -> Unit,
    private val keypadTimeoutMs: () -> Long,
) {
    fun openBrowser(
        url: String? = null,
        miniApp: Boolean = false,
    ) {
        activity.startActivity(buildBrowserIntent(activity, url, miniApp))
    }

    fun openMiniApp(session: MiniAppPolicy.LaunchSession) {
        activity.startActivity(buildMiniAppIntent(activity, session))
    }

    companion object {
        fun buildBrowserIntent(
            context: Context,
            url: String? = null,
            miniApp: Boolean = false,
        ): Intent {
            val intent = Intent(context, BrowserActivity::class.java)
            if (!url.isNullOrBlank()) intent.putExtra(BrowserActivity.EXTRA_URL, url)
            if (miniApp) intent.putExtra(BrowserActivity.EXTRA_MINI_APP, true)
            intent.putExtra(BrowserActivity.EXTRA_THEME_PALETTE_ID, ThemeApplier.effectivePaletteId(context))
            intent.putExtra(BrowserActivity.EXTRA_FONT_SIZE_OPTION_ID, FontSizeApplier.currentOptionId(context))
            val sdSelected =
                StorageManager.getRequestedStorageType(context) == com.teleflip.app.storage.StorageLocationType.SD_CARD
            intent.putExtra(BrowserActivity.EXTRA_SD_DOWNLOADS_SELECTED, sdSelected)
            runCatching { StorageManager.getDownloadDirectory(context) }.getOrNull()?.let {
                intent.putExtra(BrowserActivity.EXTRA_DOWNLOAD_DIR_PATH, it.absolutePath)
            }
            return intent
        }

        fun buildMiniAppIntent(
            context: Context,
            session: MiniAppPolicy.LaunchSession,
        ): Intent =
            buildBrowserIntent(context, url = session.url, miniApp = true).apply {
                putExtra(BrowserActivity.EXTRA_MINI_APP_CHAT_ID, session.chatId)
                putExtra(BrowserActivity.EXTRA_MINI_APP_BOT_USER_ID, session.botUserId)
                putExtra(BrowserActivity.EXTRA_MINI_APP_LAUNCH_ID, session.launchId)
                putExtra(BrowserActivity.EXTRA_MINI_APP_BUTTON_TEXT, session.buttonText)
                putExtra(BrowserActivity.EXTRA_MINI_APP_SOURCE, session.source.name)
            }
    }

    /**
     * Image browser (phase108 spec §2a/§2b): the dialog lists SD-card
     * pictures; opening one builds a synthetic [MessageModel] so the
     * media viewer can show it — `.gif` maps to ANIMATION so it routes
     * through the animated path, the rest are PHOTO. `mediaFileId = 0`
     * is the guard: the viewer's `!= 0` checks never fire a download
     * request for a gallery file, and Save copies the file to the
     * phone's Pictures folder. The whole sorted list rides along as
     * the viewer's playlist, so `7`/`9` step through it (step 4).
     */
    fun showImageBrowser() {
        ImageBrowserDialog(
            context = activity,
            onOpenImage = { _, entries, position ->
                val playlist = entries.map { galleryMessage(it) }
                openMediaViewer(playlist[position], playlist, position)
            },
        ).show()
    }

    /** Synthetic viewer model for one gallery file (phase108 spec §2b). */
    fun galleryMessage(entry: ImageBrowserHelper.ImageEntry): MessageModel =
        MessageModel(
            id = -1L,
            chatId = 0L,
            senderName = "",
            text = entry.name,
            time = "",
            isOutbound = false,
            mediaType = ImageBrowserHelper.mediaTypeForFile(entry.name),
            mediaFilePath = entry.path,
            mediaFileId = 0,
        )

    fun showMcpTestDialog() {
        val config = McpStorage.getConfig(activity)
        McpTestDialog(activity, activity.lifecycleScope, config) {
            McpSettingsDialog(
                context = activity,
                timeoutMs = keypadTimeoutMs(),
                onOpenSpeechTest = { showMcpTestDialog() },
            ).show()
        }.show()
    }
}
