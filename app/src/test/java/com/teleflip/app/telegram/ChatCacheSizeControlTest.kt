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
import com.teleflip.app.storage.ChatCacheLimits
import com.teleflip.app.storage.ChatCacheSizeOptions
import com.teleflip.app.storage.ChatCacheStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Chat-cache size control (Joe-reported 1.0.7 bug (b), Dec 3 2026,
 * step 3): the Settings control reads the cap from the cache's own
 * meta.json through TelegramManager and writes it back there, so
 * the choice survives a restart with no second preference to
 * drift; a smaller cap shrinks the cache at once. Run via
 * recompile-tests.sh + run-one-suite.sh (joint app+test compile;
 * needs Mockito + the mockable android jar), same as
 * ChatCacheWiringTest.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatCacheSizeControlTest {
    private lateinit var mockContext: Context
    private lateinit var mockPrefs: SharedPreferences
    private lateinit var mockEditor: SharedPreferences.Editor
    private lateinit var cacheDir: File

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        mockContext = mock(Context::class.java)
        mockPrefs = mock(SharedPreferences::class.java)
        mockEditor = mock(SharedPreferences.Editor::class.java)

        `when`(mockContext.getSharedPreferences(anyString(), anyInt())).thenReturn(mockPrefs)
        `when`(mockPrefs.edit()).thenReturn(mockEditor)
        `when`(mockEditor.putInt(anyString(), anyInt())).thenReturn(mockEditor)
        `when`(mockEditor.putString(anyString(), anyString())).thenReturn(mockEditor)

        cacheDir =
            File.createTempFile("chatcache-size", "").apply {
                delete()
                mkdirs()
            }
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        cacheDir.deleteRecursively()
    }

    private fun manager() = TelegramManager(mockContext, chatCacheStoreFactory = { ChatCacheStore(cacheDir) })

    private fun store() = ChatCacheStore(cacheDir)

    /** Runs [action] with the result latch and waits for the Main-thread callback. */
    private fun awaitResult(action: ((Long) -> Unit) -> Unit): Long {
        val latch = CountDownLatch(1)
        var result = -1L
        action { value ->
            result = value
            latch.countDown()
        }
        assertTrue("callback did not fire", latch.await(5, TimeUnit.SECONDS))
        return result
    }

    @Test
    fun getMaxBytesDefaultsToTwoGib() {
        assertEquals(ChatCacheLimits.DEFAULT_MAX_BYTES, manager().getChatCacheMaxBytes())
    }

    @Test
    fun setMaxBytesPersistsAndReportsNoFreedWhenUnderCap() {
        val manager = manager()
        val freed = awaitResult { cb -> manager.setChatCacheMaxBytes(500L * ChatCacheSizeOptions.MB, cb) }
        assertEquals(0L, freed)
        assertEquals(500L * ChatCacheSizeOptions.MB, manager.getChatCacheMaxBytes())
    }

    @Test
    fun setMaxBytesClampsIntoBand() {
        val manager = manager()
        awaitResult { cb -> manager.setChatCacheMaxBytes(50L, cb) }
        assertEquals(ChatCacheLimits.MIN_MAX_BYTES, manager.getChatCacheMaxBytes())
        awaitResult { cb -> manager.setChatCacheMaxBytes(200L * ChatCacheSizeOptions.GB, cb) }
        assertEquals(ChatCacheLimits.MAX_MAX_BYTES, manager.getChatCacheMaxBytes())
    }

    @Test
    fun setMaxBytesPersistsAcrossManagers() {
        val first = manager()
        awaitResult { cb -> first.setChatCacheMaxBytes(5L * ChatCacheSizeOptions.GB, cb) }
        assertEquals(5L * ChatCacheSizeOptions.GB, manager().getChatCacheMaxBytes())
    }

    @Test
    fun getUsageBytesReportsSeededCache() {
        val chat = ChatModel(101L, "Group", "Hi", "10:00", 0, ChatType.GROUP, "G")
        val messages =
            listOf(MessageModel(801L, 101L, "Alice", "First", "10:01", false, MessageStatus.READ))
        store().saveChats(listOf(CachedChat.fromModel(chat)))
        store().saveMessages(101L, messages.map { CachedMessage.fromModel(it) })

        val used = awaitResult { cb -> manager().getChatCacheUsageBytes(cb) }
        assertTrue(used > 0L)
        assertEquals(store().totalBytes(), used)
    }
}
