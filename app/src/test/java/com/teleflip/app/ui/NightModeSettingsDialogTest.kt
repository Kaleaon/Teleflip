// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.content.res.Configuration
import android.view.KeyEvent
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.android.controller.ActivityController
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper

@RunWith(AndroidJUnit4::class)
class NightModeSettingsDialogTest {
    private lateinit var controller: ActivityController<AppCompatActivity>
    private lateinit var activity: AppCompatActivity

    @Before
    fun setUp() {
        controller = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume().visible()
        activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)
        activity.getSharedPreferences(ThemeApplier.PREFS_NAME, 0).edit().clear().commit()
    }

    @After
    fun tearDown() {
        controller.pause().stop().destroy()
        ShadowLooper.idleMainLooper()
    }

    private fun layoutMenu(dialog: OptionsMenuDialog): RecyclerView {
        ShadowLooper.idleMainLooper()
        val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)
        assertNotNull(rv)
        rv!!.measure(
            View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY),
        )
        rv.layout(0, 0, 320, 480)
        ShadowLooper.idleMainLooper()
        return rv
    }

    @Test
    fun isSystemDarkReadsConfigurationUiModeNightMask() {
        val config = activity.resources.configuration
        config.uiMode = (config.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or Configuration.UI_MODE_NIGHT_NO
        assertFalse(ThemeApplier.isSystemDark(activity))

        config.uiMode = (config.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or Configuration.UI_MODE_NIGHT_YES
        assertTrue(ThemeApplier.isSystemDark(activity))
    }

    @Test
    fun effectivePaletteIdFollowsSystemDarkWhenModeIsSystem() {
        ThemeApplier.storePalette(activity, ThemePalettes.TELEFLIP_LIGHT.id)
        ThemeApplier.storeNightMode(activity, NightModePolicy.SYSTEM.id)

        val config = activity.resources.configuration
        config.uiMode = (config.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or Configuration.UI_MODE_NIGHT_YES
        assertEquals(ThemePalettes.TELEFLIP_DARK.id, ThemeApplier.effectivePaletteId(activity))

        config.uiMode = (config.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or Configuration.UI_MODE_NIGHT_NO
        assertEquals(ThemePalettes.TELEFLIP_LIGHT.id, ThemeApplier.effectivePaletteId(activity))
    }

    @Test
    fun storeNightSchedulePersistsNormalizedHours() {
        assertEquals(NightModePolicy.NIGHT_START_HOUR, ThemeApplier.currentNightStartHour(activity))
        assertEquals(NightModePolicy.NIGHT_END_HOUR, ThemeApplier.currentNightEndHour(activity))

        ThemeApplier.storeNightSchedule(activity, startHour = 22, endHour = 6)
        assertEquals(22, ThemeApplier.currentNightStartHour(activity))
        assertEquals(6, ThemeApplier.currentNightEndHour(activity))

        ThemeApplier.storeNightSchedule(activity, startHour = 25, endHour = -1)
        assertEquals(1, ThemeApplier.currentNightStartHour(activity))
        assertEquals(23, ThemeApplier.currentNightEndHour(activity))
    }

    @Test
    fun dialogRendersSixRowsBannerAndHelperTextAndAppliesSystemMode() {
        ThemeApplier.storeNightSchedule(activity, startHour = 22, endHour = 6)
        ThemeApplier.storeNightMode(activity, NightModePolicy.AUTO.id)

        var appliedCount = 0
        val dialog =
            showNightModeSettingsDialog(
                activity = activity,
                onApplied = { appliedCount++ },
                onCancel = {},
            )
        val rv = layoutMenu(dialog)

        assertEquals(6, rv.adapter?.itemCount)
        assertEquals(
            "Active: Scheduled (10 PM - 6 AM)",
            dialog.findViewById<TextView>(R.id.tv_menu_banner)?.text?.toString(),
        )
        assertEquals(
            "Use D-pad or keys 1-6. Manual theme is kept when Off.",
            dialog.findViewById<TextView>(R.id.tv_menu_subhint)?.text?.toString(),
        )

        // Key 3 selects System Default
        dialog.onKeyDown(KeyEvent.KEYCODE_3, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_3))
        ShadowLooper.idleMainLooper()

        assertEquals(NightModePolicy.SYSTEM.id, ThemeApplier.currentNightModeId(activity))
        assertEquals(1, appliedCount)
        assertFalse(dialog.isShowing)
    }

    @Test
    fun selectingStartHourSavesHourActivatesAutoAndInvokesOnApplied() {
        ThemeApplier.storeNightMode(activity, NightModePolicy.OFF.id)
        ThemeApplier.storeNightSchedule(activity, startHour = 20, endHour = 7)

        var appliedCount = 0
        val dialog =
            showNightModeSettingsDialog(
                activity = activity,
                onApplied = { appliedCount++ },
                onCancel = {},
            )
        layoutMenu(dialog)

        // Key 5 opens Start Hour picker
        dialog.onKeyDown(KeyEvent.KEYCODE_5, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_5))
        ShadowLooper.idleMainLooper()

        val hourDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(hourDialog)
        assertTrue(hourDialog!!.isShowing)
        layoutMenu(hourDialog)

        // Start hour defaults to 20 -> page 2 (hours 18..23): index 0 = 18 (6 PM), index 4 = 22 (10 PM)
        hourDialog.onKeyDown(KeyEvent.KEYCODE_5, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_5))
        ShadowLooper.idleMainLooper()

        assertEquals(22, ThemeApplier.currentNightStartHour(activity))
        assertEquals(7, ThemeApplier.currentNightEndHour(activity))
        assertEquals(NightModePolicy.AUTO.id, ThemeApplier.currentNightModeId(activity))
        assertEquals(1, appliedCount)
    }
}
