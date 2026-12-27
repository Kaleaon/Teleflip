package com.teleflip.app.ui

import android.view.KeyEvent
import android.view.View
import android.widget.Button
import com.teleflip.app.R

/**
 * Short softkey/announce label for a media-viewer control button.
 * The play/pause and speed labels track live playback state, so
 * the caller passes those in.
 */
private val STATIC_BUTTON_LABELS =
    mapOf(
        R.id.btn_caption to "Caption",
        R.id.btn_viewer_caption to "Caption",
        R.id.btn_viewer_prev to "Prev",
        R.id.btn_viewer_next to "Next",
        R.id.btn_zoom_in to "Zoom +",
        R.id.btn_zoom_out to "Zoom -",
        R.id.btn_reset to "Reset",
        R.id.btn_viewer_save to "Save",
        R.id.btn_save to "Save",
        R.id.btn_viewer_rewind to "-5s",
        R.id.btn_viewer_fast_forward to "+5s",
        R.id.btn_pan_left to "Pan ◀",
        R.id.btn_pan_right to "Pan ▶",
        R.id.btn_pan_up to "Pan ▲",
        R.id.btn_pan_down to "Pan ▼",
    )

private val ARROW_KEYS =
    setOf(
        KeyEvent.KEYCODE_DPAD_LEFT,
        KeyEvent.KEYCODE_DPAD_RIGHT,
        KeyEvent.KEYCODE_DPAD_UP,
        KeyEvent.KEYCODE_DPAD_DOWN,
    )

/** Playlist step for the `7`/`9` keys; 0 for any other key or when shortcuts are disabled. */
internal fun playlistStepDelta(
    keyCode: Int,
    shortcutsEnabled: Boolean = true,
): Int =
    if (!shortcutsEnabled) {
        0
    } else {
        when (keyCode) {
            KeyEvent.KEYCODE_7 -> -1
            KeyEvent.KEYCODE_9 -> 1
            else -> 0
        }
    }

internal fun runOneShot(
    isInitialDown: Boolean,
    action: () -> Unit,
): Boolean {
    if (isInitialDown) action()
    return true
}

internal class MediaViewerVideoKeyActions(
    val togglePlayback: () -> Unit,
    val cycleSpeed: () -> Unit,
    val toggleMute: () -> Unit,
    val restart: () -> Unit,
    val adjustVolume: (Int) -> Unit,
    val seekBy: (Int) -> Unit,
)

internal class MediaViewerPhotoKeyActions(
    val zoomIn: () -> Unit,
    val zoomOut: () -> Unit,
    val reset: () -> Unit,
    val panBy: (Float, Float) -> Unit,
    val panStepPx: Float,
)

internal class MediaViewerStageArrowActions(
    val isLockedPaidMedia: () -> Boolean,
    val isVideoMedia: () -> Boolean,
    val onStepAdjacent: ((Int) -> Boolean)?,
    val videoActions: MediaViewerVideoKeyActions,
    val photoActions: MediaViewerPhotoKeyActions,
)

internal fun handleMediaViewerStageArrowKey(
    keyCode: Int,
    actions: MediaViewerStageArrowActions,
): Boolean {
    if (keyCode !in ARROW_KEYS) return false
    if (actions.isLockedPaidMedia()) return true
    if (actions.onStepAdjacent != null && (keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT)) {
        val delta = if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1
        if (actions.onStepAdjacent.invoke(delta)) return true
    }
    return if (actions.isVideoMedia()) {
        handleMediaViewerVideoKey(keyCode, isInitialDown = false, actions.videoActions)
    } else {
        handleMediaViewerPhotoKey(keyCode, isInitialDown = false, actions.photoActions)
    }
}

internal fun handleMediaViewerStageArrowEvent(
    event: KeyEvent,
    actions: MediaViewerStageArrowActions,
): Boolean {
    if (event.keyCode !in ARROW_KEYS) return false
    return when (event.action) {
        KeyEvent.ACTION_DOWN -> handleMediaViewerStageArrowKey(event.keyCode, actions)
        KeyEvent.ACTION_UP -> true
        else -> false
    }
}

