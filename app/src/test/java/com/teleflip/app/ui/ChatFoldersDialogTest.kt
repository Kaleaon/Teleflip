// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowDialog
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(AndroidJUnit4::class)
@LooperMode(LooperMode.Mode.PAUSED)
class ChatFoldersDialogTest {
    private lateinit var activity: MainActivity
    private lateinit var telegramManager: TelegramManager
    private lateinit var mockClient: Client
    private val sentQueries = CopyOnWriteArrayList<TdApi.Function<*>>()

    @Before
    fun setUp() {
        activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        mockClient = mock(Client::class.java)
        sentQueries.clear()
        doAnswer { invocation ->
            val query = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler?>(1)
            sentQueries.add(query)
            when (query) {
                is TdApi.CreateChatFolder ->
                    handler?.onResult(
                        TdApi.ChatFolderInfo(10, query.folder.name, query.folder.icon, query.folder.colorId, false, false),
                    )
                is TdApi.EditChatFolder ->
                    handler?.onResult(
                        TdApi.ChatFolderInfo(query.chatFolderId, query.folder.name, query.folder.icon, query.folder.colorId, false, false),
                    )
                is TdApi.GetChatFolder -> handler?.onResult(TdApi.Error(404, "skip"))
                is TdApi.GetChats -> handler?.onResult(TdApi.Chats(0, longArrayOf()))
                else -> handler?.onResult(TdApi.Ok())
            }
            null
        }.`when`(mockClient).send(any(), any())

        telegramManager =
            TelegramManager(activity).apply {
                setTdClientForTesting(mockClient)
                setChatsForTesting(
                    listOf(
                        ChatModel(101L, "Alice", "hi", "12:00", 1, ChatType.DIRECT, "A"),
                        ChatModel(102L, "Dev Group", "yo", "12:01", 0, ChatType.GROUP, "DG"),
                    ),
                )
                setChatFoldersForTesting(
                    listOf(
                        ChatFolderModel(1, "Work", rules = ChatFolderRules(includeGroups = true)),
                        ChatFolderModel(2, "News", rules = ChatFolderRules(includeChannels = true)),
                    ),
                )
            }
    }

    @Test
    fun dismissingFolderManagerRestoresFocusToOpeningView() {
        val opener =
            Button(activity).apply {
                id = View.generateViewId()
                isFocusable = true
                isFocusableInTouchMode = true
            }
        activity.findViewById<FrameLayout>(R.id.main_container).addView(opener)
        opener.requestFocus()
        shadowOf(Looper.getMainLooper()).idle()

        val dialog = ChatFoldersDialog(activity, telegramManager)
        dialog.show()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(opener, activity.savedFocusView)

        dialog.dismiss()
        shadowOf(Looper.getMainLooper()).idle()

        assertTrue("Opening view must regain focus when dialog dismisses", opener.hasFocus())
    }

