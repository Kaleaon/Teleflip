// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.storage

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.io.OutputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** Public removable-volume downloads. Never falls back to an app-private folder. */
object SdPublicDownloads {
    const val GRANT_HELP = "SD Downloads unavailable. Insert the card and grant its Download folder in Storage Location."
    private const val PREFS = "teleflip_sd_downloads"
    private const val TREE = "tree"
    internal const val MAX_CANDIDATE_ATTEMPTS = 100
    internal const val EXTERNAL_STORAGE_AUTHORITY = "com.android.externalstorage.documents"
    private val accessFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    private val nameReservations = NameReservationLock()

    data class Saved(val displayName: String, val file: File? = null)

    internal fun matchesDownloadTree(
        volumeId: String,
        documentId: String,
    ): Boolean {
        val volume = documentId.substringBefore(':')
        val folder = documentId.substringAfter(':', "")
        if (volumeId.isBlank() || volumeId.equals("primary", true)) return false
        return volume.equals(volumeId, true) && (folder.equals("Download", true) || folder.equals("Downloads", true))
    }

    fun pickerIntent(): Intent =
        Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(
            accessFlags or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION,
        )

    fun persistGrant(
        context: Context,
        uri: Uri,
        flags: Int,
    ): Boolean {
        if (!matches(context, uri) || (flags and accessFlags) != accessFlags) return false
        return runCatching {
            context.contentResolver.takePersistableUriPermission(uri, flags and accessFlags)
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(TREE, uri.toString()).apply()
            true
        }.getOrDefault(false)
    }

    fun hasGrant(context: Context): Boolean = grantedTree(context) != null

    private fun grantedTree(
        context: Context,
        expectedVolumeId: String? = null,
    ): Uri? {
        val uri =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(TREE, null)
                ?.let(Uri::parse) ?: return null
        if (!matches(context, uri, expectedVolumeId)) return null
        return uri.takeIf {
            context.contentResolver.persistedUriPermissions.any { grant ->
                grant.uri == uri && grant.isReadPermission && grant.isWritePermission
            }
        }
    }

    fun saveFile(
        context: Context,
        source: File,
        displayName: String,
        mimeType: String,
        expectedVolumeId: String? = null,
    ): Saved {
        if (!source.isFile) throw IOException("Downloaded file is missing")
        return save(context, displayName, mimeType, source.length(), expectedVolumeId) { source.inputStream() }
    }

    fun saveText(
        context: Context,
        displayName: String,
        text: String,
    ): Saved {
        val bytes = text.toByteArray(Charsets.UTF_8)
        return save(context, displayName, "text/plain", bytes.size.toLong()) { bytes.inputStream() }
    }

    private fun save(
        context: Context,
        displayName: String,
        mimeType: String,
        bytes: Long,
        expectedVolumeId: String? = null,
        input: () -> InputStream,
    ): Saved {
        if (StorageManager.getRequestedStorageType(context) != StorageLocationType.SD_CARD) throw IOException(GRANT_HELP)
        validateName(displayName)
        val tree = grantedTree(context, expectedVolumeId)
        if (tree != null) {
            if (expectedVolumeId != null && !matchesDownloadTree(expectedVolumeId, DocumentsContract.getTreeDocumentId(tree))) {
                throw IOException("Selected SD card changed. Retry the download.")
            }
            return saveThroughTree(context.contentResolver, tree, displayName, mimeType, bytes, input)
        }
        // Some older devices permit direct public writes. This resolver is strict,
        // and must never return the old TeleFlip app-private directory.
        val dir =
            runCatching { StorageManager.getDownloadDirectory(context) }.getOrNull()
                ?: throw IOException(GRANT_HELP)
        val root = resolveSdVolumeRoot(context, expectedVolumeId) ?: throw IOException(GRANT_HELP)
        if (expectedVolumeId != null && !root.name.equals(expectedVolumeId, ignoreCase = true)) {
            throw IOException("Selected SD card changed. Retry the download.")
        }
        if (dir.parentFile?.canonicalFile != root.canonicalFile ||
            !matchesDownloadTree(root.name, "${root.name}:${dir.name}")
        ) {
            throw IOException(GRANT_HELP)
        }
        return saveRaw(dir, displayName, bytes, input)
    }

