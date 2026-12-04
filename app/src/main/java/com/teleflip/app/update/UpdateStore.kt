// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.update

import android.content.Context
import android.content.SharedPreferences

/*
 * Pending-update record (1.0.7, Phase 1.0.7 spec §2 step 3 / §4).
 *
 * The daily worker ([UpdateCheckWorker]) saves the update it found
 * here; MainActivity reads it on the next launch and shows the
 * [UpdateDialog]. The record is only ever written from a parsed
 * update.json (the trust rule already ran), and it is validated
 * again on read ([fromFields]) so a stale or half-written record
 * can never hand the dialog an untrusted URL or a bad checksum.
 * Lives in the app's existing "teleflip_prefs" file, next to the
 * other small settings — no new prefs file, no new permission.
 */
object UpdateStore {
    private const val PREFS_NAME = "teleflip_prefs"
    private const val KEY_PENDING_VERSION_CODE = "update_pending_version_code"
    private const val KEY_PENDING_VERSION_NAME = "update_pending_version_name"
    private const val KEY_PENDING_APK_URL = "update_pending_apk_url"
    private const val KEY_PENDING_SHA256 = "update_pending_sha256"
    private const val KEY_PENDING_SIZE_BYTES = "update_pending_size_bytes"

    /** Sentinel for "size unknown" in prefs (sizeBytes is nullable). */
    private const val NO_SIZE = -1L

    /** Records `info` as the update the next launch should offer. */
    fun savePendingUpdate(
        context: Context,
        info: UpdateInfo,
    ) {
        prefs(context)
            .edit()
            .putInt(KEY_PENDING_VERSION_CODE, info.versionCode)
            .putString(KEY_PENDING_VERSION_NAME, info.versionName)
            .putString(KEY_PENDING_APK_URL, info.apkUrl)
            .putString(KEY_PENDING_SHA256, info.sha256)
            .putLong(KEY_PENDING_SIZE_BYTES, info.sizeBytes ?: NO_SIZE)
            .apply()
    }

    /** The recorded pending update, or null when there is none or it fails validation. */
    fun pendingUpdate(context: Context): UpdateInfo? {
        val prefs = prefs(context)
        if (!prefs.contains(KEY_PENDING_VERSION_CODE)) return null
        return fromFields(
            versionCode = prefs.getInt(KEY_PENDING_VERSION_CODE, 0),
            versionName = prefs.getString(KEY_PENDING_VERSION_NAME, null),
            apkUrl = prefs.getString(KEY_PENDING_APK_URL, null),
            sha256 = prefs.getString(KEY_PENDING_SHA256, null),
            sizeBytes = prefs.getLong(KEY_PENDING_SIZE_BYTES, NO_SIZE).takeIf { it >= 0 },
        )
    }

    /** Drops the pending record (up to date, or the update was installed). */
    fun clearPendingUpdate(context: Context) {
        prefs(context)
            .edit()
            .remove(KEY_PENDING_VERSION_CODE)
            .remove(KEY_PENDING_VERSION_NAME)
            .remove(KEY_PENDING_APK_URL)
            .remove(KEY_PENDING_SHA256)
            .remove(KEY_PENDING_SIZE_BYTES)
            .apply()
    }

    private fun prefs(context: Context): SharedPreferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /**
     * Pure validation: builds the pending record only when every
     * field is present and trustworthy — a positive versionCode, a
     * non-blank version name, an apkUrl on a trusted host
     * ([UpdateCheck.isAllowedApkUrl]), a 64-hex sha256, and a
     * non-negative size when stated. Anything else is null: the
     * caller treats it as "no pending update".
     */
    fun fromFields(
        versionCode: Int,
        versionName: String?,
        apkUrl: String?,
        sha256: String?,
        sizeBytes: Long?,
    ): UpdateInfo? {
        if (versionCode <= 0) return null
        if (versionName.isNullOrBlank()) return null
        if (apkUrl.isNullOrBlank() || !UpdateCheck.isAllowedApkUrl(apkUrl)) return null
        if (sha256.isNullOrBlank() || !UpdateVerifier.isValidSha256Hex(sha256)) return null
        if (sizeBytes != null && sizeBytes < 0) return null
        return UpdateInfo(
            versionCode = versionCode,
            versionName = versionName,
            apkUrl = apkUrl,
            sha256 = sha256,
            sizeBytes = sizeBytes,
        )
    }
}
