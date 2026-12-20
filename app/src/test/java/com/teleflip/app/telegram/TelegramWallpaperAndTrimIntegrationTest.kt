package com.teleflip.app.telegram

import android.content.ComponentCallbacks2
import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.mockito.ArgumentCaptor
import org.mockito.Mockito
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify

@OptIn(ExperimentalCoroutinesApi::class)
class TelegramWallpaperAndTrimIntegrationTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var manager: TelegramManager
    private lateinit var prefs: SharedPreferences
    private lateinit var editor: SharedPreferences.Editor
    private lateinit var client: Client

    @Before
    fun setUp() {
        setTestMainDispatcher(UnconfinedTestDispatcher())
        val context = mock(Context::class.java)
        prefs = mock(SharedPreferences::class.java)
        editor = mock(SharedPreferences.Editor::class.java)
        Mockito.`when`(context.getSharedPreferences(Mockito.anyString(), Mockito.anyInt())).thenReturn(prefs)
        Mockito.`when`(prefs.edit()).thenReturn(editor)
        Mockito.`when`(editor.putStringSet(Mockito.anyString(), Mockito.any())).thenReturn(editor)
        Mockito.`when`(editor.putString(Mockito.anyString(), Mockito.anyString())).thenReturn(editor)
        Mockito.`when`(editor.putBoolean(Mockito.anyString(), Mockito.anyBoolean())).thenReturn(editor)
        Mockito.`when`(prefs.getStringSet(Mockito.anyString(), Mockito.any())).thenReturn(emptySet())
        manager = TelegramManager(context)
        client = mock(Client::class.java)
        manager.setTdClientForTesting(client)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun chatWithRemoteWallpaper(
        chatId: Long,
        bgId: Long,
        fileId: Int,
    ): TdApi.Chat {
        val local =
            TdApi.LocalFile().apply {
                canBeDownloaded = true
                isDownloadingActive = false
                isDownloadingCompleted = false
                path = ""
            }
        val docFile =
            TdApi.File().apply {
                id = fileId
                this.local = local
            }
        val bg =
            TdApi.Background().apply {
                id = bgId
                name = "bg-$bgId"
                isDark = false
                type = TdApi.BackgroundTypeWallpaper(false, false)
                document = TdApi.Document().apply { document = docFile }
            }
        return TdApi.Chat().apply {
            id = chatId
            title = "Chat $chatId"
            type = TdApi.ChatTypePrivate(chatId)
            background = TdApi.ChatBackground(bg, 0)
            theme = TdApi.ChatThemeEmoji("🌊")
        }
    }

    @Test
    fun chatSync_doesNotDownloadWallpapersOrWritePendingDownloads_openChatDownloadsEphemerallyAndRepaints() {
        manager.onResult(TdApi.UpdateNewChat(chatWithRemoteWallpaper(100L, bgId = 10L, fileId = 5001)))
        manager.onResult(TdApi.UpdateNewChat(chatWithRemoteWallpaper(200L, bgId = 20L, fileId = 5002)))

        // Zero DownloadFile calls and zero pending_download_file_ids SharedPreferences writes during chat sync.
        val fnCaptor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        verify(client, Mockito.atLeast(0)).send(fnCaptor.capture(), Mockito.any())
        val downloadRequestsDuringSync = fnCaptor.allValues.filterIsInstance<TdApi.DownloadFile>()
        assertTrue("Expected zero wallpaper downloads during sync", downloadRequestsDuringSync.isEmpty())
        verify(editor, never()).putStringSet(Mockito.eq("pending_download_file_ids"), Mockito.any())
        assertNull(manager.chatWallpapers.value[100L]?.documentPath)

        // Opening chat 100 triggers exactly one ephemeral DownloadFile without writing pending downloads.
        manager.openChat(100L)
        val afterOpenCaptor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        verify(client, Mockito.atLeastOnce()).send(afterOpenCaptor.capture(), Mockito.any())
        val wallpaperDownloads = afterOpenCaptor.allValues.filterIsInstance<TdApi.DownloadFile>()
        assertEquals(listOf(5001), wallpaperDownloads.map { it.fileId })
        verify(editor, never()).putStringSet(Mockito.eq("pending_download_file_ids"), Mockito.any())

        // Completing the file via UpdateFile updates chatWallpapers[100L].documentPath so the UI repaints.
        val downloadedFile = tempFolder.newFile("wallpaper_5001.jpg")
        val completedTdFile =
            TdApi.File().apply {
                id = 5001
                local =
                    TdApi.LocalFile().apply {
                        isDownloadingCompleted = true
                        isDownloadingActive = false
                        path = downloadedFile.absolutePath
                    }
            }
        manager.onResult(TdApi.UpdateFile(completedTdFile))
        assertEquals(downloadedFile.absolutePath, manager.chatWallpapers.value[100L]?.documentPath)
    }

    @Test
    fun onTrimMemory_trimsWallpaperThemeFlowAndPresenceFlowRetainingOpenChat() {
        manager.onResult(TdApi.UpdateNewChat(chatWithRemoteWallpaper(100L, bgId = 10L, fileId = 5001)))
        manager.onResult(TdApi.UpdateNewChat(chatWithRemoteWallpaper(200L, bgId = 20L, fileId = 5002)))
        manager.updateSlowModeStateFromSupergroupInfo(chatId = 100L, delaySeconds = 30, expiresInSeconds = 20.0)
        manager.updateSlowModeStateFromSupergroupInfo(chatId = 200L, delaySeconds = 60, expiresInSeconds = 20.0)

        manager.openChat(100L)

        @Suppress("DEPRECATION")
        manager.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)

        assertEquals(setOf(100L), manager.chatWallpapers.value.keys)
        assertEquals(setOf(100L), manager.chatThemes.value.keys)
        assertEquals(setOf(100L), manager.slowModeStates.value.keys)
    }
}
