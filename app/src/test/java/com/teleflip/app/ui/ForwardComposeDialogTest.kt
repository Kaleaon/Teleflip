// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.telegram.ChatOpsFlow
import com.teleflip.app.telegram.TelegramFeatures
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.anyInt
import org.mockito.Mockito.anyLong
import org.mockito.Mockito.anyString
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.io.FileOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w320dp-h533dp-hdpi", application = Application::class)
class ForwardComposeDialogTest {
    private fun createActivity(): AppCompatActivity {
        ApplicationProvider.getApplicationContext<Application>().setTheme(R.style.Theme_TeleFlip)
        return Robolectric.buildActivity(AppCompatActivity::class.java).setup().get().apply {
            setTheme(R.style.Theme_TeleFlip)
        }
    }

    private fun chat(
        id: Long,
        title: String,
        type: ChatType = ChatType.DIRECT,
    ): ChatModel =
        ChatModel(
            id = id,
            title = title,
            lastMessage = "",
            time = "",
            unreadCount = 0,
            chatType = type,
            avatarLetters = title.take(1),
        )

    private fun message(
        id: Long,
        chatId: Long,
        mediaType: MediaType = MediaType.NONE,
        caption: String = "",
    ): MessageModel =
        MessageModel(
            id = id,
            chatId = chatId,
            senderName = "Alice",
            text = "Hello",
            time = "10:00",
            isOutbound = false,
            mediaType = mediaType,
            mediaCaption = caption,
        )

    @Test
    fun commentNormalizationAndHeaderSummaryFormatting() {
        assertEquals("", ForwardComposeDialog.normalizeComment("   \n\t  "))
        assertEquals("See Friday", ForwardComposeDialog.normalizeComment("  See Friday \n "))
        val family = chat(1L, "Family", ChatType.GROUP)
        val work = chat(2L, "Work", ChatType.GROUP)
        val friends = chat(3L, "Friends", ChatType.GROUP)
        assertEquals("Forward to Family", ForwardComposeDialog.formatHeader(listOf(family)))
        assertEquals("Forward to 2 chats", ForwardComposeDialog.formatHeader(listOf(family, work)))
        assertEquals("2 messages • Family, Work", ForwardComposeDialog.formatSummary("2 messages", listOf(family, work)))
        assertEquals(
            "2 messages • Family, Work +1",
            ForwardComposeDialog.formatSummary("2 messages", listOf(family, work, friends)),
        )
    }

    @Test
    fun summaryFormattingReportsCommentPartialFailures() {
        val c1 = chat(1L, "Family")
        val c2 = chat(2L, "Work")

        val singleCommentFail = ChatPickerPolicy.formatForwardSummary(1, listOf(c1), succeeded = 1, failed = 0, commentFailed = 1)
        assertEquals("Forwarded to Family (comment failed)", singleCommentFail.first)
        assertTrue(singleCommentFail.second)

        val multiPartial = ChatPickerPolicy.formatForwardSummary(2, listOf(c1, c2), succeeded = 2, failed = 0, commentFailed = 1)
        assertEquals("Forwarded 2 messages to 2 chats; 1 comment failed", multiPartial.first)
        assertTrue(multiPartial.second)

        val multiBothFailed = ChatPickerPolicy.formatForwardSummary(1, listOf(c1, c2), succeeded = 1, failed = 1, commentFailed = 2)
        assertEquals("Forwarded to 1 chats, 1 failed; 2 comments failed", multiBothFailed.first)
        assertTrue(multiBothFailed.second)

        val storyCommentFail = formatStoryForwardSummary(listOf(c1, c2), succeeded = 2, failed = 0, lastError = null, commentFailed = 1)
        assertEquals("Story forwarded to 2 chats; 1 comment failed", storyCommentFail.first)
        assertTrue(storyCommentFail.second)
    }

