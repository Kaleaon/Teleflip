// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.content.Context
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Shared sizing helpers for programmatically constructed buttons, chips, and
 * badges (WCAG 2.2 SC 1.4.4 Resize Text and SC 2.5.8 Target Size Minimum).
 *
 * Keeps resting `minHeight` and balanced vertical padding aligned with
 * `Widget.TeleFlip.Button.Compact*` in `res/values/styles.xml` while ensuring
 * `WRAP_CONTENT` height and a >= 24dp touch target floor across all densities.
 */
object ScalableControls {
    const val MIN_TARGET_DP: Int = 24
    const val COMPACT_34_MIN_HEIGHT_DP: Int = 34
    const val COMPACT_36_MIN_HEIGHT_DP: Int = 36
    const val COMPACT_38_MIN_HEIGHT_DP: Int = 38

    const val PADDING_V_COMPACT_24_DP: Int = 2
    const val PADDING_V_COMPACT_34_DP: Int = 4
    const val PADDING_V_COMPACT_38_DP: Int = 6

    const val CHIP_PADDING_H_DP: Int = 10
    const val CHIP_PADDING_V_DP: Int = 4

    const val BADGE_PADDING_H_DP: Int = 6
    const val BADGE_PADDING_V_DP: Int = 2

    private const val MEDIUM_COMPACT_THRESHOLD_DP: Int = 32

    fun dpToPx(
        context: Context,
        dp: Int,
    ): Int = (dp * context.resources.displayMetrics.density).toInt()

    /**
     * Returns balanced vertical padding matching `styles.xml` (`Compact24..28`: 2dp,
     * `Compact32..36`: 4dp, `Compact38` / `Action40+`: 6dp).
     */
    fun verticalPaddingDpForMinHeight(minHeightDp: Int): Int =
        when {
            minHeightDp >= COMPACT_38_MIN_HEIGHT_DP -> PADDING_V_COMPACT_38_DP
            minHeightDp >= MEDIUM_COMPACT_THRESHOLD_DP -> PADDING_V_COMPACT_34_DP
            else -> PADDING_V_COMPACT_24_DP
        }

    fun weightedRowLayoutParams(
        context: Context,
        weight: Float = 1f,
        marginEndDp: Int = 0,
    ): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(
            0,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            weight,
        ).apply {
            if (marginEndDp > 0) {
                marginEnd = dpToPx(context, marginEndDp)
            }
        }

    fun fullWidthRowLayoutParams(
        context: Context,
        bottomMarginDp: Int = 0,
    ): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply {
            if (bottomMarginDp > 0) {
                bottomMargin = dpToPx(context, bottomMarginDp)
            }
        }

    fun wrapContentRowLayoutParams(
        context: Context,
        marginEndDp: Int = 0,
    ): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply {
            if (marginEndDp > 0) {
                marginEnd = dpToPx(context, marginEndDp)
            }
        }

    /**
     * Configures a programmatic [Button] with `WRAP_CONTENT` height, a density-scaled
     * `minHeight` and `minWidth` floored at [MIN_TARGET_DP], and balanced vertical padding.
     * Call after setting the button's background drawable so padding is not overwritten.
     */
    fun configureScalableButton(
        button: Button,
        minHeightDp: Int,
        minWidthDp: Int = MIN_TARGET_DP,
        verticalPaddingDp: Int = verticalPaddingDpForMinHeight(minHeightDp),
        horizontalPaddingDp: Int? = null,
    ): Button {
        val ctx = button.context
        val minHeightPx = dpToPx(ctx, minHeightDp.coerceAtLeast(MIN_TARGET_DP))
        val minWidthPx = dpToPx(ctx, minWidthDp.coerceAtLeast(MIN_TARGET_DP))
        val padVPx = dpToPx(ctx, verticalPaddingDp)
        val padLeftPx = horizontalPaddingDp?.let { dpToPx(ctx, it) } ?: button.paddingLeft
        val padRightPx = horizontalPaddingDp?.let { dpToPx(ctx, it) } ?: button.paddingRight

        button.minHeight = minHeightPx
        button.minimumHeight = minHeightPx
        button.minWidth = minWidthPx
        button.minimumWidth = minWidthPx
        button.setPadding(padLeftPx, padVPx, padRightPx, padVPx)
        button.layoutParams =
            button.layoutParams?.apply {
                height = ViewGroup.LayoutParams.WRAP_CONTENT
            } ?: ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        return button
    }

    /**
     * Configures a clickable chip [TextView] with `WRAP_CONTENT` height, a >= 24dp
     * target floor, [Gravity.CENTER_VERTICAL], and balanced padding.
     */
    fun configureScalableChip(
        chip: TextView,
        minHeightDp: Int = MIN_TARGET_DP,
        minWidthDp: Int = MIN_TARGET_DP,
        horizontalPaddingDp: Int = CHIP_PADDING_H_DP,
        verticalPaddingDp: Int = CHIP_PADDING_V_DP,
    ): TextView {
        val ctx = chip.context
        val minHeightPx = dpToPx(ctx, minHeightDp.coerceAtLeast(MIN_TARGET_DP))
        val minWidthPx = dpToPx(ctx, minWidthDp.coerceAtLeast(MIN_TARGET_DP))
        val padHPx = dpToPx(ctx, horizontalPaddingDp)
        val padVPx = dpToPx(ctx, verticalPaddingDp)

        chip.minHeight = minHeightPx
        chip.minimumHeight = minHeightPx
        chip.minWidth = minWidthPx
        chip.minimumWidth = minWidthPx
        chip.gravity = Gravity.CENTER_VERTICAL
        chip.setPadding(padHPx, padVPx, padHPx, padVPx)
        chip.layoutParams =
            chip.layoutParams?.apply {
                height = ViewGroup.LayoutParams.WRAP_CONTENT
            } ?: ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        return chip
    }

    /**
     * Configures a badge [TextView] (such as a speed-dial slot indicator) with
     * `WRAP_CONTENT` width and height, >= 24dp `minWidth` and `minHeight`, centered
     * text, and balanced padding so digits expand cleanly at 200% font scale.
     */
    fun configureScalableBadge(
        badge: TextView,
        minSizeDp: Int = MIN_TARGET_DP,
        horizontalPaddingDp: Int = BADGE_PADDING_H_DP,
        verticalPaddingDp: Int = BADGE_PADDING_V_DP,
    ): TextView {
        val ctx = badge.context
        val minSizePx = dpToPx(ctx, minSizeDp.coerceAtLeast(MIN_TARGET_DP))
        val padHPx = dpToPx(ctx, horizontalPaddingDp)
        val padVPx = dpToPx(ctx, verticalPaddingDp)

        badge.minWidth = minSizePx
        badge.minimumWidth = minSizePx
        badge.minHeight = minSizePx
        badge.minimumHeight = minSizePx
        badge.gravity = Gravity.CENTER
        badge.setPadding(padHPx, padVPx, padHPx, padVPx)
        badge.layoutParams =
            badge.layoutParams?.apply {
                width = ViewGroup.LayoutParams.WRAP_CONTENT
                height = ViewGroup.LayoutParams.WRAP_CONTENT
            } ?: ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        return badge
    }
}
