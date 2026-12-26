package com.teleflip.app.ui

import android.view.KeyEvent
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageReactionSummary
import com.teleflip.app.model.SavedMessagesFilter
import com.teleflip.app.model.SavedMessagesPolicy
import com.teleflip.app.model.SavedMessagesTagModel
import com.teleflip.app.model.SavedMessagesTopicKind
import com.teleflip.app.model.SavedMessagesTopicModel
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
class SavedMessagesDialogsTest {
    private lateinit var controller: ActivityController<AppCompatActivity>
    private lateinit var activity: AppCompatActivity
    private lateinit var telegramManager: TelegramManager
    private lateinit var dialogs: SavedMessagesDialogs

    private val savedChat =
        ChatModel(
            id = 100L,
            title = "Saved Messages",
            lastMessage = "",
            time = "12:00",
            unreadCount = 0,
            chatType = ChatType.DIRECT,
            avatarLetters = "SM",
            isSavedMessages = true,
        )

    private val sampleTopics =
        listOf(
            SavedMessagesTopicModel(topicId = 1L, kind = SavedMessagesTopicKind.MY_NOTES, title = "My Notes"),
            SavedMessagesTopicModel(topicId = 2L, kind = SavedMessagesTopicKind.SAVED_FROM_CHAT, title = "Work"),
        )

    private val sampleTags =
        listOf(
            SavedMessagesTagModel(reactionKey = "emoji:❤️", emoji = "❤️", label = "Favorites", count = 3),
            SavedMessagesTagModel(reactionKey = "emoji:🔥", emoji = "🔥", label = "Urgent", count = 1),
        )

    @Before
    fun setUp() {
        controller = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume().visible()
        activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)
        telegramManager = mock(TelegramManager::class.java)

        `when`(telegramManager.savedMessagesTopics).thenReturn(MutableStateFlow(sampleTopics))
        `when`(telegramManager.savedMessagesTags).thenReturn(
            MutableStateFlow(mapOf(SavedMessagesPolicy.ALL_SAVED_TOPIC_ID to sampleTags)),
        )
        `when`(telegramManager.savedMessagesTopicCount).thenReturn(MutableStateFlow(sampleTopics.size))
        `when`(telegramManager.activeSavedMessagesFilter).thenReturn(MutableStateFlow(SavedMessagesFilter()))

        doAnswer { invocation ->
            val callback = invocation.getArgument<(List<SavedMessagesTagModel>, String?) -> Unit>(1)
            callback(sampleTags, null)
            null
        }.`when`(telegramManager).loadSavedMessagesTags(anyLong(), anyKotlin())

