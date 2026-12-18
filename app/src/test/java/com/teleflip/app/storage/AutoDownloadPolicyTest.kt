package com.teleflip.app.storage

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.telephony.TelephonyManager
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowNetworkCapabilities

@RunWith(RobolectricTestRunner::class)
class AutoDownloadPolicyTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun setActiveNetwork(
        transport: Int?,
        hasInternet: Boolean = true,
        notRoaming: Boolean = true,
        telephonyRoaming: Boolean = false,
    ) {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val shadowCm = shadowOf(cm)
        val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
        shadowOf(tm).setIsNetworkRoaming(telephonyRoaming)
        val network = cm.activeNetwork
        if (transport == null) {
            shadowCm.setNetworkCapabilities(network, null)
            return
        }
        val caps = ShadowNetworkCapabilities.newInstance()
        val shadowCaps = shadowOf(caps)
        shadowCaps.addTransportType(transport)
        if (hasInternet) {
            shadowCaps.addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }
        if (notRoaming) {
            shadowCaps.addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING)
        }
        shadowCm.setNetworkCapabilities(network, caps)
    }

    @Test
    fun legacyWifiOnlyMigratesToWifiHighAndMobileOff() {
        val prefs = context.getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE)
        prefs.edit().putString("pref_auto_download_media", AutoDownloadMode.WIFI_ONLY.name).commit()

        val config = StorageManager.getAutoDownloadConfig(context)
        assertEquals(AutoDownloadPreset.HIGH, config.wifi.preset)
        assertEquals(AutoDownloadPreset.OFF, config.mobile.preset)
        assertEquals(AutoDownloadPreset.OFF, config.roaming.preset)
    }

    @Test
    fun legacyAlwaysMigratesToWifiHighMobileHighRoamingOff() {
        val prefs = context.getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE)
        prefs.edit().putString("pref_auto_download_media", AutoDownloadMode.ALWAYS.name).commit()

        val config = StorageManager.getAutoDownloadConfig(context)
        assertEquals(AutoDownloadPreset.HIGH, config.wifi.preset)
        assertEquals(AutoDownloadPreset.HIGH, config.mobile.preset)
        assertEquals(AutoDownloadPreset.OFF, config.roaming.preset)
    }

    @Test
    fun legacyNeverMigratesToAllOff() {
        val prefs = context.getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE)
        prefs.edit().putString("pref_auto_download_media", AutoDownloadMode.NEVER.name).commit()

        val config = StorageManager.getAutoDownloadConfig(context)
        assertEquals(AutoDownloadPreset.OFF, config.wifi.preset)
        assertEquals(AutoDownloadPreset.OFF, config.mobile.preset)
        assertEquals(AutoDownloadPreset.OFF, config.roaming.preset)
        assertEquals("Off", AutoDownloadPolicy.formatSettingsSummary(config))
    }

    @Test
    fun roamingBlocksAutoDownloadEvenWhenMobileDataIsHigh() {
        StorageManager.setNetworkAutoDownloadPolicy(
            context,
            AutoDownloadNetwork.MOBILE,
            AutoDownloadPolicy.defaultPresetPolicy(AutoDownloadPreset.HIGH),
        )
        StorageManager.setNetworkAutoDownloadPolicy(
            context,
            AutoDownloadNetwork.ROAMING,
            AutoDownloadPolicy.defaultPresetPolicy(AutoDownloadPreset.OFF),
        )

        // Cellular non-roaming allows photos
        setActiveNetwork(
            transport = NetworkCapabilities.TRANSPORT_CELLULAR,
            hasInternet = true,
            notRoaming = true,
            telephonyRoaming = false,
        )
        assertEquals(ActiveNetworkType.MOBILE, StorageManager.getActiveNetworkType(context))
        assertTrue(StorageManager.shouldAutoDownloadMedia(context, AutoDownloadMediaType.PHOTOS, 200_000L))

        // Roaming via missing NET_CAPABILITY_NOT_ROAMING blocks auto-download
        setActiveNetwork(
            transport = NetworkCapabilities.TRANSPORT_CELLULAR,
            hasInternet = true,
            notRoaming = false,
            telephonyRoaming = false,
        )
        assertEquals(ActiveNetworkType.ROAMING, StorageManager.getActiveNetworkType(context))
        assertFalse(StorageManager.shouldAutoDownloadMedia(context))
        assertFalse(StorageManager.shouldAutoDownloadMedia(context, AutoDownloadMediaType.PHOTOS, 200_000L))

        // Roaming via TelephonyManager.isNetworkRoaming fallback also blocks auto-download
        setActiveNetwork(
            transport = NetworkCapabilities.TRANSPORT_CELLULAR,
            hasInternet = true,
            notRoaming = true,
            telephonyRoaming = true,
        )
        assertEquals(ActiveNetworkType.ROAMING, StorageManager.getActiveNetworkType(context))
        assertFalse(StorageManager.shouldAutoDownloadMedia(context, AutoDownloadMediaType.PHOTOS, 200_000L))
    }

    @Test
    fun offlineNetworkDisablesAutoDownload() {
        setActiveNetwork(transport = null)
        assertEquals(ActiveNetworkType.OFFLINE, StorageManager.getActiveNetworkType(context))
        assertFalse(StorageManager.shouldAutoDownloadMedia(context, AutoDownloadMediaType.PHOTOS, 1024L))

        setActiveNetwork(transport = NetworkCapabilities.TRANSPORT_WIFI, hasInternet = false)
        assertEquals(ActiveNetworkType.OFFLINE, StorageManager.getActiveNetworkType(context))
        assertFalse(StorageManager.shouldAutoDownloadMedia(context, AutoDownloadMediaType.PHOTOS, 1024L))
    }

    @Test
    fun perMediaTypeCapsGateDownloadsAccurately() {
        setActiveNetwork(transport = NetworkCapabilities.TRANSPORT_CELLULAR, hasInternet = true, notRoaming = true)
        val low = AutoDownloadPolicy.defaultPresetPolicy(AutoDownloadPreset.LOW)
        val custom = low.withRule(AutoDownloadMediaType.PHOTOS, MediaTypeRule(enabled = true, maxBytes = AUTO_DOWNLOAD_CAP_5_MB))
        StorageManager.setNetworkAutoDownloadPolicy(context, AutoDownloadNetwork.MOBILE, custom)

        assertEquals("Preset: Custom (from Low)", AutoDownloadPolicy.formatPresetRow(custom))
        assertTrue(StorageManager.shouldAutoDownloadMedia(context, AutoDownloadMediaType.PHOTOS, 4L * AUTO_DOWNLOAD_BYTES_PER_MB))
        assertFalse(StorageManager.shouldAutoDownloadMedia(context, AutoDownloadMediaType.PHOTOS, 6L * AUTO_DOWNLOAD_BYTES_PER_MB))
        assertTrue(StorageManager.shouldAutoDownloadMedia(context, AutoDownloadMediaType.VOICE_NOTES, 500_000L))
        assertFalse(StorageManager.shouldAutoDownloadMedia(context, AutoDownloadMediaType.VIDEOS, 100_000L))
    }

    @Test
    fun settingsSummaryFormatsWifiAndMobileConcisely() {
        val config = AutoDownloadPolicy.defaultConfig()
        assertEquals("Wi-Fi: High • Mobile: Low", AutoDownloadPolicy.formatSettingsSummary(config))
    }
}
