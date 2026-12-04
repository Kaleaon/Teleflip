// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.share

import com.teleflip.app.share.ShareIntentParser.ParsedShare
import com.teleflip.app.share.ShareIntentParser.ShareFileKind
import com.teleflip.app.share.ShareIntentParser.ShareIntentInput
import org.junit.Assert.assertEquals
import org.junit.Test

class ShareIntentParserTest {
    @Test
    fun testTextShareExtractsExtraText() {
        assertEquals(
            ParsedShare.TextShare("hello", false),
            ShareIntentParser.parse(
                ShareIntentInput(
                    action = ShareIntentParser.ACTION_SEND,
                    type = "text/plain",
                    text = "hello",
                ),
            ),
        )
    }

    @Test
    fun testSubjectFallbackWhenTextNull() {
        assertEquals(
            ParsedShare.TextShare("https://example.com", false),
            ShareIntentParser.parse(
                ShareIntentInput(
                    action = ShareIntentParser.ACTION_SEND,
                    type = "text/plain",
                    subject = "https://example.com",
                ),
            ),
        )
    }

    @Test
    fun testSubjectFallbackWhenTextBlank() {
        assertEquals(
            ParsedShare.TextShare("subject wins", false),
            ShareIntentParser.parse(
                ShareIntentInput(
                    action = ShareIntentParser.ACTION_SEND,
                    type = "text/plain",
                    text = "   ",
                    subject = "subject wins",
                ),
            ),
        )
    }

    @Test
    fun testBlankTextAndSubjectIsNothing() {
        assertEquals(
            ParsedShare.NothingToShare(ShareIntentParser.NOTHING_TO_SHARE),
            ShareIntentParser.parse(
                ShareIntentInput(
                    action = ShareIntentParser.ACTION_SEND,
                    type = "text/plain",
                    text = "  ",
                    subject = "",
                ),
            ),
        )
    }

    @Test
    fun testLongTextTruncatedAt4096() {
        val parsed =
            ShareIntentParser.parse(
                ShareIntentInput(
                    action = ShareIntentParser.ACTION_SEND,
                    type = "text/plain",
                    text = "x".repeat(5000),
                ),
            )
        assertEquals(
            ParsedShare.TextShare("x".repeat(ShareIntentParser.MAX_SHARE_TEXT_CHARS), true),
            parsed,
        )
    }

    @Test
    fun testExactly4096NotTrimmed() {
        assertEquals(
            ParsedShare.TextShare("x".repeat(ShareIntentParser.MAX_SHARE_TEXT_CHARS), false),
            ShareIntentParser.parse(
                ShareIntentInput(
                    action = ShareIntentParser.ACTION_SEND,
                    type = "text/plain",
                    text = "x".repeat(ShareIntentParser.MAX_SHARE_TEXT_CHARS),
                ),
            ),
        )
    }

    @Test
    fun testSingleImageUriWithCaption() {
        assertEquals(
            ParsedShare.SingleFileShare(
                "content://com.example/photo.jpg",
                "image/jpeg",
                ShareFileKind.Image,
                "look at this",
            ),
            ShareIntentParser.parse(
                ShareIntentInput(
                    action = ShareIntentParser.ACTION_SEND,
                    type = "image/jpeg",
                    text = "look at this",
                    streamUri = "content://com.example/photo.jpg",
                ),
            ),
        )
    }

    @Test
    fun testMissingMimeTypeIsDocument() {
        assertEquals(
            ParsedShare.SingleFileShare(
                "content://com.example/file.bin",
                "application/octet-stream",
                ShareFileKind.Document,
                "",
            ),
            ShareIntentParser.parse(
                ShareIntentInput(
                    action = ShareIntentParser.ACTION_SEND,
                    streamUri = "content://com.example/file.bin",
                ),
            ),
        )
    }

    @Test
    fun testSingleVideoKind() {
        assertEquals(
            ParsedShare.SingleFileShare(
                "content://com.example/clip.mp4",
                "video/mp4",
                ShareFileKind.Video,
                "",
            ),
            ShareIntentParser.parse(
                ShareIntentInput(
                    action = ShareIntentParser.ACTION_SEND,
                    type = "video/mp4",
                    streamUri = "content://com.example/clip.mp4",
                ),
            ),
        )
    }

    @Test
    fun testMultipleImagesParsed() {
        assertEquals(
            ParsedShare.MultiFileShare(
                listOf("content://a/1.jpg", "content://a/2.jpg"),
                "image/*",
                ShareFileKind.Image,
                "album",
            ),
            ShareIntentParser.parse(
                ShareIntentInput(
                    action = ShareIntentParser.ACTION_SEND_MULTIPLE,
                    type = "image/*",
                    text = "album",
                    streamUris = listOf("content://a/1.jpg", "content://a/2.jpg"),
                    streamMimeTypes = listOf("image/jpeg", "image/png"),
                ),
            ),
        )
    }

    @Test
    fun testMultipleVideosParsed() {
        assertEquals(
            ParsedShare.MultiFileShare(
                listOf("content://a/1.mp4", "content://a/2.mp4"),
                "video/*",
                ShareFileKind.Video,
                "",
            ),
            ShareIntentParser.parse(
                ShareIntentInput(
                    action = ShareIntentParser.ACTION_SEND_MULTIPLE,
                    type = "video/*",
                    streamUris = listOf("content://a/1.mp4", "content://a/2.mp4"),
                ),
            ),
        )
    }

    @Test
    fun testMixedTypesRejected() {
        assertEquals(
            ParsedShare.NothingToShare(ShareIntentParser.MIXED_TYPES_MESSAGE),
            ShareIntentParser.parse(
                ShareIntentInput(
                    action = ShareIntentParser.ACTION_SEND_MULTIPLE,
                    type = "image/*",
                    streamUris = listOf("content://a/1.jpg", "content://a/2.pdf"),
                    streamMimeTypes = listOf("image/jpeg", "application/pdf"),
                ),
            ),
        )
    }

    @Test
    fun testMultipleDocumentsRejected() {
        assertEquals(
            ParsedShare.NothingToShare(ShareIntentParser.MIXED_TYPES_MESSAGE),
            ShareIntentParser.parse(
                ShareIntentInput(
                    action = ShareIntentParser.ACTION_SEND_MULTIPLE,
                    type = "application/pdf",
                    streamUris = listOf("content://a/1.pdf", "content://a/2.pdf"),
                    streamMimeTypes = listOf("application/pdf", "application/pdf"),
                ),
            ),
        )
    }

    @Test
    fun testNonShareActionGuard() {
        assertEquals(
            ParsedShare.NothingToShare(ShareIntentParser.NOT_A_SHARE),
            ShareIntentParser.parse(
                ShareIntentInput(
                    action = "android.intent.action.VIEW",
                    type = "text/plain",
                    text = "hello",
                ),
            ),
        )
        assertEquals(
            ParsedShare.NothingToShare(ShareIntentParser.NOT_A_SHARE),
            ShareIntentParser.parse(
                ShareIntentInput(
                    action = "android.intent.action.MAIN",
                    type = "text/plain",
                    text = "hello",
                ),
            ),
        )
    }

    @Test
    fun testNullStreamIsNothing() {
        assertEquals(
            ParsedShare.NothingToShare(ShareIntentParser.NOTHING_TO_SHARE),
            ShareIntentParser.parse(
                ShareIntentInput(
                    action = ShareIntentParser.ACTION_SEND,
                    type = "image/jpeg",
                    streamUri = null,
                ),
            ),
        )
    }
}