    internal fun saveRaw(
        dir: File,
        displayName: String,
        bytes: Long,
        input: () -> InputStream,
    ): Saved {
        validateName(displayName)
        val scopeKey = "raw:${runCatching { dir.canonicalPath }.getOrDefault(dir.absolutePath)}"
        return nameReservations.withReservation(scopeKey, displayName) {
            for (attempt in 0 until MAX_CANDIDATE_ATTEMPTS) {
                val name = candidateName(displayName, attempt)
                val saved =
                    if (attempt == 0) {
                        trySaveRawCandidate(dir, name, bytes, input)
                    } else {
                        nameReservations.withReservation(scopeKey, name) {
                            trySaveRawCandidate(dir, name, bytes, input)
                        }
                    }
                if (saved != null) return@withReservation saved
            }
            throw IOException("Too many files with the same name in SD Downloads")
        }
    }

    internal fun saveThroughTree(
        resolver: ContentResolver,
        tree: Uri,
        displayName: String,
        mimeType: String,
        bytes: Long,
        input: () -> InputStream,
    ): Saved {
        validateName(displayName)
        val id = DocumentsContract.getTreeDocumentId(tree)
        val folder = DocumentsContract.buildDocumentUriUsingTree(tree, id)
        val scopeKey = "tree:$tree"
        return nameReservations.withReservation(scopeKey, displayName) {
            var directProbeEnabled = tree.authority == EXTERNAL_STORAGE_AUTHORITY
            var scannedCandidates: Map<String, Pair<Uri, Long>>? = null
            for (attempt in 0 until MAX_CANDIDATE_ATTEMPTS) {
                val name = candidateName(displayName, attempt)
                val lookup =
                    lookupTreeCandidate(
                        resolver = resolver,
                        tree = tree,
                        id = id,
                        displayName = displayName,
                        candidate = name,
                        directProbeEnabled = directProbeEnabled,
                        scannedCandidates = scannedCandidates,
                    )
                directProbeEnabled = lookup.directProbeEnabled
                scannedCandidates = lookup.scannedCandidates
                val saved =
                    if (attempt == 0) {
                        trySaveTreeCandidate(resolver, folder, name, mimeType, bytes, input, lookup.existing)
                    } else {
                        nameReservations.withReservation(scopeKey, name) {
                            trySaveTreeCandidate(resolver, folder, name, mimeType, bytes, input, lookup.existing)
                        }
                    }
                if (saved != null) return@withReservation saved
            }
            throw IOException("Too many files with the same name in SD Downloads")
        }
    }
}

private class NameReservationLock {
    private val lock = ReentrantLock()
    private val released = lock.newCondition()
    private val activeKeys = HashSet<String>()

    fun <T> withReservation(
        scope: String,
        name: String,
        block: () -> T,
    ): T {
        val key = "$scope\u0000${name.lowercase(Locale.ROOT)}"
        acquire(key)
        try {
            return block()
        } finally {
            release(key)
        }
    }

    private fun acquire(key: String) {
        lock.withLock {
            while (!activeKeys.add(key)) {
                try {
                    released.await()
                } catch (e: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw InterruptedIOException("Interrupted while reserving SD download filename").apply {
                        initCause(e)
                    }
                }
            }
        }
    }

    private fun release(key: String) {
        lock.withLock {
            activeKeys.remove(key)
            released.signalAll()
        }
    }
}

private data class TreeCandidateLookup(
    val existing: Pair<Uri, Long>?,
    val directProbeEnabled: Boolean,
    val scannedCandidates: Map<String, Pair<Uri, Long>>?,
)

private sealed interface DirectProbeResult {
    data class Found(val uri: Uri, val size: Long) : DirectProbeResult

    data object NotFound : DirectProbeResult

    data object Unsupported : DirectProbeResult
}

internal fun resolveSdVolumeRoot(
    context: Context,
    expectedVolumeId: String? = null,
): File? {
    val cached =
        StorageManager.detectSdCardDirectory(context, forceRefresh = false)
            ?.let(DownloadDirectory::sdVolumeRootFrom)
    val needsRefresh =
        cached == null ||
            (expectedVolumeId != null && !cached.name.equals(expectedVolumeId, ignoreCase = true))
    if (!needsRefresh) return cached
    return StorageManager.detectSdCardDirectory(context, forceRefresh = true)
        ?.let(DownloadDirectory::sdVolumeRootFrom)
}

