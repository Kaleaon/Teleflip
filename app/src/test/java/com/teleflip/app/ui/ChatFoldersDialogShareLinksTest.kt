// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.content.ClipboardManager
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.MainActivity
import com.teleflip.app.R
import com.teleflip.app.model.ChatFolderModel
import com.teleflip.app.model.ChatFolderRules
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.telegram.TelegramManager
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowDialog
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(AndroidJUnit4::class)
@LooperMode(LooperMode.Mode.PAUSED)
class ChatFoldersDialogShareLinksTest {
    private lateinit var controller: ActivityController<MainActivity>
    private lateinit var activity: MainActivity
    private lateinit var telegramManager: TelegramManager
    private lateinit var mockClient: Client
    private val sentQueries = CopyOnWriteArrayList<TdApi.Function<*>>()
    private val activeLinks = mutableListOf<TdApi.ChatFolderInviteLink>()
    private var eligibleChatIds: LongArray = longArrayOf(102L, 103L)
    private var getLinksError: TdApi.Error? = null

    @Before
    fun setUp() {
        TelegramManager.resetInstanceForTesting()
        controller = Robolectric.buildActivity(MainActivity::class.java).create().start().resume().visible()
        activity = controller.get()
        mockClient = mock(Client::class.java)
        sentQueries.clear()
        activeLinks.clear()
        activeLinks.add(TdApi.ChatFolderInviteLink("https://t.me/addlist/workTeam26", "Team Onboarding", longArrayOf(102L, 103L)))
        eligibleChatIds = longArrayOf(102L, 103L)
        getLinksError = null

        doAnswer { invocation ->
            val query = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler?>(1)
            sentQueries.add(query)
            when (query) {
                is TdApi.GetChatFolderInviteLinks ->
                    handler?.onResult(getLinksError ?: TdApi.ChatFolderInviteLinks(activeLinks.toTypedArray()))
                is TdApi.GetChatsForChatFolderInviteLink ->
                    handler?.onResult(TdApi.Chats(eligibleChatIds.size, eligibleChatIds))
                is TdApi.CreateChatFolderInviteLink -> {
                    val created = TdApi.ChatFolderInviteLink("https://t.me/addlist/createdSlug", query.name, query.chatIds)
                    activeLinks.add(created)
                    handler?.onResult(created)
                }
                is TdApi.EditChatFolderInviteLink -> {
                    val edited = TdApi.ChatFolderInviteLink(query.inviteLink, query.name, query.chatIds)
                    val idx = activeLinks.indexOfFirst { it.inviteLink == query.inviteLink }
                    if (idx >= 0) activeLinks[idx] = edited
                    handler?.onResult(edited)
                }
                is TdApi.DeleteChatFolderInviteLink -> {
                    activeLinks.removeAll { it.inviteLink == query.inviteLink }
                    handler?.onResult(TdApi.Ok())
                }
                else -> handler?.onResult(TdApi.Ok())
            }
            null
        }.`when`(mockClient).send(any(), any())

        telegramManager =
            TelegramManager(activity).apply {
                setTdClientForTesting(mockClient)
                setChatsForTesting(
                    listOf(
                        ChatModel(102L, "Dev Group", "yo", "12:01", 0, ChatType.GROUP, "DG"),
                        ChatModel(103L, "Product News", "hi", "12:02", 0, ChatType.CHANNEL, "PN"),
                    ),
                )
                setChatFoldersForTesting(
                    listOf(
                        ChatFolderModel(1, "Work", includedChatIds = setOf(102L, 103L)),
                        ChatFolderModel(2, "GroupsOnly", rules = ChatFolderRules(includeGroups = true)),
                    ),
                )
            }
    }

    @After
    fun tearDown() {
        controller.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idle()
        TelegramManager.resetInstanceForTesting()
    }

