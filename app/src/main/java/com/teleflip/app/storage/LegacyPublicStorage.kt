// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.storage

import android.os.Environment
import java.io.File

/**
 * Single compatibility boundary wrapping deprecated
 * [Environment.getExternalStoragePublicDirectory] for API 26–28 legacy
 * save/export/picker flows and [StorageManager.publicStorageRoots].
 *
 * API 29+ media pickers query `MediaStore` via `MediaStoreMediaScanner`,
 * and API 29+ saves/exports write through `MediaStoreSaver`.
 */
internal object LegacyPublicStorage {
    @Suppress("DEPRECATION")
    fun publicDirectory(type: String): File? = Environment.getExternalStoragePublicDirectory(type)

    fun publicDirectories(vararg types: String): List<File?> = types.map { publicDirectory(it) }
}
