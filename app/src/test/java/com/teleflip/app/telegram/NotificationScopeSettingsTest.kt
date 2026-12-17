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
}
