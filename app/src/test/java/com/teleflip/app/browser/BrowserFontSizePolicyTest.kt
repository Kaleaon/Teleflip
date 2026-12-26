package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class BrowserFontSizePolicyTest {
    private data class PolicyExpectation(
        val policy: BrowserFontSizePolicy,
        val defaultSize: Int,
        val steps: List<Int>,
        val betweenStepInput: Int,
        val betweenStepExpected: Int,
        val menuLabelCases: List<Pair<Int, String>>,
        val announcementInput: Int,
        val announcementExpected: String,
    )

    private val expectations =
        listOf(
            PolicyExpectation(
                policy = BrowserFontSizePolicy.MINIMUM,
                defaultSize = 8,
                steps = listOf(8, 12, 16, 20, 24),
                betweenStepInput = 18,
                betweenStepExpected = 16,
                menuLabelCases =
                    listOf(
                        8 to "🔠 Minimum font size: 8",
                        16 to "🔠 Minimum font size: 16",
                    ),
                announcementInput = 20,
                announcementExpected = "Minimum font size 20 — smaller page text is shown at least this big",
            ),
            PolicyExpectation(
                policy = BrowserFontSizePolicy.DEFAULT,
                defaultSize = 16,
                steps = listOf(12, 14, 16, 18, 20, 24),
                betweenStepInput = 19,
                betweenStepExpected = 18,
                menuLabelCases =
                    listOf(
                        16 to "🔡 Default font size: 16",
                        20 to "🔡 Default font size: 20",
                    ),
                announcementInput = 20,
                announcementExpected = "Default font size 20 — page text with no size of its own renders this big",
            ),
            PolicyExpectation(
                policy = BrowserFontSizePolicy.FIXED,
                defaultSize = 13,
                steps = listOf(10, 12, 13, 15, 17, 20),
                betweenStepInput = 16,
                betweenStepExpected = 15,
                menuLabelCases =
                    listOf(
                        13 to "🔡 Fixed font size: 13",
                        17 to "🔡 Fixed font size: 17",
                    ),
                announcementInput = 17,
                announcementExpected = "Fixed font size 17 — code and monospace text with no size of its own renders this big",
            ),
            PolicyExpectation(
                policy = BrowserFontSizePolicy.MINIMUM_LOGICAL,
                defaultSize = 8,
                steps = listOf(8, 12, 16, 20, 24),
                betweenStepInput = 18,
                betweenStepExpected = 16,
                menuLabelCases =
                    listOf(
                        8 to "🔠 Minimum relative font size: 8",
                        16 to "🔠 Minimum relative font size: 16",
                    ),
                announcementInput = 16,
                announcementExpected = "Minimum relative font size 16 — text sized relative to the page is shown at least this big",
            ),
        )

    @Test
    fun testAllFourPoliciesAreCovered() {
        assertEquals(BrowserFontSizePolicy.values().toList(), expectations.map { it.policy })
    }

    @Test
    fun testStoredChoiceAppliesOutsideMiniApps() {
        for (spec in expectations) {
            for (size in spec.steps) {
                assertEquals(size, spec.policy.effective(size, allowFontSizeChoice = true))
            }
        }
    }

    @Test
    fun testMiniAppsAlwaysKeepTheDefault() {
        for (spec in expectations) {
            for (size in spec.steps) {
                assertEquals(spec.defaultSize, spec.policy.effective(size, allowFontSizeChoice = false))
            }
        }
    }

    @Test
    fun testCycleWrapsAndStaleValuesSanitize() {
        for (spec in expectations) {
            for (i in spec.steps.indices) {
                val expectedNext = spec.steps[(i + 1) % spec.steps.size]
                assertEquals(expectedNext, spec.policy.next(spec.steps[i]))
            }
            assertEquals(spec.betweenStepExpected, spec.policy.sanitize(spec.betweenStepInput))
            assertEquals(spec.steps.last(), spec.policy.sanitize(72))
            assertEquals(spec.steps.first(), spec.policy.sanitize(0))
            assertEquals(spec.steps.first(), spec.policy.sanitize(-4))
        }
    }

    @Test
    fun testWordingCarriesTheChoice() {
        for (spec in expectations) {
            for ((size, expectedLabel) in spec.menuLabelCases) {
                assertEquals(expectedLabel, spec.policy.menuLabel(size))
            }
            assertEquals(spec.announcementExpected, spec.policy.announcement(spec.announcementInput))
        }
    }
}
