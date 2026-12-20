// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

/*
 * Theme palette definitions for the TeleFlip theme picker (1.1.0
 * scope, Joe-reported 1.0.7 bug (f), Dec 3 2026: "bring Linkpoint's
 * Palette button into TeleFlip Settings, properly integrating Light
 * Mode, Dark Mode, and the different themes" — Joe: "sometimes i
 * like light mode when it's day time").
 *
 * This file is step 1, the pure core: the token set TeleFlip
 * actually paints with (today a single hardcoded dark theme in
 * res/values/colors.xml, applied by Theme.TeleFlip), plus one
 * palette per theme. The Settings button, the stored choice and
 * the runtime application land in later runs; nothing here touches
 * Android classes, so it stays plain-JUnit testable.
 *
 * Token set: every color in res/values/colors.xml, in the same
 * roles — background, card, focused card, focus highlight (+ the
 * gold variant), accent (+ dark variant), chat bubbles, text
 * (primary/secondary/hint/accent/error), soft-key bar, unread
 * badge, presence dots. A palette that leaves any token out
 * cannot paint a screen, so the data class carries all of them.
 *
 * Palette sources: "teleflip-dark" is the current colors.xml
 * verbatim (the default — picking it changes nothing on screen);
 * "teleflip-light" is TeleFlip's own light counterpart (same
 * accent, lightened surfaces, darkened focus colors so focus
 * stays visible on white); the rest transcribe Linkpoint's
 * Ktheme theme files (themes/examples/<name>.json, colorScheme tokens
 * mapped onto TeleFlip tokens: background -> background,
 * surfaceVariant -> card, primary -> accent / focus / focused
 * card, primaryContainer -> focus gold, secondary -> text
 * secondary, tertiary -> outbound bubble, onBackground ->
 * text primary, outlineVariant -> soft-key divider, error ->
 * text error). The per-design theming pass by a separate design
 * agent refines each palette's exact values later — this core
 * pins the structure and the transcription, not the final art.
 *
 * Presence dots (online/offline) stay TeleFlip's semantic
 * green/grey in every palette: they mean something, they are
 * not decoration.
 */
object ThemePalettes {
    /** One complete paintable theme: every token TeleFlip uses. */
    data class Palette(
        val id: String,
        val displayName: String,
        val isDark: Boolean,
        val background: Int,
        val card: Int,
        val cardFocused: Int,
        val focusHighlight: Int,
        val focusHighlightGold: Int,
        val accent: Int,
        val accentDark: Int,
        val outboundBubble: Int,
        val inboundBubble: Int,
        val textPrimary: Int,
        val textSecondary: Int,
        val textHint: Int,
        val textAccent: Int,
        val textError: Int,
        val softkeyBackground: Int,
        val softkeyText: Int,
        val softkeyCenter: Int,
        val softkeyDivider: Int,
        val badgeUnread: Int,
        val badgeUnreadText: Int,
        val online: Int,
        val offline: Int,
        val recordBannerBg: Int,
        val slowModeBannerBg: Int,
    )

    /** SharedPreferences key the Settings wiring will store the choice under. */
    const val PREF_KEY: String = "pref_theme_palette"

    /** The current look, verbatim from res/values/colors.xml. */
    val TELEFLIP_DARK: Palette =
        Palette(
            id = "teleflip-dark",
            displayName = "TeleFlip Dark",
            isDark = true,
            background = 0xFF12161D.toInt(),
            card = 0xFF1C222D.toInt(),
            cardFocused = 0xFF5B78A5.toInt(),
            focusHighlight = 0xFF00D2FF.toInt(),
            focusHighlightGold = 0xFFFFC837.toInt(),
            accent = 0xFF1A6C99.toInt(),
            accentDark = 0xFF061A28.toInt(),
            outboundBubble = 0xFF1E3A5F.toInt(),
            inboundBubble = 0xFF242D3D.toInt(),
            textPrimary = 0xFFF5F7FA.toInt(),
            textSecondary = 0xFF98A8BA.toInt(),
            textHint = 0xFF8A9BAE.toInt(),
            textAccent = 0xFF00D2FF.toInt(),
            textError = 0xFFFF5252.toInt(),
            softkeyBackground = 0xFF0D1117.toInt(),
            softkeyText = 0xFFFFFFFF.toInt(),
            softkeyCenter = 0xFFFFC837.toInt(),
            softkeyDivider = 0xFF263040.toInt(),
            badgeUnread = 0xFF24A1DE.toInt(),
            badgeUnreadText = 0xFF0D1117.toInt(),
            online = 0xFF4CAF50.toInt(),
            offline = 0xFF8B95A1.toInt(),
            recordBannerBg = 0xFF2E1111.toInt(),
            slowModeBannerBg = 0xFF1E2A38.toInt(),
        )

