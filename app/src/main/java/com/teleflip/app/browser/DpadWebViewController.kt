package com.teleflip.app.browser

import kotlin.math.abs

/** Navigation mode of the in-app browser. */
enum class BrowserMode {
    /** D-pad scrolls the viewport; `2`/`8` page up/down. */
    SCROLL,

    /** D-pad steps deterministically through the page's links. */
    LINK_JUMP,

    /** D-pad passes through to native WebView link focus (JS-off light mode). */
    NATIVE_FOCUS,
}

/** Direction of a spatial link step in link-jump mode. */
enum class SpatialDirection {
    /** Towards the link above the current one. */
    UP,

    /** Towards the link below the current one. */
    DOWN,

    /** Towards the link to the left of the current one. */
    LEFT,

    /** Towards the link to the right of the current one. */
    RIGHT,
}

/**
 * Pure-Kotlin state machine for D-pad browser navigation.
 *
 * Holds no Android or WebView reference, so it is unit-testable on the JVM.
 * The Activity translates the returned indices into [BrowserFocusIndexer] calls.
 */
class DpadWebViewController {
    var mode: BrowserMode = BrowserMode.SCROLL
        private set

    /** Number of actionable elements the indexer found on the current page. */
    var linkCount: Int = 0
        private set

    /** Index of the currently highlighted link, or -1 when there is none. */
    var currentIndex: Int = -1
        private set

    /**
     * Called when a page finishes loading (or the indexer re-collects).
     * Resets the highlight to the first link; drops back to [BrowserMode.SCROLL]
     * when the page has no links at all.
     */
    fun onPageLoaded(count: Int) {
        linkCount = count.coerceAtLeast(0)
        currentIndex = if (linkCount > 0) 0 else -1
        if (linkCount == 0 && mode == BrowserMode.LINK_JUMP) {
            mode = BrowserMode.SCROLL
        }
    }

    /**
     * Called when dynamic DOM mutations or post-click refreshes re-index the
     * page. Adopts [preservedIndex] when in range (keeping focus on the same
     * DOM element), otherwise preserves [currentIndex] when still in range or
     * clamps it when the element list shrinks, and drops [BrowserMode.LINK_JUMP]
     * to [BrowserMode.SCROLL] when no interactive elements remain.
     */
    fun onDomReindexed(
        count: Int,
        preservedIndex: Int = -1,
    ): Int {
        linkCount = count.coerceAtLeast(0)
        if (linkCount == 0) {
            currentIndex = -1
            if (mode == BrowserMode.LINK_JUMP) {
                mode = BrowserMode.SCROLL
            }
            return currentIndex
        }
        currentIndex =
            when {
                preservedIndex in 0 until linkCount -> preservedIndex
                currentIndex < 0 -> 0
                currentIndex >= linkCount -> linkCount - 1
                else -> currentIndex
            }
        return currentIndex
    }

    /** Clears link state without changing the mode (e.g. navigation started). */
    fun reset() {
        linkCount = 0
        currentIndex = -1
    }

    /** Forces scroll mode, e.g. when reader mode strips the page's links. */
    fun forceScrollMode() {
        mode = BrowserMode.SCROLL
        currentIndex = -1
    }

    /**
     * Toggles between scroll and link-jump mode.
     * Returns the mode in effect afterwards. Link-jump is refused when the
     * page has no links, so the user is never stranded in an empty mode.
     */
    fun toggleMode(): BrowserMode {
        mode =
            if (mode == BrowserMode.SCROLL) {
                if (linkCount == 0) BrowserMode.SCROLL else BrowserMode.LINK_JUMP
            } else {
                BrowserMode.SCROLL
            }
        return mode
    }

    /**
     * Toggles between scroll and native-focus mode for JS-off light mode,
     * where the JS link indexer is disabled and [linkCount] is 0.
     */
    fun toggleNativeFocusMode(): BrowserMode {
        mode =
            if (mode == BrowserMode.SCROLL) {
                BrowserMode.NATIVE_FOCUS
            } else {
                BrowserMode.SCROLL
            }
        return mode
    }

    /** Steps to the next link (wraps around). Returns the new index, or -1. */
    fun nextLink(): Int {
        if (linkCount == 0) return -1
        currentIndex = (currentIndex + 1) % linkCount
        return currentIndex
    }

    /** Steps to the previous link (wraps around). Returns the new index, or -1. */
    fun previousLink(): Int {
        if (linkCount == 0) return -1
        currentIndex = (currentIndex - 1 + linkCount) % linkCount
        return currentIndex
    }

    /**
     * Jumps to the nth visible link (1-based, matching the `1`–`9` key idiom).
     * Returns the new index, or null when [number] is out of range.
     */
    fun jumpToLink(number: Int): Int? {
        if (number < 1 || number > linkCount) return null
        currentIndex = number - 1
        return currentIndex
    }

    /**
     * Updates [currentIndex] to [index] after an in-WebView spatial step.
     * Returns true when [index] is in range (`0 until linkCount`), false otherwise.
     */
    fun selectIndex(index: Int): Boolean {
        if (index !in 0 until linkCount) return false
        currentIndex = index
        return true
    }

    /**
     * Steps to the nearest link in [direction], by rect geometry.
     * Returns the new index, the current index when nothing lies in that
     * direction, or -1 when the rects are unusable (empty, or stale —
     * size != linkCount, or no current link). -1 is the caller's signal to
     * fall back to DOM-order stepping; staying put is never an error.
     */
    fun stepSpatial(
        rects: List<LinkRect>,
        direction: SpatialDirection,
    ): Int {
        if (rects.size != linkCount) return -1
        if (currentIndex !in rects.indices) return -1
        val current = rects[currentIndex]
        var bestIndex = -1
        var bestScore = Int.MAX_VALUE
        for (index in rects.indices) {
            if (index == currentIndex) continue
            val candidate = rects[index]
            val deltaX = candidate.centerX - current.centerX
            val deltaY = candidate.centerY - current.centerY
            if (!isInDirection(deltaX, deltaY, direction)) continue
            val score = spatialScore(deltaX, deltaY, direction)
            if (score < bestScore) {
                bestScore = score
                bestIndex = index
            }
        }
        if (bestIndex == -1) return currentIndex
        currentIndex = bestIndex
        return bestIndex
    }

    /** Whether a candidate at this centre offset lies in [direction]. */
    private fun isInDirection(
        deltaX: Int,
        deltaY: Int,
        direction: SpatialDirection,
    ): Boolean =
        when (direction) {
            SpatialDirection.UP -> deltaY < 0
            SpatialDirection.DOWN -> deltaY > 0
            SpatialDirection.LEFT -> deltaX < 0
            SpatialDirection.RIGHT -> deltaX > 0
        }

    /** Primary-axis centre distance plus perpendicular-axis centre distance. */
    private fun spatialScore(
        deltaX: Int,
        deltaY: Int,
        direction: SpatialDirection,
    ): Int {
        val vertical = direction == SpatialDirection.UP || direction == SpatialDirection.DOWN
        val primary = if (vertical) abs(deltaY) else abs(deltaX)
        val perpendicular = if (vertical) abs(deltaX) else abs(deltaY)
        return primary + perpendicular
    }
}