    @Test
    fun categoryRuleFolderShowsEligibilityExplanationInsteadOfFailingSilently() {
        val dialog = ChatFoldersDialog(activity, telegramManager)
        dialog.show()
        shadowOf(Looper.getMainLooper()).idle()

        // Open second folder ("GroupsOnly", has includeGroups=true)
        val foldersContainer = dialog.findViewById<LinearLayout>(R.id.layout_folders_container)
        val secondCard = foldersContainer.getChildAt(1) as LinearLayout
        (secondCard.getChildAt(0) as Button).performClick()
        shadowOf(Looper.getMainLooper()).idle()

        dialog.findViewById<Button>(R.id.btn_folder_share_links).performClick()
        shadowOf(Looper.getMainLooper()).idle()

        val errorView = dialog.findViewById<TextView>(R.id.tv_folder_error)
        assertEquals(View.VISIBLE, errorView.visibility)
        assertTrue(errorView.text.toString().contains("cannot be shared", ignoreCase = true))
        assertEquals(View.GONE, dialog.findViewById<View>(R.id.layout_folder_share_links_section).visibility)
        dialog.dismiss()
    }

    @Test
    fun shareLinksListsCopiesCreatesEditsAndRevokesInviteLinks() {
        val dialog = ChatFoldersDialog(activity, telegramManager)
        dialog.show()
        shadowOf(Looper.getMainLooper()).idle()

        // Open first folder ("Work", eligible) -> Share Links
        val foldersContainer = dialog.findViewById<LinearLayout>(R.id.layout_folders_container)
        val firstCard = foldersContainer.getChildAt(0) as LinearLayout
        (firstCard.getChildAt(0) as Button).performClick()
        shadowOf(Looper.getMainLooper()).idle()

        dialog.findViewById<Button>(R.id.btn_folder_share_links).performClick()
        Thread.sleep(250)
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(View.VISIBLE, dialog.findViewById<View>(R.id.layout_folder_share_links_section).visibility)
        assertTrue(dialog.findViewById<TextView>(R.id.tv_folders_dialog_title).text.toString().contains("Share Links: Work"))

        val linksContainer = dialog.findViewById<LinearLayout>(R.id.layout_share_links_container)
        awaitChildCount(linksContainer, 1)

        // Copy link to clipboard
        val linkCard = linksContainer.getChildAt(0) as LinearLayout
        val actionsRow = linkCard.getChildAt(2) as LinearLayout
        (actionsRow.getChildAt(0) as Button).performClick()
        shadowOf(Looper.getMainLooper()).idle()

        val clipboard = activity.getSystemService(ClipboardManager::class.java)
        assertEquals("https://t.me/addlist/workTeam26", clipboard.primaryClip?.getItemAt(0)?.text?.toString())

        // Create a new invite link
        dialog.findViewById<Button>(R.id.btn_share_link_create).performClick()
        Thread.sleep(250)
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(View.VISIBLE, dialog.findViewById<View>(R.id.layout_folder_chat_picker_section).visibility)
        dialog.findViewById<Button>(R.id.btn_chat_picker_done).performClick()
        shadowOf(Looper.getMainLooper()).idle()

        val labelDialog = ShadowDialog.getLatestDialog() as? KeypadTextDialog
        assertNotNull("KeypadTextDialog should open for optional link label", labelDialog)
        labelDialog!!.findViewById<LabeledInputView>(R.id.liv_keypad_text_input).editText.setText("Public Channels")
        labelDialog.findViewById<Button>(R.id.btn_keypad_text_submit).performClick()
        Thread.sleep(250)
        shadowOf(Looper.getMainLooper()).idle()

        val createCall = sentQueries.filterIsInstance<TdApi.CreateChatFolderInviteLink>().firstOrNull()
        assertNotNull(createCall)
        assertEquals("Public Channels", createCall?.name)
        awaitChildCount(linksContainer, 2)

        // Edit first invite link
        val firstLinkActions = (linksContainer.getChildAt(0) as LinearLayout).getChildAt(2) as LinearLayout
        (firstLinkActions.getChildAt(1) as Button).performClick()
        Thread.sleep(250)
        shadowOf(Looper.getMainLooper()).idle()

        dialog.findViewById<Button>(R.id.btn_chat_picker_done).performClick()
        shadowOf(Looper.getMainLooper()).idle()

        val editLabelDialog = ShadowDialog.getLatestDialog() as? KeypadTextDialog
        assertNotNull(editLabelDialog)
        editLabelDialog!!.findViewById<LabeledInputView>(R.id.liv_keypad_text_input).editText.setText("Core Team")
        editLabelDialog.findViewById<Button>(R.id.btn_keypad_text_submit).performClick()
        Thread.sleep(250)
        shadowOf(Looper.getMainLooper()).idle()

        val editCall = sentQueries.filterIsInstance<TdApi.EditChatFolderInviteLink>().firstOrNull()
        assertNotNull(editCall)
        assertEquals("Core Team", editCall?.name)
        // Slice 603: the edit reload clears the container and
        // refills it async; the fixed sleep raced it under CI
        // load twice (#2276/#2277 NPE at the revoke row below).
        awaitChildCount(linksContainer, 2)

        // Revoke first invite link -> requires DestructiveActionDialog confirmation
        val revokeActions = (linksContainer.getChildAt(0) as LinearLayout).getChildAt(2) as LinearLayout
        (revokeActions.getChildAt(2) as Button).performClick()
        shadowOf(Looper.getMainLooper()).idle()

        val confirmDialog = ShadowDialog.getLatestDialog() as? DestructiveActionDialog
        assertNotNull("Revoke should open DestructiveActionDialog", confirmDialog)
        confirmDialog!!.findViewById<Button>(R.id.btn_destructive_confirm).performClick()
        Thread.sleep(250)
        shadowOf(Looper.getMainLooper()).idle()

        val deleteCall = sentQueries.filterIsInstance<TdApi.DeleteChatFolderInviteLink>().firstOrNull()
        assertNotNull(deleteCall)
        assertEquals("https://t.me/addlist/workTeam26", deleteCall?.inviteLink)
        awaitChildCount(linksContainer, 1)

        dialog.dismiss()
    }

