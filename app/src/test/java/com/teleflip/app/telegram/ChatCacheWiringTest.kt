// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import android.content.ComponentCallbacks2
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
import java.util.concurrent.atomic.AtomicInteger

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
        // Explicit list order (chat 1 at the top): restore sorts
        // pinned-first like the live list, and the message bound
        // follows that displayed order, not cache-file order.
        val chats =
            (1..20).map { i ->
                ChatModel(i.toLong(), "Chat $i", "Hi", "10:00", 0, ChatType.GROUP, "G", order = (21 - i).toLong())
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

    private class CountingChatCacheStore(
        rootDir: File,
    ) : ChatCacheStore(rootDir) {
        val saveChatsCalls = AtomicInteger(0)
        val enforceLimitCalls = AtomicInteger(0)

        override fun saveChats(chats: Sequence<CachedChat>) {
            saveChatsCalls.incrementAndGet()
            super.saveChats(chats)
        }

        override fun saveChatModels(chats: Iterable<ChatModel>) {
            saveChatsCalls.incrementAndGet()
            super.saveChatModels(chats)
        }

        override fun enforceLimit(): Long {
            enforceLimitCalls.incrementAndGet()
            return super.enforceLimit()
        }
    }

    @Test
    fun snapshotChatsNeverInvokesEnforceLimitWhileSnapshotMessagesDoesOnWrite() {
        val countingStore = CountingChatCacheStore(cacheDir)
        val manager = TelegramManager(mockContext, chatCacheStoreFactory = { _, _ -> countingStore })

        // Seed an unpinned chat's messages file and set a tiny cap so enforceLimit would evict it.
        val unpinnedChat = ChatModel(201L, "Old", "Hi", "09:00", 0, ChatType.DIRECT, "O", isPinned = false)
        val pinnedChat = ChatModel(202L, "Pinned", "Yo", "10:00", 0, ChatType.DIRECT, "P", isPinned = true)
        countingStore.saveMessages(201L, seedMessages(201L).map { CachedMessage.fromModel(it) })
        File(cacheDir, "messages/201.jsonl").setLastModified(1_000L)
        countingStore.setMaxBytes(1L)

        // snapshotChats must write chats.jsonl without invoking enforceLimit or evicting messages.
        manager.setChatsForTesting(listOf(unpinnedChat, pinnedChat))
        manager.snapshotChatsForTesting()
        assertEquals(1, countingStore.saveChatsCalls.get())
        assertEquals(0, countingStore.enforceLimitCalls.get())
        assertTrue(File(cacheDir, "messages/201.jsonl").isFile)

        // snapshotMessages with no changed message files must not invoke enforceLimit.
        manager.snapshotMessagesForTesting()
        assertEquals(0, countingStore.enforceLimitCalls.get())

        // snapshotMessages after writing a new message file must invoke enforceLimit and evict unpinned 201.
        manager.setMessagesForTesting(mapOf(202L to seedMessages(202L)))
        manager.snapshotMessagesForTesting()
        assertEquals(1, countingStore.enforceLimitCalls.get())
        assertFalse(File(cacheDir, "messages/201.jsonl").isFile)
        assertTrue(File(cacheDir, "messages/202.jsonl").isFile)
        assertTrue(File(cacheDir, "chats.jsonl").isFile)
    }

    @Test
    fun snapshotChatsSkipsUncachedFieldChangesAndHoldsNoChatModelReferencesAcrossTrim() {
        val countingStore = CountingChatCacheStore(cacheDir)
        val manager = TelegramManager(mockContext, chatCacheStoreFactory = { _, _ -> countingStore })

        val base = ChatModel(101L, "Group", "Hi", "10:00", 1, ChatType.GROUP, "G")
        manager.setChatsForTesting(listOf(base))
        manager.snapshotChatsForTesting()
        assertEquals(1, countingStore.saveChatsCalls.get())

        // Changing uncached fields (typing indicator, online member count, detail flags) must not rewrite.
        manager.setChatsForTesting(
            listOf(
                base.copy(
                    activeChatAction = "Bob is typing...",
                    isPremium = true,
                ).withSecondaryMetadata { it.copy(onlineMemberCount = 19) },
            ),
        )
        manager.snapshotChatsForTesting()
        assertEquals(1, countingStore.saveChatsCalls.get())

        // Changing a cached metadata field must trigger a write.
        manager.setChatsForTesting(listOf(base.copy(unreadMentionCount = 2)))
        manager.snapshotChatsForTesting()
        assertEquals(2, countingStore.saveChatsCalls.get())

        // Verify ChatCacheFlow holds no List<ChatModel> field before or after onTrimMemory.
        val legacyChatListFields =
            ChatCacheFlow::class.java.declaredFields.filter { field ->
                field.name == "lastSavedChats" || List::class.java.isAssignableFrom(field.type)
            }
        assertTrue("ChatCacheFlow must not retain a List<ChatModel> field", legacyChatListFields.isEmpty())

        manager.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW)
        // Re-snapshotting unchanged chats after trim still skips redundant disk writes.
        manager.snapshotChatsForTesting()
        assertEquals(2, countingStore.saveChatsCalls.get())
    }

    @Test
    fun burstChatMetadataUpdatesCoalesceWithinThrottleWindow() {
        val countingStore = CountingChatCacheStore(cacheDir)
        val manager = TelegramManager(mockContext, chatCacheStoreFactory = { _, _ -> countingStore })
        manager.chatListSnapshotDebounceMs = 30L
        manager.chatListSnapshotThrottleMs = 400L
        manager.startChatCacheSnapshotCollectors()

        val initial =
            (1..20).map { i ->
                ChatModel(i.toLong(), "Chat $i", "Last $i", "10:00", 0, ChatType.GROUP, "C")
            }
        manager.setChatsForTesting(initial)
        // Wait for initial debounced write.
        Thread.sleep(150)
        assertEquals(1, countingStore.saveChatsCalls.get())

        // Emit a rapid burst of 16 cached metadata mutations over ~160ms (< 400ms throttle window).
        var current = initial
        for (step in 1..16) {
            current =
                current.mapIndexed { idx, chat ->
                    if (idx == 0) chat.copy(unreadMentionCount = step) else chat
                }
            manager.setChatsForTesting(current)
            Thread.sleep(10)
        }
        // Still inside the 400ms throttle window: must not have rewritten yet.
        assertEquals(1, countingStore.saveChatsCalls.get())

        // After the throttle window expires, the entire 16-update burst coalesces into a single write.
        Thread.sleep(450)
        assertEquals(2, countingStore.saveChatsCalls.get())
        assertEquals(16, countingStore.loadChats().first().unreadMentionCount)
    }
}