private fun matches(
    context: Context,
    uri: Uri,
    expectedVolumeId: String? = null,
): Boolean {
    if (uri.scheme != "content" || uri.authority != SdPublicDownloads.EXTERNAL_STORAGE_AUTHORITY) return false
    if (uri.pathSegments.size != 2 || uri.pathSegments.first() != "tree") return false
    val treeDocId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull() ?: return false
    val cachedVolume =
        StorageManager.detectSdCardDirectory(context, forceRefresh = false)
            ?.let(DownloadDirectory::sdVolumeRootFrom)?.name
    val expectedMatches = expectedVolumeId == null || cachedVolume.equals(expectedVolumeId, ignoreCase = true)
    if (cachedVolume != null && expectedMatches && SdPublicDownloads.matchesDownloadTree(cachedVolume, treeDocId)) {
        return true
    }
    val refreshedVolume =
        StorageManager.detectSdCardDirectory(context, forceRefresh = true)
            ?.let(DownloadDirectory::sdVolumeRootFrom)?.name ?: return false
    return SdPublicDownloads.matchesDownloadTree(refreshedVolume, treeDocId)
}

private fun trySaveRawCandidate(
    dir: File,
    name: String,
    bytes: Long,
    input: () -> InputStream,
): SdPublicDownloads.Saved? {
    val file = File(dir, name)
    if (file.exists()) {
        return if (file.isFile && file.length() == bytes && sameContents(input, file::inputStream)) {
            SdPublicDownloads.Saved(name, file)
        } else {
            null
        }
    }
    if (!file.createNewFile()) return null
    try {
        copyVerified(
            input = input,
            output = { FileOutputStream(file) },
            expectedBytes = bytes,
            destinationSize = { file.length() },
        )
        return SdPublicDownloads.Saved(name, file)
    } catch (error: Exception) {
        file.delete()
        throw error
    }
}

private fun trySaveTreeCandidate(
    resolver: ContentResolver,
    folder: Uri,
    name: String,
    mimeType: String,
    bytes: Long,
    input: () -> InputStream,
    existing: Pair<Uri, Long>?,
): SdPublicDownloads.Saved? {
    if (existing != null) {
        val same =
            existing.second == bytes &&
                sameContents(input) {
                    resolver.openInputStream(existing.first) ?: throw IOException(SdPublicDownloads.GRANT_HELP)
                }
        return if (same) SdPublicDownloads.Saved(name) else null
    }
    return writeTreeDocument(resolver, folder, name, mimeType, bytes, input)
}

private fun lookupTreeCandidate(
    resolver: ContentResolver,
    tree: Uri,
    id: String,
    displayName: String,
    candidate: String,
    directProbeEnabled: Boolean,
    scannedCandidates: Map<String, Pair<Uri, Long>>?,
): TreeCandidateLookup {
    if (directProbeEnabled) {
        when (val probe = probeDirectTreeCandidate(resolver, tree, id, candidate)) {
            is DirectProbeResult.Found ->
                return TreeCandidateLookup(probe.uri to probe.size, directProbeEnabled = true, scannedCandidates = null)
            DirectProbeResult.NotFound ->
                return TreeCandidateLookup(null, directProbeEnabled = true, scannedCandidates = null)
            DirectProbeResult.Unsupported -> Unit
        }
    }
    val candidates =
        scannedCandidates ?: findCandidateDocumentsInTree(
            resolver = resolver,
            tree = tree,
            id = id,
            candidateNames = buildCandidateNames(displayName),
        )
    return TreeCandidateLookup(
        existing = candidates[candidate.lowercase(Locale.ROOT)],
        directProbeEnabled = false,
        scannedCandidates = candidates,
    )
}

private fun probeDirectTreeCandidate(
    resolver: ContentResolver,
    tree: Uri,
    id: String,
    name: String,
): DirectProbeResult {
    val candidateUri = DocumentsContract.buildDocumentUriUsingTree(tree, "${id.trimEnd('/')}/$name")
    return try {
        val cursor =
            resolver.query(candidateUri, arrayOf("_display_name", "_size"), null, null, null)
                ?: return DirectProbeResult.Unsupported
        cursor.use {
            if (!it.moveToFirst()) return DirectProbeResult.NotFound
            val size = if (it.isNull(1)) -1L else it.getLong(1)
            DirectProbeResult.Found(candidateUri, size)
        }
    } catch (_: FileNotFoundException) {
        DirectProbeResult.NotFound
    } catch (error: SecurityException) {
        throw IOException(SdPublicDownloads.GRANT_HELP, error)
    } catch (_: IllegalArgumentException) {
        DirectProbeResult.Unsupported
    } catch (_: UnsupportedOperationException) {
        DirectProbeResult.Unsupported
    }
}

internal fun buildCandidateNames(displayName: String): Set<String> =
    (0 until SdPublicDownloads.MAX_CANDIDATE_ATTEMPTS).mapTo(HashSet(SdPublicDownloads.MAX_CANDIDATE_ATTEMPTS)) {
        candidateName(displayName, it).lowercase(Locale.ROOT)
    }

