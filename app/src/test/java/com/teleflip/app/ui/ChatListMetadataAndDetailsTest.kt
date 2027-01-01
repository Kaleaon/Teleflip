package com.teleflip.app.ui

import android.text.TextUtils
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.model.BlockedChatLabel
import com.teleflip.app.model.BusinessAwayMessageLabel
import com.teleflip.app.model.BusinessGreetingLabel
import com.teleflip.app.model.ChatListTarget
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatSecondaryMetadata
import com.teleflip.app.model.ChatType
import com.teleflip.app.telegram.TelegramManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.any
import org.mockito.Mockito.eq
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

@RunWith(AndroidJUnit4::class)
class ChatListMetadataAndDetailsTest {
    private fun heavilyFlaggedChat(): ChatModel =
        ChatModel(
            id = 42L,
            title = "Crypto Signals Community",
            lastMessage = "Claim your bonus now",
            time = "10:15",
            unreadCount = 3,
            chatType = ChatType.CHANNEL,
            avatarLetters = "CS",
            verificationWarningState = 1,
            restrictionState = 2,
            paidMessageStarCount = 5L,
            isDeletedAccount = true,
            isInaccessibleUser = true,
            blockListState = BlockedChatLabel.MAIN,
            unreadMentionCount = 4,
            secondaryMetadata =
                ChatSecondaryMetadata(
                    publicUsername = "cryptosignals",
                    userLanguageCode = "en",
                    isMutualContact = true,
                    hasPublicPhoto = true,
                    hasPersonalPhoto = true,
                    isVerified = true,
                    memberCount = 500,
                    administratorCount = 12,
                    canHideMembers = true,
                    canGetStatistics = true,
                    privateCalls = true,
                    boostLevel = 3,
                ),
        )

    private fun secondaryOnlyChat(): ChatModel =
        ChatModel(
            id = 7L,
            title = "Alice Lin",
            lastMessage = "See you at 5!",
            time = "12:34",
            unreadCount = 2,
            chatType = ChatType.DIRECT,
            avatarLetters = "AL",
            secondaryMetadata =
                ChatSecondaryMetadata(
                    userLanguageCode = "en",
                    hasPublicPhoto = true,
                    hasPersonalPhoto = true,
                    isMutualContact = true,
                    isVerified = true,
                    canHideMembers = true,
                    canGetStatistics = true,
                    privateCalls = true,
                ),
        )

