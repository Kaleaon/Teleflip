package com.teleflip.app.ui

import android.content.Context
import android.os.Looper
import android.view.KeyEvent
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.R
import com.teleflip.app.storage.AUTO_DOWNLOAD_CAP_5_MB
import com.teleflip.app.storage.AutoDownloadMediaType
import com.teleflip.app.storage.AutoDownloadNetwork
import com.teleflip.app.storage.AutoDownloadPolicy
import com.teleflip.app.storage.AutoDownloadPreset
import com.teleflip.app.storage.ChatCacheSizeOptions
import com.teleflip.app.storage.ChatStorageUsage
import com.teleflip.app.storage.KeepMediaDuration
import com.teleflip.app.storage.MediaCacheSizeOptions
import com.teleflip.app.storage.MediaTypeUsage
import com.teleflip.app.storage.NetworkAutoDownloadPolicy
import com.teleflip.app.storage.StorageManager
import com.teleflip.app.storage.StorageMediaCategory
import com.teleflip.app.storage.StorageUsageSummary
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.any
import org.mockito.Mockito.anyInt
import org.mockito.Mockito.anyLong
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
class StorageSettingsDialogsTest {
    @Before
    fun setUp() {
        StorageManager.invalidateCache()
        StorageManager.timeProvider = System::currentTimeMillis
    }

    @Test
    fun testOptionsMenuDialogUpdateOptionsRefreshesVisibleItems() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.setTheme(R.style.Theme_TeleFlip)
        val dialog =
            OptionsMenuDialog(
                context,
                "Test Menu",
                listOf(MenuOption(1, "Loading...") {}),
            )
        dialog.show()