internal fun handleMediaViewerVideoKey(
    keyCode: Int,
    isInitialDown: Boolean,
    actions: MediaViewerVideoKeyActions,
    shortcutsEnabled: Boolean = true,
): Boolean =
    handleMediaViewerVideoOneShotKey(keyCode, isInitialDown, actions, shortcutsEnabled) ||
        handleMediaViewerVideoContinuousKey(keyCode, actions, shortcutsEnabled)

private fun handleMediaViewerVideoOneShotKey(
    keyCode: Int,
    isInitialDown: Boolean,
    actions: MediaViewerVideoKeyActions,
    shortcutsEnabled: Boolean,
): Boolean =
    when {
        SoftkeyUtils.isCenterKey(keyCode) -> runOneShot(isInitialDown, actions.togglePlayback)
        shortcutsEnabled && keyCode == KeyEvent.KEYCODE_3 -> runOneShot(isInitialDown, actions.cycleSpeed)
        shortcutsEnabled && keyCode == KeyEvent.KEYCODE_5 -> runOneShot(isInitialDown, actions.toggleMute)
        SoftkeyUtils.isSoftLeftKey(keyCode) || (shortcutsEnabled && keyCode == KeyEvent.KEYCODE_0) ->
            runOneShot(isInitialDown, actions.restart)
        else -> false
    }

private fun handleMediaViewerVideoContinuousKey(
    keyCode: Int,
    actions: MediaViewerVideoKeyActions,
    shortcutsEnabled: Boolean,
): Boolean {
    when {
        keyCode == KeyEvent.KEYCODE_DPAD_UP -> actions.adjustVolume(1)
        keyCode == KeyEvent.KEYCODE_DPAD_DOWN -> actions.adjustVolume(-1)
        keyCode == KeyEvent.KEYCODE_DPAD_LEFT || (shortcutsEnabled && keyCode == KeyEvent.KEYCODE_4) ->
            actions.seekBy(-5000)
        keyCode == KeyEvent.KEYCODE_DPAD_RIGHT || (shortcutsEnabled && keyCode == KeyEvent.KEYCODE_6) ->
            actions.seekBy(5000)
        else -> return false
    }
    return true
}

internal fun handleMediaViewerPhotoKey(
    keyCode: Int,
    isInitialDown: Boolean,
    actions: MediaViewerPhotoKeyActions,
    shortcutsEnabled: Boolean = true,
): Boolean =
    handleMediaViewerPhotoOneShotKey(keyCode, isInitialDown, actions, shortcutsEnabled) ||
        handleMediaViewerPhotoPanKey(keyCode, actions)

private fun handleMediaViewerPhotoOneShotKey(
    keyCode: Int,
    isInitialDown: Boolean,
    actions: MediaViewerPhotoKeyActions,
    shortcutsEnabled: Boolean,
): Boolean =
    when {
        SoftkeyUtils.isSoftLeftKey(keyCode) ||
            SoftkeyUtils.isCenterKey(keyCode) ||
            (shortcutsEnabled && keyCode == KeyEvent.KEYCODE_2) ->
            runOneShot(isInitialDown, actions.zoomIn)
        shortcutsEnabled && keyCode == KeyEvent.KEYCODE_8 -> runOneShot(isInitialDown, actions.zoomOut)
        shortcutsEnabled && keyCode == KeyEvent.KEYCODE_5 -> runOneShot(isInitialDown, actions.reset)
        else -> false
    }

private fun handleMediaViewerPhotoPanKey(
    keyCode: Int,
    actions: MediaViewerPhotoKeyActions,
): Boolean {
    when (keyCode) {
        KeyEvent.KEYCODE_DPAD_UP -> actions.panBy(0f, actions.panStepPx)
        KeyEvent.KEYCODE_DPAD_DOWN -> actions.panBy(0f, -actions.panStepPx)
        KeyEvent.KEYCODE_DPAD_LEFT -> actions.panBy(actions.panStepPx, 0f)
        KeyEvent.KEYCODE_DPAD_RIGHT -> actions.panBy(-actions.panStepPx, 0f)
        else -> return false
    }
    return true
}

