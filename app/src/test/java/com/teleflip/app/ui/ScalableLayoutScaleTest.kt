// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.graphics.Typeface
import android.util.DisplayMetrics
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.LayoutRes
import androidx.annotation.StyleRes
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.R
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Verifies WCAG 2.2 SC 1.4.4 layout scaling behavior at 1.0x and 2.0x fontScale:
 * key screens, dialogs, the global softkey bar, and programmatically built controls
 * inflate cleanly across all six TeleFlip palette themes, preserve their resting
 * minHeight (>= 24dp) at 1.0x across hdpi/xhdpi/xxhdpi, and expand vertically
 * without clipping at 2.0x effective font scale.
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

    private val verifiedDensities =
        listOf(
            DisplayMetrics.DENSITY_HIGH to 1.5f,
            DisplayMetrics.DENSITY_XHIGH to 2.0f,
            DisplayMetrics.DENSITY_XXHIGH to 3.0f,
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
        densityDpi: Int = DisplayMetrics.DENSITY_HIGH,
    ): Context {
        val base = ApplicationProvider.getApplicationContext<Context>()
        val config = Configuration(base.resources.configuration)
        config.fontScale = fontScale
        config.densityDpi = densityDpi
        val scaled = base.createConfigurationContext(config)
        return ContextThemeWrapper(scaled, themeRes)
    }

    private fun measureView(
        view: View,
        widthPx: Int,
        widthMode: Int = View.MeasureSpec.EXACTLY,
    ) {
        view.measure(
            View.MeasureSpec.makeMeasureSpec(widthPx, widthMode),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
    }

    private fun inflateAndMeasure(
        context: Context,
        @LayoutRes layoutRes: Int,
        widthDp: Int = 320,
    ): View {
        val density = context.resources.displayMetrics.density
        val widthPx = (widthDp * density).toInt()
        val view = LayoutInflater.from(context).inflate(layoutRes, null, false)
        measureView(view, widthPx)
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

    @Test
    fun scalableControlsHelperEnforcesMinTargetsAt1xAndExpandsAt2xAcrossDensities() {
        val buttonSpecs =
            listOf(
                Triple("Disable", 11f, ScalableControls.COMPACT_36_MIN_HEIGHT_DP),
                Triple("▲ Up", 12f, ScalableControls.COMPACT_34_MIN_HEIGHT_DP),
                Triple("[x] Family Chat", 14f, ScalableControls.COMPACT_38_MIN_HEIGHT_DP),
                Triple("Tiny", 11f, 16),
            )

        for ((densityDpi, expectedDensity) in verifiedDensities) {
            val ctx1x = scaledContext(fontScale = 1.0f, densityDpi = densityDpi)
            val ctx2x = scaledContext(fontScale = FontSizePolicy.MAX_EFFECTIVE_SCALE, densityDpi = densityDpi)
            assertEquals("Density for dpi=$densityDpi", expectedDensity, ctx1x.resources.displayMetrics.density, 0.01f)

            for ((label, textSp, requestedMinDp) in buttonSpecs) {
                val expectedMinDp = requestedMinDp.coerceAtLeast(ScalableControls.MIN_TARGET_DP)
                val btn1x = buildMeasuredHelperButton(ctx1x, label, textSp, requestedMinDp)
                val btn2x = buildMeasuredHelperButton(ctx2x, label, textSp, requestedMinDp)
                assertScalableTextView(
                    label = "helperButton($label, min=${requestedMinDp}dp, dpi=$densityDpi)",
                    view1x = btn1x,
                    view2x = btn2x,
                    expectedMinHeightDp = expectedMinDp,
                    density = expectedDensity,
                )
            }

            val badge1x = buildMeasuredHelperBadge(ctx1x, "9")
            val badge2x = buildMeasuredHelperBadge(ctx2x, "9")
            assertEquals(ViewGroup.LayoutParams.WRAP_CONTENT, badge1x.layoutParams.width)
            assertEquals(ViewGroup.LayoutParams.WRAP_CONTENT, badge1x.layoutParams.height)
            assertScalableTextView(
                label = "speedDialBadge(dpi=$densityDpi)",
                view1x = badge1x,
                view2x = badge2x,
                expectedMinHeightDp = ScalableControls.MIN_TARGET_DP,
                density = expectedDensity,
                requireMinWidth = true,
            )

            val chip1x = buildMeasuredHelperChip(ctx1x, "🕒 Recent")
            val chip2x = buildMeasuredHelperChip(ctx2x, "🕒 Recent")
            assertEquals(Gravity.CENTER_VERTICAL, chip1x.gravity and Gravity.VERTICAL_GRAVITY_MASK)
            assertScalableTextView(
                label = "searchChip(dpi=$densityDpi)",
                view1x = chip1x,
                view2x = chip2x,
                expectedMinHeightDp = ScalableControls.MIN_TARGET_DP,
                density = expectedDensity,
                requireMinWidth = true,
            )
        }
    }

    @Test
    fun affectedProgrammaticBuildersScaleAcrossDensitiesAndAllSixThemes() {
        val sampleLink =
            TdApi.ChatFolderInviteLink().apply {
                name = "Work Team"
                inviteLink = "https://t.me/addlist/sample123"
                chatIds = longArrayOf(1L, 2L)
            }

        for ((densityDpi, expectedDensity) in verifiedDensities) {
            for (theme in allPaletteThemes) {
                val ctx1x = scaledContext(fontScale = 1.0f, themeRes = theme, densityDpi = densityDpi)
                val ctx2x = scaledContext(fontScale = FontSizePolicy.MAX_EFFECTIVE_SCALE, themeRes = theme, densityDpi = densityDpi)
                val widthPx = (320 * expectedDensity).toInt()

                val card1x = buildShareLinkCard(ctx1x, sampleLink, onCopy = {}, onEdit = {}, onRevoke = {})
                val card2x = buildShareLinkCard(ctx2x, sampleLink, onCopy = {}, onEdit = {}, onRevoke = {})
                measureView(card1x, widthPx)
                measureView(card2x, widthPx)
                val shareButtons1x = collectButtons(card1x)
                val shareButtons2x = collectButtons(card2x)
                assertEquals(3, shareButtons1x.size)
                for (i in shareButtons1x.indices) {
                    assertScalableTextView(
                        label = "shareCardButton[$i](theme=$theme, dpi=$densityDpi)",
                        view1x = shareButtons1x[i],
                        view2x = shareButtons2x[i],
                        expectedMinHeightDp = ScalableControls.COMPACT_34_MIN_HEIGHT_DP,
                        density = expectedDensity,
                    )
                }

                val action1x = buildActionButton(ctx1x, "Delete", enabled = true, isDestructive = true, desc = "Delete folder") {}
                val action2x = buildActionButton(ctx2x, "Delete", enabled = true, isDestructive = true, desc = "Delete folder") {}
                measureView(action1x, (100 * expectedDensity).toInt())
                measureView(action2x, (100 * expectedDensity).toInt())
                assertScalableTextView(
                    label = "folderActionButton(theme=$theme, dpi=$densityDpi)",
                    view1x = action1x,
                    view2x = action2x,
                    expectedMinHeightDp = ScalableControls.COMPACT_34_MIN_HEIGHT_DP,
                    density = expectedDensity,
                )

                val chip1x = buildMeasuredRecentSearchChip(ctx1x, "telegram")
                val chip2x = buildMeasuredRecentSearchChip(ctx2x, "telegram")
                assertEquals(Gravity.CENTER_VERTICAL, chip1x.gravity and Gravity.VERTICAL_GRAVITY_MASK)
                assertScalableTextView(
                    label = "recentSearchChip(theme=$theme, dpi=$densityDpi)",
                    view1x = chip1x,
                    view2x = chip2x,
                    expectedMinHeightDp = ScalableControls.MIN_TARGET_DP,
                    density = expectedDensity,
                    requireMinWidth = true,
                )
            }
        }
    }

    private fun buildMeasuredHelperButton(
        context: Context,
        label: String,
        textSp: Float,
        minHeightDp: Int,
    ): Button {
        val btn =
            Button(context).apply {
                text = label
                textSize = textSp
                setBackgroundResource(R.drawable.bg_item_selector)
                layoutParams = ScalableControls.fullWidthRowLayoutParams(context)
                ScalableControls.configureScalableButton(button = this, minHeightDp = minHeightDp)
            }
        val widthPx = (160 * context.resources.displayMetrics.density).toInt()
        measureView(btn, widthPx)
        return btn
    }

    private fun buildMeasuredHelperBadge(
        context: Context,
        slotLabel: String,
    ): TextView {
        val badge =
            TextView(context).apply {
                text = slotLabel
                textSize = 13f
                typeface = Typeface.DEFAULT_BOLD
                setBackgroundResource(R.drawable.bg_speed_dial_badge)
                layoutParams = ScalableControls.wrapContentRowLayoutParams(context, marginEndDp = 8)
                ScalableControls.configureScalableBadge(badge = this)
            }
        measureView(badge, 0, View.MeasureSpec.UNSPECIFIED)
        return badge
    }

    private fun buildMeasuredHelperChip(
        context: Context,
        label: String,
    ): TextView {
        val chip =
            TextView(context).apply {
                text = label
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setBackgroundResource(R.drawable.bg_tab_indicator)
                layoutParams = ScalableControls.wrapContentRowLayoutParams(context)
                ScalableControls.configureScalableChip(chip = this)
            }
        measureView(chip, 0, View.MeasureSpec.UNSPECIFIED)
        return chip
    }

    private fun buildMeasuredRecentSearchChip(
        context: Context,
        query: String,
    ): TextView {
        val container = LinearLayout(context)
        val chipsRow = LinearLayout(context)
        val header = TextView(context)
        val helper = SearchRecentsViewHelper(context, container, chipsRow, header) {}
        assertTrue(helper.renderQueries(listOf(query)))
        measureView(chipsRow, 0, View.MeasureSpec.UNSPECIFIED)
        return chipsRow.getChildAt(0) as TextView
    }

    private fun collectButtons(group: ViewGroup): List<Button> {
        val result = mutableListOf<Button>()
        for (i in 0 until group.childCount) {
            val child = group.getChildAt(i)
            when (child) {
                is Button -> result.add(child)
                is ViewGroup -> result.addAll(collectButtons(child))
            }
        }
        return result
    }

    private fun assertScalableTextView(
        label: String,
        view1x: TextView,
        view2x: TextView,
        expectedMinHeightDp: Int,
        density: Float,
        requireMinWidth: Boolean = false,
    ) {
        val minTargetPx = (ScalableControls.MIN_TARGET_DP * density).toInt()
        val expectedMinPx = (expectedMinHeightDp * density).toInt()

        assertEquals("$label 1x layoutParams.height must be WRAP_CONTENT", ViewGroup.LayoutParams.WRAP_CONTENT, view1x.layoutParams.height)
        assertEquals("$label 2x layoutParams.height must be WRAP_CONTENT", ViewGroup.LayoutParams.WRAP_CONTENT, view2x.layoutParams.height)
        assertTrue(
            "$label at 1.0x (${view1x.measuredHeight}px) must be >= 24dp (${minTargetPx}px)",
            view1x.measuredHeight >= minTargetPx,
        )
        assertTrue(
            "$label at 1.0x (${view1x.measuredHeight}px) must preserve >= ${expectedMinHeightDp}dp (${expectedMinPx}px)",
            view1x.measuredHeight >= expectedMinPx,
        )
        if (requireMinWidth) {
            assertTrue(
                "$label width at 1.0x (${view1x.measuredWidth}px) must be >= 24dp (${minTargetPx}px)",
                view1x.measuredWidth >= minTargetPx,
            )
        }
        val required2xHeight = view2x.lineHeight + view2x.paddingTop + view2x.paddingBottom
        assertTrue(
            "$label at 2.0x (${view2x.measuredHeight}px) must fit lineHeight+padding (${required2xHeight}px)",
            view2x.measuredHeight >= required2xHeight,
        )
        assertTrue(
            "$label height at 2.0x (${view2x.measuredHeight}px) must be >= 1.0x (${view1x.measuredHeight}px)",
            view2x.measuredHeight >= view1x.measuredHeight,
        )
    }
}
