package com.teleflip.app.storage

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.telephony.TelephonyManager
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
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
        StorageManager.invalidateCache()
        StorageManager.timeProvider = System::currentTimeMillis
        context.getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @After
    fun tearDown() {
        StorageManager.timeProvider = System::currentTimeMillis
        StorageManager.invalidateCache()
    }

    private fun setActiveNetwork(
        transport: Int?,
        hasInternet: Boolean = true,
        notRoaming: Boolean = true,
        telephonyRoaming: Boolean = false,
        invalidateCache: Boolean = true,
    ) {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val shadowCm = shadowOf(cm)
        val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
        shadowOf(tm).setIsNetworkRoaming(telephonyRoaming)
        val network = cm.activeNetwork
        if (transport == null) {
            shadowCm.setNetworkCapabilities(network, null)
            if (invalidateCache) {
                StorageManager.invalidateCache()
            }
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
        if (invalidateCache) {
            StorageManager.invalidateCache()
        }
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

    @Test
    fun defaultPresetPolicyReusesStaticInstances() {
        assertSame(
            AutoDownloadPolicy.defaultPresetPolicy(AutoDownloadPreset.OFF),
            AutoDownloadPolicy.defaultPresetPolicy(AutoDownloadPreset.OFF),
        )
        assertSame(
            AutoDownloadPolicy.defaultPresetPolicy(AutoDownloadPreset.LOW),
            AutoDownloadPolicy.defaultPresetPolicy(AutoDownloadPreset.LOW),
        )
        assertSame(
            AutoDownloadPolicy.defaultPresetPolicy(AutoDownloadPreset.MEDIUM),
            AutoDownloadPolicy.defaultPresetPolicy(AutoDownloadPreset.MEDIUM),
        )
        assertSame(
            AutoDownloadPolicy.defaultPresetPolicy(AutoDownloadPreset.HIGH),
            AutoDownloadPolicy.defaultPresetPolicy(AutoDownloadPreset.HIGH),
        )
    }

    @Test
    fun autoDownloadConfigIsCachedUntilInvalidated() {
        val first = StorageManager.getAutoDownloadConfig(context)
        assertEquals(AutoDownloadPreset.HIGH, first.wifi.preset)

        // Mutate SharedPreferences directly behind the cache
        val prefs = context.getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE)
        prefs.edit().putString("pref_auto_dl_wifi_preset", AutoDownloadPreset.OFF.name).commit()

        val cached = StorageManager.getAutoDownloadConfig(context)
        assertSame(first, cached)
        assertEquals(AutoDownloadPreset.HIGH, cached.wifi.preset)

        StorageManager.invalidateCache()
        val reloaded = StorageManager.getAutoDownloadConfig(context)
        assertEquals(AutoDownloadPreset.OFF, reloaded.wifi.preset)
    }

    @Test
    fun autoDownloadWriteMethodsUpdateCachedConfig() {
        val initial = StorageManager.getAutoDownloadConfig(context)
        assertEquals(AutoDownloadPreset.LOW, initial.mobile.preset)

        StorageManager.setNetworkAutoDownloadPolicy(
            context,
            AutoDownloadNetwork.MOBILE,
            AutoDownloadPolicy.defaultPresetPolicy(AutoDownloadPreset.HIGH),
        )
        assertEquals(AutoDownloadPreset.HIGH, StorageManager.getAutoDownloadConfig(context).mobile.preset)

        StorageManager.setAutoDownloadMode(context, AutoDownloadMode.NEVER)
        val afterNever = StorageManager.getAutoDownloadConfig(context)
        assertEquals(AutoDownloadPreset.OFF, afterNever.wifi.preset)
        assertEquals(AutoDownloadPreset.OFF, afterNever.mobile.preset)

        val reset = StorageManager.resetAutoDownloadConfig(context)
        assertEquals(AutoDownloadPreset.HIGH, reset.wifi.preset)
        assertEquals(AutoDownloadPreset.LOW, StorageManager.getAutoDownloadConfig(context).mobile.preset)
    }

    @Test
    fun activeNetworkTypeCacheExpiresAfterTtl() {
        var now = 10_000L
        StorageManager.timeProvider = { now }

        setActiveNetwork(transport = NetworkCapabilities.TRANSPORT_WIFI, hasInternet = true, notRoaming = true)
        assertEquals(ActiveNetworkType.WIFI, StorageManager.getActiveNetworkType(context))

        // Change underlying network without invalidating cache or firing callback
        setActiveNetwork(
            transport = NetworkCapabilities.TRANSPORT_CELLULAR,
            hasInternet = true,
            notRoaming = true,
            invalidateCache = false,
        )

        now += StorageManager.NETWORK_TYPE_CACHE_TTL_MS - 1L
        assertEquals(ActiveNetworkType.WIFI, StorageManager.getActiveNetworkType(context))

        now += 1L
        assertEquals(ActiveNetworkType.MOBILE, StorageManager.getActiveNetworkType(context))
    }

    @Test
    fun networkCallbackInvalidatesCachedNetworkTypeImmediately() {
        StorageManager.timeProvider = { 20_000L }

        setActiveNetwork(transport = NetworkCapabilities.TRANSPORT_WIFI, hasInternet = true, notRoaming = true)
        assertEquals(ActiveNetworkType.WIFI, StorageManager.getActiveNetworkType(context))

        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val callback = shadowOf(cm).networkCallbacks.firstOrNull()
        assertNotNull(callback)
        val network = cm.activeNetwork!!

        // Switch to cellular without advancing time or calling invalidateCache()
        setActiveNetwork(
            transport = NetworkCapabilities.TRANSPORT_CELLULAR,
            hasInternet = true,
            notRoaming = true,
            invalidateCache = false,
        )
        assertEquals(ActiveNetworkType.WIFI, StorageManager.getActiveNetworkType(context))

        callback!!.onCapabilitiesChanged(network, cm.getNetworkCapabilities(network)!!)
        assertEquals(ActiveNetworkType.MOBILE, StorageManager.getActiveNetworkType(context))

        // Switch to offline and trigger onLost
        setActiveNetwork(transport = null, invalidateCache = false)
        assertEquals(ActiveNetworkType.MOBILE, StorageManager.getActiveNetworkType(context))

        callback.onLost(network)
        assertEquals(ActiveNetworkType.OFFLINE, StorageManager.getActiveNetworkType(context))

        // Switch back to Wi-Fi and trigger onAvailable
        setActiveNetwork(transport = NetworkCapabilities.TRANSPORT_WIFI, hasInternet = true, invalidateCache = false)
        assertEquals(ActiveNetworkType.OFFLINE, StorageManager.getActiveNetworkType(context))

        callback.onAvailable(network)
        assertEquals(ActiveNetworkType.WIFI, StorageManager.getActiveNetworkType(context))
    }
}
