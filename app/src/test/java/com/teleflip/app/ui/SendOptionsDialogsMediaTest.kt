package com.teleflip.app.ui

import android.os.Looper
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(RobolectricTestRunner::class)
class SendOptionsDialogsMediaTest {
    private lateinit var controller: ActivityController<AppCompatActivity>
    private lateinit var activity: AppCompatActivity
    private lateinit var telegramManager: TelegramManager
    private lateinit var dialogs: SendOptionsDialogs
    private val notifications = mutableListOf<String>()

    @Before
    fun setUp() {
        controller = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume()
        activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)
        telegramManager = TelegramManager(activity)
        telegramManager.setConnectionStateForTesting("Ready")
        notifications.clear()
        val host =
            object : SendOptionsHost {
                override fun dispatchOutbound(
                    chat: ChatModel,
                    disableNotification: Boolean,
                    schedulingState: TdApi.MessageSchedulingState?,
                    disableLinkPreview: Boolean,
                    effectId: Long,
                ) = Unit

                override fun draftText(): String = ""

                override fun isEditing(): Boolean = false

                override fun clearDraft() = Unit

                override fun launchVideoPicker() = Unit
            }
        dialogs =
            SendOptionsDialogs(
                activity = activity,
                telegramManager = telegramManager,
                notify = { msg, _ -> notifications.add(msg) },
                commitInputEngines = {},
                host = host,
            )
    }

    @After
    fun tearDown() {
        telegramManager.setTdClientForTesting(null)
        ShadowDialog.reset()
        controller.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun chat(
        type: ChatType,
        isSecret: Boolean = false,
    ): ChatModel =
        ChatModel(
            id = 42L,
            title = "Chat",
            lastMessage = "",
            time = "",
            unreadCount = 0,
            chatType = type,
            avatarLetters = "C",
            isSecretChat = isSecret,
        )

    private fun visibleMenuLabels(dialog: OptionsMenuDialog): List<String> {
        val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)
        assertNotNull(rv)
        rv.measure(480, 640)
        rv.layout(0, 0, 480, 640)
        val adapter = rv.adapter
        assertNotNull(adapter)
        return (0 until adapter!!.itemCount).map { idx ->
            val holder = adapter.createViewHolder(rv, adapter.getItemViewType(idx))
            adapter.onBindViewHolder(holder, idx)
            holder.itemView.findViewById<TextView>(R.id.tv_option_label)?.text?.toString().orEmpty()
        }
    }

    private fun clickMenuOption(
        dialog: OptionsMenuDialog,
        index: Int,
    ) {
        val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)
        rv.measure(480, 640)
        rv.layout(0, 0, 480, 640)
        val adapter = rv.adapter!!
        val holder = adapter.createViewHolder(rv, adapter.getItemViewType(index))
        adapter.onBindViewHolder(holder, index)
        holder.itemView.performClick()
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun deliveryMenuShowsSpoilerSilentAndScheduleWhenSpoilerAllowed() {
        var selected: MediaDeliverySelection? = null
        dialogs.showMediaDeliveryMenu(
            chat = chat(ChatType.DIRECT),
            title = "Send Photo",
            normalLabel = "📷 Send Photo",
            allowSpoiler = true,
        ) { selected = it }
        shadowOf(Looper.getMainLooper()).idle()

        val dialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val labels = visibleMenuLabels(dialog)
        assertEquals(
            listOf("📷 Send Photo", "Hide with Spoiler", "Send Silently", "Schedule Send..."),
            labels,
        )
        assertEquals("Send", dialog.findViewById<TextView>(R.id.tv_softkey_left)?.text?.toString())

        // Toggling Send Silently keeps the dialog open until LSK Send is pressed
        clickMenuOption(dialog, 2)
        assertTrue(dialog.isShowing)
        assertNull(selected)

        dialog.findViewById<TextView>(R.id.tv_softkey_left)?.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertNotNull(selected)
        assertTrue(selected!!.disableNotification)
        assertFalse(selected!!.hasSpoiler)
        assertFalse(selected!!.showCaptionAboveMedia)
        assertNull(selected!!.schedulingState)
    }

    @Test
    fun deliveryMenuCombinesSpoilerCaptionAboveSilentAndLeftSoftkeySend() {
        var selected: MediaDeliverySelection? = null
        dialogs.showMediaDeliveryMenu(
            chat = chat(ChatType.DIRECT),
            title = "Send Album (3 photos, 2 videos)",
            normalLabel = "Send Album Now",
            allowSpoiler = true,
            allowViewOnce = false,
            allowCaptionAbove = true,
            captionPreview = "Weekend trip clips",
        ) { selected = it }
        shadowOf(Looper.getMainLooper()).idle()

        val dialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals(
            "Caption: \"Weekend trip clips\"",
            dialog.findViewById<TextView>(R.id.tv_menu_banner)?.text?.toString(),
        )
        assertEquals(
            listOf(
                "Send Album Now",
                "Hide with Spoiler",
                "Caption Above Media",
                "Send Silently",
                "Schedule Send...",
            ),
            visibleMenuLabels(dialog),
        )

        // Toggle Spoiler ON, Caption Above Media ON, Send Silently ON
        clickMenuOption(dialog, 1)
        clickMenuOption(dialog, 2)
        clickMenuOption(dialog, 3)
        assertNull(selected)

        dialog.findViewById<TextView>(R.id.tv_softkey_left)?.performClick()
        shadowOf(Looper.getMainLooper()).idle()

        assertNotNull(selected)
        assertTrue(selected!!.hasSpoiler)
        assertTrue(selected!!.showCaptionAboveMedia)
        assertTrue(selected!!.disableNotification)
        assertFalse(selected!!.isViewOnce)
        assertNull(selected!!.schedulingState)
    }

    @Test
    fun deliveryMenuPreservesActiveTogglesWhenSchedulingSend() {
        var selected: MediaDeliverySelection? = null
        dialogs.showMediaDeliveryMenu(
            chat = chat(ChatType.DIRECT),
            title = "Send Album (1 photo, 1 video)",
            normalLabel = "Send Album Now",
            allowSpoiler = true,
            allowCaptionAbove = true,
            captionPreview = "Later",
        ) { selected = it }
        shadowOf(Looper.getMainLooper()).idle()

        val deliveryDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        clickMenuOption(deliveryDialog, 1) // Spoiler ON
        clickMenuOption(deliveryDialog, 2) // Caption Above Media ON
        clickMenuOption(deliveryDialog, 3) // Send Silently ON
        clickMenuOption(deliveryDialog, 4) // Schedule Send...

        val scheduleDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        clickMenuOption(scheduleDialog, 0) // In 10 minutes

        assertNotNull(selected)
        assertTrue(selected!!.hasSpoiler)
        assertTrue(selected!!.showCaptionAboveMedia)
        assertTrue(selected!!.disableNotification)
        assertTrue(selected!!.schedulingState is TdApi.MessageSchedulingStateSendAtDate)
    }

    @Test
    fun deliveryMenuHidesViewOnceForSecretChatAndHidesCaptionAboveWhenEmpty() {
        dialogs.showMediaDeliveryMenu(
            chat = chat(ChatType.DIRECT, isSecret = true),
            title = "Send Photo",
            normalLabel = "📷 Send Photo",
            allowSpoiler = true,
            allowViewOnce = true,
            allowCaptionAbove = false,
        ) {}
        shadowOf(Looper.getMainLooper()).idle()

        val dialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val labels = visibleMenuLabels(dialog)
        assertFalse(labels.contains("View Once"))
        assertFalse(labels.contains("Caption Above Media"))
    }

    @Test
    fun schedulePickerShowsSendWhenOnlineOnlyForNonSecretDirectChat() {
        var selectedState: TdApi.MessageSchedulingState? = null
        dialogs.showScheduleTimePickerMenu(chat(ChatType.DIRECT)) { selectedState = it }
        shadowOf(Looper.getMainLooper()).idle()

        val directDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val directLabels = visibleMenuLabels(directDialog)
        val onlineIndex = directLabels.indexOfFirst { it.contains("Send when online") }
        assertTrue("Expected Send when online option in direct chat", onlineIndex >= 0)

        clickMenuOption(directDialog, onlineIndex)
        assertTrue(selectedState is TdApi.MessageSchedulingStateSendWhenOnline)

        ShadowDialog.reset()
        dialogs.showScheduleTimePickerMenu(chat(ChatType.GROUP)) {}
        shadowOf(Looper.getMainLooper()).idle()
        val groupDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertFalse(visibleMenuLabels(groupDialog).any { it.contains("Send when online") })

        ShadowDialog.reset()
        dialogs.showScheduleTimePickerMenu(chat(ChatType.DIRECT, isSecret = true)) {}
        shadowOf(Looper.getMainLooper()).idle()
        val secretDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertFalse(visibleMenuLabels(secretDialog).any { it.contains("Send when online") })
    }

    @Test
    fun cancellingDeliveryOrScheduleMenuInvokesOnCancel() {
        var cancelled = 0
        dialogs.showMediaDeliveryMenu(
            chat = chat(ChatType.DIRECT),
            title = "Send Album",
            normalLabel = "🖼️ Send Album",
            allowSpoiler = false,
            onCancel = { cancelled++ },
        ) {}
        shadowOf(Looper.getMainLooper()).idle()

        val deliveryDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        clickMenuOption(deliveryDialog, 2)
        val scheduleDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        scheduleDialog.onBackPressedDispatcher.onBackPressed()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, cancelled)
    }

    private fun awaitCondition(condition: () -> Boolean) {
        repeat(100) {
            shadowOf(Looper.getMainLooper()).idle()
            if (condition()) return
            Thread.sleep(10)
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun videoPickerShowsImmediatelyAndUpdatesAsyncWhenScanCompletes() {
        val gate = CompletableDeferred<List<File>>()
        dialogs.scanRecentVideos = { _, _ -> gate.await() }

        dialogs.showSendVideoOrGifPicker(chat(ChatType.DIRECT))
        shadowOf(Looper.getMainLooper()).idle()

        val dialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertTrue(dialog.isShowing)
        assertEquals(
            listOf("📂 Browse System Videos / GIFs...", "⏳ Loading recent videos..."),
            visibleMenuLabels(dialog),
        )

        gate.complete(listOf(File("/tmp/clip.mp4"), File("/tmp/dance.gif")))
        awaitCondition { visibleMenuLabels(dialog).any { it.contains("clip.mp4") } }

        assertEquals(
            listOf("📂 Browse System Videos / GIFs...", "📹 clip.mp4", "🎞️ dance.gif"),
            visibleMenuLabels(dialog),
        )
    }

    @Test
    fun videoPickerCancelsInFlightScanWhenDismissed() {
        val started = CountDownLatch(1)
        val cancelled = AtomicBoolean(false)
        val gate = CompletableDeferred<List<File>>()
        dialogs.scanRecentVideos = { _, _ ->
            started.countDown()
            try {
                gate.await()
            } catch (e: CancellationException) {
                cancelled.set(true)
                throw e
            }
        }

        dialogs.showSendVideoOrGifPicker(chat(ChatType.DIRECT))
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(started.await(2, TimeUnit.SECONDS))

        val dialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        dialog.dismiss()
        awaitCondition { cancelled.get() }

        assertTrue(cancelled.get())
        assertFalse(dialog.isShowing)
    }

    @Test
    fun deliveryMenuSendWithoutCompressionClearsAndDisablesIncompatibleToggles() {
        var selected: MediaDeliverySelection? = null
        dialogs.showMediaDeliveryMenu(
            chat = chat(ChatType.DIRECT),
            title = "Send Photo",
            normalLabel = "📷 Send Photo",
            allowSpoiler = true,
            allowViewOnce = true,
            allowCaptionAbove = true,
            allowUncompressed = true,
            captionPreview = "Grocery receipt",
        ) { selected = it }
        shadowOf(Looper.getMainLooper()).idle()

        val dialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val initialLabels = visibleMenuLabels(dialog)
        assertEquals(
            listOf(
                "📷 Send Photo",
                "Send Without Compression",
                "Hide with Spoiler",
                "Caption Above Media",
                "Send Silently",
                "View Once",
                "Schedule Send...",
            ),
            initialLabels,
        )
        assertTrue("Menu must fit on page 1 (<= 9 rows)", initialLabels.size <= 9)

        // Turn ON Spoiler (2), Caption Above Media (3), Send Silently (4), View Once (5)
        clickMenuOption(dialog, 2)
        clickMenuOption(dialog, 3)
        clickMenuOption(dialog, 4)
        clickMenuOption(dialog, 5)

        // Toggle Send Without Compression ON (index 1)
        clickMenuOption(dialog, 1)
        assertEquals("Send Without Compression", visibleMenuLabels(dialog)[0])
        assertEquals(
            "Original quality file; spoiler and view once disabled.",
            dialog.findViewById<TextView>(R.id.tv_menu_subhint)?.text?.toString(),
        )

        // Clicking disabled incompatible toggles should have no effect
        clickMenuOption(dialog, 2)
        clickMenuOption(dialog, 3)
        clickMenuOption(dialog, 5)

        // Confirm with LSK Send
        dialog.findViewById<TextView>(R.id.tv_softkey_left)?.performClick()
        shadowOf(Looper.getMainLooper()).idle()

        assertNotNull(selected)
        assertTrue(selected!!.sendWithoutCompression)
        assertTrue(selected!!.disableNotification)
        assertFalse(selected!!.hasSpoiler)
        assertFalse(selected!!.showCaptionAboveMedia)
        assertFalse(selected!!.isViewOnce)
    }

    @Test
    fun deliveryMenuHidesSendWithoutCompressionForNonMediaMenus() {
        dialogs.showMediaDeliveryMenu(
            chat = chat(ChatType.DIRECT),
            title = "Send Poll",
            normalLabel = "📊 Send Poll",
            allowSpoiler = false,
        ) {}
        shadowOf(Looper.getMainLooper()).idle()

        val dialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertFalse(visibleMenuLabels(dialog).contains("Send Without Compression"))
    }

    @Test
    fun formatMediaDeliveryToastDescribesUncompressedSends() {
        assertEquals(
            "Sending photo without compression: receipt.png",
            formatMediaDeliveryToast("photo", "receipt.png", MediaDeliverySelection(sendWithoutCompression = true)),
        )
        assertEquals(
            "Sending video silently without compression: clip.mp4",
            formatMediaDeliveryToast(
                "video",
                "clip.mp4",
                MediaDeliverySelection(disableNotification = true, sendWithoutCompression = true),
            ),
        )
        assertEquals(
            "Scheduling photo without compression…",
            formatMediaDeliveryToast(
                "photo",
                null,
                MediaDeliverySelection(
                    schedulingState = TdApi.MessageSchedulingStateSendAtDate(123456, 0),
                    sendWithoutCompression = true,
                ),
            ),
        )
    }
}
