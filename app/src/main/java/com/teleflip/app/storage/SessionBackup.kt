// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.storage

import java.io.File
import java.nio.file.Files
import java.security.MessageDigest

/**
 * SD-card session backup/restore core (Joe's order Dec 7, 2026; parity
 * queue A1): copy the TDLib session database + app settings to
 * `Download/TeleFlipBackup/` on the card so an erased/reinstalled app
 * can restore the signed-in account without a sign-in code from
 * another device.
 *
 * This file is the pure file engine — no Android, no credentials of
 * its own. The caller supplies named sections (e.g. "tdlib" to the
 * `tdlib_<apiId>` database dir, "settings" to a staged settings dir)
 * and decides what goes in them. Two caller duties matter:
 *
 * 1. Quiesce TDLib before backing up its database directory. Copying
 *    a live SQLite/binlog directory can capture a torn state; the
 *    hashes here prove the copy is faithful, not that the source was
 *    consistent.
 * 2. A backup that must restore after the app is erased has to carry
 *    the raw TDLib database key alongside the database: the key is
 *    normally wrapped by an Android Keystore key that is erased with
 *    the app (see DatabaseKeyStore), so a database-only backup can
 *    never be opened again. That also means the backup folder is as
 *    sensitive as the signed-in session itself — anyone who can read
 *    the card can read the account. The Settings wiring must say so
 *    plainly before the first backup is written.
 *
 * Safety shape: a backup is written to a staging sibling, hashed,
 * verified against its own manifest, and only then swapped into
 * place, so a failed or interrupted backup never destroys the last
 * good one. Restore verifies every hash before touching any target,
 * and refuses manifest paths that escape their section.
 */
object SessionBackup {
    const val BACKUP_FOLDER_NAME = "TeleFlipBackup"
    const val MANIFEST_NAME = "manifest.txt"
    const val FORMAT_VERSION = 1

    private val SECTION_NAME = Regex("[A-Za-z0-9_-]+")

    data class Entry(
        val path: String,
        val sizeBytes: Long,
        val sha256: String,
    )

    data class Manifest(
        val createdAtMillis: Long,
        val appVersion: String,
        val entries: List<Entry>,
    )

    data class Outcome(
        val ok: Boolean,
        val message: String,
        val manifest: Manifest? = null,
    )

    /**
     * Write a fresh backup of [sections] into [backupDir], replacing
     * any previous backup only after the new one verifies.
     */
    fun backup(
        sections: Map<String, File>,
        backupDir: File,
        createdAtMillis: Long,
        appVersion: String,
    ): Outcome {
        validateSections(sections)?.let { return it }
        val parent =
            backupDir.absoluteFile.parentFile
                ?: return Outcome(false, "Backup folder has no parent: $backupDir")
        if (!parent.exists() && !parent.mkdirs()) {
            return Outcome(false, "Cannot create backup parent folder: $parent")
        }
        val staging = File(parent, backupDir.name + ".staging")
        staging.deleteRecursively()
        return try {
            val entries = copySections(sections, staging)
            val manifest = Manifest(createdAtMillis, SessionBackupManifest.sanitize(appVersion), entries)
            File(staging, MANIFEST_NAME).writeText(SessionBackupManifest.render(manifest))
            val check = verify(staging)
            if (!check.ok) {
                staging.deleteRecursively()
                return Outcome(false, "New backup failed verification: ${check.message}")
            }
            if (!replaceDir(staging, backupDir)) {
                staging.deleteRecursively()
                return Outcome(false, "Cannot move new backup into place: $backupDir")
            }
            Outcome(true, "Backup written: ${entries.size} files", manifest)
        } catch (e: Exception) {
            staging.deleteRecursively()
            Outcome(false, "Backup failed: ${e.message}")
        }
    }

    /** Parse [backupDir]'s manifest, or null when missing/malformed. */
    fun readManifest(backupDir: File): Manifest? {
        val file = File(backupDir, MANIFEST_NAME)
        if (!file.isFile) return null
        return try {
            SessionBackupManifest.parse(file.readLines())
        } catch (_: Exception) {
            null
        }
    }

    /** Check every manifest entry exists with matching size + SHA-256. */
    fun verify(backupDir: File): Outcome {
        val manifest =
            readManifest(backupDir)
                ?: return Outcome(false, "No readable backup manifest in $backupDir")
        for (entry in manifest.entries) {
            val file =
                resolveEntry(backupDir, entry.path)
                    ?: return Outcome(false, "Backup entry escapes its folder: ${entry.path}")
            if (!file.isFile) return Outcome(false, "Backup file missing: ${entry.path}")
            if (file.length() != entry.sizeBytes) {
                return Outcome(false, "Backup file size mismatch: ${entry.path}")
            }
            if (sha256(file) != entry.sha256) {
                return Outcome(false, "Backup file checksum mismatch: ${entry.path}")
            }
        }
        return Outcome(true, "Backup verified: ${manifest.entries.size} files", manifest)
    }

