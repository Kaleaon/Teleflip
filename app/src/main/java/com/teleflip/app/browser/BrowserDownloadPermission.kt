// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.teleflip.app.R
import com.teleflip.app.storage.DownloadDirectory
import com.teleflip.app.ui.StatusMessageDispatcher

/**
 * Joe, Dec 12, 2026: browser downloads must land in the SD card's
 * Downloads folder, same as Save to Device. On Android 8.1 Go that
 * needs the WRITE_EXTERNAL_STORAGE grant; without it the download
 * silently fell back to the app-private TeleFlip folder. Ask at
 * download time and stop that attempt (nothing lands in the wrong
 * folder); Joe taps the link again once granted. The request code
 * mirrors MainActivity's REQ_STORAGE_PERM.
 * Kept out of BrowserActivity so the activity stays under the
 * detekt LargeClass threshold.
 */
object BrowserDownloadPermission {
    // Mirrors MainActivity.REQ_STORAGE_PERM.
    const val STORAGE_PERMISSION_REQUEST_CODE = 1004

    /** True when the download may proceed; false after asking. */
    fun ensure(activity: AppCompatActivity): Boolean {
        val granted =
            ContextCompat.checkSelfPermission(activity, Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
                PackageManager.PERMISSION_GRANTED
        if (!DownloadDirectory.needsStoragePermissionAsk(Build.VERSION.SDK_INT, granted)) return true
        ActivityCompat.requestPermissions(
            activity,
            arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE),
            STORAGE_PERMISSION_REQUEST_CODE,
        )
        StatusMessageDispatcher.showStatus(
            activity,
            activity.getString(R.string.browser_download_permission),
            isError = true,
        )
        return false
    }
}
