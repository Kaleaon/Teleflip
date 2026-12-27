package com.teleflip.app.telegram

import android.content.Context
import android.content.SharedPreferences
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.resolveForTest
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

class TelegramPaidMediaTest {
    private lateinit var mockContext: Context
    private lateinit var mockPrefs: SharedPreferences
    private lateinit var mockEditor: SharedPreferences.Editor

    @Before
    fun setUp() {
        mockContext = mock(Context::class.java)
        mockPrefs = mock(SharedPreferences::class.java)
        mockEditor = mock(SharedPreferences.Editor::class.java)

        `when`(mockContext.getSharedPreferences(anyString(), anyInt())).thenReturn(mockPrefs)
        `when`(mockPrefs.edit()).thenReturn(mockEditor)
        `when`(mockEditor.putInt(anyString(), anyInt())).thenReturn(mockEditor)
        `when`(mockEditor.putString(anyString(), anyString())).thenReturn(mockEditor)
        `when`(mockEditor.putLong(anyString(), anyLong())).thenReturn(mockEditor)
    }

    @Test
    fun testPaidMediaModelCreationAndLockState() {
        val lockedMsg =
            MessageModel(
                id = 100L,
                chatId = 1000L,
                senderName = "Creator",
                text = "⭐ 5 Stars • 🔒 Locked • Exclusive Photo",
                time = "12:00",
                isOutbound = false,
                mediaType = MediaType.PAID_MEDIA,
                mediaCaption = "Exclusive Photo",
                starCount = 5L,
                isPaidMediaLocked = true,
            )

        assertEquals(MediaType.PAID_MEDIA, lockedMsg.mediaType)
        assertEquals(5L, lockedMsg.starCount)
        assertTrue(lockedMsg.isPaidMediaLocked)

        val unlockedMsg = lockedMsg.copy(isPaidMediaLocked = false)
        assertFalse(unlockedMsg.isPaidMediaLocked)
        assertEquals(5L, unlockedMsg.starCount)
    }

    @Test
    fun testTdApiMessagePaidMediaParsing() {
        val manager = TelegramManager(mockContext)

        val preview = TdApi.PaidMediaPreview(100, 100, 0, null)
        val paidContentLocked =
            TdApi.MessagePaidMedia(
                5L,
                arrayOf(preview),
                TdApi.FormattedText("Locked Photo", emptyArray()),
                false,
            )

        val msgLocked =
            TdApi.Message().apply {
                id = 200L
                chatId = 2000L
                date = 1700000000
                isOutgoing = false
                content = paidContentLocked
            }

        manager.handleMessagesListForTesting(arrayOf(msgLocked))
        val messages = manager.messages.value[2000L]
        assertTrue("Messages list for chat should not be empty", !messages.isNullOrEmpty())
        val model = messages!!.first()

        assertEquals(MediaType.PAID_MEDIA, model.mediaType)
        assertEquals(5L, model.starCount)
        assertTrue(model.isPaidMediaLocked)
        assertEquals("Locked Photo", model.mediaCaption)
    }

    @Test
    fun testTdApiUnlockedPaidMediaParsing() {
        val manager = TelegramManager(mockContext)

        val actualFile = java.io.File.createTempFile("paid-photo", ".jpg").apply { deleteOnExit() }
        val localFile =
            TdApi.LocalFile().apply {
                path = actualFile.absolutePath
                isDownloadingCompleted = true
            }
        val fileObj =
            TdApi.File().apply {
                id = 1
                local = localFile
            }
        val photo =
            TdApi.Photo().apply {
                sizes = arrayOf(TdApi.PhotoSize("m", fileObj, 100, 100, intArrayOf()))
            }
        val paidPhoto = TdApi.PaidMediaPhoto(photo, null)
        val paidContentUnlocked =
            TdApi.MessagePaidMedia(
                10L,
                arrayOf(paidPhoto),
                TdApi.FormattedText("Unlocked Photo", emptyArray()),
                false,
            )

        val msgUnlocked =
            TdApi.Message().apply {
                id = 201L
                chatId = 2000L
                date = 1700000000
                isOutgoing = false
                content = paidContentUnlocked
            }

        manager.handleMessagesListForTesting(arrayOf(msgUnlocked))
        val messages = manager.messages.value[2000L]
        assertTrue("Messages list for chat should not be empty", !messages.isNullOrEmpty())
        val model = messages!!.first()

        assertEquals(MediaType.PAID_MEDIA, model.mediaType)
        assertEquals(10L, model.starCount)
        assertFalse(model.isPaidMediaLocked)
        assertEquals("Unlocked Photo", model.mediaCaption)
        assertEquals(actualFile.absolutePath, model.mediaFilePath)
    }

