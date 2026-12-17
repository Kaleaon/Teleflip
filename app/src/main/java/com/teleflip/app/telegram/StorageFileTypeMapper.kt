// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import com.teleflip.app.storage.MediaTypeUsage
import com.teleflip.app.storage.RawChatStorageUsage
import com.teleflip.app.storage.StorageMediaCategory
import com.teleflip.app.storage.StorageUsagePolicy
import com.teleflip.app.storage.StorageUsageSummary
import org.drinkless.tdlib.TdApi

/**
 * Bidirectional mapping between TDLib [TdApi.FileType] instances and
 * [StorageMediaCategory], plus conversion from [TdApi.StorageStatistics]
 * into [StorageUsageSummary].
 */
object StorageFileTypeMapper {
    private val categoryByConstructor: Map<Int, StorageMediaCategory> =
        mapOf(
            TdApi.FileTypePhoto.CONSTRUCTOR to StorageMediaCategory.PHOTOS,
            TdApi.FileTypeProfilePhoto.CONSTRUCTOR to StorageMediaCategory.PHOTOS,
            TdApi.FileTypePhotoStory.CONSTRUCTOR to StorageMediaCategory.PHOTOS,
            TdApi.FileTypeSelfDestructingPhoto.CONSTRUCTOR to StorageMediaCategory.PHOTOS,
            TdApi.FileTypeVideo.CONSTRUCTOR to StorageMediaCategory.VIDEOS,
            TdApi.FileTypeVideoNote.CONSTRUCTOR to StorageMediaCategory.VIDEOS,
            TdApi.FileTypeAnimation.CONSTRUCTOR to StorageMediaCategory.VIDEOS,
            TdApi.FileTypeVideoStory.CONSTRUCTOR to StorageMediaCategory.VIDEOS,
            TdApi.FileTypeLivePhotoVideo.CONSTRUCTOR to StorageMediaCategory.VIDEOS,
            TdApi.FileTypeSelfDestructingVideo.CONSTRUCTOR to StorageMediaCategory.VIDEOS,
            TdApi.FileTypeSelfDestructingVideoNote.CONSTRUCTOR to StorageMediaCategory.VIDEOS,
            TdApi.FileTypeSelfDestructingLivePhotoVideo.CONSTRUCTOR to StorageMediaCategory.VIDEOS,
            TdApi.FileTypeVoiceNote.CONSTRUCTOR to StorageMediaCategory.VOICE,
            TdApi.FileTypeSelfDestructingVoiceNote.CONSTRUCTOR to StorageMediaCategory.VOICE,
            TdApi.FileTypeAudio.CONSTRUCTOR to StorageMediaCategory.VOICE,
            TdApi.FileTypeDocument.CONSTRUCTOR to StorageMediaCategory.DOCUMENTS,
            TdApi.FileTypeSticker.CONSTRUCTOR to StorageMediaCategory.STICKERS,
            TdApi.FileTypeThumbnail.CONSTRUCTOR to StorageMediaCategory.OTHER,
            TdApi.FileTypeWallpaper.CONSTRUCTOR to StorageMediaCategory.OTHER,
            TdApi.FileTypeNotificationSound.CONSTRUCTOR to StorageMediaCategory.OTHER,
            TdApi.FileTypeSecret.CONSTRUCTOR to StorageMediaCategory.OTHER,
            TdApi.FileTypeSecretThumbnail.CONSTRUCTOR to StorageMediaCategory.OTHER,
            TdApi.FileTypeSecure.CONSTRUCTOR to StorageMediaCategory.OTHER,
            TdApi.FileTypeUnknown.CONSTRUCTOR to StorageMediaCategory.OTHER,
            TdApi.FileTypeNone.CONSTRUCTOR to StorageMediaCategory.OTHER,
        )

    fun categoryFor(fileType: TdApi.FileType?): StorageMediaCategory = categoryByConstructor[fileType?.constructor] ?: StorageMediaCategory.OTHER

    fun tdFileTypesFor(category: StorageMediaCategory): List<TdApi.FileType> =
        when (category) {
            StorageMediaCategory.PHOTOS ->
                listOf(
                    TdApi.FileTypePhoto(),
                    TdApi.FileTypeProfilePhoto(),
                    TdApi.FileTypePhotoStory(),
                    TdApi.FileTypeSelfDestructingPhoto(),
                )
            StorageMediaCategory.VIDEOS ->
                listOf(
                    TdApi.FileTypeVideo(),
                    TdApi.FileTypeVideoNote(),
                    TdApi.FileTypeAnimation(),
                    TdApi.FileTypeVideoStory(),
                    TdApi.FileTypeLivePhotoVideo(),
                    TdApi.FileTypeSelfDestructingVideo(),
                    TdApi.FileTypeSelfDestructingVideoNote(),
                    TdApi.FileTypeSelfDestructingLivePhotoVideo(),
                )
            StorageMediaCategory.VOICE ->
                listOf(
                    TdApi.FileTypeVoiceNote(),
                    TdApi.FileTypeSelfDestructingVoiceNote(),
                    TdApi.FileTypeAudio(),
                )
            StorageMediaCategory.DOCUMENTS -> listOf(TdApi.FileTypeDocument())
            StorageMediaCategory.STICKERS -> listOf(TdApi.FileTypeSticker())
            StorageMediaCategory.OTHER ->
                listOf(
                    TdApi.FileTypeThumbnail(),
                    TdApi.FileTypeWallpaper(),
                    TdApi.FileTypeNotificationSound(),
                    TdApi.FileTypeSecret(),
                    TdApi.FileTypeSecretThumbnail(),
                    TdApi.FileTypeSecure(),
                    TdApi.FileTypeUnknown(),
                    TdApi.FileTypeNone(),
                )
        }

    fun toSummary(
        stats: TdApi.StorageStatistics,
        titleResolver: (Long) -> String?,
    ): StorageUsageSummary {
        val rawChats =
            stats.byChat?.map { byChat ->
                val rawMediaTypes =
                    byChat.byFileType?.map { entry ->
                        MediaTypeUsage(
                            category = categoryFor(entry.fileType),
                            sizeBytes = entry.size,
                            fileCount = entry.count,
                        )
                    }.orEmpty()
                RawChatStorageUsage(
                    chatId = byChat.chatId,
                    sizeBytes = byChat.size,
                    fileCount = byChat.count,
                    byMediaType = rawMediaTypes,
                )
            }.orEmpty()

        return StorageUsagePolicy.buildSummary(
            totalBytes = stats.size,
            totalFileCount = stats.count,
            rawChats = rawChats,
            titleResolver = titleResolver,
        )
    }
}
