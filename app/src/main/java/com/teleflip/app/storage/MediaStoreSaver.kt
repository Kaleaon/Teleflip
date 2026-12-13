// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.storage

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import java.io.BufferedWriter
import java.io.File
import java.io.FileInputStream
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets

/**
 * MAN-02 (standards gap list §277 item 12): the Android half of the
 * MediaStore save path. Every function is `@RequiresApi(Q)` and is
 * only called where the caller already checked `SDK_INT >= Q` (the
 * [MediaSaveTarget] resolvers return null below that) — lint sees the
 * guard at the call site, per the `inspectApi30Exits` precedent.
 *
 * Writes use the `IS_PENDING` dance (insert pending, write, clear)
 * so a half-written file never shows up in the gallery or in another
 * app's listing. A failed insert or write deletes the half-made entry
 * and returns null; nothing here ever throws, so a caller can fall
 * back to its error toast. No storage permission is needed for these
 * calls: on API 29+ an app writes its own MediaStore entries without
 * one, which is the point of the migration.
 */
object MediaStoreSaver {
    @RequiresApi(Build.VERSION_CODES.Q)
    fun saveFile(
        context: Context,
        source: File,
        displayName: String,
        target: MediaSaveDestination,
    ): Uri? {
        val uri = insert(context, displayName, target) ?: return null
        return try {
            val stream = context.contentResolver.openOutputStream(uri)
            if (stream == null) {
                deleteQuietly(context, uri)
                return null
            }
            stream.use { out ->
                FileInputStream(source).use { input -> input.copyTo(out) }
            }
            clearPending(context, uri)
            uri
        } catch (ignored: Throwable) {
            deleteQuietly(context, uri)
            null
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    fun writeText(
        context: Context,
        displayName: String,
        target: MediaSaveDestination,
        content: String,
    ): Uri? {
        val uri = insert(context, displayName, target) ?: return null
        return try {
            val stream = context.contentResolver.openOutputStream(uri)
            if (stream == null) {
                deleteQuietly(context, uri)
                return null
            }
            stream.use { out ->
                out.write(content.toByteArray(Charsets.UTF_8))
            }
            clearPending(context, uri)
            uri
        } catch (ignored: Throwable) {
            deleteQuietly(context, uri)
            null
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    fun writeStream(
        context: Context,
        displayName: String,
        target: MediaSaveDestination,
        writeBlock: (BufferedWriter) -> Unit,
    ): Uri? {
        val uri = insert(context, displayName, target) ?: return null
        return try {
            val stream = context.contentResolver.openOutputStream(uri)
            if (stream == null) {
                deleteQuietly(context, uri)
                return null
            }
            BufferedWriter(OutputStreamWriter(stream, StandardCharsets.UTF_8)).use { writer ->
                writeBlock(writer)
                writer.flush()
            }
            clearPending(context, uri)
            uri
        } catch (ignored: Throwable) {
            deleteQuietly(context, uri)
            null
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun insert(
        context: Context,
        displayName: String,
        target: MediaSaveDestination,
    ): Uri? {
        return try {
            val values =
                ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
                    put(MediaStore.MediaColumns.MIME_TYPE, target.mimeType)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, target.relativePath)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
            context.contentResolver.insert(Uri.parse(target.collectionUri), values)
        } catch (ignored: Throwable) {
            null
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun clearPending(
        context: Context,
        uri: Uri,
    ) {
        try {
            val values =
                ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }
            context.contentResolver.update(uri, values, null, null)
        } catch (ignored: Throwable) {
        }
    }

    private fun deleteQuietly(
        context: Context,
        uri: Uri,
    ) {
        try {
            context.contentResolver.delete(uri, null, null)
        } catch (ignored: Throwable) {
        }
    }
}
