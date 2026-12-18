package com.teleflip.app.ui

import android.widget.EditText
import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.R
import com.teleflip.app.location.LocationHelper
import com.teleflip.app.media.VoicePlayer
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.DocumentMediaPolicy
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageStatus
import java.util.Locale

/** Live view getters for [FocusedMessageSoftkeys]; the views
 * are re-bound on every conversation render, so they are read
 * through lambdas rather than captured once. */
class FocusedMessageSoftkeyViews(
    val messageAdapter: () -> MessageAdapter?,
    val etComposeInput: () -> EditText?,
)

/** Sibling holders [FocusedMessageSoftkeys] delegates center
 * actions to; read-aloud / voice-playback / paid-media arrive
 * as lambdas so constructing this holder does not force their
 * lazy initialization. */
class FocusedMessageSoftkeyMenus(
    val featureMenus: TelegramFeatureMenus,
    val readAloud: () -> ReadAloudDialogs,
    val voicePlayback: () -> VoicePlaybackFlow,
    val paidMedia: () -> PaidMediaDialogs,
)

/** Host seams [FocusedMessageSoftkeys] needs back into
 * `MainActivity` for the actions that stay there. */
interface FocusedMessageSoftkeyHost {
    fun conversationRightSoftkeyLabel(): String

    fun showMessageOptionsMenu(msg: MessageModel)

    fun handleResendMessage(msg: MessageModel)

    fun handleConversationRightSoftkey()

    fun openMediaViewer(msg: MessageModel)

    fun openDocument(msg: MessageModel)

    fun showPollVoteMenu(msg: MessageModel)

    fun updateActiveCallOverlay()

    fun openSharedStory(msg: MessageModel) = Unit
}

/**
 * Softkeys and center action for the focused conversation
 * message: the left/center/right labels and actions switch on
 * message type and state (failed-outbound retry, voice
 * play/pause/speed, read-aloud stop, invoice pay/receipt, and
 * so on). Extracted verbatim from `MainActivity` (CODE-01
 * slice 39); delegating stubs there keep the call sites
 * unchanged.
 */
