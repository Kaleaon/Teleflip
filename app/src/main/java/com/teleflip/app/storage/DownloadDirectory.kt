// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.storage

import java.io.File

/**
 * Joe-reported 1.0.7 bug (j): downloads landed in the app-private
 * `TeleFlip_Downloads` folder (`Android/data/com.teleflip.app/...`),
 * so erasing the app erased everything downloaded with it.
 *
 * Downloads now resolve to the phone's real public Downloads folder
 * (shared storage, survives the app) — the SD card's public `Download`
 * folder when SD storage is selected, the phone's public `Downloads`
 * folder otherwise. The resolution is pure path math so it can be
 * tested without Android: the caller supplies the public roots and
 * this file decides where the folder goes and what to fall back to.
 *
 * Fallback: when the public folder cannot be created or written — the
 * WRITE_EXTERNAL_STORAGE grant is missing on Android 8.1 Go, the card
 * is gone, or scoped storage blocks the File path on newer Android —
 * the old app-private folder is used, exactly as before. Downloads
 * keep working; they just do not survive the app until the grant (or
 * the card) is there.
 */
const val DOWNLOAD_FOLDER_NAME = "TeleFlip_Downloads"

object DownloadDirectory {
    /**
     * The removable volume's root from its app-private files dir:
     * `…/Android/data/<pkg>/files` → `…`. Null when the path carries
     * no `/Android/data/` segment (not an app-private external dir).
     */
    fun sdVolumeRootFrom(appPrivateSdDir: File): File? {
        val parts = appPrivateSdDir.absolutePath.split('/').filter { it.isNotEmpty() }
        val androidIdx = parts.indexOf("Android")
        if (androidIdx <= 0) return null
        if (androidIdx + 1 >= parts.size || parts[androidIdx + 1] != "data") return null
        return File("/" + parts.take(androidIdx).joinToString("/"))
    }

    /**
     * The public download folder for the selected storage: the phone's
     * public Downloads folder, or the SD card's public `Download`
     * folder (mirroring the phone layout). Null for SD when no volume
     * root resolves — the caller falls back to the legacy folder.
     */
    fun publicDownloadDirectory(
        useSdCard: Boolean,
        phoneDownloadsDir: File,
        sdVolumeRoot: File?,
    ): File? =
        if (useSdCard) {
            sdVolumeRoot?.let { File(it, "Download/$DOWNLOAD_FOLDER_NAME") }
        } else {
            File(phoneDownloadsDir, DOWNLOAD_FOLDER_NAME)
        }

    /**
     * The folder downloads actually go to: the public one when it can
     * be created and written, the legacy app-private one otherwise.
     * The mkdirs/canWrite probe is the permission check — on Android
     * 8.1 Go it fails without the WRITE_EXTERNAL_STORAGE grant.
     */
    fun resolveDownloadDirectory(
        publicDir: File?,
        legacyDir: File,
    ): File {
        if (publicDir != null && isPublicDirUsable(publicDir)) {
            return publicDir
        }
        return legacyDir
    }

    /** The public folder is usable when it exists (or can be created) and is writable. */
    private fun isPublicDirUsable(dir: File): Boolean {
        return try {
            if (!dir.exists() && !dir.mkdirs()) return false
            dir.isDirectory && dir.canWrite()
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Move the legacy app-private folder's contents into the new public
     * folder, once, so what Joe already downloaded survives the app
     * too. Best-effort per file: a name already present at the target
     * is never clobbered, and a failed move leaves the source in place.
     * Returns the number of top-level entries moved.
     */
    fun migrateLegacyDownloads(
        legacyDir: File,
        targetDir: File,
    ): Int {
        if (legacyDir == targetDir || !legacyDir.isDirectory) return 0
        if (!targetDir.exists() && !targetDir.mkdirs()) return 0
        var moved = 0
        for (child in legacyDir.listFiles() ?: return 0) {
            val dest = File(targetDir, child.name)
            if (dest.exists()) continue
            moved += moveTree(child, dest)
        }
        return moved
    }
}
