package com.teleflip.app.ui

import android.content.Context
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.MainActivity
import com.teleflip.app.R
import com.teleflip.app.Screen
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.security.CredentialStore
import com.teleflip.app.security.PasscodeManager
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UndoFlowTest {
    private lateinit var context: Context
    private var mainActivityController: ActivityController<MainActivity>? = null

    private val deleteAliceAction =
        PendingUndoAction.DeleteChat(
            chatId = 101L,
            chatTitle = "Alice",
            chatType = ChatType.DIRECT,
            isSecretChat = false,
            secretChatId = 0,
            revoke = false,
        )

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        TelegramManager.resetInstanceForTesting()
        val testDispatcher = UnconfinedTestDispatcher()
        PasscodeManager.defaultDispatcher = testDispatcher
        PasscodeManager.ioDispatcher = testDispatcher
        CredentialStore.clearCacheForTesting()
        PasscodeManager.disablePasscode(context)
    }

    @After
    fun tearDown() {
        mainActivityController?.let {
            it.pause().stop().destroy()
            ShadowLooper.idleMainLooper()
        }
        mainActivityController = null
        PasscodeManager.defaultDispatcher = Dispatchers.Default
        PasscodeManager.ioDispatcher = Dispatchers.IO
        CredentialStore.clearCacheForTesting()
        PasscodeManager.disablePasscode(context)
        TelegramManager.resetInstanceForTesting()
    }

    private class UndoHarness(
        context: Context,
        val scope: TestScope,
    ) {
        var screen: Screen = Screen.CHAT_LIST
        var dialogCount: Int = 0
        var refreshChatsCount: Int = 0
        val refreshedConversationChatIds = mutableListOf<Long>()
        val toasts = mutableListOf<String>()

        val telegramManager: TelegramManager = mock(TelegramManager::class.java)
        val activity: AppCompatActivity = mock(AppCompatActivity::class.java)
        val banner: View = View(context).apply { visibility = View.GONE }
        val tvBannerText: TextView = TextView(context)
        val tvLeft: TextView = TextView(context)
        val tvCenter: TextView = TextView(context)
        val tvRight: TextView = TextView(context)
        val mainContainer: FrameLayout = FrameLayout(context)
        val softkeyManager = SoftkeyManager(tvLeft, tvCenter, tvRight)

        val undoFlow: UndoFlow

        init {
            `when`(telegramManager.undoTimeoutSeconds).thenReturn(PendingActionUndoController.DEFAULT_COUNTDOWN_SECONDS)
            `when`(activity.findViewById<View>(R.id.layout_undo_banner)).thenReturn(banner)
            `when`(activity.findViewById<TextView>(R.id.tv_undo_banner_text)).thenReturn(tvBannerText)

            val host =
                object : UndoHost {
                    override fun currentScreen(): Screen = screen

                    override fun activeDialogCount(): Int = dialogCount

                    override fun showToast(msg: String) {
                        toasts.add(msg)
                    }

                    override fun refreshVisibleChats() {
                        refreshChatsCount++
                    }

                    override fun refreshVisibleFolders() = Unit

                    override fun refreshVisibleConversationMessages(chatId: Long) {
                        refreshedConversationChatIds.add(chatId)
                    }
                }

            undoFlow =
                UndoFlow(
                    activity = activity,
                    telegramManager = telegramManager,
                    softkeyManager = { softkeyManager },
                    scope = { scope },
                    host = host,
                    views =
                        UndoViews(
                            rvChats = { null },
                            rvMessages = { null },
                            etComposeInput = { null },
                            mainContainer = { mainContainer },
                        ),
                )
        }
    }

    private fun pressSoftRight(softkeyManager: SoftkeyManager) {
        val event = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT)
        assertTrue(softkeyManager.handleKeyEvent(KeyEvent.KEYCODE_SOFT_RIGHT, event))
    }

    @Test
    fun protectedScreensHideBannerAndClearRightSoftkeyOverride() {
        val testScope = TestScope(UnconfinedTestDispatcher())
        val harness = UndoHarness(context, testScope)

        harness.undoFlow.controller.schedule(deleteAliceAction)
        harness.undoFlow.updateUndoBannerAndSoftkey()

        assertEquals(View.VISIBLE, harness.banner.visibility)
        assertEquals("Undo (5s)", harness.tvRight.text.toString())

        val cases =
            listOf(
                Screen.PASSCODE_LOCK to "Clear",
                Screen.LOGIN to "Cancel",
                Screen.IN_CALL to "Speaker",
            )

        for ((protectedScreen, baseRightLabel) in cases) {
            var baseRightClicks = 0
            harness.screen = Screen.CHAT_LIST
            harness.undoFlow.updateUndoBannerAndSoftkey()
            assertEquals("Undo (5s)", harness.tvRight.text.toString())

            harness.softkeyManager.update(
                right = baseRightLabel,
                onRight = { baseRightClicks++ },
            )
            harness.screen = protectedScreen
            harness.undoFlow.updateUndoBannerAndSoftkey()

            assertEquals("Banner should be GONE on $protectedScreen", View.GONE, harness.banner.visibility)
            assertEquals("Right softkey should show base label on $protectedScreen", baseRightLabel, harness.tvRight.text.toString())

            pressSoftRight(harness.softkeyManager)
            assertEquals("Base right action should run on $protectedScreen", 1, baseRightClicks)
            assertTrue("Pending undo timer must remain active on $protectedScreen", harness.undoFlow.controller.hasPendingAction())
            assertEquals(0, harness.refreshChatsCount)
        }

        harness.undoFlow.controller.undo()
    }

    @Test
    fun returningFromInCallBeforeExpirationRestoresBannerAndUndoSoftkey() {
        val testScope = TestScope(UnconfinedTestDispatcher())
        val harness = UndoHarness(context, testScope)

        var callRightClicks = 0
        harness.softkeyManager.update(right = "Exit")
        harness.undoFlow.controller.schedule(deleteAliceAction)
        harness.undoFlow.updateUndoBannerAndSoftkey()
        assertEquals(View.VISIBLE, harness.banner.visibility)
        assertEquals("Undo (5s)", harness.tvRight.text.toString())

        harness.screen = Screen.IN_CALL
        harness.softkeyManager.update(right = "Speaker", onRight = { callRightClicks++ })
        harness.undoFlow.updateUndoBannerAndSoftkey()

        assertEquals(View.GONE, harness.banner.visibility)
        assertEquals("Speaker", harness.tvRight.text.toString())
        pressSoftRight(harness.softkeyManager)
        assertEquals(1, callRightClicks)
        assertTrue(harness.undoFlow.controller.hasPendingAction())

        testScope.advanceTimeBy(1_000L)
        testScope.runCurrent()
        harness.undoFlow.updateUndoBannerAndSoftkey()
        assertEquals(View.GONE, harness.banner.visibility)
        assertEquals("Speaker", harness.tvRight.text.toString())

        harness.screen = Screen.CHAT_LIST
        harness.softkeyManager.update(right = "Exit")
        harness.undoFlow.updateUndoBannerAndSoftkey()

        assertEquals(View.VISIBLE, harness.banner.visibility)
        assertEquals("Deleting Alice in 4s", harness.tvBannerText.text.toString())
        assertEquals("Undo (4s)", harness.tvRight.text.toString())

        pressSoftRight(harness.softkeyManager)
        assertFalse(harness.undoFlow.controller.hasPendingAction())
        assertEquals(1, harness.refreshChatsCount)
    }

    @Test
    fun dialogOpenHidesBannerAndClearsOverrideThenDismissRestoresBoth() {
        val testScope = TestScope(UnconfinedTestDispatcher())
        val harness = UndoHarness(context, testScope)

        var baseRightClicks = 0
        harness.softkeyManager.update(right = "Exit", onRight = { baseRightClicks++ })
        harness.undoFlow.controller.schedule(deleteAliceAction)
        harness.undoFlow.updateUndoBannerAndSoftkey()
        assertEquals(View.VISIBLE, harness.banner.visibility)
        assertEquals("Undo (5s)", harness.tvRight.text.toString())

        harness.dialogCount = 1
        harness.undoFlow.updateUndoBannerAndSoftkey()
        assertEquals(View.GONE, harness.banner.visibility)
        assertEquals("Exit", harness.tvRight.text.toString())

        pressSoftRight(harness.softkeyManager)
        assertEquals(1, baseRightClicks)
        assertTrue(harness.undoFlow.controller.hasPendingAction())

        harness.dialogCount = 0
        harness.undoFlow.updateUndoBannerAndSoftkey()
        assertEquals(View.VISIBLE, harness.banner.visibility)
        assertEquals("Undo (5s)", harness.tvRight.text.toString())

        pressSoftRight(harness.softkeyManager)
        assertFalse(harness.undoFlow.controller.hasPendingAction())
        assertEquals(1, harness.refreshChatsCount)
    }

    @Test
    fun timerExpirationWhileHiddenCommitsActionAndKeepsOverrideCleared() {
        val testScope = TestScope(UnconfinedTestDispatcher())
        val harness = UndoHarness(context, testScope)

        harness.softkeyManager.update(right = "Exit")
        harness.undoFlow.controller.schedule(deleteAliceAction)
        harness.undoFlow.updateUndoBannerAndSoftkey()

        harness.screen = Screen.IN_CALL
        harness.undoFlow.updateUndoBannerAndSoftkey()
        assertEquals(View.GONE, harness.banner.visibility)
        assertEquals("Exit", harness.tvRight.text.toString())

        testScope.advanceTimeBy(5_000L)
        testScope.runCurrent()
        harness.undoFlow.updateUndoBannerAndSoftkey()

        assertNull(harness.undoFlow.controller.state.value)
        verify(harness.telegramManager).deleteChat(
            chatId = 101L,
            chatType = ChatType.DIRECT,
            isSecretChat = false,
            secretChatId = 0,
            revoke = false,
            deleteForAllMembers = false,
        )

        harness.screen = Screen.CHAT_LIST
        harness.undoFlow.updateUndoBannerAndSoftkey()
        assertEquals(View.GONE, harness.banner.visibility)
        assertEquals("Exit", harness.tvRight.text.toString())
    }

    @Test
    fun passcodeLockTransitionClearsUndoOverrideAndRestoresPinClearSoftkey() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        mainActivityController = controller
        val activity = controller.get()

        activity.currentScreen = Screen.CHAT_LIST
        activity.pendingUndoController.schedule(deleteAliceAction)
        ShadowLooper.idleMainLooper()

        val banner = activity.findViewById<View>(R.id.layout_undo_banner)
        val tvRight = activity.findViewById<TextView>(R.id.tv_softkey_right)
        assertEquals(View.VISIBLE, banner.visibility)
        assertEquals("Undo (5s)", tvRight.text.toString())

        PasscodeManager.setPasscode(context, "1234")
        PasscodeManager.lock()
        val showChatListMethod = MainActivity::class.java.getDeclaredMethod("showChatListScreen")
        showChatListMethod.isAccessible = true
        showChatListMethod.invoke(activity)
        ShadowLooper.idleMainLooper()

        assertEquals(Screen.PASSCODE_LOCK, activity.currentScreen)
        assertEquals(View.GONE, banner.visibility)
        assertEquals("Clear", tvRight.text.toString())

        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1))
        ShadowLooper.idleMainLooper()
        val tvDots = activity.findViewById<TextView>(R.id.tv_passcode_dots)
        assertEquals("●   ○   ○   ○", tvDots.text.toString())

        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT))
        ShadowLooper.idleMainLooper()
        assertEquals("○   ○   ○   ○", tvDots.text.toString())
        assertTrue(
            "Right softkey on passcode lock must delete PIN digit without triggering undo",
            activity.pendingUndoController.hasPendingAction(),
        )
    }

    @Test
    fun mainActivityLoginAndInCallTransitionsClearOverrideAndReturnRestoresUndo() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        mainActivityController = controller
        val activity = controller.get()

        activity.currentScreen = Screen.CHAT_LIST
        activity.pendingUndoController.schedule(deleteAliceAction)
        ShadowLooper.idleMainLooper()

        val banner = activity.findViewById<View>(R.id.layout_undo_banner)
        val tvRight = activity.findViewById<TextView>(R.id.tv_softkey_right)
        assertEquals(View.VISIBLE, banner.visibility)
        assertEquals("Undo (5s)", tvRight.text.toString())

        activity.currentScreen = Screen.IN_CALL
        ShadowLooper.idleMainLooper()
        assertEquals(View.GONE, banner.visibility)
        assertFalse(tvRight.text.toString().startsWith("Undo"))
        assertTrue(activity.pendingUndoController.hasPendingAction())

        activity.currentScreen = Screen.LOGIN
        ShadowLooper.idleMainLooper()
        assertEquals(View.GONE, banner.visibility)
        assertFalse(tvRight.text.toString().startsWith("Undo"))
        assertTrue(activity.pendingUndoController.hasPendingAction())

        activity.currentScreen = Screen.CHAT_LIST
        ShadowLooper.idleMainLooper()
        assertEquals(View.VISIBLE, banner.visibility)
        assertTrue(tvRight.text.toString().startsWith("Undo"))
    }

    @Test
    fun deleteMessageWithUndoShowsBannerRefreshesMessagesAndRestoresOnUndo() {
        val testScope = TestScope(UnconfinedTestDispatcher())
        val harness = UndoHarness(context, testScope)
        harness.screen = Screen.CONVERSATION
        val msg =
            MessageModel(
                id = 42L,
                chatId = 77L,
                senderName = "Alice",
                text = "Hello",
                time = "10:00",
                isOutbound = true,
            )

        harness.undoFlow.deleteMessageWithUndo(msg)
        harness.undoFlow.updateUndoBannerAndSoftkey()

        assertTrue(harness.undoFlow.controller.isMessageHidden(77L, 42L))
        assertEquals(listOf(77L), harness.refreshedConversationChatIds)
        assertEquals(View.VISIBLE, harness.banner.visibility)
        assertEquals("Deleting message in 5s", harness.tvBannerText.text.toString())
        assertEquals("Undo (5s)", harness.tvRight.text.toString())
        verify(harness.telegramManager, never()).deleteMessage(77L, 42L)

        pressSoftRight(harness.softkeyManager)
        harness.undoFlow.updateUndoBannerAndSoftkey()

        assertFalse(harness.undoFlow.controller.isMessageHidden(77L, 42L))
        assertEquals(listOf(77L, 77L), harness.refreshedConversationChatIds)
        assertEquals(View.GONE, harness.banner.visibility)
        assertTrue(harness.toasts.contains("Message deletion cancelled"))
        verify(harness.telegramManager, never()).deleteMessage(77L, 42L)
    }

    @Test
    fun deleteMessageWithUndoCommitsToTelegramManagerOnExpiry() {
        val testScope = TestScope(UnconfinedTestDispatcher())
        val harness = UndoHarness(context, testScope)
        harness.screen = Screen.CONVERSATION
        val msg =
            MessageModel(
                id = 99L,
                chatId = 88L,
                senderName = "Alice",
                text = "Temporary",
                time = "10:01",
                isOutbound = true,
            )

        harness.undoFlow.deleteMessageWithUndo(msg)
        verify(harness.telegramManager, never()).deleteMessage(88L, 99L)

        testScope.advanceTimeBy(5_000L)
        testScope.runCurrent()

        assertNull(harness.undoFlow.controller.state.value)
        verify(harness.telegramManager).deleteMessage(88L, 99L)
    }
}