    // Slice 532: share-links reload clears the container and
    // refills it from an async callback; a fixed sleep raced
    // that callback under CI load (CI #2205 saw 0 children
    // where 2 were expected). Poll instead of sleeping once.
    private fun awaitChildCount(
        container: LinearLayout,
        expected: Int,
    ) {
        repeat(50) {
            shadowOf(Looper.getMainLooper()).idle()
            if (container.childCount == expected) return
            Thread.sleep(100)
        }
        assertEquals(expected, container.childCount)
    }

    private fun openWorkShareLinks(dialog: ChatFoldersDialog) {
        dialog.show()
        shadowOf(Looper.getMainLooper()).idle()

        val foldersContainer = dialog.findViewById<LinearLayout>(R.id.layout_folders_container)
        val firstCard = foldersContainer.getChildAt(0) as LinearLayout
        (firstCard.getChildAt(0) as Button).performClick()
        shadowOf(Looper.getMainLooper()).idle()

        dialog.findViewById<Button>(R.id.btn_folder_share_links).performClick()
        Thread.sleep(250)
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun revokingInviteLinkRestoresFocusToRemainingLinkOrCreateButtonAndCenterSoftkeyWorks() {
        activeLinks.add(TdApi.ChatFolderInviteLink("https://t.me/addlist/secondLink", "Second Link", longArrayOf(102L)))
        val dialog = ChatFoldersDialog(activity, telegramManager)
        openWorkShareLinks(dialog)

        val linksContainer = dialog.findViewById<LinearLayout>(R.id.layout_share_links_container)
        awaitChildCount(linksContainer, 2)

        // Focus first link's Revoke button and confirm revocation
        val firstActions = (linksContainer.getChildAt(0) as LinearLayout).getChildAt(2) as LinearLayout
        val firstRevokeBtn = firstActions.getChildAt(2) as Button
        firstRevokeBtn.requestFocus()
        firstRevokeBtn.performClick()
        shadowOf(Looper.getMainLooper()).idle()

        val firstConfirm = ShadowDialog.getLatestDialog() as DestructiveActionDialog
        firstConfirm.findViewById<Button>(R.id.btn_destructive_confirm).performClick()
        Thread.sleep(250)
        shadowOf(Looper.getMainLooper()).idle()

        awaitChildCount(linksContainer, 1)
        val remainingActions = (linksContainer.getChildAt(0) as LinearLayout).getChildAt(2) as LinearLayout
        val remainingCopyBtn = remainingActions.getChildAt(0) as Button
        assertEquals("Focus should move to first remaining link's Copy button", remainingCopyBtn, dialog.currentFocus)
        assertTrue("Focused control must remain attached", dialog.currentFocus?.isAttachedToWindow == true)

        // Pressing Center softkey activates the focused Copy button
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)))
        shadowOf(Looper.getMainLooper()).idle()
        val clipboard = activity.getSystemService(ClipboardManager::class.java)
        assertEquals("https://t.me/addlist/secondLink", clipboard.primaryClip?.getItemAt(0)?.text?.toString())

        // Revoke the last remaining link -> focus falls back to btn_share_link_create
        val lastRevokeBtn = remainingActions.getChildAt(2) as Button
        lastRevokeBtn.requestFocus()
        lastRevokeBtn.performClick()
        shadowOf(Looper.getMainLooper()).idle()

        val lastConfirm = ShadowDialog.getLatestDialog() as DestructiveActionDialog
        lastConfirm.findViewById<Button>(R.id.btn_destructive_confirm).performClick()
        Thread.sleep(250)
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(0, linksContainer.childCount)
        val createBtn = dialog.findViewById<Button>(R.id.btn_share_link_create)
        assertEquals("Revoking last link should focus btn_share_link_create", createBtn, dialog.currentFocus)

        // Center softkey on btn_share_link_create should open invite link chat picker
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)))
        Thread.sleep(250)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(View.VISIBLE, dialog.findViewById<View>(R.id.layout_folder_chat_picker_section).visibility)

        dialog.dismiss()
    }

    @Test
    fun failedShareLinkReloadShowsErrorBannerAndKeepsFocusOnCreateButton() {
        val dialog = ChatFoldersDialog(activity, telegramManager)
        openWorkShareLinks(dialog)

        val linksContainer = dialog.findViewById<LinearLayout>(R.id.layout_share_links_container)
        awaitChildCount(linksContainer, 1)
        val firstActions = (linksContainer.getChildAt(0) as LinearLayout).getChildAt(2) as LinearLayout
        val revokeBtn = firstActions.getChildAt(2) as Button
        revokeBtn.requestFocus()

        getLinksError = TdApi.Error(500, "NETWORK_ERROR")
        revokeBtn.performClick()
        shadowOf(Looper.getMainLooper()).idle()

        val confirmDialog = ShadowDialog.getLatestDialog() as DestructiveActionDialog
        confirmDialog.findViewById<Button>(R.id.btn_destructive_confirm).performClick()
        Thread.sleep(250)
        shadowOf(Looper.getMainLooper()).idle()

        val errorView = dialog.findViewById<TextView>(R.id.tv_folder_error)
        val createBtn = dialog.findViewById<Button>(R.id.btn_share_link_create)
        assertEquals(View.VISIBLE, errorView.visibility)
        assertTrue(errorView.text.toString().isNotBlank())
        assertEquals("Failed reload should keep focus on btn_share_link_create", createBtn, dialog.currentFocus)

        dialog.dismiss()
    }

    @Test
    fun chatPickerCenterSoftkeyUpdatesBetweenToggleAndDoneOnFocusChange() {
        val dialog = ChatFoldersDialog(activity, telegramManager)
        openWorkShareLinks(dialog)

        dialog.findViewById<Button>(R.id.btn_share_link_create).performClick()
        Thread.sleep(250)
        shadowOf(Looper.getMainLooper()).idle()

        val pickerContainer = dialog.findViewById<LinearLayout>(R.id.layout_chat_picker_container)
        val firstChatRow = pickerContainer.getChildAt(0) as Button
        val btnPickerDone = dialog.findViewById<Button>(R.id.btn_chat_picker_done)
        val centerSoftkey = dialog.findViewById<TextView>(R.id.tv_softkey_center)

        assertEquals(firstChatRow, dialog.currentFocus)
        assertEquals("Toggle", centerSoftkey.text.toString())

        btnPickerDone.requestFocus()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(btnPickerDone, dialog.currentFocus)
        assertEquals("Done", centerSoftkey.text.toString())

        firstChatRow.requestFocus()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(firstChatRow, dialog.currentFocus)
        assertEquals("Toggle", centerSoftkey.text.toString())

        // Focus Done again and press Center softkey to confirm
        btnPickerDone.requestFocus()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("Done", centerSoftkey.text.toString())
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)))
        shadowOf(Looper.getMainLooper()).idle()
        assertNotNull("Center softkey on Done should open KeypadTextDialog", ShadowDialog.getLatestDialog() as? KeypadTextDialog)

        dialog.dismiss()
    }
}
