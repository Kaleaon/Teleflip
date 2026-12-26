// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.storage

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class MediaCacheSizeOptionsTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun presetsFitSingleDpadPageAndDefaultTo2Gb() {
        assertEquals(7, MediaCacheSizeOptions.ALL.size)
        assertEquals(2L * MediaCacheSizeOptions.GB, MediaCacheSizeOptions.DEFAULT_MAX_BYTES)
        assertEquals(
            listOf("256 MB", "512 MB", "1 GB", "2 GB", "5 GB", "10 GB", "Unlimited"),
            MediaCacheSizeOptions.ALL.map { it.label },
        )
        assertEquals("2 GB (Default)", MediaCacheSizeOptions.optionFor(MediaCacheSizeOptions.DEFAULT_MAX_BYTES).pickerLabel)
        assertEquals("Unlimited (No Size Cap)", MediaCacheSizeOptions.optionFor(MediaCacheSizeOptions.UNLIMITED_BYTES).pickerLabel)
    }

    @Test
    fun optionForMapsUnlimitedAndClampsArbitraryValues() {
        assertTrue(MediaCacheSizeOptions.isUnlimited(MediaCacheSizeOptions.UNLIMITED_BYTES))
        assertTrue(MediaCacheSizeOptions.isUnlimited(0L))
        assertFalse(MediaCacheSizeOptions.isUnlimited(256L * MediaCacheSizeOptions.MB))

        assertEquals(MediaCacheSizeOptions.UNLIMITED_BYTES, MediaCacheSizeOptions.optionFor(-1L).bytes)
        assertEquals(MediaCacheSizeOptions.UNLIMITED_BYTES, MediaCacheSizeOptions.optionFor(0L).bytes)
        assertEquals(256L * MediaCacheSizeOptions.MB, MediaCacheSizeOptions.optionFor(100L * MediaCacheSizeOptions.MB).bytes)
        assertEquals(512L * MediaCacheSizeOptions.MB, MediaCacheSizeOptions.optionFor(700L * MediaCacheSizeOptions.MB).bytes)
        assertEquals(10L * MediaCacheSizeOptions.GB, MediaCacheSizeOptions.optionFor(50L * MediaCacheSizeOptions.GB).bytes)
    }

    @Test
    fun storageManagerDefaultsTo2GbAndPersistsSelection() {
        assertEquals(MediaCacheSizeOptions.DEFAULT_MAX_BYTES, StorageManager.getMediaCacheMaxBytes(context))

        StorageManager.setMediaCacheMaxBytes(context, 512L * MediaCacheSizeOptions.MB)
        assertEquals(512L * MediaCacheSizeOptions.MB, StorageManager.getMediaCacheMaxBytes(context))

        StorageManager.setMediaCacheMaxBytes(context, MediaCacheSizeOptions.UNLIMITED_BYTES)
        assertEquals(MediaCacheSizeOptions.UNLIMITED_BYTES, StorageManager.getMediaCacheMaxBytes(context))
    }
}
