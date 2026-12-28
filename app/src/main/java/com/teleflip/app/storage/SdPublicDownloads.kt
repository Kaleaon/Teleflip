// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.storage

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.DigestInputStream
import java.security.MessageDigest

/** Public removable-volume downloads. Never falls back to an app-private folder. */
object SdPublicDownloads {
    const val GRANT_HELP = "SD Downloads unavailable. Insert the card and grant its Download folder in Storage Location."
    private const val PREFS = "teleflip_sd_downloads"
    private const val TREE = "tree"
    private val accessFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION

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

    private fun grantedTree(context: Context): Uri? {
        val uri =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(TREE, null)
                ?.let(Uri::parse) ?: return null
        if (!matches(context, uri)) return null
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

    @Synchronized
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
        val tree = grantedTree(context)
        if (tree != null) {
            if (expectedVolumeId != null && !matchesDownloadTree(expectedVolumeId, DocumentsContract.getTreeDocumentId(tree))) {
                throw IOException("Selected SD card changed. Retry the download.")
            }
            return saveThroughTree(context, tree, displayName, mimeType, bytes, input)
        }
        // Some older devices permit direct public writes. This resolver is strict,
        // and must never return the old TeleFlip app-private directory.
        val dir =
            runCatching { StorageManager.getDownloadDirectory(context) }.getOrNull()
                ?: throw IOException(GRANT_HELP)
        val root =
            StorageManager.detectSdCardDirectory(context, forceRefresh = true)
                ?.let(DownloadDirectory::sdVolumeRootFrom) ?: throw IOException(GRANT_HELP)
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

    @Synchronized
    internal fun saveRaw(
        dir: File,
        displayName: String,
        bytes: Long,
        input: () -> InputStream,
    ): Saved {
        validateName(displayName)
        for (attempt in 0 until 100) {
            val name = candidateName(displayName, attempt)
            val file = File(dir, name)
            if (file.exists()) {
                if (file.isFile && file.length() == bytes && sameContents(input, file::inputStream)) return Saved(name, file)
                continue
            }
            if (!file.createNewFile()) continue
            try {
                copyVerified(input, file::outputStream, file::inputStream, bytes)
                return Saved(name, file)
            } catch (error: Exception) {
                file.delete()
                throw error
            }
        }
        throw IOException("Too many files with the same name in SD Downloads")
    }

    private fun saveThroughTree(
        context: Context,
        tree: Uri,
        displayName: String,
        mimeType: String,
        bytes: Long,
        input: () -> InputStream,
    ): Saved {
        val resolver = context.contentResolver
        val id = DocumentsContract.getTreeDocumentId(tree)
        val folder = DocumentsContract.buildDocumentUriUsingTree(tree, id)
        val existing = existingTreeDocuments(resolver, tree, id)
        for (attempt in 0 until 100) {
            val name = candidateName(displayName, attempt)
            val child = existing[name]
            if (child != null) {
                val same =
                    child.second == bytes &&
                        sameContents(input) {
                            resolver.openInputStream(child.first) ?: throw IOException(GRANT_HELP)
                        }
                if (same) return Saved(name)
                continue
            }
            return writeTreeDocument(resolver, folder, name, mimeType, bytes, input)
        }
        throw IOException("Too many files with the same name in SD Downloads")
    }
}

private fun volumeId(context: Context): String? =
    StorageManager.detectSdCardDirectory(context, forceRefresh = true)
        ?.let(DownloadDirectory::sdVolumeRootFrom)?.name

private fun matches(
    context: Context,
    uri: Uri,
): Boolean {
    if (uri.scheme != "content" || uri.authority != "com.android.externalstorage.documents") return false
    if (uri.pathSegments.size != 2 || uri.pathSegments.first() != "tree") return false
    val volume = volumeId(context) ?: return false
    return runCatching { SdPublicDownloads.matchesDownloadTree(volume, DocumentsContract.getTreeDocumentId(uri)) }.getOrDefault(false)
}

private fun existingTreeDocuments(
    resolver: android.content.ContentResolver,
    tree: Uri,
    id: String,
): Map<String, Pair<Uri, Long>> {
    val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, id)
    val existing = mutableMapOf<String, Pair<Uri, Long>>()
    resolver.query(children, arrayOf("document_id", "_display_name", "_size"), null, null, null)?.use {
        while (it.moveToNext()) {
            if (!it.isNull(0) && !it.isNull(1)) {
                val uri = DocumentsContract.buildDocumentUriUsingTree(tree, it.getString(0))
                val size = if (it.isNull(2)) -1L else it.getLong(2)
                existing[it.getString(1)] = uri to size
            }
        }
    } ?: throw IOException(SdPublicDownloads.GRANT_HELP)
    return existing
}

private fun writeTreeDocument(
    resolver: android.content.ContentResolver,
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
        copyVerified(
            input,
            { resolver.openOutputStream(document, "w") ?: throw IOException(SdPublicDownloads.GRANT_HELP) },
            { resolver.openInputStream(document) ?: throw IOException(SdPublicDownloads.GRANT_HELP) },
            bytes,
        )
        val actualName =
            resolver.query(document, arrayOf("_display_name"), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
        return SdPublicDownloads.Saved(actualName ?: name)
    } catch (error: Exception) {
        runCatching { DocumentsContract.deleteDocument(resolver, document) }
        throw error
    }
}

private fun validateName(name: String) {
    require(name.isNotBlank() && name != "." && name != "..")
    require(!name.contains('/') && !name.contains('\\'))
}

private fun copyVerified(
    input: () -> InputStream,
    output: () -> OutputStream,
    readback: () -> InputStream,
    expectedBytes: Long,
) {
    val sourceHash = MessageDigest.getInstance("SHA-256")
    val count =
        output().use { destination ->
            DigestInputStream(input(), sourceHash).use { source ->
                source.copyTo(destination)
            }
        }
    if (count != expectedBytes || !sourceHash.digest().contentEquals(digest(readback))) {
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
