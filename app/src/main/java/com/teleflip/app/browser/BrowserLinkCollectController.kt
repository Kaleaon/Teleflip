// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

/**
 * The link-collect generation, owned
 * outside [BrowserActivity] behind
 * [BrowserModeControllers] like the other
 * page-state handlers: every asynchronous
 * link count — link mode's, reader
 * mode's, and page-finished alike —
 * starts in a generation
 * and may only apply while that
 * generation is still current, so a count
 * for a page Joe has left can no longer
 * overwrite the count, highlight, or mode
 * of the page he is on.
 *
 * Whether a count may apply is
 * [BrowserLinkCollect]'s call. The
 * generation is held in memory only, as
 * the token it replaces was; mini-app
 * and private-mode sessions get the same
 * rule, and nothing is stored or logged.
 */
class BrowserLinkCollectController {
    // Process-wide, not per controller: a
    // renderer-death rebuild constructs a
    // fresh controller, and a generation
    // that restarted from zero could let a
    // count started before the rebuild
    // match the new page's generation.
    private var generation: Int
        get() = sharedGeneration
        set(value) {
            sharedGeneration = value
        }

    /** The page or mode moved on: counts still in flight are stale. */
    fun invalidate() {
        generation++
    }

    /** A collect is starting: the generation it must still be in to apply. */
    fun begin(): Int = ++generation

    /** Whether a collect from [started] is still in the current generation. */
    fun isCurrent(started: Int): Boolean = BrowserLinkCollect.isCurrent(started, generation)

    /** Whether a reader-mode count from [started] may be applied now. */
    fun shouldApplyReaderCount(
        started: Int,
        readerModeOn: Boolean,
        activityGone: Boolean,
    ): Boolean = BrowserLinkCollect.shouldApplyReaderCount(started, generation, readerModeOn, activityGone)

    /** Whether a page-finished count from [started] may be applied now. */
    fun shouldApplyPageCount(
        started: Int,
        lightModeOn: Boolean,
        activityGone: Boolean,
    ): Boolean = BrowserLinkCollect.shouldApplyPageCount(started, generation, lightModeOn, activityGone)

    private companion object {
        var sharedGeneration = 0
    }
}
