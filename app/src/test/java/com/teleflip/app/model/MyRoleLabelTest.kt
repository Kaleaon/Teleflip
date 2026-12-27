package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MyRoleLabelTest {
    @Test
    fun creatorAndAdminShowSuffixAndSpokenHint() {
        assertEquals(2, MyRoleLabel.stateOf(isCreator = true, isAdministrator = false))
        assertEquals(1, MyRoleLabel.stateOf(isCreator = false, isAdministrator = true))
        assertEquals(" \u00b7 you are the creator", MyRoleLabel.metaSuffix(2).resolveForTest())
        assertEquals("you are the creator", MyRoleLabel.contentDescription(2).resolveForTest())
        assertEquals(" \u00b7 you are an admin", MyRoleLabel.metaSuffix(1).resolveForTest())
        assertEquals("you are an admin", MyRoleLabel.contentDescription(1).resolveForTest())
    }

    @Test
    fun plainMemberRendersNothing() {
        assertEquals(0, MyRoleLabel.stateOf(isCreator = false, isAdministrator = false))
        assertNull(MyRoleLabel.metaSuffix(0).resolveForTest())
        assertNull(MyRoleLabel.contentDescription(0).resolveForTest())
        assertNull(MyRoleLabel.metaSuffix(3).resolveForTest())
        assertNull(MyRoleLabel.contentDescription(-1).resolveForTest())
    }
}
