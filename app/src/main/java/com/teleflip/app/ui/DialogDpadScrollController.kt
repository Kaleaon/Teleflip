package com.teleflip.app.ui

import android.view.ViewGroup
import android.widget.ScrollView

internal class DialogDpadScrollController(
    private val scrollView: ScrollView,
    private val defaultStepDp: Int = DEFAULT_SCROLL_STEP_DP,
    private val stepDivisor: Int = SCROLL_STEP_DIVISOR,
) {
    init {
        scrollView.isFocusable = true
        scrollView.isFocusableInTouchMode = true
        scrollView.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
    }

    fun isFocused(): Boolean = scrollView.isFocused

    fun focus(): Boolean = scrollView.requestFocus()

    fun resetScroll() {
        scrollView.scrollTo(0, 0)
    }

    fun maxScrollY(): Int {
        val child = scrollView.getChildAt(0) ?: return 0
        val visibleHeight = (scrollView.height - scrollView.paddingTop - scrollView.paddingBottom).coerceAtLeast(0)
        return (child.height - visibleHeight).coerceAtLeast(0)
    }

    fun canScroll(): Boolean = maxScrollY() > 0

    fun scrollStepPx(): Int {
        val minStepPx = (defaultStepDp * scrollView.resources.displayMetrics.density).toInt().coerceAtLeast(1)
        val visibleHeight = (scrollView.height - scrollView.paddingTop - scrollView.paddingBottom).coerceAtLeast(0)
        return (visibleHeight / stepDivisor).coerceAtLeast(minStepPx)
    }

    fun handleDpadUpWhenFocused(onAtTop: (() -> Boolean)? = null): Boolean {
        if (scrollView.scrollY > 0) {
            scrollView.smoothScrollBy(0, -scrollStepPx())
            return true
        }
        return onAtTop?.invoke() ?: true
    }

    fun handleDpadDownWhenFocused(onAtBottom: () -> Boolean): Boolean {
        if (scrollView.scrollY < maxScrollY()) {
            scrollView.smoothScrollBy(0, scrollStepPx())
            return true
        }
        return onAtBottom()
    }

    companion object {
        const val DEFAULT_SCROLL_STEP_DP = 48
        const val SCROLL_STEP_DIVISOR = 3
    }
}
