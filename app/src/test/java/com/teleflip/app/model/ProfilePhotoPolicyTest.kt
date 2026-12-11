package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfilePhotoPolicyTest {
    @Test
    fun `zero id means no photo, any other id means one is set`() {
        assertFalse(ProfilePhotoPolicy.hasPhoto(0L))
        assertTrue(ProfilePhotoPolicy.hasPhoto(123_456L))
    }

    @Test
    fun `settings label names set versus change or remove`() {
        assertEquals(
            "🖼️ Profile Photo: Set One",
            ProfilePhotoPolicy.settingsLabel(0L),
        )
        assertEquals(
            "🖼️ Profile Photo: Change or Remove",
            ProfilePhotoPolicy.settingsLabel(42L),
        )
    }

    @Test
    fun `picker label follows whether a photo exists`() {
        assertEquals(
            "🖼️ Set Profile Photo...",
            ProfilePhotoPolicy.pickLabel(0L),
        )
        assertEquals(
            "🖼️ Change Profile Photo...",
            ProfilePhotoPolicy.pickLabel(42L),
        )
    }

    @Test
    fun `removal is only offered with a known photo id`() {
        assertFalse(ProfilePhotoPolicy.canRemove(0L))
        assertTrue(ProfilePhotoPolicy.canRemove(42L))
    }

    @Test
    fun `remove confirm says what people will see instead`() {
        assertTrue(
            ProfilePhotoPolicy.removeConfirmMessage()
                .contains("initials"),
        )
    }
}
