package com.teleflip.app.ui

import android.app.Application
import android.content.ComponentName
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ProxyItem
import com.teleflip.app.share.ShareIntentParser
import com.teleflip.app.storage.ChatCacheSizeOptions
import com.teleflip.app.telegram.AuthState
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper
import java.io.ByteArrayInputStream
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28, 34], qualifiers = "w320dp-h533dp-hdpi", application = Application::class)
class ShareDeepLinkDialogsTest {
    private fun createActivity(): AppCompatActivity {
        ApplicationProvider.getApplicationContext<Application>().setTheme(R.style.Theme_TeleFlip)
        return Robolectric.buildActivity(AppCompatActivity::class.java).setup().get().apply {
            setTheme(R.style.Theme_TeleFlip)
        }
    }

    private fun createDialogs(
        activity: AppCompatActivity,
        authState: AuthState = AuthState.WaitPhoneNumber(),
    ): ShareDeepLinkDialogs {
        val manager = mock(TelegramManager::class.java)
        `when`(manager.authState).thenReturn(MutableStateFlow(authState))
        `when`(manager.chats).thenReturn(MutableStateFlow(emptyList()))
        val host =
            object : ShareDeepLinkHost {
                override fun holdProxyItem(item: ProxyItem) = Unit

                override fun isOnLoginScreen(): Boolean = false

                override fun refreshLoginConnection() = Unit

                override fun openTelegramLink(link: String) = Unit

                override fun openConversation(chat: ChatModel) = Unit
            }
        return ShareDeepLinkDialogs(
            activity = activity,
            telegramManager = manager,
            notify = { _, _ -> },
            host = host,
        )
    }

    private fun pendingShareOf(dialogs: ShareDeepLinkDialogs): ShareIntentParser.ParsedShare? {
        val field = ShareDeepLinkDialogs::class.java.getDeclaredField("pendingShare")
        field.isAccessible = true
        return field.get(dialogs) as ShareIntentParser.ParsedShare?
    }

    private fun latestPromptMessage(): String {
        ShadowLooper.idleMainLooper()
        val dialog = ShadowDialog.getLatestDialog() as? PromptDialog
        assertNotNull("Expected PromptDialog", dialog)
        return dialog!!.findViewById<TextView>(R.id.tv_prompt_message).text.toString()
    }

    @Test
    fun handleShareIntent_actionSendWithSingleUriExtra_parsesSingleFileShare() {
        val activity = createActivity()
        val dialogs = createDialogs(activity)
        val uri = Uri.parse("content://com.example.provider/photo.jpg")
        val intent =
            Intent(Intent.ACTION_SEND).apply {
                type = "image/jpeg"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_TEXT, "Sunset photo")
            }

        dialogs.handleShareIntent(intent)

