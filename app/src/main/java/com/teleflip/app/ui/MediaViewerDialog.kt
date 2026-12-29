package com.teleflip.app.ui

import android.content.Context
import android.content.SharedPreferences
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.VideoView
import androidx.core.view.ViewCompat
import coil.load
import com.teleflip.app.R
import com.teleflip.app.accessibility.AccessibilityAnnouncer
import com.teleflip.app.input.KeypadShortcutPolicy
import com.teleflip.app.media.ImageBrowserHelper
import com.teleflip.app.model.DocumentMediaPolicy
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MediaViewerSurfacePolicy
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.UiText
import com.teleflip.app.report.CoroutineFailureHandler
import com.teleflip.app.telegram.DownloadProgress
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

@Suppress("LargeClass", "LongParameterList")
class MediaViewerDialog(
    context: Context,
    private var message: MessageModel,
    internal val onSaveMedia: (MessageModel) -> Unit,
    private val onRequestDownload: (Int) -> Unit,
    private val messageUpdates: StateFlow<Map<Long, List<MessageModel>>>? = null,
    playlist: List<MessageModel> = emptyList(),
    playlistPosition: Int = 0,
    /**
     * Stories stepping (parity A2 step 5): when set, D-pad
     * Left/Right hand the delta (-1/+1) to the caller instead of
     * panning/seeking — the caller dismisses this viewer and opens
     * the neighbouring story, or announces first/last and stays.
     * Returning true consumes the key.
     */
    private val onStepAdjacent: ((Int) -> Boolean)? = null,
    /**
     * Optional Actions menu callback (used by Stories viewer): when
     * set, Left Softkey and Menu key open the caller's actions menu
     * instead of Zoom/Restart.
     */
    private val onOptions: (() -> Unit)? = null,
    private val downloadProgress: StateFlow<Map<Int, DownloadProgress>>? = null,
    private val onRetryDownload: (Int) -> Unit = onRequestDownload,
) : BaseDialog(context) {
    companion object {
        /**
         * Resume positions (phase110 step 5) live in the app's
         * `teleflip_prefs` file, one key per video fileId — the
         * same file the rest of the app already uses.
         */
        private const val PREFS_NAME = "teleflip_prefs"
        private const val RESUME_KEY_PREFIX = "video_resume_"
        internal const val VIDEO_SPEED_KEY = "video_playback_speed"

        /** A position is only worth resuming past this far in. */
        private const val RESUME_MIN_MS = 5000
    }

    private val dialogJob = SupervisorJob()
    private val dialogScope =
        CoroutineScope(
            Dispatchers.Main + dialogJob +
                CoroutineFailureHandler.handler("MediaViewerDialog"),
        )

    private var playlist: List<MessageModel> = playlist

    /**
     * Position inside [playlist] of the picture on screen. Only
     * meaningful when the playlist is non-empty — the Pictures browser
     * and multi-item unlocked paid media pass a list, a single-item
     * chat-opened viewer has none and `7`/`9` do nothing there.
     */
    internal var playlistIndex: Int = if (this.playlist.isEmpty()) 0 else playlistPosition.coerceIn(0, this.playlist.size - 1)
        private set

    init {
        // The dialog always shows playlist[playlistIndex] when a
        // playlist is present, so a caller passing both cannot
        // desync the two.
        if (this.playlist.isNotEmpty()) message = this.playlist[playlistIndex]
    }

    internal var titleProvider: ((MessageModel, Int, Int) -> String)? = null

    internal val currentMessage: MessageModel
        get() = message

    private var ivPhoto: ImageView? = null
    private var vvVideo: VideoView? = null
    private var tvZoomBadge: TextView? = null
    private var tvStatus: TextView? = null
    private var downloadViews: MediaViewerDownloadViews? = null
    internal var isMediaDownloaded: Boolean = false
    private var currentDownloadState: ViewerDownloadState = ViewerDownloadState(ViewerDownloadPhase.IDLE)
    private val refreshSoftkeys: () -> Unit = {
        when {
            message.mediaType == MediaType.PAID_MEDIA && message.isPaidMediaLocked -> updateSoftkeysForLocked()
            currentSurface.isVideo -> updateSoftkeysForVideo()
            else -> updateSoftkeysForPhoto()
        }
    }
    private val onCaptionStateChanged: (Boolean) -> Unit = { expanded ->
        if (!expanded && ::buttonFocus.isInitialized && buttonFocus.buttonMode) {
            captionController?.focusCaptionButtonIfVisible { buttonFocus.ensureValid() }
        }
        refreshSoftkeys()
    }
    private val applyDownloadState: (ViewerDownloadState) -> Unit = { state ->
        currentDownloadState = state
        downloadViews?.renderDownloadState(context, state)
        val controlButtons =
            listOfNotNull(btnPlayPause, btnRewind, btnFastForward, btnSpeed, btnSave, photoAnimationController?.btnAnimPlayPause) +
                footerButtons
        setMediaButtonsEnabled(controlButtons, enabled = state.phase == ViewerDownloadPhase.IDLE)
        if (::buttonFocus.isInitialized) {
            buttonFocus.ensureValid()
        }
        refreshSoftkeys()
    }
    internal var captionController: MediaViewerCaptionController? = null
        private set
    private var layoutProgress: View? = null
    private var pbProgress: ProgressBar? = null
    private var tvTime: TextView? = null
    private var progressJob: Job? = null
    private var mediaResolveJob: Job? = null

    private var layoutViewerControls: View? = null
    private var layoutStepControls: View? = null
    private var btnPrev: Button? = null
    private var btnPlayPause: Button? = null
    private var btnRewind: Button? = null
    private var btnFastForward: Button? = null
    private var btnSpeed: Button? = null
    private var btnSave: Button? = null
    private var btnNext: Button? = null
    private var layoutFooterActions: View? = null
    private var footerButtons: List<Button> = emptyList()
    private var photoAnimationController: MediaViewerAnimationController? = null

    /**
     * D-pad focus over the on-screen buttons; built in onCreate
     * once the buttons exist. See [MediaViewerButtonFocus].
     */
    private lateinit var buttonFocus: MediaViewerButtonFocus

    var zoomLevel: Float = 1.0f
        private set
    var panX: Float = 0f
        private set
    var panY: Float = 0f
        private set

    private val zoomSteps = listOf(1.0f, 1.5f, 2.0f, 3.0f)
    private val playbackSpeedSteps = listOf(1.0f, 1.25f, 1.5f, 2.0f)
    private val panStepPx = 48f

    /**
     * `teleflip_prefs`, for video resume positions (phase110 step 5)
     * and persisted video playback speed.
     */
    private val prefs: SharedPreferences? =
        try {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        } catch (_: Exception) {
            null
        }

    var playbackSpeed: Float = loadSavedVideoSpeed(prefs, playbackSpeedSteps)
        private set
    internal var isVideoPlaying = false
    internal val isActiveMediaPlaying: Boolean
        get() = if (photoAnimationController?.isAnimated == true) photoAnimationController?.isPlaying == true else isVideoPlaying

    /**
     * A clip sent as a file is a DOCUMENT message; classify it
     * so WebM/MP4 documents play here instead of being handed
     * to an external app (Joe, Dec 17 2026).
     */
    private val documentKind: DocumentMediaPolicy.Kind
        get() =
            if (message.mediaType == MediaType.DOCUMENT) {
                DocumentMediaPolicy.classify(
                    message.mediaMimeType,
                    message.mediaFilePath ?: message.text,
                )
            } else {
                DocumentMediaPolicy.Kind.OTHER
            }

    private var currentSurface: MediaViewerSurfacePolicy.SurfaceSpec =
        MediaViewerSurfacePolicy.resolve(message, documentKind)

    internal val isVideoMedia: Boolean
        get() = currentSurface.isVideo

    private val syncSurface: (String?, Boolean) -> Unit = { resolvedFilePath, codecFallbackToImage ->
        val kind =
            if (message.mediaType == MediaType.DOCUMENT) {
                DocumentMediaPolicy.classify(
                    message.mediaMimeType,
                    resolvedFilePath ?: message.mediaFilePath ?: message.text,
                )
            } else {
                DocumentMediaPolicy.Kind.OTHER
            }
        currentSurface =
            MediaViewerSurfacePolicy.resolve(
                message = message,
                documentKind = kind,
                resolvedFilePath = resolvedFilePath,
                codecFallbackToImage = codecFallbackToImage,
            )
        val tvTitle = findViewById<TextView>(R.id.tv_viewer_title)
        val isLockedPaid = message.mediaType == MediaType.PAID_MEDIA && message.isPaidMediaLocked
        val positionTag = if (playlist.size > 1 && !isLockedPaid) " (${playlistIndex + 1}/${playlist.size})" else ""
        tvTitle?.text = context.getString(R.string.ui_mediaviewerdialog_text, currentSurface.title, positionTag)
        tvZoomBadge?.text =
            currentSurface.defaultBadge
                ?: if (currentSurface.isVideo) {
                    formatSpeedLabel(playbackSpeed)
                } else {
                    String.format(Locale.US, "%.1fx", zoomLevel)
                }
        setupControlBarButtons()
        refreshSoftkeys()
        MediaViewerGalleryOverlay.applyHeaderAndStage(
            window?.decorView,
            tvTitle,
            titleProvider,
            message,
            playlistIndex,
            playlist.size,
            currentSurface.isVideo,
        )
        if (::buttonFocus.isInitialized) {
            buttonFocus.ensureValid()
        }
    }

    internal var mediaPlayer: android.media.MediaPlayer? = null
    internal var sdkVersion: Int = android.os.Build.VERSION_CODES.M

    /**
     * The viewer's audio surface — volume, focus, mute
     * (phase110 steps 3–4). Lives in [VideoAudioController] so
     * the dialog stays under the detekt `TooManyFunctions` edge;
     * the loss callbacks below are the dialog's half of it.
     */
    internal val videoAudioController =
        VideoAudioController(
            context,
            onTransientLoss = { if (isVideoPlaying) pauseVideoPlayback() },
            onFullLoss = { stopVideoForFocusLoss() },
            onAnnounce = { announce(it) },
        )

    /**
     * The step-3 audio seam, forwarded to the controller so the
     * existing tests keep setting `dialog.audioManager`.
     */
    internal var audioManager: AudioManager?
        get() = videoAudioController.audioManager
        set(value) {
            videoAudioController.audioManager = value
        }

    internal val videoKeyActions =
        MediaViewerVideoKeyActions(
            togglePlayback = ::toggleVideoPlayback,
            cycleSpeed = ::cyclePlaybackSpeed,
            toggleMute = videoAudioController::toggleVideoMute,
            restart = ::restartVideo,
            adjustVolume = videoAudioController::adjustVideoVolume,
            seekBy = ::seekVideoBy,
        )

    internal val photoKeyActions =
        MediaViewerPhotoKeyActions(
            zoomIn = ::cycleZoomIn,
            zoomOut = ::zoomOut,
            reset = ::resetZoomAndPan,
            panBy = ::panBy,
            panStepPx = panStepPx,
        )

    private val applyPlaylistUpdate: (MediaViewerGalleryOverlay.PlaylistUpdateResult) -> Unit = { playlistUpdate ->
        this.playlist = playlistUpdate.playlist
        if (playlistUpdate.shouldApplyToCurrent) {
            val matched = playlistUpdate.matchedActiveMessage
            val paidPlaylist = matched?.let(::buildPaidMediaPlaylist).orEmpty()
            val target =
                if (paidPlaylist.isNotEmpty()) {
                    this.playlist = paidPlaylist
                    playlistIndex = playlistIndex.coerceIn(0, paidPlaylist.lastIndex)
                    paidPlaylist[playlistIndex]
                } else {
                    playlistUpdate.currentTarget ?: matched
                }
            if (target != null) {
                val mediaChanged =
                    target.mediaFilePath != message.mediaFilePath ||
                        target.isPaidMediaLocked != message.isPaidMediaLocked ||
                        target.mediaFileId != message.mediaFileId
                val metaChanged =
                    target.mediaMimeType != message.mediaMimeType ||
                        target.mediaType != message.mediaType ||
                        target.mediaCaption != message.mediaCaption ||
                        target.text != message.text
                message = target
                if (mediaChanged || metaChanged) renderMedia()
            }
        }
    }

    private val flowBindings by lazy {
        ViewerFlowBindings(
            messageUpdates = messageUpdates,
            downloadProgress = downloadProgress,
            currentMessage = { message },
            isDownloaded = { isMediaDownloaded },
            mediaLabelProvider = { resolveDownloadMediaLabel(currentSurface.isVideo) },
            onChatMessagesUpdated = { messages ->
                applyPlaylistUpdate(
                    MediaViewerGalleryOverlay.applyPlaylistChatUpdates(messages, this.playlist, playlistIndex, message),
                )
            },
            onDownloadState = applyDownloadState,
        )
    }

    private val stageArrowActions =
        MediaViewerStageArrowActions(
            isLockedPaidMedia = { message.mediaType == MediaType.PAID_MEDIA && message.isPaidMediaLocked },
            isVideoMedia = { currentSurface.isVideo },
            onStepAdjacent = onStepAdjacent,
            videoActions = videoKeyActions,
            photoActions = photoKeyActions,
        )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.dialog_media_viewer)
        setupDismissKeys()

        window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)

        tvZoomBadge = findViewById(R.id.tv_viewer_zoom_badge)
        ivPhoto = findViewById(R.id.iv_viewer_photo)
        vvVideo = findViewById(R.id.vv_viewer_video)
        tvStatus = findViewById(R.id.tv_viewer_status)
        downloadViews = MediaViewerDownloadViews.bindMediaViewer(this)
        val softkeyBar = findViewById<View>(R.id.softkey_bar)
        val tvLeft = findViewById<TextView>(R.id.tv_softkey_left)
        val tvCenter = findViewById<TextView>(R.id.tv_softkey_center)
        val tvRight = findViewById<TextView>(R.id.tv_softkey_right)
        if (tvLeft != null && tvCenter != null && tvRight != null) {
            softkeyManager = SoftkeyManager(softkeyBar, tvLeft, tvCenter, tvRight)
        }
        layoutProgress = findViewById(R.id.layout_viewer_progress)
        pbProgress = findViewById(R.id.pb_viewer_progress)
        tvTime = findViewById(R.id.tv_viewer_time)

        layoutFooterActions = findViewById(R.id.layout_viewer_footer_actions)
        footerButtons =
            listOf(
                Triple(R.id.btn_zoom_in, "Zoom in") { cycleZoomIn() },
                Triple(R.id.btn_zoom_out, "Zoom out") { zoomOut() },
                Triple(R.id.btn_pan_left, "Pan left") { panBy(panStepPx, 0f) },
                Triple(R.id.btn_pan_right, "Pan right") { panBy(-panStepPx, 0f) },
                Triple(R.id.btn_pan_up, "Pan up") { panBy(0f, panStepPx) },
                Triple(R.id.btn_pan_down, "Pan down") { panBy(0f, -panStepPx) },
                Triple(R.id.btn_reset, "Reset zoom and position") { resetZoomAndPan() },
                Triple(R.id.btn_save, "Save media") { if (isMediaDownloaded) onSaveMedia(message) },
            ).mapNotNull { (id, description, action) ->
                findViewById<Button>(id)?.apply {
                    contentDescription = description
                    setOnClickListener { action() }
                }
            }

        layoutViewerControls = findViewById(R.id.layout_viewer_controls)
        layoutStepControls = findViewById(R.id.layout_viewer_step_controls)
        btnPrev = findViewById(R.id.btn_viewer_prev)
        btnPlayPause = findViewById(R.id.btn_viewer_play_pause)
        btnRewind = findViewById(R.id.btn_viewer_rewind)
        btnFastForward = findViewById(R.id.btn_viewer_fast_forward)
        btnSpeed = findViewById(R.id.btn_viewer_speed)
        btnSave = findViewById(R.id.btn_viewer_save)
        btnNext = findViewById(R.id.btn_viewer_next)

        listOf(
            Triple(btnPrev, "Previous media (7)") { onStepAdjacent?.invoke(-1) ?: stepPicture(-1) },
            Triple(btnSave, "Save media") { if (isMediaDownloaded) onSaveMedia(message) },
            Triple(btnNext, "Next media (9)") { onStepAdjacent?.invoke(1) ?: stepPicture(1) },
            Triple(btnPlayPause, "Play or pause video") { toggleVideoPlayback() },
            Triple(btnRewind, "Rewind 5 seconds") { seekVideoBy(-5000) },
            Triple(btnFastForward, "Fast forward 5 seconds") { seekVideoBy(5000) },
            Triple(btnSpeed, "Change playback speed") { cyclePlaybackSpeed() },
        ).forEach { (button, description, action) ->
            button?.contentDescription = description
            button?.setOnClickListener { action() }
        }

        val ensureValidFocus: () -> Unit = { if (::buttonFocus.isInitialized) buttonFocus.ensureValid() }
        photoAnimationController =
            MediaViewerAnimationController.bindMediaViewer(
                this, ivPhoto, tvZoomBadge, btnPlayPause, { currentSurface.isVideo }, { zoomLevel },
                refreshSoftkeys, ensureValidFocus, ::announce,
            )
        captionController =
            MediaViewerCaptionController.bindMediaViewer(this, { currentSurface.isVideo }, onCaptionStateChanged, ensureValidFocus, ::announce)
        buttonFocus =
            mediaViewerButtonFocus(
                rows =
                    listOf(
                        listOfNotNull(captionController?.videoCaptionButton, btnPlayPause, btnRewind, btnFastForward, btnSpeed, btnSave),
                        listOfNotNull(captionController?.photoCaptionButton, photoAnimationController?.btnAnimPlayPause) + footerButtons,
                        listOfNotNull(btnPrev, btnNext),
                    ),
                currentFocus = { currentFocus },
                labelFor = { mediaViewerButtonLabel(it, isActiveMediaPlaying, formatSpeedLabel(playbackSpeed)) },
                state =
                    MediaViewerFocusState(
                        isVideo = { currentSurface.isVideo },
                        isPaidMedia = { message.mediaType == MediaType.PAID_MEDIA },
                        isLocked = { message.isPaidMediaLocked },
                    ),
                softkeys =
                    MediaViewerSoftkeys(
                        onLocked = ::updateSoftkeysForLocked,
                        onVideo = ::updateSoftkeysForVideo,
                        onPhoto = ::updateSoftkeysForPhoto,
                    ),
                announce = ::announce,
            )

        MediaViewerGalleryOverlay.bind(findViewById(R.id.layout_viewer_stage)) { delta ->
            onStepAdjacent?.invoke(delta) ?: stepPicture(delta)
        }
        renderMedia()
        // Button mode is entered in onStart, not here: a focus
        // request in onCreate runs before the window attaches and
        // does not stick, leaving no button highlighted (CI #1125).
        observeViewerFlows(dialogScope, flowBindings)
    }

    internal fun updateMessage(updated: MessageModel) {
        applyPlaylistUpdate(
            MediaViewerGalleryOverlay.applyPlaylistFileUpdate(playlist, playlistIndex, message, updated),
        )
    }

    private fun renderMedia() {
        mediaResolveJob?.cancel()
        val currentMessage = message
        vvVideo?.stopPlayback()
        vvVideo?.visibility = View.GONE
        photoAnimationController?.reset()
        ivPhoto?.clearCoilImage()
        ivPhoto?.visibility = View.GONE
        captionController?.bindCaption(formatViewerCaption(currentMessage))

        syncSurface(currentMessage.mediaFilePath, false)

        fun applyResolvedMedia(
            filePath: String?,
            fileExists: Boolean,
        ) {
            syncSurface(filePath, false)
            if (currentSurface.isVideo) {
                setupVideoOrGif(filePath, fileExists, currentSurface.isLooping)
            } else {
                setupPhoto(filePath, fileExists)
            }
        }

        val rawPath = currentMessage.mediaFilePath
        isMediaDownloaded = !rawPath.isNullOrBlank()
        if (rawPath.isNullOrBlank()) {
            applyResolvedMedia(null, false)
            return
        }

        mediaResolveJob =
            dialogScope.launch {
                val (filePath, fileExists) =
                    withContext(Dispatchers.IO) {
                        val resolved =
                            com.teleflip.app.storage.FallbackMediaResolver.resolvePathAsync(context, rawPath) ?: rawPath
                        val exists = resolved.isNotBlank() && File(resolved).exists()
                        resolved to exists
                    }
                if (!isActive || message != currentMessage) return@launch
                applyResolvedMedia(filePath, fileExists)
            }
    }

    private fun setupPhoto(
        filePath: String?,
        fileExists: Boolean,
    ) {
        layoutProgress?.visibility = View.GONE
        if (!fileExists || filePath == null) {
            isMediaDownloaded = false
            ivPhoto?.visibility = View.GONE
            val state =
                MediaViewerDownloadController.resolveForFile(
                    fileId = message.mediaFileId,
                    progressMap = downloadProgress?.value.orEmpty(),
                    isFileReady = false,
                    mediaLabel = "photo",
                )
            applyDownloadState(state)
            if (message.mediaFileId != 0) {
                onRequestDownload(message.mediaFileId)
            }
            return
        }

        isMediaDownloaded = true
        applyDownloadState(ViewerDownloadState(ViewerDownloadPhase.IDLE))
        ivPhoto?.visibility = View.GONE
        downloadViews?.showPlainStatus(context, "Loading photo...")

        ivPhoto?.load(File(filePath)) {
            size(context.resources.displayMetrics.widthPixels.coerceAtLeast(1), context.resources.displayMetrics.heightPixels.coerceAtLeast(1))
            listener(
                onSuccess = { _, _ ->
                    ivPhoto?.visibility = View.VISIBLE
                    downloadViews?.hide()
                    applyPhotoTransform()
                    photoAnimationController?.onPhotoDrawableLoaded()
                },
                onError = { _, _ ->
                    ivPhoto?.visibility = View.GONE
                    downloadViews?.showPlainStatus(context, "Unable to display this media file.")
                },
            )
        }
    }

    private fun setupVideoOrGif(
        filePath: String?,
        fileExists: Boolean,
        isLoopingGif: Boolean,
    ) {
        if (!fileExists || filePath == null) {
            isMediaDownloaded = false
            layoutProgress?.visibility = View.GONE
            vvVideo?.visibility = View.GONE
            val state =
                MediaViewerDownloadController.resolveForFile(
                    fileId = message.mediaFileId,
                    progressMap = downloadProgress?.value.orEmpty(),
                    isFileReady = false,
                    mediaLabel = "video/GIF",
                )
            applyDownloadState(state)
            if (message.mediaFileId != 0) {
                onRequestDownload(message.mediaFileId)
            }
            return
        }

        if (isLoopingGif && File(filePath).extension.equals("gif", ignoreCase = true)) {
            setupPhoto(filePath, true)
            return
        }

        isMediaDownloaded = true
        applyDownloadState(ViewerDownloadState(ViewerDownloadPhase.IDLE))
        layoutProgress?.visibility = View.VISIBLE
        vvVideo?.visibility = View.VISIBLE
        downloadViews?.hide()
        vvVideo?.setVideoURI(Uri.fromFile(File(filePath)))
        vvVideo?.setOnPreparedListener { mp ->
            mediaPlayer = mp
            mp.isLooping = isLoopingGif
            videoAudioController.requestVideoAudioFocus()
            vvVideo?.start()
            isVideoPlaying = true
            restoreVideoResumePosition()
            applyPlaybackSpeed()
            tvZoomBadge?.text = formatSpeedLabel(playbackSpeed)
            updateProgressUI()
            startProgressTracking()
            updateVideoControlsState()
            val playingDesc = context.getString(R.string.cd_video_state_playing)
            vvVideo?.let { ViewCompat.setStateDescription(it, playingDesc) }
            updateSoftkeysForVideo()
        }
        vvVideo?.setOnCompletionListener {
            stopProgressTracking()
            val totalMs = vvVideo?.duration ?: 0
            updateProgressUI(currentMs = totalMs, totalMs = totalMs)
            if (!isLoopingGif) {
                isVideoPlaying = false
                videoAudioController.abandonVideoAudioFocus()
                tvZoomBadge?.setText(R.string.ui_mediaviewerdialog_ended)
                updateVideoControlsState()
                val endedDesc = context.getString(R.string.cd_video_state_ended)
                vvVideo?.let { ViewCompat.setStateDescription(it, endedDesc) }
                updateSoftkeysForVideo()
            }
        }
        vvVideo?.setOnErrorListener { _, _, _ ->
            stopProgressTracking()
            mediaPlayer = null
            videoAudioController.abandonVideoAudioFocus()
            layoutProgress?.visibility = View.GONE
            isVideoPlaying = false
            if (isLoopingGif) {
                vvVideo?.visibility = View.GONE
                syncSurface(filePath, true)
                ivPhoto?.visibility = View.VISIBLE
                ivPhoto?.load(File(filePath)) {
                    size(
                        context.resources.displayMetrics.widthPixels.coerceAtLeast(1),
                        context.resources.displayMetrics.heightPixels.coerceAtLeast(1),
                    )
                    listener(
                        onSuccess = { _, _ ->
                            downloadViews?.showPlainStatus(context, "Showing preview; animation codec unavailable on this device.")
                            photoAnimationController?.onPhotoDrawableLoaded()
                        },
                        onError = { _, _ ->
                            ivPhoto?.visibility = View.GONE
                            downloadViews?.showPlainStatus(context, "Unable to decode this animation on this device.")
                        },
                    )
                }
            } else {
                updateSoftkeysForVideo()
                vvVideo?.visibility = View.GONE
                // Name the fallback instead of a dead end: the
                // file is downloaded, Save (key 1) puts it in
                // Downloads for an external player. Common cause
                // on this device: Opus-audio WebM (needs API 29+)
                // or a container MediaPlayer cannot demux.
                downloadViews?.showPlainStatus(
                    context,
                    "This clip's codec can't play on this device.\n" +
                        "Press [1] to save it to Downloads.",
                )
            }
            true
        }
    }

    fun cycleZoomIn() {
        val currentIdx = zoomSteps.indexOfFirst { it == zoomLevel }
        val nextIdx = if (currentIdx in zoomSteps.indices) (currentIdx + 1) % zoomSteps.size else 0
        zoomLevel = zoomSteps[nextIdx]
        if (zoomLevel == 1.0f) {
            panX = 0f
            panY = 0f
        }
        applyPhotoTransform()
    }

    fun zoomOut() {
        val currentIdx = zoomSteps.indexOfFirst { it == zoomLevel }
        val prevIdx = if (currentIdx > 0) currentIdx - 1 else 0
        zoomLevel = zoomSteps[prevIdx]
        if (zoomLevel == 1.0f) {
            panX = 0f
            panY = 0f
        }
        applyPhotoTransform()
    }

    fun resetZoomAndPan() {
        zoomLevel = 1.0f
        panX = 0f
        panY = 0f
        applyPhotoTransform()
    }

    fun panBy(
        dx: Float,
        dy: Float,
    ): Boolean {
        if (zoomLevel <= 1.0f) return false
        val maxOffset = 240f * (zoomLevel - 1.0f)
        panX = (panX + dx).coerceIn(-maxOffset, maxOffset)
        panY = (panY + dy).coerceIn(-maxOffset, maxOffset)
        applyPhotoTransform()
        return true
    }

    private fun applyPhotoTransform() {
        ivPhoto?.scaleX = zoomLevel
        ivPhoto?.scaleY = zoomLevel
        ivPhoto?.translationX = panX
        ivPhoto?.translationY = panY
        if (photoAnimationController?.isAnimated == true) {
            photoAnimationController?.syncUiState(announceTransition = false)
        } else {
            tvZoomBadge?.text =
                if (zoomLevel <= 1.0f && currentSurface.defaultBadge != null) {
                    currentSurface.defaultBadge
                } else {
                    String.format(Locale.US, "%.1fx", zoomLevel)
                }
            val zoomDesc = ContentDescriptionFormatter.getZoomDescription(context, zoomLevel)
            ivPhoto?.let { ViewCompat.setStateDescription(it, zoomDesc) }
            tvZoomBadge?.let { ViewCompat.setStateDescription(it, zoomDesc) }
        }
        updatePhotoControlsState()
    }

    fun cyclePlaybackSpeed(): Float {
        val currentIdx = playbackSpeedSteps.indexOfFirst { it == playbackSpeed }
        val nextIdx = if (currentIdx in playbackSpeedSteps.indices) (currentIdx + 1) % playbackSpeedSteps.size else 0
        playbackSpeed = playbackSpeedSteps[nextIdx]
        prefs?.edit()?.putFloat(VIDEO_SPEED_KEY, playbackSpeed)?.apply()
        applyPlaybackSpeed()
        tvZoomBadge?.text = formatSpeedLabel(playbackSpeed)
        updateVideoControlsState()
        return playbackSpeed
    }

    internal fun applyPlaybackSpeed() {
        val mp = mediaPlayer ?: return
        if (sdkVersion >= android.os.Build.VERSION_CODES.M) {
            try {
                val params = mp.playbackParams
                mp.playbackParams = params.setSpeed(playbackSpeed)
            } catch (_: Exception) {
            }
        }
    }

    internal fun formatSpeedLabel(speed: Float): String {
        return if (speed == 1.25f) {
            String.format(Locale.US, "%.2fx", speed)
        } else {
            String.format(Locale.US, "%.1fx", speed)
        }
    }

    internal fun startProgressTracking() {
        stopProgressTracking()
        progressJob =
            dialogScope.launch {
                while (isActive) {
                    updateProgressUI()
                    delay(250L)
                }
            }
    }

    internal fun stopProgressTracking() {
        progressJob?.cancel()
        progressJob = null
    }

    internal fun updateProgressUI(
        currentMs: Int = vvVideo?.currentPosition ?: 0,
        totalMs: Int = vvVideo?.duration ?: 0,
    ) {
        val pb = pbProgress ?: return
        val tv = tvTime ?: return

        if (totalMs <= 0) {
            pb.max = 100
            pb.progress = 0
            tv.setText(R.string.ui_mediaviewerdialog_v_0_00_0_00)
        } else {
            pb.max = totalMs
            val safeCurrent = currentMs.coerceIn(0, totalMs)
            pb.progress = safeCurrent
            tv.text = tv.context.getString(R.string.ui_mediaviewerdialog_text_2, formatTimeMs(safeCurrent), formatTimeMs(totalMs))
        }
    }

    internal fun formatTimeMs(ms: Int): String {
        val safeMs = ms.coerceAtLeast(0)
        val totalSec = safeMs / 1000
        val min = totalSec / 60
        val sec = totalSec % 60
        return String.format(Locale.US, "%02d:%02d", min, sec)
    }

    private fun toggleVideoPlayback() {
        if (photoAnimationController?.isAnimated == true) {
            photoAnimationController?.toggle()
            return
        }
        val vv = vvVideo ?: return
        if (vv.isPlaying) {
            pauseVideoPlayback()
        } else {
            vv.start()
            isVideoPlaying = true
            updateProgressUI()
            startProgressTracking()
            tvZoomBadge?.setText(R.string.ui_mediaviewerdialog_playing)
            val playingDesc = context.getString(R.string.cd_video_state_playing)
            ViewCompat.setStateDescription(vv, playingDesc)
            updateSoftkeysForVideo()
        }
        updateVideoControlsState()
    }

    /**
     * The pause half of [toggleVideoPlayback], pulled out so the
     * audio-focus listener can pause the same way (phase110 step
     * 4): same badge, same softkeys, same progress stop.
     */
    private fun pauseVideoPlayback() {
        val vv = vvVideo ?: return
        vv.pause()
        isVideoPlaying = false
        stopProgressTracking()
        updateProgressUI()
        tvZoomBadge?.setText(R.string.ui_mediaviewerdialog_paused)
        val pausedDesc = context.getString(R.string.cd_video_state_paused)
        ViewCompat.setStateDescription(vv, pausedDesc)
        updateSoftkeysForVideo()
        saveVideoResumePosition()
    }

    /**
     * Full focus loss (phase110 step 4): stop the video outright
     * (another app now owns audio) and give the focus back. The
     * badge stays "Paused ⏸" — Center re-opens the video, so
     * from Joe's side it resumes like a pause.
     */
    private fun stopVideoForFocusLoss() {
        try {
            vvVideo?.stopPlayback()
        } catch (_: Exception) {
        }
        stopProgressTracking()
        isVideoPlaying = false
        updateProgressUI()
        tvZoomBadge?.setText(R.string.ui_mediaviewerdialog_paused)
        updateVideoControlsState()
        updateSoftkeysForVideo()
        videoAudioController.abandonVideoAudioFocus()
    }

    private fun updateVideoControlsState() {
        val playPauseText = if (isVideoPlaying) "⏸ Pause" else "▶ Play"
        btnPlayPause?.text = playPauseText
        val videoStateDesc =
            if (isVideoPlaying) {
                context.getString(R.string.cd_video_state_playing)
            } else {
                context.getString(R.string.cd_video_state_paused)
            }
        btnPlayPause?.let { ViewCompat.setStateDescription(it, videoStateDesc) }

        val speedLabel = formatSpeedLabel(playbackSpeed)
        btnSpeed?.text = speedLabel
        btnSpeed?.let { ViewCompat.setStateDescription(it, "Speed $speedLabel") }
    }

    private fun updatePhotoControlsState() {
        val zoomDesc = ContentDescriptionFormatter.getZoomDescription(context, zoomLevel)
        footerButtons
            .filter { it.id == R.id.btn_zoom_in || it.id == R.id.btn_zoom_out || it.id == R.id.btn_reset }
            .forEach { ViewCompat.setStateDescription(it, zoomDesc) }
    }

    private fun setupControlBarButtons() {
        val showStepButtons =
            playlist.size > 1 && !(message.mediaType == MediaType.PAID_MEDIA && message.isPaidMediaLocked)
        layoutStepControls?.visibility = if (showStepButtons) View.VISIBLE else View.GONE
        btnPrev?.visibility = if (showStepButtons) View.VISIBLE else View.GONE
        btnNext?.visibility = if (showStepButtons) View.VISIBLE else View.GONE
        btnPrev?.alpha = if (playlistIndex > 0) 1.0f else 0.45f
        btnNext?.alpha = if (playlistIndex < playlist.size - 1) 1.0f else 0.45f
        if (currentSurface.isVideo) {
            layoutViewerControls?.visibility = View.VISIBLE
            btnPlayPause?.visibility = View.VISIBLE
            btnRewind?.visibility = View.VISIBLE
            btnFastForward?.visibility = View.VISIBLE
            btnSpeed?.visibility = View.VISIBLE
            btnSave?.visibility = View.VISIBLE
            layoutFooterActions?.visibility = View.GONE
            footerButtons.forEach { it.visibility = View.GONE }
            updateVideoControlsState()
        } else {
            layoutViewerControls?.visibility = View.GONE
            btnPlayPause?.visibility = View.GONE
            btnRewind?.visibility = View.GONE
            btnFastForward?.visibility = View.GONE
            btnSpeed?.visibility = View.GONE
            btnSave?.visibility = View.GONE
            layoutFooterActions?.visibility = View.VISIBLE
            footerButtons.forEach { it.visibility = View.VISIBLE }
            updatePhotoControlsState()
        }
        captionController?.updateCaptionButtonVisibility()
        photoAnimationController?.updateButtonVisibility()
    }

    /**
     * The resumable window (phase110 step 5): a position is only
     * worth resuming when it is more than 5 s in and more than 5 s
     * from the end. A zero/unknown duration can never satisfy the
     * second half, so nothing saves until the video is prepared.
     */
    internal fun isResumablePosition(
        positionMs: Int,
        durationMs: Int,
    ): Boolean {
        return positionMs > RESUME_MIN_MS && durationMs > 0 && positionMs < durationMs - RESUME_MIN_MS
    }

    /**
     * Saves the current position for this video (phase110 step 5),
     * called on pause and on dismiss. Gallery entries have no
     * fileId (`0`) and never save; a position outside the
     * resumable window is not saved either.
     */
    internal fun saveVideoResumePosition() {
        val fileId = message.mediaFileId
        if (fileId == 0) return
        val vv = vvVideo ?: return
        val position = vv.currentPosition
        if (!isResumablePosition(position, vv.duration)) return
        prefs?.edit()?.putInt(RESUME_KEY_PREFIX + fileId, position)?.apply()
    }

    /**
     * Re-seeks to the saved position when a video reopens
     * (phase110 step 5) and says where it resumed from. No saved
     * position — or a gallery entry — plays from zero, as before.
     * The announce drops the leading zero so it reads "1:23",
     * the way the seek announce does.
     */
    internal fun restoreVideoResumePosition() {
        val fileId = message.mediaFileId
        if (fileId == 0) return
        val saved = prefs?.getInt(RESUME_KEY_PREFIX + fileId, 0) ?: 0
        val vv = vvVideo ?: return
        if (saved <= 0) return
        vv.seekTo(saved)
        announce("Resumed from ${formatTimeMs(saved).removePrefix("0")}")
    }

    /**
     * Drops the saved position (phase110 step 5). LSK Restart
     * clears it, so a restarted video really starts over and a
     * later reopen does not jump back mid-video.
     */
    internal fun clearVideoResumePosition() {
        val fileId = message.mediaFileId
        if (fileId == 0) return
        prefs?.edit()?.remove(RESUME_KEY_PREFIX + fileId)?.apply()
    }

    private fun restartVideo() {
        if (photoAnimationController?.isAnimated == true) {
            photoAnimationController?.restart()
            return
        }
        clearVideoResumePosition()
        vvVideo?.seekTo(0)
        vvVideo?.start()
        isVideoPlaying = true
        tvZoomBadge?.text = formatSpeedLabel(playbackSpeed)
        updateVideoControlsState()
        updateProgressUI(currentMs = 0, totalMs = vvVideo?.duration ?: 0)
        startProgressTracking()
        updateSoftkeysForVideo()
    }

    internal val isButtonMode: Boolean
        get() = ::buttonFocus.isInitialized && buttonFocus.buttonMode

    internal val toggleButtonMode: () -> Unit = {
        if (::buttonFocus.isInitialized) {
            buttonFocus.toggle()
        }
    }

    private fun updateSoftkeysForPhoto() {
        val left = resolveMediaViewerLeftSoftkey(context, onOptions, "Zoom", ::cycleZoomIn) { showViewerOptionsMenu(this) }
        if (currentDownloadState.canRetry && message.mediaFileId > 0) {
            val fileId = message.mediaFileId
            softkeyManager?.update(
                left = left.retryLabel,
                center = currentDownloadState.centerSoftkeyLabel ?: "Retry",
                right = "Back",
                onLeft = left.retryAction,
                onCenter = {
                    applyDownloadState(MediaViewerDownloadController.pendingDownloadState(fileId, "photo"))
                    onRetryDownload(fileId)
                },
                onRight = { dismiss() },
            )
            return
        }
        if (applyExpandedCaptionSoftkeys(captionController, softkeyManager, left.retryAction, "Zoom", ::cycleZoomIn)) {
            return
        }
        // In button mode Center presses the highlighted button,
        // so the center label names that button; in stage mode
        // Center zooms, as before.
        val focused = if (::buttonFocus.isInitialized && buttonFocus.buttonMode) buttonFocus.focusedButton() else null
        val spec =
            photoAnimationController?.resolvePhotoSoftkeys(left.retryAction, ::cycleZoomIn)
                ?: PhotoSoftkeyActionSpec(
                    leftLabel = left.label,
                    onLeft = left.action,
                    stageCenterLabel = "Zoom",
                    onStageCenter = { cycleZoomIn() },
                )
        softkeyManager?.update(
            left = spec.leftLabel,
            center = focused?.let { mediaViewerButtonLabel(it, isActiveMediaPlaying, formatSpeedLabel(playbackSpeed)) } ?: spec.stageCenterLabel,
            right = "Back",
            onLeft = spec.onLeft,
            onCenter = { if (focused != null) focused.performClick() else spec.onStageCenter() },
            onRight = { dismiss() },
        )
    }

    private fun updateSoftkeysForLocked() {
        softkeyManager?.update(
            left = "",
            center = "",
            right = "Back",
            onLeft = null,
            onCenter = null,
            onRight = { dismiss() },
        )
    }

    private fun updateSoftkeysForVideo() {
        val left = resolveMediaViewerLeftSoftkey(context, onOptions, "Restart", ::restartVideo) { showViewerOptionsMenu(this) }
        if (currentDownloadState.canRetry && message.mediaFileId > 0) {
            val fileId = message.mediaFileId
            softkeyManager?.update(
                left = left.retryLabel,
                center = currentDownloadState.centerSoftkeyLabel ?: "Retry",
                right = "Back",
                onLeft = left.retryAction,
                onCenter = {
                    applyDownloadState(MediaViewerDownloadController.pendingDownloadState(fileId, "video/GIF"))
                    onRetryDownload(fileId)
                },
                onRight = { dismiss() },
            )
            return
        }
        if (applyExpandedCaptionSoftkeys(captionController, softkeyManager, left.retryAction, "Restart", ::restartVideo)) {
            return
        }
        val focused = if (::buttonFocus.isInitialized && buttonFocus.buttonMode) buttonFocus.focusedButton() else null
        val centerLabel =
            focused?.let { mediaViewerButtonLabel(it, isActiveMediaPlaying, formatSpeedLabel(playbackSpeed)) }
                ?: if (isActiveMediaPlaying) "Pause" else "Play"
        softkeyManager?.update(
            left = left.label,
            center = centerLabel,
            right = "Back",
            onLeft = left.action,
            onCenter = { if (focused != null) focused.performClick() else toggleVideoPlayback() },
            onRight = { dismiss() },
        )
    }

    private fun seekVideoBy(deltaMs: Int) {
        val vv = vvVideo ?: return
        val duration = vv.duration.coerceAtLeast(0)
        val target = (vv.currentPosition + deltaMs).coerceIn(0, if (duration > 0) duration else Int.MAX_VALUE)
        vv.seekTo(target)
        updateProgressUI(currentMs = target, totalMs = duration)
    }

    override fun onStart() {
        super.onStart()
        // Buttons first (Joe, Dec 13 2026); stories keep stage
        // mode so Left/Right step between stories (`*` for
        // buttons), and locked paid media has nothing to press.
        // Entered here, once the window is attached, so the
        // initial highlight actually sticks (CI #1125).
        val lockedPaid = message.mediaType == MediaType.PAID_MEDIA && message.isPaidMediaLocked
        if (::buttonFocus.isInitialized) {
            buttonFocus.enterOnStart(enabled = onStepAdjacent == null && !lockedPaid)
        }
    }

    override fun onStop() {
        // Save first: stopPlayback() below zeroes the position.
        saveVideoResumePosition()
        stopProgressTracking()
        try {
            vvVideo?.stopPlayback()
        } catch (_: Exception) {
        }
        mediaPlayer = null
        videoAudioController.abandonVideoAudioFocus()
        photoAnimationController?.stop()
        ivPhoto?.clearCoilImage()
        dialogJob.cancelChildren()
        super.onStop()
    }

    override fun handleBackPress() {
        if (captionController?.isExpanded == true) {
            captionController?.collapse()
            return
        }
        dismiss()
    }

    /**
     * Steps to the previous (`delta` -1, key `7`) or next (`delta` +1, key
     * `9`) picture in the playlist (phase108 spec §2b). Stay-put at the
     * ends, announcing "First picture" / "Last picture" instead of
     * moving; the new picture starts unzoomed. Returns false when there
     * is no playlist, so the key falls through to the default handling
     * and a chat-opened viewer behaves exactly as before.
     */
    internal fun stepPicture(delta: Int): Boolean {
        if (playlist.isEmpty()) return false
        val next = ImageBrowserHelper.stepIndex(playlistIndex, playlist.size, delta)
        if (next == playlistIndex) {
            announce(if (delta < 0) "First picture" else "Last picture")
            return true
        }
        if (currentSurface.isVideo) {
            saveVideoResumePosition()
            stopProgressTracking()
            isVideoPlaying = false
            mediaPlayer = null
            videoAudioController.abandonVideoAudioFocus()
        }
        playlistIndex = next
        message = playlist[next]
        resetZoomAndPan()
        renderMedia()
        val label = MediaViewerGalleryOverlay.stepAnnouncementLabel(message, currentSurface.isVideo)
        announce("$label, ${playlistIndex + 1} of ${playlist.size}")
        return true
    }

    private fun announce(text: String) {
        AccessibilityAnnouncer.announce(window?.decorView, text)
    }

    /**
     * Route button-mode keys (`*`, Center, Call, and D-pad arrows)
     * through [buttonFocus] and stage-mode D-pad arrows through
     * [handleMediaViewerStageArrowEvent] before [BaseDialog] softkey
     * dispatch or Android view focus navigation can consume them and
     * focus a button or leave the Center softkey label stale.
     */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (captionController?.handleKeyEvent(event) == true) return true
        val shortcutsEnabled = KeypadShortcutPolicy.isEnabled(context)
        val isRetryCenter = currentDownloadState.canRetry && (SoftkeyUtils.isCenterKey(event.keyCode) || event.keyCode == KeyEvent.KEYCODE_CALL)
        if (!isRetryCenter && ::buttonFocus.isInitialized) {
            if (buttonFocus.handleButtonModeKey(event.keyCode, event, shortcutsEnabled)) return true
            if (!buttonFocus.buttonMode && handleMediaViewerStageArrowEvent(event, stageArrowActions)) return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onKeyDown(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        if (captionController?.handleKeyEvent(event) == true) return true
        val shortcutsEnabled = KeypadShortcutPolicy.isEnabled(context)
        val isRetryCenter = currentDownloadState.canRetry && (SoftkeyUtils.isCenterKey(keyCode) || keyCode == KeyEvent.KEYCODE_CALL)
        if (!isRetryCenter && ::buttonFocus.isInitialized && buttonFocus.handleButtonModeKey(keyCode, event, shortcutsEnabled)) return true
        if (softkeyManager?.handleKeyEvent(keyCode, event) == true) return true

        val isInitialDown = event.repeatCount == 0
        if (isBackOrRightSoftKey(keyCode)) return runOneShot(isInitialDown, ::dismiss)
        val isLockedPaid = message.mediaType == MediaType.PAID_MEDIA && message.isPaidMediaLocked
        if (!isLockedPaid && SoftkeyUtils.isSoftLeftKey(keyCode)) {
            val leftAction = onOptions ?: if (!shortcutsEnabled) ({ showViewerOptionsMenu(this) }) else null
            if (leftAction != null) return runOneShot(isInitialDown, leftAction)
        }
        if (shortcutsEnabled && keyCode == KeyEvent.KEYCODE_1) {
            return runOneShot(isInitialDown) {
                if (isMediaDownloaded) onSaveMedia(message)
            }
        }

        val stepDelta = playlistStepDelta(keyCode, shortcutsEnabled)
        if (stepDelta != 0 && playlist.isNotEmpty()) return runOneShot(isInitialDown) { stepPicture(stepDelta) }

        if (handleMediaViewerStageArrowKey(keyCode, stageArrowActions)) return true

        val mediaHandled =
            if (currentSurface.isVideo) {
                handleMediaViewerVideoKey(keyCode, isInitialDown, videoKeyActions, shortcutsEnabled)
            } else {
                handleMediaViewerPhotoKey(keyCode, isInitialDown, photoKeyActions, shortcutsEnabled)
            }
        if (mediaHandled) return true

        return super.onKeyDown(keyCode, event)
    }
}

