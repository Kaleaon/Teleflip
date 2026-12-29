package com.teleflip.app.location

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.location.Location
import android.location.LocationManager
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.ui.StatusMessageDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowLocationManager
import org.robolectric.shadows.ShadowLooper
import java.util.Locale
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Suppress("DEPRECATION")
class LocationHelperTest {
    private lateinit var context: Context
    private lateinit var locationManager: LocationManager
    private lateinit var shadowLocationManager: ShadowLocationManager
    private lateinit var locationHelper: LocationHelper

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        locationManager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        shadowLocationManager = shadowOf(locationManager)
        locationHelper = LocationHelper(context)
        StatusMessageDispatcher.clearDispatchedStatusesForTesting()
    }

    @Test
    fun testFreshLastKnownLocationReturnsImmediately() {
        val freshLocation =
            Location(LocationManager.GPS_PROVIDER).apply {
                latitude = 37.7749
                longitude = -122.4194
                accuracy = 5f
                time = System.currentTimeMillis() - TimeUnit.MINUTES.toMillis(2)
            }
        shadowLocationManager.setLastKnownLocation(LocationManager.GPS_PROVIDER, freshLocation)

        var successCount = 0
        var resultInfo: LocationInfo? = null

        locationHelper.fetchCurrentLocation(
            onSuccess = {
                successCount++
                resultInfo = it
            },
            onError = {
                throw AssertionError("Should not fail with fresh last known location")
            },
        )

        assertEquals(1, successCount)
        assertNotNull(resultInfo)
        assertEquals(37.7749, resultInfo!!.latitude, 0.0001)
        assertEquals(-122.4194, resultInfo!!.longitude, 0.0001)
    }

    @Test
    fun testOnLocationChangedTriggersSuccessOnceAndTimeoutDoesNotFire() {
        shadowLocationManager.setProviderEnabled(LocationManager.GPS_PROVIDER, true)

        var successCount = 0
        var errorCount = 0
        var resultInfo: LocationInfo? = null

        locationHelper.fetchCurrentLocation(
            onSuccess = {
                successCount++
                resultInfo = it
            },
            onError = {
                errorCount++
            },
        )

        // Simulate GPS location update
        val newLocation =
            Location(LocationManager.GPS_PROVIDER).apply {
                latitude = 40.7128
                longitude = -74.0060
                accuracy = 10f
                time = System.currentTimeMillis()
            }
        shadowLocationManager.simulateLocation(newLocation)
        ShadowLooper.idleMainLooper()

        assertEquals(1, successCount)
        assertEquals(0, errorCount)
        assertEquals(40.7128, resultInfo!!.latitude, 0.0001)

        // Simulate location changed firing a second time
        shadowLocationManager.simulateLocation(newLocation)
        ShadowLooper.idleMainLooper()
        assertEquals("onSuccess should not be called again", 1, successCount)

        // Advance main looper beyond 6-second timeout
        ShadowLooper.idleMainLooper(7000, TimeUnit.MILLISECONDS)

        assertEquals("onSuccess should only be called once total", 1, successCount)
        assertEquals("onError should not be called after location received", 0, errorCount)
    }

    @Test
    fun testTimeoutTriggersOnErrorWhenNoLocationReceivedAndNoLastKnown() {
        shadowLocationManager.setProviderEnabled(LocationManager.GPS_PROVIDER, true)

        var successCount = 0
        var errorCount = 0
        var errorMessage: String? = null

        locationHelper.fetchCurrentLocation(
            onSuccess = {
                successCount++
            },
            onError = { msg ->
                errorCount++
                errorMessage = msg
            },
        )

        assertEquals(0, successCount)
        assertEquals(0, errorCount)

        // Fast forward 6 seconds to trigger timeout
        ShadowLooper.idleMainLooper(6000, TimeUnit.MILLISECONDS)

        assertEquals(0, successCount)
        assertEquals(1, errorCount)
        assertTrue(errorMessage!!.contains("GPS timed out"))

        // Late location update should be ignored
        val lateLocation =
            Location(LocationManager.GPS_PROVIDER).apply {
                latitude = 51.5074
                longitude = -0.1278
                time = System.currentTimeMillis()
            }
        shadowLocationManager.simulateLocation(lateLocation)

        assertEquals(0, successCount)
        assertEquals(1, errorCount)
    }

    @Test
    fun testDisabledProvidersErrorWithNoLastKnown() {
        shadowLocationManager.setProviderEnabled(LocationManager.GPS_PROVIDER, false)
        shadowLocationManager.setProviderEnabled(LocationManager.NETWORK_PROVIDER, false)

        var successCount = 0
        var errorCount = 0

        locationHelper.fetchCurrentLocation(
            onSuccess = { successCount++ },
            onError = { errorCount++ },
        )

        assertEquals(0, successCount)
        assertEquals(1, errorCount)
    }

    @Test
    fun testTimeoutTriggersSuccessWithStaleLastKnownLocationWhenTimeoutFires() {
        shadowLocationManager.setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        val staleLocation =
            Location(LocationManager.GPS_PROVIDER).apply {
                latitude = 34.0522
                longitude = -118.2437
                accuracy = 15f
                time = System.currentTimeMillis() - TimeUnit.MINUTES.toMillis(10)
            }
        shadowLocationManager.setLastKnownLocation(LocationManager.GPS_PROVIDER, staleLocation)

        var successCount = 0
        var errorCount = 0
        var resultInfo: LocationInfo? = null

        locationHelper.fetchCurrentLocation(
            onSuccess = {
                successCount++
                resultInfo = it
            },
            onError = {
                errorCount++
            },
        )

        // At start, location isn't returned immediately because it's older than 5 minutes
        assertEquals(0, successCount)
        assertEquals(0, errorCount)

        // Fast forward 6 seconds to trigger timeout fallback
        ShadowLooper.idleMainLooper(6000, TimeUnit.MILLISECONDS)

        assertEquals(1, successCount)
        assertEquals(0, errorCount)
        assertNotNull(resultInfo)
        assertEquals(34.0522, resultInfo!!.latitude, 0.0001)
    }

    @Test
    fun testCopyGoogleMapsLink() {
        LocationHelper.copyGoogleMapsLink(context, 37.7749, -122.4194)
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        val clip = clipboard.primaryClip
        assertNotNull(clip)
        assertEquals("https://maps.google.com/?q=37.7749,-122.4194", clip?.getItemAt(0)?.text?.toString())
    }

    @Test
    fun testOpenLocationDispatchesUnpackagedGeoIntentWithUsCoordinates() {
        val originalLocale = Locale.getDefault()
        Locale.setDefault(Locale.FRANCE)
        try {
            LocationHelper.openLocation(context, 37.7749, -122.4194)
        } finally {
            Locale.setDefault(originalLocale)
        }

        val startedIntent = shadowOf(context as Application).nextStartedActivity
        assertNotNull(startedIntent)
        assertEquals(Intent.ACTION_VIEW, startedIntent.action)
        assertNull(startedIntent.`package`)
        assertTrue(startedIntent.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        assertEquals("geo:37.774900,-122.419400?q=37.774900,-122.419400", startedIntent.dataString)
    }

    @Test
    fun testOpenLocationIncludesEncodedVenueLabelAndSanitizesBlankFields() {
        LocationHelper.openLocation(
            context,
            37.7749,
            -122.4194,
            venueTitle = "  Cafe & Bar (Main)  ",
            venueAddress = " 123 Main St #4 ",
        )

        val venueIntent = shadowOf(context as Application).nextStartedActivity
        assertNotNull(venueIntent)
        assertEquals(
            "geo:37.774900,-122.419400?q=37.774900,-122.419400(Cafe%20%26%20Bar%20%28Main%29%2C%20123%20Main%20St%20%234)",
            venueIntent.dataString,
        )

        LocationHelper.openLocation(context, 37.7749, -122.4194, venueTitle = "   ", venueAddress = "")

        val plainIntent = shadowOf(context as Application).nextStartedActivity
        assertNotNull(plainIntent)
        assertEquals("geo:37.774900,-122.419400?q=37.774900,-122.419400", plainIntent.dataString)
    }

    @Test
    fun testOpenLocationFallsBackToBrowserOnActivityNotFoundException() {
        val launchedIntents = mutableListOf<Intent>()
        val fallbackContext =
            object : ContextWrapper(context) {
                override fun startActivity(intent: Intent) {
                    launchedIntents.add(intent)
                    if (intent.data?.scheme == "geo") {
                        throw ActivityNotFoundException("No map app")
                    }
                }
            }

        LocationHelper.openLocation(
            fallbackContext,
            37.7749,
            -122.4194,
            venueTitle = "Blue Bottle",
            venueAddress = "66 Mint St",
        )

        assertEquals(2, launchedIntents.size)
        assertEquals("geo", launchedIntents[0].data?.scheme)
        val browserIntent = launchedIntents[1]
        assertEquals(Intent.ACTION_VIEW, browserIntent.action)
        assertNull(browserIntent.`package`)
        assertTrue(browserIntent.hasCategory(Intent.CATEGORY_BROWSABLE))
        assertTrue(browserIntent.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        assertEquals(
            "https://maps.google.com/?q=37.774900,-122.419400(Blue%20Bottle%2C%2066%20Mint%20St)",
            browserIntent.dataString,
        )
        assertNull(StatusMessageDispatcher.latestDispatchedStatusForTesting())
    }

    @Test
    fun testOpenLocationInBrowserDispatchesBrowsableHttpsIntent() {
        LocationHelper.openLocationInBrowser(
            context,
            37.7749,
            -122.4194,
            venueTitle = "Ferry Building",
            venueAddress = "",
        )

        val browserIntent = shadowOf(context as Application).nextStartedActivity
        assertNotNull(browserIntent)
        assertEquals(Intent.ACTION_VIEW, browserIntent.action)
        assertNull(browserIntent.`package`)
        assertTrue(browserIntent.hasCategory(Intent.CATEGORY_BROWSABLE))
        assertTrue(browserIntent.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        assertEquals(
            "https://maps.google.com/?q=37.774900,-122.419400(Ferry%20Building)",
            browserIntent.dataString,
        )
    }

    @Test
    fun testOpenLocationShowsErrorStatusWhenNoMapOrBrowserHandlerExists() {
        val noHandlerContext =
            object : ContextWrapper(context) {
                override fun startActivity(intent: Intent) {
                    throw ActivityNotFoundException("No handler")
                }
            }

        LocationHelper.openLocation(noHandlerContext, 37.7749, -122.4194)

        val status = StatusMessageDispatcher.latestDispatchedStatusForTesting()
        assertNotNull(status)
        assertTrue(status!!.isError)
        assertTrue(status.message.contains("No map application or browser found"))
    }
}