        val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)
        assertNotNull(rv)
        assertEquals(1, rv.adapter?.itemCount)

        dialog.updateOptions(
            listOf(
                MenuOption(1, "Internal Storage") {},
                MenuOption(2, "MicroSD Card") {},
            ),
        )
        assertEquals(2, rv.adapter?.itemCount)
        dialog.dismiss()
    }

    @Test
    fun testShowStorageLocationDialogOpensImmediatelyAndUpdatesReactively() {
        val activity = Robolectric.buildActivity(AppCompatActivity::class.java).setup().get()
        activity.setTheme(R.style.Theme_TeleFlip)
        val telegramManager = mock(TelegramManager::class.java)
        val ioDispatcher = StandardTestDispatcher()
        var sdDownloadsGrantCalls = 0

        val dialogs =
            StorageSettingsDialogs(
                activity = activity,
                telegramManager = telegramManager,
                notify = { _, _ -> },
                storagePermissionRequestCode = 1001,
                ioDispatcher = ioDispatcher,
                grantSdDownloads = { sdDownloadsGrantCalls++ },
            )

        dialogs.showStorageLocationDialog {}

        // Dialog opens immediately with scanning placeholder before IO work runs
        val shown = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(shown)
        assertTrue(shown!!.isShowing)
        val rv = shown.findViewById<RecyclerView>(R.id.rv_menu_options)
        assertNotNull(rv)
        assertEquals(1, rv.adapter?.itemCount)

        // Complete the async IO scan and pump the main looper so reactive update applies
        ioDispatcher.scheduler.advanceUntilIdle()
        shadowOf(Looper.getMainLooper()).idle()

        // The phone and SD choices remain, with a third keypad-accessible SD permission action.
        assertEquals(3, rv.adapter?.itemCount)
        assertEquals(0, sdDownloadsGrantCalls)
        shown.onKeyDown(KeyEvent.KEYCODE_3, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_3))
        assertEquals(1, sdDownloadsGrantCalls)
        shown.dismiss()
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> anyKotlin(): T = any<T>() as T

    private fun buildGroupSummary(
        videosMb: Long,
        photosMb: Long,
    ): StorageUsageSummary {
        val types =
            buildList {
                if (videosMb > 0L) add(MediaTypeUsage(StorageMediaCategory.VIDEOS, videosMb * ChatCacheSizeOptions.MB, 2))
                if (photosMb > 0L) add(MediaTypeUsage(StorageMediaCategory.PHOTOS, photosMb * ChatCacheSizeOptions.MB, 4))
            }
        val total = (videosMb + photosMb) * ChatCacheSizeOptions.MB
        return StorageUsageSummary(
            totalBytes = total,
            totalFileCount = types.sumOf { it.fileCount },
            byMediaType = types,
            byChat = listOf(ChatStorageUsage(101L, "Group Chat", total, types.sumOf { it.fileCount }, types)),
        )
    }

    @Test
    fun testStorageUsageDialogLoadsChatsOpensNestedChatMenuClearsMediaTypeAndRefreshes() {
        val activity = Robolectric.buildActivity(AppCompatActivity::class.java).setup().get()
        activity.setTheme(R.style.Theme_TeleFlip)
        val telegramManager = mock(TelegramManager::class.java)
        val notifications = mutableListOf<Pair<String, Boolean>>()

        val initialSummary = buildGroupSummary(videosMb = 20L, photosMb = 5L)
        val refreshedSummary = buildGroupSummary(videosMb = 0L, photosMb = 5L)

        var statsCalls = 0
        doAnswer { invocation ->
            statsCalls++
            @Suppress("UNCHECKED_CAST")
            val cb = invocation.arguments[1] as (StorageUsageSummary?, String?) -> Unit
            cb(if (statsCalls == 1) initialSummary else refreshedSummary, null)
            null
        }.`when`(telegramManager).getStorageStatistics(anyInt(), anyKotlin())

        var clearedChatIds: LongArray? = null
        var clearedCategories: List<StorageMediaCategory>? = null
        doAnswer { invocation ->
            clearedChatIds = invocation.arguments[0] as LongArray
            @Suppress("UNCHECKED_CAST")
            clearedCategories = invocation.arguments[1] as List<StorageMediaCategory>
            @Suppress("UNCHECKED_CAST")
            val cb = invocation.arguments[2] as (Boolean, Long, String?) -> Unit
            cb(true, 20L * ChatCacheSizeOptions.MB, null)
            null
        }.`when`(telegramManager).optimizeStorageCache(anyKotlin(), anyKotlin(), anyKotlin())

        val dialogs =
            StorageSettingsDialogs(
                activity = activity,
                telegramManager = telegramManager,
                notify = { msg, isErr -> notifications.add(msg to isErr) },
                storagePermissionRequestCode = 1001,
            )

        var changedCalls = 0
        dialogs.showStorageUsageDialog { changedCalls++ }
        shadowOf(Looper.getMainLooper()).idle()

        val overviewDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(overviewDialog)
        assertTrue(overviewDialog!!.isShowing)
        assertEquals(
            "📊 Storage Usage (25 MB)",
            overviewDialog.findViewById<TextView>(R.id.tv_menu_title)?.text?.toString(),
        )
        // Row 1: Media Types, Row 2: Clear All Cached Media, Row 3: Group Chat,
        // Row 4: App Data Breakdown
        val rvOverview = overviewDialog.findViewById<RecyclerView>(R.id.rv_menu_options)
        assertEquals(4, rvOverview.adapter?.itemCount)

        // Press '3' to open Group Chat submenu
        overviewDialog.onKeyDown(KeyEvent.KEYCODE_3, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_3))
        shadowOf(Looper.getMainLooper()).idle()

        val chatDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(chatDialog)
        assertTrue(chatDialog!!.isShowing)
        assertEquals(
            "💬 Group Chat (25 MB)",
            chatDialog.findViewById<TextView>(R.id.tv_menu_title)?.text?.toString(),
        )
        // Row 1: Videos, Row 2: Photos, Row 3: Clear All Media in Chat
        assertEquals(3, chatDialog.findViewById<RecyclerView>(R.id.rv_menu_options).adapter?.itemCount)

        // Press '1' to clear Videos in Group Chat
        chatDialog.onKeyDown(KeyEvent.KEYCODE_1, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1))
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(1, clearedChatIds?.size)
        assertEquals(101L, clearedChatIds?.first())
        assertEquals(listOf(StorageMediaCategory.VIDEOS), clearedCategories)
        assertEquals(1, changedCalls)
        assertEquals(1, notifications.size)
        assertEquals("Cleared Videos in Group Chat (20 MB freed)", notifications[0].first)
        assertFalse(notifications[0].second)
        assertEquals(2, statsCalls)

        val refreshedDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(refreshedDialog)
        assertTrue(refreshedDialog!!.isShowing)
        assertEquals(
            "📊 Storage Usage (5 MB)",
            refreshedDialog.findViewById<TextView>(R.id.tv_menu_title)?.text?.toString(),
        )
        refreshedDialog.dismiss()
    }

    @Test
    fun testStorageUsageDialogHandlesEmptyAndDismissCancellation() {
        val activity = Robolectric.buildActivity(AppCompatActivity::class.java).setup().get()
        activity.setTheme(R.style.Theme_TeleFlip)
        val telegramManager = mock(TelegramManager::class.java)

        var pendingCallback: ((StorageUsageSummary?, String?) -> Unit)? = null
        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            pendingCallback = invocation.arguments[1] as (StorageUsageSummary?, String?) -> Unit
            null
        }.`when`(telegramManager).getStorageStatistics(anyInt(), anyKotlin())

        val dialogs =
            StorageSettingsDialogs(
                activity = activity,
                telegramManager = telegramManager,
                notify = { _, _ -> },
                storagePermissionRequestCode = 1001,
            )

        dialogs.showStorageUsageDialog {}
        val dialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(dialog)
        assertTrue(dialog!!.isShowing)
        assertEquals(1, dialog.findViewById<RecyclerView>(R.id.rv_menu_options).adapter?.itemCount)

        // Dismiss while loading; late callback must not throw or re-show
        dialog.dismiss()
        pendingCallback?.invoke(
            StorageUsageSummary(0L, 0, emptyList(), emptyList()),
            null,
        )
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(dialog.isShowing)
    }

    @Test
    fun testAutoDownloadDialogNavigatesNetworksPresetsAndMediaCaps() {
        val activity = Robolectric.buildActivity(AppCompatActivity::class.java).setup().get()
        activity.setTheme(R.style.Theme_TeleFlip)
        activity.getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        val telegramManager = mock(TelegramManager::class.java)
        val synced = mutableListOf<Pair<AutoDownloadNetwork, NetworkAutoDownloadPolicy>>()

        doAnswer { invocation ->
            val preset = invocation.arguments[0] as AutoDownloadPreset
            AutoDownloadPolicy.defaultPresetPolicy(preset)
        }.`when`(telegramManager).getAutoDownloadPresetPolicy(anyKotlin())
        doAnswer { invocation ->
            val net = invocation.arguments[0] as AutoDownloadNetwork
            val policy = invocation.arguments[1] as NetworkAutoDownloadPolicy
            synced.add(net to policy)
            null
        }.`when`(telegramManager).syncAutoDownloadSettings(anyKotlin(), anyKotlin(), any())

        val dialogs =
            StorageSettingsDialogs(
                activity = activity,
                telegramManager = telegramManager,
                notify = { _, _ -> },
                storagePermissionRequestCode = 1001,
            )

        var changedCalls = 0
        dialogs.showAutoDownloadDialog { changedCalls++ }
        val topDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(topDialog)
        assertEquals(4, topDialog!!.findViewById<RecyclerView>(R.id.rv_menu_options).adapter?.itemCount)

        // Press '2' to open Mobile Data (8 rows)
        topDialog.onKeyDown(KeyEvent.KEYCODE_2, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))
        val mobileDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(mobileDialog)
        assertEquals(8, mobileDialog!!.findViewById<RecyclerView>(R.id.rv_menu_options).adapter?.itemCount)
        assertTrue(mobileDialog.findViewById<TextView>(R.id.tv_menu_title)?.text?.toString()?.contains("Mobile Data") == true)

        // Press '7' -> Quick Preset -> press '3' (Medium)
        mobileDialog.onKeyDown(KeyEvent.KEYCODE_7, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_7))
        val presetDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertEquals(4, presetDialog!!.findViewById<RecyclerView>(R.id.rv_menu_options).adapter?.itemCount)
        presetDialog.onKeyDown(KeyEvent.KEYCODE_3, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_3))

        assertEquals(AutoDownloadPreset.MEDIUM, StorageManager.getNetworkAutoDownloadPolicy(activity, AutoDownloadNetwork.MOBILE).preset)
        assertEquals(AutoDownloadNetwork.MOBILE, synced.last().first)

        // Now on refreshed Mobile Data menu, press '2' (Photos) -> press '3' (Up to 5 MB)
        val refreshedMobile = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        refreshedMobile!!.onKeyDown(KeyEvent.KEYCODE_2, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))
        val capDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertEquals(6, capDialog!!.findViewById<RecyclerView>(R.id.rv_menu_options).adapter?.itemCount)
        capDialog.onKeyDown(KeyEvent.KEYCODE_3, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_3))

        val customPolicy = StorageManager.getNetworkAutoDownloadPolicy(activity, AutoDownloadNetwork.MOBILE)
        assertEquals(AutoDownloadPreset.CUSTOM, customPolicy.preset)
        assertEquals(AUTO_DOWNLOAD_CAP_5_MB, customPolicy.ruleFor(AutoDownloadMediaType.PHOTOS).maxBytes)
        assertEquals(2, changedCalls)
        (ShadowDialog.getLatestDialog() as? OptionsMenuDialog)?.dismiss()
    }

    @Test
    fun testKeepMediaDialogForeverPreservesCacheAndNotifiesZeroCleaned() {
        val activity = Robolectric.buildActivity(AppCompatActivity::class.java).setup().get()
        activity.setTheme(R.style.Theme_TeleFlip)
        activity.getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        StorageManager.setKeepMediaDuration(activity, KeepMediaDuration.WEEK_1)

        val telegramManager = mock(TelegramManager::class.java)
        val notifications = mutableListOf<Pair<String, Boolean>>()
        val dialogs =
            StorageSettingsDialogs(
                activity = activity,
                telegramManager = telegramManager,
                notify = { msg, isErr -> notifications.add(msg to isErr) },
                storagePermissionRequestCode = 1001,
            )

        var changedCalls = 0
        dialogs.showKeepMediaDialog { changedCalls++ }
        val dialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(dialog)

        // Press '1' to select Forever (No Auto-Delete)
        dialog!!.onKeyDown(KeyEvent.KEYCODE_1, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1))
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(KeepMediaDuration.FOREVER, StorageManager.getKeepMediaDuration(activity))
        assertEquals(1, changedCalls)
        assertEquals(1, notifications.size)
        assertEquals("Keep Media: Forever (No Auto-Delete) (0 MB cleaned)", notifications[0].first)
        assertFalse(notifications[0].second)
        verify(telegramManager, never()).clearMediaCache(anyInt(), anyKotlin())
        verify(telegramManager, never()).pruneMediaCacheByPolicy(anyLong(), anyInt(), anyInt(), anyKotlin())
    }

    @Test
    fun testKeepMediaDialogTimedDurationRunsPolicyPrune() {
        val activity = Robolectric.buildActivity(AppCompatActivity::class.java).setup().get()
        activity.setTheme(R.style.Theme_TeleFlip)
        activity.getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        StorageManager.setMediaCacheMaxBytes(activity, 512L * MediaCacheSizeOptions.MB)

        val telegramManager = mock(TelegramManager::class.java)
        var capturedMaxBytes = 0L
        var capturedTtlDays = 0
        doAnswer { invocation ->
            capturedMaxBytes = invocation.arguments[0] as Long
            capturedTtlDays = invocation.arguments[1] as Int
            @Suppress("UNCHECKED_CAST")
            val cb = invocation.arguments[3] as (Boolean, Long) -> Unit
            cb(true, 12L * ChatCacheSizeOptions.MB)
            null
        }.`when`(telegramManager).pruneMediaCacheByPolicy(anyLong(), anyInt(), anyInt(), anyKotlin())

        val notifications = mutableListOf<Pair<String, Boolean>>()
        val dialogs =
            StorageSettingsDialogs(
                activity = activity,
                telegramManager = telegramManager,
                notify = { msg, isErr -> notifications.add(msg to isErr) },
                storagePermissionRequestCode = 1001,
            )

        var changedCalls = 0
        dialogs.showKeepMediaDialog { changedCalls++ }
        val dialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(dialog)

        // Press '3' to select 1 Week
        dialog!!.onKeyDown(KeyEvent.KEYCODE_3, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_3))
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(KeepMediaDuration.WEEK_1, StorageManager.getKeepMediaDuration(activity))
        assertEquals(512L * MediaCacheSizeOptions.MB, capturedMaxBytes)
        assertEquals(KeepMediaDuration.WEEK_1.days, capturedTtlDays)
        assertEquals(1, changedCalls)
        assertEquals("Keep Media: 1 Week (12 MB cleaned)", notifications[0].first)
        verify(telegramManager, never()).clearMediaCache(anyInt(), anyKotlin())
    }

    @Test
    fun testMediaCacheLimitDialogDisplaysUsageBannerSavesAndPrunes() {
        val activity = Robolectric.buildActivity(AppCompatActivity::class.java).setup().get()
        activity.setTheme(R.style.Theme_TeleFlip)
        activity.getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        StorageManager.setKeepMediaDuration(activity, KeepMediaDuration.WEEK_1)

        val telegramManager = mock(TelegramManager::class.java)
        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            val cb = invocation.arguments[1] as (StorageUsageSummary?, String?) -> Unit
            cb(StorageUsageSummary(412L * ChatCacheSizeOptions.MB, 10, emptyList(), emptyList()), null)
            null
        }.`when`(telegramManager).getStorageStatistics(anyInt(), anyKotlin())

        var capturedMaxBytes = 0L
        var capturedTtlDays = 0
        doAnswer { invocation ->
            capturedMaxBytes = invocation.arguments[0] as Long
            capturedTtlDays = invocation.arguments[1] as Int
            @Suppress("UNCHECKED_CAST")
            val cb = invocation.arguments[3] as (Boolean, Long) -> Unit
            cb(true, 64L * ChatCacheSizeOptions.MB)
            null
        }.`when`(telegramManager).pruneMediaCacheByPolicy(anyLong(), anyInt(), anyInt(), anyKotlin())

        val notifications = mutableListOf<Pair<String, Boolean>>()
        val dialogs =
            StorageSettingsDialogs(
                activity = activity,
                telegramManager = telegramManager,
                notify = { msg, isErr -> notifications.add(msg to isErr) },
                storagePermissionRequestCode = 1001,
            )

        var changedCalls = 0
        dialogs.showMediaCacheLimitDialog { changedCalls++ }
        shadowOf(Looper.getMainLooper()).idle()

        val dialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(dialog)
        assertTrue(dialog!!.isShowing)
        assertEquals(
            "Media Cache Limit (412 MB used)",
            dialog.findViewById<TextView>(R.id.tv_menu_title)?.text?.toString(),
        )
        assertEquals(
            "Auto-prune daily • Keep Media: 1 Week",
            dialog.findViewById<TextView>(R.id.tv_menu_banner)?.text?.toString(),
        )
        assertEquals(
            "Offline chat text cache is managed separately",
            dialog.findViewById<TextView>(R.id.tv_menu_subhint)?.text?.toString(),
        )
        assertEquals(7, dialog.findViewById<RecyclerView>(R.id.rv_menu_options).adapter?.itemCount)

        // Press '2' to select 512 MB
        dialog.onKeyDown(KeyEvent.KEYCODE_2, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(512L * MediaCacheSizeOptions.MB, StorageManager.getMediaCacheMaxBytes(activity))
        assertEquals(512L * MediaCacheSizeOptions.MB, capturedMaxBytes)
        assertEquals(KeepMediaDuration.WEEK_1.days, capturedTtlDays)
        assertTrue(changedCalls >= 1)
        assertEquals("Media Cache Limit: 512 MB (64 MB cleaned)", notifications[0].first)
    }
}
