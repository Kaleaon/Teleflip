// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.storage

import com.teleflip.app.model.AccountSlotPolicy
import java.io.File

/**
 * Joe-reported 1.0.7 bug (j): downloads landed in the app-private
 * `TeleFlip_Downloads` folder (`Android/data/com.teleflip.app/...`),
 * so erasing the app erased everything downloaded with it.
 *
 * Downloads now resolve to the phone's real public Downloads folder
 * (shared storage, survives the app) — the SD card's public `Download`
 * folder when SD storage is selected, the phone's public `Downloads`
 * folder otherwise. Joe re-reported Dec 12, 2026 that files still
 * landed in a TeleFlip folder: the public folder itself is the
 * target now, with no `TeleFlip_Downloads` subfolder inside it, and
 * the old subfolder's contents migrate up into it. The resolution is pure path math so it can be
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

/**
 * SD-card session backup folder (parity A1, Joe's order Dec 7, 2026):
 * a sibling of the downloads folder in the same public Download(s)
 * folder, so it survives the app being erased. Unlike downloads it
 * has NO app-private fallback — a backup inside the app's own folder
 * would be erased with the app, which is the one thing it exists to
 * survive. The folder is as sensitive as the signed-in session.
 */
const val SESSION_BACKUP_FOLDER_NAME = "TeleFlipBackup"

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
     * public Downloads folder itself, or the SD card's public
     * `Download` folder itself — direct downloads land in Downloads,
     * not in a TeleFlip subfolder inside it (Joe, Dec 12, 2026). Null
     * for SD when no volume root resolves — the caller falls back to
     * the legacy folder.
     */
    fun publicDownloadDirectory(
        useSdCard: Boolean,
        phoneDownloadsDir: File,
        sdVolumeRoot: File?,
    ): File? =
        if (useSdCard) {
            sdVolumeRoot?.let { File(it, "Download") }
        } else {
            phoneDownloadsDir
        }

    /**
     * The pre-Dec-12 public download folder: `TeleFlip_Downloads`
     * inside the public Downloads folder. Kept only as a migration
     * source so files already saved there move up into Downloads
     * itself. Null for SD when no volume root resolves.
     */
    fun legacyPublicDownloadDirectory(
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
     * Session-backup folder name for an account slot (B12 slice
     * 3b): the primary slot keeps `TeleFlipBackup` (existing
     * backups stay findable, no migration); later slots get their
     * own folder so backing up one account never overwrites
     * another account's backup.
     */
    fun sessionBackupFolderName(slot: Int): String =
        if (AccountSlotPolicy.normalizeSlot(slot) == AccountSlotPolicy.PRIMARY_SLOT) {
            SESSION_BACKUP_FOLDER_NAME
        } else {
            "$SESSION_BACKUP_FOLDER_NAME-acct${AccountSlotPolicy.normalizeSlot(slot)}"
        }

    /**
     * The public session-backup folder for the selected storage:
     * `TeleFlipBackup` beside the downloads folder — the phone's
     * public Downloads folder, or the SD card's public `Download`
     * folder. Null for SD when no volume root resolves; the caller
     * must refuse the backup rather than fall back to app-private
     * storage (see [SESSION_BACKUP_FOLDER_NAME]).
     */
    fun sessionBackupDirectory(
        useSdCard: Boolean,
        phoneDownloadsDir: File,
        sdVolumeRoot: File?,
        slot: Int = AccountSlotPolicy.PRIMARY_SLOT,
    ): File? =
        if (useSdCard) {
            sdVolumeRoot?.let { File(it, "Download/${sessionBackupFolderName(slot)}") }
        } else {
            File(phoneDownloadsDir, sessionBackupFolderName(slot))
        }

    /**
     * Every place a session backup may already sit, for the
     * first-run restore offer: a fresh install has lost the stored
     * storage choice (it dies with the erased app), so both the
     * phone's public Downloads folder and the SD card's public
     * `Download` folder are checked, phone first, duplicates removed.
     */
    fun sessionBackupCandidates(
        phoneDownloadsDir: File,
        sdVolumeRoot: File?,
        slot: Int = AccountSlotPolicy.PRIMARY_SLOT,
    ): List<File> =
        listOfNotNull(
            sessionBackupDirectory(false, phoneDownloadsDir, sdVolumeRoot, slot),
            sessionBackupDirectory(true, phoneDownloadsDir, sdVolumeRoot, slot),
        ).distinct()

    /**
     * Whether a download/save must ask for WRITE_EXTERNAL_STORAGE
     * first (Joe, Dec 12, 2026): on API 28 and below the public
     * Downloads File path needs the grant, and without it the save
     * silently fell back to the app-private TeleFlip folder. Callers
     * ask at download/save time and stop that attempt instead of
     * landing the file in the wrong folder. API 29+ needs no ask
     * (scoped storage / MediaStore; the manifest caps the permission
     * at maxSdk 28).
     */
    fun needsStoragePermissionAsk(
        sdkInt: Int,
        permissionGranted: Boolean,
    ): Boolean = sdkInt <= 28 && !permissionGranted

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