internal fun mediaViewerButtonLabel(
    button: Button,
    isVideoPlaying: Boolean,
    speedLabel: String,
): String =
    when (button.id) {
        R.id.btn_viewer_play_pause, R.id.btn_anim_play_pause -> if (isVideoPlaying) "Pause" else "Play"
        R.id.btn_viewer_speed -> speedLabel
        else -> STATIC_BUTTON_LABELS[button.id] ?: button.text?.toString().orEmpty()
    }

/** Live viewer state the button focus reads on each key/label. */
internal class MediaViewerFocusState(
    val isVideo: () -> Boolean,
    val isPaidMedia: () -> Boolean,
    val isLocked: () -> Boolean,
)

/** The dialog's three softkey refreshers, one per media kind. */
internal class MediaViewerSoftkeys(
    val onLocked: () -> Unit,
    val onVideo: () -> Unit,
    val onPhoto: () -> Unit,
)

/**
 * Builds the viewer's button focus with its stage-hint and
 * softkey-refresh wiring. Lives here so the dialog's onCreate
 * stays under the complexity gate.
 */
internal fun mediaViewerButtonFocus(
    rows: List<List<Button>>,
    currentFocus: () -> View?,
    labelFor: (Button) -> String,
    state: MediaViewerFocusState,
    softkeys: MediaViewerSoftkeys,
    announce: (String) -> Unit,
): MediaViewerButtonFocus =
    MediaViewerButtonFocus(
        rows = rows,
        currentFocus = currentFocus,
        labelFor = labelFor,
        stageHint = {
            if (state.isVideo()) {
                "Video controls: D-pad seeks and sets volume, star for buttons"
            } else {
                "Photo controls: D-pad pans, star for buttons"
            }
        },
        onFocusChanged = {
            when {
                state.isPaidMedia() && state.isLocked() -> softkeys.onLocked()
                state.isVideo() -> softkeys.onVideo()
                else -> softkeys.onPhoto()
            }
        },
        announce = announce,
    )

/**
 * D-pad focus over the media viewer's on-screen buttons (Joe,
 * Dec 13 2026: the buttons were visible but unreachable — every
 * arrow panned/seeked and Center always fired the softkey, so
 * nothing could ever highlight or press a button).
 *
 * Button mode is the default: arrows move the highlight between
 * the visible buttons and Center presses the highlighted one.
 * `*` switches to stage mode, where the arrows go back to
 * pan/seek/volume; stories open in stage mode so Left/Right
 * still step between stories.
 */
