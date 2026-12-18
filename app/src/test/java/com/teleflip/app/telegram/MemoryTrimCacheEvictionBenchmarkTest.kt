package com.teleflip.app.telegram

import android.content.ComponentCallbacks2
import android.content.Context
import android.content.SharedPreferences
import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.BoundedSet
import com.teleflip.app.model.ForumTopicModel
import com.teleflip.app.model.GroupMember
import com.teleflip.app.model.StickerItem
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

/**
 * Before-and-after JVM retention benchmark comparing retained cache entry counts
 * and approximate heap bytes before and after `onTrimMemory(TRIM_MEMORY_RUNNING_LOW)`
 * and `onTrimMemory(TRIM_MEMORY_RUNNING_CRITICAL)` with all targeted caches populated.
 */
class MemoryTrimCacheEvictionBenchmarkTest {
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
    private fun companionCustomEmojiCache(): BoundedCache<String, StickerItem> {
        val field = CustomEmojiRegistry::class.java.getDeclaredField("cache")
        field.isAccessible = true
        return field.get(CustomEmojiRegistry) as BoundedCache<String, StickerItem>
    }

    @Suppress("UNCHECKED_CAST")
    private fun requestedReplyPreviewsSet(): BoundedSet<Pair<Long, Long>> {
        val method = TelegramManager::class.java.getDeclaredMethod("getMessageAppendFlow").apply { isAccessible = true }
        val flow = method.invoke(manager) as MessageAppendFlow
        val field = MessageAppendFlow::class.java.getDeclaredField("requestedReplyPreviews").apply { isAccessible = true }
        return field.get(flow) as BoundedSet<Pair<Long, Long>>
    }

    @Suppress("UNCHECKED_CAST")
    private fun pinnedSeedRequestedSet(): BoundedSet<Long> {
        val method = TelegramManager::class.java.getDeclaredMethod("getMessageLoadFlow").apply { isAccessible = true }
        val flow = method.invoke(manager) as MessageLoadFlow
        val field = MessageLoadFlow::class.java.getDeclaredField("pinnedSeedRequested").apply { isAccessible = true }
        return field.get(flow) as BoundedSet<Long>
    }

    @Suppress("UNCHECKED_CAST")
    private fun inlineBotCaches(): Pair<BoundedCache<String, Any>, BoundedCache<Long, String>> {
        val botByUsername =
            InlineBotEngine::class.java.getDeclaredField("botByUsername").apply { isAccessible = true }.get(manager.inlineBots)
                as BoundedCache<String, Any>
        val usernameByBotId =
            InlineBotEngine::class.java.getDeclaredField("usernameByBotId").apply { isAccessible = true }.get(manager.inlineBots)
                as BoundedCache<Long, String>
        return botByUsername to usernameByBotId
    }

    @Suppress("ExplicitGarbageCollectionCall")
    private fun settledUsedHeapBytes(): Long {
        val rt = Runtime.getRuntime()
        repeat(3) {
            System.gc()
            Thread.sleep(15)
        }
        return rt.totalMemory() - rt.freeMemory()
    }

    private fun populateTier1Caches() {
        for (i in 1L..TelegramManager.FORUM_TOPICS_CACHE_LIMIT.toLong()) {
            manager.forumTopicsCache[i] =
                (1L..20L).map { topicId -> ForumTopicModel(topicId = topicId, name = "Forum $i Topic $topicId") }
        }
        for (i in 1L..TelegramManager.GROUP_MEMBERS_CACHE_LIMIT.toLong()) {
            manager.groupMembersCache[i] =
                (1L..50L).map { uid -> GroupMember(userId = uid, name = "Member $uid in group $i") }
        }
        for (i in 1L..TelegramManager.USER_CACHE_LIMIT.toLong()) {
            manager.userCache[i] =
                TdApi.User().apply {
                    id = i
                    firstName = "User$i"
                    lastName = "Benchmark"
                }
        }
        for (i in 1L..TelegramManager.CHAT_SETTINGS_CACHE_LIMIT.toLong()) {
            manager.chatNotificationSettingsCache[i] = TdApi.ChatNotificationSettings()
        }
        val messageEffectCache = getPrivateField<BoundedCache<Long, Pair<String, Boolean>>>("messageEffectCache")
        for (i in 1L..TelegramManager.MESSAGE_EFFECT_CACHE_LIMIT.toLong()) {
            messageEffectCache[i] = "✨" to false
        }
        for (i in 1..TelegramManager.CUSTOM_EMOJI_CACHE_LIMIT) {
            TelegramManager.registerCustomEmojiSticker("custom_emoji_bench_$i", StickerItem(fileId = i, emoji = "⭐"))
        }
        val (botByUsername, usernameByBotId) = inlineBotCaches()
        val cachedBotClass = InlineBotEngine::class.java.declaredClasses.first { it.simpleName == "CachedInlineBot" }
        val cachedBotCtor = cachedBotClass.getDeclaredConstructor(Long::class.java, Boolean::class.java).apply { isAccessible = true }
        for (i in 1..InlineBotEngine.MAX_CACHED_BOTS) {
            botByUsername["bot_$i"] = cachedBotCtor.newInstance(i.toLong(), true)
            usernameByBotId[i.toLong()] = "bot_$i"
        }
    }

