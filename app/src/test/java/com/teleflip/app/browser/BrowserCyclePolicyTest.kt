package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class BrowserCyclePolicyTest {
    private data class IntPolicyExpectation(
        val policy: BrowserCyclePolicy<Int>,
        val defaultValue: Int,
        val cycle: List<Int>,
        val unknownInputs: List<Int>,
        val menuLabelCases: List<Pair<Int, String>>,
        val announcementCases: List<Pair<Int, String>>,
    )

    private data class StringPolicyExpectation(
        val policy: BrowserCyclePolicy<String>,
        val defaultValue: String,
        val cycle: List<String>,
        val paddedInput: String,
        val paddedExpected: String,
        val unknownInputs: List<String?>,
        val menuLabelCases: List<Pair<String, String>>,
        val announcementCases: List<Pair<String, String>>,
    )

    private val intExpectations =
        listOf(
            IntPolicyExpectation(
                policy = BrowserCyclePolicies.CACHE_MODE,
                defaultValue = -1,
                cycle = listOf(-1, 1, 2),
                unknownInputs = listOf(0, 3, 99),
                menuLabelCases =
                    listOf(
                        -1 to "🗄 Cache: Default",
                        1 to "🗄 Cache: Prefer saved pages",
                        2 to "🗄 Cache: Always fresh",
                    ),
                announcementCases =
                    listOf(
                        2 to "Cache Always fresh",
                        99 to "Cache Default",
                    ),
            ),
            IntPolicyExpectation(
                policy = BrowserCyclePolicies.PAGE_BACKGROUND,
                defaultValue = -1,
                cycle = listOf(-1, -16777216, -14606047),
                unknownInputs = listOf(0, 0xFF0000, 99),
                menuLabelCases =
                    listOf(
                        -1 to "🎨 Page background: White",
                        -16777216 to "🎨 Page background: Black",
                        -14606047 to "🎨 Page background: Dark grey",
                    ),
                announcementCases =
                    listOf(
                        -16777216 to "Page background Black",
                        99 to "Page background White",
                    ),
            ),
            IntPolicyExpectation(
                policy = BrowserCyclePolicies.SCROLL_BAR_FADE_DELAY,
                defaultValue = 300,
                cycle = listOf(300, 1000, 2500, 5000),
                unknownInputs = listOf(0, -1, 1234),
                menuLabelCases =
                    listOf(
                        300 to "📜 Scroll bar fade delay: Default",
                        2500 to "📜 Scroll bar fade delay: 2.5 seconds",
                    ),
                announcementCases =
                    listOf(
                        5000 to "Scroll bar fade delay 5 seconds",
                        1234 to "Scroll bar fade delay Default",
                    ),
            ),
            IntPolicyExpectation(
                policy = BrowserCyclePolicies.SCROLL_BAR_FADE_DURATION,
                defaultValue = 250,
                cycle = listOf(250, 500, 1000, 2000),
                unknownInputs = listOf(0, -1, 750),
                menuLabelCases =
                    listOf(
                        250 to "📜 Scroll bar fade duration: Default",
                        500 to "📜 Scroll bar fade duration: 0.5 seconds",
                    ),
                announcementCases =
                    listOf(
                        2000 to "Scroll bar fade duration 2 seconds",
                        750 to "Scroll bar fade duration Default",
                    ),
            ),
            IntPolicyExpectation(
                policy = BrowserCyclePolicies.SCROLL_BAR_SIZE,
                defaultValue = 0,
                cycle = listOf(0, 8, 12, 16),
                unknownInputs = listOf(-1, 4, 24),
                menuLabelCases =
                    listOf(
                        0 to "📜 Scroll bar size: Default",
                        8 to "📜 Scroll bar size: Wide",
                    ),
                announcementCases =
                    listOf(
                        16 to "Scroll bar size Widest",
                        24 to "Scroll bar size Default",
                    ),
            ),
        )

    private val stringExpectations =
        listOf(
            StringPolicyExpectation(
                policy = BrowserCyclePolicies.LAYOUT_ALGORITHM,
                defaultValue = "text-autosizing",
                cycle = listOf("text-autosizing", "single-column", "normal"),
                paddedInput = " Single-Column ",
                paddedExpected = "single-column",
                unknownInputs = listOf("narrow-columns", "", null),
                menuLabelCases =
                    listOf(
                        "text-autosizing" to "📰 Page layout: Text autosizing",
                        "single-column" to "📰 Page layout: Single column",
                    ),
                announcementCases =
                    listOf(
                        "text-autosizing" to "Page layout Text autosizing — text sized for the screen",
                        "single-column" to "Page layout Single column — pages reflow to the screen width",
                        "normal" to "Page layout Normal — pages lay out as written",
                    ),
            ),
            StringPolicyExpectation(
                policy = BrowserCyclePolicies.SCROLL_BAR_STYLE,
                defaultValue = "inside-overlay",
                cycle = listOf("inside-overlay", "inside-inset", "outside-overlay", "outside-inset"),
                paddedInput = " Inside-Inset ",
                paddedExpected = "inside-inset",
                unknownInputs = listOf("bogus", "", null),
                menuLabelCases =
                    listOf(
                        "inside-overlay" to "📜 Scroll bar style: Inside, over page",
                        "outside-inset" to "📜 Scroll bar style: Outside, beside text",
                    ),
                announcementCases =
                    listOf(
                        "inside-inset" to "Scroll bar style Inside, beside text",
                    ),
            ),
            StringPolicyExpectation(
                policy = BrowserCyclePolicies.SCROLL_BAR_SIDE,
                defaultValue = "right",
                cycle = listOf("right", "left"),
                paddedInput = " Left ",
                paddedExpected = "left",
                unknownInputs = listOf("bogus", "", null),
                menuLabelCases =
                    listOf(
                        "right" to "📜 Scroll bar side: Right",
                        "left" to "📜 Scroll bar side: Left",
                    ),
                announcementCases =
                    listOf(
                        "left" to "Scroll bar side Left",
                    ),
            ),
        )

    @Test
    fun testIntPoliciesCycleSanitizeAndRespectMiniApps() {
        for (spec in intExpectations) {
            assertEquals(spec.defaultValue, spec.policy.defaultValue)
            assertEquals(spec.cycle, spec.policy.values)
            for (index in spec.cycle.indices) {
                val current = spec.cycle[index]
                val expectedNext = spec.cycle[(index + 1) % spec.cycle.size]
                assertEquals(expectedNext, spec.policy.next(current))
                assertEquals(current, spec.policy.effective(current, allowChoice = true))
                assertEquals(spec.defaultValue, spec.policy.effective(current, allowChoice = false))
            }
            for (unknown in spec.unknownInputs) {
                assertEquals(spec.defaultValue, spec.policy.sanitize(unknown))
                assertEquals(spec.defaultValue, spec.policy.effective(unknown, allowChoice = true))
                assertEquals(spec.cycle[1], spec.policy.next(unknown))
            }
            assertEquals(spec.defaultValue, spec.policy.sanitize(null))
        }
    }

    @Test
    fun testStringPoliciesCycleSanitizeAndRespectMiniApps() {
        for (spec in stringExpectations) {
            assertEquals(spec.defaultValue, spec.policy.defaultValue)
            assertEquals(spec.cycle, spec.policy.values)
            for (index in spec.cycle.indices) {
                val current = spec.cycle[index]
                val expectedNext = spec.cycle[(index + 1) % spec.cycle.size]
                assertEquals(expectedNext, spec.policy.next(current))
                assertEquals(current, spec.policy.effective(current, allowChoice = true))
                assertEquals(spec.defaultValue, spec.policy.effective(current, allowChoice = false))
            }
            assertEquals(spec.paddedExpected, spec.policy.sanitize(spec.paddedInput))
            for (unknown in spec.unknownInputs) {
                assertEquals(spec.defaultValue, spec.policy.sanitize(unknown))
                assertEquals(spec.cycle[1], spec.policy.next(unknown))
            }
        }
    }

    @Test
    fun testWordingCarriesTheChoice() {
        for (spec in intExpectations) {
            for ((value, expectedLabel) in spec.menuLabelCases) {
                assertEquals(expectedLabel, spec.policy.menuLabel(value))
            }
            for ((value, expectedAnnouncement) in spec.announcementCases) {
                assertEquals(expectedAnnouncement, spec.policy.announcement(value))
            }
        }
        for (spec in stringExpectations) {
            for ((value, expectedLabel) in spec.menuLabelCases) {
                assertEquals(expectedLabel, spec.policy.menuLabel(value))
            }
            for ((value, expectedAnnouncement) in spec.announcementCases) {
                assertEquals(expectedAnnouncement, spec.policy.announcement(value))
            }
        }
    }

    @Test
    fun testPageBackgroundColoursAreOpaqueArgbValues() {
        assertEquals(-1, BrowserCyclePolicies.PAGE_BACKGROUND_WHITE)
        assertEquals(-16777216, BrowserCyclePolicies.PAGE_BACKGROUND_BLACK)
        assertEquals(-14606047, BrowserCyclePolicies.PAGE_BACKGROUND_DARK_GREY)
    }

    @Test
    fun testCacheModeAnnouncementAdmitsPrivateModeDefersTheChoice() {
        assertEquals(
            "Cache Always fresh",
            BrowserCyclePolicies.cacheModeAnnouncement(2, privateModeOn = false),
        )
        assertEquals(
            "Cache Default",
            BrowserCyclePolicies.cacheModeAnnouncement(99, privateModeOn = false),
        )
        assertEquals(
            "Cache Prefer saved pages when private is off",
            BrowserCyclePolicies.cacheModeAnnouncement(1, privateModeOn = true),
        )
    }

    @Test
    fun testScrollBarSizePxRestoresCapturedDefaultAndScalesByDensity() {
        assertEquals(7, BrowserCyclePolicies.scrollBarSizePx(sizeDp = 0, density = 1.5f, defaultPx = 7))
        assertEquals(7, BrowserCyclePolicies.scrollBarSizePx(sizeDp = 24, density = 1.5f, defaultPx = 7))
        assertEquals(12, BrowserCyclePolicies.scrollBarSizePx(sizeDp = 8, density = 1.5f, defaultPx = 7))
        assertEquals(16, BrowserCyclePolicies.scrollBarSizePx(sizeDp = 16, density = 1.0f, defaultPx = 7))
        assertEquals(1, BrowserCyclePolicies.scrollBarSizePx(sizeDp = 8, density = 0.01f, defaultPx = 7))
    }

    @Test
    fun testTextEncodingPolicyMatchesEnumContract() {
        assertEquals(BrowserTextEncoding.DEFAULT, BrowserCyclePolicies.TEXT_ENCODING.defaultValue)
        assertEquals(BrowserTextEncoding.ISO_8859_1, BrowserCyclePolicies.TEXT_ENCODING.next(BrowserTextEncoding.UTF_8))
        assertEquals(BrowserTextEncoding.UTF_8, BrowserCyclePolicies.TEXT_ENCODING.next(BrowserTextEncoding.SHIFT_JIS))
        assertEquals(
            BrowserTextEncoding.UTF_8,
            BrowserCyclePolicies.TEXT_ENCODING.effective(BrowserTextEncoding.SHIFT_JIS, allowChoice = false),
        )
        assertEquals(
            BrowserTextEncoding.menuLabel(BrowserTextEncoding.UTF_8),
            BrowserCyclePolicies.TEXT_ENCODING.menuLabel(BrowserTextEncoding.UTF_8),
        )
        assertEquals(
            BrowserTextEncoding.announcement(BrowserTextEncoding.SHIFT_JIS),
            BrowserCyclePolicies.TEXT_ENCODING.announcement(BrowserTextEncoding.SHIFT_JIS),
        )
    }
}
