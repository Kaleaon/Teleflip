package com.teleflip.app.ui

import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.RadioButton
import android.widget.RadioGroup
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
}
