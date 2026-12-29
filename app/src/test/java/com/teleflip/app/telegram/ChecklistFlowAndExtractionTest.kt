// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.ChecklistTask
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageSecondaryMetadata
import com.teleflip.app.model.resolveForTest
import kotlinx.coroutines.flow.MutableStateFlow
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.ArgumentCaptor
import org.mockito.Mockito

class ChecklistFlowAndExtractionTest {
    private val extractFlow = MessageExtractFlow(resolveText = { it.resolveForTest() })

    private fun sampleChecklistContent(
        title: String = "Weekend Groceries",
        task1Done: Boolean = true,
        task2Done: Boolean = false,
        othersCanAdd: Boolean = true,
        othersCanMark: Boolean = true,
    ): TdApi.MessageChecklist {
        val sender = TdApi.MessageSenderUser(42L)
        val task1 = TdApi.ChecklistTask(10, TdApi.FormattedText("Buy milk", emptyArray()), if (task1Done) sender else null, 0)
        val task2 = TdApi.ChecklistTask(20, TdApi.FormattedText("Coffee beans", emptyArray()), if (task2Done) sender else null, 0)
        val checklist =
            TdApi.Checklist(
                TdApi.FormattedText(title, emptyArray()),
                arrayOf(task1, task2),
                othersCanAdd,
                othersCanAdd,
                othersCanMark,
                othersCanMark,
            )
        return TdApi.MessageChecklist(checklist)
    }

    @Test
    fun testExtractMediaTypeAndChecklistFields() {
        val content = sampleChecklistContent(othersCanAdd = true, othersCanMark = false)
        assertEquals(MediaType.CHECKLIST, extractFlow.extractMediaType(content))
        assertTrue(extractFlow.isNonEditContentUpdate(content))

        val base =
            MessageModel(
                id = 500L,
                chatId = 99L,
                senderName = "Alice",
                text = "",
                time = "10:00",
                isOutbound = false,
            )
        val extracted = extractFlow.applyChecklistFields(base, content)
        assertEquals("Weekend Groceries", extracted.checklistTitle)
        assertEquals(
            listOf(
                ChecklistTask(10, "Buy milk", isDone = true),
                ChecklistTask(20, "Coffee beans", isDone = false),
            ),
            extracted.checklistTasks,
        )
        assertTrue(extracted.checklistOthersCanAddTasks)
        assertTrue(extracted.checklistCanAddTasks)
        assertFalse(extracted.checklistOthersCanMarkTasksAsDone)
        assertFalse(extracted.checklistCanMarkTasksAsDone)
    }

    @Test
    fun testHandleMessageContentUpdatedRefreshesChecklistWithoutMarkingEdited() {
        val initial =
            MessageModel(
                id = 700L,
                chatId = 88L,
                senderName = "Alice",
                text = "old",
                time = "10:00",
                isOutbound = false,
                mediaType = MediaType.CHECKLIST,
                isEdited = false,
                secondaryMetadata =
                    MessageSecondaryMetadata(
                        checklistTitle = "Weekend Groceries",
                        checklistTasks =
                            listOf(
                                ChecklistTask(10, "Buy milk", isDone = false),
                                ChecklistTask(20, "Coffee beans", isDone = false),
                            ),
                    ),
            )
        val messagesFlow = MutableStateFlow(mapOf(88L to listOf(initial)))
        val modelFlow =
            MessageModelFlow(
                messages = messagesFlow,
                findChatById = { null },
                availableMessageEffectIds = MutableStateFlow(emptyList()),
                messageExtractFlow = extractFlow,
                extractMediaFileInfo = { Pair(0, null) },
                extractLinkPreview = { null },
                fileReferenceIndex = FileReferenceIndex(),
                downloadedFilePaths = BoundedCache(16),
                userCache = BoundedCache(16),
                messageEffectCache = BoundedCache(16),
                messageEffectPending = mutableSetOf(),
                lastReadOutboxIds = BoundedCache(16),
                replacedMessageIds = BoundedCache(16),
                pollMessageIds = BoundedCache(16),
                tdClient = { null },
                resultHandler = Client.ResultHandler { },
                getSenderDisplayName = { "Alice" },
                formatTime = { "10:00" },
            )

        modelFlow.handleMessageContentUpdated(
            chatId = 88L,
            messageId = 700L,
            newContent = sampleChecklistContent(task1Done = true, task2Done = true),
        )

        val updated = messagesFlow.value[88L]?.firstOrNull()
        assertNotNull(updated)
        assertFalse(updated!!.isEdited)
        assertEquals(MediaType.CHECKLIST, updated.mediaType)
        assertEquals(2, updated.checklistTasks.count { it.isDone })
        assertEquals(10, updated.checklistTasks[0].id)
        assertEquals(20, updated.checklistTasks[1].id)
    }

