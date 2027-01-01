package com.teleflip.app.browser

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BrowserLinkAnnouncerTest {
    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    fun parseMetadataHandlesJsonObjectJsonQuotedStringAndInvalidValues() {
        val fromObject =
            BrowserLinkAnnouncer.parseMetadata(
                """{"index":2,"name":"Submit order","role":"button","states":["pressed"]}""",
            )
        assertEquals(BrowserFocusMetadata(2, "Submit order", "button", listOf("pressed")), fromObject)

        val fromQuoted =
            BrowserLinkAnnouncer.parseMetadata(
                """"{\"index\":1,\"name\":\"Dark mode\",\"role\":\"switch\",\"states\":[\"checked\"]}"""",
            )
        assertEquals(BrowserFocusMetadata(1, "Dark mode", "switch", listOf("checked")), fromQuoted)

        val withFallback =
            BrowserLinkAnnouncer.parseMetadata("""{"name":"Home","role":"link"}""", fallbackIndex = 4)
        assertEquals(BrowserFocusMetadata(4, "Home", "link", emptyList()), withFallback)

        assertNull(BrowserLinkAnnouncer.parseMetadata(null))
        assertNull(BrowserLinkAnnouncer.parseMetadata(""))
        assertNull(BrowserLinkAnnouncer.parseMetadata("null"))
        assertNull(BrowserLinkAnnouncer.parseMetadata("\"null\""))
        assertNull(BrowserLinkAnnouncer.parseMetadata("{not-valid"))
    }

    @Test
    fun parseStepSpatialResultHandlesPlainIntAndJsonMetadata() {
        assertEquals(3 to null, BrowserLinkAnnouncer.parseStepSpatialResult("3"))
        assertEquals(-1 to null, BrowserLinkAnnouncer.parseStepSpatialResult("-1"))
        assertEquals(-1 to null, BrowserLinkAnnouncer.parseStepSpatialResult("null"))

        val (idx, meta) =
            BrowserLinkAnnouncer.parseStepSpatialResult(
                """"{\"index\":5,\"name\":\"Menu\",\"role\":\"button\",\"states\":[\"collapsed\"]}"""",
            )
        assertEquals(5, idx)
        assertEquals(BrowserFocusMetadata(5, "Menu", "button", listOf("collapsed")), meta)

        val (singleIdx, singleMeta) =
            BrowserLinkAnnouncer.parseStepSpatialResult(
                """{"index":7,"name":"Settings","role":"link","states":["current"]}""",
            )
        assertEquals(7, singleIdx)
        assertEquals(BrowserFocusMetadata(7, "Settings", "link", listOf("current")), singleMeta)
    }

    @Test
    fun parseMetadataRejectsOversizedPayloadsAbove2048Chars() {
        val huge100k = """{"index":0,"name":"${"a".repeat(100 * 1024)}","role":"link","states":[]}"""
        assertNull(BrowserLinkAnnouncer.parseMetadata(huge100k))

        val justOver = """{"index":0,"name":"${"b".repeat(BrowserLinkAnnouncer.MAX_METADATA_LENGTH)}","role":"link","states":[]}"""
        assertNull(BrowserLinkAnnouncer.parseMetadata(justOver))

        val boundedName = "c".repeat(BrowserFocusIndexer.MAX_LABEL_LENGTH)
        val bounded = """{"index":3,"name":"$boundedName","role":"button","states":["expanded"]}"""
        val parsed = BrowserLinkAnnouncer.parseMetadata(bounded)
        assertEquals(BrowserFocusMetadata(3, boundedName, "button", listOf("expanded")), parsed)
    }

    @Test
    fun formatControlSpeaksNameRoleStatesAndPositionOrFallsBackToLinkCount() {
        val announcements = mutableListOf<String>()
        val announcer = BrowserLinkAnnouncer(context) { announcements.add(it) }

        assertEquals(
            "Home, link, 1 of 5",
            announcer.formatControl(0, 5, BrowserFocusMetadata(0, "Home", "link", emptyList())),
        )
        assertEquals(
            "Remember me, checkbox, checked, 2 of 8",
            announcer.formatControl(1, 8, BrowserFocusMetadata(1, "Remember me", "checkbox", listOf("checked"))),
        )
        assertEquals(
            "Dark mode, switch, on, 3 of 4",
            announcer.formatControl(2, 4, BrowserFocusMetadata(2, "Dark mode", "switch", listOf("checked"))),
        )
        assertEquals(
            "Dark mode, switch, off, 3 of 4",
            announcer.formatControl(2, 4, BrowserFocusMetadata(2, "Dark mode", "switch", listOf("unchecked"))),
        )
        assertEquals(
            "Details, button, collapsed, 1 of 3",
            announcer.formatControl(0, 3, BrowserFocusMetadata(0, "Details", "button", listOf("collapsed"))),
        )
        assertEquals(
            "Settings, tab, selected, current, 4 of 6",
            announcer.formatControl(3, 6, BrowserFocusMetadata(3, "Settings", "tab", listOf("selected", "current"))),
        )
        assertEquals(
            "Link 2 of 7",
            announcer.formatControl(1, 7, null),
        )
        assertEquals(
            "Link 2 of 7",
            announcer.formatControl(1, 7, BrowserFocusMetadata(1, "", "", emptyList())),
        )
    }

    @Test
    fun announceModeEntryEmitsSingleCombinedAnnouncementAndRecordsLastMetadata() {
        val announcements = mutableListOf<String>()
        val announcer = BrowserLinkAnnouncer(context) { announcements.add(it) }
        val first = BrowserFocusMetadata(0, "Search", "searchbox", emptyList())

        announcer.announceModeEntry(0, 12, first)

        assertEquals(1, announcements.size)
        assertEquals("Link mode, Search, search field, 1 of 12", announcements[0])
        assertEquals(first, announcer.lastMetadata)
    }

    @Test
    fun announceStateChangeSpeaksOnlyWhenToggleOrDisclosureStateChanges() {
        val announcements = mutableListOf<String>()
        val announcer = BrowserLinkAnnouncer(context) { announcements.add(it) }

        val unchecked = BrowserFocusMetadata(0, "Subscribe", "checkbox", listOf("unchecked"))
        val checked = BrowserFocusMetadata(0, "Subscribe", "checkbox", listOf("checked"))
        announcer.announceStateChange(unchecked, checked)
        assertEquals(listOf("Subscribe, checked"), announcements)

        // Same state again -> silent
        announcer.announceStateChange(checked, checked)
        assertEquals(1, announcements.size)

        // Switch off -> on
        val switchOff = BrowserFocusMetadata(1, "Notifications", "switch", listOf("unchecked"))
        val switchOn = BrowserFocusMetadata(1, "Notifications", "switch", listOf("checked"))
        announcer.announceStateChange(switchOff, switchOn)
        assertEquals("Notifications, on", announcements.last())

        // Disclosure collapsed -> expanded
        val collapsed = BrowserFocusMetadata(2, "More options", "button", listOf("collapsed"))
        val expanded = BrowserFocusMetadata(2, "More options", "button", listOf("expanded"))
        announcer.announceStateChange(collapsed, expanded)
        assertEquals("More options, expanded", announcements.last())

        // Non-stateful control -> silent
        val plain = BrowserFocusMetadata(3, "Submit", "button", emptyList())
        announcer.announceStateChange(plain, plain)
        assertEquals(3, announcements.size)
    }
}
