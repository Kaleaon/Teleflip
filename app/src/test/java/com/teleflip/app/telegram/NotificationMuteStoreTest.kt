package com.teleflip.app.telegram

import android.content.Context
import android.content.SharedPreferences
import com.teleflip.app.model.AccountSlotPolicy
import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.storage.AccountSlots
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

@OptIn(ExperimentalCoroutinesApi::class)
class NotificationMuteStoreTest {
    @Before
    fun setUpMainDispatcher() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDownMainDispatcher() {
        Dispatchers.resetMain()
    }

    private class CountingSharedPreferences : SharedPreferences {
        val data = LinkedHashMap<String, Any>()
        var applyCount = 0
        var editCount = 0
        var getStringSetCount = 0
        var putStringSetCount = 0

        override fun getAll(): MutableMap<String, *> = HashMap(data)

        override fun getString(
            key: String?,
            defValue: String?,
        ): String? = data[key] as? String ?: defValue

        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(
            key: String?,
            defValues: MutableSet<String>?,
        ): MutableSet<String>? {
            getStringSetCount++
            val stored = data[key] as? Set<String> ?: return defValues
            return HashSet(stored)
        }

        override fun getInt(
            key: String?,
            defValue: Int,
        ): Int = data[key] as? Int ?: defValue

        override fun getLong(
            key: String?,
            defValue: Long,
        ): Long = data[key] as? Long ?: defValue

        override fun getFloat(
            key: String?,
            defValue: Float,
        ): Float = data[key] as? Float ?: defValue

        override fun getBoolean(
            key: String?,
            defValue: Boolean,
        ): Boolean = data[key] as? Boolean ?: defValue

        override fun contains(key: String?): Boolean = data.containsKey(key)

        override fun edit(): SharedPreferences.Editor {
            editCount++
            return CountingEditor()
        }

        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

        private inner class CountingEditor : SharedPreferences.Editor {
            private val pending = LinkedHashMap<String, Any?>()
            private var clearRequested = false

            override fun putString(
                key: String?,
                value: String?,
            ): SharedPreferences.Editor {
                if (key != null) pending[key] = value
                return this
            }

            override fun putStringSet(
                key: String?,
                values: MutableSet<String>?,
            ): SharedPreferences.Editor {
                putStringSetCount++
                if (key != null) pending[key] = values?.toSet()
                return this
            }

            override fun putInt(
                key: String?,
                value: Int,
            ): SharedPreferences.Editor {
                if (key != null) pending[key] = value
                return this
            }

            override fun putLong(
                key: String?,
                value: Long,
            ): SharedPreferences.Editor {
                if (key != null) pending[key] = value
                return this
            }

            override fun putFloat(
                key: String?,
                value: Float,
            ): SharedPreferences.Editor {
                if (key != null) pending[key] = value
                return this
            }

            override fun putBoolean(
                key: String?,
                value: Boolean,
            ): SharedPreferences.Editor {
                if (key != null) pending[key] = value
                return this
            }

            override fun remove(key: String?): SharedPreferences.Editor {
                if (key != null) pending[key] = null
                return this
            }

            override fun clear(): SharedPreferences.Editor {
                clearRequested = true
                pending.clear()
                return this
            }

            override fun commit(): Boolean {
                apply()
                return true
            }

            override fun apply() {
                applyCount++
                if (clearRequested) {
                    data.clear()
                }
                pending.forEach { (k, v) ->
                    if (v == null) data.remove(k) else data[k] = v
                }
            }
        }
    }

    private fun createMockContext(prefsByName: MutableMap<String, CountingSharedPreferences>): Context {
        val ctx = mock(Context::class.java)
        `when`(ctx.applicationContext).thenReturn(ctx)
        `when`(ctx.getSharedPreferences(anyString(), anyInt())).thenAnswer { inv ->
            val name = inv.getArgument<String>(0)
            prefsByName.getOrPut(name) { CountingSharedPreferences() }
        }
        return ctx
    }

