package com.teleflip.app.ui

import android.content.Intent
import android.view.KeyEvent
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.media.VoicePlayer
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageSecondaryMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`

class FocusedMessageSoftkeysTest {
    private lateinit var activity: AppCompatActivity
    private lateinit var tvLeft: TextView
    private lateinit var tvCenter: TextView
    private lateinit var tvRight: TextView
    private lateinit var softkeyManager: SoftkeyManager
    private lateinit var voicePlayer: VoicePlayer
    private lateinit var featureMenus: TelegramFeatureMenus
    private lateinit var paymentMenus: InvoicePaymentMenus
    private lateinit var giftCodeDialogs: GiftCodeDialogs
    private lateinit var readAloudDialogs: ReadAloudDialogs
    private lateinit var voicePlaybackFlow: VoicePlaybackFlow
    private lateinit var paidMediaDialogs: PaidMediaDialogs
    private lateinit var messageAdapter: MessageAdapter
    private lateinit var host: FakeHost
    private lateinit var softkeys: FocusedMessageSoftkeys

    private var leftLabel: String = ""
    private var centerLabel: String = ""
    private var rightLabel: String = ""
    private var captureMode: AudioCaptureMode = AudioCaptureMode.NONE
    private val openedChecklistMessages = mutableListOf<MessageModel>()

    private val chat =
        ChatModel(
            id = 1L,
            title = "Test Chat",
            lastMessage = "",
            time = "12:00",
            unreadCount = 0,
            chatType = ChatType.DIRECT,
            avatarLetters = "TC",
        )

    private class FakeHost(
        var rightSoftkeyLabel: String = "Back",
    ) : FocusedMessageSoftkeyHost {
        val optionsMessages = mutableListOf<MessageModel>()
        val resentMessages = mutableListOf<MessageModel>()
        val openedMediaViewerMessages = mutableListOf<MessageModel>()
        var rightSoftkeyClicks = 0
        var activeCallOverlayUpdates = 0

        override fun conversationRightSoftkeyLabel(): String = rightSoftkeyLabel

        override fun showMessageOptionsMenu(msg: MessageModel) {
            optionsMessages.add(msg)
        }

        override fun handleResendMessage(msg: MessageModel) {
            resentMessages.add(msg)
        }

        override fun handleConversationRightSoftkey() {
            rightSoftkeyClicks++
        }

        override fun openMediaViewer(msg: MessageModel) {
            openedMediaViewerMessages.add(msg)
        }

        override fun openDocument(msg: MessageModel) = Unit

        override fun showPollVoteMenu(msg: MessageModel) = Unit

        override fun updateActiveCallOverlay() {
            activeCallOverlayUpdates++
        }
    }

    @Before
    fun setUp() {
        activity = mock(AppCompatActivity::class.java)
        tvLeft = mock(TextView::class.java)
        tvCenter = mock(TextView::class.java)
        tvRight = mock(TextView::class.java)
        doAnswer {
            leftLabel = it.getArgument<CharSequence>(0).toString()
            null
        }.`when`(tvLeft).setText(any(CharSequence::class.java))
        doAnswer {
            centerLabel = it.getArgument<CharSequence>(0).toString()
            null
        }.`when`(tvCenter).setText(any(CharSequence::class.java))
        doAnswer {
            rightLabel = it.getArgument<CharSequence>(0).toString()
            null
        }.`when`(tvRight).setText(any(CharSequence::class.java))

        softkeyManager = SoftkeyManager(tvLeft, tvCenter, tvRight)
        voicePlayer = mock(VoicePlayer::class.java)
        featureMenus = mock(TelegramFeatureMenus::class.java)
        paymentMenus = mock(InvoicePaymentMenus::class.java)
        giftCodeDialogs = mock(GiftCodeDialogs::class.java)
        `when`(featureMenus.payments).thenReturn(paymentMenus)
        `when`(featureMenus.giftCodes).thenReturn(giftCodeDialogs)
        readAloudDialogs = mock(ReadAloudDialogs::class.java)
        voicePlaybackFlow = mock(VoicePlaybackFlow::class.java)
        paidMediaDialogs = mock(PaidMediaDialogs::class.java)
        messageAdapter = mock(MessageAdapter::class.java)
        host = FakeHost()

        softkeys =
            FocusedMessageSoftkeys(
                activity = activity,
                softkeyManager = { softkeyManager },
                voicePlayer = { voicePlayer },
                menus =
                    FocusedMessageSoftkeyMenus(
                        featureMenus = featureMenus,
                        readAloud = { readAloudDialogs },
                        voicePlayback = { voicePlaybackFlow },
                        paidMedia = { paidMediaDialogs },
                        showChecklistMenu = { openedChecklistMessages.add(it) },
                    ),
                views =
                    FocusedMessageSoftkeyViews(
                        messageAdapter = { messageAdapter },
                        etComposeInput = { null },
                    ),
                host = host,
                audioCaptureMode = { captureMode },
            )
    }

    private fun pressSoftkey(keyCode: Int) {
        val event = KeyEvent(KeyEvent.ACTION_DOWN, keyCode)
        assertTrue(softkeyManager.handleKeyEvent(keyCode, event))
    }

    private fun message(
        id: Long = 10L,
        mediaType: MediaType,
        mediaFilePath: String? = null,
        latitude: Double = 0.0,
        longitude: Double = 0.0,
        invoiceReceiptMessageId: Long = 0L,
        hasSpoiler: Boolean = false,
    ): MessageModel =
        MessageModel(
            id = id,
            chatId = chat.id,
            senderName = "Alice",
            text = "",
            time = "12:00",
            isOutbound = false,
            mediaType = mediaType,
            mediaFilePath = mediaFilePath,
            hasSpoiler = hasSpoiler,
            secondaryMetadata =
                MessageSecondaryMetadata(
                    latitude = latitude,
                    longitude = longitude,
                    invoiceReceiptMessageId = invoiceReceiptMessageId,
                ).orNullIfEmpty(),
        )

    @Test
    fun playingVoiceNoteUsesPauseLeftSoftkeyAndOptionsCenterSoftkey() {
        val path = "/tmp/voice.ogg"
        val msg = message(mediaType = MediaType.VOICE, mediaFilePath = path)
        `when`(voicePlayer.isPlayingPath(path)).thenReturn(true)
        `when`(voicePlayer.isPausedPath(path)).thenReturn(false)

        softkeys.updateSoftkeysForFocusedMessage(chat, msg)

        assertEquals("Pause", leftLabel)
        assertEquals("Options", centerLabel)
        assertEquals("Back", rightLabel)
        assertEquals(1, host.activeCallOverlayUpdates)

        pressSoftkey(KeyEvent.KEYCODE_SOFT_LEFT)
        verify(voicePlaybackFlow).handlePlayVoiceMessage(msg)
        verify(voicePlayer, never()).cyclePlaybackSpeed()
        assertTrue(host.optionsMessages.isEmpty())

        pressSoftkey(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(listOf(msg), host.optionsMessages)

        pressSoftkey(KeyEvent.KEYCODE_SOFT_RIGHT)
        assertEquals(1, host.rightSoftkeyClicks)
    }

    @Test
    fun voiceAndAudioLeftSoftkeyTransitionsAcrossPlayPauseResumeAndStop() {
        val cases =
            listOf(
                MediaType.VOICE to "/tmp/voice.ogg",
                MediaType.AUDIO to "/tmp/audio.mp3",
            )
        for ((index, pair) in cases.withIndex()) {
            val (mediaType, path) = pair
            val msg = message(id = 100L + index, mediaType = mediaType, mediaFilePath = path)

            `when`(voicePlayer.isPlayingPath(path)).thenReturn(false)
            `when`(voicePlayer.isPausedPath(path)).thenReturn(false)
            softkeys.updateSoftkeysForFocusedMessage(chat, msg)
            assertEquals("Play", leftLabel)

            `when`(voicePlayer.isPlayingPath(path)).thenReturn(true)
            `when`(voicePlayer.isPausedPath(path)).thenReturn(false)
            softkeys.updateSoftkeysForFocusedMessage(chat, msg)
            assertEquals("Pause", leftLabel)
            pressSoftkey(KeyEvent.KEYCODE_SOFT_LEFT)
            verify(voicePlaybackFlow).handlePlayVoiceMessage(msg)

            `when`(voicePlayer.isPlayingPath(path)).thenReturn(false)
            `when`(voicePlayer.isPausedPath(path)).thenReturn(true)
            softkeys.updateSoftkeysForFocusedMessage(chat, msg)
            assertEquals("Resume", leftLabel)

            `when`(voicePlayer.isPlayingPath(path)).thenReturn(false)
            `when`(voicePlayer.isPausedPath(path)).thenReturn(false)
            softkeys.updateSoftkeysForFocusedMessage(chat, msg)
            assertEquals("Play", leftLabel)
        }
    }

    @Test
    fun pausedVoiceNoteUsesResumeLeftSoftkeyAndOptionsCenterSoftkey() {
        val path = "/tmp/voice.ogg"
        val msg = message(mediaType = MediaType.VOICE, mediaFilePath = path)
        `when`(voicePlayer.isPlayingPath(path)).thenReturn(false)
        `when`(voicePlayer.isPausedPath(path)).thenReturn(true)

        softkeys.updateSoftkeysForFocusedMessage(chat, msg)

        assertEquals("Resume", leftLabel)
        assertEquals("Options", centerLabel)
        assertEquals("Back", rightLabel)

        pressSoftkey(KeyEvent.KEYCODE_SOFT_LEFT)
        verify(voicePlaybackFlow).handlePlayVoiceMessage(msg)
        verify(voicePlayer, never()).cyclePlaybackSpeed()

        pressSoftkey(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(listOf(msg), host.optionsMessages)

        pressSoftkey(KeyEvent.KEYCODE_SOFT_RIGHT)
        assertEquals(1, host.rightSoftkeyClicks)
    }

    @Test
    fun pausedAudioNoteUsesResumeLeftSoftkeyAndOptionsCenterSoftkey() {
        val path = "/tmp/audio.mp3"
        val msg = message(mediaType = MediaType.AUDIO, mediaFilePath = path)
        `when`(voicePlayer.isPlayingPath(path)).thenReturn(false)
        `when`(voicePlayer.isPausedPath(path)).thenReturn(true)

        softkeys.updateSoftkeysForFocusedMessage(chat, msg)

        assertEquals("Resume", leftLabel)
        assertEquals("Options", centerLabel)
        assertEquals("Back", rightLabel)

        pressSoftkey(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(listOf(msg), host.optionsMessages)
    }

    @Test
    fun idleVoiceNoteUsesPlayLeftSoftkeyAndOptionsCenterSoftkey() {
        val path = "/tmp/voice.ogg"
        val msg = message(mediaType = MediaType.VOICE, mediaFilePath = path)
        `when`(voicePlayer.isPlayingPath(path)).thenReturn(false)
        `when`(voicePlayer.isPausedPath(path)).thenReturn(false)

        softkeys.updateSoftkeysForFocusedMessage(chat, msg)

        assertEquals("Play", leftLabel)
        assertEquals("Options", centerLabel)
        assertEquals("Back", rightLabel)

        pressSoftkey(KeyEvent.KEYCODE_SOFT_LEFT)
        verify(voicePlaybackFlow).handlePlayVoiceMessage(msg)

        pressSoftkey(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(listOf(msg), host.optionsMessages)
    }

    @Test
    fun locationMessageUsesOpenMapLeftSoftkeyAndOptionsCenterSoftkey() {
        val msg = message(mediaType = MediaType.LOCATION, latitude = 37.7749, longitude = -122.4194)

        softkeys.updateSoftkeysForFocusedMessage(chat, msg)

        assertEquals("Open Map", leftLabel)
        assertEquals("Options", centerLabel)
        assertEquals("Back", rightLabel)

        pressSoftkey(KeyEvent.KEYCODE_SOFT_LEFT)
        verify(activity).startActivity(any(Intent::class.java))

        pressSoftkey(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(listOf(msg), host.optionsMessages)

        pressSoftkey(KeyEvent.KEYCODE_SOFT_RIGHT)
        assertEquals(1, host.rightSoftkeyClicks)
    }

    @Test
    fun invoiceRightSoftkeyFollowsHostInNormalAndReplyOrEditModes() {
        val unpaidInvoice = message(id = 20L, mediaType = MediaType.INVOICE, invoiceReceiptMessageId = 0L)
        host.rightSoftkeyLabel = "Back"

        softkeys.updateSoftkeysForFocusedMessage(chat, unpaidInvoice)

        assertEquals("Pay", leftLabel)
        assertEquals("Options", centerLabel)
        assertEquals("Back", rightLabel)
        pressSoftkey(KeyEvent.KEYCODE_SOFT_LEFT)
        verify(paymentMenus).openInvoice(unpaidInvoice)
        pressSoftkey(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(listOf(unpaidInvoice), host.optionsMessages)
        pressSoftkey(KeyEvent.KEYCODE_SOFT_RIGHT)
        assertEquals(1, host.rightSoftkeyClicks)

        val paidInvoice = message(id = 21L, mediaType = MediaType.INVOICE, invoiceReceiptMessageId = 99L)
        host.rightSoftkeyLabel = "Cancel"

        softkeys.updateSoftkeysForFocusedMessage(chat, paidInvoice)

        assertEquals("Receipt", leftLabel)
        assertEquals("Options", centerLabel)
        assertEquals("Cancel", rightLabel)
        pressSoftkey(KeyEvent.KEYCODE_SOFT_LEFT)
        verify(paymentMenus).openInvoice(paidInvoice)
        pressSoftkey(KeyEvent.KEYCODE_SOFT_RIGHT)
        assertEquals(2, host.rightSoftkeyClicks)
    }

    @Test
    fun paymentReceiptRightSoftkeyFollowsHostInNormalAndReplyOrEditModes() {
        val receipt = message(id = 30L, mediaType = MediaType.PAYMENT_RECEIPT)
        host.rightSoftkeyLabel = "Back"

        softkeys.updateSoftkeysForFocusedMessage(chat, receipt)

        assertEquals("Receipt", leftLabel)
        assertEquals("Options", centerLabel)
        assertEquals("Back", rightLabel)
        pressSoftkey(KeyEvent.KEYCODE_SOFT_LEFT)
        verify(paymentMenus).showReceipt(receipt)
        pressSoftkey(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(listOf(receipt), host.optionsMessages)
        pressSoftkey(KeyEvent.KEYCODE_SOFT_RIGHT)
        assertEquals(1, host.rightSoftkeyClicks)

        host.rightSoftkeyLabel = "Cancel"

        softkeys.updateSoftkeysForFocusedMessage(chat, receipt)

        assertEquals("Cancel", rightLabel)
        pressSoftkey(KeyEvent.KEYCODE_SOFT_RIGHT)
        assertEquals(2, host.rightSoftkeyClicks)
    }

    @Test
    fun premiumGiftCodeSoftkeyAndActionClickOpenGiftCodePreview() {
        val giftMsg = message(id = 40L, mediaType = MediaType.PREMIUM_GIFT_CODE)
        host.rightSoftkeyLabel = "Back"

        softkeys.updateSoftkeysForFocusedMessage(chat, giftMsg)

        assertEquals("Gift Code", leftLabel)
        assertEquals("Options", centerLabel)
        assertEquals("Back", rightLabel)
        pressSoftkey(KeyEvent.KEYCODE_SOFT_LEFT)
        verify(giftCodeDialogs).openFromMessage(giftMsg)
        pressSoftkey(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(listOf(giftMsg), host.optionsMessages)
        pressSoftkey(KeyEvent.KEYCODE_SOFT_RIGHT)
        assertEquals(1, host.rightSoftkeyClicks)

        // Row click / OK pulls up the message menu too.
        softkeys.handleMessageActionClick(giftMsg)
        assertEquals(listOf(giftMsg, giftMsg), host.optionsMessages)
        verify(giftCodeDialogs, org.mockito.Mockito.times(1)).openFromMessage(giftMsg)
    }

    @Test
    fun updateSoftkeysForFocusedMessage_doesNotOverwriteSoftkeysDuringActiveAudioCaptureModes() {
        val textMsg = message(id = 40L, mediaType = MediaType.NONE)
        val activeModes =
            listOf(
                AudioCaptureMode.VOICE_RECORDING,
                AudioCaptureMode.VOICE_REVIEW,
                AudioCaptureMode.DICTATION_RECORDING,
            )
        for (mode in activeModes) {
            captureMode = mode
            softkeyManager.update(left = "Discard", center = "Play", right = "Send")
            val priorOverlayUpdates = host.activeCallOverlayUpdates

            softkeys.updateSoftkeysForFocusedMessage(chat, textMsg)

            assertEquals("Discard", leftLabel)
            assertEquals("Play", centerLabel)
            assertEquals("Send", rightLabel)
            assertEquals(priorOverlayUpdates, host.activeCallOverlayUpdates)
        }
    }

    @Test
    fun spoilerMediaShowsRevealSoftkeyBeforeOpeningViewer() {
        val spoilerPhoto = message(id = 40L, mediaType = MediaType.PHOTO, hasSpoiler = true)
        `when`(messageAdapter.isMediaSpoilerRevealed(40L)).thenReturn(false)

        softkeys.updateSoftkeysForFocusedMessage(chat, spoilerPhoto)
        assertEquals("Reveal", leftLabel)
        assertEquals("Options", centerLabel)

        pressSoftkey(KeyEvent.KEYCODE_SOFT_LEFT)
        verify(messageAdapter).revealMediaSpoiler(40L)
        assertTrue(host.openedMediaViewerMessages.isEmpty())

        `when`(messageAdapter.isMediaSpoilerRevealed(40L)).thenReturn(true)
        softkeys.updateSoftkeysForFocusedMessage(chat, spoilerPhoto)
        assertEquals("Zoom/View", leftLabel)

        pressSoftkey(KeyEvent.KEYCODE_SOFT_LEFT)
        assertEquals(listOf(spoilerPhoto), host.openedMediaViewerMessages)

        val spoilerVideo = message(id = 41L, mediaType = MediaType.VIDEO, hasSpoiler = true)
        `when`(messageAdapter.isMediaSpoilerRevealed(41L)).thenReturn(false)
        softkeys.updateSoftkeysForFocusedMessage(chat, spoilerVideo)
        assertEquals("Reveal", leftLabel)

        `when`(messageAdapter.isMediaSpoilerRevealed(41L)).thenReturn(true)
        softkeys.updateSoftkeysForFocusedMessage(chat, spoilerVideo)
        assertEquals("Play", leftLabel)
    }

    @Test
    fun checklistMessageShowsTasksSoftkeyAndOpensChecklistMenu() {
        val checklistMsg = message(id = 42L, mediaType = MediaType.CHECKLIST)
        softkeys.updateSoftkeysForFocusedMessage(chat, checklistMsg)

        assertEquals("Tasks", leftLabel)
        assertEquals("Options", centerLabel)

        pressSoftkey(KeyEvent.KEYCODE_SOFT_LEFT)
        assertEquals(listOf(checklistMsg), openedChecklistMessages)
    }
}
