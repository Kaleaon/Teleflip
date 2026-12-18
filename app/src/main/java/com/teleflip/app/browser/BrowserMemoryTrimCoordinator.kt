// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import com.teleflip.app.model.MemoryTrimPolicy

/**
 * Coordinates two-tier memory trim and resume restoration for `:browser`
 * controllers aligned with [MemoryTrimPolicy].
 *
 * Kept outside [BrowserActivity] and [BrowserModeControllers] so both
 * stay within Detekt's `LargeClass` and `TooManyFunctions` thresholds.
 */
internal class BrowserMemoryTrimCoordinator(
    private val newWindowController: BrowserNewWindowController,
    private val pageErrorsController: BrowserPageErrorsController,
    private val offscreenPreRasterController: BrowserOffscreenPreRasterController,
    private val faviconController: BrowserFaviconController,
    private val softwareRenderingController: BrowserSoftwareRenderingController,
) {
    fun onTrimMemory(level: Int) {
        if (MemoryTrimPolicy.shouldClearHeavyCaches(level)) {
            newWindowController.destroy()
            pageErrorsController.clear()
            offscreenPreRasterController.suspendForMemoryTrim()
        }
        if (MemoryTrimPolicy.shouldClearLookupCaches(level)) {
            faviconController.clear()
            softwareRenderingController.suspendForMemoryTrim()
        }
    }

    fun onResume() {
        offscreenPreRasterController.restoreAfterMemoryTrim()
        softwareRenderingController.restoreAfterMemoryTrim()
    }
}
