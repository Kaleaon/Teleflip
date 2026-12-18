// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import com.teleflip.app.R

/**
 * Draws four high-contrast cyan corner alignment brackets over the square
 * QR scanner camera preview, matching the approved Link Desktop Device mockup.
 */
class QrViewfinderOverlayView
    @JvmOverloads
    constructor(
        context: Context,
        attrs: AttributeSet? = null,
        defStyleAttr: Int = 0,
    ) : View(context, attrs, defStyleAttr) {
        private val bracketPaint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                strokeWidth = dp(BRACKET_STROKE_DP)
                color = resolveFocusCyan()
            }

        private val insetPx = dp(INSET_DP)
        private val armLengthPx = dp(ARM_LENGTH_DP)

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val left = insetPx
            val top = insetPx
            val right = width - insetPx
            val bottom = height - insetPx
            if (right <= left || bottom <= top) return
            val arm = minOf(armLengthPx, (right - left) / 4f, (bottom - top) / 4f)

            // Top-left
            canvas.drawLine(left, top + arm, left, top, bracketPaint)
            canvas.drawLine(left, top, left + arm, top, bracketPaint)
            // Top-right
            canvas.drawLine(right - arm, top, right, top, bracketPaint)
            canvas.drawLine(right, top, right, top + arm, bracketPaint)
            // Bottom-left
            canvas.drawLine(left, bottom - arm, left, bottom, bracketPaint)
            canvas.drawLine(left, bottom, left + arm, bottom, bracketPaint)
            // Bottom-right
            canvas.drawLine(right - arm, bottom, right, bottom, bracketPaint)
            canvas.drawLine(right, bottom, right, bottom - arm, bracketPaint)
        }

        private fun resolveFocusCyan(): Int {
            val typed = TypedValue()
            return if (context.theme.resolveAttribute(R.attr.tfFocus, typed, true)) {
                typed.data
            } else {
                DEFAULT_CYAN
            }
        }

        private fun dp(value: Float): Float = value * resources.displayMetrics.density

        companion object {
            private const val INSET_DP = 14f
            private const val ARM_LENGTH_DP = 22f
            private const val BRACKET_STROKE_DP = 2.5f
            private const val DEFAULT_CYAN = 0xFF00D2FF.toInt()
        }
    }
