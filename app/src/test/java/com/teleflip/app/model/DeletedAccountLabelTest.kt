package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DeletedAccountLabelTest {
    @Test
    fun deletedAccountShowsSuffixAndSpokenHint() {
        assertEquals(
            " · deleted account",
            DeletedAccountLabel.metaSuffix(isDeletedAccount = true),
        )
        assertEquals(
            "deleted account",
            DeletedAccountLabel.contentDescription(isDeletedAccount = true),
        )
    }

    @Test
    fun ordinaryUserStaysSilent() {
        assertNull(DeletedAccountLabel.metaSuffix(isDeletedAccount = false))
        assertNull(DeletedAccountLabel.contentDescription(isDeletedAccount = false))
    }
}
