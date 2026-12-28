package com.teleflip.app.browser

import android.content.Context
import android.webkit.WebView
import com.teleflip.app.ui.MenuOption

/**
 * Storage, WebView application, reload, and announcement hooks for a
 * [BrowserCycleController], grouped so the controller constructor stays
 * concise and within static-analysis parameter limits.
 */
class BrowserCycleBinding<T : Any>(
    val policy: BrowserCyclePolicy<T>,
    val readStored: (Context) -> T,
    val writeStored: (Context, T) -> Unit,
    val applyValue: (WebView, T) -> Unit,
    val reloadOnCycle: Boolean = false,
    val shouldApplyOnCycle: () -> Boolean = { true },
    val announcementFor: (T) -> String = policy::announcement,
)

/**
 * Generic controller for cyclic multi-option browser settings, owned
 * outside [BrowserActivity] behind [BrowserModeControllers] like
 * [BrowserFontFamilyController].
 *
 * The persisted choice (defaulting to [binding]'s policy default) is
 * applied to this session's [WebView] at construction — before any page
 * loads — and each menu tap cycles to the next option, persists it,
 * applies it (and reloads when configured) unless gated by
 * [BrowserCycleBinding.shouldApplyOnCycle], and announces the choice.
 *
 * A mini-app session ([allowChoice] false) always keeps the default
 * and never shows the menu entry.
 */
class BrowserCycleController<T : Any>(
    private val webView: WebView,
    private val context: Context,
    private val announce: (String) -> Unit,
    private val binding: BrowserCycleBinding<T>,
    private val allowChoice: Boolean = true,
) {
    init {
        apply(current())
    }

    fun current(): T =
        binding.policy.effective(
            binding.readStored(context),
            allowChoice,
        )

    fun cycle() {
        if (!allowChoice) return
        val nextValue = binding.policy.next(current())
        binding.writeStored(context, nextValue)
        if (binding.shouldApplyOnCycle()) {
            apply(nextValue)
            if (binding.reloadOnCycle) {
                webView.reload()
            }
        }
        announce(binding.announcementFor(nextValue))
    }

    /** The setting entry for the LSK menu, dynamic label carrying the choice. */
    fun addMenuEntry(options: MutableList<MenuOption>) {
        if (!allowChoice) return
        options.add(MenuOption(options.size + 1, binding.policy.menuLabel(current())) { cycle() })
    }

    private fun apply(value: T) {
        binding.applyValue(webView, binding.policy.sanitize(value))
    }
}
