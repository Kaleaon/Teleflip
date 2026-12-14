// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import android.content.Context
import android.content.SharedPreferences
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageStatus
import com.teleflip.app.storage.CachedChat
import com.teleflip.app.storage.CachedMessage
import com.teleflip.app.storage.ChatCacheStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import java.io.File

/**
 * Chat-cache wiring (Joe-reported 1.0.7 bug (b), Dec 3 2026): the
 * persistent cache core landed as pure code; this suite drives the
 * real [TelegramManager] with a mocked context and a store over a
 * temp dir. Restore must load saved chats + messages on a cold
 * start and never overwrite live data; the snapshot collectors
 * must write chats + messages back after the debounce, and an
 * empty chat list must never wipe a saved cache. Run via
 * recompile-tests.sh + run-one-suite.sh (joint app+test compile;
 * needs Mockito + the mockable android jar).
 */
class ChatCacheWiringTest {
    private lateinit var mockContext: Context
    private lateinit var mockPrefs: SharedPreferences
    private lateinit var mockEditor: SharedPreferences.Editor
    private lateinit var cacheDir: File

    @Before
    fun setUp() {
        mockContext = mock(Context::class.java)
        mockPrefs = mock(SharedPreferences::class.java)
        mockEditor = mock(SharedPreferences.Editor::class.java)

        `when`(mockContext.getSharedPreferences(anyString(), anyInt())).thenReturn(mockPrefs)
        `when`(mockPrefs.edit()).thenReturn(mockEditor)
        `when`(mockEditor.putInt(anyString(), anyInt())).thenReturn(mockEditor)
        `when`(mockEditor.putString(anyString(), anyString())).thenReturn(mockEditor)

        cacheDir =
            File.createTempFile("chatcache-wiring", "").apply {
                delete()
                mkdirs()
            }
    }

    @After
    fun tearDown() {
        cacheDir.deleteRecursively()
    }

    private fun manager() = TelegramManager(mockContext, chatCacheStoreFactory = { _, _ -> ChatCacheStore(cacheDir) })

    private fun store() = ChatCacheStore(cacheDir)

    private fun seedChats(): List<ChatModel> =
        listOf(
            ChatModel(101L, "Group", "Hi", "10:00", 2, ChatType.GROUP, "G", isPinned = true, order = 7L),
            ChatModel(102L, "Alice", "Yo", "09:58", 0, ChatType.DIRECT, "A"),
        )

    private fun seedMessages(chatId: Long): List<MessageModel> =
        listOf(
            MessageModel(801L, chatId, "Alice", "First", "10:01", false, MessageStatus.READ),
            MessageModel(802L, chatId, "Me", "Second", "10:02", true, MessageStatus.READ),
        )

    // --- Restore ---

    @Test
    fun restoreLoadsSavedChatsAndMessages() {
        val chats = seedChats()
        val messages = seedMessages(101L)
        store().saveChats(chats.map { CachedChat.fromModel(it) })
        store().saveMessages(101L, messages.map { CachedMessage.fromModel(it) })

        val manager = manager()
        manager.restoreChatCache()

        assertEquals(chats, manager.chats.value)
        assertEquals(messages, manager.messages.value[101L])
    }

    @Test
    fun restoreBoundsRestoredMessages() {
        // Startup/heap bound (Dec 12 2026): only the first
        // RESTORE_MESSAGE_CHAT_LIMIT chats get messages back,
        // each capped at the tail limit; the chat list itself
        // restores whole.
        val chats =
            (1..20).map { i ->
                ChatModel(i.toLong(), "Chat $i", "Hi", "10:00", 0, ChatType.GROUP, "G")
            }
        store().saveChats(chats.map { CachedChat.fromModel(it) })
        for (chat in chats) {
            val msgs =
                (1..80).map { j ->
                    MessageModel(j.toLong(), chat.id, "A", "m$j", "10:01", false, MessageStatus.READ)
                }
            store().saveMessages(chat.id, msgs.map { CachedMessage.fromModel(it) })
        }

        val manager = manager()
        manager.restoreChatCache()

        assertEquals(20, manager.chats.value.size)
        assertEquals(TelegramManager.RESTORE_MESSAGE_CHAT_LIMIT, manager.messages.value.size)
        assertEquals(
            TelegramManager.RESTORE_MESSAGE_PER_CHAT_LIMIT,
            manager.messages.value[1L]?.size,
        )
        // Tail, not head: the newest cached message survives.
        assertEquals(80L, manager.messages.value.getValue(1L).last().id)
        assertFalse(manager.messages.value.containsKey(20L))
    }

    @Test
    fun restoreSkipsWhenLiveChatsPresent() {
        val live = listOf(ChatModel(201L, "Live", "Now", "11:00", 0, ChatType.GROUP, "L"))
        store().saveChats(seedChats().map { CachedChat.fromModel(it) })

        val manager = manager()
        manager.setChatsForTesting(live)
        manager.restoreChatCache()

        assertEquals(live, manager.chats.value)
        assertTrue(manager.messages.value.isEmpty())
    }