internal fun findCandidateDocumentsInTree(
    resolver: ContentResolver,
    tree: Uri,
    id: String,
    candidateNames: Set<String>,
): Map<String, Pair<Uri, Long>> {
    val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, id)
    val matches = HashMap<String, Pair<Uri, Long>>(candidateNames.size.coerceAtMost(SdPublicDownloads.MAX_CANDIDATE_ATTEMPTS))
    resolver.query(children, arrayOf("document_id", "_display_name", "_size"), null, null, null)?.use { cursor ->
        while (cursor.moveToNext()) {
            if (cursor.isNull(0) || cursor.isNull(1)) continue
            val normalizedName = cursor.getString(1).lowercase(Locale.ROOT)
            if (normalizedName !in candidateNames) continue
            val uri = DocumentsContract.buildDocumentUriUsingTree(tree, cursor.getString(0))
            val size = if (cursor.isNull(2)) -1L else cursor.getLong(2)
            matches[normalizedName] = uri to size
            if (matches.size == candidateNames.size) break
        }
    } ?: throw IOException(SdPublicDownloads.GRANT_HELP)
    return matches
}

private fun writeTreeDocument(
    resolver: ContentResolver,
    folder: Uri,
    name: String,
    mimeType: String,
    bytes: Long,
    input: () -> InputStream,
): SdPublicDownloads.Saved {
    val document =
        DocumentsContract.createDocument(resolver, folder, mimeType, name)
            ?: throw IOException(SdPublicDownloads.GRANT_HELP)
    try {
        var queriedDisplayName: String? = null
        copyVerified(
            input = input,
            output = { openTreeOutputStream(resolver, document) },
            expectedBytes = bytes,
            destinationSize = {
                val metadata = queryDocumentMetadata(resolver, document)
                queriedDisplayName = metadata.first
                metadata.second
            },
        )
        return SdPublicDownloads.Saved(queriedDisplayName ?: name)
    } catch (error: Exception) {
        runCatching { DocumentsContract.deleteDocument(resolver, document) }
        throw error
    }
}

private fun openTreeOutputStream(
    resolver: ContentResolver,
    document: Uri,
): OutputStream {
    val pfd = runCatching { resolver.openFileDescriptor(document, "w") }.getOrNull()
    if (pfd != null) {
        return ParcelFileDescriptor.AutoCloseOutputStream(pfd)
    }
    return resolver.openOutputStream(document, "w") ?: throw IOException(SdPublicDownloads.GRANT_HELP)
}

private fun queryDocumentMetadata(
    resolver: ContentResolver,
    document: Uri,
): Pair<String?, Long> {
    resolver.query(document, arrayOf("_display_name", "_size"), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) {
            val actualName = if (cursor.isNull(0)) null else cursor.getString(0)
            val actualSize = if (cursor.isNull(1)) -1L else cursor.getLong(1)
            return actualName to actualSize
        }
    }
    return null to -1L
}

private fun validateName(name: String) {
    require(name.isNotBlank() && name != "." && name != "..")
    require(!name.contains('/') && !name.contains('\\'))
}

internal fun copyVerified(
    input: () -> InputStream,
    output: () -> OutputStream,
    expectedBytes: Long,
    sync: (OutputStream) -> Unit = { stream ->
        if (stream is FileOutputStream) {
            stream.fd.sync()
        }
    },
    destinationSize: () -> Long,
) {
    val count =
        output().use { destination ->
            input().use { source ->
                source.copyTo(destination)
            }.also {
                destination.flush()
                sync(destination)
            }
        }
    if (count != expectedBytes || destinationSize() != expectedBytes) {
        throw IOException("Incomplete SD download")
    }
}

private fun candidateName(
    name: String,
    attempt: Int,
): String {
    if (attempt == 0) return name
    val dot = name.lastIndexOf('.')
    return if (dot > 0) "${name.substring(0, dot)} ($attempt)${name.substring(dot)}" else "$name ($attempt)"
}

private fun sameContents(
    first: () -> InputStream,
    second: () -> InputStream,
): Boolean = runCatching { digest(first).contentEquals(digest(second)) }.getOrDefault(false)

private fun digest(input: () -> InputStream): ByteArray {
    val digest = MessageDigest.getInstance("SHA-256")
    input().use {
        val buffer = ByteArray(8192)
        while (true) {
            val read = it.read(buffer)
            if (read < 0) break
            digest.update(buffer, 0, read)
        }
    }
    return digest.digest()
}
