package com.teleflip.app.telegram

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.telephony.TelephonyManager
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.model.BoundedCache
import com.teleflip.app.storage.AUTO_DOWNLOAD_BYTES_PER_MB
import com.teleflip.app.storage.AutoDownloadMediaType
import com.teleflip.app.storage.AutoDownloadNetwork
import com.teleflip.app.storage.AutoDownloadPolicy
import com.teleflip.app.storage.AutoDownloadPreset
import com.teleflip.app.storage.StorageManager
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowNetworkCapabilities

@RunWith(RobolectricTestRunner::class)
class MediaFileInfoAutoDownloadTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        StorageManager.invalidateCache()
        StorageManager.timeProvider = System::currentTimeMillis
        context.getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        StorageManager.resetAutoDownloadConfig(context)
    }

    @After
    fun tearDown() {
        StorageManager.timeProvider = System::currentTimeMillis
        StorageManager.invalidateCache()
    }

    private fun setNetwork(
        transport: Int,
        notRoaming: Boolean = true,
    ) {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
        shadowOf(tm).setIsNetworkRoaming(!notRoaming)
        val caps = ShadowNetworkCapabilities.newInstance()
        val shadowCaps = shadowOf(caps)
        shadowCaps.addTransportType(transport)
        shadowCaps.addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        if (notRoaming) {
            shadowCaps.addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING)
        }
        shadowOf(cm).setNetworkCapabilities(cm.activeNetwork, caps)
        StorageManager.invalidateCache()
    }

    private fun remoteFile(
        id: Int,
        sizeBytes: Long,
    ): TdApi.File =
        TdApi.File().apply {
            this.id = id
            this.size = sizeBytes
            this.expectedSize = sizeBytes
            this.local =
                TdApi.LocalFile().apply {
                    canBeDownloaded = true
                    isDownloadingActive = false
                    isDownloadingCompleted = false
                    path = ""
                }
        }

    @Test
    fun mobileLowDownloadsSmallPhotoAndVoiceNoteButBlocksLargeVideo() {
        setNetwork(NetworkCapabilities.TRANSPORT_CELLULAR, notRoaming = true)
        StorageManager.setNetworkAutoDownloadPolicy(
            context,
            AutoDownloadNetwork.MOBILE,
            AutoDownloadPolicy.defaultPresetPolicy(AutoDownloadPreset.LOW),
        )

        val downloadedIds = mutableListOf<Int>()
        val flow =
            MediaFileInfoFlow(
                context = context,
                downloadedFilePaths = BoundedCache(16),
                requestFileDownload = { downloadedIds.add(it) },
            )

        flow.resolveFile(remoteFile(id = 10, sizeBytes = 200_000L), AutoDownloadMediaType.PHOTOS)
        flow.resolveFile(remoteFile(id = 11, sizeBytes = 500_000L), AutoDownloadMediaType.VOICE_NOTES)
        flow.resolveFile(remoteFile(id = 12, sizeBytes = 12L * AUTO_DOWNLOAD_BYTES_PER_MB), AutoDownloadMediaType.VIDEOS)

        assertEquals(listOf(10, 11), downloadedIds)
    }

    @Test
    fun roamingOffBlocksAllAutoDownloadsWhileWifiHighAllows12MbVideo() {
        val downloadedIds = mutableListOf<Int>()
        val flow =
            MediaFileInfoFlow(
                context = context,
                downloadedFilePaths = BoundedCache(16),
                requestFileDownload = { downloadedIds.add(it) },
            )

        // Roaming Off blocks even a small photo
        setNetwork(NetworkCapabilities.TRANSPORT_CELLULAR, notRoaming = false)
        flow.resolveFile(remoteFile(id = 20, sizeBytes = 100_000L), AutoDownloadMediaType.PHOTOS)
        assertEquals(emptyList<Int>(), downloadedIds)

        // Wi-Fi High allows 12 MB video but blocks 20 MB video
        setNetwork(NetworkCapabilities.TRANSPORT_WIFI, notRoaming = true)
        flow.resolveFile(remoteFile(id = 21, sizeBytes = 12L * AUTO_DOWNLOAD_BYTES_PER_MB), AutoDownloadMediaType.VIDEOS)
        flow.resolveFile(remoteFile(id = 22, sizeBytes = 20L * AUTO_DOWNLOAD_BYTES_PER_MB), AutoDownloadMediaType.VIDEOS)
        assertEquals(listOf(21), downloadedIds)
    }
}
