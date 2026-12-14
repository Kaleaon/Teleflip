package com.teleflip.app.storage

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.eq
import org.mockito.ArgumentMatchers.isNull
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class MediaStoreSaverTest {
    @Test
    fun testWriteStream_streamsUtf8AndClearsPendingOnSuccess() {
        val context = mock(Context::class.java)
        val resolver = mock(ContentResolver::class.java)
        val expectedUri = Uri.parse("content://media/external/file/42")
        val target = MediaSaveTarget.forChatExport("json", 29)!!
        val capturedBytes = ByteArrayOutputStream()

        `when`(context.contentResolver).thenReturn(resolver)
        `when`(resolver.insert(eq(Uri.parse(target.collectionUri)), any(ContentValues::class.java))).thenReturn(expectedUri)
        `when`(resolver.openOutputStream(expectedUri)).thenReturn(capturedBytes)

        val result =
            MediaStoreSaver.writeStream(context, "export.json", target) { writer ->
                writer.write("{\"part\":1,")
                writer.write("\"emoji\":\"📎\"}")
            }

        assertEquals(expectedUri, result)
        assertEquals("{\"part\":1,\"emoji\":\"📎\"}", capturedBytes.toString("UTF-8"))

        val insertCaptor = ArgumentCaptor.forClass(ContentValues::class.java)
        verify(resolver).insert(eq(Uri.parse(target.collectionUri)), insertCaptor.capture())
        assertEquals(1, insertCaptor.value.getAsInteger(MediaStore.MediaColumns.IS_PENDING))
        assertEquals("export.json", insertCaptor.value.getAsString(MediaStore.MediaColumns.DISPLAY_NAME))

        val updateCaptor = ArgumentCaptor.forClass(ContentValues::class.java)
        verify(resolver).update(eq(expectedUri), updateCaptor.capture(), isNull(), isNull())
        assertEquals(0, updateCaptor.value.getAsInteger(MediaStore.MediaColumns.IS_PENDING))
        verify(resolver, never()).delete(eq(expectedUri), isNull(), isNull())
    }

    @Test
    fun testWriteStream_deletesPendingEntryWhenWriterThrows() {
        val context = mock(Context::class.java)
        val resolver = mock(ContentResolver::class.java)
        val pendingUri = Uri.parse("content://media/external/file/99")
        val target = MediaSaveTarget.forChatExport("html", 29)!!
        val capturedBytes = ByteArrayOutputStream()

        `when`(context.contentResolver).thenReturn(resolver)
        `when`(resolver.insert(eq(Uri.parse(target.collectionUri)), any(ContentValues::class.java))).thenReturn(pendingUri)
        `when`(resolver.openOutputStream(pendingUri)).thenReturn(capturedBytes)

        val result =
            MediaStoreSaver.writeStream(context, "broken.html", target) { writer ->
                writer.write("<html>partial")
                throw IOException("Disk full")
            }

        assertNull(result)
        assertTrue(capturedBytes.size() >= 0)
        verify(resolver).delete(eq(pendingUri), isNull(), isNull())
        verify(resolver, never()).update(eq(pendingUri), any(ContentValues::class.java), isNull(), isNull())
    }
}
