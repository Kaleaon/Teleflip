// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.media

import com.teleflip.app.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ImageBrowserHelperTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun entry(
        name: String,
        dateAdded: Long,
    ) = ImageBrowserHelper.ImageEntry(name, "/sdcard/$name", dateAdded, 1024)

    private fun writeFile(
        dir: File,
        name: String,
    ): File {
        val file = File(dir, name)
        file.writeText("x")
        return file
    }

    @Test
    fun testIsImageFileAcceptsKnownExtensions() {
        assertTrue(ImageBrowserHelper.isImageFile("photo.jpg"))
        assertTrue(ImageBrowserHelper.isImageFile("photo.jpeg"))
        assertTrue(ImageBrowserHelper.isImageFile("photo.png"))
        assertTrue(ImageBrowserHelper.isImageFile("anim.gif"))
        assertTrue(ImageBrowserHelper.isImageFile("shot.webp"))
        assertTrue(ImageBrowserHelper.isImageFile("scan.bmp"))
    }

    @Test
    fun testIsImageFileIsCaseInsensitive() {
        assertTrue(ImageBrowserHelper.isImageFile("PHOTO.JPG"))
        assertTrue(ImageBrowserHelper.isImageFile("Anim.GIF"))
    }

    @Test
    fun testIsImageFileRejectsNonImages() {
        assertFalse(ImageBrowserHelper.isImageFile("clip.mp4"))
        assertFalse(ImageBrowserHelper.isImageFile("note.txt"))
        assertFalse(ImageBrowserHelper.isImageFile("photo"))
        assertFalse(ImageBrowserHelper.isImageFile("archive.tar.gz"))
    }

    @Test
    fun testSortImagesNewestFirst() {
        val entries = listOf(entry("a.jpg", 3), entry("b.jpg", 1), entry("c.jpg", 2))
        val sorted = ImageBrowserHelper.sortImages(entries, newestFirst = true)
        assertEquals(listOf("a.jpg", "c.jpg", "b.jpg"), sorted.map { it.name })
    }

    @Test
    fun testSortImagesOldestFirst() {
        val entries = listOf(entry("a.jpg", 3), entry("b.jpg", 1), entry("c.jpg", 2))
        val sorted = ImageBrowserHelper.sortImages(entries, newestFirst = false)
        assertEquals(listOf("b.jpg", "c.jpg", "a.jpg"), sorted.map { it.name })
    }

    @Test
    fun testSortImagesKeepsEqualDatesInOrder() {
        val entries = listOf(entry("a.jpg", 5), entry("b.jpg", 5), entry("c.jpg", 5))
        val sorted = ImageBrowserHelper.sortImages(entries, newestFirst = true)
        assertEquals(listOf("a.jpg", "b.jpg", "c.jpg"), sorted.map { it.name })
    }

    @Test
    fun testPageReturnsFirstPage() {
        val entries = (1..5).map { entry("p$it.jpg", it.toLong()) }
        val page = ImageBrowserHelper.page(entries, 0, 2)
        assertEquals(listOf("p1.jpg", "p2.jpg"), page.map { it.name })
    }

    @Test
    fun testPageReturnsShortLastPage() {
        val entries = (1..5).map { entry("p$it.jpg", it.toLong()) }
        val page = ImageBrowserHelper.page(entries, 4, 2)
        assertEquals(listOf("p5.jpg"), page.map { it.name })
    }

    @Test
    fun testPagePastTheEndIsEmpty() {
        val entries = (1..3).map { entry("p$it.jpg", it.toLong()) }
        assertTrue(ImageBrowserHelper.page(entries, 3, 2).isEmpty())
        assertTrue(ImageBrowserHelper.page(entries, 9, 2).isEmpty())
    }

    @Test
    fun testPageRejectsBadOffsetOrLimit() {
        val entries = (1..3).map { entry("p$it.jpg", it.toLong()) }
        assertTrue(ImageBrowserHelper.page(entries, -1, 2).isEmpty())
        assertTrue(ImageBrowserHelper.page(entries, 0, 0).isEmpty())
        assertTrue(ImageBrowserHelper.page(entries, 0, -2).isEmpty())
    }

    @Test
    fun testPageSizeConstantIsFifty() {
        assertEquals(50, ImageBrowserHelper.PAGE_SIZE)
    }

    @Test
    fun testStepIndexMovesWithinTheList() {
        assertEquals(1, ImageBrowserHelper.stepIndex(0, 5, 1))
        assertEquals(3, ImageBrowserHelper.stepIndex(4, 5, -1))
    }

    @Test
    fun testStepIndexStaysPutAtTheEnds() {
        assertEquals(0, ImageBrowserHelper.stepIndex(0, 5, -1))
        assertEquals(4, ImageBrowserHelper.stepIndex(4, 5, 1))
    }

    @Test
    fun testStepIndexClampsStalePositions() {
        assertEquals(4, ImageBrowserHelper.stepIndex(9, 5, 0))
        assertEquals(0, ImageBrowserHelper.stepIndex(-1, 5, -1))
        assertEquals(0, ImageBrowserHelper.stepIndex(-1, 5, 1))
    }

    @Test
    fun testStepIndexEmptyListIsMinusOne() {
        assertEquals(-1, ImageBrowserHelper.stepIndex(0, 0, 1))
        assertEquals(-1, ImageBrowserHelper.stepIndex(0, -3, 1))
    }

    @Test
    fun testScanImageFilesFindsImagesRecursively() {
        val root = tempFolder.newFolder("DCIM")
        writeFile(root, "a.jpg")
        val nested = File(root, "Camera").apply { mkdir() }
        writeFile(nested, "b.png")
        writeFile(root, "c.gif")
        val found = ImageBrowserHelper.scanImageFiles(listOf(root))
        assertEquals(listOf("a.jpg", "b.png", "c.gif"), found.map { it.name }.sorted())
        assertTrue(found.all { it.path.startsWith(root.absolutePath) })
        assertTrue(found.all { it.sizeBytes == 1L })
    }

    @Test
    fun testScanImageFilesSkipsNonImagesHiddenDirsAndAndroidTree() {
        val root = tempFolder.newFolder("sdcard")
        writeFile(root, "photo.jpg")
        writeFile(root, "clip.mp4")
        writeFile(root, "note.txt")
        val hidden = File(root, ".thumbs").apply { mkdir() }
        writeFile(hidden, "hidden.jpg")
        val android = File(root, "Android").apply { mkdir() }
        writeFile(android, "cache.jpg")
        val found = ImageBrowserHelper.scanImageFiles(listOf(root))
        assertEquals(listOf("photo.jpg"), found.map { it.name })
    }

    @Test
    fun testScanImageFilesDedupesOverlappingRoots() {
        val root = tempFolder.newFolder("Download")
        writeFile(root, "a.jpg")
        val found = ImageBrowserHelper.scanImageFiles(listOf(root, root))
        assertEquals(listOf("a.jpg"), found.map { it.name })
    }

    @Test
    fun testScanImageFilesRespectsMaxEntries() {
        val root = tempFolder.newFolder("Pictures")
        for (i in 1..5) writeFile(root, "p$i.jpg")
        val found = ImageBrowserHelper.scanImageFiles(listOf(root), maxEntries = 2)
        assertEquals(2, found.size)
    }

    @Test
    fun testScanImageFilesIgnoresMissingRoots() {
        val missing = File(tempFolder.root, "no-such-dir")
        assertTrue(ImageBrowserHelper.scanImageFiles(listOf(missing)).isEmpty())
    }

    @Test
    fun testMediaTypeForFileGifIsAnimation() {
        assertEquals(MediaType.ANIMATION, ImageBrowserHelper.mediaTypeForFile("anim.gif"))
        assertEquals(MediaType.ANIMATION, ImageBrowserHelper.mediaTypeForFile("Anim.GIF"))
    }

    @Test
    fun testMediaTypeForFilePhotoIsPhoto() {
        assertEquals(MediaType.PHOTO, ImageBrowserHelper.mediaTypeForFile("photo.jpg"))
        assertEquals(MediaType.PHOTO, ImageBrowserHelper.mediaTypeForFile("shot.png"))
    }

    @Test
    fun testFormatMetaHasDateAndSize() {
        val meta = ImageBrowserHelper.formatMeta(1765000000000L, 1536)
        assertTrue("meta must read like '12 Nov · 1.5 KB': $meta", meta.matches(Regex("\\d{1,2} [A-Z][a-z]{2} · 1\\.5 KB")))
    }

    @Test
    fun testMergeAndDeduplicateRemovesDuplicateUrisPathsAndCrossSourceMatches() {
        val mediaStore =
            listOf(
                ImageBrowserHelper.ImageEntry("photo.jpg", "content://media/1", 10_000L, 2048L, "content://media/1"),
                ImageBrowserHelper.ImageEntry("photo.jpg", "content://media/1", 10_000L, 2048L, "content://media/1"),
                ImageBrowserHelper.ImageEntry("unique_ms.png", "content://media/2", 20_000L, 4096L, "content://media/2"),
            )
        val sdCard =
            listOf(
                // Same image as content://media/1 with 500ms timestamp rounding difference
                ImageBrowserHelper.ImageEntry("PHOTO.JPG", "/storage/sd/DCIM/photo.jpg", 10_500L, 2048L),
                ImageBrowserHelper.ImageEntry("sd_only.jpg", "/storage/sd/DCIM/sd_only.jpg", 30_000L, 1024L),
                ImageBrowserHelper.ImageEntry("sd_only.jpg", "/storage/sd/DCIM/sd_only.jpg", 30_000L, 1024L),
            )
        val merged = ImageBrowserHelper.mergeAndDeduplicate(mediaStore, sdCard)
        assertEquals(listOf("photo.jpg", "unique_ms.png", "sd_only.jpg"), merged.map { it.name })
    }

    @Test
    fun testMergeAndDeduplicateEnforcesMaxEntries() {
        val primary = (1..5).map { ImageBrowserHelper.ImageEntry("p$it.jpg", "content://media/$it", it * 1000L, 100L + it, "content://media/$it") }
        val secondary = (6..10).map { ImageBrowserHelper.ImageEntry("p$it.jpg", "/sd/p$it.jpg", it * 1000L, 100L + it) }
        val merged = ImageBrowserHelper.mergeAndDeduplicate(primary, secondary, maxEntries = 4)
        assertEquals(4, merged.size)
    }
}