    private fun chatModel(
        id: Long,
        type: ChatType,
        isMuted: Boolean = false,
    ): ChatModel =
        ChatModel(
            id = id,
            title = "Chat $id",
            lastMessage = "Hi",
            time = "12:00",
            unreadCount = 0,
            chatType = type,
            avatarLetters = "C",
            isMuted = isMuted,
        )

    @Test
    fun sync100UnchangedChats_performsZeroApplyCallsAndZeroStringSetCopies() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val testScope = TestScope(dispatcher)
            val prefsByName = LinkedHashMap<String, CountingSharedPreferences>()
            val ctx = createMockContext(prefsByName)
            val legacyPrefs = prefsByName.getOrPut("teleflip_prefs") { CountingSharedPreferences() }
            val slot1Prefs = prefsByName.getOrPut(AccountSlotPolicy.mutePrefsName(1)) { CountingSharedPreferences() }
            slot1Prefs.data[NotificationMuteStore.PREF_MIGRATED_V1] = true
            slot1Prefs.data[NotificationMuteStore.PREF_MUTED_CHATS] = (1L..50L).map { it.toString() }.toSet()
            slot1Prefs.data[NotificationMuteStore.PREF_MUTED_SOUND_CHATS] = (1L..10L).map { it.toString() }.toSet()

            val flow =
                NotificationMuteFlow(
                    context = ctx,
                    prefs = legacyPrefs,
                    scope = testScope,
                    tdClient = { null },
                    chatMap = LinkedHashMap(),
                    chatNotificationSettingsCache = BoundedCache(256),
                    mutateChat = { _, _ -> false },
                    mutateAllChats = { false },
                    reportOperationError = {},
                    ioDispatcher = dispatcher,
                    flushDebounceMs = 300L,
                )
            testScope.advanceUntilIdle()

            val baselineGetStringSet = slot1Prefs.getStringSetCount
            val baselineApply = slot1Prefs.applyCount
            val baselineLegacyApply = legacyPrefs.applyCount

            // Sync 100 chats (50 already muted, 50 already unmuted) + unchanged sound mutes.
            for (id in 1L..100L) {
                flow.persistChatMuted(id, id <= 50L)
                flow.persistChatSoundMuted(id, id <= 10L)
            }
            testScope.advanceUntilIdle()