    /**
     * Restore the sections named in [sections] from [backupDir].
     * Verifies the whole backup first; on any mismatch nothing is
     * touched. Each target is staged beside itself and swapped in, so
     * an interrupted restore leaves either the old or the new tree.
     */
    fun restore(
        backupDir: File,
        sections: Map<String, File>,
    ): Outcome {
        val check = verify(backupDir)
        if (!check.ok) return Outcome(false, "Restore refused: ${check.message}")
        val manifest = check.manifest ?: return Outcome(false, "Restore refused: no manifest")
        val backupSections = manifest.entries.map { it.path.substringBefore('/') }.toSet()
        val unknown = backupSections - sections.keys
        if (unknown.isNotEmpty()) {
            return Outcome(false, "Restore refused: no target for section(s) $unknown")
        }
        return try {
            for ((name, target) in sections) {
                if (name !in backupSections) continue
                restoreSection(backupDir, name, target)
            }
            Outcome(true, "Restore complete: ${manifest.entries.size} files", manifest)
        } catch (e: Exception) {
            Outcome(false, "Restore failed: ${e.message}")
        }
    }

    private fun validateSections(sections: Map<String, File>): Outcome? {
        if (sections.isEmpty()) return Outcome(false, "Nothing to back up")
        for ((name, dir) in sections) {
            if (!SECTION_NAME.matches(name)) {
                return Outcome(false, "Bad backup section name: $name")
            }
            if (!dir.isDirectory) {
                return Outcome(false, "Backup source missing: $name ($dir)")
            }
        }
        return null
    }

    private fun copySections(
        sections: Map<String, File>,
        staging: File,
    ): List<Entry> {
        val entries = mutableListOf<Entry>()
        for ((name, source) in sections.toSortedMap()) {
            val files =
                source.walkTopDown()
                    .filter { it.isFile && !Files.isSymbolicLink(it.toPath()) }
                    .sortedBy { it.relativeTo(source).path }
            for (file in files) {
                val relative = file.relativeTo(source).path.replace(File.separatorChar, '/')
                val dest = File(staging, "$name/$relative")
                dest.parentFile?.mkdirs()
                file.copyTo(dest, overwrite = true)
                entries += Entry("$name/$relative", dest.length(), sha256(dest))
            }
        }
        check(entries.isNotEmpty()) { "Backup sources contain no files" }
        return entries
    }

    private fun restoreSection(
        backupDir: File,
        name: String,
        target: File,
    ) {
        val source = File(backupDir, name)
        val parent =
            target.absoluteFile.parentFile
                ?: error("Restore target has no parent: $target")
        parent.mkdirs()
        val staging = File(parent, target.name + ".restore-staging")
        staging.deleteRecursively()
        source.copyRecursively(staging, overwrite = true)
        check(replaceDir(staging, target)) { "Cannot move restored $name into place" }
    }

    /**
     * Swap [staging] into [target]'s place, keeping the old tree until
     * the new one is in. Returns false (old tree restored) on failure.
     */
    private fun replaceDir(
        staging: File,
        target: File,
    ): Boolean {
        val old = File(target.absoluteFile.parentFile, target.name + ".old")
        old.deleteRecursively()
        val hadTarget = target.exists()
        if (hadTarget && !target.renameTo(old)) return false
        if (!staging.renameTo(target)) {
            if (hadTarget) old.renameTo(target)
            return false
        }
        old.deleteRecursively()
        return true
    }

    /** Resolve a manifest entry inside [backupDir]; null on traversal. */
    private fun resolveEntry(
        backupDir: File,
        path: String,
    ): File? {
        if (path.isBlank() || path.startsWith("/")) return null
        if (path.contains('\\')) return null
        val parts = path.split('/')
        if (parts.size < 2) return null
        if (parts.any { it.isEmpty() || it == "." || it == ".." }) return null
        if (!SECTION_NAME.matches(parts[0])) return null
        return File(backupDir, path)
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}

/** Text manifest for [SessionBackup]: header, metadata, one hashed entry per line. */
internal object SessionBackupManifest {
    private const val HEADER = "teleflip-session-backup"

    fun sanitize(value: String): String = value.replace('\n', ' ').replace('\r', ' ').replace('\t', ' ')

    fun render(manifest: SessionBackup.Manifest): String {
        val out = StringBuilder()
        out.append("$HEADER ${SessionBackup.FORMAT_VERSION}\n")
        out.append("createdAtMillis=${manifest.createdAtMillis}\n")
        out.append("appVersion=${manifest.appVersion}\n")
        for (entry in manifest.entries) {
            out.append("entry\t${entry.path}\t${entry.sizeBytes}\t${entry.sha256}\n")
        }
        return out.toString()
    }

    fun parse(lines: List<String>): SessionBackup.Manifest? {
        if (lines.isEmpty() || lines[0] != "$HEADER ${SessionBackup.FORMAT_VERSION}") return null
        var createdAt: Long? = null
        var appVersion = ""
        val entries = mutableListOf<SessionBackup.Entry>()
        for (line in lines.drop(1)) {
            when {
                line.startsWith("createdAtMillis=") ->
                    createdAt = line.removePrefix("createdAtMillis=").toLongOrNull() ?: return null
                line.startsWith("appVersion=") ->
                    appVersion = line.removePrefix("appVersion=")
                line.startsWith("entry\t") ->
                    entries += parseEntry(line) ?: return null
                line.isNotBlank() -> return null
            }
        }
        val created = createdAt ?: return null
        if (entries.isEmpty()) return null
        return SessionBackup.Manifest(created, appVersion, entries)
    }

    private fun parseEntry(line: String): SessionBackup.Entry? {
        val parts = line.split('\t')
        if (parts.size != 4) return null
        val size = parts[2].toLongOrNull() ?: return null
        if (size < 0 || parts[3].length != 64) return null
        return SessionBackup.Entry(parts[1], size, parts[3])
    }
}
