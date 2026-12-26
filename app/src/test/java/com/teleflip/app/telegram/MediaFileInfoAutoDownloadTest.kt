package com.teleflip.app.telegram

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.telephony.TelephonyManager
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.model.BoundedCache
import com.teleflip.app.storage.AUTO_DOWNLOAD_BYTES_PER_MB
import com.teleflip.app.storage.AutoDownloadMediaType
import com.teleflip.app.storage.AutoDownloadNetwork
import com.teleflip.app.storage.AutoDownloadPolicy
import com.teleflip.app.storage.AutoDownloadPreset
import com.teleflip.app.storage.StorageManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.any
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowNetworkCapabilities
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(RobolectricTestRunner::class)
class MediaFileInfoAutoDownloadTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        StorageManager.invalidateCache()
        StorageManager.timeProvider = System::currentTimeMillis
        context.getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        StorageManager.resetAutoDownloadConfig(context)
    }

    @After
    fun tearDown() {
        TelegramManager.resetInstanceForTesting()
        StorageManager.timeProvider = System::currentTimeMillis
        StorageManager.invalidateCache()
    }

    private fun setNetwork(
        transport: Int,
        notRoaming: Boolean = true,
    ) {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
        shadowOf(tm).setIsNetworkRoaming(!notRoaming)
        val caps = ShadowNetworkCapabilities.newInstance()
        val shadowCaps = shadowOf(caps)
        shadowCaps.addTransportType(transport)
        shadowCaps.addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        if (notRoaming) {
            shadowCaps.addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING)
        }
        shadowOf(cm).setNetworkCapabilities(cm.activeNetwork, caps)
        StorageManager.invalidateCache()
    }

    private fun remoteFile(
        id: Int,
        sizeBytes: Long,
    ): TdApi.File =
        TdApi.File().apply {
            this.id = id
            this.size = sizeBytes
            this.expectedSize = sizeBytes
            this.local =
                TdApi.LocalFile().apply {
                    canBeDownloaded = true
                    isDownloadingActive = false
                    isDownloadingCompleted = false
                    path = ""
                }
        }

    @Test
    fun mobileLowDownloadsSmallPhotoAndVoiceNoteButBlocksLargeVideo() {
        setNetwork(NetworkCapabilities.TRANSPORT_CELLULAR, notRoaming = true)
        StorageManager.setNetworkAutoDownloadPolicy(
            context,
            AutoDownloadNetwork.MOBILE,
            AutoDownloadPolicy.defaultPresetPolicy(AutoDownloadPreset.LOW),
        )

        val downloadedIds = mutableListOf<Int>()
        val flow =
            MediaFileInfoFlow(
                context = context,
                downloadedFilePaths = BoundedCache(16),
                requestFileDownload = { downloadedIds.add(it) },
            )

        flow.resolveFile(remoteFile(id = 10, sizeBytes = 200_000L), AutoDownloadMediaType.PHOTOS)
        flow.resolveFile(remoteFile(id = 11, sizeBytes = 500_000L), AutoDownloadMediaType.VOICE_NOTES)
        flow.resolveFile(remoteFile(id = 12, sizeBytes = 12L * AUTO_DOWNLOAD_BYTES_PER_MB), AutoDownloadMediaType.VIDEOS)

        assertEquals(listOf(10, 11), downloadedIds)
    }

    @Test
    fun roamingOffBlocksAllAutoDownloadsWhileWifiHighAllows12MbVideo() {
        val downloadedIds = mutableListOf<Int>()
        val flow =
            MediaFileInfoFlow(
                context = context,
                downloadedFilePaths = BoundedCache(16),
                requestFileDownload = { downloadedIds.add(it) },
            )

        // Roaming Off blocks even a small photo
        setNetwork(NetworkCapabilities.TRANSPORT_CELLULAR, notRoaming = false)
        flow.resolveFile(remoteFile(id = 20, sizeBytes = 100_000L), AutoDownloadMediaType.PHOTOS)
        assertEquals(emptyList<Int>(), downloadedIds)

        // Wi-Fi High allows 12 MB video but blocks 20 MB video
        setNetwork(NetworkCapabilities.TRANSPORT_WIFI, notRoaming = true)
        flow.resolveFile(remoteFile(id = 21, sizeBytes = 12L * AUTO_DOWNLOAD_BYTES_PER_MB), AutoDownloadMediaType.VIDEOS)
        flow.resolveFile(remoteFile(id = 22, sizeBytes = 20L * AUTO_DOWNLOAD_BYTES_PER_MB), AutoDownloadMediaType.VIDEOS)
        assertEquals(listOf(21), downloadedIds)
    }

    private fun photoMessage(
        chatId: Long,
        msgId: Long,
        fileId: Int,
        sizeBytes: Long,
    ): TdApi.Message =
        TdApi.Message().apply {
            this.id = msgId
            this.chatId = chatId
            this.date = (1_700_000_000L + msgId).toInt()
            this.content =
                TdApi.MessagePhoto().apply {
                    caption = TdApi.FormattedText("", emptyArray())
                    photo =
                        TdApi.Photo().apply {
                            sizes =
                                arrayOf(
                                    TdApi.PhotoSize().apply {
                                        type = "m"
                                        width = 320
                                        height = 240
                                        photo = remoteFile(fileId, sizeBytes)
                                    },
                                )
                        }
                }
        }

    private fun videoMessage(
        chatId: Long,
        msgId: Long,
        fileId: Int,
        sizeBytes: Long,
    ): TdApi.Message =
        TdApi.Message().apply {
            this.id = msgId
            this.chatId = chatId
            this.date = (1_700_000_000L + msgId).toInt()
            this.content =
                TdApi.MessageVideo().apply {
                    caption = TdApi.FormattedText("", emptyArray())
                    video =
                        TdApi.Video().apply {
                            video = remoteFile(fileId, sizeBytes)
                        }
                }
        }

    @Test
    fun inspectMediaFileAndNoAutoDownloadExtractDoNotDispatchDownloads() {
        setNetwork(NetworkCapabilities.TRANSPORT_WIFI, notRoaming = true)
        val downloadedIds = mutableListOf<Int>()
        val flow =
            MediaFileInfoFlow(
                context = context,
                downloadedFilePaths = BoundedCache(16),
                requestFileDownload = { downloadedIds.add(it) },
            )

        val smallPhoto = photoMessage(chatId = 1L, msgId = 1L, fileId = 101, sizeBytes = 200_000L).content
        val hugeVideo = videoMessage(chatId = 1L, msgId = 2L, fileId = 102, sizeBytes = 20L * AUTO_DOWNLOAD_BYTES_PER_MB).content

        val inspectedPhoto = flow.inspectMediaFile(smallPhoto)
        val inspectedVideo = flow.inspectMediaFile(hugeVideo)
        assertNotNull(inspectedPhoto)
        assertEquals(101, inspectedPhoto!!.fileId)
        assertTrue(inspectedPhoto.canAutoDownload)

        assertNotNull(inspectedVideo)
        assertEquals(102, inspectedVideo!!.fileId)
        assertFalse(inspectedVideo.canAutoDownload)

        val extractedNoDownload = flow.extractMediaFileInfo(smallPhoto, autoDownload = false)
        assertEquals(Pair(101, null), extractedNoDownload)
        assertEquals(emptyList<Int>(), downloadedIds)
    }

    @Test
    fun cloudImportRespectsAutoDownloadPolicyAvoidsDoubleQueueingAndWritesZeroPendingPrefs() =
        runBlocking {
            setNetwork(NetworkCapabilities.TRANSPORT_WIFI, notRoaming = true)
            val chatId = 9001L
            val mockClient = mock(Client::class.java)
            val manager = TelegramManager(context)
            manager.setTdClientForTesting(mockClient)
            manager.openChat(chatId)

            val tempFile = File.createTempFile("teleflip-import-media", ".jpg", context.cacheDir)
            try {
                val cloudMessages =
                    arrayOf(
                        photoMessage(chatId, msgId = 3L, fileId = 301, sizeBytes = 200_000L),
                        videoMessage(chatId, msgId = 2L, fileId = 302, sizeBytes = 20L * AUTO_DOWNLOAD_BYTES_PER_MB),
                        photoMessage(chatId, msgId = 1L, fileId = 303, sizeBytes = 200_000L),
                    )
                val requestedDownloadFileIds = CopyOnWriteArrayList<Int>()

                doAnswer { invocation ->
                    val query = invocation.getArgument<TdApi.Function<*>>(0)
                    val handler = invocation.getArgument<Client.ResultHandler>(1)
                    when (query) {
                        is TdApi.GetChatHistory -> {
                            val page = if (query.fromMessageId == 0L) cloudMessages else emptyArray()
                            handler.onResult(TdApi.Messages(page.size, page))
                        }
                        is TdApi.DownloadFile -> {
                            requestedDownloadFileIds.add(query.fileId)
                            handler.onResult(
                                TdApi.File().apply {
                                    id = query.fileId
                                    local =
                                        TdApi.LocalFile().apply {
                                            path = tempFile.absolutePath
                                            canBeDownloaded = true
                                            isDownloadingActive = false
                                            isDownloadingCompleted = true
                                        }
                                },
                            )
                        }
                    }
                    null
                }.`when`(mockClient).send(any(), any())

                val result = manager.importChatHistoryFromCloud(chatId, autoDownloadMedia = true)

                assertEquals(3, result.first)
                assertEquals(2, result.second)
                assertEquals(
                    "Allowed files must be requested exactly once and disallowed files never requested",
                    listOf(301, 303),
                    requestedDownloadFileIds.sorted(),
                )
                val pending =
                    context.getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE)
                        .getStringSet("pending_download_file_ids", emptySet())
                        .orEmpty()
                assertTrue("Cloud import must not persist pending_download_file_ids", pending.isEmpty())
            } finally {
                tempFile.delete()
            }
        }

    @Test
    fun cancelingCloudImportCancelsActiveEphemeralDownloads() =
        runBlocking {
            setNetwork(NetworkCapabilities.TRANSPORT_WIFI, notRoaming = true)
            val chatId = 9002L
            val mockClient = mock(Client::class.java)
            val manager = TelegramManager(context)
            manager.setTdClientForTesting(mockClient)
            manager.openChat(chatId)

            val cloudMessages =
                arrayOf(
                    photoMessage(chatId, msgId = 4L, fileId = 404, sizeBytes = 200_000L),
                    photoMessage(chatId, msgId = 3L, fileId = 403, sizeBytes = 200_000L),
                    photoMessage(chatId, msgId = 2L, fileId = 402, sizeBytes = 200_000L),
                    photoMessage(chatId, msgId = 1L, fileId = 401, sizeBytes = 200_000L),
                )
            val requestedDownloads = CopyOnWriteArrayList<Int>()
            val cancelledDownloads = CopyOnWriteArrayList<Int>()
            val twoStarted = CompletableDeferred<Unit>()

            doAnswer { invocation ->
                val query = invocation.getArgument<TdApi.Function<*>>(0)
                val handler = invocation.getArgument<Client.ResultHandler>(1)
                when (query) {
                    is TdApi.GetChatHistory -> {
                        val page = if (query.fromMessageId == 0L) cloudMessages else emptyArray()
                        handler.onResult(TdApi.Messages(page.size, page))
                    }
                    is TdApi.DownloadFile -> {
                        requestedDownloads.add(query.fileId)
                        if (requestedDownloads.size == HistoryFlow.MAX_CONCURRENT_IMPORT_DOWNLOADS) {
                            twoStarted.complete(Unit)
                        }
                        handler.onResult(
                            TdApi.File().apply {
                                id = query.fileId
                                size = 200_000L
                                expectedSize = 200_000L
                                local =
                                    TdApi.LocalFile().apply {
                                        path = ""
                                        canBeDownloaded = true
                                        isDownloadingActive = true
                                        isDownloadingCompleted = false
                                        downloadedSize = 10_000L
                                    }
                            },
                        )
                    }
                    is TdApi.CancelDownloadFile -> {
                        cancelledDownloads.add(query.fileId)
                        handler.onResult(TdApi.Ok())
                    }
                }
                null
            }.`when`(mockClient).send(any(), any())

            var caughtCancellation = false
            val importJob =
                launch {
                    try {
                        manager.importChatHistoryFromCloud(chatId, autoDownloadMedia = true)
                    } catch (_: CancellationException) {
                        caughtCancellation = true
                    }
                }

            withTimeout(5_000L) { twoStarted.await() }
            assertEquals(HistoryFlow.MAX_CONCURRENT_IMPORT_DOWNLOADS, requestedDownloads.size)

            importJob.cancel()
            importJob.join()

            assertTrue("Cancelled import must throw CancellationException", caughtCancellation)
            assertEquals(requestedDownloads.toSet(), cancelledDownloads.toSet())
            val pending =
                context.getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE)
                    .getStringSet("pending_download_file_ids", emptySet())
                    .orEmpty()
            assertTrue("Cancelled cloud import must leave zero pending_download_file_ids", pending.isEmpty())
        }
}
