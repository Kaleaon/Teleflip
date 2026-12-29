// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.os.Looper
import android.view.KeyEvent
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.R
import com.teleflip.app.storage.NetworkUsageCategory
import com.teleflip.app.storage.NetworkUsagePolicy
import com.teleflip.app.storage.NetworkUsageScope
import com.teleflip.app.storage.NetworkUsageSummary
import com.teleflip.app.storage.RawNetworkUsageEntry
import com.teleflip.app.telegram.TelegramManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.any
import org.mockito.Mockito.anyBoolean
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
class NetworkUsageDialogTest {
    @Suppress("UNCHECKED_CAST")
    private fun <T> anyKotlin(): T = any<T>() as T

    private fun sampleSummary(includeOther: Boolean = false): NetworkUsageSummary {
        val entries =
            buildList {
                add(
                    RawNetworkUsageEntry(
                        scope = NetworkUsageScope.WIFI,
                        category = NetworkUsageCategory.VIDEOS,
                        sentBytes = 10L * 1024L * 1024L,
                        receivedBytes = 30L * 1024L * 1024L,
                    ),
                )
                add(
                    RawNetworkUsageEntry(
                        scope = NetworkUsageScope.MOBILE,
                        category = NetworkUsageCategory.PHOTOS,
                        sentBytes = 2L * 1024L * 1024L,
                        receivedBytes = 6L * 1024L * 1024L,
                    ),
                )
                if (includeOther) {
                    add(
                        RawNetworkUsageEntry(
                            scope = NetworkUsageScope.OTHER,
                            category = NetworkUsageCategory.OTHER,
                            sentBytes = 1024L * 1024L,
                            receivedBytes = 1024L * 1024L,
                        ),
                    )
                }
            }
        return NetworkUsagePolicy.buildSummary(sinceDateSeconds = 1_796_083_200, entries = entries)
    }

    @Test
    fun testNetworkUsageDialogDisplaysScopesOpensBreakdownAndResetsAfterConfirmation() {
        val activity = Robolectric.buildActivity(AppCompatActivity::class.java).setup().get()
        activity.setTheme(R.style.Theme_TeleFlip)
        val telegramManager = mock(TelegramManager::class.java)
        val notifications = mutableListOf<Pair<String, Boolean>>()

        var statsCalls = 0
        doAnswer { invocation ->
            statsCalls++
            @Suppress("UNCHECKED_CAST")
            val cb = invocation.arguments[1] as (NetworkUsageSummary?, String?) -> Unit
            val result =
                if (statsCalls <= 2) {
                    sampleSummary(includeOther = false)
                } else {
                    NetworkUsagePolicy.buildSummary(sinceDateSeconds = 1_796_083_200, entries = emptyList())
                }
            cb(result, null)
            null
        }.`when`(telegramManager).getNetworkStatistics(anyBoolean(), anyKotlin())

        var resetCalls = 0
        doAnswer { invocation ->
            resetCalls++
            @Suppress("UNCHECKED_CAST")
            val cb = invocation.arguments[0] as (Boolean, String?) -> Unit
            cb(true, null)
            null
        }.`when`(telegramManager).resetNetworkStatistics(anyKotlin())

        val dialogs =
            StorageSettingsDialogs(
                activity = activity,
                telegramManager = telegramManager,
                notify = { msg, isErr -> notifications.add(msg to isErr) },
                storagePermissionRequestCode = 1001,
            )

        dialogs.showNetworkUsageDialog()
        shadowOf(Looper.getMainLooper()).idle()

        val overviewDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(overviewDialog)
        assertTrue(overviewDialog!!.isShowing)
        assertEquals(
            "Network Usage (48.0 MB)",
            overviewDialog.findViewById<TextView>(R.id.tv_menu_title)?.text?.toString(),
        )
        // Rows: 1. All Networks, 2. Wi-Fi, 3. Mobile Data, 4. Roaming, 5. Reset Statistics
        val rvOverview = overviewDialog.findViewById<RecyclerView>(R.id.rv_menu_options)
        assertEquals(5, rvOverview.adapter?.itemCount)

        // Press '3' to open Mobile Data breakdown
        overviewDialog.onKeyDown(KeyEvent.KEYCODE_3, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_3))
        shadowOf(Looper.getMainLooper()).idle()

        val mobileDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(mobileDialog)
        assertTrue(mobileDialog!!.isShowing)
        assertEquals(
            "Mobile Data (8.0 MB)",
            mobileDialog.findViewById<TextView>(R.id.tv_menu_title)?.text?.toString(),
        )
        val rvMobile = mobileDialog.findViewById<RecyclerView>(R.id.rv_menu_options)
        assertEquals(1, rvMobile.adapter?.itemCount)

        // Back returns to overview
        mobileDialog.onBackPressedDispatcher.onBackPressed()
        shadowOf(Looper.getMainLooper()).idle()

        val reopenedOverview = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(reopenedOverview)
        assertTrue(reopenedOverview!!.isShowing)

        // Press '5' to trigger Reset Statistics confirmation
        reopenedOverview.onKeyDown(KeyEvent.KEYCODE_5, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_5))
        shadowOf(Looper.getMainLooper()).idle()

        val confirmDialog = ShadowDialog.getLatestDialog()
        assertNotNull(confirmDialog)
        assertTrue(confirmDialog!!.isShowing)
        assertEquals(0, resetCalls)

        confirmDialog.findViewById<android.view.View>(R.id.btn_prompt_positive)?.performClick()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(1, resetCalls)
        assertTrue(notifications.any { !it.second && it.first.contains("reset", ignoreCase = true) })
        val afterResetDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(afterResetDialog)
        assertEquals(
            "Network Usage (0 B)",
            afterResetDialog!!.findViewById<TextView>(R.id.tv_menu_title)?.text?.toString(),
        )
        afterResetDialog.dismiss()
    }

    @Test
    fun testNetworkUsageDialogErrorStateSupportsInlineRetry() {
        val activity = Robolectric.buildActivity(AppCompatActivity::class.java).setup().get()
        activity.setTheme(R.style.Theme_TeleFlip)
        val telegramManager = mock(TelegramManager::class.java)

        var calls = 0
        doAnswer { invocation ->
            calls++
            @Suppress("UNCHECKED_CAST")
            val cb = invocation.arguments[1] as (NetworkUsageSummary?, String?) -> Unit
            if (calls == 1) {
                cb(null, "Not connected")
            } else {
                cb(sampleSummary(includeOther = true), null)
            }
            null
        }.`when`(telegramManager).getNetworkStatistics(anyBoolean(), anyKotlin())

        val dialogs =
            StorageSettingsDialogs(
                activity = activity,
                telegramManager = telegramManager,
                notify = { _, _ -> },
                storagePermissionRequestCode = 1001,
            )

        dialogs.showNetworkUsageDialog()
        shadowOf(Looper.getMainLooper()).idle()

        val dialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(dialog)
        val rv = dialog!!.findViewById<RecyclerView>(R.id.rv_menu_options)
        // Row 1: error message, Row 2: Retry
        assertEquals(2, rv.adapter?.itemCount)

        dialog.onKeyDown(KeyEvent.KEYCODE_2, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(2, calls)
        // 5 visible scopes (including Other) + Reset Statistics = 6 rows
        assertEquals(6, rv.adapter?.itemCount)
        assertEquals(
            "Network Usage (50.0 MB)",
            dialog.findViewById<TextView>(R.id.tv_menu_title)?.text?.toString(),
        )
        dialog.dismiss()
    }
}
