// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.media

import android.content.ContentProvider
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.CursorWrapper
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.storage.StagedUploadCachePruner
import com.teleflip.app.storage.StorageManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver
import java.io.ByteArrayInputStream
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MediaStoreMediaScannerTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context
    private lateinit var provider: FakeMediaProvider

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        provider = FakeMediaProvider(tempFolder.newFolder("media_blobs"))
        ShadowContentResolver.registerProviderInternal(MediaStore.AUTHORITY, provider)
    }

    @Test
    fun scanDeviceImagesFiltersExtensionsPendingRowsAndSortsNewestFirst() {
        provider.addRow(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id = 1L, name = "older.jpg", modifiedSec = 100L, size = 1000L)
        provider.addRow(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id = 2L, name = "newest.PNG", modifiedSec = 300L, size = 2000L)
        provider.addRow(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id = 3L, name = "ignored.pdf", modifiedSec = 400L, size = 3000L)
        provider.addRow(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id = 4L, name = "pending.jpg", modifiedSec = 500L, size = 4000L, pending = 1)
        provider.addRow(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id = 5L, name = "middle.webp", modifiedSec = 200L, size = 1500L)

        val entries = MediaStoreMediaScanner.scanDeviceImages(context)
        assertEquals(listOf("newest.PNG", "middle.webp", "older.jpg"), entries.map { it.name })
        assertEquals(
            ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, 2L).toString(),
            entries.first().contentUri,
        )
        assertEquals(300_000L, entries.first().dateAdded)
    }

    @Test
    fun scanDeviceImagesEnforcesMaxEntriesCap() {
        for (i in 1..15) {
            provider.addRow(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                id = i.toLong(),
                name = "img_$i.jpg",
                modifiedSec = i.toLong(),
                size = 512L,
            )
        }
        val entries = MediaStoreMediaScanner.scanDeviceImages(context, limit = 5)
        assertEquals(5, entries.size)
        assertEquals(listOf("img_15.jpg", "img_14.jpg", "img_13.jpg", "img_12.jpg", "img_11.jpg"), entries.map { it.name })
    }

    @Test
    fun scanRecentVideosOrGifsCombinesVideoImagesAndDownloadsWithDefaultLimit(): Unit =
        runBlocking {
            for (i in 1..6) {
                provider.addRow(
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                    id = i.toLong(),
                    name = "vid_$i.mp4",
                    modifiedSec = i * 10L,
                    size = 1024L,
                )
            }
            provider.addRow(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id = 100L, name = "funny.gif", modifiedSec = 55L, size = 800L)
            provider.addRow(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id = 101L, name = "still.jpg", modifiedSec = 99L, size = 800L)
            provider.addRow(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id = 200L, name = "dl_clip.webm", modifiedSec = 70L, size = 2048L)
            provider.addRow(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id = 201L, name = "readme.txt", modifiedSec = 80L, size = 128L)

            val items = MediaStoreMediaScanner.scanRecentVideosOrGifs(context, setOf("mp4", "mkv", "webm", "3gp", "gif"))
            assertEquals(RecentAttachmentScanner.DEFAULT_LIMIT, items.size)
            assertEquals(
                listOf("dl_clip.webm", "vid_6.mp4", "funny.gif", "vid_5.mp4", "vid_4.mp4", "vid_3.mp4", "vid_2.mp4"),
                items.map { it.name },
            )
        }

    @Test
    fun scanRecentDocumentsQueriesDownloadsAndFilesAndDeduplicates(): Unit =
        runBlocking {
            val filesUri = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)
            provider.addRow(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id = 1L, name = "invoice.pdf", modifiedSec = 200L, size = 4096L)
            // Duplicate entry also visible in MediaStore.Files
            provider.addRow(filesUri, id = 10L, name = "invoice.pdf", modifiedSec = 200L, size = 4096L)
            provider.addRow(filesUri, id = 11L, name = "notes.txt", modifiedSec = 300L, size = 512L)
            // Directory-like entry (no extension and 0 bytes) should be skipped
            provider.addRow(filesUri, id = 12L, name = "Documents", modifiedSec = 400L, size = 0L)

            val items = MediaStoreMediaScanner.scanRecentDocuments(context)
            assertEquals(listOf("notes.txt", "invoice.pdf"), items.map { it.name })
        }

    @Test
    fun handlesNullEmptyAndThrowingCursorsGracefully(): Unit =
        runBlocking {
            provider.returnNullCursor = true
            assertTrue(MediaStoreMediaScanner.scanRecentDocuments(context).isEmpty())

            provider.returnNullCursor = false
            assertTrue(MediaStoreMediaScanner.scanRecentImages(context, setOf("jpg")).isEmpty())

            provider.throwSecurityException = true
            assertTrue(MediaStoreMediaScanner.scanDeviceImages(context).isEmpty())
            assertTrue(MediaStoreMediaScanner.scanRecentVideosOrGifs(context, setOf("mp4")).isEmpty())
        }

    @Test
    fun scanChecksCoroutineCancellationBetweenRows(): Unit =
        runBlocking {
            for (i in 1..20) {
                provider.addRow(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    id = i.toLong(),
                    name = "p$i.jpg",
                    modifiedSec = i.toLong(),
                    size = 100L,
                )
            }
            var cancelled = false
            val job = Job()
            provider.onRowRead = { rowCount ->
                if (rowCount == 3) job.cancel()
            }
            val runner =
                launch(job) {
                    try {
                        MediaStoreMediaScanner.scanRecentImages(context, setOf("jpg"))
                    } catch (_: CancellationException) {
                        cancelled = true
                    }
                }
            runner.join()
            assertTrue("Expected scan to stop on CancellationException", cancelled)
            assertTrue("Expected early stop before reading all 20 rows, read=${provider.rowsRead}", provider.rowsRead < 20)
        }

    @Test
    fun stageUriToCacheCopiesPayloadToCacheDirectoryAndHandlesMissingUri(): Unit =
        runBlocking {
            val payload = "hello-mediastore-bytes".toByteArray()
            val uri = provider.registerBlob(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id = 77L, bytes = payload)
            shadowOf(context.contentResolver).registerInputStream(uri, ByteArrayInputStream(payload))

            val staged = MediaStoreMediaScanner.stageUriToCache(context, uri, "report.pdf")
            assertNotNull(staged)
            assertTrue(staged!!.exists())
            assertEquals(
                StorageManager.getCacheSubdirectory(context, StagedUploadCachePruner.SUBDIR_NAME).absolutePath,
                staged.parentFile?.absolutePath,
            )
            assertTrue(staged.name.endsWith(".pdf"))
            assertArrayEquals(payload, staged.readBytes())

            val missingUri = ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, 999L)
            assertNull(MediaStoreMediaScanner.stageUriToCache(context, missingUri, "missing.pdf"))
        }

    private class FakeMediaProvider(private val blobDir: File) : ContentProvider() {
        private val rowsByCollection = LinkedHashMap<Uri, MutableList<Array<Any?>>>()
        private val blobsByUri = HashMap<Uri, File>()
        var returnNullCursor = false
        var throwSecurityException = false
        var rowsRead = 0
        var onRowRead: ((Int) -> Unit)? = null

        fun addRow(
            collection: Uri,
            id: Long,
            name: String,
            modifiedSec: Long,
            size: Long,
            pending: Int = 0,
        ) {
            rowsByCollection.getOrPut(collection) { mutableListOf() }.add(
                arrayOf(id, name, modifiedSec, modifiedSec, size, pending),
            )
        }

        fun registerBlob(
            collection: Uri,
            id: Long,
            bytes: ByteArray,
        ): Uri {
            val uri = ContentUris.withAppendedId(collection, id)
            val file = File(blobDir, "blob_$id.bin").apply { writeBytes(bytes) }
            blobsByUri[uri] = file
            return uri
        }

        override fun onCreate(): Boolean = true

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?,
        ): Cursor? {
            if (throwSecurityException) throw SecurityException("denied")
            if (returnNullCursor) return null
            val columns =
                arrayOf(
                    MediaStore.MediaColumns._ID,
                    MediaStore.MediaColumns.DISPLAY_NAME,
                    MediaStore.MediaColumns.DATE_MODIFIED,
                    MediaStore.MediaColumns.DATE_ADDED,
                    MediaStore.MediaColumns.SIZE,
                    MediaStore.MediaColumns.IS_PENDING,
                )
            val rows = rowsByCollection[uri].orEmpty()
            val matrix = MatrixCursor(columns)
            rows.forEach { matrix.addRow(it) }
            return object : CursorWrapper(matrix) {
                override fun moveToNext(): Boolean {
                    val moved = super.moveToNext()
                    if (moved) {
                        rowsRead++
                        onRowRead?.invoke(rowsRead)
                    }
                    return moved
                }
            }
        }

        override fun openFile(
            uri: Uri,
            mode: String,
        ): ParcelFileDescriptor {
            val file = blobsByUri[uri] ?: throw java.io.FileNotFoundException("No blob for $uri")
            return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        }

        override fun getType(uri: Uri): String? = null

        override fun insert(
            uri: Uri,
            values: ContentValues?,
        ): Uri? = null

        override fun delete(
            uri: Uri,
            selection: String?,
            selectionArgs: Array<out String>?,
        ): Int = 0

        override fun update(
            uri: Uri,
            values: ContentValues?,
            selection: String?,
            selectionArgs: Array<out String>?,
        ): Int = 0
    }
}
