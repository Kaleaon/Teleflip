// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.update

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import java.io.File

/*
 * Signer-match half of the self-update verify gate (1.0.7, Phase 1.0.7
 * spec §2 step 5 / §4).
 *
 * The comparison itself is pure: two lists of raw signature bytes
 * match when the sets of their SHA-256 digests are equal and neither
 * side is empty, so it is plain-JUnit testable off-Gradle. The
 * PackageManager reads (installed app vs downloaded APK) live in
 * [PackageManagerSignerChecker]; a signature read that fails or comes
 * back empty never verifies — the caller must delete the file and
 * refuse the install.
 *
 * API split: GET_SIGNING_CERTIFICATES (API 28+) returns
 * SigningInfo.apkContentsSigners; minSdk 26 still needs the
 * GET_SIGNATURES fallback for API 26/27.
 */

/** Pure signer comparison for the self-update download gate. */
object UpdateSigner {
    /**
     * True only when both sides carry at least one signature and the
     * sets of SHA-256 digests of the raw signature bytes are equal.
     * Order does not matter; an empty side never matches.
     */
    fun signaturesMatch(
        installed: List<ByteArray>,
        apk: List<ByteArray>,
    ): Boolean {
        if (installed.isEmpty() || apk.isEmpty()) return false
        val installedDigests = installed.map { UpdateVerifier.sha256Hex(it) }.toSet()
        val apkDigests = apk.map { UpdateVerifier.sha256Hex(it) }.toSet()
        return installedDigests == apkDigests
    }
}

/**
 * [UpdateSignerChecker] backed by PackageManager: the downloaded
 * APK's signers must match the installed app's signers (same TeleFlip
 * keystore). Any failure — unknown package, unreadable APK, missing
 * signing info — returns false, never throws.
 */
class PackageManagerSignerChecker(
    private val context: Context,
) : UpdateSignerChecker {
    override fun signaturesMatch(apkFile: File): Boolean {
        return try {
            val installed = installedSignatures() ?: return false
            val apk = apkSignatures(apkFile) ?: return false
            UpdateSigner.signaturesMatch(installed, apk)
        } catch (e: Exception) {
            false
        }
    }

    private fun installedSignatures(): List<ByteArray>? {
        val packageManager = context.packageManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val info =
                packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.GET_SIGNING_CERTIFICATES,
                )
            info.signingInfo?.apkContentsSigners?.map { it.toByteArray() }
        } else {
            @Suppress("DEPRECATION")
            val info =
                packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.GET_SIGNATURES,
                )
            @Suppress("DEPRECATION")
            info.signatures?.map { it.toByteArray() }
        }
    }

    private fun apkSignatures(apkFile: File): List<ByteArray>? {
        val packageManager = context.packageManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val info =
                packageManager.getPackageArchiveInfo(
                    apkFile.path,
                    PackageManager.GET_SIGNING_CERTIFICATES,
                )
            info?.signingInfo?.apkContentsSigners?.map { it.toByteArray() }
        } else {
            @Suppress("DEPRECATION")
            val info =
                packageManager.getPackageArchiveInfo(
                    apkFile.path,
                    PackageManager.GET_SIGNATURES,
                )
            @Suppress("DEPRECATION")
            info?.signatures?.map { it.toByteArray() }
        }
    }
}
