package com.teleflip.app.ui

import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.ContactModel
import com.teleflip.app.model.ListLoadErrorReason
import com.teleflip.app.model.ListLoadOutcome
import com.teleflip.app.model.SavedGifItem
import com.teleflip.app.model.StickerItem
import com.teleflip.app.model.StickerSetModel
import com.teleflip.app.telegram.AccountSecurityFlow
import com.teleflip.app.telegram.TelegramManager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper

@RunWith(AndroidJUnit4::class)
@Config(sdk = [28], qualifiers = "w320dp-h480dp")
class ListLoadOutcomeUiTest {
    private lateinit var activityController: ActivityController<AppCompatActivity>
    private lateinit var activity: AppCompatActivity
    private lateinit var mockManager: TelegramManager
    private val notifications = mutableListOf<Pair<String, Boolean>>()
    private val openedChats = mutableListOf<ChatModel>()

    @Suppress("UNCHECKED_CAST")
    private fun <T> anyKotlin(): T = any<T>() as T

    @Before
    fun setUp() {
        activityController = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume().visible()
        activity = activityController.get()
        activity.setTheme(R.style.Theme_TeleFlip)
        mockManager = mock(TelegramManager::class.java)
        notifications.clear()
        openedChats.clear()
        `when`(mockManager.keypadTimeoutMs).thenReturn(1000L)
        `when`(mockManager.getLocalSavedGifs()).thenReturn(emptyList())
        `when`(mockManager.getLocalSavedStickers()).thenReturn(emptyList())
    }

    @After
    fun tearDown() {
        activityController.pause().stop().destroy()
        ShadowLooper.idleMainLooper()
    }

