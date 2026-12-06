package com.teleflip.app.media

import android.content.Context
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.os.Build
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyFloat
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class VoicePlayerTest {
    @Test
    fun testVoicePlayerInitialStateAndSafeStop() {
        val player = VoicePlayer(dummyContext())
        assertEquals(PlayerState.IDLE, player.currentState)
        assertFalse("VoicePlayer should not be playing initially", player.isPlayingPath("/fake/path.m4a"))

        player.stop()
        assertEquals(PlayerState.IDLE, player.currentState)
        assertFalse("VoicePlayer should remain idle after stop", player.isPlayingPath("/fake/path.m4a"))
    }

    @Test
    fun testVoicePlayerSpeedCyclingSequence() {
        val player = VoicePlayer(dummyContext())
        assertEquals(1.0f, player.currentSpeed, 0.001f)

        // 1.0x -> 1.5x
        val speed1 = player.cyclePlaybackSpeed()
        assertEquals(1.5f, speed1, 0.001f)
        assertEquals(1.5f, player.currentSpeed, 0.001f)

        // 1.5x -> 2.0x
        val speed2 = player.cyclePlaybackSpeed()
        assertEquals(2.0f, speed2, 0.001f)
        assertEquals(2.0f, player.currentSpeed, 0.001f)

        // 2.0x -> 1.0x
        val speed3 = player.cyclePlaybackSpeed()
        assertEquals(1.0f, speed3, 0.001f)
        assertEquals(1.0f, player.currentSpeed, 0.001f)
    }

    @Test
    fun testVoicePlayerSetPlaybackSpeed() {
        val player = VoicePlayer(dummyContext())
        player.setPlaybackSpeed(1.5f)
        assertEquals(1.5f, player.currentSpeed, 0.001f)

        player.setPlaybackSpeed(2.0f)
        assertEquals(2.0f, player.currentSpeed, 0.001f)

        player.setPlaybackSpeed(1.0f)
        assertEquals(1.0f, player.currentSpeed, 0.001f)
    }

    @Test
    fun testVoicePlayerPlaybackParamsFallbackOnFailure() {
        val player = VoicePlayer(dummyContext())
        val mockMediaPlayer = mock(MediaPlayer::class.java)

        // Simulate a failure when accessing/setting playbackParams
        `when`(mockMediaPlayer.playbackParams).thenThrow(IllegalStateException("Audio driver playbackParams unsupported"))

        player.mediaPlayer = mockMediaPlayer
        player.setPlaybackSpeed(1.5f)

        // Verify fallback to 1.0f without throwing exception
        assertEquals(1.0f, player.currentSpeed, 0.001f)
    }

    @Test
    fun testVoicePlayerRequestsAudioFocusApi26Plus() {
        val player = VoicePlayer(dummyContext())
        player.sdkVersion = Build.VERSION_CODES.O
        val mockAudioManager = mock(AudioManager::class.java)
        player.audioManager = mockAudioManager
        `when`(mockAudioManager.requestAudioFocus(any(AudioFocusRequest::class.java)))
            .thenReturn(AudioManager.AUDIOFOCUS_REQUEST_GRANTED)

        val granted = player.requestAudioFocus()
        assertTrue(granted)
        verify(mockAudioManager).requestAudioFocus(any(AudioFocusRequest::class.java))
    }

    @Test
    fun testVoicePlayerRequestsAudioFocusLegacyApi() {
        val player = VoicePlayer(dummyContext())
        player.sdkVersion = Build.VERSION_CODES.M
        val mockAudioManager = mock(AudioManager::class.java)
        player.audioManager = mockAudioManager
        `when`(
            mockAudioManager.requestAudioFocus(
                eq(player.audioFocusChangeListener),
                eq(AudioManager.STREAM_MUSIC),
                eq(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT),
            ),
        ).thenReturn(AudioManager.AUDIOFOCUS_REQUEST_GRANTED)

        val granted = player.requestAudioFocus()
        assertTrue(granted)
        verify(mockAudioManager).requestAudioFocus(
            eq(player.audioFocusChangeListener),
            eq(AudioManager.STREAM_MUSIC),
            eq(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT),
        )
    }

    @Test
    fun testVoicePlayerHandlesAudioFocusDenied() {
        val player = VoicePlayer(dummyContext())
        player.sdkVersion = Build.VERSION_CODES.O
        val mockAudioManager = mock(AudioManager::class.java)
        player.audioManager = mockAudioManager
        `when`(mockAudioManager.requestAudioFocus(any(AudioFocusRequest::class.java)))
            .thenReturn(AudioManager.AUDIOFOCUS_REQUEST_FAILED)

        val granted = player.requestAudioFocus()
        assertFalse(granted)
    }

    @Test
    fun testVoicePlayerAbandonsAudioFocusApi26Plus() {
        val player = VoicePlayer(dummyContext())
        player.sdkVersion = Build.VERSION_CODES.O
        val mockAudioManager = mock(AudioManager::class.java)
        player.audioManager = mockAudioManager
        `when`(mockAudioManager.requestAudioFocus(any(AudioFocusRequest::class.java)))
            .thenReturn(AudioManager.AUDIOFOCUS_REQUEST_GRANTED)

        player.requestAudioFocus()
        val focusReq = player.audioFocusRequest
        player.abandonAudioFocus()

        verify(mockAudioManager).abandonAudioFocusRequest(focusReq!!)
        assertNull(player.audioFocusRequest)
    }

    @Test
    fun testVoicePlayerAbandonsAudioFocusLegacyApi() {
        val player = VoicePlayer(dummyContext())
        player.sdkVersion = Build.VERSION_CODES.M
        val mockAudioManager = mock(AudioManager::class.java)
        player.audioManager = mockAudioManager

        player.abandonAudioFocus()

        verify(mockAudioManager).abandonAudioFocus(player.audioFocusChangeListener)
    }

    @Test
    fun testVoicePlayerHandlesFocusLossCallbacks() {
        val player = VoicePlayer(dummyContext())
        val mockMediaPlayer = mock(MediaPlayer::class.java)
        `when`(mockMediaPlayer.isPlaying).thenReturn(true)
        player.mediaPlayer = mockMediaPlayer

        // 1. Transient focus loss -> PAUSED
        player.audioFocusChangeListener.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        verify(mockMediaPlayer).pause()
        assertEquals(PlayerState.PAUSED, player.currentState)

        // 2. Permanent focus loss -> IDLE
        player.mediaPlayer = mockMediaPlayer
        player.audioFocusChangeListener.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS)
        verify(mockMediaPlayer).stop()
        assertEquals(PlayerState.IDLE, player.currentState)
    }

    @Test
    fun testVoicePlayerPauseThenResumeKeepsPosition() {
        val player = VoicePlayer(dummyContext())
        val mockMediaPlayer = mock(MediaPlayer::class.java)
        `when`(mockMediaPlayer.isPlaying).thenReturn(true)
        val mockParams = mock(PlaybackParams::class.java)
        `when`(mockMediaPlayer.playbackParams).thenReturn(mockParams)
        `when`(mockParams.setSpeed(anyFloat())).thenReturn(mockParams)
        player.mediaPlayer = mockMediaPlayer

        player.pause()
        assertEquals(PlayerState.PAUSED, player.currentState)
        verify(mockMediaPlayer).pause()

        // Resume continues from the paused position: start() with no seek,
        // so the note picks up where it left off instead of restarting.
        assertTrue(player.resume())
        verify(mockMediaPlayer).start()
        verify(mockMediaPlayer, never()).seekTo(anyInt())
        assertEquals(PlayerState.PLAYING, player.currentState)
    }

    @Test
    fun testVoicePlayerSeekByFromPlayingMovesPosition() {
        val player = VoicePlayer(dummyContext())
        val mockMediaPlayer = mock(MediaPlayer::class.java)
        `when`(mockMediaPlayer.isPlaying).thenReturn(true)
        val mockParams = mock(PlaybackParams::class.java)
        `when`(mockMediaPlayer.playbackParams).thenReturn(mockParams)
        `when`(mockParams.setSpeed(anyFloat())).thenReturn(mockParams)
        `when`(mockMediaPlayer.currentPosition).thenReturn(83_000)
        `when`(mockMediaPlayer.duration).thenReturn(296_000)
        player.mediaPlayer = mockMediaPlayer

        // Reach PLAYING the same way the pause/resume test does.
        player.pause()
        assertTrue(player.resume())

        // The mocked position stays stubbed at 83_000, so each seek
        // computes from there rather than from the previous target.
        assertEquals(88_000, player.seekBy(5_000))
        verify(mockMediaPlayer).seekTo(88_000)
        assertEquals(78_000, player.seekBy(-5_000))
        verify(mockMediaPlayer).seekTo(78_000)
    }

    @Test
    fun testVoicePlayerSeekByFromPausedWorks() {
        val player = VoicePlayer(dummyContext())
        val mockMediaPlayer = mock(MediaPlayer::class.java)
        `when`(mockMediaPlayer.isPlaying).thenReturn(true)
        `when`(mockMediaPlayer.currentPosition).thenReturn(83_000)
        `when`(mockMediaPlayer.duration).thenReturn(296_000)
        player.mediaPlayer = mockMediaPlayer

        player.pause()
        assertEquals(PlayerState.PAUSED, player.currentState)

        assertEquals(88_000, player.seekBy(5_000))
        verify(mockMediaPlayer).seekTo(88_000)
    }

    @Test
    fun testVoicePlayerSeekByWithNothingSeekableReturnsMinusOne() {
        val player = VoicePlayer(dummyContext())
        // No player at all.
        assertEquals(-1, player.seekBy(5_000))

        // Player attached but IDLE: the state guard (PLAYING/PAUSED
        // only) covers IDLE here, and COMPLETED/ERROR take the same
        // branch — one guard, one return.
        val mockMediaPlayer = mock(MediaPlayer::class.java)
        player.mediaPlayer = mockMediaPlayer
        assertEquals(-1, player.seekBy(5_000))
        verify(mockMediaPlayer, never()).seekTo(anyInt())
    }

    @Test
    fun testVoicePlayerSeekByClampsAtBothEnds() {
        val player = VoicePlayer(dummyContext())
        val mockMediaPlayer = mock(MediaPlayer::class.java)
        `when`(mockMediaPlayer.isPlaying).thenReturn(true)
        val mockParams = mock(PlaybackParams::class.java)
        `when`(mockMediaPlayer.playbackParams).thenReturn(mockParams)
        `when`(mockParams.setSpeed(anyFloat())).thenReturn(mockParams)
        `when`(mockMediaPlayer.currentPosition).thenReturn(295_000)
        `when`(mockMediaPlayer.duration).thenReturn(296_000)
        player.mediaPlayer = mockMediaPlayer

        player.pause()
        assertTrue(player.resume())

        assertEquals(296_000, player.seekBy(5_000))
        verify(mockMediaPlayer).seekTo(296_000)

        `when`(mockMediaPlayer.currentPosition).thenReturn(2_000)
        assertEquals(0, player.seekBy(-5_000))
        verify(mockMediaPlayer).seekTo(0)
    }

    @Test
    fun testVoicePlayerSeekByWithUnknownDurationClampsOnlyAtStart() {
        val player = VoicePlayer(dummyContext())
        val mockMediaPlayer = mock(MediaPlayer::class.java)
        `when`(mockMediaPlayer.isPlaying).thenReturn(true)
        val mockParams = mock(PlaybackParams::class.java)
        `when`(mockMediaPlayer.playbackParams).thenReturn(mockParams)
        `when`(mockParams.setSpeed(anyFloat())).thenReturn(mockParams)
        `when`(mockMediaPlayer.currentPosition).thenReturn(83_000)
        `when`(mockMediaPlayer.duration).thenReturn(0)
        player.mediaPlayer = mockMediaPlayer

        player.pause()
        assertTrue(player.resume())

        assertEquals(88_000, player.seekBy(5_000))
        verify(mockMediaPlayer).seekTo(88_000)
    }

    @Test
    fun testVoicePlayerResumeWithNothingPausedReturnsFalse() {
        val player = VoicePlayer(dummyContext())
        assertFalse(player.resume())
        assertEquals(PlayerState.IDLE, player.currentState)

        // Paused state but no player left (stopped underneath): still false.
        val mockMediaPlayer = mock(MediaPlayer::class.java)
        `when`(mockMediaPlayer.isPlaying).thenReturn(true)
        player.mediaPlayer = mockMediaPlayer
        player.pause()
        assertEquals(PlayerState.PAUSED, player.currentState)
        player.mediaPlayer = null
        assertFalse(player.resume())
        assertEquals(PlayerState.PAUSED, player.currentState)
    }

    @Test
    fun testVoicePlayerFocusLossPauseThenResume() {
        val player = VoicePlayer(dummyContext())
        val mockMediaPlayer = mock(MediaPlayer::class.java)
        `when`(mockMediaPlayer.isPlaying).thenReturn(true)
        val mockParams = mock(PlaybackParams::class.java)
        `when`(mockMediaPlayer.playbackParams).thenReturn(mockParams)
        `when`(mockParams.setSpeed(anyFloat())).thenReturn(mockParams)
        player.mediaPlayer = mockMediaPlayer

        // Transient focus loss pauses (as before); the next tap resumes
        // from the same spot instead of the toggle stopping the note.
        player.audioFocusChangeListener.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        assertEquals(PlayerState.PAUSED, player.currentState)

        assertTrue(player.resume())
        verify(mockMediaPlayer).start()
        assertEquals(PlayerState.PLAYING, player.currentState)
    }

    @Test
    fun testVoicePlayerPausedPathIsNotPlayingPath() {
        val player = VoicePlayer(dummyContext())
        val mockMediaPlayer = mock(MediaPlayer::class.java)
        `when`(mockMediaPlayer.isPlaying).thenReturn(true)
        player.mediaPlayer = mockMediaPlayer

        // No path is loaded, so neither query matches anything.
        assertFalse(player.isPlayingPath("/fake/path.m4a"))
        assertFalse(player.isPausedPath("/fake/path.m4a"))
        assertFalse(player.isActivePath("/fake/path.m4a"))
    }

    private fun dummyContext(): Context {
        return mock(Context::class.java)
    }
}
