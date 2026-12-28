package com.teleflip.app.ui

import android.text.TextUtils
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.TextView

/**
 * Manages the inline expandable caption drawer inside [MediaViewerDialog].
 * Captions of two lines or fewer stay collapsed without an expand toggle;
 * longer captions show a subtle "More (#)" cue and a focusable "Caption"
 * button, expand into a [MaxHeightScrollView] capped at half of the stage
 * height, scroll with D-pad Up/Down via [DialogDpadScrollController], and
 * collapse on `#`, Center, or Back/Right Softkey without dismissing the viewer.
 */
@Suppress("LongParameterList")
internal class MediaViewerCaptionController(
    private val stageView: View?,
    private val drawerContainer: View?,
    private val headerView: TextView?,
    private val headerDivider: View?,
    private val scrollView: MaxHeightScrollView?,
    private val captionView: TextView?,
    private val moreCueView: TextView?,
    internal val photoCaptionButton: Button?,
    internal val videoCaptionButton: Button?,
    private val isVideoMedia: () -> Boolean,
    private val onStateChanged: (expanded: Boolean) -> Unit,
    private val onTruncationChanged: () -> Unit,
    private val announce: (String) -> Unit,
) {
    private val scrollController: DialogDpadScrollController? =
        scrollView?.let { sv ->
            DialogDpadScrollController(sv).also {
                sv.isFocusable = false
                sv.isFocusableInTouchMode = false
            }
        }

    var isExpanded: Boolean = false
        private set

    var isTruncated: Boolean = false
        private set

    private var hasCaption: Boolean = false
    private var collapsedStageHeightPx: Int = 0

    init {
        captionView?.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            if (!isExpanded && hasCaption) {
                refreshTruncation()
            }
        }
        stageView?.addOnLayoutChangeListener { _, _, top, _, bottom, _, _, _, _ ->
            val height = bottom - top
            if (!isExpanded && height > 0) {
                collapsedStageHeightPx = height
            }
        }
    }

    fun bindCaption(formattedCaption: CharSequence?) {
        val text = formattedCaption?.takeIf { it.isNotBlank() }
        hasCaption = text != null
        if (isExpanded) {
            collapseInternal(notifyViewer = false)
        }
        if (text == null) {
            isTruncated = false
            drawerContainer?.visibility = View.GONE
            captionView?.visibility = View.GONE
            captionView?.text = ""
            moreCueView?.visibility = View.GONE
            updateCaptionButtonVisibility()
            return
        }
        drawerContainer?.visibility = View.VISIBLE
        captionView?.visibility = View.VISIBLE
        captionView?.maxLines = COLLAPSED_MAX_LINES
        captionView?.ellipsize = TextUtils.TruncateAt.END
        captionView?.text = text
        scrollController?.resetScroll()
        scrollView?.maxHeightPx = Int.MAX_VALUE
        refreshTruncation()
        captionView?.post {
            if (!isExpanded && hasCaption) {
                refreshTruncation()
            }
        }
    }

    fun updateCaptionButtonVisibility() {
        val showToggle = hasCaption && (isTruncated || isExpanded)
        val video = isVideoMedia()
        photoCaptionButton?.visibility = if (showToggle && !video) View.VISIBLE else View.GONE
        videoCaptionButton?.visibility = if (showToggle && video) View.VISIBLE else View.GONE
        moreCueView?.visibility = if (hasCaption && isTruncated && !isExpanded) View.VISIBLE else View.GONE
    }

    fun refreshTruncation() {
        val tv = captionView ?: return
        val newTruncated = computeTruncated(tv)
        val changed = newTruncated != isTruncated
        isTruncated = newTruncated
        updateCaptionButtonVisibility()
        if (changed) {
            onTruncationChanged()
        }
    }

    fun toggle() {
        if (!hasCaption || (!isTruncated && !isExpanded)) return
        if (isExpanded) collapse() else expand()
    }

    fun expand() {
        if (!hasCaption || !isTruncated || isExpanded) return
        val stageHeight =
            collapsedStageHeightPx
                .takeIf { it > 0 }
                ?: stageView?.height?.takeIf { it > 0 }
                ?: scrollView?.resources?.displayMetrics?.heightPixels?.div(2)
                ?: 0
        if (stageHeight > 0) {
            collapsedStageHeightPx = stageHeight
            val density = scrollView?.resources?.displayMetrics?.density ?: 1f
            val minDrawerPx = (MIN_DRAWER_HEIGHT_DP * density).toInt().coerceAtLeast(1)
            val maxDrawerPx = (stageHeight / 2).coerceAtLeast(minDrawerPx).coerceAtMost(stageHeight)
            scrollView?.maxHeightPx = maxDrawerPx
        }
        isExpanded = true
        headerView?.visibility = View.VISIBLE
        headerDivider?.visibility = View.VISIBLE
        moreCueView?.visibility = View.GONE
        captionView?.maxLines = Int.MAX_VALUE
        captionView?.ellipsize = null
        scrollView?.isFocusable = true
        scrollView?.isFocusableInTouchMode = true
        scrollController?.resetScroll()
        scrollController?.focus()
        updateCaptionButtonVisibility()
        onStateChanged(true)
        announce("Caption expanded")
    }

    fun collapse() {
        if (!isExpanded) return
        collapseInternal(notifyViewer = true)
        announce("Caption collapsed")
    }

    private fun collapseInternal(notifyViewer: Boolean) {
        isExpanded = false
        headerView?.visibility = View.GONE
        headerDivider?.visibility = View.GONE
        captionView?.maxLines = COLLAPSED_MAX_LINES
        captionView?.ellipsize = TextUtils.TruncateAt.END
        scrollController?.resetScroll()
        scrollView?.maxHeightPx = Int.MAX_VALUE
        scrollView?.clearFocus()
        scrollView?.isFocusable = false
        scrollView?.isFocusableInTouchMode = false
        updateCaptionButtonVisibility()
        if (notifyViewer) {
            onStateChanged(false)
        }
    }

    private val canToggle: Boolean
        get() = hasCaption && (isTruncated || isExpanded)

    fun handleKeyEvent(event: KeyEvent): Boolean {
        val action = event.action
        if (action != KeyEvent.ACTION_DOWN && action != KeyEvent.ACTION_UP) return false
        val keyCode = event.keyCode
        if (keyCode == KeyEvent.KEYCODE_POUND && canToggle) {
            if (action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) toggle()
            return true
        }
        if (!isExpanded) return false
        return handleExpandedKeyEvent(keyCode, action, event.repeatCount == 0)
    }

    private fun handleExpandedKeyEvent(
        keyCode: Int,
        action: Int,
        isInitialDown: Boolean,
    ): Boolean {
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            if (action == KeyEvent.ACTION_DOWN) {
                if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                    scrollController?.handleDpadUpWhenFocused()
                } else {
                    scrollController?.handleDpadDownWhenFocused { true }
                }
            }
            return true
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) return true
        if (isExpandedCollapseKey(keyCode)) {
            if (action == KeyEvent.ACTION_DOWN && isInitialDown) collapse()
            return true
        }
        return false
    }

    private fun isExpandedCollapseKey(keyCode: Int): Boolean =
        SoftkeyUtils.isCenterKey(keyCode) ||
            keyCode == KeyEvent.KEYCODE_CALL ||
            keyCode == KeyEvent.KEYCODE_BACK ||
            SoftkeyUtils.isSoftRightKey(keyCode)

    fun activeCaptionButton(): Button? = if (isVideoMedia()) videoCaptionButton else photoCaptionButton

    fun focusCaptionButtonIfVisible(fallback: () -> Unit) {
        val captionBtn = activeCaptionButton()?.takeIf { it.visibility == View.VISIBLE }
        if (captionBtn != null) {
            captionBtn.isFocusableInTouchMode = true
            captionBtn.requestFocus()
        } else {
            fallback()
        }
    }

    private fun computeTruncated(tv: TextView): Boolean {
        val text = tv.text?.toString().orEmpty()
        if (text.isBlank()) return false
        val layout = tv.layout
        if (layout != null && layout.lineCount > 0) {
            if (layout.lineCount > COLLAPSED_MAX_LINES) return true
            val lastLine = layout.lineCount - 1
            return layout.getEllipsisCount(lastLine) > 0
        }
        return text.count { it == '\n' } >= COLLAPSED_MAX_LINES
    }

    companion object {
        internal const val COLLAPSED_MAX_LINES = 2
        private const val MIN_DRAWER_HEIGHT_DP = 56

        fun bindMediaViewer(
            dialog: BaseDialog,
            isVideoMedia: () -> Boolean,
            onStateChanged: (expanded: Boolean) -> Unit,
            onTruncationChanged: () -> Unit,
            announce: (String) -> Unit,
        ): MediaViewerCaptionController {
            val photoBtn = dialog.findViewById<Button>(com.teleflip.app.R.id.btn_caption)
            val videoBtn = dialog.findViewById<Button>(com.teleflip.app.R.id.btn_viewer_caption)
            return MediaViewerCaptionController(
                stageView = dialog.findViewById(com.teleflip.app.R.id.layout_viewer_stage),
                drawerContainer = dialog.findViewById(com.teleflip.app.R.id.layout_viewer_caption_drawer),
                headerView = dialog.findViewById(com.teleflip.app.R.id.tv_viewer_caption_header),
                headerDivider = dialog.findViewById(com.teleflip.app.R.id.view_viewer_caption_divider),
                scrollView = dialog.findViewById(com.teleflip.app.R.id.scroll_viewer_caption),
                captionView = dialog.findViewById(com.teleflip.app.R.id.tv_viewer_caption),
                moreCueView = dialog.findViewById(com.teleflip.app.R.id.tv_viewer_caption_more),
                photoCaptionButton = photoBtn,
                videoCaptionButton = videoBtn,
                isVideoMedia = isVideoMedia,
                onStateChanged = onStateChanged,
                onTruncationChanged = onTruncationChanged,
                announce = announce,
            ).also { controller ->
                listOfNotNull(photoBtn, videoBtn).forEach { btn ->
                    btn.contentDescription = "Expand or collapse caption"
                    btn.setOnClickListener { controller.toggle() }
                }
            }
        }
    }
}

internal fun formatViewerCaption(msg: com.teleflip.app.model.MessageModel): CharSequence? {
    val captionStr = msg.mediaCaption.ifBlank { msg.text }
    if (captionStr.isBlank()) return null
    val captionMessage =
        if (msg.mediaCaption.isNotBlank()) {
            msg.copy(text = msg.mediaCaption, mediaCaption = "", mediaType = com.teleflip.app.model.MediaType.NONE)
        } else {
            msg
        }
    return MessageTextFormatter.format(captionMessage)
}

internal fun applyExpandedCaptionSoftkeys(
    captionController: MediaViewerCaptionController?,
    softkeyManager: SoftkeyManager?,
    onOptions: (() -> Unit)?,
    fallbackLeftLabel: String,
    fallbackOnLeft: () -> Unit,
): Boolean {
    if (captionController?.isExpanded != true) return false
    softkeyManager?.update(
        left = if (onOptions != null) "Actions" else fallbackLeftLabel,
        center = "Collapse",
        right = "Back",
        onLeft = onOptions ?: fallbackOnLeft,
        onCenter = { captionController.collapse() },
        onRight = { captionController.collapse() },
    )
    return true
}
