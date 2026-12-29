// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.storage

import android.content.ContentResolver
import android.database.AbstractCursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.DocumentsContract
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayOutputStream
import java.io.FileNotFoundException

@RunWith(RobolectricTestRunner::class)
class SdPublicDownloadsSafLookupTest {
    private class LargeDirectoryCursor(
        private val totalRows: Int,
        private val matchingEntries: Map<Int, Triple<String, String, Long>>,
    ) : AbstractCursor() {
        override fun getCount(): Int = totalRows

        override fun getColumnNames(): Array<String> = arrayOf("document_id", "_display_name", "_size")

        override fun getString(column: Int): String {
            val match = matchingEntries[position]
            if (match != null) {
                return if (column == 0) match.first else match.second
            }
            return if (column == 0) "ABCD-1234:Download/other_$position.jpg" else "other_$position.jpg"
        }

        override fun getLong(column: Int): Long = matchingEntries[position]?.third ?: 1024L

        override fun getShort(column: Int): Short = 0

        override fun getInt(column: Int): Int = 0

        override fun getFloat(column: Int): Float = 0f

        override fun getDouble(column: Int): Double = 0.0

        override fun isNull(column: Int): Boolean = false
    }

    @Test
    fun streamingCursorScanRetainsAtMost100CandidatesAcross20000Rows() {
        val tree = Uri.parse("content://com.android.externalstorage.documents/tree/ABCD-1234%3ADownload")
        val treeId = DocumentsContract.getTreeDocumentId(tree)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, treeId)
        val resolver = mock(ContentResolver::class.java)
        val cursor =
            LargeDirectoryCursor(
                totalRows = 20_000,
                matchingEntries =
                    mapOf(
                        500 to Triple("ABCD-1234:Download/photo.jpg", "photo.jpg", 3L),
                        19_500 to Triple("ABCD-1234:Download/photo (1).jpg", "photo (1).jpg", 3L),
                    ),
            )
        `when`(resolver.query(eq(childrenUri), any(), any(), any(), any())).thenReturn(cursor)

        val candidates = buildCandidateNames("photo.jpg")
        assertEquals(SdPublicDownloads.MAX_CANDIDATE_ATTEMPTS, candidates.size)

        val matched = findCandidateDocumentsInTree(resolver, tree, treeId, candidates)
        assertTrue("Retained map must stay bounded to <= 100 entries", matched.size <= SdPublicDownloads.MAX_CANDIDATE_ATTEMPTS)
        assertEquals(2, matched.size)
        assertEquals(3L, matched["photo.jpg"]?.second)
        assertEquals(3L, matched["photo (1).jpg"]?.second)
    }

    @Test
    fun directProbeDeduplicatesWithoutScanning20000Children() {
        val tree = Uri.parse("content://com.android.externalstorage.documents/tree/ABCD-1234%3ADownload")
        val treeId = DocumentsContract.getTreeDocumentId(tree)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, treeId)
        val candidate0Uri = DocumentsContract.buildDocumentUriUsingTree(tree, "$treeId/photo.jpg")
        val candidate1Uri = DocumentsContract.buildDocumentUriUsingTree(tree, "$treeId/photo (1).jpg")

        val resolver = mock(ContentResolver::class.java)
        val existing0Cursor =
            MatrixCursor(arrayOf("_display_name", "_size")).apply {
                addRow(arrayOf<Any>("photo.jpg", 3L))
            }
        val existing1Cursor =
            MatrixCursor(arrayOf("_display_name", "_size")).apply {
                addRow(arrayOf<Any>("photo (1).jpg", 3L))
            }
        `when`(resolver.query(eq(candidate0Uri), any(), any(), any(), any())).thenReturn(existing0Cursor)
        `when`(resolver.query(eq(candidate1Uri), any(), any(), any(), any())).thenReturn(existing1Cursor)
        `when`(resolver.openInputStream(candidate0Uri)).thenAnswer { "abc".byteInputStream() }
        `when`(resolver.openInputStream(candidate1Uri)).thenAnswer { "xyz".byteInputStream() }

        val saved =
            SdPublicDownloads.saveThroughTree(
                resolver = resolver,
                tree = tree,
                displayName = "photo.jpg",
                mimeType = "image/jpeg",
                bytes = 3L,
            ) { "xyz".byteInputStream() }

        assertEquals("photo (1).jpg", saved.displayName)
        verify(resolver, never()).query(eq(childrenUri), any(), any(), any(), any())
    }

    @Test
    fun directProbeNotFoundFallsThroughToWriteWithoutScanningChildren() {
        val tree = Uri.parse("content://com.android.externalstorage.documents/tree/ABCD-1234%3ADownload")
        val treeId = DocumentsContract.getTreeDocumentId(tree)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, treeId)
        val candidate0Uri = DocumentsContract.buildDocumentUriUsingTree(tree, "$treeId/new.txt")

        val resolver = mock(ContentResolver::class.java)
        `when`(resolver.query(eq(candidate0Uri), any(), any(), any(), any())).thenAnswer { throw FileNotFoundException("missing") }
        `when`(resolver.openOutputStream(any(), eq("w"))).thenReturn(ByteArrayOutputStream())

        // Without a real DocumentsProvider for createDocument, the call reaches createDocument
        // and throws IOException(GRANT_HELP) without ever scanning childrenUri.
        val result =
            runCatching {
                SdPublicDownloads.saveThroughTree(
                    resolver = resolver,
                    tree = tree,
                    displayName = "new.txt",
                    mimeType = "text/plain",
                    bytes = 4L,
                ) { "data".byteInputStream() }
            }
        assertTrue(result.isFailure)
        verify(resolver, never()).query(eq(childrenUri), any(), any(), any(), any())
    }
}
