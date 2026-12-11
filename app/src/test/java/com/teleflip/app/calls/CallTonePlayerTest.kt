package com.teleflip.app.calls

import android.content.Context
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.Vibrator
import androidx.core.content.ContextCompat
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowVibrator

@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [28],
    application = android.app.Application::class,
    shadows = [CallTonePlayerTest.ShadowTestRingtoneManager::class],
)
class CallTonePlayerTest {
    private lateinit var context: Context
    private lateinit var audioManager: AudioManager
    private lateinit var shadowVibrator: ShadowVibrator
    private lateinit var mockRingtone: Ringtone

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        audioManager = checkNotNull(ContextCompat.getSystemService(context, AudioManager::class.java))
        val vibrator = checkNotNull(ContextCompat.getSystemService(context, Vibrator::class.java))
        shadowVibrator = shadowOf(vibrator)
        shadowVibrator.setHasVibrator(true)
        mockRingtone = mock(Ringtone::class.java)
        ShadowTestRingtoneManager.ringtoneToReturn = mockRingtone
    }

    @After
    fun tearDown() {
        ShadowTestRingtoneManager.ringtoneToReturn = null
    }

    @Test
    fun startAndStopDoesNotThrow() {
        val player = AndroidCallTonePlayer(context)
        assertNotNull(player)
        player.startDialTone()
        player.startDialTone() // Idempotent
        player.stop()
        player.startRingtone()
        player.startRingtone() // Idempotent
        player.stop()
        player.playBusyTone()
        player.stop()
        player.stop() // Idempotent
    }

    @Test
    fun silentModeSkipsDialToneBusyToneRingtoneAndVibration() {
        audioManager.ringerMode = AudioManager.RINGER_MODE_SILENT
        val player = AndroidCallTonePlayer(context)

        player.startDialTone()
        assertNull(player.toneGenerator)
        assertFalse(player.isPlaying)

        player.startRingtone()
        assertNull(player.ringtone)
        assertNull(player.vibrator)
        assertFalse(shadowVibrator.isVibrating)
        assertFalse(player.isPlaying)
        verify(mockRingtone, never()).play()

        player.playBusyTone()
        assertNull(player.toneGenerator)
    }

    @Test
    fun vibrateModeSkipsDialAndBusyTonesAndRingtoneAudioButVibrates() {
        audioManager.ringerMode = AudioManager.RINGER_MODE_VIBRATE
        val player = AndroidCallTonePlayer(context)

        player.startDialTone()
        assertNull(player.toneGenerator)
        assertFalse(player.isPlaying)

        player.playBusyTone()
        assertNull(player.toneGenerator)

        player.startRingtone()
        assertNull(player.ringtone)
        assertNotNull(player.vibrator)
        assertTrue(shadowVibrator.isVibrating)
        assertTrue(player.isPlaying)
        verify(mockRingtone, never()).play()

        player.stop()
        assertNull(player.vibrator)
        assertFalse(shadowVibrator.isVibrating)
        assertFalse(player.isPlaying)
    }

    @Test
    fun normalModePlaysDialToneBusyToneRingtoneAndVibration() {
        audioManager.ringerMode = AudioManager.RINGER_MODE_NORMAL
        val player = AndroidCallTonePlayer(context)

        player.startDialTone()
        assertNotNull(player.toneGenerator)
        assertTrue(player.isPlaying)
        player.stop()
        assertNull(player.toneGenerator)
        assertFalse(player.isPlaying)

        player.startRingtone()
        assertNotNull(player.ringtone)
        assertNotNull(player.vibrator)
        assertTrue(shadowVibrator.isVibrating)
        assertTrue(player.isPlaying)
        verify(mockRingtone).play()
        player.stop()
        verify(mockRingtone).stop()
        assertNull(player.ringtone)
        assertNull(player.vibrator)
        assertFalse(shadowVibrator.isVibrating)
        assertFalse(player.isPlaying)

        player.playBusyTone()
        assertNotNull(player.toneGenerator)
        player.stop()
        assertNull(player.toneGenerator)
    }

    @Test
    fun nullContextDefaultsToNormalRingerMode() {
        val player = AndroidCallTonePlayer(null)
        assertEquals(AudioManager.RINGER_MODE_NORMAL, player.getRingerMode())

        player.startDialTone()
        assertNotNull(player.toneGenerator)
        assertTrue(player.isPlaying)
        player.stop()

        player.playBusyTone()
        assertNotNull(player.toneGenerator)
        player.stop()
    }

    @Test
    fun ringerModeChangeIsReEvaluatedOnNextRequest() {
        audioManager.ringerMode = AudioManager.RINGER_MODE_SILENT
        val player = AndroidCallTonePlayer(context)

        player.startRingtone()
        assertFalse(player.isPlaying)
        assertNull(player.ringtone)
        assertFalse(shadowVibrator.isVibrating)
        verify(mockRingtone, never()).play()

        audioManager.ringerMode = AudioManager.RINGER_MODE_NORMAL
        player.startRingtone()
        assertTrue(player.isPlaying)
        assertNotNull(player.ringtone)
        assertTrue(shadowVibrator.isVibrating)
        verify(mockRingtone).play()

        // Switching to silent and calling playBusyTone still stops active playback
        audioManager.ringerMode = AudioManager.RINGER_MODE_SILENT
        player.playBusyTone()
        verify(mockRingtone).stop()
        assertFalse(player.isPlaying)
        assertNull(player.ringtone)
        assertNull(player.toneGenerator)
        assertFalse(shadowVibrator.isVibrating)
    }

    @Implements(RingtoneManager::class)
    class ShadowTestRingtoneManager {
        companion object {
            var ringtoneToReturn: Ringtone? = null

            @JvmStatic
            @Implementation
            @Suppress("UNUSED_PARAMETER")
            fun getRingtone(
                context: Context?,
                ringtoneUri: Uri?,
            ): Ringtone? = ringtoneToReturn
        }
    }
}
