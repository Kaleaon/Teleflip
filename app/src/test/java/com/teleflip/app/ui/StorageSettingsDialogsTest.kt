package com.teleflip.app.ui

import android.content.Context
import android.os.Looper
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.R
import com.teleflip.app.storage.StorageManager
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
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

        val dialogs =
            StorageSettingsDialogs(
                activity = activity,
                telegramManager = telegramManager,
                notify = { _, _ -> },
                storagePermissionRequestCode = 1001,
                ioDispatcher = ioDispatcher,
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

        assertEquals(2, rv.adapter?.itemCount)
        shown.dismiss()
    }
}
