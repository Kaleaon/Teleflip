package com.teleflip.app.calls

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import com.teleflip.app.model.CallAudioRoute
import com.teleflip.app.model.CallAudioRouteType

data class CallAudioState(
    val activeRoute: CallAudioRoute = CallAudioRoute.EARPIECE,
    val availableRoutes: List<CallAudioRoute> = listOf(CallAudioRoute.EARPIECE, CallAudioRoute.SPEAKER),
)

interface CallAudioSession {
    fun start(
        onFocusLost: () -> Unit,
        onRoutesChanged: (CallAudioState) -> Unit = {},
    )

    fun availableRoutes(): List<CallAudioRoute>

    fun activeRoute(): CallAudioRoute

    fun selectRoute(route: CallAudioRoute)

    fun refreshRoutes()

    fun stop()
}

class AndroidCallAudioSession(private val context: Context) : CallAudioSession {
    private val audio = context.getSystemService(AudioManager::class.java)
    private var focus: AudioFocusRequest? = null
    private var previousMode = AudioManager.MODE_NORMAL
    private var previousMute = false
    private var previousSpeaker = false
    private var previousBluetoothScoOn = false

    private var routesListener: ((CallAudioState) -> Unit)? = null
    private var currentRoute: CallAudioRoute = CallAudioRoute.EARPIECE
    private var cachedRoutes: List<CallAudioRoute> = listOf(CallAudioRoute.EARPIECE, CallAudioRoute.SPEAKER)
    private var userSelectedRoute = false
    private var scoStarted = false
    private var scoConnectedOnce = false

    private var audioDeviceCallback: AudioDeviceCallback? = null
    private var communicationDeviceListener: Any? = null
    private var scoStateReceiver: BroadcastReceiver? = null

    override fun start(
        onFocusLost: () -> Unit,
        onRoutesChanged: (CallAudioState) -> Unit,
    ) {
        routesListener = onRoutesChanged
        if (focus != null) {
            emitRoutesChanged()
            return
        }
        val request = buildAudioFocusRequest(onFocusLost)
        check(audio.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) { "Audio is in use by another call" }
        focus = request
        savePreviousAudioState()
        try {
            CallAudioService.start(context)
            audio.mode = AudioManager.MODE_IN_COMMUNICATION
            audio.isMicrophoneMute = false
            userSelectedRoute = false
            scoStarted = false
            scoConnectedOnce = false
            registerRouteListeners()
            initializeInitialRoute()
        } catch (error: Exception) {
            stop()
            throw error
        }
    }

    override fun availableRoutes(): List<CallAudioRoute> = cachedRoutes

    override fun activeRoute(): CallAudioRoute = currentRoute

    override fun selectRoute(route: CallAudioRoute) {
        userSelectedRoute = true
        val latest = enumerateRoutes()
        cachedRoutes = latest
        val target = resolveRoute(route, latest)
        applyRoute(target, throwOnFailure = true)
        currentRoute = target
        emitRoutesChanged()
    }

    override fun refreshRoutes() {
        syncRoutes(allowAutoSelectBluetooth = !userSelectedRoute)
    }

    override fun stop() {
        val request = focus ?: return
        focus = null
        routesListener = null
        userSelectedRoute = false
        try {
            unregisterRouteListeners()
            restoreAudioState()
        } finally {
            audio.abandonAudioFocusRequest(request)
            CallAudioService.stop(context)
        }
    }