    @Test
    fun dialogHidesTogglesConditionallyTraversesFocusAndHandlesKeypadKeys() {
        val activity = createActivity()
        val targetChats = listOf(chat(1L, "Family", ChatType.GROUP), chat(2L, "Work", ChatType.GROUP))
        var capturedResult: ForwardComposeResult? = null
        val dialog =
            ForwardComposeDialog(
                context = activity,
                config =
                    ForwardComposeConfig(
                        targetChats = targetChats,
                        payloadSummary = "2 messages",
                        showSenderToggle = true,
                        showCaptionToggle = true,
                        onSend = { capturedResult = it },
                    ),
            )
        dialog.show()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals("Forward to 2 chats", dialog.findViewById<TextView>(R.id.tv_forward_compose_title).text.toString())
        assertEquals("2 messages • Family, Work", dialog.findViewById<TextView>(R.id.tv_forward_compose_summary).text.toString())
        assertEquals(View.VISIBLE, dialog.rowHideSender.visibility)
        assertEquals(View.VISIBLE, dialog.rowRemoveCaption.visibility)
        assertTrue(dialog.etComment.hasFocus())
        assertEquals("Edit", dialog.findViewById<TextView>(R.id.tv_softkey_center).text.toString())
        assertEquals("Send", dialog.findViewById<TextView>(R.id.tv_softkey_left).text.toString())
        assertEquals("Back", dialog.findViewById<TextView>(R.id.tv_softkey_right).text.toString())

        // # switches T9 case mode
        val initialMode = dialog.engine!!.currentMode
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_POUND))
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue("Expected # to switch T9 input mode", dialog.engine!!.currentMode != initialMode)

        // * opens SymbolsDialog
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR))
        shadowOf(Looper.getMainLooper()).idle()
        val symbolsDialog = ShadowDialog.getLatestDialog() as? SymbolsDialog
        assertNotNull("Expected * to open SymbolsDialog", symbolsDialog)
        symbolsDialog!!.dismiss()
        shadowOf(Looper.getMainLooper()).idle()

        // D-pad down moves focus to Hide Sender Name and updates center softkey to Toggle
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN))
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(dialog.rowHideSender.hasFocus())
        assertEquals("Toggle", dialog.findViewById<TextView>(R.id.tv_softkey_center).text.toString())

        // Center key toggles Hide Sender Name
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
        shadowOf(Looper.getMainLooper()).idle()

        // D-pad down moves to Remove Caption and toggles it
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN))
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(dialog.rowRemoveCaption.hasFocus())
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
        shadowOf(Looper.getMainLooper()).idle()

        // D-pad up returns to Hide Sender Name
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP))
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(dialog.rowHideSender.hasFocus())

        dialog.etComment.setText("  Check Friday schedule  ")
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT))
        shadowOf(Looper.getMainLooper()).idle()

        assertNotNull(capturedResult)
        assertEquals("Check Friday schedule", capturedResult!!.comment)
        assertTrue(capturedResult!!.sendCopy)
        assertTrue(capturedResult!!.removeCaption)

        // RSK Back dismisses and triggers onCancel without calling onSend
        var cancelled = false
        var sentAfterCancel = false
        val cancelDialog =
            ForwardComposeDialog(
                context = activity,
                config =
                    ForwardComposeConfig(
                        targetChats = targetChats,
                        payloadSummary = "1 message",
                        showSenderToggle = false,
                        showCaptionToggle = false,
                        onSend = { sentAfterCancel = true },
                        onCancel = { cancelled = true },
                    ),
            )
        cancelDialog.show()
        shadowOf(Looper.getMainLooper()).idle()
        cancelDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT))
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(cancelled)
        assertFalse(sentAfterCancel)
    }

    @Test
    fun singleForwardSendsCommentBeforeForwardAndPreservesEmptyCommentBypass() {
        val activity = createActivity()
        val manager = mock(TelegramManager::class.java)
        val source = chat(10L, "Source")
        val targetA = chat(20L, "Family")
        val targetB = chat(30L, "Work")
        `when`(manager.chats).thenReturn(MutableStateFlow(listOf(source, targetA, targetB)))

        val events = mutableListOf<String>()
        doAnswer { invocation ->
            val chatId = invocation.getArgument<Long>(0)
            val text = invocation.getArgument<String>(1)
            val cb = invocation.getArgument<(Boolean, String?) -> Unit>(2)
            events.add("comment:$chatId:$text")
            // Simulate comment failing for Work (30L)
            cb(chatId == 20L, if (chatId == 30L) "Comment blocked" else null)
            Unit
        }.`when`(manager).sendForwardComment(anyLong(), anyString(), anyKotlin())

        doAnswer { invocation ->
            val destId = invocation.getArgument<Long>(1)
            val cb = invocation.getArgument<(Boolean) -> Unit>(5)
            events.add("forward:$destId")
            cb(true)
            Unit
        }.`when`(manager).forwardMessage(
            eqKotlin(10L),
            anyLong(),
            eqKotlin(101L),
            eqKotlin(false),
            eqKotlin(false),
            anyKotlin(),
        )

        var capturedConfig: ChatPickerConfig? = null
        val notifications = mutableListOf<Pair<String, Boolean>>()
        val dialogs =
            ForwardSaveDialogs(
                activity = activity,
                telegramManager = manager,
                notify = { msg, err -> notifications.add(msg to err) },
                host =
                    object : ForwardSaveHost {
                        override fun showChatPickerDialog(config: ChatPickerConfig) {
                            capturedConfig = config
                        }

                        override fun withDownloadedMedia(
                            msg: MessageModel,
                            onReady: (MessageModel) -> Unit,
                        ) = onReady(msg)

                        override fun activeChatTitle(): String = "Source"
                    },
            )

        dialogs.showForwardDialog(message(101L, 10L))
        capturedConfig!!.onChatsChosen(listOf(targetA, targetB))
        shadowOf(Looper.getMainLooper()).idle()

        val composeDialog = ShadowDialog.getLatestDialog() as ForwardComposeDialog
        assertEquals(View.GONE, composeDialog.rowRemoveCaption.visibility)
        composeDialog.etComment.setText("  FYI team  ")
        composeDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT))
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(
            listOf("comment:20:FYI team", "forward:20", "comment:30:FYI team", "forward:30"),
            events,
        )
        assertEquals(1, notifications.size)
        assertEquals("Forwarded to 2 chats; 1 comment failed", notifications.first().first)
        assertTrue(notifications.first().second)

        // Blank comment bypasses sendForwardComment completely
        events.clear()
        notifications.clear()
        dialogs.showForwardDialog(message(101L, 10L))
        capturedConfig!!.onChatsChosen(listOf(targetA))
        shadowOf(Looper.getMainLooper()).idle()
        val blankDialog = ShadowDialog.getLatestDialog() as ForwardComposeDialog
        blankDialog.etComment.setText("   ")
        blankDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT))
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(listOf("forward:20"), events)
        assertEquals("Forwarded to Family", notifications.first().first)
        assertFalse(notifications.first().second)
    }

    @Test
    fun batchForwardAndStoryForwardSequenceCommentBeforeForward() {
        val activity = createActivity()
        val manager = mock(TelegramManager::class.java)
        val features = mock(TelegramFeatures::class.java)
        `when`(manager.features).thenReturn(features)
        val targetA = chat(20L, "Family")
        `when`(manager.chats).thenReturn(MutableStateFlow(listOf(chat(10L, "Source"), targetA)))

        val events = mutableListOf<String>()
        doAnswer { invocation ->
            val chatId = invocation.getArgument<Long>(0)
            val text = invocation.getArgument<String>(1)
            val cb = invocation.getArgument<(Boolean, String?) -> Unit>(2)
            events.add("comment:$chatId:$text")
            cb(true, null)
            Unit
        }.`when`(manager).sendForwardComment(anyLong(), anyString(), anyKotlin())

        doAnswer { invocation ->
            val destId = invocation.getArgument<Long>(1)
            val cb = invocation.getArgument<(Result<TdApi.Messages>) -> Unit>(5)
            events.add("batchForward:$destId")
            cb(Result.success(TdApi.Messages(2, arrayOfNulls(2))))
            Unit
        }.`when`(features).forward(eqKotlin(10L), anyLong(), anyKotlin(), eqKotlin(false), eqKotlin(false), anyKotlin())

        doAnswer { invocation ->
            val destId = invocation.getArgument<Long>(0)
            val cb = invocation.getArgument<(Boolean, String?) -> Unit>(3)
            events.add("storyForward:$destId")
            cb(true, null)
            Unit
        }.`when`(manager).forwardStory(anyLong(), anyLong(), anyInt(), anyKotlin())

        var capturedConfig: ChatPickerConfig? = null
        val notifications = mutableListOf<Pair<String, Boolean>>()
        val dialogs =
            ForwardSaveDialogs(
                activity = activity,
                telegramManager = manager,
                notify = { msg, err -> notifications.add(msg to err) },
                host =
                    object : ForwardSaveHost {
                        override fun showChatPickerDialog(config: ChatPickerConfig) {
                            capturedConfig = config
                        }

                        override fun withDownloadedMedia(
                            msg: MessageModel,
                            onReady: (MessageModel) -> Unit,
                        ) = onReady(msg)

                        override fun activeChatTitle(): String = "Source"
                    },
            )

        dialogs.showBatchForwardDialog(
            10L,
            listOf(message(1L, 10L, MediaType.PHOTO, "Trip pic"), message(2L, 10L)),
        )
        capturedConfig!!.onChatsChosen(listOf(targetA))
        shadowOf(Looper.getMainLooper()).idle()

        val batchCompose = ShadowDialog.getLatestDialog() as ForwardComposeDialog
        assertEquals(View.VISIBLE, batchCompose.rowRemoveCaption.visibility)
        batchCompose.etComment.setText("Photos from today")
        batchCompose.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT))
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(listOf("comment:20:Photos from today", "batchForward:20"), events)

        // Story forward sequencing
        events.clear()
        var storyPickerConfig: ChatPickerConfig? = null
        val storyHost =
            StoryFeatureHost(
                activity = activity,
                telegramManager = manager,
                notify = { message, isError -> notifications.add(message to isError) },
                showChatPickerDialog = { config -> storyPickerConfig = config },
                openStoryListEntry = { _, _, _, _ -> },
                deleteStoryCacheFile = { _ -> },
            )
        showForwardStoryDialog(storyHost, storyPosterChatId = 100L, storyId = 7)
        assertEquals("Next", storyPickerConfig!!.confirmLabel)
        storyPickerConfig!!.onChatsChosen(listOf(targetA))
        shadowOf(Looper.getMainLooper()).idle()

        val storyCompose = ShadowDialog.getLatestDialog() as ForwardComposeDialog
        storyCompose.etComment.setText("Look at this")
        storyCompose.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT))
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(listOf("comment:20:Look at this", "storyForward:20"), events)
    }

    @Test
    fun chatOpsSendForwardCommentSendsWithoutClearingDraftAndSkipsBlank() {
        val mockClient = mock(Client::class.java)
        val sentRequests = mutableListOf<TdApi.Function<*>>()
        doAnswer { invocation ->
            val req = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler>(1)
            sentRequests.add(req)
            handler.onResult(TdApi.Message())
            Unit
        }.`when`(mockClient).send(anyKotlin(), anyKotlin())

        val appContext = ApplicationProvider.getApplicationContext<Application>()
        val flow =
            ChatOpsFlow(
                scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
                tdClient = { mockClient },
                context = appContext,
                resultHandler = Client.ResultHandler { },
                tag = "Test",
                messages = MutableStateFlow(emptyMap()),
                mutateChat = { _, _ -> false },
            )

        // Blank text must not invoke TDLib client
        var blankOk: Boolean? = null
        flow.sendForwardComment(42L, "   ") { ok, _ -> blankOk = ok }
        assertEquals(true, blankOk)
        verify(mockClient, never()).send(anyKotlin(), anyKotlin())

        // Non-blank sends TdApi.SendMessage with clearDraft = false
        var sentOk: Boolean? = null
        flow.sendForwardComment(42L, "  Hello there  ") { ok, _ -> sentOk = ok }
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(true, sentOk)
        assertEquals(1, sentRequests.size)
        val sendMsg = sentRequests.first() as TdApi.SendMessage
        assertEquals(42L, sendMsg.chatId)
        val inputText = sendMsg.inputMessageContent as TdApi.InputMessageText
        assertEquals("Hello there", inputText.text.text)
        assertFalse("Forward comment must not clear destination chat draft", inputText.clearDraft)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun dialogFitsCompactFlipPhoneViewportsWithVisibleSoftkeyBar() {
        val activity = createActivity()
        val targetChats = listOf(chat(1L, "Family", ChatType.GROUP), chat(2L, "Work", ChatType.GROUP))
        val dialog =
            ForwardComposeDialog(
                context = activity,
                config =
                    ForwardComposeConfig(
                        targetChats = targetChats,
                        payloadSummary = "2 messages",
                        showSenderToggle = true,
                        showCaptionToggle = true,
                        initialRemoveCaption = true,
                        onSend = {},
                    ),
            )
        dialog.show()
        shadowOf(Looper.getMainLooper()).idle()
        dialog.etComment.setText("Check the schedule for Friday")
        dialog.etComment.setSelection(dialog.etComment.text.length)

        val root = dialog.window!!.decorView
        val capture = System.getenv("CAPTURE_FORWARD_SCREENSHOTS") == "1"
        listOf(240 to 320, 320 to 480).forEach { (width, height) ->
            root.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
            )
            root.layout(0, 0, width, height)
            val softkeyBar = dialog.findViewById<View>(R.id.softkey_bar)
            assertNotNull(softkeyBar)
            assertTrue("Softkey bar must have positive height at ${width}x$height", softkeyBar.height > 0)
            assertTrue("Softkey bar must stay inside viewport at ${width}x$height", softkeyBar.bottom <= height)
            if (capture) {
                val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                root.draw(Canvas(bmp))
                FileOutputStream(File("/tmp/forward_compose_${width}x$height.png")).use { out ->
                    bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
            }
        }
        dialog.dismiss()
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> anyKotlin(): T {
        org.mockito.Mockito.any<T>()
        return null as T
    }

    private fun <T> eqKotlin(value: T): T {
        org.mockito.Mockito.eq(value)
        return value
    }
}
