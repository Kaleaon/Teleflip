package com.teleflip.app.ui

import android.view.KeyEvent
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.ForumTopicCreatePolicy
import com.teleflip.app.model.ForumTopicManagePolicy
import com.teleflip.app.model.ForumTopicModel
import com.teleflip.app.model.resolveForTest
import com.teleflip.app.telegram.TelegramManager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.anyLong
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper

@RunWith(AndroidJUnit4::class)
@Config(sdk = [28], qualifiers = "w320dp-h533dp-hdpi")
class ForumTopicDialogsTest {
    private lateinit var controller: ActivityController<AppCompatActivity>
    private lateinit var activity: AppCompatActivity
    private lateinit var telegramManager: TelegramManager
    private lateinit var dialogs: ForumTopicDialogs

    private val forumChat =
        ChatModel(
            id = 99L,
            title = "Dev Forum",
            lastMessage = "",
            time = "12:00",
            unreadCount = 0,
            chatType = ChatType.GROUP,
            avatarLetters = "DF",
            isForum = true,
        )

    private val topics =
        listOf(
            ForumTopicModel(topicId = 10L, name = "Announcements", isPinned = true),
            ForumTopicModel(topicId = 20L, name = "Support"),
        )

    @Before
    fun setUp() {
        controller = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume().visible()
        activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)
        telegramManager = mock(TelegramManager::class.java)
        doAnswer { invocation ->
            val callback = invocation.getArgument<(List<ForumTopicModel>) -> Unit>(1)
            callback(topics)
            null
        }.`when`(telegramManager).loadForumTopics(anyLong(), anyKotlin())
        `when`(telegramManager.forumTopicRights(anyLong())).thenReturn(
            ForumTopicManagePolicy.ChatRights(canManageTopics = true, canDeleteMessages = true),
        )
        dialogs =
            ForumTopicDialogs(
                activity = activity,
                telegramManager = telegramManager,
                notify = { _, _ -> },
                commitInputEngines = {},
                host =
                    object : ForumTopicHost {
                        override fun openConversation(
                            chat: ChatModel,
                            forceConversation: Boolean,
                        ) = Unit
                    },
            )
    }

    @After
    fun tearDown() {
        ShadowDialog.getShownDialogs().forEach { dialog ->
            if (dialog.isShowing) dialog.dismiss()
        }
        controller.pause().stop().destroy()
        ShadowLooper.idleMainLooper()
    }

    @Test
    fun manageTopicsHierarchy_backStepsThroughRenameActionsPickerAndTopicsMenu() {
        dialogs.showForumTopicsMenu(forumChat)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val rootMenu = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        clickOptionByTitle(rootMenu, ForumTopicManagePolicy.MANAGE_MENU_LABEL)

        val managePicker = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals(ForumTopicManagePolicy.MANAGE_PICKER_TITLE, titleOf(managePicker))

        // Open Topic Actions for "Support"
        managePicker.findViewById<RecyclerView>(R.id.rv_menu_options).findViewHolderForAdapterPosition(1)!!.itemView.performClick()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val actionsMenu = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals(ForumTopicManagePolicy.topicActionsTitle(topics[1]).resolveForTest(), titleOf(actionsMenu))

        // Open Rename prompt
        clickOptionByTitle(actionsMenu, "Rename topic")
        val renamePrompt = ShadowDialog.getLatestDialog() as KeypadTextDialog
        assertTrue(renamePrompt.isShowing)

        // Back from Rename prompt -> returns to Topic Actions menu
        renamePrompt.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val returnedActions = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertTrue(returnedActions.isShowing)
        assertEquals(ForumTopicManagePolicy.topicActionsTitle(topics[1]).resolveForTest(), titleOf(returnedActions))

        // Right softkey from Topic Actions menu -> returns to Manage Topics picker
        returnedActions.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val returnedPicker = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertTrue(returnedPicker.isShowing)
        assertEquals(ForumTopicManagePolicy.MANAGE_PICKER_TITLE, titleOf(returnedPicker))

        // Back from Manage Topics picker -> returns to Forum Topics menu
        returnedPicker.onBackPressedDispatcher.onBackPressed()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val returnedRoot = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertTrue(returnedRoot.isShowing)
        assertEquals("🧵 Forum Topics (${forumChat.title})", titleOf(returnedRoot))
    }

    @Test
    fun createTopicColourPicker_backReturnsToNamePromptThenTopicsMenu() {
        dialogs.showForumTopicsMenu(forumChat)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val rootMenu = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        clickOptionByTitle(rootMenu, "➕ Create New Topic Thread")

        val namePrompt = ShadowDialog.getLatestDialog() as KeypadTextDialog
        val input = namePrompt.findViewById<LabeledInputView>(R.id.liv_keypad_text_input).editText
        input.setText("Releases")
        namePrompt.findViewById<android.widget.Button>(R.id.btn_keypad_text_submit).performClick()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val colourPicker = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals(ForumTopicCreatePolicy.colourMenuTitle("Releases"), titleOf(colourPicker))

        // Back from colour picker -> returns to name prompt with "Releases" preserved
        colourPicker.onBackPressedDispatcher.onBackPressed()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val returnedPrompt = ShadowDialog.getLatestDialog() as KeypadTextDialog
        assertTrue(returnedPrompt.isShowing)
        assertEquals(
            "Releases",
            returnedPrompt.findViewById<LabeledInputView>(R.id.liv_keypad_text_input).editText.text.toString(),
        )

        // Back from name prompt -> returns to Forum Topics menu
        returnedPrompt.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val returnedRoot = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertTrue(returnedRoot.isShowing)
        assertEquals("🧵 Forum Topics (${forumChat.title})", titleOf(returnedRoot))
    }

    private fun titleOf(dialog: OptionsMenuDialog): String = dialog.findViewById<TextView>(R.id.tv_menu_title).text.toString()

    private fun clickOptionByTitle(
        dialog: OptionsMenuDialog,
        expectedTitle: String,
    ) {
        val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)
        val count = rv.adapter?.itemCount ?: 0
        for (i in 0 until count) {
            val itemView = rv.findViewHolderForAdapterPosition(i)?.itemView ?: continue
            val label = itemView.findViewById<TextView>(R.id.tv_option_label)?.text?.toString()
            if (label == expectedTitle) {
                itemView.performClick()
                ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
                return
            }
        }
        throw AssertionError("Option '$expectedTitle' not found in dialog '${titleOf(dialog)}'")
    }

    private fun <T> anyKotlin(): T {
        org.mockito.Mockito.any<T>()
        @Suppress("UNCHECKED_CAST")
        return null as T
    }
}
