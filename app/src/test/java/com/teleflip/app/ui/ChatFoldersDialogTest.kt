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
}
