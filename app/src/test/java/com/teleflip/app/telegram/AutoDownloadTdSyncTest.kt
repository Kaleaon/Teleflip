package com.teleflip.app.telegram

import com.teleflip.app.storage.AUTO_DOWNLOAD_CAP_15_MB
import com.teleflip.app.storage.AUTO_DOWNLOAD_CAP_1_MB
import com.teleflip.app.storage.AUTO_DOWNLOAD_CAP_5_MB
import com.teleflip.app.storage.AutoDownloadMediaType
import com.teleflip.app.storage.AutoDownloadNetwork
import com.teleflip.app.storage.AutoDownloadPolicy
import com.teleflip.app.storage.AutoDownloadPreset
import com.teleflip.app.storage.MediaTypeRule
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.Mockito.any
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.verifyNoInteractions

class AutoDownloadTdSyncTest {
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
    fun mapperMapsNetworksAndSettingsCorrectly() {
        assertTrue(AutoDownloadTdMapper.toTdNetworkType(AutoDownloadNetwork.WIFI) is TdApi.NetworkTypeWiFi)
        assertTrue(AutoDownloadTdMapper.toTdNetworkType(AutoDownloadNetwork.MOBILE) is TdApi.NetworkTypeMobile)
        assertTrue(AutoDownloadTdMapper.toTdNetworkType(AutoDownloadNetwork.ROAMING) is TdApi.NetworkTypeMobileRoaming)

        val custom =
            AutoDownloadPolicy.defaultPresetPolicy(AutoDownloadPreset.LOW)
                .withRule(AutoDownloadMediaType.PHOTOS, MediaTypeRule(true, AUTO_DOWNLOAD_CAP_5_MB))
                .withRule(AutoDownloadMediaType.VIDEOS, MediaTypeRule(false, 0L))
                .withRule(AutoDownloadMediaType.VOICE_NOTES, MediaTypeRule(true, AUTO_DOWNLOAD_CAP_1_MB))

        val td = AutoDownloadTdMapper.toTdSettings(custom)
        assertTrue(td.isAutoDownloadEnabled)
        assertEquals(AUTO_DOWNLOAD_CAP_5_MB.toInt(), td.maxPhotoFileSize)
        assertEquals(0L, td.maxVideoFileSize)
        assertEquals(AUTO_DOWNLOAD_CAP_1_MB, td.maxOtherFileSize)

        val offTd = AutoDownloadTdMapper.toTdSettings(AutoDownloadPolicy.defaultPresetPolicy(AutoDownloadPreset.OFF))
        assertFalse(offTd.isAutoDownloadEnabled)
        assertEquals(0, offTd.maxPhotoFileSize)
        assertEquals(0L, offTd.maxVideoFileSize)
        assertEquals(0L, offTd.maxOtherFileSize)
    }

    @Test
    fun fetchPresetsCachesTdlibPresetsAndSyncSettingsSendsRequestWhenReady() {
        val client = mock(Client::class.java)
        var capturedSetRequest: TdApi.SetAutoDownloadSettings? = null

        doAnswer { invocation ->
            val fn = invocation.arguments[0] as TdApi.Function<*>
            val handler = invocation.arguments[1] as Client.ResultHandler
            when (fn) {
                is TdApi.GetAutoDownloadSettingsPresets -> {
                    val lowTd = TdApi.AutoDownloadSettings(true, 1_048_576, 0L, 524_288L, 0, false, false, false, false)
                    val medTd = TdApi.AutoDownloadSettings(true, 5_242_880, 5_242_880L, 2_097_152L, 0, false, false, false, false)
                    val highTd = TdApi.AutoDownloadSettings(true, 15_728_640, 15_728_640L, 15_728_640L, 0, false, false, false, false)
                    handler.onResult(TdApi.AutoDownloadSettingsPresets(lowTd, medTd, highTd))
                }
                is TdApi.SetAutoDownloadSettings -> {
                    capturedSetRequest = fn
                    handler.onResult(TdApi.Ok())
                }
            }
            null
        }.`when`(client).send(any(TdApi.Function::class.java), any(Client.ResultHandler::class.java))

        val flow = AutoDownloadSyncFlow(scope = scope, tdClient = { client }, isReady = { true })

        var fetched = false
        flow.fetchPresets { fetched = it }
        assertTrue(fetched)
        assertTrue(flow.isSyncedWithTelegram())
        assertEquals(524_288L, flow.getPresetPolicy(AutoDownloadPreset.LOW).voiceNotes.maxBytes)
        assertEquals(AUTO_DOWNLOAD_CAP_15_MB, flow.getPresetPolicy(AutoDownloadPreset.HIGH).videos.maxBytes)

        var synced = false
        flow.syncSettings(AutoDownloadNetwork.ROAMING, AutoDownloadPolicy.defaultPresetPolicy(AutoDownloadPreset.OFF)) {
            synced = it
        }
        assertTrue(synced)
        assertTrue(capturedSetRequest?.type is TdApi.NetworkTypeMobileRoaming)
        assertFalse(capturedSetRequest?.settings?.isAutoDownloadEnabled ?: true)
    }

    @Test
    fun syncFallsBackCleanlyWhenOfflineOrNotReady() {
        val client = mock(Client::class.java)
        val flow = AutoDownloadSyncFlow(scope = scope, tdClient = { client }, isReady = { false })

        var fetched: Boolean? = null
        flow.fetchPresets { fetched = it }
        assertEquals(false, fetched)

        var synced: Boolean? = null
        flow.syncSettings(AutoDownloadNetwork.MOBILE, AutoDownloadPolicy.defaultPresetPolicy(AutoDownloadPreset.LOW)) {
            synced = it
        }
        assertEquals(false, synced)
        assertFalse(flow.isSyncedWithTelegram())
        verifyNoInteractions(client)
        assertEquals(AUTO_DOWNLOAD_CAP_1_MB, flow.getPresetPolicy(AutoDownloadPreset.LOW).photos.maxBytes)
    }
}