class FocusedMessageSoftkeys(
    private val activity: AppCompatActivity,
    private val softkeyManager: () -> SoftkeyManager,
    private val voicePlayer: () -> VoicePlayer,
    private val menus: FocusedMessageSoftkeyMenus,
    private val views: FocusedMessageSoftkeyViews,
    private val host: FocusedMessageSoftkeyHost,
    private val audioCaptureMode: () -> AudioCaptureMode = { AudioCaptureMode.NONE },
) {
    fun updateSoftkeysForFocusedMessage(
        chat: ChatModel,
        msg: MessageModel,
    ) {
        if (audioCaptureMode() != AudioCaptureMode.NONE) return
        val rightLabel = host.conversationRightSoftkeyLabel()
        if (msg.isOutbound && msg.status == MessageStatus.FAILED) {
            softkeyManager().update(
                left = "Options",
                center = "Retry",
                right = rightLabel,
                onLeft = { host.showMessageOptionsMenu(msg) },
                onCenter = { host.handleResendMessage(msg) },
                onRight = { host.handleConversationRightSoftkey() },
            )
            return
        }

        when (msg.mediaType) {
            MediaType.CONTACT -> {
                softkeyManager().update(
                    left = "Options",
                    center = "Contact",
                    right = rightLabel,
                    onLeft = { host.showMessageOptionsMenu(msg) },
                    onCenter = { menus.featureMenus.contact(msg) },
                    onRight = { host.handleConversationRightSoftkey() },
                )
            }
            MediaType.VOICE, MediaType.AUDIO -> {
                val isPlaying = msg.mediaFilePath != null && voicePlayer().isPlayingPath(msg.mediaFilePath)
                val isPaused = msg.mediaFilePath != null && voicePlayer().isPausedPath(msg.mediaFilePath)
                if (isPlaying) {
                    val speedText = String.format(Locale.US, "Speed %.1fx", voicePlayer().currentSpeed)
                    softkeyManager().update(
                        left = speedText,
                        center = "Pause",
                        right = rightLabel,
                        onLeft = {
                            voicePlayer().cyclePlaybackSpeed()
                            views.messageAdapter()?.setPlaybackSpeed(voicePlayer().currentSpeed)
                            updateSoftkeysForFocusedMessage(chat, msg)
                        },
                        onCenter = { menus.voicePlayback().handlePlayVoiceMessage(msg) },
                        onRight = { host.handleConversationRightSoftkey() },
                    )
                } else {
                    softkeyManager().update(
                        left = "Options",
                        center = if (isPaused) "Resume" else "Play",
                        right = rightLabel,
                        onLeft = { host.showMessageOptionsMenu(msg) },
                        onCenter = { menus.voicePlayback().handlePlayVoiceMessage(msg) },
                        onRight = { host.handleConversationRightSoftkey() },
                    )
                }
            }
            MediaType.LOCATION -> {
                softkeyManager().update(
                    left = "Options",
                    center = "Organic Maps",
                    right = rightLabel,
                    onLeft = { host.showMessageOptionsMenu(msg) },
                    onCenter = { LocationHelper.openInOrganicMaps(activity, msg.latitude, msg.longitude) },
                    onRight = { host.handleConversationRightSoftkey() },
                )
            }
            MediaType.PHOTO, MediaType.STICKER -> {
                val isReadingAloud = menus.readAloud().isReadingAloud(msg)
                val isSpoilerHidden =
                    !msg.isViewOnce &&
                        !msg.isExpiredMedia &&
                        msg.mediaType == MediaType.PHOTO &&
                        msg.hasSpoiler &&
                        views.messageAdapter()?.isMediaSpoilerRevealed(msg.id) != true
                softkeyManager().update(
                    left = "Options",
                    center =
                        when {
                            isReadingAloud -> activity.getString(R.string.mcp_tts_stop)
                            msg.isExpiredMedia -> "Compose"
                            msg.isViewOnce -> "View Once"
                            isSpoilerHidden -> "Reveal"
                            else -> "Zoom/View"
                        },
                    right = rightLabel,
                    onLeft = { host.showMessageOptionsMenu(msg) },
                    onCenter = {
                        when {
                            isReadingAloud -> menus.readAloud().stopTts(msg)
                            msg.isExpiredMedia -> views.etComposeInput()?.requestFocus()
                            isSpoilerHidden -> {
                                views.messageAdapter()?.revealMediaSpoiler(msg.id)
                                updateSoftkeysForFocusedMessage(chat, msg)
                            }
                            else -> host.openMediaViewer(msg)
                        }
                    },
                    onRight = { host.handleConversationRightSoftkey() },
                )
            }
            MediaType.VIDEO, MediaType.ANIMATION -> {
                val isReadingAloud = menus.readAloud().isReadingAloud(msg)
                val isSpoilerHidden =
                    !msg.isViewOnce &&
                        !msg.isExpiredMedia &&
                        msg.hasSpoiler &&
                        views.messageAdapter()?.isMediaSpoilerRevealed(msg.id) != true
                softkeyManager().update(
                    left = "Options",
                    center =
                        when {
                            isReadingAloud -> activity.getString(R.string.mcp_tts_stop)
                            msg.isExpiredMedia -> "Compose"
                            msg.isViewOnce -> "View Once"
                            isSpoilerHidden -> "Reveal"
                            else -> "Play"
                        },
                    right = rightLabel,
                    onLeft = { host.showMessageOptionsMenu(msg) },
                    onCenter = {
                        when {
                            isReadingAloud -> menus.readAloud().stopTts(msg)
                            msg.isExpiredMedia -> views.etComposeInput()?.requestFocus()
                            isSpoilerHidden -> {
                                views.messageAdapter()?.revealMediaSpoiler(msg.id)
                                updateSoftkeysForFocusedMessage(chat, msg)
                            }
                            else -> host.openMediaViewer(msg)
                        }
                    },
                    onRight = { host.handleConversationRightSoftkey() },
                )
            }
            MediaType.DOCUMENT -> {
                softkeyManager().update(
                    left = "Options",
                    center =
                        DocumentMediaPolicy.centerLabel(
                            DocumentMediaPolicy.classify(
                                msg.mediaMimeType,
                                msg.mediaFilePath ?: msg.text,
                            ),
                        ),
                    right = rightLabel,
                    onLeft = { host.showMessageOptionsMenu(msg) },
                    onCenter = { host.openDocument(msg) },
                    onRight = { host.handleConversationRightSoftkey() },
                )
            }
            MediaType.POLL -> {
                softkeyManager().update(
                    left = "Options",
                    center = "Vote",
                    right = rightLabel,
                    onLeft = { host.showMessageOptionsMenu(msg) },
                    onCenter = { host.showPollVoteMenu(msg) },
                    onRight = { host.handleConversationRightSoftkey() },
                )
            }
            MediaType.PAID_MEDIA -> {
                if (msg.isPaidMediaLocked) {
                    softkeyManager().update(
                        left = "Options",
                        center = "Refresh",
                        right = rightLabel,
                        onLeft = { host.showMessageOptionsMenu(msg) },
                        onCenter = { menus.paidMedia().handlePaidMediaAction(msg) },
                        onRight = { host.handleConversationRightSoftkey() },
                    )
                } else {
                    softkeyManager().update(
                        left = "Options",
                        center = "View",
                        right = rightLabel,
                        onLeft = { host.showMessageOptionsMenu(msg) },
                        onCenter = { host.openMediaViewer(msg) },
                        onRight = { host.handleConversationRightSoftkey() },
                    )
                }
            }
            MediaType.INVOICE -> {
                val isPaid = msg.invoiceReceiptMessageId != 0L
                softkeyManager().update(
                    left = "Options",
                    center = if (isPaid) "Receipt" else "Pay",
                    right = rightLabel,
                    onLeft = { host.showMessageOptionsMenu(msg) },
                    onCenter = { menus.featureMenus.payments.openInvoice(msg) },
                    onRight = { host.handleConversationRightSoftkey() },
                )
            }
            MediaType.PAYMENT_RECEIPT -> {
                softkeyManager().update(
                    left = "Options",
                    center = "Receipt",
                    right = rightLabel,
                    onLeft = { host.showMessageOptionsMenu(msg) },
                    onCenter = { menus.featureMenus.payments.showReceipt(msg) },
                    onRight = { host.handleConversationRightSoftkey() },
                )
            }
            MediaType.PREMIUM_GIFT_CODE -> {
                softkeyManager().update(
                    left = "Options",
                    center = "Gift Code",
                    right = rightLabel,
                    onLeft = { host.showMessageOptionsMenu(msg) },
                    onCenter = { menus.featureMenus.giftCodes.openFromMessage(msg) },
                    onRight = { host.handleConversationRightSoftkey() },
                )
            }
            else -> {
                if (msg.storyId != 0 && msg.storySenderChatId != 0L) {
                    softkeyManager().update(
                        left = "Options",
                        center = "View Story",
                        right = rightLabel,
                        onLeft = { host.showMessageOptionsMenu(msg) },
                        onCenter = { host.openSharedStory(msg) },
                        onRight = { host.handleConversationRightSoftkey() },
                    )
                } else {
                    val isReadingAloud = menus.readAloud().isReadingAloud(msg)
                    softkeyManager().update(
                        left = "Options",
                        center = if (isReadingAloud) activity.getString(R.string.mcp_tts_stop) else "Compose",
                        right = rightLabel,
                        onLeft = { host.showMessageOptionsMenu(msg) },
                        onCenter = { if (isReadingAloud) menus.readAloud().stopTts(msg) else views.etComposeInput()?.requestFocus() },
                        onRight = { host.handleConversationRightSoftkey() },
                    )
                }
            }
        }
        host.updateActiveCallOverlay()
    }

    fun handleMessageActionClick(msg: MessageModel) {
        if (msg.isExpiredMedia) {
            host.showMessageOptionsMenu(msg)
            return
        }
        if (msg.storyId != 0 && msg.storySenderChatId != 0L) {
            host.openSharedStory(msg)
            return
        }
        handleMediaTypeActionClick(msg)
    }

    private fun handleMediaTypeActionClick(msg: MessageModel) {
        when (msg.mediaType) {
            MediaType.VOICE, MediaType.AUDIO -> menus.voicePlayback().handlePlayVoiceMessage(msg)
            MediaType.DOCUMENT -> host.openDocument(msg)
            MediaType.CONTACT -> menus.featureMenus.contact(msg)
            MediaType.LOCATION -> LocationHelper.openInOrganicMaps(activity, msg.latitude, msg.longitude)
            MediaType.PHOTO, MediaType.VIDEO, MediaType.ANIMATION, MediaType.STICKER -> host.openMediaViewer(msg)
            MediaType.POLL -> host.showPollVoteMenu(msg)
            MediaType.PAID_MEDIA -> menus.paidMedia().handlePaidMediaAction(msg)
            MediaType.INVOICE -> menus.featureMenus.payments.openInvoice(msg)
            MediaType.PAYMENT_RECEIPT -> menus.featureMenus.payments.showReceipt(msg)
            MediaType.PREMIUM_GIFT_CODE -> menus.featureMenus.giftCodes.openFromMessage(msg)
            else -> host.showMessageOptionsMenu(msg)
        }
    }
}
