package com.teleflip.app.telegram

import android.content.Context
import android.content.SharedPreferences
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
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
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyBoolean
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.atLeastOnce
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`

@OptIn(ExperimentalCoroutinesApi::class)
class NotificationScopeSettingsTest {
    private lateinit var mockContext: Context
    private lateinit var mockPrefs: SharedPreferences
    private lateinit var mockEditor: SharedPreferences.Editor
    private lateinit var mockClient: Client
    private val prefStorage = mutableMapOf<String, Any>()

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        mockContext = mock(Context::class.java)
        mockPrefs = mock(SharedPreferences::class.java)
        mockEditor = mock(SharedPreferences.Editor::class.java)
        mockClient = mock(Client::class.java)
        prefStorage.clear()

        `when`(mockContext.getSharedPreferences(anyString(), anyInt())).thenReturn(mockPrefs)
        `when`(mockPrefs.edit()).thenReturn(mockEditor)
        `when`(mockPrefs.contains(anyString())).thenAnswer {
            prefStorage.containsKey(it.getArgument(0))
        }
        `when`(mockEditor.putBoolean(anyString(), anyBoolean())).thenAnswer {
            prefStorage[it.getArgument(0)] = it.getArgument(1)
            mockEditor
        }
        `when`(mockPrefs.getBoolean(anyString(), anyBoolean())).thenAnswer {
            (prefStorage[it.getArgument(0)] as? Boolean) ?: (it.getArgument(1) as Boolean)
        }
        `when`(mockEditor.putInt(anyString(), anyInt())).thenAnswer {
            prefStorage[it.getArgument(0)] = it.getArgument(1)
            mockEditor
        }
        `when`(mockEditor.putString(anyString(), anyString())).thenAnswer {
            prefStorage[it.getArgument(0)] = it.getArgument(1)
            mockEditor
        }
        `when`(mockPrefs.getString(anyString(), any())).thenAnswer {
            (prefStorage[it.getArgument(0)] as? String) ?: (it.getArgument(1) as? String)
        }
        `when`(mockEditor.remove(anyString())).thenAnswer {
            prefStorage.remove(it.getArgument(0))
            mockEditor
        }
        `when`(mockPrefs.all).thenAnswer {
            HashMap(prefStorage)
        }
        `when`(mockEditor.putLong(anyString(), anyLong())).thenAnswer {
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
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun testScopeShowPreviewResolution_respectsPerChatOverrideAndScopeDefault() {
        val manager = TelegramManager(mockContext)
        manager.setChatsForTesting(
            listOf(
                ChatModel(1L, "Alice", "", "", 0, ChatType.DIRECT, "A"),
                ChatModel(2L, "Team", "", "", 0, ChatType.GROUP, "T"),
                ChatModel(3L, "News", "", "", 0, ChatType.CHANNEL, "N"),
            ),
        )

        // Disable previews for private chats, keep enabled for groups and channels
        manager.handleScopeNotificationSettingsUpdated(
            TdApi.NotificationSettingsScopePrivateChats(),
            TdApi.ScopeNotificationSettings().apply {
                muteFor = 0
                showPreview = false
            },
        )
        manager.handleScopeNotificationSettingsUpdated(
            TdApi.NotificationSettingsScopeGroupChats(),
            TdApi.ScopeNotificationSettings().apply {
                muteFor = 0
                showPreview = true
            },
        )

        // Default-inheriting private chat hides preview
        manager.chatNotificationSettingsCache[1L] =
            TdApi.ChatNotificationSettings().apply {
                useDefaultShowPreview = true
                showPreview = true
            }
        assertFalse(manager.shouldShowChatPreview(1L))

        // Per-chat override enables preview even when scope disables it
        manager.chatNotificationSettingsCache[1L] =
            TdApi.ChatNotificationSettings().apply {
                useDefaultShowPreview = false
                showPreview = true
            }
        assertTrue(manager.shouldShowChatPreview(1L))

        // Per-chat override disables preview even when group scope enables it
        manager.chatNotificationSettingsCache[2L] =
            TdApi.ChatNotificationSettings().apply {
                useDefaultShowPreview = false
                showPreview = false
            }
        assertFalse(manager.shouldShowChatPreview(2L))

        // Group using default inherits scope true
        manager.chatNotificationSettingsCache[2L] =
            TdApi.ChatNotificationSettings().apply {
                useDefaultShowPreview = true
                showPreview = false
            }
        assertTrue(manager.shouldShowChatPreview(2L))
    }

    @Test
    fun testScopeMuteAndPreviewPersistAcrossManagerRestarts() {
        val firstManager = TelegramManager(mockContext)
        firstManager.handleScopeNotificationSettingsUpdated(
            TdApi.NotificationSettingsScopeGroupChats(),
            TdApi.ScopeNotificationSettings().apply {
                muteFor = TelegramManager.DEFAULT_MUTE_DURATION_SECONDS
                showPreview = false
            },
        )

        // Scope flags persist via the 300 ms debounced flush; a restart
        // reads disk, so complete the pending write first (same seam
        // NotificationMuteStoreTest uses).
        firstManager.flushNotificationMuteWritesForTesting()

        val restartedManager = TelegramManager(mockContext)
        assertTrue(restartedManager.scopeGroupChatsMuted)
        assertFalse(restartedManager.scopeGroupChatsShowPreview)
        assertFalse(restartedManager.scopePrivateChatsMuted)
        assertTrue(restartedManager.scopePrivateChatsShowPreview)
    }

    @Test
    fun testSetScopeNotificationSettings_preservesUntouchedFieldsAndUpdatesDefaultChats() {
        val manager = TelegramManager(mockContext)
        manager.setTdClientForTesting(mockClient)

        val groupChat = ChatModel(10L, "Family", "", "", 0, ChatType.GROUP, "F", isMuted = false)
        manager.setChatsForTesting(listOf(groupChat))
        manager.chatNotificationSettingsCache[10L] =
            TdApi.ChatNotificationSettings().apply {
                useDefaultMuteFor = true
                muteFor = 0
            }

        // Seed cached scope settings with custom non-mute/preview fields
        val existing =
            TdApi.ScopeNotificationSettings(
                0,
                777L,
                true,
                false,
                true,
                888L,
                false,
                true,
                true,
            )
        manager.handleScopeNotificationSettingsUpdated(TdApi.NotificationSettingsScopeGroupChats(), existing)

        `when`(mockClient.send(any(), any())).thenAnswer { invocation ->
            val handler = invocation.getArgument<Client.ResultHandler>(1)
            handler?.onResult(TdApi.Ok())
            Unit
        }

        var callbackSuccess: Boolean? = null
        manager.setScopeNotificationSettings(
            scope = TdApi.NotificationSettingsScopeGroupChats(),
            muteFor = TelegramManager.DEFAULT_MUTE_DURATION_SECONDS,
            showPreview = false,
        ) { success, _ ->
            callbackSuccess = success
        }

        assertEquals(true, callbackSuccess)
        assertTrue(manager.scopeGroupChatsMuted)
        assertFalse(manager.scopeGroupChatsShowPreview)
        manager.flushChatListNowForTesting()
        assertTrue(manager.chats.value.first().isMuted)

        val captor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        verify(mockClient, atLeastOnce()).send(captor.capture(), any())
        val req = captor.allValues.filterIsInstance<TdApi.SetScopeNotificationSettings>().first()
        assertEquals(TdApi.NotificationSettingsScopeGroupChats.CONSTRUCTOR, req.scope.constructor)
        assertEquals(TelegramManager.DEFAULT_MUTE_DURATION_SECONDS, req.notificationSettings.muteFor)
        assertFalse(req.notificationSettings.showPreview)
        assertEquals(777L, req.notificationSettings.soundId)
        assertFalse(req.notificationSettings.useDefaultMuteStories)
        assertTrue(req.notificationSettings.muteStories)
        assertEquals(888L, req.notificationSettings.storySoundId)
        assertFalse(req.notificationSettings.showStoryPoster)
        assertTrue(req.notificationSettings.disablePinnedMessageNotifications)
        assertTrue(req.notificationSettings.disableMentionNotifications)
    }

    @Test
    fun testSetScopeNotificationSettings_rollsBackStateAndChatsOnTdlibError() {
        val manager = TelegramManager(mockContext)
        manager.setTdClientForTesting(mockClient)

        val groupChat = ChatModel(20L, "Dev Group", "", "", 0, ChatType.GROUP, "DG", isMuted = false)
        manager.setChatsForTesting(listOf(groupChat))
        manager.chatNotificationSettingsCache[20L] =
            TdApi.ChatNotificationSettings().apply {
                useDefaultMuteFor = true
                muteFor = 0
            }

        val initial =
            TdApi.ScopeNotificationSettings(
                0,
                555L,
                true,
                true,
                false,
                0L,
                true,
                false,
                true,
            )
        manager.handleScopeNotificationSettingsUpdated(TdApi.NotificationSettingsScopeGroupChats(), initial)

        var capturedHandler: Client.ResultHandler? = null
        `when`(mockClient.send(any(), any())).thenAnswer { invocation ->
            capturedHandler = invocation.getArgument(1)
            Unit
        }

        var resultSuccess: Boolean? = null
        var resultError: String? = null
        manager.setScopeNotificationSettings(
            scope = TdApi.NotificationSettingsScopeGroupChats(),
            muteFor = TelegramManager.DEFAULT_MUTE_DURATION_SECONDS,
            showPreview = false,
        ) { success, err ->
            resultSuccess = success
            resultError = err
        }

        // Optimistic update applied before TDLib responds
        assertTrue(manager.scopeGroupChatsMuted)
        assertFalse(manager.scopeGroupChatsShowPreview)
        manager.flushChatListNowForTesting()
        assertTrue(manager.chats.value.first().isMuted)

        // Simulate TDLib failure
        capturedHandler?.onResult(TdApi.Error(500, "NETWORK_UNREACHABLE"))
        manager.flushChatListNowForTesting()

        // State and cached chats are rolled back
        assertEquals(false, resultSuccess)
        assertEquals("NETWORK_UNREACHABLE", resultError)
        assertFalse(manager.scopeGroupChatsMuted)
        assertTrue(manager.scopeGroupChatsShowPreview)
        assertFalse(manager.chats.value.first().isMuted)
        val restored = manager.getScopeNotificationSettings(TdApi.NotificationSettingsScopeGroupChats())
        assertEquals(0, restored.muteFor)
        assertTrue(restored.showPreview)
        assertEquals(555L, restored.soundId)
    }

    @Test
    fun testGetChatNotificationSettingsExceptions_resolvesCachedAndUncachedChats() {
        val manager = TelegramManager(mockContext)
        manager.setTdClientForTesting(mockClient)
        manager.setChatsForTesting(
            listOf(
                ChatModel(101L, "Family Chat", "", "", 0, ChatType.GROUP, "FC", isMuted = true),
                ChatModel(102L, "Work Updates", "", "", 0, ChatType.GROUP, "WU", isMuted = false),
            ),
        )
        manager.persistChatSoundMuted(102L, true)

        val fetchedChatIds = mutableListOf<Long>()
        `when`(mockClient.send(any(), any())).thenAnswer { invocation ->
            val fn = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler>(1)
            when (fn) {
                is TdApi.GetChatNotificationSettingsExceptions -> {
                    handler?.onResult(TdApi.Chats(3, longArrayOf(101L, 102L, 103L)))
                }
                is TdApi.GetChat -> {
                    fetchedChatIds.add(fn.chatId)
                    val chat =
                        TdApi.Chat().apply {
                            id = fn.chatId
                            title = "Weekend Trip"
                            notificationSettings =
                                TdApi.ChatNotificationSettings().apply {
                                    useDefaultMuteFor = false
                                    muteFor = 0
                                    useDefaultSound = false
                                    soundId = 99L
                                }
                        }
                    handler?.onResult(chat)
                }
            }
            Unit
        }

        var resultList: List<NotificationExceptionChat>? = null
        var resultErr: String? = "unset"
        manager.getChatNotificationSettingsExceptions(TdApi.NotificationSettingsScopeGroupChats()) { list, err ->
            resultList = list
            resultErr = err
        }

        assertNull(resultErr)
        assertEquals(listOf(103L), fetchedChatIds)
        val items = resultList!!
        assertEquals(3, items.size)
        assertEquals(101L, items[0].chatId)
        assertEquals("Family Chat", items[0].title)
        assertTrue(items[0].isMuted)
        assertEquals(102L, items[1].chatId)
        assertEquals("Work Updates", items[1].title)
        assertFalse(items[1].isMuted)
        assertTrue(items[1].isSoundMuted)
        assertEquals(103L, items[2].chatId)
        assertEquals("Weekend Trip", items[2].title)
        assertFalse(items[2].isMuted)
        assertFalse(items[2].isSoundMuted)
        assertTrue(items[2].hasCustomSound)
        assertEquals(99L, manager.chatNotificationSettingsCache[103L]?.soundId)
    }

    @Test
    fun testGetChatNotificationSettingsExceptions_handlesEmptyAndTdlibError() {
        val manager = TelegramManager(mockContext)
        manager.setTdClientForTesting(mockClient)

        `when`(mockClient.send(any(), any())).thenAnswer { invocation ->
            val handler = invocation.getArgument<Client.ResultHandler>(1)
            handler?.onResult(TdApi.Chats(0, LongArray(0)))
            Unit
        }

        var emptyResult: List<NotificationExceptionChat>? = null
        var emptyErr: String? = "unset"
        manager.getChatNotificationSettingsExceptions(TdApi.NotificationSettingsScopePrivateChats()) { list, err ->
            emptyResult = list
            emptyErr = err
        }
        assertNull(emptyErr)
        assertEquals(emptyList<NotificationExceptionChat>(), emptyResult)

        `when`(mockClient.send(any(), any())).thenAnswer { invocation ->
            val handler = invocation.getArgument<Client.ResultHandler>(1)
            handler?.onResult(TdApi.Error(500, "SCOPE_FAILED"))
            Unit
        }

        var errorResult: List<NotificationExceptionChat>? = null
        var errorMsg: String? = null
        manager.getChatNotificationSettingsExceptions(TdApi.NotificationSettingsScopeChannelChats()) { list, err ->
            errorResult = list
            errorMsg = err
        }
        assertEquals(emptyList<NotificationExceptionChat>(), errorResult)
        assertEquals("SCOPE_FAILED", errorMsg)
    }

    @Test
    fun testResetAllNotificationSettings_clearsCachesFlagsPrefsAndReloadsScopes() {
        val manager = TelegramManager(mockContext)
        manager.setTdClientForTesting(mockClient)

        manager.setChatsForTesting(
            listOf(ChatModel(40L, "Muted Group", "", "", 0, ChatType.GROUP, "MG", isMuted = true)),
        )
        manager.chatNotificationSettingsCache[40L] =
            TdApi.ChatNotificationSettings().apply {
                useDefaultMuteFor = false
                muteFor = TelegramManager.DEFAULT_MUTE_DURATION_SECONDS
            }
        manager.persistChatMuted(40L, true)
        manager.persistChatSoundMuted(40L, true)
        manager.persistChatSoundUri(40L, "content://media/internal/audio/media/chime")
        manager.handleScopeNotificationSettingsUpdated(
            TdApi.NotificationSettingsScopeGroupChats(),
            TdApi.ScopeNotificationSettings().apply {
                muteFor = TelegramManager.DEFAULT_MUTE_DURATION_SECONDS
                showPreview = false
            },
        )

        val sentFunctions = mutableListOf<TdApi.Function<*>>()
        `when`(mockClient.send(any(), any())).thenAnswer { invocation ->
            val fn = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler>(1)
            sentFunctions.add(fn)
            if (fn is TdApi.ResetAllNotificationSettings) {
                handler?.onResult(TdApi.Ok())
            }
            Unit
        }

        var callbackSuccess: Boolean? = null
        var callbackErr: String? = "unset"
        manager.resetAllNotificationSettings { success, err ->
            callbackSuccess = success
            callbackErr = err
        }
        manager.flushChatListNowForTesting()

        assertEquals(true, callbackSuccess)
        assertNull(callbackErr)
        assertEquals(0, manager.chatNotificationSettingsCache.size())
        assertFalse(manager.scopeGroupChatsMuted)
        assertTrue(manager.scopeGroupChatsShowPreview)
        assertTrue(manager.getPersistedMutedChatIds().isEmpty())
        assertTrue(manager.getPersistedMutedSoundChatIds().isEmpty())
        assertNull(manager.getChatSoundUri(40L))
        assertFalse(manager.chats.value.first().isMuted)
        assertEquals(1, sentFunctions.filterIsInstance<TdApi.ResetAllNotificationSettings>().size)
        assertEquals(3, sentFunctions.filterIsInstance<TdApi.GetScopeNotificationSettings>().size)
    }

    @Test
    fun testResetAllNotificationSettings_preservesLocalCachesOnTdlibError() {
        val manager = TelegramManager(mockContext)
        manager.setTdClientForTesting(mockClient)

        manager.setChatsForTesting(
            listOf(ChatModel(50L, "Keep Muted", "", "", 0, ChatType.GROUP, "KM", isMuted = true)),
        )
        manager.chatNotificationSettingsCache[50L] =
            TdApi.ChatNotificationSettings().apply {
                useDefaultMuteFor = false
                muteFor = TelegramManager.DEFAULT_MUTE_DURATION_SECONDS
            }
        manager.persistChatMuted(50L, true)
        manager.persistChatSoundUri(50L, "content://media/internal/audio/media/beep")
        manager.handleScopeNotificationSettingsUpdated(
            TdApi.NotificationSettingsScopeGroupChats(),
            TdApi.ScopeNotificationSettings().apply {
                muteFor = TelegramManager.DEFAULT_MUTE_DURATION_SECONDS
                showPreview = false
            },
        )

        `when`(mockClient.send(any(), any())).thenAnswer { invocation ->
            val handler = invocation.getArgument<Client.ResultHandler>(1)
            handler?.onResult(TdApi.Error(500, "RESET_FAILED"))
            Unit
        }

        var callbackSuccess: Boolean? = null
        var callbackErr: String? = null
        manager.resetAllNotificationSettings { success, err ->
            callbackSuccess = success
            callbackErr = err
        }
        manager.flushChatListNowForTesting()

        assertEquals(false, callbackSuccess)
        assertEquals("RESET_FAILED", callbackErr)
        assertEquals(1, manager.chatNotificationSettingsCache.size())
        assertTrue(manager.scopeGroupChatsMuted)
        assertFalse(manager.scopeGroupChatsShowPreview)
        assertTrue(manager.getPersistedMutedChatIds().contains("50"))
        assertEquals("content://media/internal/audio/media/beep", manager.getChatSoundUri(50L))
        assertTrue(manager.chats.value.first().isMuted)
    }

    @Test
    fun testSetScopeNotificationSettings_updatesMentionsPinnedAndSoundMutedAndPersistsAcrossRestart() {
        val manager = TelegramManager(mockContext)
        manager.setTdClientForTesting(mockClient)
        `when`(mockClient.send(any(), any())).thenAnswer { invocation ->
            val handler = invocation.getArgument<Client.ResultHandler>(1)
            handler?.onResult(TdApi.Ok())
            Unit
        }

        val groupScope = TdApi.NotificationSettingsScopeGroupChats()
        manager.setScopeNotificationSettings(
            scope = groupScope,
            muteFor = 0,
            showPreview = true,
            disablePinnedMessageNotifications = true,
            disableMentionNotifications = true,
            isSoundMuted = true,
        )
        manager.setScopeSoundUri(groupScope, "content://media/external/audio/media/77")
        manager.setScopeVibrateEnabled(groupScope, false)
        manager.setBadgeCounterPrefs(BadgeCounterPrefs(showBadge = true, includeMutedChats = false, countUnreadMessages = false))
        manager.setInAppNotificationPrefs(InAppNotificationPrefs(soundsEnabled = false, vibrateEnabled = false, previewEnabled = true))
        manager.flushNotificationMuteWritesForTesting()

        val captor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        verify(mockClient, atLeastOnce()).send(captor.capture(), any())
        val req = captor.allValues.filterIsInstance<TdApi.SetScopeNotificationSettings>().last()
        assertTrue(req.notificationSettings.disablePinnedMessageNotifications)
        assertTrue(req.notificationSettings.disableMentionNotifications)
        assertEquals(0L, req.notificationSettings.soundId)

        // Simulate app restart with same prefs storage
        val restarted = TelegramManager(mockContext)
        assertTrue(restarted.isScopeDisablePinnedMessages(groupScope))
        assertTrue(restarted.isScopeDisableMentions(groupScope))
        assertTrue(restarted.isScopeSoundMuted(groupScope))
        assertEquals("content://media/external/audio/media/77", restarted.getScopeSoundUri(groupScope))
        assertFalse(restarted.isScopeVibrateEnabled(groupScope))
        assertEquals(
            BadgeCounterPrefs(showBadge = true, includeMutedChats = false, countUnreadMessages = false),
            restarted.getBadgeCounterPrefs(),
        )
        assertEquals(
            InAppNotificationPrefs(soundsEnabled = false, vibrateEnabled = false, previewEnabled = true),
            restarted.getInAppNotificationPrefs(),
        )
    }

    @Test
    fun testEffectiveSoundAndVibrationPrecedence_chatOverridesScopeOverridesDefault() {
        val manager = TelegramManager(mockContext)
        manager.setChatsForTesting(
            listOf(
                ChatModel(100L, "Group A", "", "", 0, ChatType.GROUP, "GA"),
                ChatModel(101L, "Group B", "", "", 0, ChatType.GROUP, "GB"),
                ChatModel(200L, "Direct C", "", "", 0, ChatType.DIRECT, "DC"),
            ),
        )
        val groupScope = TdApi.NotificationSettingsScopeGroupChats()
        manager.setScopeSoundUri(groupScope, "content://media/external/audio/media/scope_group")
        manager.setScopeVibrateEnabled(groupScope, false)

        // Per-chat override on Group A wins over Group scope
        manager.persistChatSoundUri(100L, "content://media/external/audio/media/chat_100")
        manager.setChatVibrateEnabled(100L, true)

        assertEquals("content://media/external/audio/media/chat_100", manager.resolveEffectiveSoundUri(100L))
        assertTrue(manager.resolveEffectiveVibrateEnabled(100L))

        // Group B inherits Group scope
        assertEquals("content://media/external/audio/media/scope_group", manager.resolveEffectiveSoundUri(101L))
        assertFalse(manager.resolveEffectiveVibrateEnabled(101L))

        // Direct C falls back to app default (null URI, vibrate true)
        assertNull(manager.resolveEffectiveSoundUri(200L))
        assertTrue(manager.resolveEffectiveVibrateEnabled(200L))
    }
}
