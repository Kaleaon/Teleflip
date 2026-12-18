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
    val showChecklistMenu: (MessageModel) -> Unit = {},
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
 * Softkeys for the focused conversation message. OK (center)
 * pulls up the message with its options menu (Joe, Dec 18
 * 2026); the message's primary action — play, view, vote,
 * pay, retry, compose, and so on, switching on type and
 * state — lives on the left softkey so nothing that used to
 * be one OK press away is lost, and the menu itself carries
 * the same primary actions. Extracted from `MainActivity`
 * (CODE-01 slice 39); delegating stubs there keep the call
 * sites unchanged.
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
    /*
     * One softkey row for a focused message: primary action on
     * the left, Options (the message menu) on center/OK, the
     * conversation right softkey unchanged.
     */
    private fun updateFocusedSoftkeys(
        msg: MessageModel,
        rightLabel: String,
        primaryLabel: String,
        primaryAction: () -> Unit,
    ) {
        softkeyManager().update(
            left = primaryLabel,
            center = "Options",
            right = rightLabel,
            onLeft = primaryAction,
            onCenter = { host.showMessageOptionsMenu(msg) },
            onRight = { host.handleConversationRightSoftkey() },
        )
    }

    fun updateSoftkeysForFocusedMessage(
        chat: ChatModel,
        msg: MessageModel,
    ) {
        if (audioCaptureMode() != AudioCaptureMode.NONE) return
        val rightLabel = host.conversationRightSoftkeyLabel()
        if (msg.isOutbound && msg.status == MessageStatus.FAILED) {
            updateFocusedSoftkeys(msg, rightLabel, "Retry") {
                host.handleResendMessage(msg)
            }
            host.updateActiveCallOverlay()
            return
        }

        when (msg.mediaType) {
            MediaType.CONTACT -> {
                updateFocusedSoftkeys(msg, rightLabel, "Contact") {
                    menus.featureMenus.contact(msg)
                }
            }
            MediaType.VOICE, MediaType.AUDIO -> {
                val isPlaying = msg.mediaFilePath != null && voicePlayer().isPlayingPath(msg.mediaFilePath)
                val isPaused = msg.mediaFilePath != null && voicePlayer().isPausedPath(msg.mediaFilePath)
                if (isPlaying) {
                    val speedText = String.format(Locale.US, "Speed %.1fx", voicePlayer().currentSpeed)
                    updateFocusedSoftkeys(msg, rightLabel, speedText) {
                        voicePlayer().cyclePlaybackSpeed()
                        views.messageAdapter()?.setPlaybackSpeed(voicePlayer().currentSpeed)
                        updateSoftkeysForFocusedMessage(chat, msg)
                    }
                } else {
                    updateFocusedSoftkeys(
                        msg,
                        rightLabel,
                        if (isPaused) "Resume" else "Play",
                    ) {
                        menus.voicePlayback().handlePlayVoiceMessage(msg)
                    }
                }
            }
            MediaType.LOCATION -> {
                updateFocusedSoftkeys(msg, rightLabel, "Organic Maps") {
                    LocationHelper.openInOrganicMaps(activity, msg.latitude, msg.longitude)
                }
            }
            MediaType.PHOTO, MediaType.STICKER -> {
                val isReadingAloud = menus.readAloud().isReadingAloud(msg)
                val isSpoilerHidden =
                    !msg.isViewOnce &&
                        !msg.isExpiredMedia &&
                        msg.mediaType == MediaType.PHOTO &&
                        msg.hasSpoiler &&
                        views.messageAdapter()?.isMediaSpoilerRevealed(msg.id) != true
                val primaryLabel =
                    when {
                        isReadingAloud -> activity.getString(R.string.mcp_tts_stop)
                        msg.isExpiredMedia -> "Compose"
                        msg.isViewOnce -> "View Once"
                        isSpoilerHidden -> "Reveal"
                        else -> "Zoom/View"
                    }
                updateFocusedSoftkeys(msg, rightLabel, primaryLabel) {
                    when {
                        isReadingAloud -> menus.readAloud().stopTts(msg)
                        msg.isExpiredMedia -> views.etComposeInput()?.requestFocus()
                        isSpoilerHidden -> {
                            views.messageAdapter()?.revealMediaSpoiler(msg.id)
                            updateSoftkeysForFocusedMessage(chat, msg)
                        }
                        else -> host.openMediaViewer(msg)
                    }
                }
            }
            MediaType.VIDEO, MediaType.ANIMATION -> {
                val isReadingAloud = menus.readAloud().isReadingAloud(msg)
                val isSpoilerHidden =
                    !msg.isViewOnce &&
                        !msg.isExpiredMedia &&
                        msg.hasSpoiler &&
                        views.messageAdapter()?.isMediaSpoilerRevealed(msg.id) != true
                val primaryLabel =
                    when {
                        isReadingAloud -> activity.getString(R.string.mcp_tts_stop)
                        msg.isExpiredMedia -> "Compose"
                        msg.isViewOnce -> "View Once"
                        isSpoilerHidden -> "Reveal"
                        else -> "Play"
                    }
                updateFocusedSoftkeys(msg, rightLabel, primaryLabel) {
                    when {
                        isReadingAloud -> menus.readAloud().stopTts(msg)
                        msg.isExpiredMedia -> views.etComposeInput()?.requestFocus()
                        isSpoilerHidden -> {
                            views.messageAdapter()?.revealMediaSpoiler(msg.id)
                            updateSoftkeysForFocusedMessage(chat, msg)
                        }
                        else -> host.openMediaViewer(msg)
                    }
                }
            }
            MediaType.DOCUMENT -> {
                val primaryLabel =
                    DocumentMediaPolicy.actionLabel(
                        DocumentMediaPolicy.classify(
                            msg.mediaMimeType,
                            msg.mediaFilePath ?: msg.text,
                        ),
                    )
                updateFocusedSoftkeys(msg, rightLabel, primaryLabel) {
                    host.openDocument(msg)
                }
            }
            MediaType.POLL -> {
                updateFocusedSoftkeys(msg, rightLabel, "Vote") {
                    host.showPollVoteMenu(msg)
                }
            }
            MediaType.CHECKLIST -> {
                updateFocusedSoftkeys(msg, rightLabel, "Tasks") {
                    menus.showChecklistMenu(msg)
                }
            }
            MediaType.PAID_MEDIA -> {
                if (msg.isPaidMediaLocked) {
                    updateFocusedSoftkeys(msg, rightLabel, "Refresh") {
                        menus.paidMedia().handlePaidMediaAction(msg)
                    }
                } else {
                    updateFocusedSoftkeys(msg, rightLabel, "View") {
                        host.openMediaViewer(msg)
                    }
                }
            }
            MediaType.INVOICE -> {
                val primaryLabel = if (msg.invoiceReceiptMessageId != 0L) "Receipt" else "Pay"
                updateFocusedSoftkeys(msg, rightLabel, primaryLabel) {
                    menus.featureMenus.payments.openInvoice(msg)
                }
            }
            MediaType.PAYMENT_RECEIPT -> {
                updateFocusedSoftkeys(msg, rightLabel, "Receipt") {
                    menus.featureMenus.payments.showReceipt(msg)
                }
            }
            MediaType.PREMIUM_GIFT_CODE -> {
                updateFocusedSoftkeys(msg, rightLabel, "Gift Code") {
                    menus.featureMenus.giftCodes.openFromMessage(msg)
                }
            }
            else -> {
                if (msg.storyId != 0 && msg.storySenderChatId != 0L) {
                    updateFocusedSoftkeys(msg, rightLabel, "View Story") {
                        host.openSharedStory(msg)
                    }
                } else {
                    val isReadingAloud = menus.readAloud().isReadingAloud(msg)
                    val primaryLabel =
                        if (isReadingAloud) {
                            activity.getString(R.string.mcp_tts_stop)
                        } else {
                            "Compose"
                        }
                    updateFocusedSoftkeys(msg, rightLabel, primaryLabel) {
                        if (isReadingAloud) {
                            menus.readAloud().stopTts(msg)
                        } else {
                            views.etComposeInput()?.requestFocus()
                        }
                    }
                }
            }
        }
        host.updateActiveCallOverlay()
    }

    /*
     * Row click / OK on a message pulls up that message with
     * its menu options (Joe, Dec 18 2026). The menu carries
     * the primary actions (play/view/vote/pay/open), and the
     * left softkey keeps the primary action one press away.
     */
    fun handleMessageActionClick(msg: MessageModel) {
        host.showMessageOptionsMenu(msg)
    }
}
