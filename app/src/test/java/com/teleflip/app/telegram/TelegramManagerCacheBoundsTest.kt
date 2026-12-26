package com.teleflip.app.telegram

import android.content.ComponentCallbacks2
import android.content.Context
import android.content.SharedPreferences
import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.BoundedSet
import com.teleflip.app.model.ForumTopicModel
import com.teleflip.app.model.GroupMember
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageStatus
import com.teleflip.app.model.StickerItem
import com.teleflip.app.storage.CachedMessage
import com.teleflip.app.storage.ChatCacheStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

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
    private fun pendingSenderUserIdsCache(): BoundedCache<Long, MutableSet<Pair<Long, Long>>> {
        val method = TelegramManager::class.java.getDeclaredMethod("getMessageLoadFlow")
        method.isAccessible = true
        val flow = method.invoke(manager) as MessageLoadFlow
        val field = MessageLoadFlow::class.java.getDeclaredField("pendingSenderUserIds")
        field.isAccessible = true
        return field.get(flow) as BoundedCache<Long, MutableSet<Pair<Long, Long>>>
    }

    @Suppress("UNCHECKED_CAST")
    private fun companionCustomEmojiCache(): BoundedCache<String, StickerItem> {
        val field = CustomEmojiRegistry::class.java.getDeclaredField("cache")
        field.isAccessible = true
        return field.get(CustomEmojiRegistry) as BoundedCache<String, StickerItem>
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

        val missedNotifiedCallIds = getPrivateField<BoundedSet<Int>>("missedNotifiedCallIds")
        for (i in 1..(TelegramManager.MISSED_CALL_NOTIFY_CACHE_LIMIT + 10)) {
            missedNotifiedCallIds.add(i)
        }
        assertEquals(TelegramManager.MISSED_CALL_NOTIFY_CACHE_LIMIT, missedNotifiedCallIds.size())

        val pendingSenderUserIds = pendingSenderUserIdsCache()
        for (i in 1L..(TelegramManager.PENDING_SENDER_CACHE_LIMIT + 10L)) {
            pendingSenderUserIds[i] = mutableSetOf(1L to i)
        }
        assertEquals(TelegramManager.PENDING_SENDER_CACHE_LIMIT, pendingSenderUserIds.size())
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
        val pollTargetsByPollId =
            getPrivateField<MutableMap<Long, MutableSet<Pair<Long, Long>>>>("pollTargetsByPollId")

        downloadedFilePaths[42] = "/tmp/42.jpg"
        TelegramManager.registerCustomEmojiSticker("custom_emoji_account_a", StickerItem(99))
        requestedReplyPreviews.add(10L to 20L)
        pinnedSeedRequested.add(10L)
        lastReadOutboxIds[10L] = 500L
        replacedMessageIds[10L to 1L] = 2L
        pollMessageIds[10L to 3L] = 777L
        synchronized(pollTargetsByPollId) {
            pollTargetsByPollId.getOrPut(777L) { HashSet() }.add(10L to 3L)
        }

        invokeClearAccountScopedState()

        assertEquals(0, downloadedFilePaths.size())
        assertEquals(0, customEmojiCache.size())
        assertEquals(0, requestedReplyPreviews.size())
        assertEquals(0, pinnedSeedRequested.size())
        assertEquals(0, lastReadOutboxIds.size())
        assertEquals(0, replacedMessageIds.size())
        assertEquals(0, pollMessageIds.size())
        synchronized(pollTargetsByPollId) {
            assertEquals(0, pollTargetsByPollId.size)
        }
        assertNull(TelegramManager.getCustomEmojiSticker("custom_emoji_account_a"))
        assertNotNull(TelegramManager.getCustomEmojiSticker("custom_emoji_1001"))
    }

    @Test
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun `clearAccountScopedState clears tracking maps drafts user mappings and completes download waiters with null`() {
        val downloadProgressSizes = getPrivateField<ConcurrentHashMap<Int, Long>>("downloadProgressSizes")
        val lastProgressEmittedAtMs = getPrivateField<ConcurrentHashMap<Int, Long>>("lastProgressEmittedAtMs")
        val lastProgressEmittedPercent = getPrivateField<ConcurrentHashMap<Int, Int>>("lastProgressEmittedPercent")
        val pausedDownloadIds = getPrivateField<MutableSet<Int>>("pausedDownloadIds")
        val avatarDownloadsInFlight = getPrivateField<MutableSet<Int>>("avatarDownloadsInFlight")
        val missedNotifiedCallIds = getPrivateField<BoundedSet<Int>>("missedNotifiedCallIds")
        val pendingSenderUserIds = pendingSenderUserIdsCache()
        val waiter = CompletableDeferred<String?>()

        downloadProgressSizes[101] = 2048L
        lastProgressEmittedAtMs[101] = 123456L
        lastProgressEmittedPercent[101] = 50
        pausedDownloadIds.add(101)
        avatarDownloadsInFlight.add(102)
        manager.fileDownloadWaiters[101] = CopyOnWriteArrayList(listOf(waiter))
        missedNotifiedCallIds.add(77)
        manager.chatDrafts[10L] = com.teleflip.app.model.ChatDraft(text = "secret draft")
        manager.chatIdToUserId[10L] = 500L
        pendingSenderUserIds[500L] = mutableSetOf(10L to 1L)

        invokeClearAccountScopedState()

        assertTrue(downloadProgressSizes.isEmpty())
        assertTrue(lastProgressEmittedAtMs.isEmpty())
        assertTrue(lastProgressEmittedPercent.isEmpty())
        assertTrue(pausedDownloadIds.isEmpty())
        assertTrue(avatarDownloadsInFlight.isEmpty())
        assertTrue(manager.fileDownloadWaiters.isEmpty())
        assertTrue(waiter.isCompleted)
        assertNull(waiter.getCompleted())
        assertEquals(0, missedNotifiedCallIds.size())
        assertTrue(manager.chatDrafts.isEmpty())
        assertEquals(0, manager.chatIdToUserId.size())
        assertEquals(0, pendingSenderUserIds.size())
    }

    @Suppress("UNCHECKED_CAST")
    private fun seedAllTrimTestCaches(target: TelegramManager) {
        target.forumTopicsCache[1L] = listOf(ForumTopicModel(topicId = 1L, name = "Topic"))
        target.groupMembersCache[1L] = listOf(GroupMember(userId = 10L, name = "Alice"))
        target.userCache[10L] = TdApi.User().apply { id = 10L }
        target.chatNotificationSettingsCache[1L] = TdApi.ChatNotificationSettings()
        getPrivateField<BoundedCache<Long, Pair<String, Boolean>>>("messageEffectCache")[100L] = "🔥" to false
        TelegramManager.registerCustomEmojiSticker("custom_emoji_trim_bounds", StickerItem(77))

        val botByUsernameField = InlineBotEngine::class.java.getDeclaredField("botByUsername").apply { isAccessible = true }
        val botByUsername = botByUsernameField.get(target.inlineBots) as BoundedCache<String, Any>
        val cachedBotClass = InlineBotEngine::class.java.declaredClasses.first { it.simpleName == "CachedInlineBot" }
        val cachedBotCtor = cachedBotClass.getDeclaredConstructor(Long::class.java, Boolean::class.java).apply { isAccessible = true }
        botByUsername["gif"] = cachedBotCtor.newInstance(55L, true)
        val usernameByBotIdField = InlineBotEngine::class.java.getDeclaredField("usernameByBotId").apply { isAccessible = true }
        (usernameByBotIdField.get(target.inlineBots) as BoundedCache<Long, String>)[55L] = "gif"

        getPrivateField<BoundedCache<Int, String>>("downloadedFilePaths")[42] = "/tmp/42.jpg"
        target.subscriberCache[10L] = true
        target.chatIdToUserId[1L] = 10L
        target.userPhoneCache[10L] = "+15551234"
        getPrivateField<BoundedCache<Long, Boolean>>("forumManageRightsCache")[1L] = true
        getPrivateField<BoundedCache<Pair<Long, Long>, Long>>("replacedMessageIds")[1L to 1L] = 2L
        getPrivateField<BoundedCache<Pair<Long, Long>, Long>>("pollMessageIds")[1L to 3L] = 777L
        val pollTargetsByPollId =
            getPrivateField<MutableMap<Long, MutableSet<Pair<Long, Long>>>>("pollTargetsByPollId")
        synchronized(pollTargetsByPollId) {
            pollTargetsByPollId.getOrPut(777L) { HashSet() }.add(1L to 3L)
        }
        pinnedSeedRequestedSet().add(1L)
        requestedReplyPreviewsSet().add(1L to 5L)
        getPrivateField<ConcurrentHashMap<Int, Long>>("lastProgressEmittedAtMs")[42] = 1000L
        getPrivateField<ConcurrentHashMap<Int, Int>>("lastProgressEmittedPercent")[42] = 50
        getPrivateField<MutableSet<Int>>("avatarDownloadsInFlight").add(88)
        getPrivateField<BoundedSet<Int>>("missedNotifiedCallIds").add(77)
        pendingSenderUserIdsCache()[55L] = mutableSetOf(1L to 2L)
        getPrivateField<ConcurrentHashMap<Int, Long>>("downloadProgressSizes")[999] = 4096L

        // Preserved state across all trim levels
        target.chatDrafts[1L] = com.teleflip.app.model.ChatDraft(text = "keep this draft")
        target.fileDownloadWaiters[42] = CopyOnWriteArrayList()
        getPrivateField<MutableSet<Int>>("pausedDownloadIds").add(43)
        getPrivateField<MutableStateFlow<Map<Int, DownloadProgress>>>("_downloadProgress").value =
            mapOf(
                44 to DownloadProgress(fileId = 44, downloadedBytes = 512L, totalBytes = 1024L, isActive = true),
            )
        getPrivateField<ConcurrentHashMap<Int, Long>>("downloadProgressSizes")[42] = 1024L
        getPrivateField<ConcurrentHashMap<Int, Long>>("downloadProgressSizes")[43] = 2048L
        getPrivateField<ConcurrentHashMap<Int, Long>>("downloadProgressSizes")[44] = 512L
        getPrivateField<BoundedCache<Long, Long>>("supergroupToChatIdMap")[99L] = -10099L
        getPrivateField<BoundedCache<Long, Long>>("lastReadOutboxIds")[1L] = 500L
    }

    @Suppress("UNCHECKED_CAST")
    private fun assertTier1Cleared(target: TelegramManager) {
        assertEquals(0, target.forumTopicsCache.size())
        assertEquals(0, target.groupMembersCache.size())
        assertEquals(0, target.userCache.size())
        assertEquals(0, target.chatNotificationSettingsCache.size())
        assertEquals(0, getPrivateField<BoundedCache<Long, Pair<String, Boolean>>>("messageEffectCache").size())
        assertEquals(0, companionCustomEmojiCache().size())
        val botByUsername =
            InlineBotEngine::class.java.getDeclaredField("botByUsername").apply { isAccessible = true }.get(target.inlineBots)
                as BoundedCache<String, Any>
        val usernameByBotId =
            InlineBotEngine::class.java.getDeclaredField("usernameByBotId").apply { isAccessible = true }.get(target.inlineBots)
                as BoundedCache<Long, String>
        assertEquals(0, botByUsername.size())
        assertEquals(0, usernameByBotId.size())
    }

    private fun assertTier2State(
        target: TelegramManager,
        expectedSize: Int,
    ) {
        assertEquals(expectedSize, getPrivateField<BoundedCache<Int, String>>("downloadedFilePaths").size())
        assertEquals(expectedSize, target.subscriberCache.size())
        assertEquals(expectedSize, target.chatIdToUserId.size())
        assertEquals(expectedSize, target.userPhoneCache.size())
        assertEquals(expectedSize, getPrivateField<BoundedCache<Long, Boolean>>("forumManageRightsCache").size())
        assertEquals(expectedSize, getPrivateField<BoundedCache<Pair<Long, Long>, Long>>("replacedMessageIds").size())
        assertEquals(expectedSize, getPrivateField<BoundedCache<Pair<Long, Long>, Long>>("pollMessageIds").size())
        val pollTargetsByPollId =
            getPrivateField<MutableMap<Long, MutableSet<Pair<Long, Long>>>>("pollTargetsByPollId")
        synchronized(pollTargetsByPollId) {
            assertEquals(expectedSize, pollTargetsByPollId.size)
        }
        assertEquals(expectedSize, pinnedSeedRequestedSet().size())
        assertEquals(expectedSize, requestedReplyPreviewsSet().size())
        assertEquals(expectedSize, getPrivateField<ConcurrentHashMap<Int, Long>>("lastProgressEmittedAtMs").size)
        assertEquals(expectedSize, getPrivateField<ConcurrentHashMap<Int, Int>>("lastProgressEmittedPercent").size)
        assertEquals(expectedSize, getPrivateField<MutableSet<Int>>("avatarDownloadsInFlight").size)
        assertEquals(expectedSize, getPrivateField<BoundedSet<Int>>("missedNotifiedCallIds").size())
        assertEquals(expectedSize, pendingSenderUserIdsCache().size())
        assertEquals(
            expectedSize == 1,
            getPrivateField<ConcurrentHashMap<Int, Long>>("downloadProgressSizes").containsKey(999),
        )
    }

    private fun assertPreservedStateIntact(target: TelegramManager) {
        assertEquals("keep this draft", target.chatDrafts[1L]?.text)
        assertEquals(1, target.fileDownloadWaiters.size)
        assertTrue(getPrivateField<MutableSet<Int>>("pausedDownloadIds").contains(43))
        assertEquals(1, target.downloadProgress.value.size)
        assertEquals(1024L, getPrivateField<ConcurrentHashMap<Int, Long>>("downloadProgressSizes")[42])
        assertEquals(2048L, getPrivateField<ConcurrentHashMap<Int, Long>>("downloadProgressSizes")[43])
        assertEquals(512L, getPrivateField<ConcurrentHashMap<Int, Long>>("downloadProgressSizes")[44])
        assertEquals(-10099L, getPrivateField<BoundedCache<Long, Long>>("supergroupToChatIdMap")[99L])
        assertEquals(500L, getPrivateField<BoundedCache<Long, Long>>("lastReadOutboxIds")[1L])
    }

    @Test
    @Suppress("DEPRECATION")
    fun `TRIM_MEMORY_RUNNING_LOW clears Tier 1 heavy caches while keeping Tier 2 and drafts intact`() {
        seedAllTrimTestCaches(manager)

        manager.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW)

        assertTier1Cleared(manager)
        assertTier2State(manager, expectedSize = 1)
        assertPreservedStateIntact(manager)
    }

    @Test
    @Suppress("DEPRECATION")
    fun `TRIM_MEMORY_RUNNING_CRITICAL and TRIM_MEMORY_UI_HIDDEN clear Tier 1 and Tier 2 while keeping drafts and disk cache`() {
        val cacheDir =
            File.createTempFile("trim-cache-bounds", "").apply {
                delete()
                mkdirs()
            }
        try {
            val store = ChatCacheStore(cacheDir)
            val savedMsg =
                MessageModel(
                    id = 1L,
                    chatId = 1L,
                    senderName = "Alice",
                    text = "persisted",
                    time = "10:00",
                    isOutbound = false,
                    status = MessageStatus.READ,
                    mediaType = MediaType.NONE,
                )
            store.saveMessages(1L, listOf(CachedMessage.fromModel(savedMsg)))

            val levels =
                listOf(
                    ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL,
                    ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN,
                )
            for (level in levels) {
                seedAllTrimTestCaches(manager)
                manager.onTrimMemory(level)
                assertTier1Cleared(manager)
                assertTier2State(manager, expectedSize = 0)
                assertPreservedStateIntact(manager)
                assertEquals(listOf(savedMsg), store.loadMessages(1L).map { it.toModel() })
            }
        } finally {
            cacheDir.deleteRecursively()
        }
    }
}
