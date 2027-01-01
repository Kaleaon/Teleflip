// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.media

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.os.Build
import android.os.PowerManager
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyString
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mockito.atLeastOnce
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.Executor

@RunWith(RobolectricTestRunner::class)
class VoiceAudioRouteControllerTest {
    private lateinit var appContext: Context

    @Before
    fun setUp() {
        appContext = ApplicationProvider.getApplicationContext()
        appContext.getSharedPreferences(RaiseToListenPolicy.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }

    @Test
    fun raiseToListenPolicyDefaultsEnabledAndPersistsInTeleflipPrefs() {
        assertTrue(RaiseToListenPolicy.isEnabled(appContext))
        assertEquals("👂 Raise to Listen: On", RaiseToListenPolicy.settingsLabel(true))
        assertEquals("👂 Raise to Listen: Off", RaiseToListenPolicy.settingsLabel(false))
        assertEquals("Raise to Listen", RaiseToListenPolicy.accessibilityLabel())

        RaiseToListenPolicy.setEnabled(appContext, false)
        assertFalse(RaiseToListenPolicy.isEnabled(appContext))

        RaiseToListenPolicy.setEnabled(appContext, true)
        assertTrue(RaiseToListenPolicy.isEnabled(appContext))
    }

    @Test
    fun audioAttributesAndLegacyStreamMatchRoute() {
        val controller = VoiceAudioRouteController(appContext, audioManagerProvider = { null })

        val speakerAttrs = controller.audioAttributesFor(VoiceOutputRoute.SPEAKER)
        assertEquals(AudioAttributes.USAGE_MEDIA, speakerAttrs.usage)
        assertEquals(AudioAttributes.CONTENT_TYPE_SPEECH, speakerAttrs.contentType)
        assertEquals(AudioManager.STREAM_MUSIC, controller.legacyStreamTypeFor(VoiceOutputRoute.SPEAKER))

        val earpieceAttrs = controller.audioAttributesFor(VoiceOutputRoute.EARPIECE)
        assertEquals(AudioAttributes.USAGE_VOICE_COMMUNICATION, earpieceAttrs.usage)
        assertEquals(AudioAttributes.CONTENT_TYPE_SPEECH, earpieceAttrs.contentType)
        assertEquals(AudioManager.STREAM_VOICE_CALL, controller.legacyStreamTypeFor(VoiceOutputRoute.EARPIECE))
    }

    @Test
    fun applyAudioRouteUsesApi31CommunicationDeviceAndRestoresNormalMode() {
        val mockAm = mock(AudioManager::class.java)
        val earpieceDevice = mock(AudioDeviceInfo::class.java)
        `when`(earpieceDevice.type).thenReturn(AudioDeviceInfo.TYPE_BUILTIN_EARPIECE)
        `when`(mockAm.availableCommunicationDevices).thenReturn(listOf(earpieceDevice))

        val controller =
            VoiceAudioRouteController(
                context = appContext,
                audioManagerProvider = { mockAm },
                sdkVersionProvider = { Build.VERSION_CODES.S },
            )

        controller.applyAudioRoute(VoiceOutputRoute.EARPIECE)
        verify(mockAm).mode = AudioManager.MODE_IN_COMMUNICATION
        verify(mockAm).setCommunicationDevice(earpieceDevice)

        controller.applyAudioRoute(VoiceOutputRoute.SPEAKER)
        verify(mockAm).clearCommunicationDevice()
        verify(mockAm).mode = AudioManager.MODE_NORMAL
    }

    @Test
    @Suppress("DEPRECATION")
    fun applyAudioRouteUsesLegacySpeakerphoneAndRestoresNormalMode() {
        val mockAm = mock(AudioManager::class.java)
        val controller =
            VoiceAudioRouteController(
                context = appContext,
                audioManagerProvider = { mockAm },
                sdkVersionProvider = { Build.VERSION_CODES.P },
            )

        controller.applyAudioRoute(VoiceOutputRoute.EARPIECE)
        verify(mockAm).mode = AudioManager.MODE_IN_COMMUNICATION
        verify(mockAm).isSpeakerphoneOn = false

        controller.restoreNormalAudioMode()
        verify(mockAm).mode = AudioManager.MODE_NORMAL
    }

    @Test
    fun externalHeadsetDetectionRecognizesWiredUsbAndBluetooth() {
        val mockAm = mock(AudioManager::class.java)
        val controller =
            VoiceAudioRouteController(
                context = appContext,
                audioManagerProvider = { mockAm },
                sdkVersionProvider = { Build.VERSION_CODES.S },
            )

        val builtinSpeaker = mock(AudioDeviceInfo::class.java)
        `when`(builtinSpeaker.type).thenReturn(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
        `when`(mockAm.getDevices(AudioManager.GET_DEVICES_OUTPUTS)).thenReturn(arrayOf(builtinSpeaker))
        assertFalse(controller.isExternalAudioDeviceConnected())

        for (extType in listOf(
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
        )) {
            val extDevice = mock(AudioDeviceInfo::class.java)
            `when`(extDevice.type).thenReturn(extType)
            `when`(mockAm.getDevices(AudioManager.GET_DEVICES_OUTPUTS)).thenReturn(arrayOf(extDevice))
            assertTrue("Expected external device type $extType to be detected", controller.isExternalAudioDeviceConnected())
        }
    }

    @Test
    fun missingProximitySensorSkipsRegistrationCleanly() {
        val mockSm = mock(SensorManager::class.java)
        `when`(mockSm.getDefaultSensor(Sensor.TYPE_PROXIMITY)).thenReturn(null)
        val controller = VoiceAudioRouteController(appContext, audioManagerProvider = { null })
        controller.sensorManager = mockSm

        assertFalse(controller.hasProximitySensor())
        controller.startProximityMonitoring {}
        assertFalse(controller.isProximityListening())
        verify(mockSm, never()).registerListener(
            any(SensorEventListener::class.java),
            any(Sensor::class.java),
            anyInt(),
        )
    }

    @Test
    fun proximityNearAcquiresWakeLockAndFarReleasesWakeLock() {
        val mockSm = mock(SensorManager::class.java)
        val mockSensor = mock(Sensor::class.java)
        val realPm = appContext.getSystemService(PowerManager::class.java)
        val realWakeLock = realPm.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "teleflip:test_proximity")
        val mockPm = mock(PowerManager::class.java)
        `when`(mockSm.getDefaultSensor(Sensor.TYPE_PROXIMITY)).thenReturn(mockSensor)
        `when`(mockSm.registerListener(any(SensorEventListener::class.java), eq(mockSensor), anyInt())).thenReturn(true)
        `when`(mockPm.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)).thenReturn(true)
        `when`(mockPm.newWakeLock(eq(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK), anyString())).thenReturn(realWakeLock)

        val controller = VoiceAudioRouteController(appContext, audioManagerProvider = { null })
        controller.sensorManager = mockSm
        controller.powerManager = mockPm
        controller.externalDeviceConnectedOverride = { false }

        val events = mutableListOf<Boolean>()
        controller.startProximityMonitoring { events.add(it) }
        assertTrue(controller.isProximityListening())

        controller.handleProximityReading(distance = 0f, maxRange = 5f) { events.add(it) }
        assertEquals(listOf(true), events)
        assertTrue(controller.isWakeLockHeld())

        controller.handleProximityReading(distance = 5f, maxRange = 5f) { events.add(it) }
        assertEquals(listOf(true, false), events)
        assertFalse(controller.isWakeLockHeld())

        controller.releaseAll()
        assertFalse(controller.isProximityListening())
        verify(mockSm).unregisterListener(any(SensorEventListener::class.java))
    }