private fun loadSavedVideoSpeed(
    prefs: SharedPreferences?,
    validSteps: List<Float>,
): Float {
    val saved =
        try {
            prefs?.getFloat(MediaViewerDialog.VIDEO_SPEED_KEY, 1.0f)
        } catch (_: Exception) {
            null
        }
    return if (saved != null && saved in validSteps) saved else 1.0f
}

private data class MediaViewerLeftSoftkey(
    val label: String,
    val action: () -> Unit,
    val retryLabel: String,
    val retryAction: (() -> Unit)?,
)

private fun resolveMediaViewerLeftSoftkey(
    context: Context,
    onOptions: (() -> Unit)?,
    defaultLabel: String,
    defaultAction: () -> Unit,
    fallbackOptions: () -> Unit,
): MediaViewerLeftSoftkey {
    val optionsAction = onOptions ?: if (!KeypadShortcutPolicy.isEnabled(context)) fallbackOptions else null
    return if (optionsAction != null) {
        MediaViewerLeftSoftkey(label = "Actions", action = optionsAction, retryLabel = "Actions", retryAction = optionsAction)
    } else {
        MediaViewerLeftSoftkey(label = defaultLabel, action = defaultAction, retryLabel = "", retryAction = null)
    }
}

private fun showViewerOptionsMenu(dialog: MediaViewerDialog) {
    val options = mutableListOf<MenuOption>()
    options.add(
        MenuOption(options.size + 1, MediaViewerActionsMenu.buttonModeOptionTitle(dialog.isButtonMode)) {
            dialog.toggleButtonMode()
        },
    )
    if (dialog.isVideoMedia) {
        val playLabel = if (dialog.isVideoPlaying) "⏸ Pause" else "▶ Play"
        options.add(MenuOption(options.size + 1, playLabel) { dialog.videoKeyActions.togglePlayback() })
        options.add(MenuOption(options.size + 1, UiText.resource(R.string.menu_media_viewer_dialog_restart)) { dialog.videoKeyActions.restart() })
        val speedLabel = dialog.formatSpeedLabel(dialog.playbackSpeed)
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_media_viewer_dialog_speed, speedLabel)) {
                dialog.videoKeyActions.cycleSpeed()
            },
        )
        val muteLabel = if (dialog.videoAudioController.isVideoMuted) "🔊 Unmute" else "🔇 Mute"
        options.add(MenuOption(options.size + 1, muteLabel) { dialog.videoKeyActions.toggleMute() })
    } else {
        options.add(MenuOption(options.size + 1, UiText.resource(R.string.menu_media_viewer_dialog_zoom_in)) { dialog.photoKeyActions.zoomIn() })
        options.add(MenuOption(options.size + 1, UiText.resource(R.string.menu_media_viewer_dialog_zoom_out)) { dialog.photoKeyActions.zoomOut() })
        options.add(MenuOption(options.size + 1, UiText.resource(R.string.menu_media_viewer_dialog_reset_zoom)) { dialog.photoKeyActions.reset() })
    }
    if (dialog.isMediaDownloaded) {
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_media_viewer_actions_menu_save_media_to_device)) {
                dialog.onSaveMedia(dialog.currentMessage)
            },
        )
    }
    OptionsMenuDialog(dialog.context, "Media Options", options).show()
}