        assertEquals(
            ShareIntentParser.ParsedShare.SingleFileShare(
                uri = uri.toString(),
                mimeType = "image/jpeg",
                kind = ShareIntentParser.ShareFileKind.Image,
                caption = "Sunset photo",
            ),
            pendingShareOf(dialogs),
        )
        assertEquals(
            "Sign in to TeleFlip first — your shared item will be sent after login.",
            latestPromptMessage(),
        )
    }

    @Test
    fun handleShareIntent_actionSendMultipleWithUriList_parsesMultiFileShare() {
        val activity = createActivity()
        val dialogs = createDialogs(activity)
        val firstUri = Uri.parse("content://com.example.provider/photo1.jpg")
        val secondUri = Uri.parse("content://com.example.provider/photo2.jpg")
        val intent =
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "image/*"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf(firstUri, secondUri))
                putExtra(Intent.EXTRA_TEXT, "Album caption")
            }

        dialogs.handleShareIntent(intent)
        awaitCondition { pendingShareOf(dialogs) != null }

        assertEquals(
            ShareIntentParser.ParsedShare.MultiFileShare(
                uris = listOf(firstUri.toString(), secondUri.toString()),
                mimeType = "image/*",
                kind = ShareIntentParser.ShareFileKind.Image,
                caption = "Album caption",
            ),
            pendingShareOf(dialogs),
        )
        assertEquals(
            "Sign in to TeleFlip first — your shared item will be sent after login.",
            latestPromptMessage(),
        )
    }

    @Test
    fun handleShareIntent_missingStreamExtras_showsNothingToSharePrompt() {
        val activity = createActivity()
        val singleDialogs = createDialogs(activity)
        val singleIntent =
            Intent(Intent.ACTION_SEND).apply {
                type = "image/jpeg"
            }

        singleDialogs.handleShareIntent(singleIntent)

        assertNull(pendingShareOf(singleDialogs))
        assertEquals(ShareIntentParser.NOTHING_TO_SHARE, latestPromptMessage())

        val multiDialogs = createDialogs(activity)
        val multiIntent =
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "image/*"
            }

        multiDialogs.handleShareIntent(multiIntent)

        assertNull(pendingShareOf(multiDialogs))
        assertEquals(ShareIntentParser.NOTHING_TO_SHARE, latestPromptMessage())
    }

    @Test
    fun handleShareIntent_nonUriParcelableExtra_resolvesToNothingToShare() {
        val activity = createActivity()
        val singleDialogs = createDialogs(activity)
        val singleIntent =
            Intent(Intent.ACTION_SEND).apply {
                type = "image/jpeg"
                putExtra(Intent.EXTRA_STREAM, ComponentName("com.example", "com.example.NotAUri"))
            }

        singleDialogs.handleShareIntent(singleIntent)

        assertNull(pendingShareOf(singleDialogs))
        assertEquals(ShareIntentParser.NOTHING_TO_SHARE, latestPromptMessage())

        val multiDialogs = createDialogs(activity)
        val multiIntent =
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "image/*"
                putExtra(Intent.EXTRA_STREAM, ComponentName("com.example", "com.example.NotAUri"))
            }

        multiDialogs.handleShareIntent(multiIntent)

        assertNull(pendingShareOf(multiDialogs))
        assertEquals(ShareIntentParser.NOTHING_TO_SHARE, latestPromptMessage())
    }

    @Test
    fun sendSharedContent_multiRecipientTextShare_deliversToAllAndReportsSummary() {
        val activity = createActivity()
        val manager = mock(TelegramManager::class.java)
        `when`(manager.authState).thenReturn(MutableStateFlow(AuthState.Ready))
        `when`(manager.chats).thenReturn(MutableStateFlow(emptyList()))
        val notifications = mutableListOf<Pair<String, Boolean>>()
        val opened = mutableListOf<Long>()
        val dialogs =
            ShareDeepLinkDialogs(
                activity = activity,
                telegramManager = manager,
                notify = { msg, err -> notifications.add(msg to err) },
                host =
                    object : ShareDeepLinkHost {
                        override fun holdProxyItem(item: ProxyItem) = Unit

                        override fun isOnLoginScreen(): Boolean = false

                        override fun refreshLoginConnection() = Unit

                        override fun openTelegramLink(link: String) = Unit

                        override fun openConversation(chat: ChatModel) {
                            opened.add(chat.id)
                        }
                    },
            )
        val chatA = chat(1L, "Saved Messages")
        val chatB = chat(2L, "Weekend Hiking")
        dialogs.sendSharedContent(
            parsed = ShareIntentParser.ParsedShare.TextShare("Hello world", wasTrimmed = false),
            files = emptyList(),
            targetChats = listOf(chatA, chatB),
        )
        org.mockito.Mockito.verify(manager).sendMessage(1L, "Hello world", paidMessageStarCount = 0L)
        org.mockito.Mockito.verify(manager).sendMessage(2L, "Hello world", paidMessageStarCount = 0L)
        assertEquals(listOf("Sent to 2 chats" to false), notifications)
        assertEquals(listOf(1L), opened)
    }

    @Test
    fun sendSharedContent_multiRecipientAlbum_deletesCacheFilesOnlyAfterLastTargetCompletes() {
        val activity = createActivity()
        val manager = mock(TelegramManager::class.java)
        val features = mock(com.teleflip.app.telegram.TelegramFeatures::class.java)
        `when`(manager.features).thenReturn(features)
        `when`(manager.authState).thenReturn(MutableStateFlow(AuthState.Ready))
        `when`(manager.chats).thenReturn(MutableStateFlow(emptyList()))

        val pendingCallbacks = mutableListOf<(Result<org.drinkless.tdlib.TdApi.Messages>) -> Unit>()
        org.mockito.Mockito.doAnswer { invocation ->
            val cb = invocation.getArgument<(Result<org.drinkless.tdlib.TdApi.Messages>) -> Unit>(7)
            pendingCallbacks.add(cb)
            Unit
        }.`when`(features).sendAlbum(
            anyLongKotlin(),
            anyKotlin(),
            anyKotlin(),
            anyLongKotlin(),
            anyBooleanKotlin(),
            anyNullableKotlin(),
            anyLongKotlin(),
            anyKotlin(),
        )

        val notifications = mutableListOf<Pair<String, Boolean>>()
        val dialogs =
            ShareDeepLinkDialogs(
                activity = activity,
                telegramManager = manager,
                notify = { msg, err -> notifications.add(msg to err) },
                host =
                    object : ShareDeepLinkHost {
                        override fun holdProxyItem(item: ProxyItem) = Unit

                        override fun isOnLoginScreen(): Boolean = false

                        override fun refreshLoginConnection() = Unit

                        override fun openTelegramLink(link: String) = Unit

                        override fun openConversation(chat: ChatModel) = Unit
                    },
            )
        val file1 = java.io.File.createTempFile("share_album_1_", ".jpg", activity.cacheDir).apply { writeText("img1") }
        val file2 = java.io.File.createTempFile("share_album_2_", ".jpg", activity.cacheDir).apply { writeText("img2") }
        val chatA = chat(1L, "Saved Messages")
        val chatB = chat(2L, "Weekend Hiking")

        dialogs.sendSharedContent(
            parsed =
                ShareIntentParser.ParsedShare.MultiFileShare(
                    uris = listOf("content://1", "content://2"),
                    mimeType = "image/jpeg",
                    kind = ShareIntentParser.ShareFileKind.Image,
                    caption = "Trip",
                ),
            files = listOf(file1, file2),
            targetChats = listOf(chatA, chatB),
        )

        // First recipient in-flight: files must still exist
        assertEquals(1, pendingCallbacks.size)
        org.junit.Assert.assertTrue(file1.exists())
        org.junit.Assert.assertTrue(file2.exists())

        // Complete first recipient: second starts, files still exist
        pendingCallbacks[0](Result.success(org.drinkless.tdlib.TdApi.Messages()))
        ShadowLooper.idleMainLooper()
        assertEquals(2, pendingCallbacks.size)
        org.junit.Assert.assertTrue(file1.exists())
        org.junit.Assert.assertTrue(file2.exists())

        // Complete second recipient with failure: partial failure toast and files deleted
        pendingCallbacks[1](Result.failure(RuntimeException("Blocked")))
        awaitCondition { !file1.exists() && !file2.exists() }
        org.junit.Assert.assertFalse(file1.exists())
        org.junit.Assert.assertFalse(file2.exists())
        assertEquals(listOf("Sent to 1 chats, 1 failed" to true), notifications)
    }

    @Test
    fun sendSharedContent_runsPaidConfirmationPerPaidRecipient() {
        val activity = createActivity()
        val manager = mock(TelegramManager::class.java)
        `when`(manager.authState).thenReturn(MutableStateFlow(AuthState.Ready))
        `when`(manager.chats).thenReturn(MutableStateFlow(emptyList()))
        val coordinator = mock(PaidMessageSendCoordinator::class.java)
        val confirmedChatIds = mutableListOf<Long>()
        org.mockito.Mockito.doAnswer { invocation ->
            val target = invocation.getArgument<ChatModel>(0)
            val onConfirm = invocation.getArgument<(Long) -> Unit>(5)
            confirmedChatIds.add(target.id)
            onConfirm(if (target.id == 2L) 50L else 0L)
            Unit
        }.`when`(coordinator).confirmAndSend(
            anyKotlin(),
            anyIntKotlin(),
            anyBooleanKotlin(),
            anyNullableKotlin(),
            anyKotlin(),
            anyKotlin(),
        )

        val notifications = mutableListOf<Pair<String, Boolean>>()
        val dialogs =
            ShareDeepLinkDialogs(
                activity = activity,
                telegramManager = manager,
                notify = { msg, err -> notifications.add(msg to err) },
                host =
                    object : ShareDeepLinkHost {
                        override fun holdProxyItem(item: ProxyItem) = Unit

                        override fun isOnLoginScreen(): Boolean = false

                        override fun refreshLoginConnection() = Unit

                        override fun openTelegramLink(link: String) = Unit

                        override fun openConversation(chat: ChatModel) = Unit
                    },
                paidMessageSendCoordinator = { coordinator },
            )

        dialogs.sendSharedContent(
            parsed = ShareIntentParser.ParsedShare.TextShare("Paid share", wasTrimmed = false),
            files = emptyList(),
            targetChats = listOf(chat(1L, "Free Chat"), chat(2L, "Paid Creator")),
        )

        assertEquals(listOf(1L, 2L), confirmedChatIds)
        org.mockito.Mockito.verify(manager).sendMessage(1L, "Paid share", paidMessageStarCount = 0L)
        org.mockito.Mockito.verify(manager).sendMessage(2L, "Paid share", paidMessageStarCount = 50L)
        assertEquals(listOf("Sent to 2 chats" to false), notifications)
    }

    @Test
    fun handleShareIntent_multiShareResolvesMimeTypesOffMainThread() {
        val mainThread = Thread.currentThread().name
        val authority = "com.teleflip.test.share.mime"
        val provider = Robolectric.setupContentProvider(RecordingShareProvider::class.java, authority)
        val activity = createActivity()
        val dialogs = createDialogs(activity)
        val firstUri = Uri.parse("content://$authority/photo1.jpg")
        val secondUri = Uri.parse("content://$authority/photo2.jpg")
        val intent =
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "*/*"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf(firstUri, secondUri))
            }

        dialogs.handleShareIntent(intent)
        awaitCondition { pendingShareOf(dialogs) != null }

        assertNotNull(provider.getTypeThread.get())
        assertNotEquals(mainThread, provider.getTypeThread.get())
        val parsed = pendingShareOf(dialogs) as ShareIntentParser.ParsedShare.MultiFileShare
        assertEquals(listOf(firstUri.toString(), secondUri.toString()), parsed.uris)
    }

    @Test
    fun showSharePicker_singleFileComputesPreviewMetadataOffMainThread() {
        val mainThread = Thread.currentThread().name
        val authority = "com.teleflip.test.share.label"
        val provider = Robolectric.setupContentProvider(RecordingShareProvider::class.java, authority)
        val activity = createActivity()
        val manager = mock(TelegramManager::class.java)
        `when`(manager.authState).thenReturn(MutableStateFlow(AuthState.Ready))
        `when`(manager.chats).thenReturn(MutableStateFlow(listOf(chat(1L, "Saved Messages"))))
        val dialogs =
            ShareDeepLinkDialogs(
                activity = activity,
                telegramManager = manager,
                notify = { _, _ -> },
                host =
                    object : ShareDeepLinkHost {
                        override fun holdProxyItem(item: ProxyItem) = Unit

                        override fun isOnLoginScreen(): Boolean = false

                        override fun refreshLoginConnection() = Unit

                        override fun openTelegramLink(link: String) = Unit

                        override fun openConversation(chat: ChatModel) = Unit
                    },
            )
        val uri = Uri.parse("content://$authority/vacation.jpg")
        val payload = "hello world".toByteArray()
        Shadows.shadowOf(activity.contentResolver).registerInputStream(uri, ByteArrayInputStream(payload))
        val intent =
            Intent(Intent.ACTION_SEND).apply {
                type = "image/jpeg"
                putExtra(Intent.EXTRA_STREAM, uri)
            }

        dialogs.handleShareIntent(intent)
        awaitCondition { ShadowDialog.getLatestDialog() is ChatPickerDialog }

        val picker = ShadowDialog.getLatestDialog() as ChatPickerDialog
        assertNotNull(provider.queryThread.get())
        assertNotEquals(mainThread, provider.queryThread.get())
        val subtitle = picker.findViewById<TextView>(R.id.tv_picker_subtitle)?.text?.toString()
        assertEquals(
            "vacation.jpg · ${ChatCacheSizeOptions.formatBytes(payload.size.toLong())}",
            subtitle,
        )
        picker.dismiss()
    }

    @Test
    fun sendSharedContent_deletesStagedFilesOffMainThread() {
        val mainThread = Thread.currentThread().name
        val activity = createActivity()
        val dialogs = createDialogs(activity, authState = AuthState.Ready)
        val deleteThread = AtomicReference<String?>()
        val deleteLatch = CountDownLatch(1)
        val rawFile = File.createTempFile("share_cleanup_", ".jpg", activity.cacheDir).apply { writeText("img") }
        val trackedFile =
            object : File(rawFile.absolutePath) {
                override fun delete(): Boolean {
                    deleteThread.set(Thread.currentThread().name)
                    val deleted = super.delete()
                    deleteLatch.countDown()
                    return deleted
                }
            }

        dialogs.sendSharedContent(
            parsed = ShareIntentParser.ParsedShare.NothingToShare("empty"),
            files = listOf(trackedFile),
            targetChats = emptyList(),
        )

        assertTrue("Expected async staged file deletion", deleteLatch.await(3, TimeUnit.SECONDS))
        assertNotEquals(mainThread, deleteThread.get())
        org.junit.Assert.assertFalse(rawFile.exists())
    }

    private fun awaitCondition(condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 3_000L
        while (!condition() && System.currentTimeMillis() < deadline) {
            ShadowLooper.idleMainLooper()
            Thread.sleep(10)
        }
        ShadowLooper.idleMainLooper()
    }

    class RecordingShareProvider : ContentProvider() {
        val getTypeThread = AtomicReference<String?>()
        val queryThread = AtomicReference<String?>()

        override fun onCreate(): Boolean = true

        override fun getType(uri: Uri): String {
            getTypeThread.set(Thread.currentThread().name)
            return "image/jpeg"
        }

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?,
        ): Cursor {
            queryThread.set(Thread.currentThread().name)
            return MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME)).apply {
                addRow(arrayOf("vacation.jpg"))
            }
        }

        override fun insert(
            uri: Uri,
            values: ContentValues?,
        ): Uri? = null

        override fun delete(
            uri: Uri,
            selection: String?,
            selectionArgs: Array<out String>?,
        ): Int = 0

        override fun update(
            uri: Uri,
            values: ContentValues?,
            selection: String?,
            selectionArgs: Array<out String>?,
        ): Int = 0
    }

    private fun chat(
        id: Long,
        title: String,
    ): ChatModel =
        ChatModel(
            id = id,
            title = title,
            lastMessage = "",
            time = "",
            unreadCount = 0,
            chatType = com.teleflip.app.model.ChatType.DIRECT,
            avatarLetters = title.take(1),
        )

    @Suppress("UNCHECKED_CAST")
    private fun <T> anyKotlin(): T {
        org.mockito.Mockito.any<T>()
        return null as T
    }

    private fun anyLongKotlin(): Long {
        org.mockito.Mockito.anyLong()
        return 0L
    }

    private fun anyBooleanKotlin(): Boolean {
        org.mockito.Mockito.anyBoolean()
        return false
    }

    private fun anyIntKotlin(): Int {
        org.mockito.Mockito.anyInt()
        return 0
    }

    private fun <T> anyNullableKotlin(): T? {
        org.mockito.Mockito.any<T>()
        return null
    }
}
