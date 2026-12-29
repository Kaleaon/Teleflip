// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import com.teleflip.app.storage.AUTO_SAVE_CAP_15_MB
import com.teleflip.app.storage.AUTO_SAVE_CAP_50_MB
import com.teleflip.app.storage.AUTO_SAVE_MAX_VIDEO_BYTES
import com.teleflip.app.storage.AUTO_SAVE_MIN_VIDEO_BYTES
import com.teleflip.app.storage.AutoSaveGalleryConfig
import com.teleflip.app.storage.AutoSaveScope
import com.teleflip.app.storage.AutoSaveScopeRule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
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
import org.mockito.Mockito.any
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.verifyNoInteractions

class AutoSaveTdSyncTest {
    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var scope: CoroutineScope

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        scope = CoroutineScope(SupervisorJob() + testDispatcher)
    }

    @After
    fun tearDown() {
        scope.cancel()
        Dispatchers.resetMain()
    }

    @Test
    fun mapperMapsScopesSettingsClampingAndUpdates() {
        assertTrue(AutoSaveTdMapper.toTdScope(AutoSaveScope.PRIVATE_CHATS) is TdApi.AutosaveSettingsScopePrivateChats)
        assertTrue(AutoSaveTdMapper.toTdScope(AutoSaveScope.GROUPS) is TdApi.AutosaveSettingsScopeGroupChats)
        assertTrue(AutoSaveTdMapper.toTdScope(AutoSaveScope.CHANNELS) is TdApi.AutosaveSettingsScopeChannelChats)
        assertEquals(99L, AutoSaveTdMapper.toTdChatScope(99L).chatId)

        val tooSmall = AutoSaveTdMapper.toTdScopeSettings(AutoSaveScopeRule(autosavePhotos = true, autosaveVideos = true, maxVideoFileSize = 1L))
        assertEquals(AUTO_SAVE_MIN_VIDEO_BYTES, tooSmall.maxVideoFileSize)

        val tooLarge = AutoSaveTdMapper.toTdScopeSettings(AutoSaveScopeRule(autosavePhotos = false, autosaveVideos = true, maxVideoFileSize = Long.MAX_VALUE))
        assertEquals(AUTO_SAVE_MAX_VIDEO_BYTES, tooLarge.maxVideoFileSize)

        val td =
            TdApi.AutosaveSettings(
                TdApi.ScopeAutosaveSettings(true, true, AUTO_SAVE_CAP_15_MB),
                TdApi.ScopeAutosaveSettings(false, false, AUTO_SAVE_CAP_15_MB),
                TdApi.ScopeAutosaveSettings(true, false, AUTO_SAVE_CAP_50_MB),
                arrayOf(TdApi.AutosaveSettingsException(777L, TdApi.ScopeAutosaveSettings(true, true, AUTO_SAVE_CAP_50_MB))),
            )
        val mapped = AutoSaveTdMapper.fromTdAutosaveSettings(td)
        assertTrue(mapped.privateChats.autosavePhotos)
        assertEquals(AUTO_SAVE_CAP_15_MB, mapped.privateChats.maxVideoFileSize)
        assertFalse(mapped.groups.isAnyEnabled())
        assertTrue(mapped.channels.autosavePhotos)
        assertEquals(AUTO_SAVE_CAP_50_MB, mapped.exceptions[777L]?.maxVideoFileSize)

        val removed =
            AutoSaveTdMapper.applyTdUpdate(
                mapped,
                TdApi.UpdateAutosaveSettings(TdApi.AutosaveSettingsScopeChat(777L), null),
            )
        assertTrue(removed.exceptions.isEmpty())
    }

    @Test
    fun onlineFetchSyncAndClearSendTdlibRequests() {
        val client = mock(Client::class.java)
        val capturedSetRequests = mutableListOf<TdApi.SetAutosaveSettings>()
        var clearedExceptions = false

        doAnswer { invocation ->
            val fn = invocation.arguments[0] as TdApi.Function<*>
            val handler = invocation.arguments[1] as Client.ResultHandler
            when (fn) {
                is TdApi.GetAutosaveSettings -> {
                    handler.onResult(
                        TdApi.AutosaveSettings(
                            TdApi.ScopeAutosaveSettings(true, false, AUTO_SAVE_CAP_15_MB),
                            TdApi.ScopeAutosaveSettings(false, false, AUTO_SAVE_CAP_15_MB),
                            TdApi.ScopeAutosaveSettings(false, false, AUTO_SAVE_CAP_15_MB),
                            emptyArray(),
                        ),
                    )
                }
                is TdApi.SetAutosaveSettings -> {
                    capturedSetRequests.add(fn)
                    handler.onResult(TdApi.Ok())
                }
                is TdApi.ClearAutosaveSettingsExceptions -> {
                    clearedExceptions = true
                    handler.onResult(TdApi.Ok())
                }
            }
            null
        }.`when`(client).send(any(TdApi.Function::class.java), any(Client.ResultHandler::class.java))

        var localConfig = AutoSaveGalleryConfig()
        var pending = false
        val flow =
            AutoSaveSyncFlow(
                scope = scope,
                tdClient = { client },
                isReady = { true },
                readLocalConfig = { localConfig },
                applyRemoteConfig = { localConfig = it },
                hasPendingSync = { pending },
                setPendingSync = { pending = it },
            )

        var fetched = false
        flow.fetchSettings { fetched = it }
        assertTrue(fetched)
        assertTrue(flow.isSyncedWithTelegram())
        assertTrue(localConfig.privateChats.autosavePhotos)

        var syncedScope = false
        flow.syncScope(AutoSaveScope.GROUPS, AutoSaveScopeRule(autosavePhotos = true, autosaveVideos = true, maxVideoFileSize = AUTO_SAVE_CAP_50_MB)) {
            syncedScope = it
        }
        assertTrue(syncedScope)
        assertTrue(capturedSetRequests.last().scope is TdApi.AutosaveSettingsScopeGroupChats)
        assertEquals(AUTO_SAVE_CAP_50_MB, capturedSetRequests.last().settings.maxVideoFileSize)

        var removedExc = false
        flow.syncChatException(555L, null) { removedExc = it }
        assertTrue(removedExc)
        assertEquals(555L, (capturedSetRequests.last().scope as TdApi.AutosaveSettingsScopeChat).chatId)
        assertNull(capturedSetRequests.last().settings)

        var cleared = false
        flow.clearExceptions { cleared = it }
        assertTrue(cleared)
        assertTrue(clearedExceptions)
    }

    @Test
    fun offlineEditsMarkPendingAndFlushWhenOnline() {
        val client = mock(Client::class.java)
        var online = false
        var localConfig =
            AutoSaveGalleryConfig(
                privateChats = AutoSaveScopeRule(autosavePhotos = true, autosaveVideos = false, maxVideoFileSize = AUTO_SAVE_CAP_15_MB),
                exceptions = mapOf(88L to AutoSaveScopeRule(autosavePhotos = true, autosaveVideos = true, maxVideoFileSize = AUTO_SAVE_CAP_15_MB)),
            )
        var pending = false

        val flow =
            AutoSaveSyncFlow(
                scope = scope,
                tdClient = { client },
                isReady = { online },
                readLocalConfig = { localConfig },
                applyRemoteConfig = { localConfig = it },
                hasPendingSync = { pending },
                setPendingSync = { pending = it },
            )

        var offlineSynced: Boolean? = null
        flow.syncScope(AutoSaveScope.PRIVATE_CHATS, localConfig.privateChats) { offlineSynced = it }
        assertEquals(false, offlineSynced)
        assertTrue(pending)
        assertFalse(flow.isSyncedWithTelegram())
        verifyNoInteractions(client)

        val sentFunctions = mutableListOf<TdApi.Function<*>>()
        doAnswer { invocation ->
            val fn = invocation.arguments[0] as TdApi.Function<*>
            val handler = invocation.arguments[1] as Client.ResultHandler
            sentFunctions.add(fn)
            handler.onResult(TdApi.Ok())
            null
        }.`when`(client).send(any(TdApi.Function::class.java), any(Client.ResultHandler::class.java))

        online = true
        var flushed = false
        flow.flushPendingSyncIfNeeded { flushed = it }
        assertTrue(flushed)
        assertFalse(pending)
        assertTrue(flow.isSyncedWithTelegram())
        // 3 scopes + 1 ClearAutosaveSettingsExceptions + 1 exception = 5 requests
        assertEquals(5, sentFunctions.size)
        assertTrue(sentFunctions.any { it is TdApi.ClearAutosaveSettingsExceptions })
    }
}
