package com.teleflip.app.media

import android.content.Context
import android.content.SharedPreferences
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.teleflip.app.IdleTimeoutExecutors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import java.util.concurrent.RejectedExecutionException

enum class PlayerState { IDLE, PLAYING, PAUSED, COMPLETED, ERROR }

class VoicePlayer(context: Context) {
    companion object {
        internal const val PREFS_NAME = "teleflip_prefs"
        internal const val VOICE_SPEED_KEY = "voice_playback_speed"
        internal val PLAYBACK_SPEED_STEPS = listOf(1.0f, 1.25f, 1.5f, 2.0f)
        private const val DEFAULT_SPEED = 1.0f
    }

    private val appContext: Context = context.applicationContext ?: context
    private val prefs: SharedPreferences? =
        try {
            appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        } catch (_: Exception) {
            null
        }
    private val tag = "VoicePlayer"
    internal var mediaPlayer: MediaPlayer? = null
    internal var mediaPlayerFactory: () -> MediaPlayer = { MediaPlayer() }
    internal var releaseExecutor: Executor = sharedReleaseExecutor
    private var currentPlayingPath: String? = null

    var currentState: PlayerState = PlayerState.IDLE
        private set

    private var progressHandler: Handler? = null
    private var progressRunnable: Runnable? = null
    private var currentOnStateChanged: ((PlayerState) -> Unit)? = null
    private var currentOnProgress: ((currentMs: Int, totalMs: Int) -> Unit)? = null

    internal var audioManager: AudioManager? = null
    private val activeAudioManager: AudioManager?
        get() = audioManager ?: (appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager)

    internal var audioFocusRequest: AudioFocusRequest? = null
    internal var sdkVersion: Int = Build.VERSION.SDK_INT

    internal val audioFocusChangeListener =
        AudioManager.OnAudioFocusChangeListener { focusChange ->
            when (focusChange) {
                AudioManager.AUDIOFOCUS_LOSS -> {
                    stop()
                }
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK,
                -> {
                    pause()
                }
            }
        }

    internal fun requestAudioFocus(): Boolean {
        val am = activeAudioManager ?: return true
        return try {
            if (sdkVersion >= Build.VERSION_CODES.O) {
                val focusRequest =
                    AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                        .setAudioAttributes(
                            AudioAttributes.Builder()
                                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                                .setUsage(AudioAttributes.USAGE_MEDIA)
                                .build(),
                        )
                        .setOnAudioFocusChangeListener(audioFocusChangeListener)
                        .build()
                audioFocusRequest = focusRequest
                am.requestAudioFocus(focusRequest) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            } else {
                @Suppress("DEPRECATION")
                val res =
                    am.requestAudioFocus(
                        audioFocusChangeListener,
                        AudioManager.STREAM_MUSIC,
                        AudioManager.AUDIOFOCUS_GAIN_TRANSIENT,
                    )
                res == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            }
        } catch (e: Exception) {
            Log.e(tag, "Error requesting audio focus: ${e.message}")
            false
        }
    }

    internal fun abandonAudioFocus() {
        val am = activeAudioManager ?: return
        try {
            if (sdkVersion >= Build.VERSION_CODES.O) {
                val req = audioFocusRequest
                if (req != null) {
                    am.abandonAudioFocusRequest(req)
                    audioFocusRequest = null
                }
            } else {
                @Suppress("DEPRECATION")
                am.abandonAudioFocus(audioFocusChangeListener)
            }
        } catch (e: Exception) {
            Log.e(tag, "Error abandoning audio focus: ${e.message}")
        }
    }

    var currentSpeed: Float = loadSavedSpeed()
        private set

    private fun loadSavedSpeed(): Float {
        val saved =
            try {
                prefs?.getFloat(VOICE_SPEED_KEY, DEFAULT_SPEED)
            } catch (_: Exception) {
                null
            }
        return if (saved != null && saved in PLAYBACK_SPEED_STEPS) saved else DEFAULT_SPEED
    }

