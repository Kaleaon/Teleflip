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

    @Test
    fun sixtySecondCountdownWaitsFullDurationBeforeCommit() =
        runTest {
            val committed = mutableListOf<PendingUndoAction>()
            val controller =
                PendingActionUndoController(
                    scope = this,
                    onCommit = { committed.add(it) },
                    onUndo = {},
                    countdownSecondsProvider = { 60 },
                )

            val action = PendingUndoAction.ClearHistory(chatId = 404L, chatTitle = "LongTimer", revoke = false)
            controller.schedule(action)

            assertEquals(60, controller.state.value?.remainingSeconds)
            assertEquals("Clearing LongTimer history in 60s", controller.state.value?.bannerText)
            assertEquals("Undo (60s)", controller.state.value?.undoSoftkeyLabel)

            advanceTimeBy(59_000L)
            runCurrent()
            assertEquals(1, controller.state.value?.remainingSeconds)
            assertTrue(committed.isEmpty())

            advanceTimeBy(1_000L)
            runCurrent()
            assertNull(controller.state.value)
            assertEquals(listOf(action), committed)
        }

    @Test
    fun manualModeNeverAutoCommitsAndOmitsSecondsFromLabels() =
        runTest {
            val committed = mutableListOf<PendingUndoAction>()
            val undone = mutableListOf<PendingUndoAction>()
            val controller =
                PendingActionUndoController(
                    scope = this,
                    onCommit = { committed.add(it) },
                    onUndo = { undone.add(it) },
                    countdownSecondsProvider = { null },
                )

            val action =
                PendingUndoAction.DeleteChat(
                    chatId = 505L,
                    chatTitle = "Alice",
                    chatType = ChatType.DIRECT,
                    isSecretChat = false,
                    secretChatId = 0,
                    revoke = false,
                )
            controller.schedule(action)

            val state = controller.state.value
            assertNotNull(state)
            assertNull(state?.remainingSeconds)
            assertTrue(state?.isManualMode == true)
            assertEquals("Deleting Alice", state?.bannerText)
            assertEquals("Undo", state?.undoSoftkeyLabel)
            assertEquals("Deleting Alice. Confirm or undo.", state?.initialAnnouncement)

            advanceTimeBy(120_000L)
            runCurrent()
            assertTrue(committed.isEmpty())
            assertTrue(undone.isEmpty())
            assertTrue(controller.isChatHidden(505L))
            assertEquals(action, controller.state.value?.action)
        }

    @Test
    fun manualModeSupportsExplicitCommitAndUndo() =
        runTest {
            val committed = mutableListOf<PendingUndoAction>()
            val undone = mutableListOf<PendingUndoAction>()
            val controller =
                PendingActionUndoController(
                    scope = this,
                    onCommit = { committed.add(it) },
                    onUndo = { undone.add(it) },
                    countdownSecondsProvider = { null },
                )

            val first = PendingUndoAction.ArchiveChat(chatId = 601L, chatTitle = "ArchiveMe")
            controller.schedule(first)
            assertEquals("Archived ArchiveMe", controller.state.value?.bannerText)
            assertEquals(first, controller.commitPendingImmediately())
            assertNull(controller.state.value)
            assertEquals(listOf(first), committed)

            val second = PendingUndoAction.DeleteFolder(folderId = 12, folderTitle = "News")
            controller.schedule(second)
            assertEquals("Deleting folder News", controller.state.value?.bannerText)
            assertEquals(second, controller.undo())
            assertNull(controller.state.value)
            assertEquals(listOf(second), undone)
            assertEquals(listOf(first), committed)
        }

    @Test
    fun manualModeFlushesPreviousPendingActionWhenSchedulingNext() =
        runTest {
            val committed = mutableListOf<PendingUndoAction>()
            val controller =
                PendingActionUndoController(
                    scope = this,
                    onCommit = { committed.add(it) },
                    onUndo = {},
                    countdownSecondsProvider = { null },
                )

            val first = PendingUndoAction.ClearHistory(chatId = 701L, chatTitle = "First", revoke = false)
            val second = PendingUndoAction.ClearHistory(chatId = 702L, chatTitle = "Second", revoke = false)

            controller.schedule(first)
            controller.schedule(second)

            assertEquals(listOf(first), committed)
            assertEquals(second, controller.state.value?.action)
            assertNull(controller.state.value?.remainingSeconds)
        }

    @Test
    fun timedAnnouncementIsConcise() =
        runTest {
            val controller =
                PendingActionUndoController(
                    scope = this,
                    onCommit = {},
                    onUndo = {},
                    countdownSecondsProvider = { 15 },
                )

            val action = PendingUndoAction.ArchiveChat(chatId = 801L, chatTitle = "Updates")
            controller.schedule(action)

            assertEquals("Archived Updates (15s). Undo available.", controller.state.value?.initialAnnouncement)
            controller.undo()
        }

    @Test
    fun deleteMessageHidesMessageCountsDownFiveSecondsThenCommits() =
        runTest {
            val committed = mutableListOf<PendingUndoAction>()
            val undone = mutableListOf<PendingUndoAction>()
            val controller =
                PendingActionUndoController(
                    scope = this,
                    onCommit = { committed.add(it) },
                    onUndo = { undone.add(it) },
                )

            val action = PendingUndoAction.DeleteMessage(chatId = 901L, messageId = 55L)
            controller.schedule(action)

            assertTrue(controller.isMessageHidden(901L, 55L))
            assertFalse(controller.isMessageHidden(901L, 56L))
            assertFalse(controller.isMessageHidden(902L, 55L))
            assertEquals(55L, controller.hiddenMessageIdForChat(901L))
            assertNull(controller.hiddenMessageIdForChat(902L))
            assertEquals("Deleting message in 5s", controller.state.value?.bannerText)
            assertEquals("Deleting message in 5s. Undo available.", controller.state.value?.initialAnnouncement)

            advanceTimeBy(4_000L)
            runCurrent()
            assertEquals(1, controller.state.value?.remainingSeconds)
            assertTrue(committed.isEmpty())

            advanceTimeBy(1_000L)
            runCurrent()
            assertNull(controller.state.value)
            assertFalse(controller.isMessageHidden(901L, 55L))
            assertNull(controller.hiddenMessageIdForChat(901L))
            assertEquals(listOf(action), committed)
            assertTrue(undone.isEmpty())
        }

    @Test
    fun undoDeleteMessageCancelsCommitAndRestoresVisibility() =
        runTest {
            val committed = mutableListOf<PendingUndoAction>()
            val undone = mutableListOf<PendingUndoAction>()
            val controller =
                PendingActionUndoController(
                    scope = this,
                    onCommit = { committed.add(it) },
                    onUndo = { undone.add(it) },
                )

            val action = PendingUndoAction.DeleteMessage(chatId = 905L, messageId = 77L)
            controller.schedule(action)
            assertTrue(controller.isMessageHidden(905L, 77L))

            advanceTimeBy(2_000L)
            runCurrent()
            val cancelled = controller.undo()

            assertEquals(action, cancelled)
            assertNull(controller.state.value)
            assertFalse(controller.isMessageHidden(905L, 77L))
            assertNull(controller.hiddenMessageIdForChat(905L))
            assertEquals(listOf(action), undone)

            advanceTimeBy(10_000L)
            runCurrent()
            assertTrue(committed.isEmpty())
        }

    @Test
    fun manualModeDeleteMessageOmitsSecondsAndSupportsUndo() =
        runTest {
            val committed = mutableListOf<PendingUndoAction>()
            val undone = mutableListOf<PendingUndoAction>()
            val controller =
                PendingActionUndoController(
                    scope = this,
                    onCommit = { committed.add(it) },
                    onUndo = { undone.add(it) },
                    countdownSecondsProvider = { null },
                )

            val action = PendingUndoAction.DeleteMessage(chatId = 910L, messageId = 88L)
            controller.schedule(action)

            assertEquals("Deleting message", controller.state.value?.bannerText)
            assertEquals("Deleting message. Confirm or undo.", controller.state.value?.initialAnnouncement)
            assertTrue(controller.isMessageHidden(910L, 88L))

            advanceTimeBy(60_000L)
            runCurrent()
            assertTrue(committed.isEmpty())

            assertEquals(action, controller.undo())
            assertEquals(listOf(action), undone)
            assertFalse(controller.isMessageHidden(910L, 88L))
        }
}