            assertEquals("Expected zero apply() calls for unchanged chats", baselineApply, slot1Prefs.applyCount)
            assertEquals("Expected zero StringSet reads/copies for unchanged chats", baselineGetStringSet, slot1Prefs.getStringSetCount)
            assertEquals("Expected zero putStringSet() calls for unchanged chats", 0, slot1Prefs.putStringSetCount)
            assertEquals("Expected zero writes to shared teleflip_prefs", baselineLegacyApply, legacyPrefs.applyCount)
        }

    @Test
    fun sync100NewlyMutedChats_batchesIntoSingleDebouncedApplyToDedicatedPrefs() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val testScope = TestScope(dispatcher)
            val prefsByName = LinkedHashMap<String, CountingSharedPreferences>()
            val ctx = createMockContext(prefsByName)
            val legacyPrefs = prefsByName.getOrPut("teleflip_prefs") { CountingSharedPreferences() }
            val slot1Prefs = prefsByName.getOrPut(AccountSlotPolicy.mutePrefsName(1)) { CountingSharedPreferences() }

            val flow =
                NotificationMuteFlow(
                    context = ctx,
                    prefs = legacyPrefs,
                    scope = testScope,
                    tdClient = { null },
                    chatMap = LinkedHashMap(),
                    chatNotificationSettingsCache = BoundedCache(256),
                    mutateChat = { _, _ -> false },
                    mutateAllChats = { false },
                    reportOperationError = {},
                    ioDispatcher = dispatcher,
                    flushDebounceMs = 300L,
                )
            testScope.advanceUntilIdle()

            for (id in 1L..100L) {
                flow.persistChatMuted(id, true)
            }

            // Before debounce window completes, in-memory state is updated but disk has not been written.
            assertTrue(flow.isChatMuted(1L))
            assertTrue(flow.isChatMuted(100L))
            assertEquals("Expected zero disk writes before debounce expires", 0, slot1Prefs.applyCount)

            // Advance past debounce window -> exactly one batched apply().
            testScope.advanceTimeBy(350L)
            testScope.advanceUntilIdle()

            assertEquals("Expected single batched apply() after debounce", 1, slot1Prefs.applyCount)
            assertEquals("Expected zero writes to shared teleflip_prefs", 0, legacyPrefs.applyCount)
            @Suppress("UNCHECKED_CAST")
            val persisted = slot1Prefs.data[NotificationMuteStore.PREF_MUTED_CHATS] as? Set<String>
            assertEquals(100, persisted?.size)
            assertTrue(persisted!!.contains("1"))
            assertTrue(persisted.contains("100"))
        }

    @Test
    fun explicitUserMuteToggle_flushesImmediatelyWithoutWaitingForDebounce() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val testScope = TestScope(dispatcher)
            val prefsByName = LinkedHashMap<String, CountingSharedPreferences>()
            val ctx = createMockContext(prefsByName)
            val legacyPrefs = prefsByName.getOrPut("teleflip_prefs") { CountingSharedPreferences() }
            val slot1Prefs = prefsByName.getOrPut(AccountSlotPolicy.mutePrefsName(1)) { CountingSharedPreferences() }
            val mockClient = mock(Client::class.java)

            val flow =
                NotificationMuteFlow(
                    context = ctx,
                    prefs = legacyPrefs,
                    scope = testScope,
                    tdClient = { mockClient },
                    chatMap = LinkedHashMap(),
                    chatNotificationSettingsCache = BoundedCache(256),
                    mutateChat = { _, _ -> true },
                    mutateAllChats = { false },
                    reportOperationError = {},
                    ioDispatcher = dispatcher,
                    flushDebounceMs = 5_000L,
                )
            testScope.advanceUntilIdle()

            flow.setChatNotificationMute(777L, 3600)

            // Must be durable immediately without advancing virtual time.
            assertEquals(1, slot1Prefs.applyCount)
            assertEquals(0, legacyPrefs.applyCount)
            @Suppress("UNCHECKED_CAST")
            val persisted = slot1Prefs.data[NotificationMuteStore.PREF_MUTED_CHATS] as? Set<String>
            assertTrue(persisted!!.contains("777"))
        }

    @Test
    fun applyScopeNotificationSettingsForChannels_onlyChecksChannelChatsAndSkipsUnchangedScopeFlags() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val testScope = TestScope(dispatcher)
            val prefsByName = LinkedHashMap<String, CountingSharedPreferences>()
            val ctx = createMockContext(prefsByName)
            val legacyPrefs = prefsByName.getOrPut("teleflip_prefs") { CountingSharedPreferences() }
            val slot1Prefs = prefsByName.getOrPut(AccountSlotPolicy.mutePrefsName(1)) { CountingSharedPreferences() }

            val chatMap =
                linkedMapOf(
                    10L to chatModel(10L, ChatType.DIRECT, isMuted = false),
                    20L to chatModel(20L, ChatType.GROUP, isMuted = false),
                    30L to chatModel(30L, ChatType.CHANNEL, isMuted = false),
                )
            val settingsCache = BoundedCache<Long, TdApi.ChatNotificationSettings>(64)
            listOf(10L, 20L, 30L).forEach { id ->
                settingsCache[id] =
                    TdApi.ChatNotificationSettings().apply {
                        useDefaultMuteFor = true
                        muteFor = 0
                    }
            }

            val flow =
                NotificationMuteFlow(
                    context = ctx,
                    prefs = legacyPrefs,
                    scope = testScope,
                    tdClient = { null },
                    chatMap = chatMap,
                    chatNotificationSettingsCache = settingsCache,
                    mutateChat = { id, transform ->
                        chatMap[id]?.let { chatMap[id] = transform(it) }
                        true
                    },
                    mutateAllChats = { transform ->
                        chatMap.keys.toList().forEach { id ->
                            chatMap[id]?.let { chatMap[id] = transform(it) }
                        }
                        true
                    },
                    reportOperationError = {},
                    ioDispatcher = dispatcher,
                    flushDebounceMs = 300L,
                )
            // Pre-mark private/group scopes as muted in memory (simulating stale chatModel)
            // to prove channel scope sweep does NOT touch private or group chats.
            flow.scopePrivateChatsMuted = true
            flow.scopeGroupChatsMuted = true
            testScope.advanceUntilIdle()

            val channelScopeSettings =
                TdApi.ScopeNotificationSettings().apply {
                    muteFor = 31536000
                    showPreview = true
                }
            flow.handleScopeNotificationSettingsUpdated(
                TdApi.NotificationSettingsScopeChannelChats(),
                channelScopeSettings,
            )
            testScope.advanceUntilIdle()

            assertTrue("Channel chat should be muted by channel scope", chatMap[30L]!!.isMuted)
            assertFalse("Direct chat should be skipped by channel scope", chatMap[10L]!!.isMuted)
            assertFalse("Group chat should be skipped by channel scope", chatMap[20L]!!.isMuted)
            assertTrue(flow.isPersistedChatMuted(30L))
            assertFalse(flow.isPersistedChatMuted(10L))
            assertFalse(flow.isPersistedChatMuted(20L))

            val appliesAfterFirstUpdate = slot1Prefs.applyCount
            assertEquals(1, appliesAfterFirstUpdate)

            // Re-applying identical channel scope settings should perform zero writes.
            flow.handleScopeNotificationSettingsUpdated(
                TdApi.NotificationSettingsScopeChannelChats(),
                channelScopeSettings,
            )
            testScope.advanceUntilIdle()
            assertEquals("Unchanged scope settings must not trigger disk writes", appliesAfterFirstUpdate, slot1Prefs.applyCount)
        }

    @Test
    fun legacyKeysInTeleflipPrefs_migrateToSlot1OnceAndAreDeletedFromTeleflipPrefs() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val testScope = TestScope(dispatcher)
            val prefsByName = LinkedHashMap<String, CountingSharedPreferences>()
            val ctx = createMockContext(prefsByName)
            val legacyPrefs = prefsByName.getOrPut("teleflip_prefs") { CountingSharedPreferences() }
            val slot1Prefs = prefsByName.getOrPut(AccountSlotPolicy.mutePrefsName(1)) { CountingSharedPreferences() }

            legacyPrefs.data[NotificationMuteStore.PREF_MUTED_CHATS] = setOf("101", "102")
            legacyPrefs.data[NotificationMuteStore.PREF_MUTED_SOUND_CHATS] = setOf("202")
            legacyPrefs.data[NotificationMuteStore.PREF_SCOPE_CHANNEL_MUTED] = true
            legacyPrefs.data[NotificationMuteStore.PREF_SCOPE_PRIVATE_SHOW_PREVIEW] = false
            legacyPrefs.data[NotificationMuteStore.PREF_CHAT_SOUND_URI_PREFIX + 42] = "content://sound/42"
            legacyPrefs.data["unrelated_subsystem_key"] = "keep_me"

            val flow =
                NotificationMuteFlow(
                    context = ctx,
                    prefs = legacyPrefs,
                    scope = testScope,
                    tdClient = { null },
                    chatMap = LinkedHashMap(),
                    chatNotificationSettingsCache = BoundedCache(64),
                    mutateChat = { _, _ -> false },
                    mutateAllChats = { false },
                    reportOperationError = {},
                    ioDispatcher = dispatcher,
                )
            testScope.advanceUntilIdle()

            // Migrated values are loaded and served from slot 1.
            assertTrue(flow.isChatMuted(101L))
            assertTrue(flow.isChatMuted(102L))
            assertTrue(flow.isChatSoundMuted(202L))
            assertTrue(flow.scopeChannelChatsMuted)
            assertFalse(flow.scopePrivateChatsShowPreview)
            assertEquals("content://sound/42", flow.getChatSoundUri(42L))

            // Dedicated slot 1 file holds migrated values and sentinel.
            assertTrue(slot1Prefs.getBoolean(NotificationMuteStore.PREF_MIGRATED_V1, false))
            assertEquals(setOf("101", "102"), slot1Prefs.data[NotificationMuteStore.PREF_MUTED_CHATS])
            assertEquals(setOf("202"), slot1Prefs.data[NotificationMuteStore.PREF_MUTED_SOUND_CHATS])

            // Legacy mute keys removed from teleflip_prefs while unrelated keys remain intact.
            assertFalse(legacyPrefs.contains(NotificationMuteStore.PREF_MUTED_CHATS))
            assertFalse(legacyPrefs.contains(NotificationMuteStore.PREF_MUTED_SOUND_CHATS))
            assertFalse(legacyPrefs.contains(NotificationMuteStore.PREF_SCOPE_CHANNEL_MUTED))
            assertFalse(legacyPrefs.contains(NotificationMuteStore.PREF_SCOPE_PRIVATE_SHOW_PREVIEW))
            assertFalse(legacyPrefs.contains(NotificationMuteStore.PREF_CHAT_SOUND_URI_PREFIX + 42))
            assertEquals("keep_me", legacyPrefs.data["unrelated_subsystem_key"])
        }

    @Test
    fun accountSwitch_flushesOutgoingSlotAndIsolatesTargetSlot() =
        runTest {
            val prefsByName = LinkedHashMap<String, CountingSharedPreferences>()
            val ctx = createMockContext(prefsByName)
            val slot1Prefs = prefsByName.getOrPut(AccountSlotPolicy.mutePrefsName(1)) { CountingSharedPreferences() }
            val slot2Prefs = prefsByName.getOrPut(AccountSlotPolicy.mutePrefsName(2)) { CountingSharedPreferences() }
            slot2Prefs.data[NotificationMuteStore.PREF_MUTED_CHATS] = setOf("2001")
            AccountSlots.markOccupied(ctx, 1)
            AccountSlots.markOccupied(ctx, 2)
            AccountSlots.setActiveSlot(ctx, 1)

            val manager = TelegramManager(ctx)
            // Mutate slot 1 (dirty in memory, not yet debounced-flushed).
            manager.persistChatMuted(1001L, true)
            assertTrue(manager.isChatMuted(1001L))
            assertFalse(manager.isChatMuted(2001L))

            // Switch to slot 2 via AccountSwitchFlow.
            var switched = false
            manager.switchAccountSlot(2) { ok, _ -> switched = ok }
            assertTrue(switched)

            // Outgoing slot 1 dirty state must have been flushed to slot 1's file.
            assertEquals(setOf("1001"), slot1Prefs.data[NotificationMuteStore.PREF_MUTED_CHATS])

            // Slot 2 must have its own mute state and NOT see slot 1's muted chat.
            assertFalse("Slot 1 muted chat must not leak into slot 2", manager.isChatMuted(1001L))
            assertTrue("Slot 2 muted chat must be loaded", manager.isChatMuted(2001L))

            // Mutating slot 2 writes only to slot 2's file.
            manager.persistChatMuted(2002L, true)
            manager.flushNotificationMuteWritesForTesting()
            assertEquals(setOf("1001"), slot1Prefs.data[NotificationMuteStore.PREF_MUTED_CHATS])
            assertEquals(setOf("2001", "2002"), slot2Prefs.data[NotificationMuteStore.PREF_MUTED_CHATS])
        }

    @Test
    fun logout_clearsLoggedOutSlotMutePrefsFileAndPreservesFallbackSlot() =
        runTest {
            val prefsByName = LinkedHashMap<String, CountingSharedPreferences>()
            val ctx = createMockContext(prefsByName)
            val slot1Prefs = prefsByName.getOrPut(AccountSlotPolicy.mutePrefsName(1)) { CountingSharedPreferences() }
            val slot2Prefs = prefsByName.getOrPut(AccountSlotPolicy.mutePrefsName(2)) { CountingSharedPreferences() }
            slot1Prefs.data[NotificationMuteStore.PREF_MUTED_CHATS] = setOf("1001")
            slot2Prefs.data[NotificationMuteStore.PREF_MUTED_CHATS] = setOf("2001")
            AccountSlots.markOccupied(ctx, 1)
            AccountSlots.markOccupied(ctx, 2)
            AccountSlots.setActiveSlot(ctx, 2)

            val manager = TelegramManager(ctx)
            manager.setTdClientForTesting(mock(Client::class.java))
            assertTrue(manager.isChatMuted(2001L))

            manager.logOut()

            // Slot 2's mute preferences file must be cleared.
            assertTrue("Logged-out slot 2 prefs should be empty", slot2Prefs.data.isEmpty())
            // Fallback slot 1's mute preferences remain intact and loaded.
            assertEquals(1, AccountSlots.activeSlot(ctx))
            assertTrue(manager.isChatMuted(1001L))
            assertFalse(manager.isChatMuted(2001L))
            assertEquals(setOf("1001"), slot1Prefs.data[NotificationMuteStore.PREF_MUTED_CHATS])
        }

    @Test
    fun publicSearchResults_doNotPersistMutedChatIds() =
        runTest {
            val prefsByName = LinkedHashMap<String, CountingSharedPreferences>()
            val ctx = createMockContext(prefsByName)
            val slot1Prefs = prefsByName.getOrPut(AccountSlotPolicy.mutePrefsName(1)) { CountingSharedPreferences() }
            val mockClient = mock(Client::class.java)
            val sent = mutableListOf<Pair<TdApi.Function<*>, Client.ResultHandler?>>()
            `when`(mockClient.send(any(), any())).thenAnswer { inv ->
                sent.add(inv.getArgument<TdApi.Function<*>>(0) to inv.getArgument<Client.ResultHandler?>(1))
                Unit
            }

            val manager = TelegramManager(ctx)
            manager.setTdClientForTesting(mockClient)
            manager.searchPublicChats("public_channel") {}

            val searchCall = sent.first { it.first is TdApi.SearchPublicChats }
            searchCall.second?.onResult(
                TdApi.Chats().apply {
                    totalCount = 1
                    chatIds = longArrayOf(9090L)
                },
            )
            val getChatCall = sent.first { it.first is TdApi.GetChat && (it.first as TdApi.GetChat).chatId == 9090L }
            val publicChat =
                TdApi.Chat().apply {
                    id = 9090L
                    title = "Public Channel"
                    type = TdApi.ChatTypeSupergroup(9090L, true)
                    notificationSettings =
                        TdApi.ChatNotificationSettings().apply {
                            useDefaultMuteFor = false
                            muteFor = 2147483647
                        }
                }
            getChatCall.second?.onResult(publicChat)
            manager.flushNotificationMuteWritesForTesting()

            assertFalse(
                "Transient public search result must not be persisted in muted chat IDs",
                manager.getPersistedMutedChatIds().contains("9090"),
            )
            assertNull(slot1Prefs.data[NotificationMuteStore.PREF_MUTED_CHATS])
        }
}
