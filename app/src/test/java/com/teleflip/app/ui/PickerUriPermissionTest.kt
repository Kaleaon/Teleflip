// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.content.Intent
import android.net.Uri
import com.teleflip.app.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

/**
 * Picker URI grants (Joe-reported Dec 9 2026: attaching a photo failed
 * with "Permission Denial ... requires READ_EXTERNAL_STORAGE, or
 * grantUriPermission()" on a raw media:// URI). The pickers must use
 * ACTION_OPEN_DOCUMENT so the returned URI carries a persistable grant,
 * and taking that grant must never throw when the picker only gave a
 * temporary one (or none). Boots the real MainActivity under
 * Robolectric, like MainActivityCaptionEditTest.
 */
@RunWith(RobolectricTestRunner::class)
class PickerUriPermissionTest {
    private lateinit var activity: MainActivity

    @Before
    fun setUp() {
        activity = Robolectric.buildActivity(MainActivity::class.java).create().get()
    }

    @Test
    fun pickerIntentUsesOpenDocument() {
        val intent = activity.pickerIntent("image/*")
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, intent.action)
        assertEquals("image/*", intent.type)
        assertTrue(intent.categories?.contains(Intent.CATEGORY_OPENABLE) == true)
        assertFalse(intent.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false))
    }

    @Test
    fun pickerIntentAllowMultipleSetsExtra() {
        val intent = activity.pickerIntent("image/*", allowMultiple = true)
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, intent.action)
        assertTrue(intent.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false))
    }

    @Test
    fun pickerIntentWithMimeTypesSetsExtraMimeTypes() {
        val intent =
            activity.pickerIntent(
                type = "*/*",
                allowMultiple = true,
                mimeTypes = arrayOf("image/*", "video/*"),
            )
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, intent.action)
        assertEquals("*/*", intent.type)
        assertTrue(intent.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false))
        assertEquals(
            listOf("image/*", "video/*"),
            intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)?.toList(),
        )
    }

    @Test
    fun takePickerUriPermissionRecordsTheGrant() {
        // Joe's screenshot: content://media/external/images/media/285454
        // with no grant attached. Taking the persistable grant must not
        // throw, and the URI must end up in the persisted grants — that
        // is what lets the attach path read it. (On a real device an
        // ungranted GET_CONTENT URI returns false here instead; the
        // helper never throws either way.)
        val uri = Uri.parse("content://media/external/images/media/285454")
        activity.takePickerUriPermission(uri)
        val held =
            activity.contentResolver.persistedUriPermissions.any {
                it.uri == uri && it.isReadPermission
            }
        assertTrue(held)
    }
}
