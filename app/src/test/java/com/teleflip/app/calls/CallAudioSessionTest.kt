package com.teleflip.app.calls

import android.Manifest
import android.app.Application
import android.content.Intent
import android.media.AudioDeviceInfo
import android.media.AudioManager
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.model.CallAudioRoute
import com.teleflip.app.model.CallAudioRouteType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
class CallAudioSessionTest {
    private lateinit var app: Application
    private lateinit var audioManager: AudioManager

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        audioManager = app.getSystemService(AudioManager::class.java)
        shadowOf(audioManager).setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
    }

    private fun mockDevice(
        id: Int,
        type: Int,
        name: String = "",
    ): AudioDeviceInfo =
        mock(AudioDeviceInfo::class.java).apply {
            `when`(this.id).thenReturn(id)
            `when`(this.type).thenReturn(type)
            `when`(this.productName).thenReturn(name)
        }

    @Test
    @Config(sdk = [33], application = Application::class)
    @Suppress("DEPRECATION")
    fun api31PlusEnumeratesRoutesAutoSelectsBluetoothAndSwitchesViaSetCommunicationDevice() {
        shadowOf(app).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT)
        val earpiece = mockDevice(1, AudioDeviceInfo.TYPE_BUILTIN_EARPIECE, "Phone")
        val speaker = mockDevice(2, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, "Speaker")
        val bleHeadset = mockDevice(3, AudioDeviceInfo.TYPE_BLE_HEADSET, "Pixel Buds Pro")
        val btSco = mockDevice(4, AudioDeviceInfo.TYPE_BLUETOOTH_SCO, "Car Kit")
        val wired = mockDevice(5, AudioDeviceInfo.TYPE_WIRED_HEADSET, "Wired")
        shadowOf(audioManager).setAvailableCommunicationDevices(listOf(earpiece, speaker, wired, bleHeadset, btSco))
        audioManager.mode = AudioManager.MODE_NORMAL
        audioManager.isMicrophoneMute = true
        audioManager.isSpeakerphoneOn = false
        audioManager.isBluetoothScoOn = false

        val session = AndroidCallAudioSession(app)
        var lastState: CallAudioState? = null
        session.start(onFocusLost = {}, onRoutesChanged = { lastState = it })

        assertEquals(AudioManager.MODE_IN_COMMUNICATION, audioManager.mode)
        assertFalse(audioManager.isMicrophoneMute)
        assertEquals(CallAudioRouteType.BLUETOOTH, session.activeRoute().type)
        assertEquals("Pixel Buds Pro", session.activeRoute().label)
        assertEquals(bleHeadset, audioManager.communicationDevice)
        assertEquals(5, lastState?.availableRoutes?.size)

        val speakerRoute = session.availableRoutes().first { it.type == CallAudioRouteType.SPEAKER }
        session.selectRoute(speakerRoute)
        assertEquals(speaker, audioManager.communicationDevice)
        assertEquals(CallAudioRouteType.SPEAKER, session.activeRoute().type)

        val carRoute = session.availableRoutes().first { it.label == "Car Kit" }
        session.selectRoute(carRoute)
        assertEquals(btSco, audioManager.communicationDevice)
        assertEquals("Car Kit", session.activeRoute().label)

        val wiredRoute = session.availableRoutes().first { it.type == CallAudioRouteType.WIRED_HEADSET }
        session.selectRoute(wiredRoute)
        assertEquals(wired, audioManager.communicationDevice)

        audioManager.isSpeakerphoneOn = true
        audioManager.isBluetoothScoOn = true

        session.stop()
        assertNull(audioManager.communicationDevice)
        assertEquals(AudioManager.MODE_NORMAL, audioManager.mode)
        assertTrue(audioManager.isMicrophoneMute)
        assertTrue(audioManager.isSpeakerphoneOn)
        assertTrue(audioManager.isBluetoothScoOn)
    }

    @Test
    @Config(sdk = [33], application = Application::class)
    @Suppress("DEPRECATION")
    fun api31PlusWithoutBluetoothPermissionFallsBackToEarpieceAndSpeaker() {
        shadowOf(app).denyPermissions(Manifest.permission.BLUETOOTH_CONNECT)
        val earpiece = mockDevice(1, AudioDeviceInfo.TYPE_BUILTIN_EARPIECE, "Phone")
        val speaker = mockDevice(2, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, "Speaker")
        val bleHeadset = mockDevice(3, AudioDeviceInfo.TYPE_BLE_HEADSET, "Pixel Buds Pro")
        shadowOf(audioManager).setAvailableCommunicationDevices(listOf(earpiece, speaker, bleHeadset))
        audioManager.mode = AudioManager.MODE_RINGTONE
        audioManager.isMicrophoneMute = true
        audioManager.isSpeakerphoneOn = true
        audioManager.isBluetoothScoOn = true

        val session = AndroidCallAudioSession(app)
        session.start(onFocusLost = {})

        assertEquals(CallAudioRouteType.EARPIECE, session.activeRoute().type)
        assertEquals(2, session.availableRoutes().size)
        assertTrue(session.availableRoutes().none { it.type == CallAudioRouteType.BLUETOOTH })

        session.selectRoute(CallAudioRoute.SPEAKER)
        assertEquals(speaker, audioManager.communicationDevice)

        audioManager.isSpeakerphoneOn = false
        audioManager.isBluetoothScoOn = false

        session.stop()
        assertNull(audioManager.communicationDevice)
        assertEquals(AudioManager.MODE_RINGTONE, audioManager.mode)
        assertTrue(audioManager.isMicrophoneMute)
        assertFalse(audioManager.isSpeakerphoneOn)
        assertFalse(audioManager.isBluetoothScoOn)
    }

    @Test
    @Config(sdk = [33], application = Application::class)
    @Suppress("DEPRECATION")
    fun api31PlusBluetoothDisconnectFallsBackToWiredOrEarpiece() {
        shadowOf(app).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT)
        val earpiece = mockDevice(1, AudioDeviceInfo.TYPE_BUILTIN_EARPIECE, "Phone")
        val speaker = mockDevice(2, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, "Speaker")
        val wired = mockDevice(5, AudioDeviceInfo.TYPE_WIRED_HEADSET, "Wired")
        val btSco = mockDevice(4, AudioDeviceInfo.TYPE_BLUETOOTH_SCO, "Headset")
        shadowOf(audioManager).setAvailableCommunicationDevices(listOf(earpiece, speaker, wired, btSco))
        audioManager.mode = AudioManager.MODE_NORMAL
        audioManager.isMicrophoneMute = true
        audioManager.isSpeakerphoneOn = false
        audioManager.isBluetoothScoOn = false

        val session = AndroidCallAudioSession(app)
        var lastState: CallAudioState? = null
        session.start(onFocusLost = {}, onRoutesChanged = { lastState = it })
        assertEquals(CallAudioRouteType.BLUETOOTH, session.activeRoute().type)

        shadowOf(audioManager).setAvailableCommunicationDevices(listOf(earpiece, speaker, wired))
        session.refreshRoutes()

        assertEquals(CallAudioRouteType.WIRED_HEADSET, session.activeRoute().type)
        assertEquals(wired, audioManager.communicationDevice)
        assertEquals(CallAudioRouteType.WIRED_HEADSET, lastState?.activeRoute?.type)

        shadowOf(audioManager).setAvailableCommunicationDevices(listOf(earpiece, speaker))
        session.refreshRoutes()

        assertEquals(CallAudioRouteType.EARPIECE, session.activeRoute().type)
        assertEquals(earpiece, audioManager.communicationDevice)

        audioManager.isSpeakerphoneOn = true
        audioManager.isBluetoothScoOn = true

        session.stop()
        assertNull(audioManager.communicationDevice)
        assertEquals(AudioManager.MODE_NORMAL, audioManager.mode)
        assertTrue(audioManager.isMicrophoneMute)
        assertTrue(audioManager.isSpeakerphoneOn)
        assertTrue(audioManager.isBluetoothScoOn)
    }

    @Test
    @Config(sdk = [28], application = Application::class)
    @Suppress("DEPRECATION")
    fun api28RoutesOverBluetoothScoSwitchesToSpeakerAndRestoresOnStop() {
        val earpiece = mockDevice(1, AudioDeviceInfo.TYPE_BUILTIN_EARPIECE, "Phone")
        val speaker = mockDevice(2, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, "Speaker")
        val btSco = mockDevice(4, AudioDeviceInfo.TYPE_BLUETOOTH_SCO, "Schok BT")
        shadowOf(audioManager).setOutputDevices(listOf(earpiece, speaker, btSco))
        audioManager.mode = AudioManager.MODE_NORMAL
        audioManager.isSpeakerphoneOn = false
        audioManager.isBluetoothScoOn = false

        val session = AndroidCallAudioSession(app)
        var lastState: CallAudioState? = null
        session.start(onFocusLost = {}, onRoutesChanged = { lastState = it })

        assertEquals(CallAudioRouteType.BLUETOOTH, session.activeRoute().type)
        assertEquals("Schok BT", session.activeRoute().label)
        assertTrue(audioManager.isBluetoothScoOn)
        assertFalse(audioManager.isSpeakerphoneOn)

        session.selectRoute(CallAudioRoute.SPEAKER)
        assertEquals(CallAudioRouteType.SPEAKER, session.activeRoute().type)
        assertTrue(audioManager.isSpeakerphoneOn)
        assertFalse(audioManager.isBluetoothScoOn)

        session.selectRoute(session.availableRoutes().first { it.type == CallAudioRouteType.BLUETOOTH })
        assertTrue(audioManager.isBluetoothScoOn)
        assertFalse(audioManager.isSpeakerphoneOn)

        app.sendBroadcast(
            Intent(AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED)
                .putExtra(AudioManager.EXTRA_SCO_AUDIO_STATE, AudioManager.SCO_AUDIO_STATE_CONNECTED),
        )
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        shadowOf(audioManager).setOutputDevices(listOf(earpiece, speaker))
        app.sendBroadcast(
            Intent(AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED)
                .putExtra(AudioManager.EXTRA_SCO_AUDIO_STATE, AudioManager.SCO_AUDIO_STATE_DISCONNECTED)
                .putExtra(AudioManager.EXTRA_SCO_AUDIO_PREVIOUS_STATE, AudioManager.SCO_AUDIO_STATE_CONNECTED),
        )
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        assertEquals(CallAudioRouteType.EARPIECE, session.activeRoute().type)
        assertEquals(CallAudioRouteType.EARPIECE, lastState?.activeRoute?.type)
        assertFalse(audioManager.isBluetoothScoOn)
        assertFalse(audioManager.isSpeakerphoneOn)

        session.stop()
        assertEquals(AudioManager.MODE_NORMAL, audioManager.mode)
        assertFalse(audioManager.isSpeakerphoneOn)
        assertFalse(audioManager.isBluetoothScoOn)
        assertTrue(
            shadowOf(app).registeredReceivers.none {
                it.intentFilter.hasAction(AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED)
            },
        )
    }
}
