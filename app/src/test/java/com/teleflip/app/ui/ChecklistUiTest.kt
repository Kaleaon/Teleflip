// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.app.Application
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.ChecklistTask
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

@RunWith(AndroidJUnit4::class)
@Config(sdk = [33])
class ChecklistUiTest {
    private lateinit var context: Application

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @Test
    fun testChecklistDialogValidatesTitleAndTasksAndCompletesTwoSteps() {
        var submittedTitle = ""
        var submittedTasks = emptyList<String>()
        var submittedOthersAdd = true
        var submittedOthersMark = true

        val dialog =
            ChecklistDialog(context) { title, tasks, othersCanAdd, othersCanMark ->
                submittedTitle = title
                submittedTasks = tasks
                submittedOthersAdd = othersCanAdd
                submittedOthersMark = othersCanMark
            }
        dialog.show()

        val etTitle = dialog.findViewById<LabeledInputView>(R.id.liv_checklist_title).editText
        val etTask1 = dialog.findViewById<LabeledInputView>(R.id.liv_checklist_task1).editText
        val etTask2 = dialog.findViewById<LabeledInputView>(R.id.liv_checklist_task2).editText
        val btnNext = dialog.findViewById<Button>(R.id.btn_checklist_next)
        val tvError = dialog.findViewById<TextView>(R.id.tv_checklist_error)

        // Missing title shows inline error
        btnNext.performClick()
        assertEquals(View.VISIBLE, tvError.visibility)
        assertEquals("Title cannot be empty", tvError.text.toString())

        // Missing tasks shows inline error
        etTitle.setText("Weekend Groceries")
        btnNext.performClick()
        assertEquals(View.VISIBLE, tvError.visibility)
        assertEquals("At least 1 task required", tvError.text.toString())

        // Valid step 1 advances to step 2
        etTask1.setText("Buy milk")
        etTask2.setText("Coffee beans")
        btnNext.performClick()
        assertEquals(View.GONE, dialog.findViewById<LinearLayout>(R.id.layout_checklist_step1).visibility)
        assertEquals(View.VISIBLE, dialog.findViewById<LinearLayout>(R.id.layout_checklist_step2).visibility)

        // Toggle permissions and submit
        val btnOthersMark = dialog.findViewById<Button>(R.id.btn_checklist_others_mark_toggle)
        val btnOthersAdd = dialog.findViewById<Button>(R.id.btn_checklist_others_add_toggle)
        btnOthersAdd.performClick()
        assertEquals("☐ Others Can Add Tasks: OFF", btnOthersAdd.text.toString())
        assertEquals("☑ Others Can Mark Done: ON", btnOthersMark.text.toString())

        dialog.findViewById<Button>(R.id.btn_checklist_submit).performClick()
        assertEquals("Weekend Groceries", submittedTitle)
        assertEquals(listOf("Buy milk", "Coffee beans"), submittedTasks)
        assertFalse(submittedOthersAdd)
        assertTrue(submittedOthersMark)
    }

    @Test
    fun testNonPremiumUserGetsImmediateToastWhenCreatingChecklist() {
        val activity = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume().get()
        val tm = mock(TelegramManager::class.java)
        `when`(tm.currentUserIsPremium).thenReturn(false)
        val toasts = mutableListOf<Pair<String, Boolean>>()
        val host = mock(SendOptionsHost::class.java)
        val dialogs =
            SendOptionsDialogs(
                activity = activity,
                telegramManager = tm,
                notify = { msg, isErr -> toasts.add(msg to isErr) },
                commitInputEngines = {},
                host = host,
            )
        val chat =
            ChatModel(
                id = 42L,
                title = "Family Chat",
                lastMessage = "",
                time = "12:00",
                unreadCount = 0,
                chatType = ChatType.GROUP,
                avatarLetters = "FC",
            )

        dialogs.showCreateChecklistDialog(chat)

        assertEquals(listOf("Creating checklists requires Telegram Premium" to true), toasts)
        assertFalse(ShadowDialog.getLatestDialog() is ChecklistDialog)
    }