    @Test
    fun raiseToListenDisabledSkipsSensorRegistrationWhileManualToggleStillWorks() {
        RaiseToListenPolicy.setEnabled(appContext, false)
        val mockSm = mock(SensorManager::class.java)
        val mockSensor = mock(Sensor::class.java)
        val mockAm = mock(AudioManager::class.java)
        `when`(mockSm.getDefaultSensor(Sensor.TYPE_PROXIMITY)).thenReturn(mockSensor)
        `when`(mockAm.requestAudioFocus(any(AudioFocusRequest::class.java)))
            .thenReturn(AudioManager.AUDIOFOCUS_REQUEST_GRANTED)

        val player = createDirectVoicePlayer(mockAm, mockSm, mockSensor)
        val firstMp = mockMediaPlayer(currentPos = 5_000, playing = true)
        val secondMp = mockMediaPlayer(currentPos = 4_000, playing = true)
        val players = ArrayDeque(listOf(firstMp, secondMp))
        player.mediaPlayerFactory = { players.removeFirst() }

        assertTrue(player.playResolved("/tmp/v.ogg", "/tmp/v.ogg", false, onCompletion = {}))
        triggerPrepared(firstMp)
        assertFalse("Sensor must not register when Raise to Listen is disabled", player.routeController.isProximityListening())

        // Manual toggle still works and rewinds 1000 ms (5000 -> 4000).
        assertTrue(player.toggleOutputRoute())
        assertEquals(VoiceOutputRoute.EARPIECE, player.currentOutputRoute)
        triggerPrepared(secondMp)
        verify(secondMp).seekTo(4_000)
        verify(mockAm, atLeastOnce()).mode = AudioManager.MODE_IN_COMMUNICATION
    }

    @Test
    fun voicePlayerRouteSwitchPreservesSpeedRewinds1000MsAndCleansUpOnPauseStopAndCompletion() {
        val mockSm = mock(SensorManager::class.java)
        val mockSensor = mock(Sensor::class.java)
        val mockAm = mock(AudioManager::class.java)
        val realPm = appContext.getSystemService(PowerManager::class.java)
        val realWakeLock = realPm.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "teleflip:test_voice")
        val mockPm = mock(PowerManager::class.java)
        `when`(mockSm.getDefaultSensor(Sensor.TYPE_PROXIMITY)).thenReturn(mockSensor)
        `when`(mockSm.registerListener(any(SensorEventListener::class.java), eq(mockSensor), anyInt())).thenReturn(true)
        `when`(mockAm.requestAudioFocus(any(AudioFocusRequest::class.java)))
            .thenReturn(AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
        `when`(mockPm.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)).thenReturn(true)
        `when`(mockPm.newWakeLock(eq(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK), anyString())).thenReturn(realWakeLock)

