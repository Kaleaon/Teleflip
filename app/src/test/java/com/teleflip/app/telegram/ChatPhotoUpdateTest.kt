// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import android.content.Context
import android.content.SharedPreferences
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyBoolean
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.atLeastOnce
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`

/**
 * Chat-photo update wiring (Joe-reported pic bug, Dec 4 2026: "Pic uuid
 * or whatever in teleflip needs fixed"). TDLib sends UpdateChatPhoto
 * when a contact or group changes its profile photo; TeleFlip had no
 * handler for it, so the stale avatar survived until the next full
 * chat-list reload. Drives the real [TelegramManager] with a mocked
 * context and a mocked TDLib client: the update must re-fetch the chat
 * (GetChat) and the fresh snapshot must replace the avatar.
 * Run via recompile-tests.sh + run-one-suite.sh (joint app+test
 * compile; needs Mockito + the mockable android jar).
 */
class ChatPhotoUpdateTest {
    @Rule
    @JvmField
    val folder = TemporaryFolder()

    private lateinit var mockContext: Context
    private lateinit var mockPrefs: SharedPreferences
    private lateinit var mockEditor: SharedPreferences.Editor
    private lateinit var mockClient: Client
    private val prefStorage = mutableMapOf<String, Any>()

    @Before
    fun setUp() {
        mockContext = mock(Context::class.java)
        mockPrefs = mock(SharedPreferences::class.java)
        mockEditor = mock(SharedPreferences.Editor::class.java)
        mockClient = mock(Client::class.java)
        prefStorage.clear()

        `when`(mockContext.getSharedPreferences(anyString(), anyInt())).thenReturn(mockPrefs)
        `when`(mockPrefs.edit()).thenReturn(mockEditor)
        `when`(mockEditor.putInt(anyString(), anyInt())).thenAnswer {
            prefStorage[it.getArgument(0)] = it.getArgument(1)
            mockEditor
        }
        `when`(mockEditor.putString(anyString(), anyString())).thenAnswer {
            prefStorage[it.getArgument(0)] = it.getArgument(1)
            mockEditor
        }
        `when`(mockEditor.putLong(anyString(), anyLong())).thenAnswer {
            prefStorage[it.getArgument(0)] = it.getArgument(1)
            mockEditor
        }
        `when`(mockEditor.putBoolean(anyString(), anyBoolean())).thenAnswer {
            prefStorage[it.getArgument(0)] = it.getArgument(1)
            mockEditor
        }
        `when`(mockEditor.putStringSet(anyString(), any())).thenAnswer {
            @Suppress("UNCHECKED_CAST")
            prefStorage[it.getArgument(0)] = (it.getArgument(1) as? Set<String>)?.toSet() ?: emptySet<String>()
            mockEditor
        }
        `when`(mockPrefs.getStringSet(anyString(), any())).thenAnswer {
            @Suppress("UNCHECKED_CAST")
            (prefStorage[it.getArgument(0)] as? Set<String>) ?: (it.getArgument(1) as? Set<String>)
        }
        `when`(mockPrefs.getString(anyString(), any())).thenAnswer {
            (prefStorage[it.getArgument(0)] as? String) ?: (it.getArgument(1) as? String)
        }
        `when`(mockEditor.remove(anyString())).thenAnswer {
            prefStorage.remove(it.getArgument(0))
            mockEditor
        }
    }

    private fun manager() = TelegramManager(mockContext).also { it.setTdClientForTesting(mockClient) }

    private fun file(
        id: Int,
        path: String = "",
        complete: Boolean = false,
    ) = TdApi.File().apply {
        this.id = id
        local =
            TdApi.LocalFile().apply {
                this.path = path
                isDownloadingCompleted = complete
                canBeDownloaded = true
            }
    }

    private fun chatPhoto(file: TdApi.File) =
        TdApi.ChatPhotoInfo().apply {
            small = file
            big = file
        }

    private fun chat(
        id: Long,
        photoFile: TdApi.File?,
    ) = TdApi.Chat().apply {
        this.id = id
        title = "Pic Chat"
        unreadCount = 0
        type = TdApi.ChatTypePrivate()
        photo = photoFile?.let { chatPhoto(it) }
    }

    /** Answer every GetChat for [chatId] with a fresh snapshot carrying [photoFile]. */
    private fun answerGetChat(
        chatId: Long,
        photoFile: TdApi.File?,
    ) {
        doAnswer { invocation ->
            val req = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler>(1)
            if (req is TdApi.GetChat && req.chatId == chatId) {
                handler.onResult(chat(chatId, photoFile))
            }
            null
        }.`when`(mockClient).send(any(), any())
    }

    private fun capturedFunctions(): List<TdApi.Function<*>> {
        val captor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        verify(mockClient, atLeastOnce()).send(captor.capture(), any())
        @Suppress("UNCHECKED_CAST")
        return captor.allValues as List<TdApi.Function<*>>
    }

    @Test
    fun photoUpdateRefetchesChatAndReplacesAvatar() {
        val m = manager()
        m.onResult(chat(101L, file(111)))
        Thread.sleep(300)
        assertEquals(
            111,
            m.chats.value
                .find { it.id == 101L }
                ?.avatarFileId,
        )

        val newPhoto = folder.newFile("new-avatar.jpg")
        answerGetChat(101L, file(222, newPhoto.absolutePath, complete = true))

        m.onResult(TdApi.UpdateChatPhoto(101L, chatPhoto(file(222))))
        Thread.sleep(300)

        val updated = m.chats.value.find { it.id == 101L }
        assertNotNull(updated)
        assertEquals(222, updated?.avatarFileId)
        assertEquals(newPhoto.absolutePath, updated?.avatarPath)
        assertTrue(
            capturedFunctions()
                .filterIsInstance<TdApi.GetChat>()
                .any { it.chatId == 101L },
        )
    }

    @Test
    fun photoUpdateForUnknownChatCreatesModelFromRefetch() {
        val m = manager()
        val newPhoto = folder.newFile("unknown-avatar.jpg")
        answerGetChat(202L, file(333, newPhoto.absolutePath, complete = true))

        m.onResult(TdApi.UpdateChatPhoto(202L, chatPhoto(file(333))))
        Thread.sleep(300)

        val created = m.chats.value.find { it.id == 202L }
        assertNotNull(created)
        assertEquals(333, created?.avatarFileId)
        assertEquals(newPhoto.absolutePath, created?.avatarPath)
    }

    @Test
    fun photoUpdateWithoutClientDoesNotThrow() {
        val m = TelegramManager(mockContext)
        m.onResult(TdApi.UpdateChatPhoto(303L, chatPhoto(file(444))))
        Thread.sleep(300)
        assertTrue(m.chats.value.none { it.id == 303L })
    }
}