    @Test
    fun testUnlockPaidMediaCallWhenClientNull() {
        val manager = TelegramManager(mockContext)

        var resultSuccess: Boolean? = null
        manager.unlockPaidMedia(100L, 200L) { success ->
            resultSuccess = success
        }

        // When tdClient is null/uninitialized, callback returns false safely
        assertEquals(false, resultSuccess)
    }

    @Test
    fun openingContentIsNotMistakenForAPaidMediaPurchase() {
        val manager = TelegramManager(mockContext)
        val client = mock(org.drinkless.tdlib.Client::class.java)
        manager.setTdClientForTesting(client)
        org.mockito.Mockito.doAnswer { invocation ->
            invocation.getArgument<org.drinkless.tdlib.Client.ResultHandler>(1).onResult(TdApi.Ok())
            null
        }.`when`(client).send(org.mockito.Mockito.any<TdApi.Function<*>>(), org.mockito.Mockito.any<org.drinkless.tdlib.Client.ResultHandler>())
        var result: Boolean? = null
        manager.unlockPaidMedia(100L, 200L) { result = it }
        assertEquals(false, result)
    }

    @Test
    fun testMultiItemPaidMediaExtractionSelectsMxSizeAndSkipsPreviewAndUnsupported() {
        val manager = TelegramManager(mockContext)
        val photoMFile = java.io.File.createTempFile("paid-photo-m", ".jpg").apply { deleteOnExit() }
        val videoFile = java.io.File.createTempFile("paid-video", ".mp4").apply { deleteOnExit() }

        val sizeS = TdApi.PhotoSize("s", TdApi.File().apply { id = 11 }, 100, 100, intArrayOf())
        val sizeM =
            TdApi.PhotoSize(
                "m",
                TdApi.File().apply {
                    id = 12
                    local =
                        TdApi.LocalFile().apply {
                            path = photoMFile.absolutePath
                            isDownloadingCompleted = false
                        }
                },
                320,
                320,
                intArrayOf(),
            )
        val sizeY = TdApi.PhotoSize("y", TdApi.File().apply { id = 13 }, 1280, 1280, intArrayOf())
        val paidPhoto = TdApi.PaidMediaPhoto(TdApi.Photo().apply { sizes = arrayOf(sizeS, sizeM, sizeY) }, null)

        val tdVideo =
            TdApi.Video().apply {
                duration = 15
                mimeType = "video/mp4"
                video =
                    TdApi.File().apply {
                        id = 22
                        local =
                            TdApi.LocalFile().apply {
                                path = videoFile.absolutePath
                                isDownloadingCompleted = true
                            }
                    }
            }
        val paidVideo = TdApi.PaidMediaVideo().apply { video = tdVideo }
        val unsupported = TdApi.PaidMediaUnsupported()
        val preview = TdApi.PaidMediaPreview(100, 100, 0, null)

        val paidContent =
            TdApi.MessagePaidMedia(
                25L,
                arrayOf(unsupported, paidPhoto, paidVideo, preview),
                TdApi.FormattedText("Bundle", emptyArray()),
                false,
            )
        val msg =
            TdApi.Message().apply {
                id = 301L
                chatId = 3000L
                date = 1700000000
                isOutgoing = false
                content = paidContent
            }

        manager.handleMessagesListForTesting(arrayOf(msg))
        val model = manager.messages.value[3000L]!!.first()

        assertEquals(4, model.paidMediaCount)
        assertEquals(2, model.paidMediaItems.size)
        // Selected "m" size (id=12), not largest "y" (id=13), and skipped unsupported/preview.
        assertEquals(12, model.paidMediaItems[0].fileId)
        assertFalse(model.paidMediaItems[0].isVideo)
        assertEquals(12, model.mediaFileId)

        assertEquals(22, model.paidMediaItems[1].fileId)
        assertEquals(videoFile.absolutePath, model.paidMediaItems[1].filePath)
        assertTrue(model.paidMediaItems[1].isVideo)
        assertEquals("video/mp4", model.paidMediaItems[1].mimeType)
        assertEquals(15, model.paidMediaItems[1].durationSeconds)
    }