    private fun populateTier2Caches() {
        val downloadedFilePaths = getPrivateField<BoundedCache<Int, String>>("downloadedFilePaths")
        for (i in 1..TelegramManager.DOWNLOADED_PATH_CACHE_LIMIT) {
            downloadedFilePaths[i] = "/storage/emulated/0/TeleFlip/file_$i.bin"
        }
        for (i in 1L..TelegramManager.USER_SIDE_CACHE_LIMIT.toLong()) {
            manager.subscriberCache[i] = i % 2L == 0L
            manager.chatIdToUserId[i] = i
            manager.userPhoneCache[i] = "+1555000$i"
        }
        val forumManageRightsCache = getPrivateField<BoundedCache<Long, Boolean>>("forumManageRightsCache")
        for (i in 1L..TelegramManager.FORUM_TOPICS_CACHE_LIMIT.toLong()) {
            forumManageRightsCache[i] = true
        }
        val replacedMessageIds = getPrivateField<BoundedCache<Pair<Long, Long>, Long>>("replacedMessageIds")
        for (i in 1L..TelegramManager.REPLACED_MESSAGE_CACHE_LIMIT.toLong()) {
            replacedMessageIds[1L to i] = i + 100_000L
        }
        val pollMessageIds = getPrivateField<BoundedCache<Pair<Long, Long>, Long>>("pollMessageIds")
        for (i in 1L..TelegramManager.POLL_MESSAGE_CACHE_LIMIT.toLong()) {
            pollMessageIds[1L to i] = i
        }
        val pinnedSeedRequested = pinnedSeedRequestedSet()
        for (i in 1L..TelegramManager.PINNED_SEED_CACHE_LIMIT.toLong()) {
            pinnedSeedRequested.add(i)
        }
        val requestedReplyPreviews = requestedReplyPreviewsSet()
        for (i in 1L..TelegramManager.REPLY_PREVIEW_CACHE_LIMIT.toLong()) {
            requestedReplyPreviews.add(1L to i)
        }
    }

    private fun countTier1Entries(): Int {
        val (botByUsername, usernameByBotId) = inlineBotCaches()
        val messageEffectCache = getPrivateField<BoundedCache<Long, Pair<String, Boolean>>>("messageEffectCache")
        return manager.forumTopicsCache.size() +
            manager.groupMembersCache.size() +
            manager.userCache.size() +
            manager.chatNotificationSettingsCache.size() +
            messageEffectCache.size() +
            companionCustomEmojiCache().size() +
            botByUsername.size() +
            usernameByBotId.size()
    }

    private fun countTier2Entries(): Int {
        val downloadedFilePaths = getPrivateField<BoundedCache<Int, String>>("downloadedFilePaths")
        val forumManageRightsCache = getPrivateField<BoundedCache<Long, Boolean>>("forumManageRightsCache")
        val replacedMessageIds = getPrivateField<BoundedCache<Pair<Long, Long>, Long>>("replacedMessageIds")
        val pollMessageIds = getPrivateField<BoundedCache<Pair<Long, Long>, Long>>("pollMessageIds")
        return downloadedFilePaths.size() +
            manager.subscriberCache.size() +
            manager.chatIdToUserId.size() +
            manager.userPhoneCache.size() +
            forumManageRightsCache.size() +
            replacedMessageIds.size() +
            pollMessageIds.size() +
            pinnedSeedRequestedSet().size() +
            requestedReplyPreviewsSet().size()
    }

    @Test
    @Suppress("DEPRECATION")
    fun benchmarkTieredTrimEvictionReclaimsTargetedCaches() {
        val baselineHeapBytes = settledUsedHeapBytes()
        populateTier1Caches()
        populateTier2Caches()
        manager.chatDrafts[1L] = com.teleflip.app.model.ChatDraft(text = "Important unsent draft")

        val beforeTier1 = countTier1Entries()
        val beforeTier2 = countTier2Entries()
        val beforeHeapDeltaBytes = (settledUsedHeapBytes() - baselineHeapBytes).coerceAtLeast(0L)

        manager.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW)
        val afterLowTier1 = countTier1Entries()
        val afterLowTier2 = countTier2Entries()
        val afterLowHeapDeltaBytes = (settledUsedHeapBytes() - baselineHeapBytes).coerceAtLeast(0L)

        manager.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
        val afterCriticalTier1 = countTier1Entries()
        val afterCriticalTier2 = countTier2Entries()
        val afterCriticalHeapDeltaBytes = (settledUsedHeapBytes() - baselineHeapBytes).coerceAtLeast(0L)

        println(
            "MemoryTrimCacheEvictionBenchmark: " +
                "BEFORE tier1=$beforeTier1 tier2=$beforeTier2 heapDelta=${beforeHeapDeltaBytes / 1024}KB | " +
                "RUNNING_LOW tier1=$afterLowTier1 tier2=$afterLowTier2 heapDelta=${afterLowHeapDeltaBytes / 1024}KB | " +
                "RUNNING_CRITICAL tier1=$afterCriticalTier1 tier2=$afterCriticalTier2 heapDelta=${afterCriticalHeapDeltaBytes / 1024}KB",
        )

        assertTrue("Tier 1 caches should be populated before trim", beforeTier1 > 0)
        assertTrue("Tier 2 caches should be populated before trim", beforeTier2 > 0)

        assertEquals(0, afterLowTier1)
        assertEquals(beforeTier2, afterLowTier2)
        assertEquals("Important unsent draft", manager.chatDrafts[1L]?.text)

        assertEquals(0, afterCriticalTier1)
        assertEquals(0, afterCriticalTier2)
        assertEquals("Important unsent draft", manager.chatDrafts[1L]?.text)
    }
}
