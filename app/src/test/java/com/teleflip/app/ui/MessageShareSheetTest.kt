// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.view.KeyEvent
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.media.VoicePlayer
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageSecondaryMetadata
import com.teleflip.app.model.MessageStatus
import com.teleflip.app.telegram.TelegramFeatures
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.flow.MutableStateFlow
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper
import java.io.File

@RunWith(AndroidJUnit4::class)
@Config(sdk = [28], qualifiers = "w320dp-h800dp-hdpi")
class MessageShareSheetTest {
    private lateinit var controller: ActivityController<AppCompatActivity>
    private lateinit var activity: AppCompatActivity
    private lateinit var notifications: MutableList<Pair<String, Boolean>>
    private lateinit var samplePhoto: File
    private lateinit var samplePdf: File
    private lateinit var sampleVoice: File

    @Before
    fun setUp() {
        clearFileProviderCache()
        controller = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume().visible()
        activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)
        notifications = mutableListOf()

        samplePhoto = File(activity.filesDir, "trail_sunset.jpg").apply { writeText("jpg-data") }
        samplePdf = File(activity.filesDir, "itinerary.pdf").apply { writeText("pdf-data") }
        sampleVoice = File(activity.filesDir, "voice_note.ogg").apply { writeText("ogg-data") }
    }

    @After
    fun tearDown() {
        samplePhoto.delete()
        samplePdf.delete()
        sampleVoice.delete()
        if (!activity.isDestroyed) {
            controller.pause().stop().destroy()
            ShadowLooper.idleMainLooper()
        }
        clearFileProviderCache()
    }

    private fun clearFileProviderCache() {
        runCatching {
            val field = androidx.core.content.FileProvider::class.java.getDeclaredField("sCache")
            field.isAccessible = true
            (field.get(null) as? MutableMap<*, *>)?.clear()
        }
    }

    @Test
    fun shareTextMessage_launchesChooserWithPlainTextIntent() {
        val launcher = createLauncher()
        val textMsg = msg(id = 1L, text = "Meet at the ridge at 18:30")

        launcher.shareMessage(textMsg)

        val chooser = shadowOf(activity).nextStartedActivity
        assertNotNull(chooser)
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        @Suppress("DEPRECATION")
        val target = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
        assertNotNull(target)
        assertEquals(Intent.ACTION_SEND, target!!.action)
        assertEquals("text/plain", target.type)
        assertEquals("Meet at the ridge at 18:30", target.getStringExtra(Intent.EXTRA_TEXT))
    }

    @Test
    fun shareMediaMessage_downloadsMissingFileAndUsesFileProviderUriWithReadGrant() {
        var downloadRequestedFor = 0L
        val launcher =
            MessageShareLauncher(
                activity = activity,
                notify = { text, isError -> notifications.add(text to isError) },
                withDownloadedMedia = { message, onReady, _ ->
                    downloadRequestedFor = message.id
                    onReady(message.copy(mediaFilePath = samplePhoto.absolutePath))
                },
            )
        val uncachedPhoto =
            msg(
                id = 42L,
                mediaType = MediaType.PHOTO,
                mediaCaption = "Sunset hike at the ridge",
                mediaFilePath = null,
                mediaFileId = 900,
            )

        launcher.shareMessage(uncachedPhoto)

        assertEquals(42L, downloadRequestedFor)
        val chooser = shadowOf(activity).nextStartedActivity
        assertNotNull(chooser)
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        assertTrue((chooser.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)
        @Suppress("DEPRECATION")
        val target = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
        assertNotNull(target)
        assertEquals(Intent.ACTION_SEND, target!!.action)
        assertEquals("image/jpeg", target.type)
        assertEquals("Sunset hike at the ridge", target.getStringExtra(Intent.EXTRA_TEXT))
        assertTrue((target.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)
        @Suppress("DEPRECATION")
        val uri = target.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
        assertNotNull(uri)
        assertEquals("content", uri!!.scheme)
        assertEquals("${activity.packageName}.files", uri.authority)
    }

    @Test
    fun shareDocumentAndVoice_resolveAccurateMimeTypes() {
        val launcher = createLauncher()
        launcher.shareMessage(
            msg(
                id = 2L,
                mediaType = MediaType.DOCUMENT,
                mediaFilePath = samplePdf.absolutePath,
            ).copy(mediaMimeType = "application/pdf"),
        )
        @Suppress("DEPRECATION")
        val pdfTarget = shadowOf(activity).nextStartedActivity.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
        assertEquals("application/pdf", pdfTarget?.type)

        launcher.shareMessage(
            msg(
                id = 3L,
                mediaType = MediaType.VOICE,
                mediaFilePath = sampleVoice.absolutePath,
            ),
        )
        @Suppress("DEPRECATION")
        val voiceTarget = shadowOf(activity).nextStartedActivity.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
        assertEquals("audio/ogg", voiceTarget?.type)
    }

    @Test
    fun shareLocationMessage_sendsGoogleMapsUrlAsPlainText() {
        val launcher = createLauncher()
        val locationMsg =
            msg(id = 4L, mediaType = MediaType.LOCATION).copy(
                secondaryMetadata =
                    MessageSecondaryMetadata(
                        latitude = 37.7749,
                        longitude = -122.4194,
                        venueTitle = "Ridge Overlook",
                    ),
            )

        launcher.shareMessage(locationMsg)

        @Suppress("DEPRECATION")
        val target = shadowOf(activity).nextStartedActivity.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
        assertEquals(Intent.ACTION_SEND, target?.action)
        assertEquals("text/plain", target?.type)
        assertEquals(
            "Ridge Overlook\nhttps://maps.google.com/?q=37.774900,-122.419400",
            target?.getStringExtra(Intent.EXTRA_TEXT),
        )
    }

    @Test
    fun shareMessages_multipleMediaUsesActionSendMultipleAndSkipsProtectedItems() {
        val launcher = createLauncher()
        val photo1 = msg(id = 10L, mediaType = MediaType.PHOTO, mediaFilePath = samplePhoto.absolutePath, mediaCaption = "Photo 1")
        val pdf2 = msg(id = 20L, mediaType = MediaType.DOCUMENT, mediaFilePath = samplePdf.absolutePath)
        val viewOnce = msg(id = 15L, mediaType = MediaType.PHOTO, mediaFilePath = samplePhoto.absolutePath).copy(isViewOnce = true)
        val expired = msg(id = 16L, mediaType = MediaType.VIDEO, mediaFileId = 7).copy(isExpiredMedia = true)
        var launched = false

        launcher.shareMessages(listOf(pdf2, viewOnce, photo1, expired)) { launched = true }

        assertTrue(launched)
        assertTrue(notifications.any { !it.second && it.first.contains("Skipped 2 protected messages") })
        val chooser = shadowOf(activity).nextStartedActivity
        assertNotNull(chooser)
        @Suppress("DEPRECATION")
        val target = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
        assertNotNull(target)
        assertEquals(Intent.ACTION_SEND_MULTIPLE, target!!.action)
        assertEquals("*/*", target.type)
        assertTrue((target.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)
        @Suppress("DEPRECATION")
        val streams = target.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)
        assertNotNull(streams)
        assertEquals(2, streams!!.size)
        assertEquals("Photo 1", target.getStringExtra(Intent.EXTRA_TEXT))
    }

    @Test
    fun shareMessages_allProtectedShowsErrorWithoutLaunchingChooser() {
        val launcher = createLauncher()
        val viewOnce = msg(id = 1L, mediaType = MediaType.PHOTO, mediaFileId = 1).copy(isViewOnce = true)
        val lockedPaid = msg(id = 2L, mediaType = MediaType.PAID_MEDIA, mediaFileId = 2).copy(isPaidMediaLocked = true)
        var launched = false

        launcher.shareMessages(listOf(viewOnce, lockedPaid)) { launched = true }

        assertFalse(launched)
        assertEquals(null, shadowOf(activity).nextStartedActivity)
        assertTrue(notifications.any { it.second && it.first.contains("cannot be shared") })
    }

    @Test
    fun missingShareHandler_notifiesErrorWithoutCrashing() {
        val launcher =
            MessageShareLauncher(
                activity = activity,
                notify = { text, isError -> notifications.add(text to isError) },
                withDownloadedMedia = { message, onReady, _ -> onReady(message) },
                startChooser = { throw ActivityNotFoundException("No share target") },
            )

        launcher.shareMessage(msg(id = 1L, text = "Hello"))

        assertTrue(notifications.any { it.second && it.first.contains("No app available") })
    }

    @Test
    fun singleMessageAndViewerMenus_hideShareForProtectedMediaAndShowForEligible() {
        val groupChat =
            ChatModel(
                id = 100L,
                title = "Trip Group",
                lastMessage = "",
                time = "12:00",
                unreadCount = 0,
                avatarLetters = "TG",
                chatType = ChatType.GROUP,
            )
        val manager = mock(TelegramManager::class.java)
        `when`(manager.messages).thenReturn(MutableStateFlow(emptyMap()))
        `when`(manager.chats).thenReturn(MutableStateFlow(listOf(groupChat)))
        `when`(manager.features).thenReturn(TelegramFeatures { _, cb -> cb(TdApi.Ok()) })

        val sharedIds = mutableListOf<Long>()
        val dialogs = createMessageOptionsDialogs(manager, groupChat) { sharedIds.add(it.id) }

        // Protected view-once photo hides Share in single-message menu.
        val viewOncePhoto = msg(id = 70L, mediaType = MediaType.PHOTO, mediaFilePath = samplePhoto.absolutePath).copy(isViewOnce = true)
        dialogs.showMessageOptionsMenu(viewOncePhoto)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val protectedMenu = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertFalse(allMenuTitles(protectedMenu).any { it.contains("Share") })
        protectedMenu.dismiss()

        // Locked paid media hides Share in single-message menu.
        val lockedPaid = msg(id = 71L, mediaType = MediaType.PAID_MEDIA, mediaFileId = 5).copy(isPaidMediaLocked = true)
        dialogs.showMessageOptionsMenu(lockedPaid)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val lockedMenu = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertFalse(allMenuTitles(lockedMenu).any { it.contains("Share") })
        lockedMenu.dismiss()

        // Normal text message exposes Share and invokes shareMessage callback.
        val textMsg = msg(id = 72L, text = "Share me")
        dialogs.showMessageOptionsMenu(textMsg)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val textMenu = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val titles = allMenuTitles(textMenu)
        assertTrue("Expected Share option in $titles", titles.any { it.contains("Share") })
        textMenu.dismiss()

        // Media viewer menu hides Share for protected media and shows it for normal photo without dismissing viewer.
        var dismissed = false
        val host =
            MediaViewerChatActionsHost(
                startReply = {},
                showForwardDialog = {},
                showReactionPicker = {},
                isCaptionableMedia = { false },
                startEditing = {},
                saveMediaToDevice = {},
                deleteMessage = {},
                copyCaption = {},
                shareMessage = { sharedIds.add(it.id) },
            )
        assertFalse(
            MediaViewerActionsMenu.buildOptions(viewOncePhoto, { dismissed = true }, host)
                .any { it.resolveTitle(activity).contains("Share") },
        )
        assertFalse(
            MediaViewerActionsMenu.buildOptions(lockedPaid, { dismissed = true }, host)
                .any { it.resolveTitle(activity).contains("Share") },
        )
        val normalPhoto = msg(id = 73L, mediaType = MediaType.PHOTO, mediaFilePath = samplePhoto.absolutePath)
        val viewerOptions = MediaViewerActionsMenu.buildOptions(normalPhoto, { dismissed = true }, host)
        val shareOption = viewerOptions.first { it.resolveTitle(activity).contains("Share") }
        shareOption.action()
        assertFalse("Viewer should stay open after Share", dismissed)
        assertEquals(listOf(73L), sharedIds)
    }

    @Test
    fun messageSelectionDialogs_shareSelectedLaunchesTextShareAndDismissesPicker() {
        val groupChat =
            ChatModel(
                id = 100L,
                title = "Trip Group",
                lastMessage = "",
                time = "12:00",
                unreadCount = 0,
                avatarLetters = "TG",
                chatType = ChatType.GROUP,
            )
        val m1 = msg(id = 10L, sender = "Alex", text = "Pack jackets")
        val m2 = msg(id = 20L, sender = "Maya", text = "Bringing snacks")
        val manager = mock(TelegramManager::class.java)
        `when`(manager.messages).thenReturn(MutableStateFlow(mapOf(groupChat.id to listOf(m1, m2))))
        `when`(manager.chats).thenReturn(MutableStateFlow(listOf(groupChat)))
        `when`(manager.features).thenReturn(TelegramFeatures { _, cb -> cb(TdApi.Ok()) })

        val featureMenus =
            TelegramFeatureMenus(
                activity = activity,
                manager = manager,
                notify = { text, isError -> notifications.add(text to isError) },
                openChat = {},
                openMessage = { _, _ -> },
                shareLocation = {},
                openBrowserUrl = {},
            )
        featureMenus.selectMessages(groupChat, initialSelectedIds = setOf(10L, 20L))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val picker = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        picker.findViewById<TextView>(R.id.tv_softkey_left).performClick()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val actionsDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        // Key 3 is "Share selected"
        actionsDialog.onKeyDown(KeyEvent.KEYCODE_3, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_3))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val chooser = shadowOf(activity).nextStartedActivity
        assertNotNull(chooser)
        @Suppress("DEPRECATION")
        val target = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
        assertEquals(Intent.ACTION_SEND, target?.action)
        assertEquals("text/plain", target?.type)
        assertEquals("Alex: Pack jackets\nMaya: Bringing snacks", target?.getStringExtra(Intent.EXTRA_TEXT))
        assertFalse(picker.isShowing)
    }

    private fun createLauncher(): MessageShareLauncher =
        MessageShareLauncher(
            activity = activity,
            notify = { text, isError -> notifications.add(text to isError) },
            withDownloadedMedia = { message, onReady, _ -> onReady(message) },
        )

    private fun msg(
        id: Long,
        sender: String = "Alex",
        text: String = "",
        mediaType: MediaType = MediaType.NONE,
        mediaCaption: String = "",
        mediaFilePath: String? = null,
        mediaFileId: Int = 0,
    ): MessageModel =
        MessageModel(
            id = id,
            chatId = 100L,
            senderName = sender,
            text = text,
            time = "12:00",
            isOutbound = false,
            status = MessageStatus.READ,
            mediaType = mediaType,
            mediaCaption = mediaCaption,
            mediaFilePath = mediaFilePath,
            mediaFileId = mediaFileId,
        )

    private fun allMenuTitles(dialog: OptionsMenuDialog): List<String> {
        val titles = mutableListOf<String>()
        var page = 0
        while (true) {
            val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)
            val count = rv.adapter?.itemCount ?: 0
            for (i in 0 until count) {
                rv.findViewHolderForAdapterPosition(i)?.itemView?.findViewById<TextView>(R.id.tv_option_label)?.text?.toString()?.let {
                    titles.add(it)
                }
            }
            val prevPage = dialog.currentPage
            dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT))
            ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
            if (dialog.currentPage == prevPage || page++ > 5) break
        }
        return titles
    }

    private fun createMessageOptionsDialogs(
        manager: TelegramManager,
        activeChat: ChatModel,
        onShare: (MessageModel) -> Unit,
    ): MessageOptionsDialogs {
        val composeHost =
            object : MessageComposeHost {
                override fun resendMessage(msg: MessageModel) = Unit

                override fun showReactionPicker(msg: MessageModel) = Unit

                override fun startReply(msg: MessageModel) = Unit

                override fun jumpToQuotedMessage(quotedMessageId: Long) = Unit

                override fun isCaptionableMedia(msg: MessageModel): Boolean = false

                override fun startEditing(msg: MessageModel) = Unit

                override fun currentChat(): ChatModel = activeChat

                override fun openConversation(
                    chat: ChatModel,
                    targetMessageId: Long?,
                ) = Unit
            }
        val assistHost =
            object : MessageAssistHost {
                override fun readAloud(msg: MessageModel) = Unit

                override fun translate(msg: MessageModel) = Unit

                override fun summarize(msg: MessageModel) = Unit

                override suspend fun hasLocalPhotoFileAsync(msg: MessageModel): Boolean = false

                override fun describeImage(msg: MessageModel) = Unit
            }
        val mediaHost =
            object : MessageMediaHost {
                override fun openMediaViewer(msg: MessageModel) = Unit

                override fun handlePaidMedia(msg: MessageModel) = Unit

                override fun showPollVote(msg: MessageModel) = Unit

                override fun playVoice(msg: MessageModel) = Unit

                override fun transcribeVoice(msg: MessageModel) = Unit

                override fun setVoiceSpeed(
                    msg: MessageModel,
                    speed: Float,
                ) = Unit

                override fun isMediaSpoilerRevealed(messageId: Long): Boolean = false

                override fun revealMediaSpoiler(msg: MessageModel) = Unit
            }
        val featureMenus =
            TelegramFeatureMenus(
                activity = activity,
                manager = manager,
                notify = { text, isError -> notifications.add(text to isError) },
                openChat = {},
                openMessage = { _, _ -> },
                shareLocation = {},
                openBrowserUrl = {},
            )
        return MessageOptionsDialogs(
            activity = activity,
            telegramManager = manager,
            notify = { text, isError -> notifications.add(text to isError) },
            commitInputEngines = {},
            forwardSaveDialogs = mock(ForwardSaveDialogs::class.java),
            featureMenus = featureMenus,
            reportStatsDialogs = mock(ReportStatsDialogs::class.java),
            voicePlayer = { mock(VoicePlayer::class.java) },
            hosts = MessageOptionsHosts(composeHost, assistHost, mediaHost),
            shareMessage = onShare,
        )
    }
}
