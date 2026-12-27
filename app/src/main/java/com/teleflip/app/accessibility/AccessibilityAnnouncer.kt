// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.accessibility

import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.HorizontalScrollView
import android.widget.ScrollView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.R

/**
 * Shared live-region announcer for transient and non-text container announcements.
 *
 * Attaches or reuses a single hidden, non-focusable [View.ACCESSIBILITY_LIVE_REGION_POLITE]
 * [TextView] on the host window or root [ViewGroup] for transient announcements
 * while keeping flip-phone D-pad focus order untouched.
 */
internal object AccessibilityAnnouncer {
    fun announce(
        anchor: View?,
        message: CharSequence?,
    ) {
        val text = message?.toString()?.takeIf { it.isNotBlank() } ?: return
        val host = anchor?.let { findHostContainer(it) } ?: return
        val announcer = getOrCreateAnnouncerView(host)
        if (announcer.text?.toString() == text) {
            announcer.text = ""
        }
        announcer.text = text
    }

    internal fun findAnnouncerView(anchor: View?): TextView? = anchor?.let { findHostContainer(it) }?.findViewById(R.id.accessibility_live_region_announcer)

    private fun findHostContainer(anchor: View): ViewGroup? {
        val root = anchor.rootView
        val content = root?.findViewById<ViewGroup>(android.R.id.content)
        return when {
            content != null && canHostAnnouncer(content) -> content
            root is ViewGroup && canHostAnnouncer(root) -> root
            anchor is ViewGroup && canHostAnnouncer(anchor) -> anchor
            anchor.parent is ViewGroup && canHostAnnouncer(anchor.parent as ViewGroup) -> anchor.parent as ViewGroup
            else -> null
        }
    }

    private fun canHostAnnouncer(container: ViewGroup): Boolean =
        container !is ScrollView &&
            container !is HorizontalScrollView &&
            container !is RecyclerView &&
            container !is AdapterView<*>

    private fun getOrCreateAnnouncerView(host: ViewGroup): TextView {
        val existing = host.findViewById<TextView>(R.id.accessibility_live_region_announcer)
        if (existing != null) return existing
        val announcer =
            TextView(host.context).apply {
                id = R.id.accessibility_live_region_announcer
                isFocusable = false
                isFocusableInTouchMode = false
                focusable = View.NOT_FOCUSABLE
                isClickable = false
                isLongClickable = false
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
                accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
                visibility = View.VISIBLE
                alpha = 0f
                layoutParams = ViewGroup.LayoutParams(0, 0)
            }
        host.addView(announcer)
        return announcer
    }
}
