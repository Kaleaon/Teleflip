package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class BrowserFontFamilyPolicyTest {
    private data class PolicyExpectation(
        val policy: BrowserFontFamilyPolicy,
        val defaultFamily: String,
        val cycle: List<String>,
        val paddedInput: String,
        val paddedExpected: String,
        val unsupportedInput: String,
        val menuLabelCases: List<Pair<String, String>>,
        val announcementInput: String,
        val announcementExpected: String,
    )

    private val expectations =
        listOf(
            PolicyExpectation(
                policy = BrowserFontFamilyPolicy.STANDARD,
                defaultFamily = "sans-serif",
                cycle = listOf("sans-serif", "serif", "monospace"),
                paddedInput = " Serif ",
                paddedExpected = "serif",
                unsupportedInput = "cursive",
                menuLabelCases =
                    listOf(
                        "sans-serif" to "🔠 Standard font: Sans-serif",
                        "serif" to "🔠 Standard font: Serif",
                    ),
                announcementInput = "monospace",
                announcementExpected = "Standard font Monospace — shown where a page names no font",
            ),
            PolicyExpectation(
                policy = BrowserFontFamilyPolicy.FIXED,
                defaultFamily = "monospace",
                cycle = listOf("monospace", "sans-serif", "serif"),
                paddedInput = " Serif ",
                paddedExpected = "serif",
                unsupportedInput = "cursive",
                menuLabelCases =
                    listOf(
                        "monospace" to "🔠 Fixed font: Monospace",
                        "serif" to "🔠 Fixed font: Serif",
                    ),
                announcementInput = "sans-serif",
                announcementExpected = "Fixed font Sans-serif — shown for code and preformatted text",
            ),
            PolicyExpectation(
                policy = BrowserFontFamilyPolicy.SERIF,
                defaultFamily = "serif",
                cycle = listOf("serif", "sans-serif", "monospace"),
                paddedInput = " Monospace ",
                paddedExpected = "monospace",
                unsupportedInput = "cursive",
                menuLabelCases =
                    listOf(
                        "serif" to "🔠 Serif font: Serif",
                        "monospace" to "🔠 Serif font: Monospace",
                    ),
                announcementInput = "sans-serif",
                announcementExpected = "Serif font Sans-serif — shown where pages ask for serif",
            ),
            PolicyExpectation(
                policy = BrowserFontFamilyPolicy.SANS_SERIF,
                defaultFamily = "sans-serif",
                cycle = listOf("sans-serif", "serif", "monospace"),
                paddedInput = " Monospace ",
                paddedExpected = "monospace",
                unsupportedInput = "cursive",
                menuLabelCases =
                    listOf(
                        "sans-serif" to "🔠 Sans-serif font: Sans-serif",
                        "monospace" to "🔠 Sans-serif font: Monospace",
                    ),
                announcementInput = "serif",
                announcementExpected = "Sans-serif font Serif — shown where pages ask for sans-serif",
            ),
            PolicyExpectation(
                policy = BrowserFontFamilyPolicy.CURSIVE,
                defaultFamily = "cursive",
                cycle = listOf("cursive", "sans-serif", "serif"),
                paddedInput = " Serif ",
                paddedExpected = "serif",
                unsupportedInput = "fantasy",
                menuLabelCases =
                    listOf(
                        "cursive" to "🔠 Cursive font: Cursive",
                        "sans-serif" to "🔠 Cursive font: Sans-serif",
                    ),
                announcementInput = "serif",
                announcementExpected = "Cursive font Serif — shown where pages ask for cursive",
            ),
            PolicyExpectation(
                policy = BrowserFontFamilyPolicy.FANTASY,
                defaultFamily = "fantasy",
                cycle = listOf("fantasy", "sans-serif", "serif"),
                paddedInput = " Serif ",
                paddedExpected = "serif",
                unsupportedInput = "cursive",
                menuLabelCases =
                    listOf(
                        "fantasy" to "🔠 Fantasy font: Fantasy",
                        "sans-serif" to "🔠 Fantasy font: Sans-serif",
                    ),
                announcementInput = "serif",
                announcementExpected = "Fantasy font Serif — shown where pages ask for fantasy",
            ),
        )

    @Test
    fun testAllSixPoliciesAreCovered() {
        assertEquals(BrowserFontFamilyPolicy.values().toList(), expectations.map { it.policy })
    }

    @Test
    fun testStoredChoiceAppliesOutsideMiniApps() {
        for (spec in expectations) {
            for (family in spec.cycle) {
                assertEquals(family, spec.policy.effective(family, allowFamilyChoice = true))
            }
        }
    }

    @Test
    fun testMiniAppsAlwaysKeepTheDefault() {
        for (spec in expectations) {
            for (family in spec.cycle) {
                assertEquals(spec.defaultFamily, spec.policy.effective(family, allowFamilyChoice = false))
            }
        }
    }

    @Test
    fun testCycleWrapsAndStaleValuesSanitize() {
        for (spec in expectations) {
            val (first, second, third) = spec.cycle
            assertEquals(second, spec.policy.next(first))
            assertEquals(third, spec.policy.next(second))
            assertEquals(first, spec.policy.next(third))
            assertEquals(spec.paddedExpected, spec.policy.sanitize(spec.paddedInput))
            assertEquals(spec.defaultFamily, spec.policy.sanitize(spec.unsupportedInput))
            assertEquals(spec.defaultFamily, spec.policy.sanitize(""))
            assertEquals(spec.defaultFamily, spec.policy.sanitize(null))
        }
    }

    @Test
    fun testWordingCarriesTheChoice() {
        for (spec in expectations) {
            for ((family, expectedLabel) in spec.menuLabelCases) {
                assertEquals(expectedLabel, spec.policy.menuLabel(family))
            }
            assertEquals(spec.announcementExpected, spec.policy.announcement(spec.announcementInput))
        }
    }
}
