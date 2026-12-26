package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TonWalletCardLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(TonWalletCardLabel.metaSuffix(false).resolveForTest())
        assertNull(TonWalletCardLabel.contentDescription(false).resolveForTest())
    }

    @Test
    fun setRendersSuffixAndSpokenForm() {
        assertEquals(
            " · TON wallet card",
            TonWalletCardLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "TON wallet card",
            TonWalletCardLabel.contentDescription(true).resolveForTest(),
        )
    }
}
