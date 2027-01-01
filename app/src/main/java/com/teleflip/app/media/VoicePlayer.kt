package com.teleflip.app.media

import android.content.Context
import android.content.SharedPreferences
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
        internal const val ROUTE_SWITCH_REWIND_MS = 1000
        private val sharedReleaseExecutor: ExecutorService =
            IdleTimeoutExecutors.newSingleThreadExecutor("VoicePlayerReleaseWorker")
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
    private var currentResolvedPath: String? = null
    private var currentFileExists: Boolean = false
    private var pendingInitialRoute: VoiceOutputRoute? = null

    var currentState: PlayerState = PlayerState.IDLE
        private set

    var currentOutputRoute: VoiceOutputRoute = VoiceOutputRoute.SPEAKER
        private set

    private var progressHandler: Handler? = null
    private var progressRunnable: Runnable? = null
    private var currentOnStateChanged: ((PlayerState) -> Unit)? = null
    private var currentOnProgress: ((currentMs: Int, totalMs: Int) -> Unit)? = null
    private var currentOnError: (() -> Unit)? = null
    private var currentOnCompletion: (() -> Unit)? = null
    private var onOutputRouteChanged: ((VoiceOutputRoute) -> Unit)? = null

    internal var audioManager: AudioManager? = null
    private val activeAudioManager: AudioManager?
        get() = audioManager ?: (appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager)

    internal var audioFocusRequest: AudioFocusRequest? = null
    internal var sdkVersion: Int = Build.VERSION.SDK_INT

    internal val routeController: VoiceAudioRouteController =
        VoiceAudioRouteController(
            context = appContext,
            audioManagerProvider = { activeAudioManager },
            sdkVersionProvider = { sdkVersion },
        )

    fun setOnOutputRouteChangedListener(listener: ((VoiceOutputRoute) -> Unit)?) {
        onOutputRouteChanged = listener
    }

    fun isExternalAudioDeviceConnected(): Boolean = routeController.isExternalAudioDeviceConnected()

    fun refreshProximitySensorState() {
        if (currentState == PlayerState.PLAYING) {
            routeController.startProximityMonitoring { isNear -> handleProximityChange(isNear) }
        } else {
            routeController.stopProximityMonitoring(releaseWakeLock = true)
        }
    }

    fun toggleOutputRoute(): Boolean {
        val next =
            if (currentOutputRoute == VoiceOutputRoute.EARPIECE) {
                VoiceOutputRoute.SPEAKER
            } else {
                VoiceOutputRoute.EARPIECE
            }
        return setOutputRoute(next, fromProximity = false)
    }

    fun setOutputRoute(
        route: VoiceOutputRoute,
        fromProximity: Boolean = false,
    ): Boolean {
        if (route == VoiceOutputRoute.EARPIECE && routeController.isExternalAudioDeviceConnected()) {
            return false
        }
        if (route == currentOutputRoute) {
            if (route == VoiceOutputRoute.EARPIECE && !fromProximity) {
                routeController.markProximityEarpieceState(false)
            }
            return true
        }
        currentOutputRoute = route
        routeController.markProximityEarpieceState(route == VoiceOutputRoute.EARPIECE && fromProximity)
        if (route == VoiceOutputRoute.SPEAKER) {
            routeController.releaseProximityWakeLock()
        }
        onOutputRouteChanged?.invoke(route)

        val player = mediaPlayer
        val resolvedPath = currentResolvedPath
        val canSwitchActive = currentState == PlayerState.PLAYING || currentState == PlayerState.PAUSED
        if (player != null && resolvedPath != null && canSwitchActive) {
            switchActivePlayerRoute(player, resolvedPath, currentFileExists, route)
        } else if (currentState == PlayerState.PLAYING) {
            routeController.applyAudioRoute(route)
        }
        return true
    }

    private fun handleProximityChange(isNear: Boolean) {
        if (currentState != PlayerState.PLAYING) return
        if (isNear) {
            if (currentOutputRoute != VoiceOutputRoute.EARPIECE) {
                setOutputRoute(VoiceOutputRoute.EARPIECE, fromProximity = true)
            }
        } else if (currentOutputRoute == VoiceOutputRoute.EARPIECE && routeController.earpieceActivatedByProximity) {
            setOutputRoute(VoiceOutputRoute.SPEAKER, fromProximity = false)
        }
    }

    private fun switchActivePlayerRoute(
        oldPlayer: MediaPlayer,
        resolvedPath: String,
        fileExists: Boolean,
        targetRoute: VoiceOutputRoute,
    ) {
        val wasPlaying = currentState == PlayerState.PLAYING
        val savedPosition = runCatching { oldPlayer.currentPosition }.getOrDefault(0)
        val rewindPosition = (savedPosition - ROUTE_SWITCH_REWIND_MS).coerceAtLeast(0)
        stopProgressTimer()
        if (wasPlaying) {
            routeController.applyAudioRoute(targetRoute)
        }
        val newPlayer = mediaPlayerFactory()
        mediaPlayer = newPlayer
        releaseMediaPlayer(oldPlayer, stopBeforeRelease = wasPlaying)
        try {
            configureMediaPlayer(
                player = newPlayer,
                resolvedPath = resolvedPath,
                fileExists = fileExists,
                startPositionMs = rewindPosition,
                autoStart = wasPlaying,
            )
            newPlayer.prepareAsync()
        } catch (e: Exception) {
            Log.e(tag, "Failed to switch audio route: ${e.message}")
            handlePlaybackError()
        }
    }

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
                        .setAudioAttributes(routeController.audioAttributesFor(currentOutputRoute))
                        .setOnAudioFocusChangeListener(audioFocusChangeListener)
                        .build()
                audioFocusRequest = focusRequest
                am.requestAudioFocus(focusRequest) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            } else {
                @Suppress("DEPRECATION")
                val res =
                    am.requestAudioFocus(
                        audioFocusChangeListener,
                        routeController.legacyStreamTypeFor(currentOutputRoute),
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

    var currentSpeed: Float = loadSavedVoiceSpeed(prefs, VOICE_SPEED_KEY, PLAYBACK_SPEED_STEPS, DEFAULT_SPEED)
        private set

    fun cyclePlaybackSpeed(): Float {
        val currentIdx = PLAYBACK_SPEED_STEPS.indexOfFirst { it == currentSpeed }
        val nextIdx = if (currentIdx in PLAYBACK_SPEED_STEPS.indices) (currentIdx + 1) % PLAYBACK_SPEED_STEPS.size else 0
        currentSpeed = PLAYBACK_SPEED_STEPS[nextIdx]
        saveVoiceSpeed(prefs, VOICE_SPEED_KEY, PLAYBACK_SPEED_STEPS, currentSpeed, tag)
        applyPlaybackSpeed()
        return currentSpeed
    }

    fun setPlaybackSpeed(speed: Float) {
        val validated = if (speed in PLAYBACK_SPEED_STEPS) speed else DEFAULT_SPEED
        currentSpeed = validated
        saveVoiceSpeed(prefs, VOICE_SPEED_KEY, PLAYBACK_SPEED_STEPS, validated, tag)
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

    internal fun setNextPlaybackRoute(route: VoiceOutputRoute) {
        pendingInitialRoute = route
    }

    @Suppress("LongParameterList")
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
            val requestedInitialRoute = pendingInitialRoute
            pendingInitialRoute = null
            stop()
            val effectiveRoute =
                if (requestedInitialRoute == VoiceOutputRoute.EARPIECE &&
                    !routeController.isExternalAudioDeviceConnected()
                ) {
                    VoiceOutputRoute.EARPIECE
                } else {
                    VoiceOutputRoute.SPEAKER
                }
            if (currentOutputRoute != effectiveRoute) {
                currentOutputRoute = effectiveRoute
                onOutputRouteChanged?.invoke(effectiveRoute)
            }
            currentOnStateChanged = onStateChanged
            currentOnProgress = onProgress
            currentOnError = onError
            currentOnCompletion = onCompletion
            currentResolvedPath = resolvedPath
            currentFileExists = fileExists
            val player = mediaPlayerFactory()
            mediaPlayer = player
            configureMediaPlayer(
                player = player,
                resolvedPath = resolvedPath,
                fileExists = fileExists,
                startPositionMs = 0,
                autoStart = true,
            )
            player.prepareAsync()

            currentPlayingPath = originalPath
            return true
        } catch (e: Exception) {
            Log.e(tag, "Failed to initiate voice note playback: ${e.message}")
            handlePlaybackError()
            return false
        }
    }

    private fun configureMediaPlayer(
        player: MediaPlayer,
        resolvedPath: String,
        fileExists: Boolean,
        startPositionMs: Int,
        autoStart: Boolean,
    ) {
        val file = File(resolvedPath)
        player.apply {
            if (fileExists) {
                setDataSource(appContext, Uri.fromFile(file))
            } else {
                setDataSource(resolvedPath)
            }
            setAudioAttributes(routeController.audioAttributesFor(currentOutputRoute))
            setOnPreparedListener { mp ->
                if (mediaPlayer !== mp) {
                    releaseMediaPlayer(mp, stopBeforeRelease = false)
                    return@setOnPreparedListener
                }
                handleMediaPlayerPrepared(mp, startPositionMs, autoStart)
            }
            setOnCompletionListener { mp ->
                if (mediaPlayer !== mp) {
                    releaseMediaPlayer(mp, stopBeforeRelease = false)
                    return@setOnCompletionListener
                }
                handleMediaPlayerCompletion(mp)
            }
            setOnErrorListener { mp, what, extra ->
                if (mediaPlayer !== mp) {
                    releaseMediaPlayer(mp, stopBeforeRelease = false)
                    return@setOnErrorListener true
                }
                Log.e(tag, "MediaPlayer error: what=$what, extra=$extra")
                handlePlaybackError()
                true
            }
        }
    }

    private fun handleMediaPlayerPrepared(
        mp: MediaPlayer,
        startPositionMs: Int,
        autoStart: Boolean,
    ) {
        try {
            if (startPositionMs > 0) {
                mp.seekTo(startPositionMs)
            }
            if (!autoStart) {
                currentState = PlayerState.PAUSED
                currentOnStateChanged?.invoke(PlayerState.PAUSED)
                return
            }
            if (!requestAudioFocus()) {
                Log.e(tag, "Audio focus request denied")
                handlePlaybackError()
                return
            }
            routeController.applyAudioRoute(currentOutputRoute)
            mp.start()
            applyPlaybackSpeed()
            currentState = PlayerState.PLAYING
            currentOnStateChanged?.invoke(PlayerState.PLAYING)
            startProgressTimer(currentOnProgress)
            routeController.startProximityMonitoring { isNear -> handleProximityChange(isNear) }
        } catch (e: Exception) {
            Log.e(tag, "Failed to start playback after prepare: ${e.message}")
            handlePlaybackError()
        }
    }

    private fun handleMediaPlayerCompletion(mp: MediaPlayer) {
        val onStateChanged = currentOnStateChanged
        val onCompletion = currentOnCompletion
        stopProgressTimer()
        routeController.releaseAll()
        resetOutputRouteToSpeaker()
        mediaPlayer = null
        currentPlayingPath = null
        currentResolvedPath = null
        currentFileExists = false
        currentOnProgress = null
        currentOnStateChanged = null
        currentOnError = null
        currentOnCompletion = null
        releaseMediaPlayer(mp, stopBeforeRelease = false)
        currentState = PlayerState.COMPLETED
        onStateChanged?.invoke(PlayerState.COMPLETED)
        abandonAudioFocus()
        onCompletion?.invoke()
    }

    private fun handlePlaybackError() {
        val onStateChanged = currentOnStateChanged
        val onError = currentOnError
        stopProgressTimer()
        currentState = PlayerState.ERROR
        onStateChanged?.invoke(PlayerState.ERROR)
        stop()
        onError?.invoke()
    }

    private fun resetOutputRouteToSpeaker() {
        if (currentOutputRoute != VoiceOutputRoute.SPEAKER) {
            currentOutputRoute = VoiceOutputRoute.SPEAKER
            onOutputRouteChanged?.invoke(VoiceOutputRoute.SPEAKER)
        }
    }

    fun pause() {
        val player = mediaPlayer
        if (player != null && player.isPlaying) {
            try {
                player.pause()
                stopProgressTimer()
                routeController.releaseAll()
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
            if (currentOutputRoute == VoiceOutputRoute.EARPIECE && routeController.isExternalAudioDeviceConnected()) {
                resetOutputRouteToSpeaker()
            }
            if (!requestAudioFocus()) {
                Log.e(tag, "Audio focus request denied on resume")
                return false
            }
            routeController.applyAudioRoute(currentOutputRoute)
            player.start()
            applyPlaybackSpeed()
            currentState = PlayerState.PLAYING
            currentOnStateChanged?.invoke(PlayerState.PLAYING)
            startProgressTimer(currentOnProgress)
            routeController.startProximityMonitoring { isNear -> handleProximityChange(isNear) }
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
        routeController.releaseAll()
        resetOutputRouteToSpeaker()
        val player = mediaPlayer
        mediaPlayer = null
        currentPlayingPath = null
        currentResolvedPath = null
        currentFileExists = false
        currentOnProgress = null
        currentOnError = null
        currentOnCompletion = null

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
        releaseMediaPlayerAsync(player, stopBeforeRelease, releaseExecutor, tag)
    }

    fun isPlayingPath(path: String): Boolean = currentPlayingPath == path && mediaPlayer != null && currentState == PlayerState.PLAYING

    fun isPausedPath(path: String): Boolean = currentPlayingPath == path && mediaPlayer != null && currentState == PlayerState.PAUSED

    /** Playing or paused on this path — the player still holds the file. */
    fun isActivePath(path: String): Boolean = currentPlayingPath == path && mediaPlayer != null
}

private fun loadSavedVoiceSpeed(
    prefs: SharedPreferences?,
    key: String,
    allowedSteps: List<Float>,
    defaultSpeed: Float,
): Float {
    val saved =
        try {
            prefs?.getFloat(key, defaultSpeed)
        } catch (_: Exception) {
            null
        }
    return if (saved != null && saved in allowedSteps) saved else defaultSpeed
}

private fun saveVoiceSpeed(
    prefs: SharedPreferences?,
    key: String,
    allowedSteps: List<Float>,
    speed: Float,
    tag: String,
) {
    if (speed !in allowedSteps) return
    try {
        prefs?.edit()?.putFloat(key, speed)?.apply()
    } catch (e: Exception) {
        Log.e(tag, "Failed to persist playback speed: ${e.message}")
    }
}

private fun releaseMediaPlayerAsync(
    player: MediaPlayer,
    stopBeforeRelease: Boolean,
    releaseExecutor: Executor,
    tag: String,
) {
    try {
        player.setOnPreparedListener(null)
        player.setOnCompletionListener(null)
        player.setOnErrorListener(null)
    } catch (e: Exception) {
        Log.e(tag, "Error clearing mediaPlayer listeners: ${e.message}")
    }

    val releaseTask = Runnable { stopAndReleaseMediaPlayer(player, stopBeforeRelease, tag) }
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
    tag: String,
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
