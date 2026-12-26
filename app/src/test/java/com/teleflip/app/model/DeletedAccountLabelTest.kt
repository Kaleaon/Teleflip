package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DeletedAccountLabelTest {
    @Test
    fun deletedAccountShowsSuffixAndSpokenHint() {
        assertEquals(
            " · deleted account",
            DeletedAccountLabel.metaSuffix(isDeletedAccount = true).resolveForTest(),
        )
        assertEquals(
            "deleted account",
            DeletedAccountLabel.contentDescription(isDeletedAccount = true).resolveForTest(),
        )
    }

    @Test
    fun ordinaryUserStaysSilent() {
        assertNull(DeletedAccountLabel.metaSuffix(isDeletedAccount = false).resolveForTest())
        assertNull(DeletedAccountLabel.contentDescription(isDeletedAccount = false).resolveForTest())
    }
}
