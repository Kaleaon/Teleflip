package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkPreviewSummaryTest {
    @Test
    fun fullPreviewBlock() {
        val preview =
            LinkPreviewSummary(
                url = "https://example.com/story",
                displayUrl = "example.com/story",
                siteName = "Example News",
                title = "A Headline",
                description = "What happened,  in\nshort.",
                author = "Jane Doe",
            )
        assertTrue(preview.hasContent)
        assertEquals(
            "🔗 Example News — A Headline\nWhat happened, in short.\nby Jane Doe",
            preview.blockText(),
        )
    }

    @Test
    fun titleOnlyAndSiteOnly() {
        assertEquals("🔗 Just a Title", LinkPreviewSummary(title = "Just a Title").blockText())
        assertEquals("🔗 Only Site", LinkPreviewSummary(siteName = "Only Site").blockText())
    }

    @Test
    fun emptyPreviewFallsBackToDisplayUrl() {
        val preview = LinkPreviewSummary(url = "https://x.test/a", displayUrl = "x.test/a")
        assertFalse(preview.hasContent)
        assertEquals("🔗 x.test/a", preview.blockText())
        assertEquals("", LinkPreviewSummary().blockText())
    }

    @Test
    fun longDescriptionIsCapped() {
        val preview = LinkPreviewSummary(title = "T", description = "word ".repeat(80).trim())
        val block = preview.blockText()
        val descLine = block.lines()[1]
        assertTrue(descLine.length <= LinkPreviewSummary.MAX_DESCRIPTION_CHARS)
        assertTrue(descLine.endsWith("…"))
    }
}
