package com.teleflip.app.ui

import android.view.KeyEvent
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.input.InputMode
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.GroupInfoEditPolicy
import com.teleflip.app.model.PaidMessageSettingsPolicy
import com.teleflip.app.telegram.TelegramManager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.anyLong
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.robolectric.Robolectric
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper

@RunWith(AndroidJUnit4::class)
@Config(sdk = [28], qualifiers = "w320dp-h533dp-hdpi")
class GroupAdminDialogsPaidMessagesTest {
    private lateinit var controller: ActivityController<AppCompatActivity>
    private lateinit var activity: AppCompatActivity
    private lateinit var telegramManager: TelegramManager
    private lateinit var dialogs: GroupAdminDialogs
    private val notifications = mutableListOf<Pair<String, Boolean>>()

    private val chat =
        ChatModel(
            id = -1004242L,
            title = "Paid Group",
            lastMessage = "",
            time = "12:00",
            unreadCount = 0,
            chatType = ChatType.GROUP,
            avatarLetters = "PG",
        )

    private val host =
        object : GroupAdminHost {
            override fun showAddMember(chat: ChatModel) = Unit

            override fun showInviteLinks(chat: ChatModel) = Unit

            override fun showJoinRequests(chat: ChatModel) = Unit

            override fun showChatStatistics(chat: ChatModel) = Unit

            override fun showChatBoost(chat: ChatModel) = Unit

            override fun showRecentActions(chat: ChatModel) = Unit

            override fun openConversation(chat: ChatModel) = Unit

            override fun launchGroupPhotoPicker(chatId: Long): Boolean = true
        }

    @Before
    fun setUp() {
        controller = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume().visible()
        activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)
        telegramManager = mock(TelegramManager::class.java)
        notifications.clear()
        dialogs =
            GroupAdminDialogs(
                activity = activity,
                telegramManager = telegramManager,
                notify = { message, isError -> notifications.add(message to isError) },
                commitInputEngines = {},
                host = host,
            )
    }

    @After
    fun tearDown() {
        ShadowDialog.getShownDialogs().forEach { dialog ->
            if (dialog.isShowing) dialog.dismiss()
        }
        ShadowDialog.reset()
        controller.pause().stop().destroy()
        ShadowLooper.idleMainLooper()
    }

    @Test
    fun customAmountDialog_usesLockedIntegerNumericModeAndSubmitsPhysicalDigits() {
        val submittedCounts = mutableListOf<Long>()
        stubGroupInfo(currentStarCount = 0L)
        doAnswer { invocation ->
            submittedCounts.add(invocation.getArgument(1))
            val callback = invocation.getArgument<(Boolean, String?) -> Unit>(2)
            callback(true, null)
            null
        }.`when`(telegramManager).updateGroupPaidMessageStarCount(anyLong(), anyLong(), anyKotlin())

        val keypadDialog = openCustomPaidAmountDialog()
        val engine = keypadDialog.engine
        assertNotNull(engine)
        assertEquals(InputMode.NUMERIC, engine!!.currentMode)
        assertFalse(engine.isModeSwitchingEnabled)
        assertFalse(engine.isSymbolPickerEnabled)
        assertFalse(engine.isPhonePlusEnabled)

        dispatchKey(keypadDialog, KeyEvent.KEYCODE_2)
        dispatchKey(keypadDialog, KeyEvent.KEYCODE_5)
        dispatchKey(keypadDialog, KeyEvent.KEYCODE_0)
        assertEquals("250", keypadDialog.findViewById<LabeledInputView>(R.id.liv_keypad_text_input).editText.text.toString())

        dispatchKey(keypadDialog, KeyEvent.KEYCODE_SOFT_LEFT)

        assertEquals(listOf(250L), submittedCounts)
        assertTrue(notifications.any { (msg, isError) -> msg == "Paid messages: 250 Stars" && !isError })
    }

    @Test
    fun customAmountDialog_preservesExistingAmountAndValidatesRange() {
        stubGroupInfo(currentStarCount = 15L)

        val keypadDialog = openCustomPaidAmountDialog()
        val input: EditText = keypadDialog.findViewById<LabeledInputView>(R.id.liv_keypad_text_input).editText
        assertEquals("15", input.text.toString())

        // Append digits to exceed MAX_STAR_COUNT (10_000) -> 15000
        dispatchKey(keypadDialog, KeyEvent.KEYCODE_0)
        dispatchKey(keypadDialog, KeyEvent.KEYCODE_0)
        dispatchKey(keypadDialog, KeyEvent.KEYCODE_0)
        assertEquals("15000", input.text.toString())

        dispatchKey(keypadDialog, KeyEvent.KEYCODE_SOFT_LEFT)

        verify(telegramManager, never()).updateGroupPaidMessageStarCount(anyLong(), anyLong(), anyKotlin())
        assertTrue(
            notifications.any { (msg, isError) ->
                msg == "Enter a whole number from 0 to ${PaidMessageSettingsPolicy.MAX_STAR_COUNT}" && isError
            },
        )
    }

    private fun stubGroupInfo(currentStarCount: Long) {
        val info =
            GroupInfoEditPolicy.Info(
                title = chat.title,
                description = "",
                canEdit = false,
                canSetPaidMessages = true,
                paidMessageStarCount = currentStarCount,
            )
        doAnswer { invocation ->
            val callback = invocation.getArgument<(GroupInfoEditPolicy.Info?, String?) -> Unit>(1)
            callback(info, null)
            null
        }.`when`(telegramManager).loadGroupInfo(anyLong(), anyKotlin())
    }

    private fun openCustomPaidAmountDialog(): KeypadTextDialog {
        dialogs.showGroupInfoEditMenu(chat)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val editInfoDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        clickOptionContaining(editInfoDialog, "Paid Messages")

        val paidMessagesDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        clickOptionContaining(paidMessagesDialog, "Custom amount")

        return ShadowDialog.getLatestDialog() as KeypadTextDialog
    }

    private fun clickOptionContaining(
        dialog: OptionsMenuDialog,
        needle: String,
    ) {
        val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)
        rv.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(320, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(640, android.view.View.MeasureSpec.AT_MOST),
        )
        rv.layout(0, 0, 320, 640)
        val count = rv.adapter?.itemCount ?: 0
        for (idx in 0 until count) {
            val holder = rv.findViewHolderForAdapterPosition(idx) ?: continue
            val label = holder.itemView.findViewById<TextView>(R.id.tv_option_label)?.text?.toString().orEmpty()
            if (label.contains(needle)) {
                holder.itemView.performClick()
                ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
                return
            }
        }
        throw AssertionError("Menu option containing '$needle' not found")
    }

    private fun dispatchKey(
        dialog: KeypadTextDialog,
        keyCode: Int,
    ) {
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
    }

    private fun <T> anyKotlin(): T {
        org.mockito.Mockito.any<T>()
        @Suppress("UNCHECKED_CAST")
        return null as T
    }
}
