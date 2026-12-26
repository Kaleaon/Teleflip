package com.teleflip.app.ui

import android.content.Context
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.view.ViewCompat
import coil.dispose
import coil.load
import com.teleflip.app.R
import com.teleflip.app.media.AnimatedDrawableController
import java.io.File

class GifPreviewDialog(
    context: Context,
    private val title: String,
    private val filePath: String,
    private val onSend: () -> Unit,
) : BaseDialog(context) {
    private var ivPreview: ImageView? = null
    private var animationController: AnimatedDrawableController? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.dialog_gif_preview)

        window?.setLayout(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        )

        val resolvedTitle = title.ifBlank { "GIF" }
        findViewById<TextView>(R.id.tv_gif_preview_title)?.text = resolvedTitle
        val previewView = findViewById<ImageView>(R.id.iv_gif_preview)
        ivPreview = previewView
        animationController = AnimatedDrawableController(previewView)

        setupSoftkeys(
            left = "",
            center = "Send",
            right = "Back",
            onLeft = null,
            onCenter = {
                dismiss()
                onSend()
            },
            onRight = { dismiss() },
        )

        val metrics = context.resources.displayMetrics
        previewView?.apply {
            contentDescription = resolvedTitle
            load(File(filePath)) {
                size(
                    metrics.widthPixels.coerceAtLeast(1),
                    metrics.heightPixels.coerceAtLeast(1),
                )
                listener(
                    onSuccess = { _, _ ->
                        animationController?.applyInitialMotionPolicy(context)
                        updateAnimationSoftkey(announceTransition = false)
                    },
                    onError = { _, _ ->
                        updateAnimationSoftkey(announceTransition = false)
                    },
                )
            }
        }
    }

    private fun togglePreviewAnimation() {
        val controller = animationController ?: return
        if (!controller.isAnimated) return
        controller.toggle()
        updateAnimationSoftkey(announceTransition = true)
    }

    private fun updateAnimationSoftkey(announceTransition: Boolean) {
        val controller = animationController
        val isAnimated = controller?.isAnimated == true
        val isPlaying = isAnimated && controller?.isPlaying == true
        val leftLabel =
            when {
                !isAnimated -> ""
                isPlaying -> "Pause"
                else -> "Play"
            }
        val onLeftAction: (() -> Unit)? = if (isAnimated) ::togglePreviewAnimation else null

        softkeyManager?.update(
            left = leftLabel,
            center = "Send",
            right = "Back",
            onLeft = onLeftAction,
            onCenter = {
                dismiss()
                onSend()
            },
            onRight = { dismiss() },
        )

        val stateDesc =
            if (isAnimated) {
                context.getString(
                    if (isPlaying) R.string.cd_animation_state_playing else R.string.cd_animation_state_paused,
                )
            } else {
                null
            }
        ivPreview?.let { ViewCompat.setStateDescription(it, stateDesc) }
        findViewById<View>(R.id.tv_softkey_left)?.let { ViewCompat.setStateDescription(it, stateDesc) }
        if (announceTransition && stateDesc != null) {
            window?.decorView?.announceForAccessibility(stateDesc)
        }
    }

    override fun onStop() {
        animationController?.stop()
        ivPreview?.apply {
            dispose()
            setImageDrawable(null)
        }
        super.onStop()
    }

    override fun onBackPressed() {
        dismiss()
    }
}
