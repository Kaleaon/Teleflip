// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.media

import android.content.Context
import android.content.SharedPreferences
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.PowerManager
import android.util.Log
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.annotation.RequiresApi

/** Output route for voice/audio note playback. */
enum class VoiceOutputRoute {
    SPEAKER,
    EARPIECE,
}

/**
 * Shared preference policy for automatic raise-to-ear earpiece switching
 * during voice playback, backed by `teleflip_prefs`.
 */
object RaiseToListenPolicy {
    const val PREFS_NAME: String = "teleflip_prefs"
    const val PREF_KEY: String = "raise_to_listen_enabled"
    const val DEFAULT_ENABLED: Boolean = true

    fun isEnabled(prefs: SharedPreferences): Boolean =
        try {
            prefs.getBoolean(PREF_KEY, DEFAULT_ENABLED)
        } catch (_: Exception) {
            DEFAULT_ENABLED
        }

    fun isEnabled(context: Context): Boolean =
        try {
            isEnabled(context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE))
        } catch (_: Exception) {
            DEFAULT_ENABLED
        }

    fun setEnabled(
        prefs: SharedPreferences,
        enabled: Boolean,
    ) {
        prefs.edit()?.putBoolean(PREF_KEY, enabled)?.apply()
    }

    fun setEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        setEnabled(context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE), enabled)
    }

    fun settingsLabel(enabled: Boolean): String =
        if (enabled) {
            "👂 Raise to Listen: On"
        } else {
            "👂 Raise to Listen: Off"
        }

    fun accessibilityLabel(): String = "Raise to Listen"
}

/**
 * Manages voice-note audio routing (Speaker vs Earpiece), external headset
 * detection, `Sensor.TYPE_PROXIMITY` listening, and `PROXIMITY_SCREEN_OFF_WAKE_LOCK`
 * lifecycle for [VoicePlayer].
 */