    @Test
    @Config(qualifiers = "w240dp-h320dp-mdpi")
    fun chatRowAt240dpKeepsTitleLegibleAndSingleLineBoundedTimeWithAllFlagsActive() {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java).setup()
        val activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)

        val container = FrameLayout(activity)
        activity.setContentView(container)

        val adapter = ChatListAdapter()
        val holder = adapter.onCreateViewHolder(container, 0)
        holder.bind(heavilyFlaggedChat(), 0)

        // 240dp screen minus rv_chats 6dp horizontal padding on each side = 228dp item width.
        val itemWidthPx = 228
        holder.itemView.measure(
            View.MeasureSpec.makeMeasureSpec(itemWidthPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        holder.itemView.layout(0, 0, itemWidthPx, holder.itemView.measuredHeight)

        val tvTitle = holder.itemView.findViewById<TextView>(R.id.tv_chat_title)
        val tvTime = holder.itemView.findViewById<TextView>(R.id.tv_chat_time)
        val titleWrapper = tvTitle.parent as View

        assertEquals("10:15 · Scam", tvTime.text.toString())
        assertEquals(1, tvTime.maxLines)
        assertEquals(TextUtils.TruncateAt.END, tvTime.ellipsize)
        assertTrue("tv_chat_time must stay single-line", tvTime.lineCount <= 1)
        assertTrue("tv_chat_time width (${tvTime.measuredWidth}px) must stay bounded <= 48dp", tvTime.measuredWidth <= 48)
        assertTrue(
            "Title wrapper (${titleWrapper.measuredWidth}px) must keep >= 60% of 136dp detail column (>= 81px)",
            titleWrapper.measuredWidth >= 81,
        )
        assertTrue("tv_chat_title must have visible width", tvTitle.measuredWidth > 0)
        assertEquals(
            "10:15, warning, Telegram marked this chat as a scam",
            tvTime.contentDescription?.toString(),
        )

        controller.destroy()
    }

    @Test
    @Config(qualifiers = "w240dp-h320dp-mdpi")
    fun secondaryOnlyChatRendersOnlyTimeAndPaidChatShowsCompactStarWarning() {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java).setup()
        val activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)
        val container = FrameLayout(activity)
        val adapter = ChatListAdapter()

        val ordinaryHolder = adapter.onCreateViewHolder(container, 0)
        ordinaryHolder.bind(secondaryOnlyChat(), 0)
        val ordinaryTime = ordinaryHolder.itemView.findViewById<TextView>(R.id.tv_chat_time)
        assertEquals("12:34", ordinaryTime.text.toString())
        assertEquals("12:34", ordinaryTime.contentDescription?.toString())

        val paidChat = secondaryOnlyChat().copy(id = 8L, time = "09:40", paidMessageStarCount = 5L)
        val paidHolder = adapter.onCreateViewHolder(container, 1)
        paidHolder.bind(paidChat, 1)
        val paidTime = paidHolder.itemView.findViewById<TextView>(R.id.tv_chat_time)
        assertEquals("09:40 · 5★/msg", paidTime.text.toString())
        assertEquals(
            "09:40, sending a message here costs 5 Telegram Stars",
            paidTime.contentDescription?.toString(),
        )

        controller.destroy()
    }

    @Test
    fun focusedChatOptionsMenuIncludesChatDetailsAndInvokesCallback() {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java).setup()
        val activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)

        val chat = secondaryOnlyChat()
        var openedDetailsFor: ChatModel? = null
        val tm = mock(TelegramManager::class.java)
        `when`(tm.missedCallCount).thenReturn(kotlinx.coroutines.flow.MutableStateFlow(0))
        `when`(tm.storyPosters).thenReturn(kotlinx.coroutines.flow.MutableStateFlow(emptyList()))
        `when`(tm.chats).thenReturn(kotlinx.coroutines.flow.MutableStateFlow(listOf(chat)))
        `when`(tm.chatFolders).thenReturn(kotlinx.coroutines.flow.MutableStateFlow(emptyList()))
        `when`(tm.folderChatIds).thenReturn(kotlinx.coroutines.flow.MutableStateFlow(emptyMap()))

        val dialogs =
            ChatListOptionsDialogs(
                activity = activity,
                telegramManager = tm,
                notify = { _, _ -> },
                commitInputEngines = {},
                holders =
                    ChatListMenuHolders(
                        featureMenus = mock(TelegramFeatureMenus::class.java),
                        storiesDialogs = mock(StoriesDialogs::class.java),
                        reportStatsDialogs = mock(ReportStatsDialogs::class.java),
                        contactsProfileDialogs = mock(ContactsProfileDialogs::class.java),
                        chatMuteBlockedUsersDialogs = mock(ChatMuteBlockedUsersDialogs::class.java),
                        chatFolderAppearanceDialogs = mock(ChatFolderAppearanceDialogs::class.java),
                    ),
                hosts =
                    ChatListOptionsHosts(
                        nav =
                            object : ChatListNavHost {
                                override fun focusedOrTopChat(): ChatModel = chat

                                override fun openConversation(
                                    chat: ChatModel,
                                    targetMessageId: Long?,
                                ) = Unit

                                override fun showSettings() = Unit

                                override fun openBrowser() = Unit

                                override fun showImageBrowser() = Unit
                            },
                        chat =
                            object : ChatListChatHost {
                                override fun archiveOrUnarchive(chat: ChatModel) = Unit

                                override fun showDeleteChat(chat: ChatModel) = Unit

                                override fun activeChatListTarget(): ChatListTarget = ChatListTarget.Main
                            },
                        showChatDetails = { openedDetailsFor = it },
                    ),
            )

        dialogs.showChatListOptionsMenu()
        val rootDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull("Expected root OptionsMenuDialog to be shown", rootDialog)

        val field = OptionsMenuDialog::class.java.getDeclaredField("options")
        field.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val rootOptions = field.get(rootDialog) as List<MenuOption>
        val thisChatOption = rootOptions.firstOrNull { it.title.contains("This Chat:") }
        assertNotNull("Chat Options menu must include This Chat submenu", thisChatOption)
        thisChatOption!!.action.invoke()

        val thisChatDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull("Expected This Chat submenu dialog to be shown", thisChatDialog)
        @Suppress("UNCHECKED_CAST")
        val chatOptions = field.get(thisChatDialog) as List<MenuOption>
        val detailsOption = chatOptions.firstOrNull { it.title.contains("Chat Details") }
        assertNotNull("This Chat submenu must include Chat Details", detailsOption)

        detailsOption!!.action.invoke()
        assertEquals(chat, openedDetailsFor)

        thisChatDialog?.dismiss()
        rootDialog?.dismiss()
        controller.destroy()
    }

    private fun createProfileFlowHarness(
        activity: AppCompatActivity,
        mainContainer: FrameLayout,
        muteBlockedDialogs: ChatMuteBlockedUsersDialogs = mock(ChatMuteBlockedUsersDialogs::class.java),
        telegramManager: TelegramManager = mock(TelegramManager::class.java),
        onRootBound: (View) -> Unit,
    ): ProfileScreenFlow {
        val softkeyManager =
            SoftkeyManager(
                softkeyBar = View(activity),
                tvLeft = TextView(activity),
                tvCenter = TextView(activity),
                tvRight = TextView(activity),
            )
        return ProfileScreenFlow(
            activity = activity,
            state =
                ProfileScreenState(
                    telegramManager = { telegramManager },
                    activeChat = { null },
                    setCurrentScreen = {},
                    swapScreenBinding = { binding ->
                        onRootBound(binding.rootView)
                        mainContainer.removeAllViews()
                        mainContainer.addView(binding.rootView)
                    },
                ),
            views =
                ProfileScreenViews(
                    mainContainer = { mainContainer },
                    softkeyManager = { softkeyManager },
                ),
            actions =
                ProfileScreenActions(
                    commitActiveInputEngines = {},
                    openConversation = {},
                    showChatListScreen = {},
                    rebuildProfileFocusChain = {},
                    updateActiveCallOverlay = {},
                    formatAutoDeleteTimer = { "Off" },
                    showSelfDestructTimerMenu = {},
                    notify = { _, _ -> },
                ),
            dialogs =
                ProfileScreenDialogs(
                    chatHistoryDialogs = { mock(ChatHistoryDialogs::class.java) },
                    chatListOptionsDialogs = { mock(ChatListOptionsDialogs::class.java) },
                    chatMuteBlockedUsersDialogs = { muteBlockedDialogs },
                    groupAdminDialogs = { mock(GroupAdminDialogs::class.java) },
                    forumTopicDialogs = { mock(ForumTopicDialogs::class.java) },
                    inCallScreen = { mock(InCallScreen::class.java) },
                    mediaMessageActions = { mock(MediaMessageActions::class.java) },
                ),
        )
    }

    @Test
    fun profileScreenFlowShowsCuratedHighlightsAndOpensMoreChatDetailsDialog() {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java).setup()
        val activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)

        val mainContainer = FrameLayout(activity)
        activity.setContentView(mainContainer)
        var renderedRoot: View? = null
        val flow = createProfileFlowHarness(activity, mainContainer) { renderedRoot = it }

        val noisyChat =
            heavilyFlaggedChat().withSecondaryMetadata {
                it.copy(
                    secretChatLayer = 158,
                    botHasDescriptionAnimation = true,
                    botHasManager = true,
                    botHasWebAppColors = true,
                    businessGreetingState = BusinessGreetingLabel.stateOf(hasBusinessGreetingMessage = true, inactivityDays = 7),
                    businessAwayState = BusinessAwayMessageLabel.stateOf(hasAwayMessage = true, offlineOnly = true),
                )
            }
        flow.renderProfileScreen(noisyChat)

        val root = renderedRoot
        assertNotNull("ProfileScreenFlow must bind view_profile root", root)
        val highlights = root!!.findViewById<TextView>(R.id.tv_profile_highlights)
        assertEquals(View.VISIBLE, highlights.visibility)
        assertEquals("Scam warning · Sensitive content · Paid messages (5★/msg)", highlights.text.toString())

        val moreDetailsBtn = root.findViewById<Button>(R.id.btn_profile_more_details)
        assertEquals(View.VISIBLE, moreDetailsBtn.visibility)
        assertTrue("More Chat Details button must be focusable", moreDetailsBtn.isFocusable)

        moreDetailsBtn.performClick()
        val dialog = ShadowDialog.getLatestDialog() as? ChatDetailsDialog
        assertNotNull("Clicking More Chat Details must open ChatDetailsDialog", dialog)
        assertTrue(dialog!!.isShowing)

        val sectionsContainer = dialog.findViewById<LinearLayout>(R.id.layout_chat_details_sections)
        val renderedTitles =
            (0 until sectionsContainer.childCount)
                .mapNotNull { sectionsContainer.getChildAt(it) as? SectionHeaderView }
                .map { it.text.toString() }
        assertTrue(renderedTitles.contains("Safety & Status"))
        assertTrue(renderedTitles.contains("Capabilities"))
        assertTrue(renderedTitles.contains("Privacy"))

        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT))
        assertFalse("Right Soft Key must dismiss ChatDetailsDialog", dialog.isShowing)

        controller.destroy()
    }

    @Test
    fun botProfileHidesGroupAndCallControlsAndShowsAboutBotPrivacyPolicyAndBlockBot() {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java).setup()
        val activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)

        val mainContainer = FrameLayout(activity)
        activity.setContentView(mainContainer)
        val muteBlockedDialogs = mock(ChatMuteBlockedUsersDialogs::class.java)
        val tm = mock(TelegramManager::class.java)
        `when`(tm.getDirectChatUserId(9001L)).thenReturn(9001L)
        var renderedRoot: View? = null
        val flow = createProfileFlowHarness(activity, mainContainer, muteBlockedDialogs, tm) { renderedRoot = it }

        val botChat =
            ChatModel(
                id = 9001L,
                title = "Weather Alert Bot",
                lastMessage = "Clear skies",
                time = "10:00",
                unreadCount = 0,
                chatType = ChatType.BOT,
                avatarLetters = "WA",
                secondaryMetadata =
                    ChatSecondaryMetadata(
                        isBot = true,
                        isVerified = true,
                        publicUsername = "weatheralert_bot",
                        botDescription = "Sends severe weather alerts and hourly forecasts.",
                        botShortDescription = "Weather alerts",
                        botPrivacyPolicyUrl = "https://example.com/privacy",
                        botActiveUserCount = 12_000,
                        botHasDescriptionAnimation = true,
                        botHasManager = true,
                        botHasWebAppColors = true,
                    ),
            )

        flow.renderProfileScreen(botChat)

        val root = renderedRoot!!
        assertEquals(View.GONE, root.findViewById<View>(R.id.btn_profile_members).visibility)
        assertEquals(View.GONE, root.findViewById<View>(R.id.btn_profile_forum_topics).visibility)
        assertEquals(View.GONE, root.findViewById<View>(R.id.btn_profile_tg_call).visibility)
        assertEquals(View.GONE, root.findViewById<View>(R.id.btn_profile_cell_call).visibility)
        assertEquals(View.GONE, root.findViewById<View>(R.id.btn_profile_secret_chat).visibility)
        assertEquals(View.GONE, root.findViewById<View>(R.id.btn_profile_encryption_key).visibility)

        val bioLabel = root.findViewById<TextView>(R.id.tv_profile_bio_label)
        val bioText = root.findViewById<TextView>(R.id.tv_profile_bio)
        assertEquals("About Bot", bioLabel.text.toString())
        assertEquals("Sends severe weather alerts and hourly forecasts.", bioText.text.toString())

        val privacyBtn = root.findViewById<Button>(R.id.btn_profile_privacy_policy)
        assertEquals(View.VISIBLE, privacyBtn.visibility)
        assertTrue(privacyBtn.isFocusable)

        val blockBtn = root.findViewById<Button>(R.id.btn_profile_block_user)
        assertEquals(View.VISIBLE, blockBtn.visibility)
        assertTrue(blockBtn.text.toString().contains("Block Bot"))
        blockBtn.performClick()
        verify(muteBlockedDialogs).confirmBlockUser(eq(9001L), eq("Weather Alert Bot") ?: "", any())

        val highlights = root.findViewById<TextView>(R.id.tv_profile_highlights).text.toString()
        assertEquals("Verified · 12K monthly users", highlights)
        assertNull(root.findViewById<View>(R.id.tv_profile_highlights).tag)

        val botWithoutPolicy = botChat.withSecondaryMetadata { it.copy(botPrivacyPolicyUrl = "", botDescription = "") }
        flow.renderProfileScreen(botWithoutPolicy)
        val rootNoPolicy = renderedRoot!!
        assertEquals(View.GONE, rootNoPolicy.findViewById<Button>(R.id.btn_profile_privacy_policy).visibility)
        assertEquals("Weather alerts", rootNoPolicy.findViewById<TextView>(R.id.tv_profile_bio).text.toString())

        controller.destroy()
    }
}