        val player = createDirectVoicePlayer(mockAm, mockSm, mockSensor, mockPm)
        player.setPlaybackSpeed(1.5f)
        val mp1 = mockMediaPlayer(currentPos = 12_500, playing = true)
        val mp2 = mockMediaPlayer(currentPos = 11_500, playing = true)
        val mp3 = mockMediaPlayer(currentPos = 500, playing = true)
        val players = ArrayDeque(listOf(mp1, mp2, mp3))
        player.mediaPlayerFactory = { players.removeFirst() }

        val routeChanges = mutableListOf<VoiceOutputRoute>()
        player.setOnOutputRouteChangedListener { routeChanges.add(it) }

        assertTrue(player.playResolved("/tmp/note.ogg", "/tmp/note.ogg", false, onCompletion = {}))
        triggerPrepared(mp1)
        assertEquals(PlayerState.PLAYING, player.currentState)
        assertTrue(player.routeController.isProximityListening())

        // Simulate raising phone to ear -> switches to EARPIECE with 1000ms rewind (12500 -> 11500).
        player.routeController.handleProximityReading(distance = 0f, maxRange = 5f) { isNear ->
            if (isNear) player.setOutputRoute(VoiceOutputRoute.EARPIECE, fromProximity = true)
        }
        assertEquals(VoiceOutputRoute.EARPIECE, player.currentOutputRoute)
        assertEquals(listOf(VoiceOutputRoute.EARPIECE), routeChanges)
        triggerPrepared(mp2)
        verify(mp2).seekTo(11_500)
        verify(mp2).start()
        assertEquals(1.5f, player.currentSpeed, 0.001f)

        // Pause must release wake lock, unregister proximity, and restore MODE_NORMAL.
        assertTrue(player.routeController.isWakeLockHeld())
        player.pause()
        assertEquals(PlayerState.PAUSED, player.currentState)
        assertFalse(player.routeController.isProximityListening())
        assertFalse(player.routeController.isWakeLockHeld())
        verify(mockAm, atLeastOnce()).mode = AudioManager.MODE_NORMAL

        // Stop resets route to SPEAKER cleanly.
        player.stop()
        assertEquals(PlayerState.IDLE, player.currentState)
        assertEquals(VoiceOutputRoute.SPEAKER, player.currentOutputRoute)
    }

    @Test
    fun externalHeadsetBlocksManualEarpieceToggle() {
        val mockAm = mock(AudioManager::class.java)
        val wired = mock(AudioDeviceInfo::class.java)
        `when`(wired.type).thenReturn(AudioDeviceInfo.TYPE_WIRED_HEADPHONES)
        `when`(mockAm.getDevices(AudioManager.GET_DEVICES_OUTPUTS)).thenReturn(arrayOf(wired))

        val player = VoicePlayer(appContext)
        player.audioManager = mockAm
        player.sdkVersion = Build.VERSION_CODES.S

        assertTrue(player.isExternalAudioDeviceConnected())
        assertFalse(player.toggleOutputRoute())
        assertEquals(VoiceOutputRoute.SPEAKER, player.currentOutputRoute)
    }

    private fun createDirectVoicePlayer(
        mockAm: AudioManager,
        mockSm: SensorManager,
        mockSensor: Sensor,
        mockPm: PowerManager? = null,
    ): VoicePlayer =
        VoicePlayer(appContext).apply {
            releaseExecutor = Executor { it.run() }
            audioManager = mockAm
            sdkVersion = Build.VERSION_CODES.P
            routeController.sensorManager = mockSm
            routeController.proximitySensorOverride = mockSensor
            routeController.powerManager = mockPm
            routeController.externalDeviceConnectedOverride = { false }
        }

    private fun mockMediaPlayer(
        currentPos: Int,
        playing: Boolean,
    ): MediaPlayer {
        val mp = mock(MediaPlayer::class.java)
        val params = mock(PlaybackParams::class.java)
        `when`(params.setSpeed(any(Float::class.java))).thenReturn(params)
        `when`(mp.playbackParams).thenReturn(params)
        `when`(mp.currentPosition).thenReturn(currentPos)
        `when`(mp.duration).thenReturn(30_000)
        `when`(mp.isPlaying).thenReturn(playing)
        return mp
    }

    private fun triggerPrepared(mp: MediaPlayer) {
        val captor = ArgumentCaptor.forClass(MediaPlayer.OnPreparedListener::class.java)
        verify(mp).setOnPreparedListener(captor.capture())
        captor.value.onPrepared(mp)
    }
}
