package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentMediaPolicyTest {
    @Test
    fun mimeTypeWins() {
        assertEquals(
            DocumentMediaPolicy.Kind.VIDEO,
            DocumentMediaPolicy.classify("video/webm", "clip.bin"),
        )
        assertEquals(
            DocumentMediaPolicy.Kind.VIDEO,
            DocumentMediaPolicy.classify("video/mp4", null),
        )
        assertEquals(
            DocumentMediaPolicy.Kind.GIF,
            DocumentMediaPolicy.classify("image/gif", "anim.mp4"),
        )
        assertEquals(
            DocumentMediaPolicy.Kind.IMAGE,
            DocumentMediaPolicy.classify("image/png", null),
        )
    }

    @Test
    fun extensionFallback() {
        assertEquals(
            DocumentMediaPolicy.Kind.VIDEO,
            DocumentMediaPolicy.classify("", "movie.WEBM"),
        )
        assertEquals(
            DocumentMediaPolicy.Kind.VIDEO,
            DocumentMediaPolicy.classify(
                "application/octet-stream",
                "/data/files/clip.mkv",
            ),
        )
        assertEquals(
            DocumentMediaPolicy.Kind.GIF,
            DocumentMediaPolicy.classify("", "dance.gif"),
        )
        assertEquals(
            DocumentMediaPolicy.Kind.IMAGE,
            DocumentMediaPolicy.classify("", "photo.jpeg"),
        )
    }

    @Test
    fun otherDocumentsStayExternal() {
        assertEquals(
            DocumentMediaPolicy.Kind.OTHER,
            DocumentMediaPolicy.classify("application/pdf", "doc.pdf"),
        )
        assertEquals(
            DocumentMediaPolicy.Kind.OTHER,
            DocumentMediaPolicy.classify("", null),
        )
        assertEquals(
            DocumentMediaPolicy.Kind.OTHER,
            DocumentMediaPolicy.classify("", "noextension"),
        )
        assertFalse(DocumentMediaPolicy.opensInApp(DocumentMediaPolicy.Kind.OTHER))
        assertTrue(DocumentMediaPolicy.opensInApp(DocumentMediaPolicy.Kind.VIDEO))
    }

    @Test
    fun apkDocumentsRouteToInstaller() {
        // TDLib often reports APKs as octet-stream; the .apk
        // extension is what identifies them (Joe, Dec 18 2026).
        assertEquals(
            DocumentMediaPolicy.Kind.APK,
            DocumentMediaPolicy.classify(
                "application/octet-stream",
                "/data/files/TeleFlip-1.2.2.apk",
            ),
        )
        assertEquals(
            DocumentMediaPolicy.Kind.APK,
            DocumentMediaPolicy.classify(
                DocumentMediaPolicy.APK_MIME_TYPE,
                "download.bin",
            ),
        )
        assertEquals(
            DocumentMediaPolicy.Kind.APK,
            DocumentMediaPolicy.classify("", "FlipPipe.APK"),
        )
        assertFalse(DocumentMediaPolicy.opensInApp(DocumentMediaPolicy.Kind.APK))
        assertEquals("Install", DocumentMediaPolicy.centerLabel(DocumentMediaPolicy.Kind.APK))
    }

    @Test
    fun labelsNameTheAction() {
        assertEquals("Play", DocumentMediaPolicy.centerLabel(DocumentMediaPolicy.Kind.VIDEO))
        assertEquals("Play", DocumentMediaPolicy.centerLabel(DocumentMediaPolicy.Kind.GIF))
        assertEquals("View", DocumentMediaPolicy.centerLabel(DocumentMediaPolicy.Kind.IMAGE))
        assertEquals("Open", DocumentMediaPolicy.centerLabel(DocumentMediaPolicy.Kind.OTHER))
        assertTrue(DocumentMediaPolicy.loops(DocumentMediaPolicy.Kind.GIF))
        assertFalse(DocumentMediaPolicy.loops(DocumentMediaPolicy.Kind.VIDEO))
    }
}
