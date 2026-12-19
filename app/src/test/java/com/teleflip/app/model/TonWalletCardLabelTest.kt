package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TonWalletCardLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(TonWalletCardLabel.metaSuffix(false))
        assertNull(TonWalletCardLabel.contentDescription(false))
    }

    @Test
    fun setRendersSuffixAndSpokenForm() {
        assertEquals(
            " · TON wallet card",
            TonWalletCardLabel.metaSuffix(true),
        )
        assertEquals(
            "TON wallet card",
            TonWalletCardLabel.contentDescription(true),
        )
    }
}