    private fun readOptionLabels(dialog: OptionsMenuDialog): List<String> {
        val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)
        assertNotNull(rv)
        rv.measure(320, 480)
        rv.layout(0, 0, 320, 480)
        val count = rv.adapter?.itemCount ?: 0
        return (0 until count).map { pos ->
            rv.findViewHolderForAdapterPosition(pos)?.itemView?.findViewById<TextView>(R.id.tv_option_label)?.text?.toString().orEmpty()
        }
    }

    @Test
    fun contactsMenu_staleWithErrorShowsBannerRetryAndCachedContacts() {
        val cached =
            listOf(
                ContactModel(1L, "Alice", "Chen", "+15550142", "", isOnline = false),
                ContactModel(2L, "Ben", "Rivera", "+15550188", "", isOnline = true),
            )
        var pendingCb: ((ListLoadOutcome<List<ContactModel>>) -> Unit)? = null
        `when`(mockManager.loadContactsOutcome(any())).thenAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            pendingCb = invocation.getArgument(0)
            Unit
        }

        val dialogs =
            ContactsProfileDialogs(
                activity = activity,
                telegramManager = mockManager,
                notify = { msg, err -> notifications.add(msg to err) },
                commitInputEngines = {},
                host =
                    object : ContactsProfileHost {
                        override fun openConversation(chat: ChatModel) {
                            openedChats.add(chat)
                        }

                        override fun launchProfilePhotoPicker(): Boolean = true

                        override fun refreshSettingsScreenIfShowing() = Unit
                    },
            )

        dialogs.showContactsMenu()
        ShadowLooper.idleMainLooper()

        val dialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(dialog)
        assertEquals(listOf("⏳ Loading contacts..."), readOptionLabels(dialog!!))

        pendingCb!!.invoke(ListLoadOutcome.StaleWithError(cached, ListLoadErrorReason.NETWORK_UNAVAILABLE))
        ShadowLooper.idleMainLooper()

        val bannerLayout = dialog.findViewById<View>(R.id.layout_menu_banner)
        val bannerText = dialog.findViewById<TextView>(R.id.tv_menu_banner).text.toString()
        val titleText = dialog.findViewById<TextView>(R.id.tv_menu_title).text.toString()
        val lskText = dialog.findViewById<TextView>(R.id.tv_softkey_left).text.toString()
        val labels = readOptionLabels(dialog)

        assertEquals(View.VISIBLE, bannerLayout.visibility)
        assertEquals("Couldn't refresh. Showing saved contacts.", bannerText)
        assertFalse("Title must not show (0) on stale error", titleText.contains("(0)"))
        assertEquals("Retry", lskText)
        assertTrue(labels[0].contains("Retry Refresh"))
        assertTrue(labels[1].contains("Add New Contact"))
        assertTrue(labels[2].contains("Alice Chen"))
        assertTrue(labels[3].contains("Ben Rivera"))
        dialog.dismiss()
    }

    @Test
    fun contactsMenu_resolveAndCreateChatErrorNotifiesUser() {
        val contact = ContactModel(1L, "Alice", "Chen", "+15550142", "", isOnline = false)
        `when`(mockManager.loadContactsOutcome(any())).thenAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            val cb = invocation.getArgument<((ListLoadOutcome<List<ContactModel>>) -> Unit)?>(0)
            cb?.invoke(ListLoadOutcome.Success(listOf(contact)))
            Unit
        }
        `when`(mockManager.resolveAndCreateChat(anyString(), anyKotlin())).thenAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            val cb = invocation.getArgument<(ChatModel?, String?) -> Unit>(1)
            cb(null, "Network unreachable")
            Unit
        }

        val dialogs =
            ContactsProfileDialogs(
                activity = activity,
                telegramManager = mockManager,
                notify = { msg, err -> notifications.add(msg to err) },
                commitInputEngines = {},
                host =
                    object : ContactsProfileHost {
                        override fun openConversation(chat: ChatModel) {
                            openedChats.add(chat)
                        }

                        override fun launchProfilePhotoPicker(): Boolean = true

                        override fun refreshSettingsScreenIfShowing() = Unit
                    },
            )

        dialogs.showContactsMenu()
        ShadowLooper.idleMainLooper()
        val contactsDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val rv = contactsDialog.findViewById<RecyclerView>(R.id.rv_menu_options)
        rv.measure(320, 480)
        rv.layout(0, 0, 320, 480)
        rv.findViewHolderForAdapterPosition(1)!!.itemView.performClick()
        ShadowLooper.idleMainLooper()

        val actionsDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val actionsRv = actionsDialog.findViewById<RecyclerView>(R.id.rv_menu_options)
        actionsRv.measure(320, 480)
        actionsRv.layout(0, 0, 320, 480)
        actionsRv.findViewHolderForAdapterPosition(0)!!.itemView.performClick()
        ShadowLooper.idleMainLooper()

        assertTrue("Expected error notification when resolveAndCreateChat fails", notifications.any { it.second })
        assertTrue(openedChats.isEmpty())
    }

    @Test
    fun blockedUsersAndActiveSessions_failureOmitsZeroCountAndShowsRetry() {
        `when`(mockManager.loadBlockedUsersOutcome(anyKotlin())).thenAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            val cb = invocation.getArgument<(ListLoadOutcome<List<ContactModel>>) -> Unit>(0)
            cb(ListLoadOutcome.Failure(ListLoadErrorReason.NETWORK_UNAVAILABLE))
            Unit
        }
        val blockedDialogs =
            ChatMuteBlockedUsersDialogs(
                activity = activity,
                telegramManager = mockManager,
                notify = { msg, err -> notifications.add(msg to err) },
                commitInputEngines = {},
                isSettingsScreen = { true },
            )
        blockedDialogs.showBlockedUsersDialog()
        ShadowLooper.idleMainLooper()

        val blockedDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val blockedTitle = blockedDialog.findViewById<TextView>(R.id.tv_menu_title).text.toString()
        val blockedLabels = readOptionLabels(blockedDialog)
        assertFalse("Blocked Users error title must omit (0)", blockedTitle.contains("(0)"))
        assertTrue(blockedLabels[0].contains("Couldn't reach Telegram"))
        assertTrue(blockedLabels[1].contains("Retry"))
        blockedDialog.dismiss()

        `when`(mockManager.loadActiveSessionsWithTtlOutcome(anyKotlin())).thenAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            val cb = invocation.getArgument<(ListLoadOutcome<AccountSecurityFlow.ActiveSessionsResult>) -> Unit>(0)
            cb(ListLoadOutcome.Failure(ListLoadErrorReason.TIMEOUT))
            Unit
        }
        val sessionDialogs =
            ContactsProfileDialogs(
                activity = activity,
                telegramManager = mockManager,
                notify = { msg, err -> notifications.add(msg to err) },
                commitInputEngines = {},
                host =
                    object : ContactsProfileHost {
                        override fun openConversation(chat: ChatModel) = Unit

                        override fun launchProfilePhotoPicker(): Boolean = true

                        override fun refreshSettingsScreenIfShowing() = Unit
                    },
            )
        sessionDialogs.showActiveSessionsMenu()
        ShadowLooper.idleMainLooper()

        val sessionDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val sessionTitle = sessionDialog.findViewById<TextView>(R.id.tv_menu_title).text.toString()
        val sessionLabels = readOptionLabels(sessionDialog)
        assertFalse("Active Sessions error title must omit (0)", sessionTitle.contains("(0)"))
        assertTrue(sessionLabels[0].contains("Request timed out"))
        assertTrue(sessionLabels[1].contains("Retry"))
        sessionDialog.dismiss()
    }

    @Test
    fun gifStickerPicker_searchAndPackFailuresShowConnectionErrorWithCenterSoftkeyRetry() {
        var gifSearchCalls = 0
        `when`(mockManager.searchInlineGifsOutcome(anyString(), anyLong(), anyKotlin())).thenAnswer { invocation ->
            gifSearchCalls++
            @Suppress("UNCHECKED_CAST")
            val cb = invocation.getArgument<(ListLoadOutcome<List<SavedGifItem>>) -> Unit>(2)
            cb(ListLoadOutcome.Failure(ListLoadErrorReason.NETWORK_UNAVAILABLE))
            Unit
        }
        var stickerLoadCalls = 0
        `when`(mockManager.loadInstalledStickersOutcome(anyKotlin())).thenAnswer { invocation ->
            stickerLoadCalls++
            @Suppress("UNCHECKED_CAST")
            val cb = invocation.getArgument<(ListLoadOutcome<List<StickerSetModel>>) -> Unit>(0)
            cb(ListLoadOutcome.Failure(ListLoadErrorReason.NETWORK_UNAVAILABLE))
            Unit
        }
        `when`(mockManager.searchStickersOutcome(anyString(), anyKotlin())).thenAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            val cb = invocation.getArgument<(ListLoadOutcome<List<StickerItem>>) -> Unit>(1)
            cb(ListLoadOutcome.Failure(ListLoadErrorReason.TIMEOUT))
            Unit
        }

        val chat = ChatModel(1L, "Alice", "", "10:00", 0, ChatType.DIRECT, "A")
        val picker = GifStickerPickerDialog(activity, chat, mockManager, initialIsGif = true)
        picker.show()
        ShadowLooper.idleMainLooper()

        picker.performSearch("cats", isGif = true)
        ShadowLooper.idleMainLooper()
        assertEquals(View.VISIBLE, picker.findViewById<View>(R.id.layout_picker_error).visibility)
        assertEquals(View.GONE, picker.findViewById<View>(R.id.tv_picker_empty).visibility)
        assertEquals("Couldn't reach Telegram", picker.findViewById<TextView>(R.id.tv_picker_error_title).text.toString())
        assertEquals("Retry", picker.findViewById<TextView>(R.id.tv_softkey_center).text.toString())

        picker.findViewById<TextView>(R.id.tv_softkey_center).performClick()
        ShadowLooper.idleMainLooper()
        assertEquals(2, gifSearchCalls)

        picker.dismiss()

        val stickerPicker = GifStickerPickerDialog(activity, chat, mockManager, initialIsGif = false)
        stickerPicker.show()
        ShadowLooper.idleMainLooper()
        assertEquals(1, stickerLoadCalls)
        assertEquals(View.VISIBLE, stickerPicker.findViewById<View>(R.id.layout_picker_error).visibility)
        assertEquals("Retry", stickerPicker.findViewById<TextView>(R.id.tv_softkey_center).text.toString())
        stickerPicker.findViewById<TextView>(R.id.tv_softkey_center).performClick()
        ShadowLooper.idleMainLooper()
        assertEquals(2, stickerLoadCalls)
        stickerPicker.dismiss()
    }
}
