package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AdministratorCountLabelTest {
    @Test
    fun multipleAdministratorsShowSuffixAndSpokenHint() {
        assertEquals(
            " · 3 administrators",
            AdministratorCountLabel.metaSuffix(3).resolveForTest(),
        )
        assertEquals(
            "3 administrators",
            AdministratorCountLabel.contentDescription(3).resolveForTest(),
        )
    }

    @Test
    fun singleOrUnknownRendersNothing() {
        assertNull(AdministratorCountLabel.metaSuffix(1).resolveForTest())
        assertNull(AdministratorCountLabel.contentDescription(1).resolveForTest())
        assertNull(AdministratorCountLabel.metaSuffix(0).resolveForTest())
        assertNull(AdministratorCountLabel.metaSuffix(-1).resolveForTest())
    }
}