    private fun saveSpeed(speed: Float) {
        if (speed !in PLAYBACK_SPEED_STEPS) return
        try {
            prefs?.edit()?.putFloat(VOICE_SPEED_KEY, speed)?.apply()
        } catch (e: Exception) {
            Log.e(tag, "Failed to persist playback speed: ${e.message}")
        }
    }

    fun cyclePlaybackSpeed(): Float {
        val currentIdx = PLAYBACK_SPEED_STEPS.indexOfFirst { it == currentSpeed }
        val nextIdx = if (currentIdx in PLAYBACK_SPEED_STEPS.indices) (currentIdx + 1) % PLAYBACK_SPEED_STEPS.size else 0
        currentSpeed = PLAYBACK_SPEED_STEPS[nextIdx]
        saveSpeed(currentSpeed)
        applyPlaybackSpeed()
        return currentSpeed
    }

    fun setPlaybackSpeed(speed: Float) {
        val validated = if (speed in PLAYBACK_SPEED_STEPS) speed else DEFAULT_SPEED
        currentSpeed = validated
        saveSpeed(validated)
        applyPlaybackSpeed()
    }

    internal fun applyPlaybackSpeed() {
        val player = mediaPlayer ?: return
        try {
            val params = player.playbackParams
            player.playbackParams = params.setSpeed(currentSpeed)
        } catch (e: Exception) {
            Log.e(tag, "Failed to set playback params speed: ${e.message}")
        }
    }

    internal fun getHandler(): Handler? {
        progressHandler?.let { return it }
        return try {
            val looper = Looper.getMainLooper()
            if (looper != null) Handler(looper).also { progressHandler = it } else null
        } catch (_: Throwable) {
            null
        }
    }

    private fun startProgressTimer(onProgress: ((currentMs: Int, totalMs: Int) -> Unit)?) {
        stopProgressTimer()
        if (onProgress == null) return
        val h = getHandler() ?: return
        val runnable =
            object : Runnable {
                override fun run() {
                    val player = mediaPlayer
                    if (player != null && player.isPlaying) {
                        try {
                            val current = player.currentPosition
                            val total = player.duration
                            onProgress.invoke(current, total)
                        } catch (e: Exception) {
                            Log.e(tag, "Error reading progress: ${e.message}")
                        }
                        if (progressRunnable === this) {
                            h.postDelayed(this, 500L)
                        }
                    }
                }
            }
        progressRunnable = runnable
        h.post(runnable)
    }

    private fun stopProgressTimer() {
        val runnable = progressRunnable
        if (runnable != null) {
            getHandler()?.removeCallbacks(runnable)
            progressRunnable = null
        }
    }

    fun play(
        path: String,
        onProgress: ((currentMs: Int, totalMs: Int) -> Unit)? = null,
        onStateChanged: ((PlayerState) -> Unit)? = null,
        onError: (() -> Unit)? = null,
        onCompletion: () -> Unit,
    ): Boolean {
        val resolvedPath = com.teleflip.app.storage.FallbackMediaResolver.resolvePath(appContext, path) ?: path
        val fileExists = File(resolvedPath).exists()
        return playResolved(
            originalPath = path,
            resolvedPath = resolvedPath,
            fileExists = fileExists,
            onProgress = onProgress,
            onStateChanged = onStateChanged,
            onError = onError,
            onCompletion = onCompletion,
        )
    }

    suspend fun playAsync(
        path: String,
        onProgress: ((currentMs: Int, totalMs: Int) -> Unit)? = null,
        onStateChanged: ((PlayerState) -> Unit)? = null,
        onError: (() -> Unit)? = null,
        onCompletion: () -> Unit,
    ): Boolean {
        val (resolvedPath, fileExists) =
            withContext(Dispatchers.IO) {
                val resolved = com.teleflip.app.storage.FallbackMediaResolver.resolvePathAsync(appContext, path) ?: path
                resolved to File(resolved).exists()
            }
        return withContext(Dispatchers.Main.immediate) {
            playResolved(
                originalPath = path,
                resolvedPath = resolvedPath,
                fileExists = fileExists,
                onProgress = onProgress,
                onStateChanged = onStateChanged,
                onError = onError,
                onCompletion = onCompletion,
            )
        }
    }