    /** TeleFlip's own light theme, for daytime use. */
    val TELEFLIP_LIGHT: Palette =
        Palette(
            id = "teleflip-light",
            displayName = "TeleFlip Light",
            isDark = false,
            background = 0xFFF5F7FA.toInt(),
            card = 0xFFFFFFFF.toInt(),
            cardFocused = 0xFFBFD9EC.toInt(),
            focusHighlight = 0xFF0077A8.toInt(),
            focusHighlightGold = 0xFF8A6D00.toInt(),
            accent = 0xFF1A6C99.toInt(),
            accentDark = 0xFF061A28.toInt(),
            outboundBubble = 0xFFD6E9F5.toInt(),
            inboundBubble = 0xFFE8ECF0.toInt(),
            textPrimary = 0xFF12161D.toInt(),
            textSecondary = 0xFF4A5A6A.toInt(),
            textHint = 0xFF6B7B8C.toInt(),
            textAccent = 0xFF0077A8.toInt(),
            textError = 0xFFD32F2F.toInt(),
            softkeyBackground = 0xFFE8ECF0.toInt(),
            softkeyText = 0xFF12161D.toInt(),
            softkeyCenter = 0xFF8A6D00.toInt(),
            softkeyDivider = 0xFFC5D0DB.toInt(),
            badgeUnread = 0xFF1A6C99.toInt(),
            badgeUnreadText = 0xFFFFFFFF.toInt(),
            online = 0xFF2E7D32.toInt(),
            offline = 0xFF6B7B8C.toInt(),
            recordBannerBg = 0xFFFFDAD6.toInt(),
            slowModeBannerBg = 0xFFE3EFFF.toInt(),
        )

    /** Linkpoint LCARS TNG (Okuda orange on pure black). */
    val LCARS_TNG: Palette =
        Palette(
            id = "lcars-tng",
            displayName = "LCARS — TNG",
            isDark = true,
            background = 0xFF000000.toInt(),
            card = 0xFF1F1F3D.toInt(),
            cardFocused = 0xFFFF9900.toInt(),
            focusHighlight = 0xFFFF9900.toInt(),
            focusHighlightGold = 0xFFFFCC99.toInt(),
            accent = 0xFFFF9900.toInt(),
            accentDark = 0xFF1F1F3D.toInt(),
            outboundBubble = 0xFFCC6699.toInt(),
            inboundBubble = 0xFF1F1F3D.toInt(),
            textPrimary = 0xFFFFCC99.toInt(),
            textSecondary = 0xFFCC99CC.toInt(),
            textHint = 0xFF9999CC.toInt(),
            textAccent = 0xFFFF9900.toInt(),
            textError = 0xFFFF0000.toInt(),
            softkeyBackground = 0xFF000000.toInt(),
            softkeyText = 0xFFFFCC99.toInt(),
            softkeyCenter = 0xFFFF9900.toInt(),
            softkeyDivider = 0xFFFF9900.toInt(),
            badgeUnread = 0xFFFF9900.toInt(),
            badgeUnreadText = 0xFF000000.toInt(),
            online = 0xFF4CAF50.toInt(),
            offline = 0xFF8B95A1.toInt(),
            recordBannerBg = 0xFF330D0D.toInt(),
            slowModeBannerBg = 0xFF241D3D.toInt(),
        )

    /** Linkpoint LCARS Blue (minted Ktheme theme, queue K18). */
    val LCARS_BLUE: Palette =
        Palette(
            id = "lcars-blue",
            displayName = "LCARS — Blue",
            isDark = true,
            background = 0xFF0C0814.toInt(),
            card = 0xFF281E3D.toInt(),
            cardFocused = 0xFF5599FF.toInt(),
            focusHighlight = 0xFF5599FF.toInt(),
            focusHighlightGold = 0xFFFF9900.toInt(),
            accent = 0xFF5599FF.toInt(),
            accentDark = 0xFF161024.toInt(),
            outboundBubble = 0xFF3164CA.toInt(),
            inboundBubble = 0xFF281E3D.toInt(),
            textPrimary = 0xFFF0E6FF.toInt(),
            textSecondary = 0xFFC5B5E6.toInt(),
            textHint = 0xFF7A6AA8.toInt(),
            textAccent = 0xFF5599FF.toInt(),
            textError = 0xFFFF4444.toInt(),
            softkeyBackground = 0xFF0C0814.toInt(),
            softkeyText = 0xFFF0E6FF.toInt(),
            softkeyCenter = 0xFFFF9900.toInt(),
            softkeyDivider = 0xFF3D305C.toInt(),
            badgeUnread = 0xFF5599FF.toInt(),
            badgeUnreadText = 0xFF0C0814.toInt(),
            online = 0xFF4CAF50.toInt(),
            offline = 0xFF8B95A1.toInt(),
            recordBannerBg = 0xFF2E111D.toInt(),
            slowModeBannerBg = 0xFF1D1B38.toInt(),
        )

