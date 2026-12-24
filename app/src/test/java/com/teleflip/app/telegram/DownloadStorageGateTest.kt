// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertFalse
import org.junit.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.verifyNoInteractions

class DownloadStorageGateTest {
    @Test
    fun unavailableSdBlocksNewManualEphemeralAndPendingTransfersWithoutClearingRecords() =
        runTest {
            val client = mock(Client::class.java)
            val prefs = mock(SharedPreferences::class.java)
            org.mockito.Mockito.`when`(prefs.getStringSet("pending_download_file_ids", emptySet())).thenReturn(setOf("9"))
            var queried = false
            val flow =
                DownloadFlow(
                    tdClient = { client },
                    prefs = prefs,
                    downloadProgress = MutableStateFlow(emptyMap()),
                    pausedDownloadIds = mutableSetOf(),
                    fileDownloadWaiters = mutableMapOf(),
                    downloadProgressSizes = mutableMapOf(),
                    sendQuery = {
                        queried = true
                        TdApi.Ok()
                    },
                    localFilePath = { null },
                    handleFileUpdate = {},
                    removeDownloadProgress = {},
                    clearDownloadTracking = {},
                    reportOperationError = {},
                    canDownloadMedia = { false },
                )
            flow.downloadFilePriority(8)
            assertFalse(flow.requestEphemeralDownload(10))
            flow.resumePendingDownloads()
            assertFalse(queried)
            verifyNoInteractions(client)
            org.mockito.Mockito.verify(prefs, org.mockito.Mockito.never()).edit()
        }
}