    private fun buildAudioFocusRequest(onFocusLost: () -> Unit): AudioFocusRequest =
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setOnAudioFocusChangeListener { change ->
                if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                    onFocusLost()
                }
            }.build()

    private fun savePreviousAudioState() {
        previousMode = audio.mode
        previousMute = audio.isMicrophoneMute
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            saveAudioStateLegacy()
        }
    }

    private fun restoreAudioState() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            clearCommunicationDeviceApi31()
        } else {
            restoreAudioStateLegacy()
        }
        audio.isMicrophoneMute = previousMute
        audio.mode = previousMode
    }

    private fun registerRouteListeners() {
        val callback =
            object : AudioDeviceCallback() {
                override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
                    syncRoutes(allowAutoSelectBluetooth = !userSelectedRoute)
                }

                override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
                    syncRoutes(allowAutoSelectBluetooth = false)
                }
            }
        audioDeviceCallback = callback
        audio.registerAudioDeviceCallback(callback, Handler(Looper.getMainLooper()))

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            registerCommunicationDeviceListenerApi31()
        } else {
            registerScoReceiverLegacy()
        }
    }

    private fun unregisterRouteListeners() {
        audioDeviceCallback?.let { runCatching { audio.unregisterAudioDeviceCallback(it) } }
        audioDeviceCallback = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            unregisterCommunicationDeviceListenerApi31()
        } else {
            unregisterScoReceiverLegacy()
        }
    }

    private fun initializeInitialRoute() {
        cachedRoutes = enumerateRoutes()
        val preferred = pickPreferredRoute(cachedRoutes)
        val applied = applyRouteWithFallback(preferred, cachedRoutes)
        currentRoute = applied
        emitRoutesChanged()
    }

    private fun syncRoutes(allowAutoSelectBluetooth: Boolean) {
        if (focus == null) return
        val updated = enumerateRoutes()
        cachedRoutes = updated
        val currentStillAvailable = updated.any { it.id == currentRoute.id }
        val target =
            when {
                !currentStillAvailable -> {
                    userSelectedRoute = false
                    pickFallbackRoute(updated)
                }
                allowAutoSelectBluetooth && currentRoute.type == CallAudioRouteType.EARPIECE -> {
                    updated.firstOrNull { it.type == CallAudioRouteType.BLUETOOTH } ?: currentRoute
                }
                else -> updated.first { it.id == currentRoute.id }
            }
        if (target.id != currentRoute.id || !currentStillAvailable) {
            currentRoute = applyRouteWithFallback(target, updated)
        }
        emitRoutesChanged()
    }

    private fun applyRouteWithFallback(
        desired: CallAudioRoute,
        routes: List<CallAudioRoute>,
    ): CallAudioRoute {
        if (applyRoute(desired, throwOnFailure = false)) {
            return desired
        }
        val fallback = pickFallbackRoute(routes.filterNot { it.id == desired.id })
        applyRoute(fallback, throwOnFailure = false)
        return fallback
    }

    private fun pickPreferredRoute(routes: List<CallAudioRoute>): CallAudioRoute =
        routes.firstOrNull { it.type == CallAudioRouteType.BLUETOOTH }
            ?: routes.firstOrNull { it.type == CallAudioRouteType.WIRED_HEADSET }
            ?: routes.firstOrNull { it.type == CallAudioRouteType.EARPIECE }
            ?: routes.firstOrNull { it.type == CallAudioRouteType.SPEAKER }
            ?: CallAudioRoute.EARPIECE

    private fun pickFallbackRoute(routes: List<CallAudioRoute>): CallAudioRoute =
        routes.firstOrNull { it.type == CallAudioRouteType.BLUETOOTH }
            ?: routes.firstOrNull { it.type == CallAudioRouteType.WIRED_HEADSET }
            ?: routes.firstOrNull { it.type == CallAudioRouteType.EARPIECE }
            ?: routes.firstOrNull { it.type == CallAudioRouteType.SPEAKER }
            ?: CallAudioRoute.EARPIECE

    private fun resolveRoute(
        requested: CallAudioRoute,
        available: List<CallAudioRoute>,
    ): CallAudioRoute =
        available.firstOrNull { it.id == requested.id }
            ?: requested.deviceId?.let { id -> available.firstOrNull { it.deviceId == id } }
            ?: available.firstOrNull { it.type == requested.type }
            ?: requested

    private fun emitRoutesChanged() {
        routesListener?.invoke(CallAudioState(activeRoute = currentRoute, availableRoutes = cachedRoutes))
    }

    private fun hasBluetoothConnectPermission(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    private fun enumerateRoutes(): List<CallAudioRoute> {
        val devices =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                getCommunicationDevicesApi31()
            } else {
                audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()
            }
        return mapDevicesToRoutes(devices, includeBluetooth = hasBluetoothConnectPermission())
    }

    private fun mapDevicesToRoutes(
        devices: List<AudioDeviceInfo>,
        includeBluetooth: Boolean,
    ): List<CallAudioRoute> {
        val earpiece = mutableListOf<CallAudioRoute>()
        val speaker = mutableListOf<CallAudioRoute>()
        val wired = mutableListOf<CallAudioRoute>()
        val bluetooth = mutableListOf<CallAudioRoute>()

        for (device in devices) {
            val route = toCallAudioRoute(device, includeBluetooth) ?: continue
            when (route.type) {
                CallAudioRouteType.EARPIECE -> if (earpiece.isEmpty()) earpiece.add(route)
                CallAudioRouteType.SPEAKER -> if (speaker.isEmpty()) speaker.add(route)
                CallAudioRouteType.WIRED_HEADSET -> if (wired.none { it.id == route.id }) wired.add(route)
                CallAudioRouteType.BLUETOOTH -> if (bluetooth.none { it.id == route.id }) bluetooth.add(route)
            }
        }
        if (earpiece.isEmpty()) earpiece.add(CallAudioRoute.EARPIECE)
        if (speaker.isEmpty()) speaker.add(CallAudioRoute.SPEAKER)
        return earpiece + speaker + wired + bluetooth
    }

    private fun toCallAudioRoute(
        device: AudioDeviceInfo,
        includeBluetooth: Boolean,
    ): CallAudioRoute? =
        when {
            device.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE ->
                CallAudioRoute(id = CallAudioRoute.EARPIECE.id, type = CallAudioRouteType.EARPIECE, label = "Earpiece", deviceId = device.id)
            device.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER ->
                CallAudioRoute(id = CallAudioRoute.SPEAKER.id, type = CallAudioRouteType.SPEAKER, label = "Speaker", deviceId = device.id)
            isWiredHeadsetType(device.type) ->
                CallAudioRoute(id = "wired_${device.id}", type = CallAudioRouteType.WIRED_HEADSET, label = "Wired Headset", deviceId = device.id)
            includeBluetooth && isBluetoothCallDeviceType(device.type) -> {
                val label = device.productName?.toString()?.trim()?.takeIf { it.isNotEmpty() } ?: "Bluetooth"
                CallAudioRoute(id = "bt_${device.id}", type = CallAudioRouteType.BLUETOOTH, label = label, deviceId = device.id)
            }
            else -> null
        }

    private fun isWiredHeadsetType(type: Int): Boolean =
        type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
            type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
            type == AudioDeviceInfo.TYPE_USB_HEADSET

    private fun isBluetoothCallDeviceType(type: Int): Boolean {
        if (type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO) return true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && type == AudioDeviceInfo.TYPE_HEARING_AID) return true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return type == AudioDeviceInfo.TYPE_BLE_HEADSET || type == AudioDeviceInfo.TYPE_BLE_SPEAKER
        }
        return false
    }

    private fun applyRoute(
        route: CallAudioRoute,
        throwOnFailure: Boolean,
    ): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            applyRouteApi31(route, throwOnFailure)
        } else {
            applyRouteLegacy(route)
        }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun getCommunicationDevicesApi31(): List<AudioDeviceInfo> =
        try {
            audio.availableCommunicationDevices
        } catch (_: SecurityException) {
            emptyList()
        }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun registerCommunicationDeviceListenerApi31() {
        val listener =
            AudioManager.OnCommunicationDeviceChangedListener { device ->
                onCommunicationDeviceChangedApi31(device)
            }
        communicationDeviceListener = listener
        runCatching { audio.addOnCommunicationDeviceChangedListener(context.mainExecutor, listener) }
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun unregisterCommunicationDeviceListenerApi31() {
        val listener = communicationDeviceListener as? AudioManager.OnCommunicationDeviceChangedListener
        communicationDeviceListener = null
        if (listener != null) {
            runCatching { audio.removeOnCommunicationDeviceChangedListener(listener) }
        }
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun onCommunicationDeviceChangedApi31(device: AudioDeviceInfo?) {
        if (focus == null) return
        cachedRoutes = enumerateRoutes()
        val matched = device?.let { info -> toCallAudioRoute(info, hasBluetoothConnectPermission()) }
        if (matched != null && cachedRoutes.any { it.id == matched.id }) {
            currentRoute = cachedRoutes.first { it.id == matched.id }
            emitRoutesChanged()
        } else if (cachedRoutes.none { it.id == currentRoute.id }) {
            syncRoutes(allowAutoSelectBluetooth = false)
        }
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun applyRouteApi31(
        route: CallAudioRoute,
        throwOnFailure: Boolean,
    ): Boolean {
        if (route.type == CallAudioRouteType.BLUETOOTH && !hasBluetoothConnectPermission()) {
            if (throwOnFailure) error("Bluetooth permission is required")
            return false
        }
        val devices = getCommunicationDevicesApi31()
        val matchingDevice = findCommunicationDevice(route, devices)
        if (matchingDevice != null) {
            val selected =
                try {
                    audio.setCommunicationDevice(matchingDevice)
                } catch (error: SecurityException) {
                    if (throwOnFailure) throw error
                    false
                }
            if (!selected && throwOnFailure) error("Unable to select ${route.label}")
            return selected
        }
        if (route.type == CallAudioRouteType.EARPIECE) {
            audio.clearCommunicationDevice()
            return true
        }
        if (throwOnFailure) error("${route.label} is unavailable")
        return false
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun findCommunicationDevice(
        route: CallAudioRoute,
        devices: List<AudioDeviceInfo>,
    ): AudioDeviceInfo? =
        route.deviceId?.let { id -> devices.firstOrNull { it.id == id } }
            ?: devices.firstOrNull { toCallAudioRoute(it, hasBluetoothConnectPermission())?.type == route.type }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun clearCommunicationDeviceApi31() {
        runCatching { audio.clearCommunicationDevice() }
    }

    @Suppress("DEPRECATION")
    private fun saveAudioStateLegacy() {
        previousSpeaker = audio.isSpeakerphoneOn
        previousBluetoothScoOn = audio.isBluetoothScoOn
    }

    @Suppress("DEPRECATION")
    private fun restoreAudioStateLegacy() {
        stopBluetoothScoLegacy()
        audio.isSpeakerphoneOn = previousSpeaker
        audio.isBluetoothScoOn = previousBluetoothScoOn
    }

    @Suppress("DEPRECATION")
    private fun registerScoReceiverLegacy() {
        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(
                    receiverContext: Context?,
                    intent: Intent?,
                ) {
                    if (intent?.action != AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED) return
                    handleScoStateBroadcastLegacy(intent, isInitialStickyBroadcast)
                }
            }
        scoStateReceiver = receiver
        context.registerReceiver(receiver, IntentFilter(AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED))
    }

    private fun unregisterScoReceiverLegacy() {
        val receiver = scoStateReceiver ?: return
        scoStateReceiver = null
        runCatching { context.unregisterReceiver(receiver) }
    }

    @Suppress("DEPRECATION")
    private fun handleScoStateBroadcastLegacy(
        intent: Intent,
        initialSticky: Boolean,
    ) {
        if (focus == null || initialSticky) return
        val state = intent.getIntExtra(AudioManager.EXTRA_SCO_AUDIO_STATE, AudioManager.SCO_AUDIO_STATE_ERROR)
        val prevState = intent.getIntExtra(AudioManager.EXTRA_SCO_AUDIO_PREVIOUS_STATE, AudioManager.SCO_AUDIO_STATE_ERROR)
        when (state) {
            AudioManager.SCO_AUDIO_STATE_CONNECTED -> {
                scoConnectedOnce = true
                if (scoStarted && currentRoute.type != CallAudioRouteType.BLUETOOTH) {
                    cachedRoutes.firstOrNull { it.type == CallAudioRouteType.BLUETOOTH }?.let {
                        currentRoute = it
                        emitRoutesChanged()
                    }
                }
            }
            AudioManager.SCO_AUDIO_STATE_DISCONNECTED -> {
                val wasConnected = scoConnectedOnce || prevState == AudioManager.SCO_AUDIO_STATE_CONNECTED
                if (wasConnected && currentRoute.type == CallAudioRouteType.BLUETOOTH) {
                    val droppedId = currentRoute.id
                    scoStarted = false
                    scoConnectedOnce = false
                    audio.isBluetoothScoOn = false
                    val updated = enumerateRoutes()
                    cachedRoutes = updated
                    userSelectedRoute = false
                    val fallback = pickFallbackRoute(updated.filterNot { it.id == droppedId })
                    currentRoute = applyRouteWithFallback(fallback, updated)
                    emitRoutesChanged()
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun applyRouteLegacy(route: CallAudioRoute): Boolean =
        when (route.type) {
            CallAudioRouteType.BLUETOOTH -> {
                audio.isSpeakerphoneOn = false
                audio.startBluetoothSco()
                audio.isBluetoothScoOn = true
                scoStarted = true
                true
            }
            CallAudioRouteType.SPEAKER -> {
                stopBluetoothScoLegacy()
                audio.isSpeakerphoneOn = true
                true
            }
            CallAudioRouteType.WIRED_HEADSET, CallAudioRouteType.EARPIECE -> {
                stopBluetoothScoLegacy()
                audio.isSpeakerphoneOn = false
                true
            }
        }

    @Suppress("DEPRECATION")
    private fun stopBluetoothScoLegacy() {
        if (scoStarted || audio.isBluetoothScoOn) {
            audio.isBluetoothScoOn = false
            audio.stopBluetoothSco()
        }
        scoStarted = false
        scoConnectedOnce = false
    }
}
