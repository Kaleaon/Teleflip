package com.teleflip.app.ui

import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.shadows.ShadowLooper

@RunWith(AndroidJUnit4::class)
class DestructiveActionDialogTest {
    private lateinit var activity: AppCompatActivity

    @Before
    fun setUp() {
        activity = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume().get()
        activity.setTheme(R.style.Theme_TeleFlip)
    }

    private fun directChatBothScopes(): ChatModel =
        ChatModel(
            id = 10L,
            title = "Alice",
            lastMessage = "Hi",
            time = "10:00",
            unreadCount = 0,
            chatType = ChatType.DIRECT,
            avatarLetters = "A",
            canBeDeletedOnlyForSelf = true,
            canBeDeletedForAllUsers = true,
        )

    @Test
    fun initialFocusIsOnCancelAndCenterPressCancelsSafely() {
        val spec = ChatDeletionPolicy.buildPromptSpec(directChatBothScopes(), DeletionActionType.DELETE_CHAT)
        var confirmed: DeletionScopeOption? = null
        var cancelled = false

        val dialog =
            DestructiveActionDialog(
                context = activity,
                spec = spec,
                onConfirm = { confirmed = it },
                onCancel = { cancelled = true },
            )
        dialog.show()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val btnCancel = dialog.findViewById<Button>(R.id.btn_destructive_cancel)
        assertNotNull(btnCancel)
        assertTrue(btnCancel.hasFocus())

        // Pressing Center while Cancel is focused must cancel, not confirm
        val centerDown = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)
        dialog.dispatchKeyEvent(centerDown)

