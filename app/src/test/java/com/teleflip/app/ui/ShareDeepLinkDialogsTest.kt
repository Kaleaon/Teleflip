package com.teleflip.app.ui

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ProxyItem
import com.teleflip.app.share.ShareIntentParser
import com.teleflip.app.telegram.AuthState
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper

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
}
