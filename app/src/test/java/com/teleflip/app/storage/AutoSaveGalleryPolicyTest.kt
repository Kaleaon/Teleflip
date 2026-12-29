// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.storage

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AutoSaveGalleryPolicyTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        StorageManager.invalidateCache()
        context.getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @After
    fun tearDown() {
        StorageManager.invalidateCache()
    }

    @Test
    fun legacyEnabledTrueMigratesAllScopesOnWithMaxVideoCap() {
        val prefs = context.getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE)
        prefs.edit().putBoolean("pref_save_to_downloads", true).commit()

        val config = StorageManager.getAutoSaveGalleryConfig(context)
        assertTrue(config.privateChats.autosavePhotos)
        assertTrue(config.privateChats.autosaveVideos)
        assertEquals(AUTO_SAVE_MAX_VIDEO_BYTES, config.privateChats.maxVideoFileSize)
        assertTrue(config.groups.autosavePhotos)
        assertTrue(config.groups.autosaveVideos)
        assertTrue(config.channels.autosavePhotos)
        assertTrue(config.channels.autosaveVideos)
        assertTrue(StorageManager.isSaveToDownloadsEnabled(context))
    }

    @Test
    fun legacyEnabledFalseOrUnsetDefaultsAllScopesOff() {
        val config = StorageManager.getAutoSaveGalleryConfig(context)
        assertFalse(config.privateChats.isAnyEnabled())
        assertFalse(config.groups.isAnyEnabled())
        assertFalse(config.channels.isAnyEnabled())
        assertTrue(config.exceptions.isEmpty())
        assertFalse(StorageManager.isSaveToDownloadsEnabled(context))
        assertEquals("Off", AutoSaveGalleryPolicy.formatSettingsSummary(config))
    }

    @Test
    fun scopeAndExceptionEditsPersistAcrossCacheInvalidation() {
        StorageManager.updateAutoSaveGalleryConfig(context) {
            it.withScopeRule(
                AutoSaveScope.PRIVATE_CHATS,
                AutoSaveScopeRule(autosavePhotos = true, autosaveVideos = true, maxVideoFileSize = AUTO_SAVE_CAP_15_MB),
            ).withException(
                -10042L,
                AutoSaveScopeRule(autosavePhotos = true, autosaveVideos = false, maxVideoFileSize = AUTO_SAVE_CAP_5_MB),
            )
        }
        assertTrue(StorageManager.hasPendingAutoSaveSync(context))

        // Simulate app restart by clearing in-memory cache.
        StorageManager.invalidateCache()

        val reloaded = StorageManager.getAutoSaveGalleryConfig(context)
        assertTrue(reloaded.privateChats.autosavePhotos)
        assertTrue(reloaded.privateChats.autosaveVideos)
        assertEquals(AUTO_SAVE_CAP_15_MB, reloaded.privateChats.maxVideoFileSize)
        assertFalse(reloaded.groups.isAnyEnabled())
        assertEquals(1, reloaded.exceptions.size)
        val exc = reloaded.exceptions[-10042L]!!
        assertTrue(exc.autosavePhotos)
        assertFalse(exc.autosaveVideos)
        assertEquals(AUTO_SAVE_CAP_5_MB, exc.maxVideoFileSize)
        assertEquals("Photos, Videos up to 15 MB", reloaded.privateChats.formatSummary())
        assertEquals("Private +1", AutoSaveGalleryPolicy.formatSettingsSummary(reloaded))
    }

    @Test
    fun removeAndClearExceptionsAndResetWorkCleanly() {
        StorageManager.updateAutoSaveGalleryConfig(context) {
            it.withException(1L, AutoSaveScopeRule(autosavePhotos = true))
                .withException(2L, AutoSaveScopeRule(autosaveVideos = true, maxVideoFileSize = AUTO_SAVE_CAP_50_MB))
        }
        StorageManager.updateAutoSaveGalleryConfig(context) { it.withoutException(1L) }
        StorageManager.invalidateCache()
        assertEquals(setOf(2L), StorageManager.getAutoSaveGalleryConfig(context).exceptions.keys)

        StorageManager.updateAutoSaveGalleryConfig(context) { it.withoutAllExceptions() }
        StorageManager.invalidateCache()
        assertTrue(StorageManager.getAutoSaveGalleryConfig(context).exceptions.isEmpty())

        StorageManager.updateAutoSaveGalleryConfig(context) {
            it.withScopeRule(AutoSaveScope.GROUPS, AutoSaveScopeRule(autosavePhotos = true))
        }
        StorageManager.setAutoSaveGalleryConfig(context, AutoSaveGalleryPolicy.defaultConfig())
        StorageManager.invalidateCache()
        assertFalse(StorageManager.getAutoSaveGalleryConfig(context).isAnyEnabled())
    }
}