        assertTrue(cancelled)
        assertNull(confirmed)
        assertFalse(dialog.isShowing)
    }

    @Test
    fun scopeSelectorAllowsChoosingMutualScopeAndConfirming() {
        val spec = ChatDeletionPolicy.buildPromptSpec(directChatBothScopes(), DeletionActionType.CLEAR_HISTORY)
        var confirmed: DeletionScopeOption? = null

        val dialog =
            DestructiveActionDialog(
                context = activity,
                spec = spec,
                onConfirm = { confirmed = it },
            )
        dialog.show()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val rgScopes = dialog.findViewById<RadioGroup>(R.id.rg_destructive_scopes)
        assertEquals(View.VISIBLE, rgScopes.visibility)
        assertEquals(2, rgScopes.childCount)
        assertEquals(0, dialog.selectedScopeIndex)

        val secondScope = rgScopes.getChildAt(1) as RadioButton
        secondScope.isChecked = true
        assertEquals(1, dialog.selectedScopeIndex)

        val btnConfirm = dialog.findViewById<Button>(R.id.btn_destructive_confirm)
        btnConfirm.requestFocus()
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))

        assertNotNull(confirmed)
        assertTrue(confirmed!!.revoke)
        assertFalse(dialog.isShowing)
    }

    @Test
    fun singleScopeHidesRadioGroupAndRightSoftkeyCancels() {
        val singleScopeChat =
            ChatModel(
                id = 20L,
                title = "Bot",
                lastMessage = "Hi",
                time = "10:00",
                unreadCount = 0,
                chatType = ChatType.BOT,
                avatarLetters = "B",
                canBeDeletedOnlyForSelf = true,
                canBeDeletedForAllUsers = false,
            )
        val spec = ChatDeletionPolicy.buildPromptSpec(singleScopeChat, DeletionActionType.DELETE_CHAT)
        var cancelled = false

        val dialog =
            DestructiveActionDialog(
                context = activity,
                spec = spec,
                onConfirm = {},
                onCancel = { cancelled = true },
            )
        dialog.show()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val rgScopes = dialog.findViewById<RadioGroup>(R.id.rg_destructive_scopes)
        assertEquals(View.GONE, rgScopes.visibility)

        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT))
        assertTrue(cancelled)
        assertFalse(dialog.isShowing)
    }

    @Test
    fun logoutSpecHidesRadioGroupFocusesCancelAndBlocksLogoutOnCancel() {
        val spec = ChatDeletionPolicy.buildLogoutSpec()
        var confirmed = false
        var cancelled = false

        val dialog =
            DestructiveActionDialog(
                context = activity,
                spec = spec,
                onConfirm = { confirmed = true },
                onCancel = { cancelled = true },
            )
        dialog.show()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        assertEquals("Log Out?", dialog.findViewById<TextView>(R.id.tv_destructive_title).text.toString())
        assertTrue(dialog.findViewById<TextView>(R.id.tv_destructive_message).text.toString().contains("Secret Chats"))
        assertEquals("Log Out", dialog.findViewById<Button>(R.id.btn_destructive_confirm).text.toString())
        val btnCancel = dialog.findViewById<Button>(R.id.btn_destructive_cancel)
        assertEquals("Cancel", btnCancel.text.toString())
        assertEquals(View.GONE, dialog.findViewById<RadioGroup>(R.id.rg_destructive_scopes).visibility)
        assertTrue(btnCancel.hasFocus())

        // Accidental double press of Center while Cancel is focused must cancel without logging out
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))

        assertTrue(cancelled)
        assertFalse(confirmed)
        assertFalse(dialog.isShowing)
    }

    @Test
    fun logoutSpecCancelsOnBackAndRightSoftkeyAndConfirmsOnlyOnConfirmButton() {
        val spec = ChatDeletionPolicy.buildLogoutSpec()

        var confirmedOnBack = false
        var cancelledOnBack = false
        val backDialog =
            DestructiveActionDialog(
                context = activity,
                spec = spec,
                onConfirm = { confirmedOnBack = true },
                onCancel = { cancelledOnBack = true },
            )
        backDialog.show()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        backDialog.onBackPressedDispatcher.onBackPressed()
        assertTrue(cancelledOnBack)
        assertFalse(confirmedOnBack)
        assertFalse(backDialog.isShowing)

        var confirmedOnRsk = false
        var cancelledOnRsk = false
        val rskDialog =
            DestructiveActionDialog(
                context = activity,
                spec = spec,
                onConfirm = { confirmedOnRsk = true },
                onCancel = { cancelledOnRsk = true },
            )
        rskDialog.show()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        rskDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT))
        assertTrue(cancelledOnRsk)
        assertFalse(confirmedOnRsk)
        assertFalse(rskDialog.isShowing)

        var confirmedExplicit = false
        val confirmDialog =
            DestructiveActionDialog(
                context = activity,
                spec = spec,
                onConfirm = { confirmedExplicit = true },
            )
        confirmDialog.show()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val btnConfirm = confirmDialog.findViewById<Button>(R.id.btn_destructive_confirm)
        btnConfirm.requestFocus()
        confirmDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
        assertTrue(confirmedExplicit)
        assertFalse(confirmDialog.isShowing)
    }

    @Test
    fun singleScopeOverflowingMessageAllowsDpadUpFromCancelToScrollAndReturnsAtBottom() {
        val longSpec =
            ChatDeletionPolicy.buildLogoutSpec().copy(
                message = (1..25).joinToString("\n") { "Warning line $it about irreversible logout." },
            )
        val dialog = DestructiveActionDialog(context = activity, spec = longSpec, onConfirm = {})
        dialog.show()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val scrollMessage = dialog.findViewById<ScrollView>(R.id.scroll_destructive_message)
        val tvMessage = dialog.findViewById<TextView>(R.id.tv_destructive_message)
        val btnCancel = dialog.findViewById<Button>(R.id.btn_destructive_cancel)

        assertNotNull(scrollMessage)
        assertTrue(scrollMessage.isFocusable)
        assertTrue(scrollMessage.isFocusableInTouchMode)
        assertEquals(ViewGroup.FOCUS_BLOCK_DESCENDANTS, scrollMessage.descendantFocusability)
        assertNotNull(scrollMessage.background)
        assertFalse(tvMessage.isFocusable)
        assertTrue("Initial focus must remain on Cancel", btnCancel.isFocused)

        scrollMessage.layout(0, 0, 240, 160)
        tvMessage.layout(0, 0, 240, 560)

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        assertTrue("D-pad Up from Cancel should focus overflowing warning ScrollView", scrollMessage.isFocused)

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        ShadowLooper.idleMainLooper()
        assertTrue("Expected warning ScrollView to scroll down", scrollMessage.scrollY > 0)
        assertTrue(scrollMessage.isFocused)

        scrollMessage.scrollTo(0, 220)
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        ShadowLooper.idleMainLooper()
        assertTrue("Expected warning ScrollView to scroll up", scrollMessage.scrollY < 220)

        val maxScroll = tvMessage.height - (scrollMessage.height - scrollMessage.paddingTop - scrollMessage.paddingBottom)
        scrollMessage.scrollTo(0, maxScroll)
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        assertTrue("D-pad Down at bottom should return focus to Cancel", btnCancel.isFocused)
        dialog.dismiss()
    }

    @Test
    fun multiScopeOverflowingMessageHandsFocusThroughFirstRadioButtonAndKeepsInitialCancelFocus() {
        val baseSpec = ChatDeletionPolicy.buildPromptSpec(directChatBothScopes(), DeletionActionType.DELETE_CHAT)
        val longSpec =
            baseSpec.copy(
                message = (1..25).joinToString("\n") { "Deletion warning line $it for both scopes." },
            )
        val dialog = DestructiveActionDialog(context = activity, spec = longSpec, onConfirm = {})
        dialog.show()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val scrollMessage = dialog.findViewById<ScrollView>(R.id.scroll_destructive_message)
        val tvMessage = dialog.findViewById<TextView>(R.id.tv_destructive_message)
        val rgScopes = dialog.findViewById<RadioGroup>(R.id.rg_destructive_scopes)
        val firstRadio = rgScopes.getChildAt(0) as RadioButton
        val btnCancel = dialog.findViewById<Button>(R.id.btn_destructive_cancel)

        scrollMessage.layout(0, 0, 240, 160)
        tvMessage.layout(0, 0, 240, 560)
        assertTrue("Initial focus must remain on Cancel when scopes are visible", btnCancel.isFocused)

        // Pressing D-pad Up from Cancel must not jump directly to ScrollView while scopes sit above it.
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP))
        assertFalse(scrollMessage.isFocused)

        // Moving to the topmost interactive control (first RadioButton) then pressing Up enters the ScrollView.
        firstRadio.requestFocus()
        assertTrue(firstRadio.isFocused)
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        assertTrue("D-pad Up from first RadioButton should focus overflowing warning ScrollView", scrollMessage.isFocused)

        val maxScroll = tvMessage.height - (scrollMessage.height - scrollMessage.paddingTop - scrollMessage.paddingBottom)
        scrollMessage.scrollTo(0, maxScroll)
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        assertTrue("D-pad Down at bottom should return focus to first RadioButton", firstRadio.isFocused)
        dialog.dismiss()
    }

    @Test
    fun shortWarningMessageDoesNotTakeFocusOnDpadUp() {
        val spec = ChatDeletionPolicy.buildLogoutSpec().copy(message = "Short warning.")
        val dialog = DestructiveActionDialog(context = activity, spec = spec, onConfirm = {})
        dialog.show()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val scrollMessage = dialog.findViewById<ScrollView>(R.id.scroll_destructive_message)
        val tvMessage = dialog.findViewById<TextView>(R.id.tv_destructive_message)
        val btnCancel = dialog.findViewById<Button>(R.id.btn_destructive_cancel)
        scrollMessage.layout(0, 0, 240, 200)
        tvMessage.layout(0, 0, 240, 60)

        assertTrue(btnCancel.isFocused)
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP))
        assertFalse("Non-overflowing warning ScrollView should not take focus on D-pad Up", scrollMessage.isFocused)
        dialog.dismiss()
    }
}