    @Test
    fun testExtractMediaMimeTypeInspectsFirstUnlockedPaidMediaItem() {
        val extractFlow = MessageExtractFlow(resolveText = { it.resolveForTest() })
        val unsupported = TdApi.PaidMediaUnsupported()
        val paidVideo =
            TdApi.PaidMediaVideo().apply {
                video =
                    TdApi.Video().apply {
                        mimeType = "video/quicktime"
                        video = TdApi.File().apply { id = 40 }
                    }
            }
        val paidPhoto =
            TdApi.PaidMediaPhoto(
                TdApi.Photo().apply {
                    sizes = arrayOf(TdApi.PhotoSize("m", TdApi.File().apply { id = 41 }, 200, 200, intArrayOf()))
                },
                null,
            )

        val videoFirst =
            TdApi.MessagePaidMedia(
                5L,
                arrayOf(unsupported, paidVideo, paidPhoto),
                TdApi.FormattedText("", emptyArray()),
                false,
            )
        val photoFirst =
            TdApi.MessagePaidMedia(
                5L,
                arrayOf(unsupported, paidPhoto, paidVideo),
                TdApi.FormattedText("", emptyArray()),
                false,
            )

        assertEquals("video/quicktime", extractFlow.extractMediaMimeType(videoFirst))
        assertEquals("", extractFlow.extractMediaMimeType(photoFirst))
    }

    @Test
    fun testExtractMessageTextIncludesPaidMediaCountOnlyForBundles() {
        val extractFlow = MessageExtractFlow(resolveText = { it.resolveForTest() })
        val preview1 = TdApi.PaidMediaPreview(100, 100, 0, null)
        val preview2 = TdApi.PaidMediaPreview(100, 100, 0, null)

        val singleLocked =
            TdApi.MessagePaidMedia(
                5L,
                arrayOf(preview1),
                TdApi.FormattedText("Solo", emptyArray()),
                false,
            )
        val bundleLocked =
            TdApi.MessagePaidMedia(
                15L,
                arrayOf(preview1, preview2),
                TdApi.FormattedText("Pack", emptyArray()),
                false,
            )

        assertEquals("⭐ 5 Stars • 🔒 Locked • Solo", extractFlow.extractMessageText(singleLocked))
        assertEquals("⭐ 15 Stars • 2 items • 🔒 Locked • Pack", extractFlow.extractMessageText(bundleLocked))
    }

    @Test
    fun testFileUpdateAndContentUpdateSyncPaidMediaItems() {
        val manager = TelegramManager(mockContext)
        val firstFile = java.io.File.createTempFile("paid-item-1", ".jpg").apply { deleteOnExit() }
        val secondFile = java.io.File.createTempFile("paid-item-2", ".jpg").apply { deleteOnExit() }

        val paidPhoto1 =
            TdApi.PaidMediaPhoto(
                TdApi.Photo().apply {
                    sizes =
                        arrayOf(
                            TdApi.PhotoSize(
                                "m",
                                TdApi.File().apply {
                                    id = 501
                                    local =
                                        TdApi.LocalFile().apply {
                                            path = firstFile.absolutePath
                                            isDownloadingCompleted = true
                                        }
                                },
                                320,
                                320,
                                intArrayOf(),
                            ),
                        )
                },
                null,
            )
        val paidPhoto2Undownloaded =
            TdApi.PaidMediaPhoto(
                TdApi.Photo().apply {
                    sizes =
                        arrayOf(
                            TdApi.PhotoSize("m", TdApi.File().apply { id = 502 }, 320, 320, intArrayOf()),
                        )
                },
                null,
            )

        val msg =
            TdApi.Message().apply {
                id = 601L
                chatId = 6000L
                date = 1700000000
                isOutgoing = false
                content =
                    TdApi.MessagePaidMedia(
                        20L,
                        arrayOf(paidPhoto1, paidPhoto2Undownloaded),
                        TdApi.FormattedText("Album", emptyArray()),
                        false,
                    )
            }

        manager.handleMessagesListForTesting(arrayOf(msg))
        val initial = manager.messages.value[6000L]!!.first()
        assertEquals(firstFile.absolutePath, initial.paidMediaItems[0].filePath)
        assertEquals(null, initial.paidMediaItems[1].filePath)

        // FileUpdateFlow updates item 2's filePath when its download finishes.
        val completedSecondTdFile =
            TdApi.File().apply {
                id = 502
                local =
                    TdApi.LocalFile().apply {
                        path = secondFile.absolutePath
                        isDownloadingCompleted = true
                    }
            }
        manager.onResult(TdApi.UpdateFile(completedSecondTdFile))

        val afterFileUpdate = manager.messages.value[6000L]!!.first()
        assertEquals(firstFile.absolutePath, afterFileUpdate.paidMediaItems[0].filePath)
        assertEquals(secondFile.absolutePath, afterFileUpdate.paidMediaItems[1].filePath)

        // Reloading the same message via MessageListFlow resolves item 2 from downloadedFilePaths.
        manager.handleMessagesListForTesting(arrayOf(msg))
        val afterReload = manager.messages.value[6000L]!!.first()
        assertEquals(secondFile.absolutePath, afterReload.paidMediaItems[1].filePath)
    }
}
