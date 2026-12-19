package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AdministratorCountLabelTest {
    @Test
    fun multipleAdministratorsShowSuffixAndSpokenHint() {
        assertEquals(
            " · 3 administrators",
            AdministratorCountLabel.metaSuffix(3),
        )
        assertEquals(
            "3 administrators",
            AdministratorCountLabel.contentDescription(3),
        )
    }

    @Test
    fun singleOrUnknownRendersNothing() {
        assertNull(AdministratorCountLabel.metaSuffix(1))
        assertNull(AdministratorCountLabel.contentDescription(1))
        assertNull(AdministratorCountLabel.metaSuffix(0))
        assertNull(AdministratorCountLabel.metaSuffix(-1))
    }
}
