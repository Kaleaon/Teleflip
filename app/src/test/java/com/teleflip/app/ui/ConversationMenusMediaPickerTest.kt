package com.teleflip.app.ui

import android.content.Intent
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
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
class ConversationMenusMediaPickerTest {
    private lateinit var controller: ActivityController<AppCompatActivity>
    private lateinit var activity: AppCompatActivity
    private lateinit var telegramManager: TelegramManager
    private lateinit var menus: ConversationMenus
    private var launchedDocumentPickerCount = 0

    @Before
    fun setUp() {
        controller = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume()
        activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)
        telegramManager = TelegramManager(activity)
        telegramManager.setConnectionStateForTesting("Ready")
        launchedDocumentPickerCount = 0
        val host =
            object : ConversationMenusHost {
                override fun refreshAfterTimerChange(updated: ChatModel) = Unit

                override fun pickerIntent(type: String): Intent = Intent(type)

                override fun launchStickerPicker(intent: Intent) = Unit

                override fun launchPhotoPicker(intent: Intent) = Unit

                override fun launchDocumentPicker(intent: Intent) {
                    launchedDocumentPickerCount++
                }

                override fun showBotCommands(chat: ChatModel) = Unit

                override fun initiateAudioCall(
                    userId: Long,
                    onResult: (Boolean, String?) -> Unit,
                ) = Unit
            }
        menus =
            ConversationMenus(
                activity = activity,
                telegramManager = telegramManager,
                notify = { _, _ -> },
                commitInputEngines = {},
                views = ConversationMenusViews(etComposeInput = { null }),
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

    private fun directChat(): ChatModel =
        ChatModel(
            id = 42L,
            title = "Chat",
            lastMessage = "",
            time = "",
            unreadCount = 0,
            chatType = ChatType.DIRECT,
            avatarLetters = "C",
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

    private fun awaitCondition(condition: () -> Boolean) {
        repeat(100) {
            shadowOf(Looper.getMainLooper()).idle()
            if (condition()) return
            Thread.sleep(10)
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun documentPickerShowsImmediatelyAndUpdatesAsyncWhenScanCompletes() {
        val gate = CompletableDeferred<List<File>>()
        menus.scanRecentAttachments = { _, _ -> gate.await() }

        menus.showSendMediaPicker(directChat(), isPhoto = false)
        shadowOf(Looper.getMainLooper()).idle()

        val dialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertTrue(dialog.isShowing)
        assertEquals(
            listOf("📂 Browse System Files...", "⏳ Loading recent files..."),
            visibleMenuLabels(dialog),
        )

        gate.complete(listOf(File("/tmp/report.pdf"), File("/tmp/notes.txt")))
        awaitCondition { visibleMenuLabels(dialog).any { it.contains("report.pdf") } }

        assertEquals(
            listOf("📂 Browse System Files...", "📄 report.pdf", "📄 notes.txt"),
            visibleMenuLabels(dialog),
        )
    }

    @Test
    fun documentPickerCancelsInFlightScanWhenDismissed() {
        val started = CountDownLatch(1)
        val cancelled = AtomicBoolean(false)
        val gate = CompletableDeferred<List<File>>()
        menus.scanRecentAttachments = { _, _ ->
            started.countDown()
            try {
                gate.await()
            } catch (e: CancellationException) {
                cancelled.set(true)
                throw e
            }
        }

        menus.showSendMediaPicker(directChat(), isPhoto = false)
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(started.await(2, TimeUnit.SECONDS))

        val dialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        dialog.dismiss()
        awaitCondition { cancelled.get() }

        assertTrue(cancelled.get())
        assertFalse(dialog.isShowing)
    }

    @Test
    fun documentPickerKeepsSystemPickerOptionWhenScanReturnsEmpty() {
        val gate = CompletableDeferred<List<File>>()
        menus.scanRecentAttachments = { _, _ -> gate.await() }

        menus.showSendMediaPicker(directChat(), isPhoto = false)
        shadowOf(Looper.getMainLooper()).idle()

        val dialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        gate.complete(emptyList())
        awaitCondition { visibleMenuLabels(dialog).size == 1 }

        assertEquals(listOf("📂 Browse System Files..."), visibleMenuLabels(dialog))

        val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)
        rv.measure(480, 640)
        rv.layout(0, 0, 480, 640)
        val adapter = rv.adapter!!
        val holder = adapter.createViewHolder(rv, adapter.getItemViewType(0))
        adapter.onBindViewHolder(holder, 0)
        holder.itemView.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, launchedDocumentPickerCount)
    }
}
