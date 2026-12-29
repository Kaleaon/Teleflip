// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.app.Application
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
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
import com.teleflip.app.model.MessageSecondaryMetadata
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
        // Robolectric's application context does not carry the manifest
        // theme; without it dialog inflation throws
        // UnsupportedOperationException at show() (CI #2099: the 3 direct-dialog
        // tests). Same setTheme every other dialog test does.
        context.setTheme(R.style.Theme_TeleFlip)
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
                secondaryMetadata =
                    MessageSecondaryMetadata(
                        checklistTitle = "Weekend Groceries",
                        checklistTasks =
                            listOf(
                                ChecklistTask(10, "Buy milk", isDone = true),
                                ChecklistTask(20, "Coffee beans", isDone = false),
                            ),
                        checklistOthersCanAddTasks = true,
                        checklistOthersCanMarkTasksAsDone = true,
                    ),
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
            initialMsg.withSecondaryMetadata {
                it.copy(
                    checklistTasks =
                        listOf(
                            ChecklistTask(10, "Buy milk", isDone = true),
                            ChecklistTask(20, "Coffee beans", isDone = true),
                        ),
                )
            }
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
            ).withSecondaryMetadata {
                it.copy(
                    checklistOthersCanAddTasks = false,
                    checklistCanAddTasks = false,
                    checklistOthersCanMarkTasksAsDone = false,
                    checklistCanMarkTasksAsDone = false,
                )
            }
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

    @Test
    fun testChecklistDialogPerFieldModeBadgesHideOnButtonsAndStep2AndRestoreOnBack() {
        val dialog = ChecklistDialog(context) { _, _, _, _ -> }
        dialog.show()

        val livTitle = dialog.findViewById<LabeledInputView>(R.id.liv_checklist_title)
        val livTask1 = dialog.findViewById<LabeledInputView>(R.id.liv_checklist_task1)
        val livTask2 = dialog.findViewById<LabeledInputView>(R.id.liv_checklist_task2)
        val livTask3 = dialog.findViewById<LabeledInputView>(R.id.liv_checklist_task3)
        val livTask4 = dialog.findViewById<LabeledInputView>(R.id.liv_checklist_task4)
        val allInputs = listOf(livTitle, livTask1, livTask2, livTask3, livTask4)
        val btnNext = dialog.findViewById<Button>(R.id.btn_checklist_next)
        val btnBack = dialog.findViewById<Button>(R.id.btn_checklist_back)

        // Initially title is focused -> only title mode badge is visible
        assertTrue(livTitle.editText.isFocused)
        assertEquals(View.VISIBLE, livTitle.modeView.visibility)
        assertEquals(View.GONE, livTask1.modeView.visibility)
        assertEquals(View.GONE, livTask2.modeView.visibility)
        assertEquals(View.GONE, livTask3.modeView.visibility)
        assertEquals(View.GONE, livTask4.modeView.visibility)

        // Moving focus to task 1 moves the visible mode badge to task 1
        livTask1.editText.requestFocus()
        assertEquals(View.GONE, livTitle.modeView.visibility)
        assertEquals(View.VISIBLE, livTask1.modeView.visibility)

        // Moving focus to a Step 1 button hides all mode badges
        btnNext.requestFocus()
        allInputs.forEach { assertEquals(View.GONE, it.modeView.visibility) }

        // Advancing to Step 2 keeps all mode badges hidden
        livTitle.editText.setText("Weekend Groceries")
        livTask1.editText.setText("Buy milk")
        btnNext.performClick()
        assertEquals(View.VISIBLE, dialog.findViewById<LinearLayout>(R.id.layout_checklist_step2).visibility)
        allInputs.forEach { assertEquals(View.GONE, it.modeView.visibility) }

        // Returning to Step 1 refocuses title and restores only its mode badge
        btnBack.performClick()
        assertEquals(View.VISIBLE, dialog.findViewById<LinearLayout>(R.id.layout_checklist_step1).visibility)
        assertTrue(livTitle.editText.isFocused)
        assertEquals(View.VISIBLE, livTitle.modeView.visibility)
        assertEquals(View.GONE, livTask1.modeView.visibility)
        dialog.dismiss()
    }

    @Test
    fun testChecklistDialogMatchParentSizingAndStepScrollResets() {
        val dialog = ChecklistDialog(context) { _, _, _, _ -> }
        dialog.show()

        assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, dialog.window?.attributes?.width)
        assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, dialog.window?.attributes?.height)

        val scrollView = dialog.findViewById<ScrollView>(R.id.scroll_checklist_content)
        assertNotNull(scrollView)
        val rootLayout = scrollView.parent as View
        assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, rootLayout.layoutParams.height)

        val livTitle = dialog.findViewById<LabeledInputView>(R.id.liv_checklist_title)
        val livTask1 = dialog.findViewById<LabeledInputView>(R.id.liv_checklist_task1)
        val btnNext = dialog.findViewById<Button>(R.id.btn_checklist_next)
        val btnBack = dialog.findViewById<Button>(R.id.btn_checklist_back)

        livTitle.editText.setText("Trip Packing")
        livTask1.editText.setText("Charger")

        val scrollContent = scrollView.getChildAt(0)
        scrollView.layout(0, 0, 240, 260)
        scrollContent.layout(0, 0, 240, 600)

        scrollView.scrollTo(0, 120)
        assertEquals(120, scrollView.scrollY)
        btnNext.performClick()
        assertEquals(0, scrollView.scrollY)

        scrollView.scrollTo(0, 80)
        assertEquals(80, scrollView.scrollY)
        btnBack.performClick()
        assertEquals(0, scrollView.scrollY)
        dialog.dismiss()
    }

    @Test
    fun testShowChecklistMenuContextualCenterSoftkeyLabelsAndLiveRefresh() {
        val activity = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume().visible().get()
        activity.setTheme(R.style.Theme_TeleFlip)
        val tm = mock(TelegramManager::class.java)
        val writableMsg =
            MessageModel(
                id = 600L,
                chatId = 42L,
                senderName = "Alice",
                text = "",
                time = "12:00",
                isOutbound = false,
                mediaType = MediaType.CHECKLIST,
                secondaryMetadata =
                    MessageSecondaryMetadata(
                        checklistTitle = "Weekend Groceries",
                        checklistTasks =
                            listOf(
                                ChecklistTask(1, "Buy milk", isDone = false),
                                ChecklistTask(2, "Coffee beans", isDone = true),
                            ),
                        checklistOthersCanAddTasks = true,
                        checklistOthersCanMarkTasksAsDone = true,
                    ),
            )
        val messagesFlow = MutableStateFlow(mapOf(42L to listOf(writableMsg)))
        `when`(tm.messages).thenReturn(messagesFlow)

        val actions =
            MediaMessageActions(
                activity = activity,
                telegramManager = tm,
                notify = { _, _ -> },
                commitInputEngines = {},
                saveMessageToDevice = {},
                requestVideoNotePermissions = {},
            )

        val dialog = actions.showChecklistMenu(writableMsg)
        shadowOf(activity.mainLooper).idle()

        val tvCenter = dialog.findViewById<TextView>(R.id.tv_softkey_center)
        val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)
        assertEquals("Toggle", tvCenter.text.toString())

        // Focus "+ Add Task" row -> center softkey switches to "Add"
        val addRow = rv.findViewHolderForAdapterPosition(2)?.itemView
        assertNotNull(addRow)
        addRow!!.requestFocus()
        assertEquals("Add", tvCenter.text.toString())

        // Focus task row 1 -> center softkey returns to "Toggle"
        val secondTaskRow = rv.findViewHolderForAdapterPosition(1)?.itemView
        assertNotNull(secondTaskRow)
        secondTaskRow!!.requestFocus()
        assertEquals("Toggle", tvCenter.text.toString())

        // Live permission update removes marking permission while preserving focus -> center softkey becomes "Select"
        val readOnlyUpdate =
            writableMsg.withSecondaryMetadata {
                it.copy(
                    checklistOthersCanMarkTasksAsDone = false,
                    checklistCanMarkTasksAsDone = false,
                )
            }
        messagesFlow.value = mapOf(42L to listOf(readOnlyUpdate))
        shadowOf(activity.mainLooper).idle()
        assertEquals("Select", tvCenter.text.toString())
        dialog.dismiss()

        // Initially read-only checklist shows "Select" instead of "Toggle"
        val readOnlyMsg =
            writableMsg.copy(
                id = 601L,
            ).withSecondaryMetadata {
                it.copy(
                    checklistOthersCanAddTasks = false,
                    checklistCanAddTasks = false,
                    checklistOthersCanMarkTasksAsDone = false,
                    checklistCanMarkTasksAsDone = false,
                )
            }
        val readOnlyDialog = actions.showChecklistMenu(readOnlyMsg)
        shadowOf(activity.mainLooper).idle()
        assertEquals("Select", readOnlyDialog.findViewById<TextView>(R.id.tv_softkey_center).text.toString())
        readOnlyDialog.dismiss()
    }
}
