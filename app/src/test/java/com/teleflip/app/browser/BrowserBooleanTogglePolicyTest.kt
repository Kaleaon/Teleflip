package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserBooleanTogglePolicyTest {
    private data class PolicyExpectation(
        val policy: BrowserBooleanTogglePolicy,
        val miniAppDefault: Boolean,
        val reloadOnToggle: Boolean,
        val onMenuLabel: String,
        val offMenuLabel: String,
        val onAnnouncement: String,
        val offAnnouncement: String,
    )

    private val expectations =
        listOf(
            PolicyExpectation(
                policy = BrowserBooleanTogglePolicy.KEEP_SCREEN_ON,
                miniAppDefault = false,
                reloadOnToggle = false,
                onMenuLabel = "💡 Keep screen on: on",
                offMenuLabel = "💡 Keep screen on: off",
                onAnnouncement = "Screen will stay on in the browser",
                offAnnouncement = "Screen timeout back to normal",
            ),
            PolicyExpectation(
                policy = BrowserBooleanTogglePolicy.COOKIES,
                miniAppDefault = true,
                reloadOnToggle = true,
                onMenuLabel = "🍪 Cookies: on",
                offMenuLabel = "🍪 Cookies: off",
                onAnnouncement = "Cookies on — sites can keep you signed in",
                offAnnouncement = "Cookies off — sites may sign you out",
            ),
            PolicyExpectation(
                policy = BrowserBooleanTogglePolicy.THIRD_PARTY_COOKIES,
                miniAppDefault = false,
                reloadOnToggle = true,
                onMenuLabel = "🍪 Third-party cookies: on",
                offMenuLabel = "🍪 Third-party cookies: off",
                onAnnouncement = "Third-party cookies on — embedded content can remember you",
                offAnnouncement = "Third-party cookies off — embedded content cannot track you",
            ),
            PolicyExpectation(
                policy = BrowserBooleanTogglePolicy.DOM_STORAGE,
                miniAppDefault = true,
                reloadOnToggle = true,
                onMenuLabel = "💾 DOM storage: on",
                offMenuLabel = "💾 DOM storage: off",
                onAnnouncement = "DOM storage on — sites can store data on the phone",
                offAnnouncement = "DOM storage off — sites cannot store data; some may break",
            ),
            PolicyExpectation(
                policy = BrowserBooleanTogglePolicy.MEDIA_AUTOPLAY,
                miniAppDefault = false,
                reloadOnToggle = true,
                onMenuLabel = "▶️ Media autoplay: on",
                offMenuLabel = "▶️ Media autoplay: off",
                onAnnouncement = "Media autoplay on — sites can play audio and video on their own",
                offAnnouncement = "Media autoplay off — audio and video wait for a key press",
            ),
            PolicyExpectation(
                policy = BrowserBooleanTogglePolicy.SAFE_BROWSING,
                miniAppDefault = true,
                reloadOnToggle = true,
                onMenuLabel = "🛡️ Safe browsing: on",
                offMenuLabel = "🛡️ Safe browsing: off",
                onAnnouncement = "Safe browsing on — known dangerous sites are blocked",
                offAnnouncement = "Safe browsing off — sites are not checked for danger",
            ),
            PolicyExpectation(
                policy = BrowserBooleanTogglePolicy.MIXED_CONTENT,
                miniAppDefault = false,
                reloadOnToggle = true,
                onMenuLabel = "🔓 Mixed content: on",
                offMenuLabel = "🔓 Mixed content: off",
                onAnnouncement = "Mixed content on — insecure parts of secure pages can load",
                offAnnouncement = "Mixed content off — insecure parts of secure pages are blocked",
            ),
            PolicyExpectation(
                policy = BrowserBooleanTogglePolicy.OFFLINE_MODE,
                miniAppDefault = false,
                reloadOnToggle = true,
                onMenuLabel = "📴 Offline mode: on",
                offMenuLabel = "📴 Offline mode: off",
                onAnnouncement = "Offline mode on — only pages already saved on the phone will load",
                offAnnouncement = "Offline mode off — pages load from the network again",
            ),
            PolicyExpectation(
                policy = BrowserBooleanTogglePolicy.POPUPS,
                miniAppDefault = false,
                reloadOnToggle = true,
                onMenuLabel = "🪟 Pop-up windows: on",
                offMenuLabel = "🪟 Pop-up windows: off",
                onAnnouncement = "Pop-up windows on — pages can open extra windows by themselves",
                offAnnouncement = "Pop-up windows off — pages cannot open extra windows by themselves",
            ),
            PolicyExpectation(
                policy = BrowserBooleanTogglePolicy.CONTENT_ACCESS,
                miniAppDefault = true,
                reloadOnToggle = true,
                onMenuLabel = "📂 Content access: on",
                offMenuLabel = "📂 Content access: off",
                onAnnouncement = "Content access on — pages can load data other apps publish",
                offAnnouncement = "Content access off — pages cannot load data other apps publish",
            ),
            PolicyExpectation(
                policy = BrowserBooleanTogglePolicy.SCROLL_BARS,
                miniAppDefault = true,
                reloadOnToggle = false,
                onMenuLabel = "↕️ Scroll bars: On",
                offMenuLabel = "↕️ Scroll bars: Off",
                onAnnouncement = "Scroll bars on — page position shows while scrolling",
                offAnnouncement = "Scroll bars off — pages use the full screen width",
            ),
            PolicyExpectation(
                policy = BrowserBooleanTogglePolicy.EDGE_GLOW,
                miniAppDefault = true,
                reloadOnToggle = false,
                onMenuLabel = "🌟 Edge glow: On",
                offMenuLabel = "🌟 Edge glow: Off",
                onAnnouncement = "Edge glow on — page ends glow when scrolled past",
                offAnnouncement = "Edge glow off — page ends stay plain",
            ),
            PolicyExpectation(
                policy = BrowserBooleanTogglePolicy.SCROLL_BAR_FADING,
                miniAppDefault = true,
                reloadOnToggle = false,
                onMenuLabel = "📜 Scroll bar fading: On",
                offMenuLabel = "📜 Scroll bar fading: Off",
                onAnnouncement = "Scroll bar fading on — bars fade when not scrolling",
                offAnnouncement = "Scroll bar fading off — bars stay visible",
            ),
            PolicyExpectation(
                policy = BrowserBooleanTogglePolicy.FIT_PAGE_WIDTH,
                miniAppDefault = false,
                reloadOnToggle = true,
                onMenuLabel = "↔️ Fit page width: On",
                offMenuLabel = "↔️ Fit page width: Off",
                onAnnouncement = "Fit page width on — wide pages zoom out to fit the screen",
                offAnnouncement = "Fit page width off — pages render at phone width",
            ),
        )

    @Test
    fun testAllFourteenPoliciesAreCovered() {
        assertEquals(BrowserBooleanTogglePolicy.values().toList(), expectations.map { it.policy })
    }

    @Test
    fun testStoredChoiceAppliesOutsideMiniApps() {
        for (spec in expectations) {
            assertTrue(spec.policy.effective(storedEnabled = true, allowToggle = true))
            assertFalse(spec.policy.effective(storedEnabled = false, allowToggle = true))
        }
    }

    @Test
    fun testMiniAppsAlwaysKeepTheirDefault() {
        for (spec in expectations) {
            assertEquals(spec.miniAppDefault, spec.policy.effective(storedEnabled = true, allowToggle = false))
            assertEquals(spec.miniAppDefault, spec.policy.effective(storedEnabled = false, allowToggle = false))
        }
    }

    @Test
    fun testWordingCarriesTheState() {
        for (spec in expectations) {
            assertEquals(spec.onMenuLabel, spec.policy.menuLabel(enabled = true))
            assertEquals(spec.offMenuLabel, spec.policy.menuLabel(enabled = false))
            assertEquals(spec.onAnnouncement, spec.policy.announcement(enabled = true))
            assertEquals(spec.offAnnouncement, spec.policy.announcement(enabled = false))
        }
    }

    @Test
    fun testReloadOnToggleFlagsMatchSemantics() {
        for (spec in expectations) {
            assertEquals(spec.reloadOnToggle, spec.policy.reloadOnToggle)
        }
    }
}