    internal fun playResolved(
        originalPath: String,
        resolvedPath: String,
        fileExists: Boolean,
        onProgress: ((currentMs: Int, totalMs: Int) -> Unit)? = null,
        onStateChanged: ((PlayerState) -> Unit)? = null,
        onError: (() -> Unit)? = null,
        onCompletion: () -> Unit,
    ): Boolean {
        try {
            stop()
            currentOnStateChanged = onStateChanged
            currentOnProgress = onProgress
            val file = File(resolvedPath)
            val player = mediaPlayerFactory()
            mediaPlayer = player
            player.apply {
                if (fileExists) {
                    setDataSource(appContext, Uri.fromFile(file))
                } else {
                    setDataSource(resolvedPath)
                }
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .build(),
                )
                setOnPreparedListener { mp ->
                    try {
                        if (!requestAudioFocus()) {
                            Log.e(tag, "Audio focus request denied")
                            currentState = PlayerState.ERROR
                            onStateChanged?.invoke(PlayerState.ERROR)
                            stop()
                            onError?.invoke()
                            return@setOnPreparedListener
                        }
                        mp.start()
                        applyPlaybackSpeed()
                        currentState = PlayerState.PLAYING
                        onStateChanged?.invoke(PlayerState.PLAYING)
                        startProgressTimer(onProgress)
                    } catch (e: Exception) {
                        Log.e(tag, "Failed to start playback after prepare: ${e.message}")
                        currentState = PlayerState.ERROR
                        onStateChanged?.invoke(PlayerState.ERROR)
                        stop()
                        onError?.invoke()
                    }
                }
                setOnCompletionListener { mp ->
                    if (mediaPlayer !== mp) {
                        releaseMediaPlayer(mp, stopBeforeRelease = false)
                        return@setOnCompletionListener
                    }
                    stopProgressTimer()
                    mediaPlayer = null
                    currentPlayingPath = null
                    currentOnProgress = null
                    currentOnStateChanged = null
                    releaseMediaPlayer(mp, stopBeforeRelease = false)
                    currentState = PlayerState.COMPLETED
                    onStateChanged?.invoke(PlayerState.COMPLETED)
                    abandonAudioFocus()
                    onCompletion()
                }
                setOnErrorListener { _, what, extra ->
                    Log.e(tag, "MediaPlayer error: what=$what, extra=$extra")
                    stopProgressTimer()
                    currentState = PlayerState.ERROR
                    onStateChanged?.invoke(PlayerState.ERROR)
                    stop()
                    onError?.invoke()
                    true
                }
                prepareAsync()
            }

            currentPlayingPath = originalPath
            return true
        } catch (e: Exception) {
            Log.e(tag, "Failed to initiate voice note playback: ${e.message}")
            stopProgressTimer()
            currentState = PlayerState.ERROR
            onStateChanged?.invoke(PlayerState.ERROR)
            stop()
            onError?.invoke()
            return false
        }
    }

    fun pause() {
        val player = mediaPlayer
        if (player != null && player.isPlaying) {
            try {
                player.pause()
                stopProgressTimer()
                currentState = PlayerState.PAUSED
                currentOnStateChanged?.invoke(PlayerState.PAUSED)
                abandonAudioFocus()
            } catch (e: Exception) {
                Log.e(tag, "Error pausing mediaPlayer: ${e.message}")
            }
        }
    }

    /**
     * Resume a paused voice note from where it left off. MediaPlayer keeps
     * the position across pause(), so start() continues mid-message instead
     * of restarting from zero. Returns false when there is nothing paused
     * (or audio focus is refused) and the state stays PAUSED.
     */
    fun resume(): Boolean {
        val player = mediaPlayer ?: return false
        if (currentState != PlayerState.PAUSED) return false
        return try {
            if (!requestAudioFocus()) {
                Log.e(tag, "Audio focus request denied on resume")
                return false
            }
            player.start()
            applyPlaybackSpeed()
            currentState = PlayerState.PLAYING
            currentOnStateChanged?.invoke(PlayerState.PLAYING)
            startProgressTimer(currentOnProgress)
            true
        } catch (e: Exception) {
            Log.e(tag, "Failed to resume playback: ${e.message}")
            false
        }
    }

    /**
     * Seek the playing or paused voice/audio note by [deltaMs] (±5000 from
     * the `4`/`6` keys, phase110 step 1). Returns the new position in ms,
     * or -1 when there is nothing seekable (no player, or the state is
     * IDLE/COMPLETED/ERROR). The position clamps at 0 and at the duration
     * ([seekTarget]); `resume()` still never seeks.
     */
    fun seekBy(deltaMs: Int): Int {
        val player = mediaPlayer ?: return -1
        if (currentState != PlayerState.PLAYING && currentState != PlayerState.PAUSED) return -1
        return try {
            val target = seekTarget(player.currentPosition, player.duration, deltaMs)
            player.seekTo(target)
            target
        } catch (e: Exception) {
            Log.e(tag, "Error seeking mediaPlayer: ${e.message}")
            -1
        }
    }

    fun stop() {
        abandonAudioFocus()
        stopProgressTimer()
        val player = mediaPlayer
        mediaPlayer = null
        currentPlayingPath = null
        currentOnProgress = null

        if (currentState != PlayerState.IDLE) {
            currentState = PlayerState.IDLE
            currentOnStateChanged?.invoke(PlayerState.IDLE)
        }
        currentOnStateChanged = null

        if (player != null) {
            releaseMediaPlayer(player, stopBeforeRelease = true)
        }
    }

    private fun releaseMediaPlayer(
        player: MediaPlayer,
        stopBeforeRelease: Boolean,
    ) {
        try {
            player.setOnPreparedListener(null)
            player.setOnCompletionListener(null)
            player.setOnErrorListener(null)
        } catch (e: Exception) {
            Log.e(tag, "Error clearing mediaPlayer listeners: ${e.message}")
        }

        val releaseTask = Runnable { stopAndReleaseMediaPlayer(player, stopBeforeRelease) }
        try {
            releaseExecutor.execute(releaseTask)
        } catch (e: RejectedExecutionException) {
            Log.e(tag, "Release executor rejected teardown; releasing synchronously: ${e.message}")
            releaseTask.run()
        }
    }

    private fun stopAndReleaseMediaPlayer(
        player: MediaPlayer,
        stopBeforeRelease: Boolean,
    ) {
        try {
            if (stopBeforeRelease) {
                player.stop()
            }
        } catch (e: Exception) {
            Log.e(tag, "Error stopping mediaPlayer: ${e.message}")
        } finally {
            try {
                player.release()
            } catch (e: Exception) {
                Log.e(tag, "Error releasing mediaPlayer: ${e.message}")
            }
        }
    }

    fun isPlayingPath(path: String): Boolean = currentPlayingPath == path && mediaPlayer != null && currentState == PlayerState.PLAYING

    fun isPausedPath(path: String): Boolean = currentPlayingPath == path && mediaPlayer != null && currentState == PlayerState.PAUSED

    /** Playing or paused on this path — the player still holds the file. */
    fun isActivePath(path: String): Boolean = currentPlayingPath == path && mediaPlayer != null

    companion object {
        private val sharedReleaseExecutor: ExecutorService =
            IdleTimeoutExecutors.newSingleThreadExecutor("VoicePlayerReleaseWorker")
    }
}