        dialogs =
            SavedMessagesDialogs(
                activity = activity,
                telegramManager = telegramManager,
                notify = { _, _ -> },
                commitInputEngines = {},
                host =
                    object : SavedMessagesHost {
                        override fun openConversation(
                            chat: ChatModel,
                            forceConversation: Boolean,
                        ) = Unit

                        override fun refreshActiveSavedMessagesUI(chat: ChatModel) = Unit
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
    fun hubOptionsAndNestedSubmenus_stepBackToImmediateParent() {
        dialogs.showSavedMessagesHub(savedChat)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val hubDialog = ShadowDialog.getLatestDialog() as SavedMessagesHubDialog
        assertTrue(hubDialog.isShowing)

        // Open Hub Options via Left Softkey
        hubDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val hubOptions = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals("Saved Messages Options", titleOf(hubOptions))

        // Open Pin Topic from Hub Options -> Right Softkey returns to Hub Options
        clickOptionByPrefix(hubOptions, "📌 Pin or Unpin Topic")
        val pinDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals("📌 Pin or Unpin Topic", titleOf(pinDialog))
        pinDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val returnedHubOptions = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals("Saved Messages Options", titleOf(returnedHubOptions))

        // Open Tag Filter -> Rename Tag Picker -> Rename Tag Label prompt -> Back steps all the way back to Hub
        clickOptionByPrefix(returnedHubOptions, "🏷 Filter by Tag")
        val tagFilter = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals("🏷 Filter Saved Messages by Tag", titleOf(tagFilter))

        clickOptionByPrefix(tagFilter, "✏️ Rename a Tag Label...")
        val renamePicker = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals("✏️ Rename Tag Label", titleOf(renamePicker))

        renamePicker.findViewById<RecyclerView>(R.id.rv_menu_options).findViewHolderForAdapterPosition(0)!!.itemView.performClick()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val renamePrompt = ShadowDialog.getLatestDialog() as KeypadTextDialog
        assertTrue(renamePrompt.isShowing)

        // Back from rename prompt -> Rename Tag Picker
        renamePrompt.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val returnedRenamePicker = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals("✏️ Rename Tag Label", titleOf(returnedRenamePicker))

        // Right softkey from Rename Tag Picker -> Tag Filter menu
        returnedRenamePicker.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val returnedTagFilter = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals("🏷 Filter Saved Messages by Tag", titleOf(returnedTagFilter))

        // Open Search prompt from Tag Filter -> Back returns to Tag Filter
        clickOptionByPrefix(returnedTagFilter, "🔍 Search Saved Messages by Text...")
        val searchPrompt = ShadowDialog.getLatestDialog() as KeypadTextDialog
        assertTrue(searchPrompt.isShowing)
        searchPrompt.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val tagFilterAgain = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals("🏷 Filter Saved Messages by Tag", titleOf(tagFilterAgain))

        // Back from Tag Filter -> Hub Options -> Back -> Saved Messages Hub
        tagFilterAgain.onBackPressed()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val hubOptionsAgain = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals("Saved Messages Options", titleOf(hubOptionsAgain))

        hubOptionsAgain.onBackPressed()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val returnedHub = ShadowDialog.getLatestDialog() as SavedMessagesHubDialog
        assertTrue(returnedHub.isShowing)
    }

    @Test
    fun activeFilterBannerAndDirectTagFilter_respectCallerParentOrCloseCleanly() {
        // From Active Filter Banner -> Tag Filter -> Back returns to Active Filter Banner
        dialogs.showActiveFilterBannerMenu(savedChat)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val bannerMenu = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals("Saved Messages Filter", titleOf(bannerMenu))

        clickOptionByPrefix(bannerMenu, "🏷 Switch Tag Filter")
        val tagFilterFromBanner = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals("🏷 Filter Saved Messages by Tag", titleOf(tagFilterFromBanner))

        tagFilterFromBanner.onBackPressed()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val returnedBanner = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertTrue(returnedBanner.isShowing)
        assertEquals("Saved Messages Filter", titleOf(returnedBanner))

        // From Active Filter Banner -> Search prompt -> Back returns to Active Filter Banner
        clickOptionByPrefix(returnedBanner, "🔍 Search Text with Current Filter")
        val searchFromBanner = ShadowDialog.getLatestDialog() as KeypadTextDialog
        searchFromBanner.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val returnedBanner2 = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertTrue(returnedBanner2.isShowing)
        assertEquals("Saved Messages Filter", titleOf(returnedBanner2))
        returnedBanner2.dismiss()

        // Direct showTagFilterMenu (no onBack) closes cleanly on Back
        dialogs.showTagFilterMenu(savedChat)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val directTagFilter = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        directTagFilter.onBackPressed()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertFalse(directTagFilter.isShowing)
    }

    @Test
    fun savedMessageTagLabelPicker_stepsBackFromPromptToPickerThenCaller() {
        val multiTagMessage =
            MessageModel(
                id = 500L,
                chatId = savedChat.id,
                senderName = "Me",
                text = "Tagged note",
                time = "12:00",
                isOutbound = true,
                reactions =
                    listOf(
                        MessageReactionSummary(key = "emoji:❤️", totalCount = 1, isChosen = true),
                        MessageReactionSummary(key = "emoji:🔥", totalCount = 1, isChosen = true),
                    ),
            )
        var callerBackCount = 0
        dialogs.showSavedMessageTagLabelPicker(savedChat, multiTagMessage, onBack = { callerBackCount++ })
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val picker = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals("✏️ Choose Tag to Label", titleOf(picker))

        picker.findViewById<RecyclerView>(R.id.rv_menu_options).findViewHolderForAdapterPosition(0)!!.itemView.performClick()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val prompt = ShadowDialog.getLatestDialog() as KeypadTextDialog
        assertTrue(prompt.isShowing)

        // Cancel prompt -> returns to tag label picker
        prompt.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val returnedPicker = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertTrue(returnedPicker.isShowing)
        assertEquals("✏️ Choose Tag to Label", titleOf(returnedPicker))
        assertEquals(0, callerBackCount)

        // Cancel picker -> invokes caller onBack
        returnedPicker.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertEquals(1, callerBackCount)
    }

    private fun titleOf(dialog: OptionsMenuDialog): String = dialog.findViewById<TextView>(R.id.tv_menu_title).text.toString()

    private fun clickOptionByPrefix(
        dialog: OptionsMenuDialog,
        prefix: String,
    ) {
        val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)
        val count = rv.adapter?.itemCount ?: 0
        for (i in 0 until count) {
            val itemView = rv.findViewHolderForAdapterPosition(i)?.itemView ?: continue
            val label = itemView.findViewById<TextView>(R.id.tv_option_label)?.text?.toString().orEmpty()
            if (label.startsWith(prefix) || label.contains(prefix)) {
                itemView.performClick()
                ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
                return
            }
        }
        throw AssertionError("Option matching '$prefix' not found in dialog '${titleOf(dialog)}'")
    }

    private fun <T> anyKotlin(): T {
        org.mockito.Mockito.any<T>()
        @Suppress("UNCHECKED_CAST")
        return null as T
    }
}
