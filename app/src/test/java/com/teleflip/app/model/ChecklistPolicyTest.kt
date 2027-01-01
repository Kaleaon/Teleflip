// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class ChecklistPolicyTest {
    private fun checklistMsg(
        isOutbound: Boolean = false,
        title: String = "Weekend Groceries",
        tasks: List<ChecklistTask> =
            listOf(
                ChecklistTask(1, "Buy milk", isDone = true),
                ChecklistTask(2, "Fresh bread", isDone = true),
                ChecklistTask(3, "Coffee beans", isDone = false),
                ChecklistTask(4, "Apples", isDone = false),
            ),
        othersCanAdd: Boolean = false,
        canAdd: Boolean = false,
        othersCanMark: Boolean = false,
        canMark: Boolean = false,
    ): MessageModel =
        MessageModel(
            id = 100L,
            chatId = 200L,
            senderName = "Alice",
            text = "",
            time = "10:00",
            isOutbound = isOutbound,
            mediaType = MediaType.CHECKLIST,
            secondaryMetadata =
                MessageSecondaryMetadata(
                    checklistTitle = title,
                    checklistTasks = tasks,
                    checklistOthersCanAddTasks = othersCanAdd,
                    checklistCanAddTasks = canAdd,
                    checklistOthersCanMarkTasksAsDone = othersCanMark,
                    checklistCanMarkTasksAsDone = canMark,
                ).orNullIfEmpty(),
        )

    @Test
    fun testPermissionGatingForAuthorCollaboratorAndRestricted() {
        val restricted = checklistMsg(isOutbound = false, othersCanAdd = false, othersCanMark = false)
        assertFalse(ChecklistPolicy.canMarkTasksAsDone(restricted))
        assertFalse(ChecklistPolicy.canAddTasks(restricted))

        val author = checklistMsg(isOutbound = true, othersCanAdd = false, othersCanMark = false)
        assertTrue(ChecklistPolicy.canMarkTasksAsDone(author))
        assertTrue(ChecklistPolicy.canAddTasks(author))

        val collaborator = checklistMsg(isOutbound = false, othersCanAdd = true, othersCanMark = true)
        assertTrue(ChecklistPolicy.canMarkTasksAsDone(collaborator))
        assertTrue(ChecklistPolicy.canAddTasks(collaborator))

        val tdlibGranted = checklistMsg(isOutbound = false, canAdd = true, canMark = true)
        assertTrue(ChecklistPolicy.canMarkTasksAsDone(tdlibGranted))
        assertTrue(ChecklistPolicy.canAddTasks(tdlibGranted))
    }

    @Test
    fun testNextTaskIdAdvancesPastHighestExistingId() {
        assertEquals(1, ChecklistPolicy.nextTaskId(emptyList()))
        val tasks = listOf(ChecklistTask(2, "A"), ChecklistTask(7, "B"), ChecklistTask(4, "C"))
        assertEquals(8, ChecklistPolicy.nextTaskId(tasks))
    }

    @Test
    fun testFormattingForMenuAndBubble() {
        val msg = checklistMsg()
        assertEquals("Weekend Groceries • 2/4 done", ChecklistPolicy.menuTitle(msg))
        assertEquals("☑️ [Checklist • 2/4 done • Tasks]", ChecklistPolicy.formatBubbleBadge(msg))
        assertEquals(
            "Weekend Groceries\n☑ Buy milk\n☑ Fresh bread\n☐ Coffee beans\n☐ Apples",
            ChecklistPolicy.formatBubbleBody(msg),
        )
    }

    @Test
    fun testDoneTaskNamesCompletionDateOnlyWhenKnown() {
        val utc = TimeZone.getTimeZone("UTC")
        // 2026-12-23 12:00 UTC.
        val done = ChecklistTask(1, "Buy milk", isDone = true, completionDateSeconds = 1798027200)
        assertEquals("☑ Buy milk · done Dec 23", ChecklistPolicy.taskRowLabel(done, utc))
        val unknown = ChecklistTask(1, "Buy milk", isDone = true)
        assertEquals("☑ Buy milk", ChecklistPolicy.taskRowLabel(unknown, utc))
        val open = ChecklistTask(1, "Buy milk", isDone = false, completionDateSeconds = 1798027200)
        assertEquals("☐ Buy milk", ChecklistPolicy.taskRowLabel(open, utc))
    }

    @Test
    fun testValidationRejectsBlankTitleOrEmptyTasks() {
        assertEquals("Title cannot be empty", ChecklistPolicy.validateCreation("  ", listOf("Milk")))
        assertEquals("At least 1 task required", ChecklistPolicy.validateCreation("Groceries", listOf("  ", "")))
        assertNull(ChecklistPolicy.validateCreation("Groceries", listOf("Milk")))
    }
}
