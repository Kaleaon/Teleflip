package com.teleflip.app.location

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import com.teleflip.app.report.AdbReporter
import com.teleflip.app.ui.StatusMessageDispatcher
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

data class LocationInfo(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float,
    val googleMapsUrl: String,
    val openStreetMapUrl: String,
)

class LocationHelper(private val context: Context) {
    private val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager

    @SuppressLint("MissingPermission")
    fun fetchCurrentLocation(
        onSuccess: (LocationInfo) -> Unit,
        onError: (String) -> Unit,
    ) {
        try {
            // Check last known location first (immediate)
            val gpsLast = locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER)
            val netLast = locationManager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
            val bestLast =
                when {
                    gpsLast != null && netLast != null -> if (gpsLast.time > netLast.time) gpsLast else netLast
                    gpsLast != null -> gpsLast
                    else -> netLast
                }

            if (bestLast != null && (System.currentTimeMillis() - bestLast.time) < 1000 * 60 * 5) {
                // If last known location is fresh (< 5 mins), return it immediately
                onSuccess(buildLocationInfo(bestLast))
                return
            }

            // Otherwise request single fresh fix
            val isCompleted = AtomicBoolean(false)
            val handler = Handler(Looper.getMainLooper())
            var timeoutRunnable: Runnable? = null

            val listener =
                object : LocationListener {
                    override fun onLocationChanged(loc: Location) {
                        if (isCompleted.compareAndSet(false, true)) {
                            timeoutRunnable?.let { handler.removeCallbacks(it) }
                            locationManager.removeUpdates(this)
                            onSuccess(buildLocationInfo(loc))
                        }
                    }

                    @Deprecated("Deprecated in API 29")
                    @Suppress("DEPRECATION")
                    override fun onStatusChanged(
                        p: String?,
                        s: Int,
                        e: Bundle?,
                    ) {}

                    override fun onProviderEnabled(p: String) {}

                    override fun onProviderDisabled(p: String) {}
                }

            val hasGps = locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)
            val hasNet = locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)

            if (!hasGps && !hasNet) {
                if (bestLast != null) {
                    onSuccess(buildLocationInfo(bestLast))
                } else {
                    onError("Location providers are turned off. Please enable GPS in device settings.")
                }
                return
            }

            if (hasGps) {
                locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, listener, Looper.getMainLooper())
            } else {
                locationManager.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 1000L, 0f, listener, Looper.getMainLooper())
            }

            // Fallback timeout after 6 seconds to use best last known location if still waiting
            val runnable =
                Runnable {
                    if (isCompleted.compareAndSet(false, true)) {
                        locationManager.removeUpdates(listener)
                        if (bestLast != null) {
                            onSuccess(buildLocationInfo(bestLast))
                        } else {
                            onError("GPS timed out acquiring position. Try outdoors with clear sky view.")
                        }
                    }
                }
            timeoutRunnable = runnable
            handler.postDelayed(runnable, 6000)
        } catch (e: Exception) {
            onError("Location error: ${e.message}")
        }
    }

    private fun buildLocationInfo(loc: Location): LocationInfo {
        val lat = loc.latitude
        val lng = loc.longitude
        val latStr = String.format(Locale.US, "%.6f", lat)
        val lngStr = String.format(Locale.US, "%.6f", lng)
        val gmaps = "https://maps.google.com/?q=$latStr,$lngStr"
        val osm = "https://www.openstreetmap.org/?mlat=$latStr&mlon=$lngStr"

        return LocationInfo(
            latitude = lat,
            longitude = lng,
            accuracyMeters = loc.accuracy,
            googleMapsUrl = gmaps,
            openStreetMapUrl = osm,
        )
    }

    companion object {
        private const val LOCATION_LAUNCH_ERROR = "No map application or browser found to view location"

        fun openLocation(
            context: Context,
            latitude: Double,
            longitude: Double,
            venueTitle: String? = null,
            venueAddress: String? = null,
        ) {
            val geoIntent =
                Intent(Intent.ACTION_VIEW, buildGeoUri(latitude, longitude, venueTitle, venueAddress)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            try {
                context.startActivity(geoIntent)
            } catch (expected: ActivityNotFoundException) {
                openLocationInBrowser(context, latitude, longitude, venueTitle, venueAddress)
            }
        }

        fun openLocationInBrowser(
            context: Context,
            latitude: Double,
            longitude: Double,
            venueTitle: String? = null,
            venueAddress: String? = null,
        ) {
            val browserIntent =
                Intent(Intent.ACTION_VIEW, buildWebMapUri(latitude, longitude, venueTitle, venueAddress)).apply {
                    addCategory(Intent.CATEGORY_BROWSABLE)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            try {
                context.startActivity(browserIntent)
            } catch (expected: ActivityNotFoundException) {
                AdbReporter.reportPopup("LocationHelper", LOCATION_LAUNCH_ERROR, true)
                StatusMessageDispatcher.showStatus(context, LOCATION_LAUNCH_ERROR, isError = true)
            }
        }

        fun copyGoogleMapsLink(
            context: Context,
            latitude: Double,
            longitude: Double,
        ) {
            val link = "https://maps.google.com/?q=$latitude,$longitude"
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("Google Maps Location", link))
            AdbReporter.reportPopup("LocationHelper", "Google Maps link copied to clipboard!", false)
            StatusMessageDispatcher.showStatus(context, "Google Maps link copied to clipboard!", isError = false)
        }

        private fun buildGeoUri(
            latitude: Double,
            longitude: Double,
            venueTitle: String?,
            venueAddress: String?,
        ): Uri? {
            val coords = formatCoordinates(latitude, longitude)
            val label = encodeVenueLabel(venueTitle, venueAddress)
            val query =
                if (label.isEmpty()) {
                    coords
                } else {
                    "$coords($label)"
                }
            return Uri.parse("geo:$coords?q=$query")
        }

        private fun buildWebMapUri(
            latitude: Double,
            longitude: Double,
            venueTitle: String?,
            venueAddress: String?,
        ): Uri? {
            val coords = formatCoordinates(latitude, longitude)
            val label = encodeVenueLabel(venueTitle, venueAddress)
            val query =
                if (label.isEmpty()) {
                    coords
                } else {
                    "$coords($label)"
                }
            return Uri.parse("https://maps.google.com/?q=$query")
        }

        private fun formatCoordinates(
            latitude: Double,
            longitude: Double,
        ): String {
            val latStr = String.format(Locale.US, "%.6f", latitude)
            val lngStr = String.format(Locale.US, "%.6f", longitude)
            return "$latStr,$lngStr"
        }

        private fun encodeVenueLabel(
            venueTitle: String?,
            venueAddress: String?,
        ): String {
            val parts =
                listOf(venueTitle, venueAddress)
                    .mapNotNull { it?.trim()?.takeIf(String::isNotEmpty) }
                    .distinct()
            if (parts.isEmpty()) return ""
            return Uri.encode(parts.joinToString(", "))
                ?.replace("(", "%28")
                ?.replace(")", "%29")
                .orEmpty()
        }
    }
}
