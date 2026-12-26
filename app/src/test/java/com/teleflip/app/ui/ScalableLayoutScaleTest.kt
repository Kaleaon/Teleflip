// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.LayoutRes
import androidx.annotation.StyleRes
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Verifies WCAG 2.2 SC 1.4.4 layout scaling behavior at 1.0x and 2.0x fontScale:
 * key screens, dialogs, and the global softkey bar inflate cleanly across all six
 * TeleFlip palette themes, preserve their resting minHeight at 1.0x, and expand
 * vertically without clipping at 2.0x effective font scale.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [27], qualifiers = "w320dp-h533dp-hdpi", application = Application::class)
class ScalableLayoutScaleTest {
    private val allPaletteThemes =
        listOf(
            R.style.Theme_TeleFlip_Dark,
            R.style.Theme_TeleFlip_Light,
            R.style.Theme_TeleFlip_LcarsTng,
            R.style.Theme_TeleFlip_LcarsBlue,
            R.style.Theme_TeleFlip_MetroZune,
            R.style.Theme_TeleFlip_MetroMagenta,
        )

    private val verifiedLayouts =
        listOf(
            R.layout.layout_softkeys,
            R.layout.view_settings,
            R.layout.view_settings_cat_account,
            R.layout.view_settings_cat_notifications,
            R.layout.view_settings_cat_privacy,
            R.layout.view_settings_cat_appearance,
            R.layout.view_settings_cat_storage,
            R.layout.view_settings_cat_backup,
            R.layout.view_settings_cat_developer,
            R.layout.view_profile,
            R.layout.view_in_call,
            R.layout.view_calls,
            R.layout.view_login,
            R.layout.view_labeled_input,
            R.layout.dialog_chat_folders,
            R.layout.dialog_chat_notification_settings,
            R.layout.dialog_media_viewer,
            R.layout.dialog_proxy_settings,
            R.layout.dialog_mcp_control,
        )

    private fun scaledContext(
        fontScale: Float,
        @StyleRes themeRes: Int = R.style.Theme_TeleFlip_Dark,
    ): Context {
        val base = ApplicationProvider.getApplicationContext<Context>()
        val config = Configuration(base.resources.configuration)
        config.fontScale = fontScale
        val scaled = base.createConfigurationContext(config)
        return ContextThemeWrapper(scaled, themeRes)
    }

    private fun inflateAndMeasure(
        context: Context,
        @LayoutRes layoutRes: Int,
        widthDp: Int = 320,
    ): View {
        val density = context.resources.displayMetrics.density
        val widthPx = (widthDp * density).toInt()
        val view = LayoutInflater.from(context).inflate(layoutRes, null, false)
        view.measure(
            View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
        return view
    }

    @Test
    fun allKeyLayoutsInflateCleanlyAcrossAllSixThemesAt2xScale() {
        for (theme in allPaletteThemes) {
            val ctx = scaledContext(fontScale = FontSizePolicy.MAX_EFFECTIVE_SCALE, themeRes = theme)
            for (layoutRes in verifiedLayouts) {
                val root = inflateAndMeasure(ctx, layoutRes)
                assertTrue(
                    "Layout $layoutRes under theme $theme should measure positive height at 2.0x",
                    root.measuredHeight > 0,
                )
            }
        }
    }

    @Test
    fun softkeyBarAllowsTwoLinesAndPreservesRestingHeight() {
        val ctx1x = scaledContext(1.0f)
        val ctx2x = scaledContext(FontSizePolicy.MAX_EFFECTIVE_SCALE)
        val density = ctx1x.resources.displayMetrics.density
        val minBarPx = (40 * density).toInt()

        val bar1x = inflateAndMeasure(ctx1x, R.layout.layout_softkeys)
        val bar2x = inflateAndMeasure(ctx2x, R.layout.layout_softkeys)

        assertTrue("softkey_bar resting height should be >= 40dp", bar1x.measuredHeight >= minBarPx)
        assertTrue(
            "softkey_bar height at 2.0x (${bar2x.measuredHeight}) should be >= 1.0x (${bar1x.measuredHeight})",
            bar2x.measuredHeight >= bar1x.measuredHeight,
        )

        for (id in listOf(R.id.tv_softkey_left, R.id.tv_softkey_center, R.id.tv_softkey_right)) {
            val tv = bar2x.findViewById<TextView>(id)
            assertNotNull("Softkey label $id must exist", tv)
            assertEquals("Softkey label $id must allow 2 lines", 2, tv.maxLines)
            assertTrue("Softkey label $id must fit its text height at 2.0x", tv.measuredHeight >= tv.lineHeight)
        }
    }

    @Test
    fun migratedControlsPreserveMinHeightAt1xAndExpandAt2x() {
        val ctx1x = scaledContext(1.0f)
        val ctx2x = scaledContext(FontSizePolicy.MAX_EFFECTIVE_SCALE)
        val density = ctx1x.resources.displayMetrics.density

        val notif1x = inflateAndMeasure(ctx1x, R.layout.dialog_chat_notification_settings)
        val notif2x = inflateAndMeasure(ctx2x, R.layout.dialog_chat_notification_settings)
        notif1x.findViewById<LinearLayout>(R.id.layout_custom_duration).visibility = View.VISIBLE
        notif2x.findViewById<LinearLayout>(R.id.layout_custom_duration).visibility = View.VISIBLE
        val widthPx = (320 * density).toInt()
        notif1x.measure(
            View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        notif2x.measure(
            View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )

        val unitMin1x = notif1x.findViewById<TextView>(R.id.btn_unit_minutes)
        val unitMin2x = notif2x.findViewById<TextView>(R.id.btn_unit_minutes)
        assertTrue("34dp unit button should preserve >= 34dp at 1.0x", unitMin1x.measuredHeight >= (34 * density).toInt())
        assertTrue(
            "Unit button should stay >= 1.0x height at 2.0x",
            unitMin2x.measuredHeight >= unitMin1x.measuredHeight,
        )

        val labeled1x = inflateAndMeasure(ctx1x, R.layout.view_labeled_input)
        val labeled2x = inflateAndMeasure(ctx2x, R.layout.view_labeled_input)
        val input1x = labeled1x.findViewById<TextView>(R.id.et_labeled_input_field)
        val input2x = labeled2x.findViewById<TextView>(R.id.et_labeled_input_field)
        assertTrue("et_labeled_input_field should preserve >= 44dp at 1.0x", input1x.measuredHeight >= (44 * density).toInt())
        assertTrue(
            "et_labeled_input_field should expand or maintain height at 2.0x",
            input2x.measuredHeight >= input1x.measuredHeight,
        )
    }
}
