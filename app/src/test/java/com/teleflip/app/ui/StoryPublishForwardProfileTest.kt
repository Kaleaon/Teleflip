// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.net.Uri
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.ContactModel
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.UserProfileModel
import com.teleflip.app.telegram.StorySummary
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.anyInt
import org.mockito.Mockito.anyLong
import org.mockito.Mockito.anyString
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper

@RunWith(AndroidJUnit4::class)
class StoryPublishForwardProfileTest {
    private lateinit var activity: AppCompatActivity
    private lateinit var telegramManager: TelegramManager
    private lateinit var dialogs: StoriesDialogs
    private val notifications = mutableListOf<Pair<String, Boolean>>()
    private var lastChatPickerConfig: ChatPickerConfig? = null

    @Before
    fun setUp() {
        notifications.clear()
        lastChatPickerConfig = null
        activity = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume().get()
        activity.setTheme(R.style.Theme_TeleFlip)
        telegramManager = mock(TelegramManager::class.java)
        `when`(telegramManager.keypadTimeoutMs).thenReturn(500L)
        `when`(telegramManager.currentUser).thenReturn(MutableStateFlow(UserProfileModel(1L, "Me", "", "")))
        `when`(telegramManager.contacts).thenReturn(
            MutableStateFlow(
                listOf(
                    ContactModel(10L, "Elena", "Rostova", "", "elena_r"),
                    ContactModel(20L, "Marcus", "Vance", "", "marcus"),
                ),
            ),
        )
        `when`(telegramManager.chats).thenReturn(
            MutableStateFlow(
                listOf(
                    chat(100L, "Elena Rostova", ChatType.DIRECT),
                    chat(200L, "Field Channel", ChatType.CHANNEL),
                    chat(300L, "Secret Chat", ChatType.DIRECT, isSecretChat = true),
                ),
            ),
        )
        dialogs =
            StoriesDialogs(
                activity = activity,
                telegramManager = telegramManager,
                notify = { msg, isErr -> notifications.add(msg to isErr) },
                commitInputEngines = {},
                host =
                    object : StoriesHost {
                        override fun launchStoryPicker(mimeType: String) = Unit

                        override fun takePickerUriPermission(uri: Uri): Boolean = true

                        override fun openMediaViewer(
                            msg: MessageModel,
                            onStepAdjacent: ((Int) -> Boolean)?,
                            onOptions: (() -> Unit)?,
                        ): MediaViewerDialog = error("Not expected")

                        override fun showChatPickerDialog(config: ChatPickerConfig) {
                            lastChatPickerConfig = config
                        }
                    },
            )
    }

    @Test
    fun postStoryOptionsMenuCyclesPeriodTogglesFlagsAndSelectsUsers() {
        var capturedOptions: StorySummary.PostOptions? = null
        doAnswer { invocation ->
            capturedOptions = invocation.getArgument(3)
            @Suppress("UNCHECKED_CAST")
            val cb = invocation.getArgument<(Boolean, String?) -> Unit>(4)
            cb(true, null)
            null
        }.`when`(telegramManager).postStory(anyString(), anyKotlin(), anyString(), anyKotlin(), anyKotlin())

        val captionMethod =
            StoriesDialogs::class.java.getDeclaredMethod(
                "showStoryCaptionDialog",
                String::class.java,
                StorySummary.StoryKind::class.java,
            ).apply { isAccessible = true }
        captionMethod.invoke(dialogs, "/tmp/story.jpg", StorySummary.StoryKind.PHOTO)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        (ShadowDialog.getLatestDialog() as KeypadTextDialog).findViewById<Button>(R.id.btn_keypad_text_submit).performClick()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        var optionsDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals("Post Story Options", optionsDialog.findViewById<TextView>(R.id.tv_menu_title).text.toString())
        // Row 2: cycle expiration 24h -> 48h
        clickOption(optionsDialog, 1)
        optionsDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        // Row 4: toggle Pin to profile Off -> On
        clickOption(optionsDialog, 3)
        optionsDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        // Row 5: toggle Protect content Off -> On
        clickOption(optionsDialog, 4)
        optionsDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog

        val updatedLabels = optionLabels(optionsDialog)
        assertTrue(updatedLabels[1].contains("48 hours"))
        assertTrue(updatedLabels[3].contains("On"))
        assertTrue(updatedLabels[4].contains("On"))

        // Row 3: Who can see -> pick Selected users (index 3) -> select Elena -> confirm
        clickOption(optionsDialog, 2)
        val audienceDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        clickOption(audienceDialog, 3)

        var userPicker = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        clickOption(userPicker, 1)
        userPicker = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        clickOption(userPicker, 0)

        // Back on Post Story Options -> Row 1: Post story now
        val refreshedOptions = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertTrue(optionLabels(refreshedOptions)[2].contains("Selected (1)"))
        clickOption(refreshedOptions, 0)

        assertNotNull(capturedOptions)
        assertEquals(48 * 3600, capturedOptions!!.activePeriodSeconds)
        assertEquals(StorySummary.PostPrivacy.SELECTED_USERS, capturedOptions!!.privacy)
        assertEquals(listOf(10L), capturedOptions!!.selectedUserIds)
        assertTrue(capturedOptions!!.isPostedToChatPage)
        assertTrue(capturedOptions!!.protectContent)
    }