    @Test
    fun restoreRunsOnce() {
        val chats = seedChats()
        store().saveChats(chats.map { CachedChat.fromModel(it) })

        val manager = manager()
        manager.restoreChatCache()
        assertEquals(chats, manager.chats.value)

        val other = listOf(ChatModel(301L, "Other", "Later", "12:00", 0, ChatType.GROUP, "O"))
        manager.setChatsForTesting(other)
        manager.restoreChatCache()

        assertEquals(other, manager.chats.value)
    }

    @Test
    fun restoreWithEmptyCacheIsNoop() {
        val manager = manager()
        manager.restoreChatCache()
        assertTrue(manager.chats.value.isEmpty())
        assertTrue(manager.messages.value.isEmpty())
    }

    // --- Snapshot collectors ---

    @Test
    fun snapshotWritesChatsAfterDebounce() {
        val manager = manager()
        manager.chatCacheSnapshotDelayMs = 50L
        manager.startChatCacheSnapshotCollectors()

        val chats = seedChats()
        manager.setChatsForTesting(chats)
        Thread.sleep(400)

        val saved = store().loadChats().map { it.toModel() }
        assertEquals(chats, saved)
    }

    @Test
    fun emptyChatListNeverWipesSavedCache() {
        val chats = seedChats()
        store().saveChats(chats.map { CachedChat.fromModel(it) })

        val manager = manager()
        manager.chatCacheSnapshotDelayMs = 50L
        manager.startChatCacheSnapshotCollectors()
        manager.setChatsForTesting(emptyList())
        Thread.sleep(400)

        val saved = store().loadChats().map { it.toModel() }
        assertEquals(chats, saved)
    }

    @Test
    fun snapshotWritesMessagesAfterDebounce() {
        val manager = manager()
        manager.chatCacheSnapshotDelayMs = 50L
        manager.startChatCacheSnapshotCollectors()

        val messages = seedMessages(101L)
        manager.setMessagesForTesting(mapOf(101L to messages))
        Thread.sleep(400)

        val saved = store().loadMessages(101L).map { it.toModel() }
        assertEquals(messages, saved)
    }

    @Test
    fun snapshotWritesRestoredChatsBackUnchanged() {
        val chats = seedChats()
        store().saveChats(chats.map { CachedChat.fromModel(it) })

        val manager = manager()
        manager.chatCacheSnapshotDelayMs = 50L
        manager.restoreChatCache()
        manager.startChatCacheSnapshotCollectors()
        Thread.sleep(400)

        val saved = store().loadChats().map { it.toModel() }
        assertEquals(chats, saved)
    }

    // --- Media-cache cleaner guard ---

    @Test
    fun ownsEntryMatchesChatCacheNames() {
        assertTrue(ChatCacheStore.ownsEntry("chats.jsonl"))
        assertTrue(ChatCacheStore.ownsEntry("messages"))
        assertTrue(ChatCacheStore.ownsEntry("meta.json"))
        assertTrue(ChatCacheStore.ownsEntry("chatcache-acct2"))
        assertTrue(ChatCacheStore.ownsEntry("chatcache-acct3"))
        assertFalse(ChatCacheStore.ownsEntry("voice_recordings"))
        assertFalse(ChatCacheStore.ownsEntry("123.jsonl"))
    }

    @Test
    fun restoreTailOnLargeFixtureMatchesFullLoadTail() {
        val totalMessages = 5_000
        val chat = ChatModel(101L, "Busy Group", "Hi", "10:00", 0, ChatType.GROUP, "B")
        val cacheStore = store()
        cacheStore.saveChats(sequenceOf(CachedChat.fromModel(chat)))
        cacheStore.saveMessages(
            101L,
            (1..totalMessages).asSequence().map { idx ->
                CachedMessage.fromModel(
                    MessageModel(
                        idx.toLong(),
                        101L,
                        "Sender",
                        "Message body #$idx",
                        "10:01",
                        idx % 2 == 0,
                        MessageStatus.READ,
                    ),
                )
            },
        )

        val fullStartNs = System.nanoTime()
        val fullLoaded = cacheStore.loadMessages(101L)
        val fullElapsedMs = (System.nanoTime() - fullStartNs) / 1_000_000.0

        val tailStartNs = System.nanoTime()
        val tailLoaded = cacheStore.loadMessagesTail(101L, TelegramManager.RESTORE_MESSAGE_PER_CHAT_LIMIT)
        val tailElapsedMs = (System.nanoTime() - tailStartNs) / 1_000_000.0

        println(
            "ChatCache 5000-line fixture: loadMessages decoded=${fullLoaded.size} in %.2f ms; "
                .format(fullElapsedMs) +
                "loadMessagesTail decoded=${tailLoaded.size} in %.2f ms".format(tailElapsedMs),
        )

        assertEquals(totalMessages, fullLoaded.size)
        assertEquals(TelegramManager.RESTORE_MESSAGE_PER_CHAT_LIMIT, tailLoaded.size)
        assertEquals(fullLoaded.takeLast(TelegramManager.RESTORE_MESSAGE_PER_CHAT_LIMIT), tailLoaded)

        val manager = manager()
        manager.restoreChatCache()
        assertEquals(tailLoaded.map { it.toModel() }, manager.messages.value[101L])
    }
}
