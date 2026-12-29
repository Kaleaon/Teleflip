package com.teleflip.app.media

import android.content.Context
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyFloat
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyString
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.doThrow
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowLooper
import java.io.IOException
import java.time.Duration
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@Suppress("LargeClass")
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

        // 1.0x -> 1.25x
        val speed1 = player.cyclePlaybackSpeed()
        assertEquals(1.25f, speed1, 0.001f)
        assertEquals(1.25f, player.currentSpeed, 0.001f)

        // 1.25x -> 1.5x
        val speed2 = player.cyclePlaybackSpeed()
        assertEquals(1.5f, speed2, 0.001f)
        assertEquals(1.5f, player.currentSpeed, 0.001f)

        // 1.5x -> 2.0x
        val speed3 = player.cyclePlaybackSpeed()
        assertEquals(2.0f, speed3, 0.001f)
        assertEquals(2.0f, player.currentSpeed, 0.001f)

        // 2.0x -> 1.0x
        val speed4 = player.cyclePlaybackSpeed()
        assertEquals(1.0f, speed4, 0.001f)
        assertEquals(1.0f, player.currentSpeed, 0.001f)
    }

    @Test
    fun testVoicePlayerSetPlaybackSpeed() {
        val player = VoicePlayer(dummyContext())
        player.setPlaybackSpeed(1.25f)
        assertEquals(1.25f, player.currentSpeed, 0.001f)

        player.setPlaybackSpeed(1.5f)
        assertEquals(1.5f, player.currentSpeed, 0.001f)

        player.setPlaybackSpeed(2.0f)
        assertEquals(2.0f, player.currentSpeed, 0.001f)

        player.setPlaybackSpeed(1.0f)
        assertEquals(1.0f, player.currentSpeed, 0.001f)
    }

    @Test
    fun testVoicePlayerPersistsSpeedAcrossInstances() {
        val appContext = ApplicationProvider.getApplicationContext<Context>()
        val prefs = appContext.getSharedPreferences(VoicePlayer.PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().clear().commit()

        val firstPlayer = VoicePlayer(appContext)
        assertEquals(1.0f, firstPlayer.currentSpeed, 0.001f)

        assertEquals(1.25f, firstPlayer.cyclePlaybackSpeed(), 0.001f)
        assertEquals(1.25f, prefs.getFloat(VoicePlayer.VOICE_SPEED_KEY, 0f), 0.001f)

        val secondPlayer = VoicePlayer(appContext)
        assertEquals(1.25f, secondPlayer.currentSpeed, 0.001f)

        secondPlayer.setPlaybackSpeed(2.0f)
        assertEquals(2.0f, prefs.getFloat(VoicePlayer.VOICE_SPEED_KEY, 0f), 0.001f)

        val thirdPlayer = VoicePlayer(appContext)
        assertEquals(2.0f, thirdPlayer.currentSpeed, 0.001f)
    }

    @Test
    fun testVoicePlayerInvalidSavedSpeedFallsBackToDefault() {
        val appContext = ApplicationProvider.getApplicationContext<Context>()
        val prefs = appContext.getSharedPreferences(VoicePlayer.PREFS_NAME, Context.MODE_PRIVATE)

        // Unsupported float
        prefs.edit().putFloat(VoicePlayer.VOICE_SPEED_KEY, 3.5f).commit()
        assertEquals(1.0f, VoicePlayer(appContext).currentSpeed, 0.001f)

        // NaN float
        prefs.edit().putFloat(VoicePlayer.VOICE_SPEED_KEY, Float.NaN).commit()
        assertEquals(1.0f, VoicePlayer(appContext).currentSpeed, 0.001f)

        // Corrupt preference type
        prefs.edit().putString(VoicePlayer.VOICE_SPEED_KEY, "fast").commit()
        assertEquals(1.0f, VoicePlayer(appContext).currentSpeed, 0.001f)
    }

    @Test
    fun testVoicePlayerPlaybackParamsFailurePreservesSpeedAndPreference() {
        val appContext = ApplicationProvider.getApplicationContext<Context>()
        val prefs = appContext.getSharedPreferences(VoicePlayer.PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().clear().commit()

        val player = VoicePlayer(appContext)
        val mockMediaPlayer = mock(MediaPlayer::class.java)

        // Simulate a failure when accessing/setting playbackParams
        `when`(mockMediaPlayer.playbackParams).thenThrow(IllegalStateException("Audio driver playbackParams unsupported"))

        player.mediaPlayer = mockMediaPlayer
        player.setPlaybackSpeed(1.5f)

        // Preserve chosen speed and persisted preference without throwing
        assertEquals(1.5f, player.currentSpeed, 0.001f)
        assertEquals(1.5f, prefs.getFloat(VoicePlayer.VOICE_SPEED_KEY, 0f), 0.001f)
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
        val player = directReleaseVoicePlayer()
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

    @Test
    fun testVoicePlayerCachesProgressHandler() {
        val player = VoicePlayer(dummyContext())
        val first = player.getHandler()
        val second = player.getHandler()

        assertNotNull(first)
        assertSame(first, second)
    }

    @Test
    fun testVoicePlayerStopRemovesQueuedProgressCallbacks() {
        val player = directReleaseVoicePlayer()
        val mockMediaPlayer = preparedMockMediaPlayer()
        player.mediaPlayerFactory = { mockMediaPlayer }

        var progressCalls = 0
        assertTrue(
            player.play(
                path = "/fake/stop-timer.m4a",
                onProgress = { _, _ -> progressCalls++ },
                onCompletion = {},
            ),
        )

        val preparedCaptor = ArgumentCaptor.forClass(MediaPlayer.OnPreparedListener::class.java)
        verify(mockMediaPlayer).setOnPreparedListener(preparedCaptor.capture())
        preparedCaptor.value.onPrepared(mockMediaPlayer)

        val mainLooper = ShadowLooper.shadowMainLooper()
        mainLooper.runOneTask()
        assertEquals(1, progressCalls)
        assertNotEquals(
            "Expected a 500ms delayed progress runnable to be queued",
            Duration.ZERO,
            mainLooper.nextScheduledTaskTime,
        )

        player.stop()
        assertEquals(
            "stop() must cancel all queued progress runnables",
            Duration.ZERO,
            mainLooper.nextScheduledTaskTime,
        )

        mainLooper.idleFor(Duration.ofSeconds(2))
        assertEquals(1, progressCalls)
    }

    @Test
    fun testVoicePlayerPauseRemovesQueuedProgressCallbacks() {
        val player = VoicePlayer(dummyContext())
        val mockMediaPlayer = preparedMockMediaPlayer()
        player.mediaPlayerFactory = { mockMediaPlayer }

        var progressCalls = 0
        assertTrue(
            player.play(
                path = "/fake/pause-timer.m4a",
                onProgress = { _, _ -> progressCalls++ },
                onCompletion = {},
            ),
        )

        val preparedCaptor = ArgumentCaptor.forClass(MediaPlayer.OnPreparedListener::class.java)
        verify(mockMediaPlayer).setOnPreparedListener(preparedCaptor.capture())
        preparedCaptor.value.onPrepared(mockMediaPlayer)

        val mainLooper = ShadowLooper.shadowMainLooper()
        mainLooper.runOneTask()
        assertEquals(1, progressCalls)
        assertNotEquals(
            "Expected a 500ms delayed progress runnable to be queued",
            Duration.ZERO,
            mainLooper.nextScheduledTaskTime,
        )

        player.pause()
        assertEquals(PlayerState.PAUSED, player.currentState)
        assertEquals(
            "pause() must cancel all queued progress runnables",
            Duration.ZERO,
            mainLooper.nextScheduledTaskTime,
        )

        mainLooper.idleFor(Duration.ofSeconds(2))
        assertEquals(1, progressCalls)
    }

    @Test
    fun testVoicePlayerCompletionReleasesMediaPlayerAndClearsCallbacks() {
        val player = directReleaseVoicePlayer()
        player.sdkVersion = Build.VERSION_CODES.O
        val mockAudioManager = mock(AudioManager::class.java)
        `when`(mockAudioManager.requestAudioFocus(any(AudioFocusRequest::class.java)))
            .thenReturn(AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
        player.audioManager = mockAudioManager

        val mockMediaPlayer = preparedMockMediaPlayer()
        player.mediaPlayerFactory = { mockMediaPlayer }

        val events = mutableListOf<String>()
        var stateAtCompletion: PlayerState? = null
        var mediaPlayerAtCompletion: MediaPlayer? = mockMediaPlayer
        var audioFocusAtCompletion: AudioFocusRequest? = null

        assertTrue(
            player.play(
                path = "/fake/complete.m4a",
                onProgress = { _, _ -> },
                onStateChanged = { state -> events.add("state:$state") },
                onCompletion = {
                    stateAtCompletion = player.currentState
                    mediaPlayerAtCompletion = player.mediaPlayer
                    audioFocusAtCompletion = player.audioFocusRequest
                    events.add("completion")
                },
            ),
        )

        val preparedCaptor = ArgumentCaptor.forClass(MediaPlayer.OnPreparedListener::class.java)
        val completionCaptor = ArgumentCaptor.forClass(MediaPlayer.OnCompletionListener::class.java)
        verify(mockMediaPlayer).setOnPreparedListener(preparedCaptor.capture())
        verify(mockMediaPlayer).setOnCompletionListener(completionCaptor.capture())

        preparedCaptor.value.onPrepared(mockMediaPlayer)
        val mainLooper = ShadowLooper.shadowMainLooper()
        mainLooper.runOneTask()
        assertNotEquals(Duration.ZERO, mainLooper.nextScheduledTaskTime)

        completionCaptor.value.onCompletion(mockMediaPlayer)

        assertEquals(
            "Completion must cancel queued progress runnables",
            Duration.ZERO,
            mainLooper.nextScheduledTaskTime,
        )
        assertEquals(PlayerState.COMPLETED, stateAtCompletion)
        assertNull(mediaPlayerAtCompletion)
        assertNull(audioFocusAtCompletion)
        assertNull(player.mediaPlayer)
        assertFalse(player.isActivePath("/fake/complete.m4a"))
        assertEquals(listOf("state:PLAYING", "state:COMPLETED", "completion"), events)

        verify(mockMediaPlayer).setOnPreparedListener(null)
        verify(mockMediaPlayer).setOnCompletionListener(null)
        verify(mockMediaPlayer).setOnErrorListener(null)
        verify(mockMediaPlayer, never()).stop()
        verify(mockMediaPlayer, times(1)).release()
        verify(mockAudioManager).abandonAudioFocusRequest(any(AudioFocusRequest::class.java))

        // Subsequent stop() should not double-release or notify cleared onStateChanged.
        player.stop()
        verify(mockMediaPlayer, times(1)).release()
        assertEquals(listOf("state:PLAYING", "state:COMPLETED", "completion"), events)
    }

    @Test
    fun testVoicePlayerCompletionSupportsReentrantPlayAndIgnoresStaleCallback() {
        val player = directReleaseVoicePlayer()
        val firstPlayer = preparedMockMediaPlayer()
        val secondPlayer = preparedMockMediaPlayer()
        val players = ArrayDeque(listOf(firstPlayer, secondPlayer))
        player.mediaPlayerFactory = { players.removeFirst() }

        assertTrue(
            player.play(
                path = "/fake/first.m4a",
                onCompletion = {
                    assertTrue(
                        player.play(
                            path = "/fake/second.m4a",
                            onCompletion = {},
                        ),
                    )
                },
            ),
        )

        val completionCaptor = ArgumentCaptor.forClass(MediaPlayer.OnCompletionListener::class.java)
        verify(firstPlayer).setOnCompletionListener(completionCaptor.capture())
        val firstCompletionListener = completionCaptor.value

        firstCompletionListener.onCompletion(firstPlayer)

        assertSame(secondPlayer, player.mediaPlayer)
        assertTrue(player.isActivePath("/fake/second.m4a"))
        verify(firstPlayer, times(1)).release()
        verify(secondPlayer, never()).release()

        // A stale completion callback for firstPlayer must not disturb secondPlayer.
        firstCompletionListener.onCompletion(firstPlayer)
        assertSame(secondPlayer, player.mediaPlayer)
        assertTrue(player.isActivePath("/fake/second.m4a"))
        verify(secondPlayer, never()).release()
    }

    @Test
    fun testVoicePlayerUsesApplicationContextWhenAvailableAndFallsBackWhenNull() {
        val activityContext = mock(Context::class.java)
        val appContext = mock(Context::class.java)
        val appAudioManager = mock(AudioManager::class.java)
        `when`(activityContext.applicationContext).thenReturn(appContext)
        `when`(appContext.getSystemService(Context.AUDIO_SERVICE)).thenReturn(appAudioManager)
        `when`(appAudioManager.requestAudioFocus(any(AudioFocusRequest::class.java)))
            .thenReturn(AudioManager.AUDIOFOCUS_REQUEST_GRANTED)

        val playerWithAppContext = VoicePlayer(activityContext)
        playerWithAppContext.sdkVersion = Build.VERSION_CODES.O
        assertTrue(playerWithAppContext.requestAudioFocus())
        verify(appContext).getSystemService(Context.AUDIO_SERVICE)
        verify(activityContext, never()).getSystemService(Context.AUDIO_SERVICE)

        val fallbackContext = mock(Context::class.java)
        val fallbackAudioManager = mock(AudioManager::class.java)
        `when`(fallbackContext.applicationContext).thenReturn(null)
        `when`(fallbackContext.getSystemService(Context.AUDIO_SERVICE)).thenReturn(fallbackAudioManager)
        `when`(fallbackAudioManager.requestAudioFocus(any(AudioFocusRequest::class.java)))
            .thenReturn(AudioManager.AUDIOFOCUS_REQUEST_GRANTED)

        val playerWithFallbackContext = VoicePlayer(fallbackContext)
        playerWithFallbackContext.sdkVersion = Build.VERSION_CODES.O
        assertTrue(playerWithFallbackContext.requestAudioFocus())
        verify(fallbackContext).getSystemService(Context.AUDIO_SERVICE)
    }

    @Test
    fun testVoicePlayerReleasesMediaPlayerWhenSetDataSourceThrows() {
        val player = directReleaseVoicePlayer()
        val mockMediaPlayer = mock(MediaPlayer::class.java)
        doThrow(IOException("Unreadable source")).`when`(mockMediaPlayer).setDataSource(anyString())
        player.mediaPlayerFactory = { mockMediaPlayer }

        var errorCalled = false
        val started =
            player.play(
                path = "/fake/unreadable.m4a",
                onError = { errorCalled = true },
                onCompletion = {},
            )

        assertFalse(started)
        assertTrue(errorCalled)
        assertNull(player.mediaPlayer)
        assertEquals(PlayerState.IDLE, player.currentState)
        verify(mockMediaPlayer).setOnPreparedListener(null)
        verify(mockMediaPlayer).setOnCompletionListener(null)
        verify(mockMediaPlayer).setOnErrorListener(null)
        verify(mockMediaPlayer).release()
    }

    @Test
    fun testVoicePlayerReleasesMediaPlayerWhenPrepareAsyncThrows() {
        val player = directReleaseVoicePlayer()
        val mockMediaPlayer = mock(MediaPlayer::class.java)
        doThrow(IllegalStateException("prepareAsync failed")).`when`(mockMediaPlayer).prepareAsync()
        doThrow(IllegalStateException("stop before prepared")).`when`(mockMediaPlayer).stop()
        player.mediaPlayerFactory = { mockMediaPlayer }

        var errorCalled = false
        val started =
            player.play(
                path = "/fake/prepare-fail.m4a",
                onError = { errorCalled = true },
                onCompletion = {},
            )

        assertFalse(started)
        assertTrue(errorCalled)
        assertNull(player.mediaPlayer)
        assertEquals(PlayerState.IDLE, player.currentState)
        verify(mockMediaPlayer).setOnPreparedListener(null)
        verify(mockMediaPlayer).setOnCompletionListener(null)
        verify(mockMediaPlayer).setOnErrorListener(null)
        verify(mockMediaPlayer).release()
    }

    @Test
    fun testVoicePlayerStopOffloadsBlockingStopAndReleaseToBackgroundWorker() {
        val callingThread = Thread.currentThread().name
        val simulatedIpcDelayMs = 120L

        // Baseline (before offloading): synchronous executor blocks the calling thread.
        val syncPlayer = directReleaseVoicePlayer()
        val slowSyncMediaPlayer = mock(MediaPlayer::class.java)
        doAnswer { Thread.sleep(simulatedIpcDelayMs) }.`when`(slowSyncMediaPlayer).stop()
        doAnswer { Thread.sleep(simulatedIpcDelayMs) }.`when`(slowSyncMediaPlayer).release()
        syncPlayer.mediaPlayer = slowSyncMediaPlayer

        val syncStartNs = System.nanoTime()
        syncPlayer.stop()
        val syncDurationMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - syncStartNs)
        assertTrue(
            "Expected synchronous stop/release baseline to block >= ${simulatedIpcDelayMs * 2 - 40}ms, was ${syncDurationMs}ms",
            syncDurationMs >= simulatedIpcDelayMs * 2 - 40,
        )

        // Offloaded (after): default background worker returns immediately on the calling thread.
        val asyncPlayer = VoicePlayer(dummyContext())
        val slowAsyncMediaPlayer = mock(MediaPlayer::class.java)
        val stopThread = AtomicReference<String?>()
        val releaseThread = AtomicReference<String?>()
        val events = Collections.synchronizedList(mutableListOf<String>())
        val releaseDone = CountDownLatch(1)

        doAnswer {
            stopThread.set(Thread.currentThread().name)
            events.add("stop")
            Thread.sleep(simulatedIpcDelayMs)
            null
        }.`when`(slowAsyncMediaPlayer).stop()
        doAnswer {
            releaseThread.set(Thread.currentThread().name)
            Thread.sleep(simulatedIpcDelayMs)
            events.add("release")
            releaseDone.countDown()
            null
        }.`when`(slowAsyncMediaPlayer).release()

        asyncPlayer.mediaPlayer = slowAsyncMediaPlayer

        val asyncStartNs = System.nanoTime()
        asyncPlayer.stop()
        val asyncDurationMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - asyncStartNs)

        assertTrue(
            "Expected offloaded stop() to return immediately (< ${simulatedIpcDelayMs}ms), was ${asyncDurationMs}ms",
            asyncDurationMs < simulatedIpcDelayMs,
        )
        assertEquals(PlayerState.IDLE, asyncPlayer.currentState)
        assertNull(asyncPlayer.mediaPlayer)
        verify(slowAsyncMediaPlayer).setOnPreparedListener(null)
        verify(slowAsyncMediaPlayer).setOnCompletionListener(null)
        verify(slowAsyncMediaPlayer).setOnErrorListener(null)

        assertTrue("Background release did not complete in time", releaseDone.await(5, TimeUnit.SECONDS))
        assertEquals("VoicePlayerReleaseWorker", stopThread.get())
        assertEquals("VoicePlayerReleaseWorker", releaseThread.get())
        assertNotEquals(callingThread, stopThread.get())
        assertNotEquals(callingThread, releaseThread.get())
        assertEquals(listOf("stop", "release"), events)
    }

    @Test
    fun testVoicePlayerRapidTrackSwitchesReleasePlayersInStrictFifoOrder() {
        val player = VoicePlayer(dummyContext())
        val firstPlayer = preparedMockMediaPlayer()
        val secondPlayer = preparedMockMediaPlayer()
        val thirdPlayer = preparedMockMediaPlayer()
        val players = ArrayDeque(listOf(firstPlayer, secondPlayer, thirdPlayer))
        player.mediaPlayerFactory = { players.removeFirst() }

        val firstStopEntered = CountDownLatch(1)
        val allowFirstStopToProceed = CountDownLatch(1)
        val allReleased = CountDownLatch(3)
        val events = Collections.synchronizedList(mutableListOf<String>())

        doAnswer {
            events.add("p1:stop")
            firstStopEntered.countDown()
            assertTrue(allowFirstStopToProceed.await(5, TimeUnit.SECONDS))
            null
        }.`when`(firstPlayer).stop()
        doAnswer {
            events.add("p1:release")
            allReleased.countDown()
            null
        }.`when`(firstPlayer).release()

        doAnswer {
            events.add("p2:stop")
            null
        }.`when`(secondPlayer).stop()
        doAnswer {
            events.add("p2:release")
            allReleased.countDown()
            null
        }.`when`(secondPlayer).release()

        doAnswer {
            events.add("p3:stop")
            null
        }.`when`(thirdPlayer).stop()
        doAnswer {
            events.add("p3:release")
            allReleased.countDown()
            null
        }.`when`(thirdPlayer).release()

        assertTrue(player.play(path = "/fake/track1.m4a", onCompletion = {}))
        assertTrue(player.play(path = "/fake/track2.m4a", onCompletion = {}))
        assertTrue("Expected first player teardown to start on worker", firstStopEntered.await(5, TimeUnit.SECONDS))
        assertTrue(player.play(path = "/fake/track3.m4a", onCompletion = {}))
        player.stop()

        allowFirstStopToProceed.countDown()
        assertTrue("Expected all three players to finish releasing", allReleased.await(5, TimeUnit.SECONDS))
        assertEquals(
            listOf("p1:stop", "p1:release", "p2:stop", "p2:release", "p3:stop", "p3:release"),
            events,
        )
    }

    @Test
    fun testVoicePlayerBackgroundReleaseHandlesStopAndReleaseExceptions() {
        val player = VoicePlayer(dummyContext())
        val failingPlayer = mock(MediaPlayer::class.java)
        val healthyPlayer = mock(MediaPlayer::class.java)
        val failingReleaseCalled = CountDownLatch(1)
        val healthyReleaseCalled = CountDownLatch(1)

        doThrow(IllegalStateException("stop failed")).`when`(failingPlayer).stop()
        doAnswer {
            failingReleaseCalled.countDown()
            throw RuntimeException("release failed")
        }.`when`(failingPlayer).release()

        doAnswer {
            healthyReleaseCalled.countDown()
            null
        }.`when`(healthyPlayer).release()

        player.mediaPlayer = failingPlayer
        player.stop()

        player.mediaPlayer = healthyPlayer
        player.stop()

        assertTrue("release() must still be called after stop() throws", failingReleaseCalled.await(5, TimeUnit.SECONDS))
        assertTrue("Worker must continue processing tasks after release() throws", healthyReleaseCalled.await(5, TimeUnit.SECONDS))
        verify(healthyPlayer).stop()
        verify(healthyPlayer).release()
    }

    @Test
    fun testVoicePlayerFallsBackToSynchronousReleaseWhenExecutorRejects() {
        val player = VoicePlayer(dummyContext())
        val callingThread = Thread.currentThread().name
        val stopThread = AtomicReference<String?>()
        val releaseThread = AtomicReference<String?>()

        player.releaseExecutor = Executor { throw RejectedExecutionException("executor shut down") }

        val mockMediaPlayer = mock(MediaPlayer::class.java)
        doAnswer {
            stopThread.set(Thread.currentThread().name)
            null
        }.`when`(mockMediaPlayer).stop()
        doAnswer {
            releaseThread.set(Thread.currentThread().name)
            null
        }.`when`(mockMediaPlayer).release()

        player.mediaPlayer = mockMediaPlayer
        player.stop()

        assertNull(player.mediaPlayer)
        assertEquals(PlayerState.IDLE, player.currentState)
        assertEquals(callingThread, stopThread.get())
        assertEquals(callingThread, releaseThread.get())
        verify(mockMediaPlayer).setOnPreparedListener(null)
        verify(mockMediaPlayer).setOnCompletionListener(null)
        verify(mockMediaPlayer).setOnErrorListener(null)
        verify(mockMediaPlayer).stop()
        verify(mockMediaPlayer).release()
    }

    @Test
    fun testVoicePlayerCompletionOffloadsReleaseWithoutCallingStop() {
        val player = VoicePlayer(dummyContext())
        val callingThread = Thread.currentThread().name
        val mockMediaPlayer = preparedMockMediaPlayer()
        val releaseThread = AtomicReference<String?>()
        val releaseDone = CountDownLatch(1)

        doAnswer {
            releaseThread.set(Thread.currentThread().name)
            releaseDone.countDown()
            null
        }.`when`(mockMediaPlayer).release()

        player.mediaPlayerFactory = { mockMediaPlayer }

        var completionCalled = false
        assertTrue(
            player.play(
                path = "/fake/async-complete.m4a",
                onCompletion = { completionCalled = true },
            ),
        )

        val completionCaptor = ArgumentCaptor.forClass(MediaPlayer.OnCompletionListener::class.java)
        verify(mockMediaPlayer).setOnCompletionListener(completionCaptor.capture())

        completionCaptor.value.onCompletion(mockMediaPlayer)

        assertTrue(completionCalled)
        assertEquals(PlayerState.COMPLETED, player.currentState)
        assertNull(player.mediaPlayer)
        verify(mockMediaPlayer).setOnPreparedListener(null)
        verify(mockMediaPlayer).setOnCompletionListener(null)
        verify(mockMediaPlayer).setOnErrorListener(null)

        assertTrue("Expected completion release on background worker", releaseDone.await(5, TimeUnit.SECONDS))
        assertEquals("VoicePlayerReleaseWorker", releaseThread.get())
        assertNotEquals(callingThread, releaseThread.get())
        verify(mockMediaPlayer, never()).stop()
    }

    private fun directReleaseVoicePlayer(context: Context = dummyContext()): VoicePlayer =
        VoicePlayer(context).apply {
            releaseExecutor = Executor { runnable -> runnable.run() }
        }

    private fun preparedMockMediaPlayer(): MediaPlayer {
        val mockMediaPlayer = mock(MediaPlayer::class.java)
        val mockParams = mock(PlaybackParams::class.java)
        `when`(mockMediaPlayer.isPlaying).thenReturn(true)
        `when`(mockMediaPlayer.playbackParams).thenReturn(mockParams)
        `when`(mockParams.setSpeed(anyFloat())).thenReturn(mockParams)
        `when`(mockMediaPlayer.currentPosition).thenReturn(1_000)
        `when`(mockMediaPlayer.duration).thenReturn(10_000)
        return mockMediaPlayer
    }

    private fun dummyContext(): Context {
        return mock(Context::class.java)
    }
}
