package com.teleflip.app.telegram

import android.content.Context
import android.content.SharedPreferences
import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.BoundedSet
import com.teleflip.app.model.StickerItem
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

class TelegramManagerCacheBoundsTest {
    private lateinit var manager: TelegramManager

    @Before
    fun setUp() {
        val context = mock(Context::class.java)
        val prefs = mock(SharedPreferences::class.java)
        `when`(context.getSharedPreferences(anyString(), anyInt())).thenReturn(prefs)
        manager = TelegramManager(context)
        companionCustomEmojiCache().clear()
    }

    @After
    fun tearDown() {
        companionCustomEmojiCache().clear()
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> getPrivateField(name: String): T {
        val field = TelegramManager::class.java.getDeclaredField(name)
        field.isAccessible = true
        return field.get(manager) as T
    }

    @Suppress("UNCHECKED_CAST")
    private fun requestedReplyPreviewsSet(): BoundedSet<Pair<Long, Long>> {
        val method = TelegramManager::class.java.getDeclaredMethod("getMessageAppendFlow")
        method.isAccessible = true
        val flow = method.invoke(manager) as MessageAppendFlow
        val field = MessageAppendFlow::class.java.getDeclaredField("requestedReplyPreviews")
        field.isAccessible = true
        return field.get(flow) as BoundedSet<Pair<Long, Long>>
    }

    @Suppress("UNCHECKED_CAST")
    private fun pinnedSeedRequestedSet(): BoundedSet<Long> {
        val method = TelegramManager::class.java.getDeclaredMethod("getMessageLoadFlow")
        method.isAccessible = true
        val flow = method.invoke(manager) as MessageLoadFlow
        val field = MessageLoadFlow::class.java.getDeclaredField("pinnedSeedRequested")
        field.isAccessible = true
        return field.get(flow) as BoundedSet<Long>
    }

    @Suppress("UNCHECKED_CAST")
    private fun companionCustomEmojiCache(): BoundedCache<String, StickerItem> {
        val field = TelegramManager::class.java.getDeclaredField("customEmojiCache")
        field.isAccessible = true
        return field.get(null) as BoundedCache<String, StickerItem>
    }

    private fun invokeClearAccountScopedState() {
        val method = TelegramManager::class.java.getDeclaredMethod("clearAccountScopedState")
        method.isAccessible = true
        method.invoke(manager)
    }

    @Test
    fun `auxiliary caches enforce configured upper bounds`() {
        for (i in 1L..(TelegramManager.GROUP_MEMBERS_CACHE_LIMIT + 10L)) {
            manager.groupMembersCache[i] = emptyList()
        }
        assertEquals(TelegramManager.GROUP_MEMBERS_CACHE_LIMIT, manager.groupMembersCache.size())

        for (i in 1L..(TelegramManager.CHAT_SETTINGS_CACHE_LIMIT + 10L)) {
            manager.chatNotificationSettingsCache[i] = TdApi.ChatNotificationSettings()
        }
        assertEquals(
            TelegramManager.CHAT_SETTINGS_CACHE_LIMIT,
            manager.chatNotificationSettingsCache.size(),
        )

        val supergroupMap = getPrivateField<BoundedCache<Long, Long>>("supergroupToChatIdMap")
        for (i in 1L..(TelegramManager.USER_SIDE_CACHE_LIMIT + 10L)) {
            supergroupMap[i] = i * 10L
        }
        assertEquals(TelegramManager.USER_SIDE_CACHE_LIMIT, supergroupMap.size())

        val forumChecked = getPrivateField<BoundedSet<Long>>("forumCheckedSupergroups")
        for (i in 1L..(TelegramManager.USER_SIDE_CACHE_LIMIT + 10L)) {
            forumChecked.add(i)
        }
        assertEquals(TelegramManager.USER_SIDE_CACHE_LIMIT, forumChecked.size())

        val customEmojiCache = companionCustomEmojiCache()
        for (i in 1..(TelegramManager.CUSTOM_EMOJI_CACHE_LIMIT + 10)) {
            TelegramManager.registerCustomEmojiSticker("custom_emoji_test_$i", StickerItem(i))
        }
        assertEquals(TelegramManager.CUSTOM_EMOJI_CACHE_LIMIT, customEmojiCache.size())

        val downloadedFilePaths = getPrivateField<BoundedCache<Int, String>>("downloadedFilePaths")
        for (i in 1..(TelegramManager.DOWNLOADED_PATH_CACHE_LIMIT + 10)) {
            downloadedFilePaths[i] = "/tmp/file_$i.bin"
        }
        assertEquals(TelegramManager.DOWNLOADED_PATH_CACHE_LIMIT, downloadedFilePaths.size())

        val lastReadOutboxIds = getPrivateField<BoundedCache<Long, Long>>("lastReadOutboxIds")
        for (i in 1L..(TelegramManager.USER_SIDE_CACHE_LIMIT + 10L)) {
            lastReadOutboxIds[i] = i
        }
        assertEquals(TelegramManager.USER_SIDE_CACHE_LIMIT, lastReadOutboxIds.size())

        val replacedMessageIds =
            getPrivateField<BoundedCache<Pair<Long, Long>, Long>>("replacedMessageIds")
        for (i in 1L..(TelegramManager.REPLACED_MESSAGE_CACHE_LIMIT + 10L)) {
            replacedMessageIds[1L to i] = i + 100_000L
        }
        assertEquals(TelegramManager.REPLACED_MESSAGE_CACHE_LIMIT, replacedMessageIds.size())

        val pollMessageIds = getPrivateField<BoundedCache<Pair<Long, Long>, Long>>("pollMessageIds")
        for (i in 1L..(TelegramManager.POLL_MESSAGE_CACHE_LIMIT + 10L)) {
            pollMessageIds[1L to i] = i
        }
        assertEquals(TelegramManager.POLL_MESSAGE_CACHE_LIMIT, pollMessageIds.size())

        val requestedReplyPreviews = requestedReplyPreviewsSet()
        for (i in 1L..(TelegramManager.REPLY_PREVIEW_CACHE_LIMIT + 10L)) {
            requestedReplyPreviews.add(1L to i)
        }
        assertEquals(TelegramManager.REPLY_PREVIEW_CACHE_LIMIT, requestedReplyPreviews.size())

        val pinnedSeedRequested = pinnedSeedRequestedSet()
        for (i in 1L..(TelegramManager.PINNED_SEED_CACHE_LIMIT + 10L)) {
            pinnedSeedRequested.add(i)
        }
        assertEquals(TelegramManager.PINNED_SEED_CACHE_LIMIT, pinnedSeedRequested.size())
    }

    @Test
    fun `default custom emojis resolve via fallback without consuming cache slots`() {
        val customEmojiCache = companionCustomEmojiCache()
        assertEquals(0, customEmojiCache.size())

        val fallback = TelegramManager.getCustomEmojiSticker("custom_emoji_1001")
        assertNotNull(fallback)
        assertEquals("⭐", fallback?.emoji)
        assertEquals(0, customEmojiCache.size())
    }

    @Test
    fun `clearAccountScopedState clears all seven previously omitted caches`() {
        val downloadedFilePaths = getPrivateField<BoundedCache<Int, String>>("downloadedFilePaths")
        val customEmojiCache = companionCustomEmojiCache()
        val requestedReplyPreviews = requestedReplyPreviewsSet()
        val pinnedSeedRequested = pinnedSeedRequestedSet()
        val lastReadOutboxIds = getPrivateField<BoundedCache<Long, Long>>("lastReadOutboxIds")
        val replacedMessageIds =
            getPrivateField<BoundedCache<Pair<Long, Long>, Long>>("replacedMessageIds")
        val pollMessageIds = getPrivateField<BoundedCache<Pair<Long, Long>, Long>>("pollMessageIds")

        downloadedFilePaths[42] = "/tmp/42.jpg"
        TelegramManager.registerCustomEmojiSticker("custom_emoji_account_a", StickerItem(99))
        requestedReplyPreviews.add(10L to 20L)
        pinnedSeedRequested.add(10L)
        lastReadOutboxIds[10L] = 500L
        replacedMessageIds[10L to 1L] = 2L
        pollMessageIds[10L to 3L] = 777L

        invokeClearAccountScopedState()

        assertEquals(0, downloadedFilePaths.size())
        assertEquals(0, customEmojiCache.size())
        assertEquals(0, requestedReplyPreviews.size())
        assertEquals(0, pinnedSeedRequested.size())
        assertEquals(0, lastReadOutboxIds.size())
        assertEquals(0, replacedMessageIds.size())
        assertEquals(0, pollMessageIds.size())
        assertNull(TelegramManager.getCustomEmojiSticker("custom_emoji_account_a"))
        assertNotNull(TelegramManager.getCustomEmojiSticker("custom_emoji_1001"))
    }
}
