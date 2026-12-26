// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.app.Application
import android.os.Looper
import androidx.appcompat.app.AppCompatActivity
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.telegram.TelegramFeatures
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.flow.MutableStateFlow
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w320dp-h533dp-hdpi", application = Application::class)
class ForwardSaveMultiTargetTest {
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
        isSecret: Boolean = false,
    ): ChatModel =
        ChatModel(
            id = id,
            title = title,
            lastMessage = "",
            time = "",
            unreadCount = 0,
            chatType = type,
            avatarLetters = title.take(1),
            isSecretChat = isSecret,
        )

    private fun message(
        id: Long,
        chatId: Long,
    ): MessageModel =
        MessageModel(
            id = id,
            chatId = chatId,
            senderName = "Alice",
            text = "Hello",
            time = "10:00",
            isOutbound = false,
            mediaType = MediaType.NONE,
        )

    @Test
    fun singleForwardFansOutToMultipleRecipientsAndReportsPartialFailure() {
        val activity = createActivity()
        val manager = mock(TelegramManager::class.java)
        val sourceChat = chat(10L, "Source")
        val targetA = chat(20L, "Saved Messages")
        val targetB = chat(30L, "Weekend Hiking", ChatType.GROUP)
        `when`(manager.chats).thenReturn(MutableStateFlow(listOf(sourceChat, targetA, targetB)))

        val forwardedTo = mutableListOf<Long>()
        doAnswer { invocation ->
            val destId = invocation.getArgument<Long>(1)
            val cb = invocation.getArgument<(Boolean) -> Unit>(5)
            forwardedTo.add(destId)
            cb(destId == 20L)
            Unit
        }.`when`(manager).forwardMessage(
            eqKotlin(10L),
            anyLongKotlin(),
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
        assertNotNull(capturedConfig)
        assertEquals(listOf(20L, 30L), capturedConfig!!.chats.map { it.id })
        assertEquals("Next", capturedConfig!!.confirmLabel)

        capturedConfig!!.onChatsChosen(listOf(targetA, targetB))
        shadowOf(Looper.getMainLooper()).idle()

        val optionsDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull("Expected Forward Options dialog", optionsDialog)
        optionsDialog!!.onKeyDown(
            android.view.KeyEvent.KEYCODE_2,
            android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_2),
        )
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(listOf(20L, 30L), forwardedTo)
        assertEquals(1, notifications.size)
        assertEquals("Forwarded to 1 chats, 1 failed", notifications.first().first)
        assertTrue(notifications.first().second)
    }

    @Test
    fun batchForwardExcludesSecretChatsAndFansOutToAllSelectedTargets() {
        val activity = createActivity()
        val manager = mock(TelegramManager::class.java)
        val features = mock(TelegramFeatures::class.java)
        `when`(manager.features).thenReturn(features)

        val sourceChat = chat(10L, "Source")
        val secretChat = chat(15L, "Secret", isSecret = true)
        val targetA = chat(20L, "Saved Messages")
        val targetB = chat(30L, "Weekend Hiking", ChatType.GROUP)
        `when`(manager.chats).thenReturn(MutableStateFlow(listOf(sourceChat, secretChat, targetA, targetB)))

        val forwardedDests = mutableListOf<Long>()
        doAnswer { invocation ->
            val destId = invocation.getArgument<Long>(1)
            val cb = invocation.getArgument<(Result<TdApi.Messages>) -> Unit>(5)
            forwardedDests.add(destId)
            cb(Result.success(TdApi.Messages(2, arrayOfNulls(2))))
            Unit
        }.`when`(features).forward(
            eqKotlin(10L),
            anyLongKotlin(),
            anyKotlin(),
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

        dialogs.showBatchForwardDialog(10L, listOf(message(1L, 10L), message(2L, 10L)))
        assertNotNull(capturedConfig)
        assertTrue(capturedConfig!!.excludeSecretChats)
        assertEquals(listOf(20L, 30L), capturedConfig!!.chats.map { it.id })

        capturedConfig!!.onChatsChosen(listOf(targetA, targetB))
        shadowOf(Looper.getMainLooper()).idle()

        val optionsDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(optionsDialog)
        optionsDialog!!.onKeyDown(
            android.view.KeyEvent.KEYCODE_2,
            android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_2),
        )
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(listOf(20L, 30L), forwardedDests)
        assertEquals(1, notifications.size)
        assertEquals("Forwarded 2 messages to 2 chats", notifications.first().first)
        assertFalse(notifications.first().second)
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> anyKotlin(): T {
        org.mockito.Mockito.any<T>()
        return null as T
    }

    private fun anyLongKotlin(): Long {
        org.mockito.Mockito.anyLong()
        return 0L
    }

    private fun <T> eqKotlin(value: T): T {
        org.mockito.Mockito.eq(value)
        return value
    }
}