    @Test
    fun createFolderWithMultiTapKeypadCommitsPendingCharacterBeforeSave() {
        val dialog = ChatFoldersDialog(activity, telegramManager, timeoutMs = 5000L, startInCreateMode = true)
        dialog.show()
        shadowOf(Looper.getMainLooper()).idle()

        val titleField = dialog.findViewById<LabeledInputView>(R.id.liv_folder_title).editText
        titleField.requestFocus()
        // Press KEYCODE_2 once -> pending multi-tap character 'a'/'A' before timeout elapses
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_2))

        // Toggle Groups inclusion and Exclude Muted rule
        dialog.findViewById<Button>(R.id.btn_rule_groups).performClick()
        dialog.findViewById<Button>(R.id.btn_rule_exclude_muted).performClick()

        // Save immediately while multi-tap character is still pending
        dialog.findViewById<Button>(R.id.btn_folder_save).performClick()
        Thread.sleep(250)
        shadowOf(Looper.getMainLooper()).idle()

        val createCall = sentQueries.filterIsInstance<TdApi.CreateChatFolder>().firstOrNull()
        assertTrue("CreateChatFolder should be sent with committed keypad title", createCall != null)
        assertEquals(1, createCall?.folder?.name?.text?.text?.length)
        assertTrue(createCall?.folder?.includeGroups == true)
        assertTrue(createCall?.folder?.excludeMuted == true)
    }

    @Test
    fun listModeShowsSyncedFoldersAndSupportsReorderAndDelete() {
        val dialog = ChatFoldersDialog(activity, telegramManager)
        dialog.show()
        shadowOf(Looper.getMainLooper()).idle()

        val container = dialog.findViewById<LinearLayout>(R.id.layout_folders_container)
        assertEquals(2, container.childCount)

        val secondCard = container.getChildAt(1) as LinearLayout
        val secondActions = secondCard.getChildAt(1) as LinearLayout
        val moveUpBtn = secondActions.getChildAt(0) as Button
        moveUpBtn.performClick()
        Thread.sleep(250)
        shadowOf(Looper.getMainLooper()).idle()

        val reorderReq = sentQueries.filterIsInstance<TdApi.ReorderChatFolders>().firstOrNull()
        assertEquals(listOf(2, 1), reorderReq?.chatFolderIds?.toList())

        // Pressing Delete opens DestructiveActionDialog with focus on Cancel and makes no TDLib call yet
        val firstCard = container.getChildAt(0) as LinearLayout
        val firstActions = firstCard.getChildAt(1) as LinearLayout
        val deleteBtn = firstActions.getChildAt(2) as Button
        deleteBtn.performClick()
        shadowOf(Looper.getMainLooper()).idle()

        val confirmDialog = ShadowDialog.getLatestDialog() as DestructiveActionDialog
        assertTrue(confirmDialog.isShowing)
        assertTrue(
            "Cancel button must have initial focus on DestructiveActionDialog",
            confirmDialog.findViewById<Button>(R.id.btn_destructive_cancel).hasFocus(),
        )
        assertTrue("No DeleteChatFolder should be sent before confirmation", sentQueries.filterIsInstance<TdApi.DeleteChatFolder>().isEmpty())

        // Confirming deletion in standalone mode sends DeleteChatFolder with empty leaveChatIds
        confirmDialog.findViewById<Button>(R.id.btn_destructive_confirm).performClick()
        Thread.sleep(250)
        shadowOf(Looper.getMainLooper()).idle()

        val deleteReq = sentQueries.filterIsInstance<TdApi.DeleteChatFolder>().firstOrNull()
        assertEquals(2, deleteReq?.chatFolderId)
        assertEquals(0, deleteReq?.leaveChatIds?.size)
        assertEquals(1, telegramManager.chatFolders.value.size)

        dialog.dismiss()
    }

    @Test
    fun listModeDeleteCancelMakesNoTdlibCallAndConfirmDismissesForUndo() {
        val requestedDeletes = mutableListOf<Pair<Int, String>>()
        val dialog =
            ChatFoldersDialog(
                context = activity,
                telegramManager = telegramManager,
                onRequestDeleteFolder = { id, title -> requestedDeletes.add(id to title) },
            )
        dialog.show()
        shadowOf(Looper.getMainLooper()).idle()

        val container = dialog.findViewById<LinearLayout>(R.id.layout_folders_container)
        val firstCard = container.getChildAt(0) as LinearLayout
        val firstActions = firstCard.getChildAt(1) as LinearLayout
        val deleteBtn = firstActions.getChildAt(2) as Button

        // Open confirmation and cancel
        deleteBtn.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val firstConfirm = ShadowDialog.getLatestDialog() as DestructiveActionDialog
        assertTrue(firstConfirm.findViewById<Button>(R.id.btn_destructive_cancel).hasFocus())
        firstConfirm.findViewById<Button>(R.id.btn_destructive_cancel).performClick()
        shadowOf(Looper.getMainLooper()).idle()

        assertTrue("Cancelling must not schedule deletion", requestedDeletes.isEmpty())
        assertTrue("Cancelling must not send DeleteChatFolder", sentQueries.filterIsInstance<TdApi.DeleteChatFolder>().isEmpty())
        assertTrue("Folder dialog must stay open after cancel", dialog.isShowing)

        // Open confirmation again and confirm
        deleteBtn.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val secondConfirm = ShadowDialog.getLatestDialog() as DestructiveActionDialog
        secondConfirm.findViewById<Button>(R.id.btn_destructive_confirm).performClick()
        shadowOf(Looper.getMainLooper()).idle()

        assertFalse("Confirming with undo callback must dismiss ChatFoldersDialog", dialog.isShowing)
        assertEquals(listOf(1 to "Work"), requestedDeletes)
        assertTrue("TDLib delete must wait for undo expiry", sentQueries.filterIsInstance<TdApi.DeleteChatFolder>().isEmpty())
    }

    @Test
    fun editorModeDeleteRequiresConfirmationAndSchedulesUndoOnConfirm() {
        val requestedDeletes = mutableListOf<Pair<Int, String>>()
        val dialog =
            ChatFoldersDialog(
                context = activity,
                telegramManager = telegramManager,
                onRequestDeleteFolder = { id, title -> requestedDeletes.add(id to title) },
            )
        dialog.show()
        shadowOf(Looper.getMainLooper()).idle()

        // Open first folder in editor mode
        val container = dialog.findViewById<LinearLayout>(R.id.layout_folders_container)
        val firstCard = container.getChildAt(0) as LinearLayout
        val editBtn = firstCard.getChildAt(0) as Button
        editBtn.performClick()
        shadowOf(Looper.getMainLooper()).idle()

        val editorDeleteBtn = dialog.findViewById<Button>(R.id.btn_folder_delete)
        assertEquals(View.VISIBLE, editorDeleteBtn.visibility)

        // Click Delete in editor -> Cancel
        editorDeleteBtn.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val firstConfirm = ShadowDialog.getLatestDialog() as DestructiveActionDialog
        assertTrue(firstConfirm.findViewById<Button>(R.id.btn_destructive_cancel).hasFocus())
        firstConfirm.findViewById<Button>(R.id.btn_destructive_cancel).performClick()
        shadowOf(Looper.getMainLooper()).idle()

        assertTrue(requestedDeletes.isEmpty())
        assertTrue(sentQueries.filterIsInstance<TdApi.DeleteChatFolder>().isEmpty())
        assertTrue(dialog.isShowing)

        // Click Delete in editor -> Confirm
        editorDeleteBtn.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val secondConfirm = ShadowDialog.getLatestDialog() as DestructiveActionDialog
        secondConfirm.findViewById<Button>(R.id.btn_destructive_confirm).performClick()
        shadowOf(Looper.getMainLooper()).idle()

        assertFalse(dialog.isShowing)
        assertEquals(listOf(1 to "Work"), requestedDeletes)
        assertTrue(sentQueries.filterIsInstance<TdApi.DeleteChatFolder>().isEmpty())
    }

    @Test
    fun editorShowsValidationErrorWhenSavingEmptyFolder() {
        val dialog = ChatFoldersDialog(activity, telegramManager, startInCreateMode = true)
        dialog.show()
        shadowOf(Looper.getMainLooper()).idle()

        dialog.findViewById<Button>(R.id.btn_folder_save).performClick()
        val errorTv = dialog.findViewById<TextView>(R.id.tv_folder_error)
        assertEquals(View.VISIBLE, errorTv.visibility)
        assertTrue(errorTv.text.toString().isNotBlank())
        dialog.dismiss()
    }

    private fun folderRowControls(
        dialog: ChatFoldersDialog,
        rowIndex: Int,
    ): List<Button> {
        val container = dialog.findViewById<LinearLayout>(R.id.layout_folders_container)
        val card = container.getChildAt(rowIndex) as LinearLayout
        val editBtn = card.getChildAt(0) as Button
        val actions = card.getChildAt(1) as LinearLayout
        val upBtn = actions.getChildAt(0) as Button
        val downBtn = actions.getChildAt(1) as Button
        val delBtn = actions.getChildAt(2) as Button
        return listOf(editBtn, upBtn, downBtn, delBtn)
    }

    @Test
    fun reorderTracksMovedFolderFocusAcrossMiddleAndBoundariesWithCenterSoftkey() {
        telegramManager.setChatFoldersForTesting(
            listOf(
                ChatFolderModel(1, "Work", rules = ChatFolderRules(includeGroups = true)),
                ChatFolderModel(2, "News", rules = ChatFolderRules(includeChannels = true)),
                ChatFolderModel(3, "Personal", rules = ChatFolderRules(includeContacts = true)),
            ),
        )
        val dialog = ChatFoldersDialog(activity, telegramManager)
        dialog.show()
        shadowOf(Looper.getMainLooper()).idle()

        // Move bottom folder ("Personal", index 2) UP to middle (index 1) -> keeps focus on Up button
        val (_, initialUpBtn, _, _) = folderRowControls(dialog, 2)
        initialUpBtn.requestFocus()
        initialUpBtn.performClick()
        Thread.sleep(250)
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(listOf(1, 3, 2), telegramManager.chatFolders.value.map { it.id })
        val (_, midUpBtn, _, _) = folderRowControls(dialog, 1)
        assertEquals("Middle move up should keep focus on moved folder's Up button", midUpBtn, dialog.currentFocus)

        // Press Center softkey to move "Personal" UP again to index 0 (top boundary) -> falls back to Down button
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)))
        Thread.sleep(250)
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(listOf(3, 1, 2), telegramManager.chatFolders.value.map { it.id })
        val (_, topUpBtn, topDownBtn, _) = folderRowControls(dialog, 0)
        assertFalse(topUpBtn.isEnabled)
        assertEquals("Top boundary should fall back focus to moved folder's Down button", topDownBtn, dialog.currentFocus)

        // Press Center softkey to move "Personal" DOWN to index 1 (middle) -> keeps focus on Down button
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)))
        Thread.sleep(250)
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(listOf(1, 3, 2), telegramManager.chatFolders.value.map { it.id })
        val (_, _, midDownBtn, _) = folderRowControls(dialog, 1)
        assertEquals("Middle move down should keep focus on moved folder's Down button", midDownBtn, dialog.currentFocus)

        // Press Center softkey to move "Personal" DOWN to index 2 (bottom boundary) -> falls back to Up button
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)))
        Thread.sleep(250)
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(listOf(1, 2, 3), telegramManager.chatFolders.value.map { it.id })
        val (_, bottomUpBtn, bottomDownBtn, _) = folderRowControls(dialog, 2)
        assertFalse(bottomDownBtn.isEnabled)
        assertEquals("Bottom boundary should fall back focus to moved folder's Up button", bottomUpBtn, dialog.currentFocus)

        dialog.dismiss()
    }

    @Test
    fun standaloneDeleteRestoresFocusToAdjacentEditOrNewFolderAndCenterSoftkeyWorks() {
        telegramManager.setChatFoldersForTesting(
            listOf(
                ChatFolderModel(1, "Work", rules = ChatFolderRules(includeGroups = true)),
                ChatFolderModel(2, "News", rules = ChatFolderRules(includeChannels = true)),
                ChatFolderModel(3, "Personal", rules = ChatFolderRules(includeContacts = true)),
            ),
        )
        val dialog = ChatFoldersDialog(activity, telegramManager)
        dialog.show()
        shadowOf(Looper.getMainLooper()).idle()

        // Delete middle row (index 1 -> "News") -> focuses adjacent row at index 1 ("Personal") editBtn
        val (_, _, _, midDelBtn) = folderRowControls(dialog, 1)
        midDelBtn.requestFocus()
        midDelBtn.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        (ShadowDialog.getLatestDialog() as DestructiveActionDialog)
            .findViewById<Button>(R.id.btn_destructive_confirm)
            .performClick()
        Thread.sleep(250)
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(listOf(1, 3), telegramManager.chatFolders.value.map { it.id })
        val (adjacentEditBtn, _, _, lastDelBtn) = folderRowControls(dialog, 1)
        assertEquals("Deleting middle row should focus replacement row's edit button", adjacentEditBtn, dialog.currentFocus)

        // Delete last row (index 1 -> "Personal") -> clamps focus to index 0 ("Work") editBtn
        lastDelBtn.requestFocus()
        lastDelBtn.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        (ShadowDialog.getLatestDialog() as DestructiveActionDialog)
            .findViewById<Button>(R.id.btn_destructive_confirm)
            .performClick()
        Thread.sleep(250)
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(listOf(1), telegramManager.chatFolders.value.map { it.id })
        val (onlyEditBtn, _, _, onlyDelBtn) = folderRowControls(dialog, 0)
        assertEquals("Deleting last row should clamp focus to remaining row's edit button", onlyEditBtn, dialog.currentFocus)

        // Delete final row (index 0 -> "Work") -> empty list falls back to btn_folder_new
        onlyDelBtn.requestFocus()
        onlyDelBtn.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        (ShadowDialog.getLatestDialog() as DestructiveActionDialog)
            .findViewById<Button>(R.id.btn_destructive_confirm)
            .performClick()
        Thread.sleep(250)
        shadowOf(Looper.getMainLooper()).idle()

        assertTrue(telegramManager.chatFolders.value.isEmpty())
        val btnNewFolder = dialog.findViewById<Button>(R.id.btn_folder_new)
        assertEquals("Deleting final folder should focus btn_folder_new", btnNewFolder, dialog.currentFocus)

        // Center softkey on btn_folder_new should open the New Folder editor
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(View.VISIBLE, dialog.findViewById<View>(R.id.layout_folder_editor_section).visibility)

        dialog.dismiss()
    }
}
