package com.teleflip.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageOptionsTitlePolicy

/**
 * Curated actions for a chat media message opened in [MediaViewerDialog].
 * Non-navigating actions keep the viewer open; navigating/destructive
 * actions dismiss the viewer before acting.
 */
internal class MediaViewerChatActionsHost(
    val startReply: (MessageModel) -> Unit,
    val showForwardDialog: (MessageModel) -> Unit,
    val showReactionPicker: (MessageModel) -> Unit,
    val isCaptionableMedia: (MessageModel) -> Boolean,
    val startEditing: (MessageModel) -> Unit,
    val saveMediaToDevice: (MessageModel) -> Unit,
    val deleteMessage: (MessageModel) -> Unit,
    val copyCaption: (String) -> Unit,
)

internal object MediaViewerActionsMenu {
    fun buttonModeOptionTitle(isButtonMode: Boolean): String = if (isButtonMode) "🎛 Button Mode: On" else "🎛 Button Mode: Off"

    fun buttonModeOption(viewer: MediaViewerDialog?): MenuOption {
        return MenuOption(1, buttonModeOptionTitle(viewer?.isButtonMode == true)) { viewer?.toggleButtonMode?.invoke() }
    }

    fun buildOptions(
        msg: MessageModel,
        dismissViewer: () -> Unit,
        host: MediaViewerChatActionsHost,
        isButtonMode: Boolean = false,
        onToggleButtonMode: (() -> Unit)? = null,
    ): List<MenuOption> {
        val options = mutableListOf<MenuOption>()
        if (onToggleButtonMode != null) {
            options.add(
                MenuOption(options.size + 1, buttonModeOptionTitle(isButtonMode)) {
                    onToggleButtonMode()
                },
            )
        }
        options.add(
            MenuOption(options.size + 1, "↩ Reply") {
                dismissViewer()
                host.startReply(msg)
            },
        )
        options.add(
            MenuOption(options.size + 1, "↪ Forward") {
                host.showForwardDialog(msg)
            },
        )
        options.add(
            MenuOption(options.size + 1, "😊 React with Emoji") {
                host.showReactionPicker(msg)
            },
        )
        val captionText = msg.mediaCaption.ifBlank { msg.text }
        if (captionText.isNotBlank()) {
            options.add(
                MenuOption(options.size + 1, "📋 Copy Caption") {
                    host.copyCaption(captionText)
                },
            )
        }
        if (msg.isOutbound && host.isCaptionableMedia(msg)) {
            options.add(
                MenuOption(options.size + 1, "✏️ Edit Caption") {
                    dismissViewer()
                    host.startEditing(msg)
                },
            )
        }
        options.add(
            MenuOption(options.size + 1, "💾 Save Media to Device") {
                host.saveMediaToDevice(msg)
            },
        )
        options.add(
            MenuOption(options.size + 1, "🗑 Delete Message") {
                dismissViewer()
                host.deleteMessage(msg)
            },
        )
        return options
    }

    fun show(
        context: Context,
        msg: MessageModel,
        dismissViewer: () -> Unit,
        host: MediaViewerChatActionsHost,
        isButtonMode: Boolean = false,
        onToggleButtonMode: (() -> Unit)? = null,
        showOptionsDialog: (String, List<MenuOption>) -> Unit = { title, options ->
            OptionsMenuDialog(context, title, options).show()
        },
    ) {
        val title = MessageOptionsTitlePolicy.title(msg.senderName, msg.text, msg.mediaCaption)
        showOptionsDialog(title, buildOptions(msg, dismissViewer, host, isButtonMode, onToggleButtonMode))
    }

    fun copyToClipboard(
        context: Context,
        captionText: String,
        notify: (String, Boolean) -> Unit,
    ) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Telegram Caption", captionText))
        notify("Copied to clipboard", false)
    }
}
