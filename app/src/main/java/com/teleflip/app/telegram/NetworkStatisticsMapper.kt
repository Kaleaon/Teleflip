// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import com.teleflip.app.storage.NetworkUsageCategory
import com.teleflip.app.storage.NetworkUsagePolicy
import com.teleflip.app.storage.NetworkUsageScope
import com.teleflip.app.storage.NetworkUsageSummary
import com.teleflip.app.storage.RawNetworkUsageEntry
import com.teleflip.app.storage.StorageMediaCategory
import org.drinkless.tdlib.TdApi

/**
 * Mapping between TDLib [TdApi.NetworkStatistics] entries and pure
 * [NetworkUsageSummary] models.
 */
object NetworkStatisticsMapper {
    fun scopeFor(networkType: TdApi.NetworkType?): NetworkUsageScope =
        when (networkType?.constructor) {
            TdApi.NetworkTypeWiFi.CONSTRUCTOR -> NetworkUsageScope.WIFI
            TdApi.NetworkTypeMobile.CONSTRUCTOR -> NetworkUsageScope.MOBILE
            TdApi.NetworkTypeMobileRoaming.CONSTRUCTOR -> NetworkUsageScope.ROAMING
            else -> NetworkUsageScope.OTHER
        }

    fun categoryFor(fileType: TdApi.FileType?): NetworkUsageCategory =
        when (StorageFileTypeMapper.categoryFor(fileType)) {
            StorageMediaCategory.PHOTOS -> NetworkUsageCategory.PHOTOS
            StorageMediaCategory.VIDEOS -> NetworkUsageCategory.VIDEOS
            StorageMediaCategory.VOICE -> NetworkUsageCategory.VOICE
            StorageMediaCategory.DOCUMENTS -> NetworkUsageCategory.DOCUMENTS
            StorageMediaCategory.STICKERS -> NetworkUsageCategory.STICKERS
            StorageMediaCategory.OTHER -> NetworkUsageCategory.OTHER
        }

    fun toSummary(stats: TdApi.NetworkStatistics): NetworkUsageSummary {
        val rawEntries =
            stats.entries?.mapNotNull { entry ->
                when (entry) {
                    is TdApi.NetworkStatisticsEntryFile ->
                        RawNetworkUsageEntry(
                            scope = scopeFor(entry.networkType),
                            category = categoryFor(entry.fileType),
                            sentBytes = entry.sentBytes,
                            receivedBytes = entry.receivedBytes,
                        )
                    is TdApi.NetworkStatisticsEntryCall ->
                        RawNetworkUsageEntry(
                            scope = scopeFor(entry.networkType),
                            category = NetworkUsageCategory.CALLS,
                            sentBytes = entry.sentBytes,
                            receivedBytes = entry.receivedBytes,
                            durationSeconds = entry.duration,
                        )
                    else -> null
                }
            }.orEmpty()
        return NetworkUsagePolicy.buildSummary(
            sinceDateSeconds = stats.sinceDate,
            entries = rawEntries,
        )
    }
}
