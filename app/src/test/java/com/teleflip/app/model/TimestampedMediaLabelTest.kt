package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TimestampedMediaLabelTest {
    @Test
    fun noTimestampedMediaRendersNothing() {
        assertNull(TimestampedMediaLabel.metaSuffix(false).resolveForTest())
        assertNull(TimestampedMediaLabel.contentDescription(false).resolveForTest())
    }

    @Test
    fun timestampedMediaRendersMetaAndSpokenForm() {
        assertEquals(
            " · timestamp links",
            TimestampedMediaLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "timestamp links point to this message's media",
            TimestampedMediaLabel.contentDescription(true).resolveForTest(),
        )
    }

    @Test
    fun videoStartAtBeginningRendersNothing() {
        assertNull(TimestampedMediaLabel.videoStartSuffix(0).resolveForTest())
        assertNull(TimestampedMediaLabel.videoStartSuffix(-5).resolveForTest())
    }

    @Test
    fun videoStartRendersClock() {
        assertEquals("start 0:05", TimestampedMediaLabel.videoStartSuffix(5).resolveForTest())
        assertEquals("start 1:23", TimestampedMediaLabel.videoStartSuffix(83).resolveForTest())
        assertEquals("start 59:59", TimestampedMediaLabel.videoStartSuffix(3599).resolveForTest())
        assertEquals("start 1:02:03", TimestampedMediaLabel.videoStartSuffix(3723).resolveForTest())
    }

    @Test
    fun voiceListenedSuffixIsPositiveOnly() {
        assertEquals("", TimestampedMediaLabel.voiceListenedSuffix(false).resolveForTest())
        assertEquals(" · listened", TimestampedMediaLabel.voiceListenedSuffix(true).resolveForTest())
    }

    @Test
    fun videoRowSuffixViewedIsPositiveOnly() {
        assertEquals(" (12s)", TimestampedMediaLabel.videoRowSuffix(12, 0, false).resolveForTest())
        assertEquals(" (12s) • viewed", TimestampedMediaLabel.videoRowSuffix(12, 0, true).resolveForTest())
        assertEquals(" • viewed", TimestampedMediaLabel.videoRowSuffix(0, 0, true).resolveForTest())
    }

    @Test
    fun videoRowSuffixStreamableIsPositiveOnly() {
        assertEquals(" (12s)", TimestampedMediaLabel.videoRowSuffix(12, 0, false, false).resolveForTest())
        assertEquals(" (12s) \u2022 streamable", TimestampedMediaLabel.videoRowSuffix(12, 0, false, true).resolveForTest())
        assertEquals(" \u2022 streamable", TimestampedMediaLabel.videoRowSuffix(0, 0, false, true).resolveForTest())
    }

    @Test
    fun videoRowSuffixStickersIsPositiveOnly() {
        assertEquals(" (12s)", TimestampedMediaLabel.videoRowSuffix(12, 0, false, false, false).resolveForTest())
        assertEquals(" (12s) \u2022 stickers", TimestampedMediaLabel.videoRowSuffix(12, 0, false, false, true).resolveForTest())
        assertEquals(" \u2022 stickers", TimestampedMediaLabel.videoRowSuffix(0, 0, false, false, true).resolveForTest())
    }

    @Test
    fun videoRowSuffixCombinesDurationAndStart() {
        assertEquals("", TimestampedMediaLabel.videoRowSuffix(0, 0).resolveForTest())
        assertEquals(" (120s)", TimestampedMediaLabel.videoRowSuffix(120, 0).resolveForTest())
        assertEquals(" • start 1:23", TimestampedMediaLabel.videoRowSuffix(0, 83).resolveForTest())
        assertEquals(" (120s) • start 1:23", TimestampedMediaLabel.videoRowSuffix(120, 83).resolveForTest())
    }
}