class MediaViewerButtonFocus(
    private val rows: List<List<Button>>,
    private val currentFocus: () -> View?,
    private val labelFor: (Button) -> String,
    private val stageHint: () -> String,
    private val onFocusChanged: () -> Unit,
    private val announce: (String) -> Unit,
) {
    var buttonMode: Boolean = false
        private set

    /**
     * Buttons are not focusable in touch mode, so a plain
     * requestFocus() is refused while the window is in touch
     * mode (Robolectric, and any touch-first device), and
     * requestFocusFromTouch() cannot clear touch mode before
     * the window attaches — Dialog.onStart runs before attach,
     * so the initial highlight never landed (CI #1126/#1127).
     * Making the button focusable in touch mode first lets the
     * request stick pre-attach and in touch mode alike; on the
     * keypad phone there is no touch to steal it back.
     */
    private fun focus(button: Button) {
        button.isFocusableInTouchMode = true
        button.requestFocus()
    }

    private fun visibleRows(): List<List<Button>> =
        rows
            .map { row -> row.filter { it.visibility == View.VISIBLE && it.isEnabled } }
            .filter { it.isNotEmpty() }

    fun focusedButton(): Button? {
        val focused = currentFocus() as? Button ?: return null
        val known = rows.any { row -> focused in row }
        return if (known && focused.visibility == View.VISIBLE && focused.isEnabled) focused else null
    }

    /** Presses the highlighted button; false when none is highlighted. */
    fun clickFocused(): Boolean {
        val focused = focusedButton() ?: return false
        focused.performClick()
        return true
    }

    /** Initial entry from the dialog's onStart, when enabled. */
    fun enterOnStart(enabled: Boolean) {
        if (enabled && !buttonMode) enter()
    }

    fun enter() {
        buttonMode = true
        val target = focusedButton() ?: visibleRows().firstOrNull()?.firstOrNull()
        target?.let { focus(it) }
        onFocusChanged()
        target?.let { announce(labelFor(it)) }
    }

    fun exit() {
        buttonMode = false
        rows.forEach { row -> row.forEach { it.isFocusableInTouchMode = false } }
        currentFocus()?.clearFocus()
        onFocusChanged()
        announce(stageHint())
    }

    fun toggle() {
        if (buttonMode) exit() else enter()
    }

    /** Center/Call presses the highlighted button in button mode. */
    fun handleCenterKey(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        if (!buttonMode) return false
        if (!SoftkeyUtils.isCenterKey(keyCode) && keyCode != KeyEvent.KEYCODE_CALL) return false
        val action = event.action
        if (action != KeyEvent.ACTION_DOWN && action != KeyEvent.ACTION_UP) return false
        if (focusedButton() == null) return false
        if (action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            clickFocused()
        }
        return true
    }

    /**
     * Button-mode keys for the dialog's onKeyDown: `*` toggles
     * modes from either mode; Center and the arrows act only in
     * button mode. False lets the key fall through to the
     * stage-mode handling (pan/seek/volume, softkeys, Back).
     * Star and the arrows are not softkeys, so checking them
     * before the softkey manager changes nothing there.
     */
    fun handleButtonModeKey(
        keyCode: Int,
        event: KeyEvent,
        shortcutsEnabled: Boolean = true,
    ): Boolean {
        val action = event.action
        if (action != KeyEvent.ACTION_DOWN && action != KeyEvent.ACTION_UP) return false
        if (keyCode == KeyEvent.KEYCODE_STAR) {
            if (!shortcutsEnabled) return false
            if (action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) toggle()
            return true
        }
        if (handleCenterKey(keyCode, event)) return true
        if (!buttonMode || keyCode !in ARROW_KEYS) return false
        return if (action == KeyEvent.ACTION_DOWN) move(keyCode) else visibleRows().isNotEmpty()
    }

    /**
     * After a re-render (mode switch, playlist step) the
     * highlighted button may have gone GONE; land the highlight
     * back on the first visible button instead of losing it.
     */
    fun ensureValid() {
        if (!buttonMode) return
        if (focusedButton() == null) {
            visibleRows().firstOrNull()?.firstOrNull()?.let { focus(it) }
        }
        onFocusChanged()
    }

    /**
     * Moves the highlight for one D-pad arrow. Left/Right walk
     * the flattened visible buttons (crossing rows at the ends,
     * clamped); Up/Down keep the column across rows and stay
     * put when there is no row that way. Always consumes the
     * arrow in button mode so it can never pan/seek by surprise.
     */
    fun move(keyCode: Int): Boolean {
        // Arrows only: with no button highlighted yet, every other
        // key (digits for speed/mute/playlist/restart) must fall
        // through to the dialog's stage handling, not be eaten
        // here while re-landing the highlight (CI #1125).
        if (keyCode !in ARROW_KEYS) return false
        val visible = visibleRows()
        if (visible.isEmpty()) return false
        val current = focusedButton()
        if (current == null) {
            val first = visible.first().first()
            focus(first)
            onFocusChanged()
            announce(labelFor(first))
            return true
        }
        val rowIndex = visible.indexOfFirst { current in it }
        val colIndex = visible[rowIndex].indexOf(current)
        val flat = visible.flatten()
        val target =
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT -> flat[(flat.indexOf(current) - 1).coerceAtLeast(0)]
                KeyEvent.KEYCODE_DPAD_RIGHT -> flat[(flat.indexOf(current) + 1).coerceAtMost(flat.size - 1)]
                KeyEvent.KEYCODE_DPAD_UP -> {
                    val prevRow = visible.getOrNull(rowIndex - 1) ?: return true
                    prevRow[colIndex.coerceAtMost(prevRow.size - 1)]
                }
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    val nextRow = visible.getOrNull(rowIndex + 1) ?: return true
                    nextRow[colIndex.coerceAtMost(nextRow.size - 1)]
                }
                else -> return false
            }
        focus(target)
        onFocusChanged()
        announce(labelFor(target))
        return true
    }
}