class VoiceAudioRouteController(
    context: Context,
    private val audioManagerProvider: () -> AudioManager?,
    private val sdkVersionProvider: () -> Int = { Build.VERSION.SDK_INT },
) {
    private val appContext: Context = context.applicationContext ?: context
    private val tag = "VoiceAudioRoute"

    internal var sensorManager: SensorManager? = null
    internal var powerManager: PowerManager? = null
    internal var proximitySensorOverride: Sensor? = null
    internal var externalDeviceConnectedOverride: (() -> Boolean)? = null

    private var proximityListener: SensorEventListener? = null
    private var proximityRegistered: Boolean = false
    private var proximityWakeLock: PowerManager.WakeLock? = null
    private var isNearEar: Boolean = false

    var earpieceActivatedByProximity: Boolean = false
        private set

    private val activeSensorManager: SensorManager?
        get() = sensorManager ?: (appContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager)

    private val activePowerManager: PowerManager?
        get() = powerManager ?: (appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager)

    fun isRaiseToListenEnabled(): Boolean = RaiseToListenPolicy.isEnabled(appContext)

    fun hasProximitySensor(): Boolean = resolveProximitySensor() != null

    fun isProximityListening(): Boolean = proximityRegistered

    fun isWakeLockHeld(): Boolean =
        try {
            proximityWakeLock?.isHeld == true
        } catch (_: Exception) {
            false
        }

    /**
     * Returns true when wired headphones, a USB headset, or a Bluetooth/hearing-aid
     * output device is connected. Voice routing never overrides external headsets.
     */
    fun isExternalAudioDeviceConnected(): Boolean {
        externalDeviceConnectedOverride?.let { return it() }
        val am = audioManagerProvider() ?: return false
        return try {
            val outputs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).orEmpty()
            if (outputs.any { isExternalOutputType(it.type) }) {
                true
            } else {
                isLegacyExternalAudioConnected(am)
            }
        } catch (e: Exception) {
            Log.e(tag, "Error inspecting output audio devices: ${e.message}")
            false
        }
    }

    fun audioAttributesFor(route: VoiceOutputRoute): AudioAttributes {
        val usage =
            if (route == VoiceOutputRoute.EARPIECE) {
                AudioAttributes.USAGE_VOICE_COMMUNICATION
            } else {
                AudioAttributes.USAGE_MEDIA
            }
        return AudioAttributes.Builder()
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .setUsage(usage)
            .build()
    }

    fun legacyStreamTypeFor(route: VoiceOutputRoute): Int =
        if (route == VoiceOutputRoute.EARPIECE) {
            AudioManager.STREAM_VOICE_CALL
        } else {
            AudioManager.STREAM_MUSIC
        }

    /**
     * Applies [AudioManager] routing for [route]. Reuses API 31+
     * `setCommunicationDevice` and legacy `isSpeakerphoneOn` patterns.
     */
    fun applyAudioRoute(route: VoiceOutputRoute) {
        val am = audioManagerProvider() ?: return
        try {
            if (route == VoiceOutputRoute.EARPIECE) {
                am.mode = AudioManager.MODE_IN_COMMUNICATION
                if (isAtLeastSdk(Build.VERSION_CODES.S)) {
                    selectEarpieceApi31(am)
                } else {
                    setSpeakerphoneLegacy(am, enabled = false)
                }
            } else {
                restoreNormalAudioMode()
            }
        } catch (e: Exception) {
            Log.e(tag, "Failed to apply audio route $route: ${e.message}")
        }
    }

    /** Restores `AudioManager.MODE_NORMAL` and clears any earpiece communication route. */
    fun restoreNormalAudioMode() {
        val am = audioManagerProvider() ?: return
        try {
            if (isAtLeastSdk(Build.VERSION_CODES.S)) {
                clearCommunicationDeviceApi31(am)
            } else {
                setSpeakerphoneLegacy(am, enabled = false)
            }
            am.mode = AudioManager.MODE_NORMAL
        } catch (e: Exception) {
            Log.e(tag, "Failed to restore normal audio mode: ${e.message}")
        }
    }

    /**
     * Registers `Sensor.TYPE_PROXIMITY` while voice playback is active,
     * Raise to Listen is enabled, and no external headset is connected.
     */
    fun startProximityMonitoring(onProximityChanged: (isNear: Boolean) -> Unit) {
        if (!isRaiseToListenEnabled() || isExternalAudioDeviceConnected()) {
            stopProximityMonitoring(releaseWakeLock = true)
            return
        }
        if (proximityRegistered) return
        val sm = activeSensorManager ?: return
        val sensor = resolveProximitySensor() ?: return
        val listener =
            object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent?) {
                    handleSensorEvent(event, sensor, onProximityChanged)
                }

                override fun onAccuracyChanged(
                    sensor: Sensor?,
                    accuracy: Int,
                ) = Unit
            }
        val registered =
            try {
                sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_NORMAL)
            } catch (e: Exception) {
                Log.e(tag, "Failed to register proximity listener: ${e.message}")
                false
            }
        if (registered) {
            proximityListener = listener
            proximityRegistered = true
        }
    }

    fun stopProximityMonitoring(releaseWakeLock: Boolean = true) {
        val listener = proximityListener
        if (proximityRegistered && listener != null) {
            try {
                activeSensorManager?.unregisterListener(listener)
            } catch (e: Exception) {
                Log.e(tag, "Failed to unregister proximity listener: ${e.message}")
            }
        }
        proximityListener = null
        proximityRegistered = false
        isNearEar = false
        earpieceActivatedByProximity = false
        if (releaseWakeLock) {
            releaseProximityWakeLock()
        }
    }

    fun markProximityEarpieceState(activatedByProximity: Boolean) {
        earpieceActivatedByProximity = activatedByProximity
    }

    fun acquireProximityWakeLock() {
        val pm = activePowerManager ?: return
        try {
            val existing = proximityWakeLock
            if (existing != null) {
                if (!existing.isHeld) {
                    existing.acquire(WAKE_LOCK_TIMEOUT_MS)
                }
                return
            }
            if (!pm.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) {
                return
            }
            val lock =
                pm.newWakeLock(
                    PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK,
                    WAKE_LOCK_TAG,
                )
            lock.setReferenceCounted(false)
            lock.acquire(WAKE_LOCK_TIMEOUT_MS)
            proximityWakeLock = lock
        } catch (e: Exception) {
            Log.e(tag, "Failed to acquire proximity wake lock: ${e.message}")
        }
    }

    fun releaseProximityWakeLock() {
        val lock = proximityWakeLock ?: return
        try {
            if (lock.isHeld) {
                lock.release()
            }
        } catch (e: Exception) {
            Log.e(tag, "Failed to release proximity wake lock: ${e.message}")
        } finally {
            proximityWakeLock = null
        }
    }

    /** Full teardown on pause, stop, completion, error, or focus loss. */
    fun releaseAll() {
        stopProximityMonitoring(releaseWakeLock = true)
        restoreNormalAudioMode()
    }

    internal fun handleProximityReading(
        distance: Float,
        maxRange: Float,
        onProximityChanged: (isNear: Boolean) -> Unit,
    ) {
        if (!isRaiseToListenEnabled() || isExternalAudioDeviceConnected()) {
            if (isNearEar) {
                isNearEar = false
                releaseProximityWakeLock()
            }
            return
        }
        val near = isNearDistance(distance, maxRange)
        if (near == isNearEar) return
        isNearEar = near
        if (near) {
            acquireProximityWakeLock()
        } else {
            releaseProximityWakeLock()
        }
        onProximityChanged(near)
    }

    private fun handleSensorEvent(
        event: SensorEvent?,
        fallbackSensor: Sensor,
        onProximityChanged: (isNear: Boolean) -> Unit,
    ) {
        val values = event?.values ?: return
        if (values.isEmpty()) return
        val maxRange = event.sensor?.maximumRange ?: fallbackSensor.maximumRange
        handleProximityReading(values[0], maxRange, onProximityChanged)
    }

    private fun resolveProximitySensor(): Sensor? =
        proximitySensorOverride ?: try {
            activeSensorManager?.getDefaultSensor(Sensor.TYPE_PROXIMITY)
        } catch (_: Exception) {
            null
        }

    @ChecksSdkIntAtLeast(parameter = 0)
    private fun isAtLeastSdk(apiLevel: Int): Boolean = sdkVersionProvider() >= apiLevel

    private fun isExternalOutputType(type: Int): Boolean {
        return type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
            type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
            type == AudioDeviceInfo.TYPE_USB_HEADSET ||
            type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
            type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
            (isAtLeastSdk(Build.VERSION_CODES.P) && type == AudioDeviceInfo.TYPE_HEARING_AID) ||
            (isAtLeastSdk(Build.VERSION_CODES.S) && (type == AudioDeviceInfo.TYPE_BLE_HEADSET || type == AudioDeviceInfo.TYPE_BLE_SPEAKER))
    }

    @Suppress("DEPRECATION")
    private fun isLegacyExternalAudioConnected(am: AudioManager): Boolean {
        return am.isWiredHeadsetOn || am.isBluetoothA2dpOn || am.isBluetoothScoOn
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun selectEarpieceApi31(am: AudioManager) {
        val devices =
            try {
                am.availableCommunicationDevices
            } catch (_: SecurityException) {
                emptyList()
            }
        val earpiece = devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE }
        if (earpiece != null) {
            am.setCommunicationDevice(earpiece)
        } else {
            am.clearCommunicationDevice()
        }
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun clearCommunicationDeviceApi31(am: AudioManager) {
        runCatching { am.clearCommunicationDevice() }
    }

    @Suppress("DEPRECATION")
    private fun setSpeakerphoneLegacy(
        am: AudioManager,
        enabled: Boolean,
    ) {
        am.isSpeakerphoneOn = enabled
    }

    companion object {
        internal const val NEAR_DISTANCE_THRESHOLD_CM: Float = 5.0f
        private const val WAKE_LOCK_TAG: String = "TeleFlip:VoiceProximityWakeLock"
        private const val WAKE_LOCK_TIMEOUT_MS: Long = 30 * 60 * 1000L

        internal fun isNearDistance(
            distance: Float,
            maxRange: Float,
        ): Boolean {
            if (distance.isNaN() || distance < 0f) return false
            val ceiling = if (maxRange > 0f) minOf(maxRange, NEAR_DISTANCE_THRESHOLD_CM) else NEAR_DISTANCE_THRESHOLD_CM
            return distance < ceiling
        }
    }
}
