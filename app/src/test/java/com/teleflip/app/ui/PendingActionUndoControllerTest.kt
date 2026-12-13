package com.teleflip.app.ui

import com.teleflip.app.model.ChatType
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PendingActionUndoControllerTest {
    @Test
    fun deleteChatHidesChatCountsDownFiveSecondsThenCommits() =
        runTest {
            val committed = mutableListOf<PendingUndoAction>()
            val undone = mutableListOf<PendingUndoAction>()
            val controller =
                PendingActionUndoController(
                    scope = this,
                    onCommit = { committed.add(it) },
                    onUndo = { undone.add(it) },
                )

            val action =
                PendingUndoAction.DeleteChat(
                    chatId = 101L,
                    chatTitle = "Alice",
                    chatType = ChatType.DIRECT,
                    isSecretChat = false,
                    secretChatId = 0,
                    revoke = false,
                )
            controller.schedule(action)

            assertTrue(controller.isChatHidden(101L))
            assertEquals(5, controller.state.value?.remainingSeconds)
            assertEquals("Undo (5s)", controller.state.value?.undoSoftkeyLabel)

            advanceTimeBy(1_000L)
            runCurrent()
            assertEquals(4, controller.state.value?.remainingSeconds)

            advanceTimeBy(3_000L)
            runCurrent()
            assertEquals(1, controller.state.value?.remainingSeconds)
            assertTrue(committed.isEmpty())

            advanceTimeBy(1_000L)
            runCurrent()
            assertNull(controller.state.value)
            assertFalse(controller.isChatHidden(101L))
            assertEquals(listOf(action), committed)
            assertTrue(undone.isEmpty())
        }

    @Test
    fun undoWithinFiveSecondsCancelsCommitAndRestoresVisibility() =
        runTest {
            val committed = mutableListOf<PendingUndoAction>()
            val undone = mutableListOf<PendingUndoAction>()
            val controller =
                PendingActionUndoController(
                    scope = this,
                    onCommit = { committed.add(it) },
                    onUndo = { undone.add(it) },
                )

            val action = PendingUndoAction.ClearHistory(chatId = 202L, chatTitle = "Bob", revoke = false)
            controller.schedule(action)
            assertTrue(controller.isHistoryHidden(202L))

            advanceTimeBy(2_000L)
            runCurrent()
            assertEquals(3, controller.state.value?.remainingSeconds)

            val cancelled = controller.undo()
            assertEquals(action, cancelled)
            assertNull(controller.state.value)
            assertFalse(controller.isHistoryHidden(202L))
            assertEquals(listOf(action), undone)

            advanceTimeBy(10_000L)
            runCurrent()
            assertTrue(committed.isEmpty())
        }

    @Test
    fun schedulingNewActionCommitsSupersededActionImmediately() =
        runTest {
            val committed = mutableListOf<PendingUndoAction>()
            val controller =
                PendingActionUndoController(
                    scope = this,
                    onCommit = { committed.add(it) },
                    onUndo = {},
                )

            val first = PendingUndoAction.ClearHistory(chatId = 1L, chatTitle = "First", revoke = true)
            val second = PendingUndoAction.ArchiveChat(chatId = 2L, chatTitle = "Second")

            controller.schedule(first)
            advanceTimeBy(1_000L)
            runCurrent()

            controller.schedule(second)
            assertEquals(listOf(first), committed)
            assertEquals(second, controller.state.value?.action)
            assertEquals(5, controller.state.value?.remainingSeconds)

            controller.undo()
        }

    @Test
    fun commitPendingImmediatelyCommitsOnLogoutOrAppClose() =
        runTest {
            val committed = mutableListOf<PendingUndoAction>()
            val controller =
                PendingActionUndoController(
                    scope = this,
                    onCommit = { committed.add(it) },
                    onUndo = {},
                )

            val action =
                PendingUndoAction.DeleteChat(
                    chatId = 303L,
                    chatTitle = "Group",
                    chatType = ChatType.GROUP,
                    isSecretChat = false,
                    secretChatId = 0,
                    revoke = false,
                )
            controller.schedule(action)
            assertNotNull(controller.state.value)

            val flushed = controller.commitPendingImmediately()
            assertEquals(action, flushed)
            assertNull(controller.state.value)
            assertEquals(listOf(action), committed)

            advanceTimeBy(10_000L)
            runCurrent()
            assertEquals(1, committed.size)
        }

    @Test
    fun deleteFolderHidesFolderCountsDownFiveSecondsThenCommits() =
        runTest {
            val committed = mutableListOf<PendingUndoAction>()
            val undone = mutableListOf<PendingUndoAction>()
            val controller =
                PendingActionUndoController(
                    scope = this,
                    onCommit = { committed.add(it) },
                    onUndo = { undone.add(it) },
                )

            val action = PendingUndoAction.DeleteFolder(folderId = 7, folderTitle = "Work")
            controller.schedule(action)

            assertTrue(controller.isFolderHidden(7))
            assertFalse(controller.isFolderHidden(8))
            assertEquals("Deleting folder Work in 5s", controller.state.value?.bannerText)
            assertEquals("Undo (5s)", controller.state.value?.undoSoftkeyLabel)

            advanceTimeBy(4_000L)
            runCurrent()
            assertEquals(1, controller.state.value?.remainingSeconds)
            assertTrue(committed.isEmpty())

            advanceTimeBy(1_000L)
            runCurrent()
            assertNull(controller.state.value)
            assertFalse(controller.isFolderHidden(7))
            assertEquals(listOf(action), committed)
            assertTrue(undone.isEmpty())
        }

    @Test
    fun undoDeleteFolderWithinFiveSecondsCancelsCommitAndRestoresFolder() =
        runTest {
            val committed = mutableListOf<PendingUndoAction>()
            val undone = mutableListOf<PendingUndoAction>()
            val controller =
                PendingActionUndoController(
                    scope = this,
                    onCommit = { committed.add(it) },
                    onUndo = { undone.add(it) },
                )

            val action = PendingUndoAction.DeleteFolder(folderId = 9, folderTitle = "VIP")
            controller.schedule(action)
            assertTrue(controller.isFolderHidden(9))

            advanceTimeBy(2_000L)
            runCurrent()
            val cancelled = controller.undo()

            assertEquals(action, cancelled)
            assertNull(controller.state.value)
            assertFalse(controller.isFolderHidden(9))
            assertEquals(listOf(action), undone)

            advanceTimeBy(10_000L)
            runCurrent()
            assertTrue(committed.isEmpty())
        }
}
