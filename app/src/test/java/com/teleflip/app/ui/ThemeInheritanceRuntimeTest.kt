// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ThemeInheritanceRuntimeTest {
    private class TestExportDialog(context: Context) : BaseDialog(context) {
        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            setContentView(R.layout.dialog_export_progress)
        }
    }

    @Test
    fun baseDialogInheritsActivePaletteTokens() {
        val baseContext = ApplicationProvider.getApplicationContext<Context>()
        val palettes =
            listOf(
                ThemePalettes.TELEFLIP_LIGHT,
                ThemePalettes.LCARS_TNG,
                ThemePalettes.METRO_ZUNE,
            )
        for (palette in palettes) {
            val themedContext = ContextThemeWrapper(baseContext, ThemeApplier.styleResFor(palette.id))
            val dialog = TestExportDialog(themedContext)
            assertEquals(
                "${palette.id}: tfSurface",
                palette.card,
                ThemeApplier.resolveColor(dialog.context, R.attr.tfSurface),
            )
            assertEquals(
                "${palette.id}: tfTextPrimary",
                palette.textPrimary,
                ThemeApplier.resolveColor(dialog.context, R.attr.tfTextPrimary),
            )
            assertEquals(
                "${palette.id}: tfSoftkeyBg",
                palette.softkeyBackground,
                ThemeApplier.resolveColor(dialog.context, R.attr.tfSoftkeyBg),
            )
        }
    }

    @Test
    fun exportProgressDialogInflatesLightThemeTokens() {
        val baseContext = ApplicationProvider.getApplicationContext<Context>()
        val lightContext = ContextThemeWrapper(baseContext, R.style.Theme_TeleFlip_Light)
        val dialog = TestExportDialog(lightContext)
        val root = LayoutInflater.from(dialog.context).inflate(R.layout.dialog_export_progress, null)
        val title = root.findViewById<TextView>(R.id.tv_export_title)
        val chatName = root.findViewById<TextView>(R.id.tv_export_chat_name)
        val status = root.findViewById<TextView>(R.id.tv_export_status)
        val cancel = root.findViewById<Button>(R.id.btn_cancel_export)

        assertEquals(ThemePalettes.TELEFLIP_LIGHT.card, (root.background as ColorDrawable).color)
        assertEquals(ThemePalettes.TELEFLIP_LIGHT.textAccent, title.currentTextColor)
        assertEquals(ThemePalettes.TELEFLIP_LIGHT.textPrimary, chatName.currentTextColor)
        assertEquals(ThemePalettes.TELEFLIP_LIGHT.textHint, status.currentTextColor)
        assertEquals(ThemePalettes.TELEFLIP_LIGHT.textPrimary, cancel.currentTextColor)
    }

    @Test
    fun conversationBannersResolveLightThemeTokens() {
        val baseContext = ApplicationProvider.getApplicationContext<Context>()
        val lightContext = ContextThemeWrapper(baseContext, R.style.Theme_TeleFlip_Light)
        val root = LayoutInflater.from(lightContext).inflate(R.layout.view_chat_conversation, null)
        val recordBanner = root.findViewById<View>(R.id.layout_voice_recording)
        val recordTimer = root.findViewById<TextView>(R.id.tv_record_timer)
        val recordStatus = root.findViewById<TextView>(R.id.tv_record_status)
        val slowModeBanner = root.findViewById<View>(R.id.layout_slow_mode_banner)
        val slowModeText = root.findViewById<TextView>(R.id.tv_slow_mode_banner_text)

        assertEquals(ThemePalettes.TELEFLIP_LIGHT.recordBannerBg, (recordBanner.background as ColorDrawable).color)
        assertEquals(ThemePalettes.TELEFLIP_LIGHT.textError, recordTimer.currentTextColor)
        assertEquals(ThemePalettes.TELEFLIP_LIGHT.textPrimary, recordStatus.currentTextColor)
        assertEquals(ThemePalettes.TELEFLIP_LIGHT.slowModeBannerBg, (slowModeBanner.background as ColorDrawable).color)
        assertEquals(ThemePalettes.TELEFLIP_LIGHT.focusHighlightGold, slowModeText.currentTextColor)
    }

    @Test
    fun resolveColorFallsBackSafelyWhenAttributeIsMissing() {
        val baseContext = ApplicationProvider.getApplicationContext<Context>()
        val unstyledContext = ContextThemeWrapper(baseContext, android.R.style.Theme_DeviceDefault)
        assertEquals(
            ThemePalettes.DEFAULT.textPrimary,
            ThemeApplier.resolveColor(unstyledContext, R.attr.tfTextPrimary),
        )
        assertEquals(
            Color.MAGENTA,
            ThemeApplier.resolveColor(unstyledContext, R.attr.tfTextPrimary, fallback = Color.MAGENTA),
        )
    }
}