    /** Linkpoint Metro Zune (WP7 orange #F09609 on black). */
    val METRO_ZUNE: Palette =
        Palette(
            id = "metro-zune",
            displayName = "Metro — Zune",
            isDark = true,
            background = 0xFF000000.toInt(),
            card = 0xFF242424.toInt(),
            cardFocused = 0xFFF09609.toInt(),
            focusHighlight = 0xFFF09609.toInt(),
            focusHighlightGold = 0xFF9F6306.toInt(),
            accent = 0xFFF09609.toInt(),
            accentDark = 0xFF242424.toInt(),
            outboundBubble = 0xFF333333.toInt(),
            inboundBubble = 0xFF242424.toInt(),
            textPrimary = 0xFFFFFFFF.toInt(),
            textSecondary = 0xFFCCCCCC.toInt(),
            textHint = 0xFF999999.toInt(),
            textAccent = 0xFFF09609.toInt(),
            textError = 0xFFE81123.toInt(),
            softkeyBackground = 0xFF000000.toInt(),
            softkeyText = 0xFFFFFFFF.toInt(),
            softkeyCenter = 0xFFF09609.toInt(),
            softkeyDivider = 0xFF333333.toInt(),
            badgeUnread = 0xFFF09609.toInt(),
            badgeUnreadText = 0xFF000000.toInt(),
            online = 0xFF4CAF50.toInt(),
            offline = 0xFF8B95A1.toInt(),
            recordBannerBg = 0xFF2E1111.toInt(),
            slowModeBannerBg = 0xFF1A1A1A.toInt(),
        )

    /** Linkpoint Metro Magenta (minted Ktheme theme, queue K18). */
    val METRO_MAGENTA: Palette =
        Palette(
            id = "metro-magenta",
            displayName = "Metro — Magenta",
            isDark = true,
            background = 0xFF000000.toInt(),
            card = 0xFF282828.toInt(),
            cardFocused = 0xFFE0115F.toInt(),
            focusHighlight = 0xFFE0115F.toInt(),
            focusHighlightGold = 0xFFA00040.toInt(),
            accent = 0xFFE0115F.toInt(),
            accentDark = 0xFF141414.toInt(),
            outboundBubble = 0xFF6E0038.toInt(),
            inboundBubble = 0xFF282828.toInt(),
            textPrimary = 0xFFFFFFFF.toInt(),
            textSecondary = 0xFFB3B3B3.toInt(),
            textHint = 0xFFA66A80.toInt(),
            textAccent = 0xFFE0115F.toInt(),
            textError = 0xFFFF3366.toInt(),
            softkeyBackground = 0xFF000000.toInt(),
            softkeyText = 0xFFFFFFFF.toInt(),
            softkeyCenter = 0xFFE0115F.toInt(),
            softkeyDivider = 0xFF404040.toInt(),
            badgeUnread = 0xFFE0115F.toInt(),
            badgeUnreadText = 0xFFFFFFFF.toInt(),
            online = 0xFF4CAF50.toInt(),
            offline = 0xFF8B95A1.toInt(),
            recordBannerBg = 0xFF330D1A.toInt(),
            slowModeBannerBg = 0xFF1F141C.toInt(),
        )

    /** Every palette the picker offers, in picker order. */
    val ALL: List<Palette> =
        listOf(
            TELEFLIP_DARK,
            TELEFLIP_LIGHT,
            LCARS_TNG,
            LCARS_BLUE,
            METRO_ZUNE,
            METRO_MAGENTA,
        )

    /** The current look — picking it changes nothing on screen. */
    val DEFAULT: Palette = TELEFLIP_DARK

    /**
     * The palette for a stored id. An unknown id (a stale or
     * mistyped preference) falls back to the default instead of
     * breaking the UI — the picker can only store known ids, so
     * this path should never fire on a real phone.
     */
    fun byId(id: String): Palette = ALL.firstOrNull { it.id == id } ?: DEFAULT

    /** The Settings button label for a stored id ("TeleFlip Dark"). */
    fun labelFor(id: String): String = byId(id).displayName

    /**
     * The Android style name that paints a stored id, e.g.
     * "Theme.TeleFlip.Light". Pure (no R reference) so the layout
     * test can pin every palette to a style that themes.xml
     * actually defines; ThemeApplier resolves the same mapping to
     * R.style constants at runtime.
     */
    fun styleNameFor(id: String): String =
        when (byId(id).id) {
            TELEFLIP_LIGHT.id -> "Theme.TeleFlip.Light"
            LCARS_TNG.id -> "Theme.TeleFlip.LcarsTng"
            LCARS_BLUE.id -> "Theme.TeleFlip.LcarsBlue"
            METRO_ZUNE.id -> "Theme.TeleFlip.MetroZune"
            METRO_MAGENTA.id -> "Theme.TeleFlip.MetroMagenta"
            else -> "Theme.TeleFlip.Dark"
        }

    /**
     * The next palette in picker order, wrapping from the last back
     * to the first — what the Settings cycle button steps through.
     * An unknown stored id resolves to the default first, so it
     * steps to the palette after the default.
     */
    fun next(id: String): Palette {
        val index = ALL.indexOf(byId(id))
        return ALL[(index + 1) % ALL.size]
    }
}
