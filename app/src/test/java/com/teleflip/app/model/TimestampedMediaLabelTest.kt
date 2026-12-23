package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TimestampedMediaLabelTest {
    @Test
    fun noTimestampedMediaRendersNothing() {
        assertNull(TimestampedMediaLabel.metaSuffix(false))
        assertNull(TimestampedMediaLabel.contentDescription(false))
    }

    @Test
    fun timestampedMediaRendersMetaAndSpokenForm() {
        assertEquals(
            " · timestamp links",
            TimestampedMediaLabel.metaSuffix(true),
        )
        assertEquals(
            "timestamp links point to this message's media",
            TimestampedMediaLabel.contentDescription(true),
        )
    }

    @Test
    fun videoStartAtBeginningRendersNothing() {
        assertNull(TimestampedMediaLabel.videoStartSuffix(0))
        assertNull(TimestampedMediaLabel.videoStartSuffix(-5))
    }

    @Test
    fun videoStartRendersClock() {
        assertEquals("start 0:05", TimestampedMediaLabel.videoStartSuffix(5))
        assertEquals("start 1:23", TimestampedMediaLabel.videoStartSuffix(83))
        assertEquals("start 59:59", TimestampedMediaLabel.videoStartSuffix(3599))
        assertEquals("start 1:02:03", TimestampedMediaLabel.videoStartSuffix(3723))
    }

    @Test
    fun voiceListenedSuffixIsPositiveOnly() {
        assertEquals("", TimestampedMediaLabel.voiceListenedSuffix(false))
        assertEquals(" · listened", TimestampedMediaLabel.voiceListenedSuffix(true))
    }

    @Test
    fun videoRowSuffixViewedIsPositiveOnly() {
        assertEquals(" (12s)", TimestampedMediaLabel.videoRowSuffix(12, 0, false))
        assertEquals(" (12s) • viewed", TimestampedMediaLabel.videoRowSuffix(12, 0, true))
        assertEquals(" • viewed", TimestampedMediaLabel.videoRowSuffix(0, 0, true))
    }

    @Test
    fun videoRowSuffixStreamableIsPositiveOnly() {
        assertEquals(" (12s)", TimestampedMediaLabel.videoRowSuffix(12, 0, false, false))
        assertEquals(" (12s) \u2022 streamable", TimestampedMediaLabel.videoRowSuffix(12, 0, false, true))
        assertEquals(" \u2022 streamable", TimestampedMediaLabel.videoRowSuffix(0, 0, false, true))
    }

    @Test
    fun videoRowSuffixStickersIsPositiveOnly() {
        assertEquals(" (12s)", TimestampedMediaLabel.videoRowSuffix(12, 0, false, false, false))
        assertEquals(" (12s) \u2022 stickers", TimestampedMediaLabel.videoRowSuffix(12, 0, false, false, true))
        assertEquals(" \u2022 stickers", TimestampedMediaLabel.videoRowSuffix(0, 0, false, false, true))
    }

    @Test
    fun videoRowSuffixCombinesDurationAndStart() {
        assertEquals("", TimestampedMediaLabel.videoRowSuffix(0, 0))
        assertEquals(" (120s)", TimestampedMediaLabel.videoRowSuffix(120, 0))
        assertEquals(" • start 1:23", TimestampedMediaLabel.videoRowSuffix(0, 83))
        assertEquals(" (120s) • start 1:23", TimestampedMediaLabel.videoRowSuffix(120, 83))
    }
}