    @Test
    fun testShowChecklistMenuTogglesTasksHidesAddWhenRestrictedAndLiveRefreshes() {
        val activity = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume().visible().get()
        val tm = mock(TelegramManager::class.java)
        val initialMsg =
            MessageModel(
                id = 500L,
                chatId = 42L,
                senderName = "Alice",
                text = "",
                time = "12:00",
                isOutbound = false,
                mediaType = MediaType.CHECKLIST,
                checklistTitle = "Weekend Groceries",
                checklistTasks =
                    listOf(
                        ChecklistTask(10, "Buy milk", isDone = true),
                        ChecklistTask(20, "Coffee beans", isDone = false),
                    ),
                checklistOthersCanAddTasks = true,
                checklistOthersCanMarkTasksAsDone = true,
            )
        val messagesFlow = MutableStateFlow(mapOf(42L to listOf(initialMsg)))
        `when`(tm.messages).thenReturn(messagesFlow)
        val toasts = mutableListOf<Pair<String, Boolean>>()

        val actions =
            MediaMessageActions(
                activity = activity,
                telegramManager = tm,
                notify = { msg, isErr -> toasts.add(msg to isErr) },
                commitInputEngines = {},
                saveMessageToDevice = {},
                requestVideoNotePermissions = {},
            )

        val dialog = actions.showChecklistMenu(initialMsg)
        shadowOf(activity.mainLooper).idle()

        val tvTitle = dialog.findViewById<TextView>(R.id.tv_menu_title)
        val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)
        assertEquals("Weekend Groceries • 1/2 done", tvTitle.text.toString())
        assertEquals(3, rv.adapter?.itemCount)

        // Pressing key 2 toggles task 20 (currently unchecked -> markedAsDoneTaskIds = [20])
        dialog.onKeyDown(KeyEvent.KEYCODE_2, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))
        val doneCaptor = ArgumentCaptor.forClass(IntArray::class.java)
        val notDoneCaptor = ArgumentCaptor.forClass(IntArray::class.java)
        verify(tm).markChecklistTasksAsDone(
            chatId = org.mockito.ArgumentMatchers.eq(42L),
            messageId = org.mockito.ArgumentMatchers.eq(500L),
            markedAsDoneTaskIds = doneCaptor.capture() ?: intArrayOf(),
            markedAsNotDoneTaskIds = notDoneCaptor.capture() ?: intArrayOf(),
        )
        assertArrayEquals(intArrayOf(20), doneCaptor.value)
        assertEquals(0, notDoneCaptor.value.size)

        // Live update refreshes header without dismissing dialog
        val updatedMsg =
            initialMsg.copy(
                checklistTasks =
                    listOf(
                        ChecklistTask(10, "Buy milk", isDone = true),
                        ChecklistTask(20, "Coffee beans", isDone = true),
                    ),
            )
        messagesFlow.value = mapOf(42L to listOf(updatedMsg))
        shadowOf(activity.mainLooper).idle()
        assertTrue(dialog.isShowing)
        assertEquals("Weekend Groceries • 2/2 done", tvTitle.text.toString())
        dialog.dismiss()

        // Restricted checklist hides "+ Add Task" and shows toast instead of calling TDLib
        val restrictedMsg =
            initialMsg.copy(
                id = 501L,
                isOutbound = false,
                checklistOthersCanAddTasks = false,
                checklistCanAddTasks = false,
                checklistOthersCanMarkTasksAsDone = false,
                checklistCanMarkTasksAsDone = false,
            )
        val restrictedDialog = actions.showChecklistMenu(restrictedMsg)
        shadowOf(activity.mainLooper).idle()
        assertEquals(2, restrictedDialog.findViewById<RecyclerView>(R.id.rv_menu_options).adapter?.itemCount)

        restrictedDialog.onKeyDown(KeyEvent.KEYCODE_1, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1))
        verify(tm, never()).markChecklistTasksAsDone(
            chatId = org.mockito.ArgumentMatchers.eq(42L),
            messageId = org.mockito.ArgumentMatchers.eq(501L),
            markedAsDoneTaskIds = org.mockito.ArgumentMatchers.any() ?: intArrayOf(),
            markedAsNotDoneTaskIds = org.mockito.ArgumentMatchers.any() ?: intArrayOf(),
        )
        assertEquals("Only the checklist creator can mark tasks done", toasts.last().first)
        restrictedDialog.dismiss()
    }
}