    @Test
    fun testChecklistFlowDispatchesSendMarkAndAddRequests() {
        val client = Mockito.mock(Client::class.java)
        val dispatched = mutableListOf<TdApi.SendMessage>()
        val errors = mutableListOf<String>()
        val flow =
            ChecklistFlow(
                tdClient = { client },
                createSendOptions = { disableNotif, sched ->
                    TdApi.MessageSendOptions().apply {
                        disableNotification = disableNotif
                        schedulingState = sched
                    }
                },
                dispatchMessage = { dispatched.add(it) },
                reportOperationError = { errors.add(it) },
            )

        // Blank title or empty tasks should not dispatch
        flow.sendChecklist(chatId = 55L, title = "  ", tasks = listOf("Milk"))
        flow.sendChecklist(chatId = 55L, title = "Groceries", tasks = listOf("  "))
        assertTrue(dispatched.isEmpty())

        // Valid checklist dispatch
        flow.sendChecklist(
            chatId = 55L,
            title = "Groceries",
            tasks = listOf("Buy milk", "  ", "Apples"),
            othersCanAddTasks = false,
            othersCanMarkTasksAsDone = true,
            disableNotification = true,
        )
        assertEquals(1, dispatched.size)
        val sendReq = dispatched.single()
        assertEquals(55L, sendReq.chatId)
        assertTrue(sendReq.options.disableNotification)
        val inputChecklist = (sendReq.inputMessageContent as TdApi.InputMessageChecklist).checklist
        assertEquals("Groceries", inputChecklist.title.text)
        assertEquals(2, inputChecklist.tasks.size)
        assertEquals(1, inputChecklist.tasks[0].id)
        assertEquals("Buy milk", inputChecklist.tasks[0].text.text)
        assertEquals(2, inputChecklist.tasks[1].id)
        assertEquals("Apples", inputChecklist.tasks[1].text.text)
        assertFalse(inputChecklist.othersCanAddTasks)
        assertTrue(inputChecklist.othersCanMarkTasksAsDone)

        // Mark tasks as done
        flow.markChecklistTasksAsDone(chatId = 55L, messageId = 900L, markedAsDoneTaskIds = intArrayOf(10))
        val captor = ArgumentCaptor.forClass(TdApi.Function::class.java)
        Mockito.verify(client).send(captor.capture(), Mockito.any())
        val markReq = captor.value as TdApi.MarkChecklistTasksAsDone
        assertEquals(55L, markReq.chatId)
        assertEquals(900L, markReq.messageId)
        assertArrayEquals(intArrayOf(10), markReq.markedAsDoneTaskIds)
        assertEquals(0, markReq.markedAsNotDoneTaskIds.size)

        // Add checklist tasks
        Mockito.reset(client)
        flow.addChecklistTasks(chatId = 55L, messageId = 900L, tasks = listOf("Oat milk"), nextTaskId = 21)
        Mockito.verify(client).send(captor.capture(), Mockito.any())
        val addReq = captor.value as TdApi.AddChecklistTasks
        assertEquals(55L, addReq.chatId)
        assertEquals(900L, addReq.messageId)
        assertEquals(1, addReq.tasks.size)
        assertEquals(21, addReq.tasks[0].id)
        assertEquals("Oat milk", addReq.tasks[0].text.text)
        assertTrue(errors.isEmpty())
    }

    @Test
    fun testChecklistFlowReportsErrorWhenClientIsNullOrTdlibReturnsError() {
        val errors = mutableListOf<String>()
        val nullClientFlow =
            ChecklistFlow(
                tdClient = { null },
                createSendOptions = { _, _ -> TdApi.MessageSendOptions() },
                dispatchMessage = { },
                reportOperationError = { errors.add(it) },
            )
        nullClientFlow.markChecklistTasksAsDone(1L, 2L, markedAsDoneTaskIds = intArrayOf(1))
        nullClientFlow.addChecklistTasks(1L, 2L, listOf("Item"))
        assertEquals(listOf("TDLib is not initialized", "TDLib is not initialized"), errors)

        errors.clear()
        val client = Mockito.mock(Client::class.java)
        Mockito.doAnswer { invocation ->
            val handler = invocation.getArgument<Client.ResultHandler>(1)
            handler.onResult(TdApi.Error(400, "CHECKLIST_TASK_NOT_FOUND"))
            null
        }.`when`(client).send(Mockito.any(), Mockito.any())

        val errorFlow =
            ChecklistFlow(
                tdClient = { client },
                createSendOptions = { _, _ -> TdApi.MessageSendOptions() },
                dispatchMessage = { },
                reportOperationError = { errors.add(it) },
            )
        errorFlow.markChecklistTasksAsDone(1L, 2L, markedAsDoneTaskIds = intArrayOf(99))
        assertEquals(listOf("CHECKLIST_TASK_NOT_FOUND"), errors)
    }
}
