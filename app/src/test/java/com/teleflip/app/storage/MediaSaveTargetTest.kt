// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MediaSaveTargetTest {
    @Test
    fun kindForMapsEveryMediaTypeName() {
        assertEquals(SaveKind.PHOTO, MediaSaveTarget.kindFor("PHOTO"))
        assertEquals(SaveKind.STICKER, MediaSaveTarget.kindFor("STICKER"))
        assertEquals(SaveKind.ANIMATION, MediaSaveTarget.kindFor("ANIMATION"))
        assertEquals(SaveKind.VOICE, MediaSaveTarget.kindFor("VOICE"))
        assertEquals(SaveKind.AUDIO, MediaSaveTarget.kindFor("AUDIO"))
        assertEquals(SaveKind.VIDEO, MediaSaveTarget.kindFor("VIDEO"))
    }

    @Test
    fun kindForUnknownNamesLandInOther() {
        assertEquals(SaveKind.OTHER, MediaSaveTarget.kindFor("NONE"))
        assertEquals(SaveKind.OTHER, MediaSaveTarget.kindFor("LOCATION"))
        assertEquals(SaveKind.OTHER, MediaSaveTarget.kindFor("DOCUMENT"))
        assertEquals(SaveKind.OTHER, MediaSaveTarget.kindFor("POLL"))
        assertEquals(SaveKind.OTHER, MediaSaveTarget.kindFor("CONTACT"))
        assertEquals(SaveKind.OTHER, MediaSaveTarget.kindFor("BOGUS"))
    }

    @Test
    fun forMediaBelowApi29IsNullForEveryKind() {
        for (kind in SaveKind.entries) {
            assertNull("SDK 28 must keep the legacy File path for $kind", MediaSaveTarget.forMedia(kind, "jpg", 28))
        }
    }

    @Test
    fun forMediaPhotoGoesToPictures() {
        val target = MediaSaveTarget.forMedia(SaveKind.PHOTO, "jpg", 29)!!
        assertEquals(MediaSaveTarget.COLLECTION_IMAGES, target.collectionUri)
        assertEquals("Pictures/TeleFlip", target.relativePath)
        assertEquals("image/jpeg", target.mimeType)
    }

    @Test
    fun forMediaStickerAndAnimationShareTheImagesCollection() {
        val sticker = MediaSaveTarget.forMedia(SaveKind.STICKER, "webp", 29)!!
        assertEquals(MediaSaveTarget.COLLECTION_IMAGES, sticker.collectionUri)
        assertEquals("Pictures/TeleFlip", sticker.relativePath)
        assertEquals("image/webp", sticker.mimeType)

        val animation = MediaSaveTarget.forMedia(SaveKind.ANIMATION, "gif", 29)!!
        assertEquals(MediaSaveTarget.COLLECTION_IMAGES, animation.collectionUri)
        assertEquals("image/gif", animation.mimeType)
    }

    @Test
    fun forMediaVoiceAndAudioGoToMusic() {
        val voice = MediaSaveTarget.forMedia(SaveKind.VOICE, "m4a", 29)!!
        assertEquals(MediaSaveTarget.COLLECTION_AUDIO, voice.collectionUri)
        assertEquals("Music/TeleFlip", voice.relativePath)
        assertEquals("audio/mp4", voice.mimeType)

        val audio = MediaSaveTarget.forMedia(SaveKind.AUDIO, "mp3", 34)!!
        assertEquals(MediaSaveTarget.COLLECTION_AUDIO, audio.collectionUri)
        assertEquals("audio/mpeg", audio.mimeType)
    }

    @Test
    fun forMediaVideoGoesToMovies() {
        val target = MediaSaveTarget.forMedia(SaveKind.VIDEO, "mp4", 29)!!
        assertEquals(MediaSaveTarget.COLLECTION_VIDEO, target.collectionUri)
        assertEquals("Movies/TeleFlip", target.relativePath)
        assertEquals("video/mp4", target.mimeType)
    }

    @Test
    fun forMediaOtherGoesToDownloadsWithKindDefaultMime() {
        val document = MediaSaveTarget.forMedia(SaveKind.OTHER, "pdf", 29)!!
        assertEquals(MediaSaveTarget.COLLECTION_DOWNLOADS, document.collectionUri)
        assertEquals("Download/TeleFlip", document.relativePath)
        assertEquals("application/pdf", document.mimeType)

        val unknown = MediaSaveTarget.forMedia(SaveKind.OTHER, "bin", 29)!!
        assertEquals("application/octet-stream", unknown.mimeType)
    }

    @Test
    fun forChatExportGoesToDownloadsExportsFolder() {
        val json = MediaSaveTarget.forChatExport("json", 29)!!
        assertEquals(MediaSaveTarget.COLLECTION_DOWNLOADS, json.collectionUri)
        assertEquals("Download/TeleFlip_Exports", json.relativePath)
        assertEquals("application/json", json.mimeType)

        val html = MediaSaveTarget.forChatExport("html", 29)!!
        assertEquals("Download/TeleFlip_Exports", html.relativePath)
        assertEquals("text/html", html.mimeType)

        assertNull(MediaSaveTarget.forChatExport("json", 28))
    }

    @Test
    fun forTextNoteGoesToDownloadsRoot() {
        val target = MediaSaveTarget.forTextNote(29)!!
        assertEquals(MediaSaveTarget.COLLECTION_DOWNLOADS, target.collectionUri)
        assertEquals("Download", target.relativePath)
        assertEquals("text/plain", target.mimeType)

        assertNull(MediaSaveTarget.forTextNote(28))
    }

    @Test
    fun mimeTypeForIsCaseInsensitiveAndFallsBackToDefault() {
        assertEquals("image/jpeg", MediaSaveTarget.mimeTypeFor("JPG", "application/octet-stream"))
        assertEquals("image/png", MediaSaveTarget.mimeTypeFor("png", "application/octet-stream"))
        assertEquals("application/octet-stream", MediaSaveTarget.mimeTypeFor("", "application/octet-stream"))
        assertEquals("video/mp4", MediaSaveTarget.mimeTypeFor("mp4", "image/jpeg"))
    }
}