    @Test
    fun storyActionsShowsForwardOnlyWhenAllowedAndForwardsStory() {
        var forwardedCall: Triple<Long, Long, Int>? = null
        doAnswer { invocation ->
            forwardedCall = Triple(invocation.getArgument(0), invocation.getArgument(1), invocation.getArgument(2))
            @Suppress("UNCHECKED_CAST")
            val cb = invocation.getArgument<(Boolean, String?) -> Unit>(3)
            cb(true, null)
            null
        }.`when`(telegramManager).forwardStory(anyLong(), anyLong(), anyInt(), anyKotlin())

        val actionsMethod =
            StoriesDialogs::class.java.getDeclaredMethod(
                "showStoryActionsMenu",
                Long::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                StorySummary.StoryDetail::class.java,
                Function1::class.java,
                Function0::class.java,
                Function0::class.java,
                MenuOption::class.java,
            ).apply { isAccessible = true }

        // 1. Not forwardable -> no Forward to chat item
        val blocked = StorySummary.StoryDetail(StorySummary.StoryKind.LIVE, "Hi", 1000, canBeForwarded = false)
        actionsMethod.invoke(dialogs, 100L, 7, blocked, { _: StorySummary.StoryDetail -> }, {}, null, null)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val blockedDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertFalse(optionLabels(blockedDialog).any { it.contains("Forward to chat") })
        blockedDialog.dismiss()

        // 2. Forwardable -> clicking Forward to chat opens chat picker and sends forwardStory
        val allowed = StorySummary.StoryDetail(StorySummary.StoryKind.LIVE, "Hi", 1000, canBeForwarded = true)
        actionsMethod.invoke(dialogs, 100L, 7, allowed, { _: StorySummary.StoryDetail -> }, {}, null, null)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val allowedDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val labels = optionLabels(allowedDialog)
        val forwardIdx = labels.indexOfFirst { it.contains("Forward to chat") }
        assertTrue("Expected Forward to chat option", forwardIdx >= 0)
        allowedDialog.findViewById<RecyclerView>(R.id.rv_menu_options).findViewHolderForAdapterPosition(forwardIdx)!!.itemView.performClick()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        assertNotNull(lastChatPickerConfig)
        assertEquals("Next", lastChatPickerConfig!!.confirmLabel)
        assertTrue(lastChatPickerConfig!!.excludeSecretChats)
        assertFalse(lastChatPickerConfig!!.chats.any { it.isSecretChat })
        lastChatPickerConfig!!.onChatsChosen(listOf(chat(200L, "Field Channel", ChatType.CHANNEL)))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val composeDialog = ShadowDialog.getLatestDialog() as? ForwardComposeDialog
        assertNotNull("Expected ForwardComposeDialog for story forward", composeDialog)
        assertEquals(View.GONE, composeDialog!!.rowHideSender.visibility)
        assertEquals(View.GONE, composeDialog.rowRemoveCaption.visibility)
        composeDialog.dispatchKeyEvent(
            android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_SOFT_LEFT),
        )
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        assertEquals(Triple(200L, 100L, 7), forwardedCall)
        assertTrue(notifications.any { it.first.contains("Field Channel") && !it.second })
    }

    @Test
    fun profileScreenShowsPostedStoriesForUsersAndChannelsAndHidesForSecretChats() {
        val container = FrameLayout(activity)
        val softkeyBar = View(activity)
        val tvLeft = TextView(activity)
        val tvCenter = TextView(activity)
        val tvRight = TextView(activity)
        val softkeyManager = SoftkeyManager(softkeyBar, tvLeft, tvCenter, tvRight)
        val postedEntries =
            listOf(
                StorySummary.AlbumStoryChoice(50, 1_800_000_000, StorySummary.StoryKind.LIVE, "Pinned story"),
            )
        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            val cb = invocation.getArgument<(List<StorySummary.AlbumStoryChoice>, Int, String?) -> Unit>(3)
            cb(postedEntries, 4, null)
            null
        }.`when`(telegramManager).fetchPostedStories(anyLong(), anyInt(), anyInt(), anyKotlin())

        var activeBinding: ProfileBinding? = null
        val flow =
            ProfileScreenFlow(
                activity = activity,
                state =
                    ProfileScreenState(
                        telegramManager = { telegramManager },
                        activeChat = { null },
                        setCurrentScreen = {},
                        swapScreenBinding = { binding ->
                            activeBinding = binding
                            container.removeAllViews()
                            container.addView(binding.rootView)
                        },
                    ),
                views = ProfileScreenViews(mainContainer = { container }, softkeyManager = { softkeyManager }),
                actions =
                    ProfileScreenActions(
                        commitActiveInputEngines = {},
                        openConversation = {},
                        showChatListScreen = {},
                        rebuildProfileFocusChain = {},
                        updateActiveCallOverlay = {},
                        formatAutoDeleteTimer = { "Off" },
                        showSelfDestructTimerMenu = {},
                        notify = { msg, isErr -> notifications.add(msg to isErr) },
                    ),
                dialogs =
                    ProfileScreenDialogs(
                        chatHistoryDialogs = { mock(ChatHistoryDialogs::class.java) },
                        chatListOptionsDialogs = { mock(ChatListOptionsDialogs::class.java) },
                        chatMuteBlockedUsersDialogs = { mock(ChatMuteBlockedUsersDialogs::class.java) },
                        groupAdminDialogs = { mock(GroupAdminDialogs::class.java) },
                        forumTopicDialogs = { mock(ForumTopicDialogs::class.java) },
                        inCallScreen = { mock(InCallScreen::class.java) },
                        mediaMessageActions = { mock(MediaMessageActions::class.java) },
                        storiesDialogs = { dialogs },
                    ),
            )

        // User profile: button visible with count and opens posted stories browser
        flow.renderProfileScreen(chat(100L, "Elena Rostova", ChatType.DIRECT))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val btn = activeBinding!!.rootView.findViewById<Button>(R.id.btn_profile_posted_stories)
        assertEquals(View.VISIBLE, btn.visibility)
        assertEquals("📖 Posted Stories (4)", btn.text.toString())
        assertTrue(activeBinding!!.profileFocusControls.contains(btn))

        activeBinding!!.profileSoftkeyUpdater?.invoke(btn)
        assertEquals("Open", tvLeft.text.toString())
        assertEquals("Select", tvCenter.text.toString())
        assertEquals("Back", tvRight.text.toString())

        btn.performClick()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val postedDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(postedDialog)
        assertTrue(postedDialog!!.findViewById<TextView>(R.id.tv_menu_title).text.toString().contains("Posted Stories"))
        postedDialog.dismiss()

        // Secret chat: button hidden
        flow.renderProfileScreen(chat(300L, "Secret", ChatType.DIRECT, isSecretChat = true))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val secretBtn = activeBinding!!.rootView.findViewById<Button>(R.id.btn_profile_posted_stories)
        assertEquals(View.GONE, secretBtn.visibility)
    }

    private fun chat(
        id: Long,
        title: String,
        chatType: ChatType,
        isSecretChat: Boolean = false,
    ): ChatModel =
        ChatModel(
            id = id,
            title = title,
            lastMessage = "",
            time = "",
            unreadCount = 0,
            avatarLetters = title.take(2).uppercase(),
            chatType = chatType,
            isSecretChat = isSecretChat,
        )

    private fun clickOption(
        dialog: OptionsMenuDialog,
        index: Int,
    ) {
        val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)
        rv.measure(
            View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY),
        )
        rv.layout(0, 0, 320, 480)
        rv.findViewHolderForAdapterPosition(index)!!.itemView.performClick()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
    }

    private fun optionLabels(dialog: OptionsMenuDialog): List<String> {
        val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)
        rv.measure(
            View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
        )
        rv.layout(0, 0, 320, 800)
        val count = rv.adapter?.itemCount ?: 0
        return (0 until count).mapNotNull { idx ->
            rv.findViewHolderForAdapterPosition(idx)?.itemView?.findViewById<TextView>(R.id.tv_option_label)?.text?.toString()
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> anyKotlin(): T {
        org.mockito.Mockito.any<T>()
        return null as T
    }
}
