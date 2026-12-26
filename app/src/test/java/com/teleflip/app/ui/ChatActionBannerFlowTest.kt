package com.teleflip.app.ui

import android.content.res.Configuration
import android.os.Looper
import android.view.ContextThemeWrapper
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.model.ChatActionBarInfo
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatSecondaryMetadata
import com.teleflip.app.model.ChatType
import com.teleflip.app.telegram.TelegramManager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.any
import org.mockito.Mockito.anyLong
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowDialog

@RunWith(AndroidJUnit4::class)
@LooperMode(LooperMode.Mode.PAUSED)
class ChatActionBannerFlowTest {
    private lateinit var controller: ActivityController<AppCompatActivity>
    private lateinit var activity: AppCompatActivity
    private lateinit var root: View
    private lateinit var binding: ConversationBinding
    private lateinit var tvLeft: TextView
    private lateinit var tvCenter: TextView
    private lateinit var tvRight: TextView
    private lateinit var softkeyManager: SoftkeyManager
    private lateinit var telegramManager: TelegramManager

    private var restoreFocusCalls = 0
    private var reportedChatId: Long? = null
    private var blockedUserId: Long? = null
    private var inviteMembersChatId: Long? = null
    private val notifications = mutableListOf<Pair<String, Boolean>>()

    @Before
    fun setUp() {
        controller = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume().visible()
        activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)
        val container = FrameLayout(activity)
        root = LayoutInflater.from(activity).inflate(R.layout.view_chat_conversation, container, false)
        container.addView(root)
        activity.setContentView(container)
        binding = ConversationBinding(root, chatId = 100L)

        tvLeft = TextView(activity)
        tvCenter = TextView(activity)
        tvRight = TextView(activity)
        softkeyManager = SoftkeyManager(tvLeft, tvCenter, tvRight)

        telegramManager = mock(TelegramManager::class.java)
        `when`(telegramManager.getDirectChatUserId(anyLong())).thenReturn(777L)
        `when`(telegramManager.keypadTimeoutMs).thenReturn(500L)
    }

    @After
    fun tearDown() {
        controller.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun buildFlow(): ChatActionBannerFlow =
        ChatActionBannerFlow(
            activity = activity,
            telegramManager = { telegramManager },
            views =
                ChatActionBannerViews(
                    layoutActionBanner = { binding.layoutChatActionBanner },
                    tvActionBannerText = { binding.tvActionBannerText },
                    btnPrimary = { binding.btnActionBannerPrimary },
                    btnSecondary = { binding.btnActionBannerSecondary },
                    btnDismiss = { binding.btnActionBannerDismiss },
                ),
            actions =
                ChatActionBannerActions(
                    audioCaptureMode = { AudioCaptureMode.NONE },
                    softkeyManager = { softkeyManager },
                    conversationRightSoftkeyLabel = { "Back" },
                    handleConversationRightSoftkey = {},
                    clearFocusedMessageId = {},
                    restoreFocusAfterBannerHidden = { restoreFocusCalls++ },
                    commitInputEngines = {},
                    notify = { msg, isErr -> notifications.add(msg to isErr) },
                    showReportChatMenu = { reportedChatId = it.id },
                    confirmBlockUser = { userId, _ -> blockedUserId = userId },
                    showAddMemberToGroupMenu = { inviteMembersChatId = it.id },
                ),
        )

    private fun sampleChat(
        state: Int,
        info: ChatActionBarInfo? = null,
    ): ChatModel =
        ChatModel(
            id = 100L,
            title = "Alex Rivera",
            lastMessage = "Hi",
            time = "2:14 PM",
            unreadCount = 1,
            chatType = ChatType.DIRECT,
            avatarLetters = "AR",
            actionBarInfo = info,
            secondaryMetadata = ChatSecondaryMetadata(actionBarState = state),
        )

    @Test
    fun allSevenVariants_renderExpectedCopyAndButtons() {
        val flow = buildFlow()

        flow.updateActionBanner(sampleChat(1, ChatActionBarInfo(state = 1, canUnarchive = false)))
        assertEquals(View.VISIBLE, binding.layoutChatActionBanner?.visibility)
        assertEquals("Unknown sender", binding.tvActionBannerText?.text.toString())
        assertEquals("Report", binding.btnActionBannerPrimary?.text.toString())
        assertEquals(View.GONE, binding.btnActionBannerSecondary?.visibility)

        flow.updateActionBanner(sampleChat(2))
        assertEquals("Not in contacts", binding.tvActionBannerText?.text.toString())
        assertEquals("Add", binding.btnActionBannerPrimary?.text.toString())

        flow.updateActionBanner(sampleChat(3))
        assertEquals("Share phone number?", binding.tvActionBannerText?.text.toString())
        assertEquals("Share", binding.btnActionBannerPrimary?.text.toString())

        flow.updateActionBanner(sampleChat(4, ChatActionBarInfo(state = 4, canUnarchive = true)))
        assertEquals("Unknown sender", binding.tvActionBannerText?.text.toString())
        assertEquals("Add", binding.btnActionBannerPrimary?.text.toString())
        assertEquals(View.VISIBLE, binding.btnActionBannerSecondary?.visibility)
        assertEquals("Report/Block", binding.btnActionBannerSecondary?.text.toString())

        flow.updateActionBanner(sampleChat(5))
        assertEquals("Invite members", binding.tvActionBannerText?.text.toString())
        assertEquals("Invite", binding.btnActionBannerPrimary?.text.toString())

        flow.updateActionBanner(
            sampleChat(
                6,
                ChatActionBarInfo(
                    state = 6,
                    joinRequestTitle = "Flip News",
                    joinRequestIsChannel = true,
                    joinRequestDate = 1_700_000_000,
                ),
            ),
        )
        assertEquals("Join channel: Flip News", binding.tvActionBannerText?.text.toString())
        assertEquals("Info", binding.btnActionBannerPrimary?.text.toString())

        flow.updateActionBanner(sampleChat(7))
        assertEquals("Bot invite", binding.tvActionBannerText?.text.toString())
        assertEquals("Report", binding.btnActionBannerPrimary?.text.toString())
        assertEquals("Block", binding.btnActionBannerSecondary?.text.toString())

        flow.updateActionBanner(sampleChat(0))
        assertEquals(View.GONE, binding.layoutChatActionBanner?.visibility)
    }

    @Test
    fun focusingBanner_updatesSoftkeysAndLeftSoftkeyDismissesAndRestoresFocus() {
        val dismissedChatIds = mutableListOf<Long>()
        doAnswer { invocation ->
            dismissedChatIds.add(invocation.getArgument(0))
            @Suppress("UNCHECKED_CAST")
            val cb = invocation.getArgument<(Boolean, String?) -> Unit>(1)
            cb(true, null)
            null
        }.`when`(telegramManager).removeChatActionBar(anyLong(), anyKotlin())

        val flow = buildFlow()
        flow.updateActionBanner(sampleChat(4, ChatActionBarInfo(state = 4)))

        assertTrue(flow.focusBannerPrimary())
        assertEquals("Dismiss", tvLeft.text.toString())
        assertEquals("Add", tvCenter.text.toString())
        assertEquals("Back", tvRight.text.toString())

        val handled =
            softkeyManager.handleKeyEvent(
                KeyEvent.KEYCODE_SOFT_LEFT,
                KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT),
            )
        assertTrue(handled)
        assertEquals(listOf(100L), dismissedChatIds)
        assertEquals(View.GONE, binding.layoutChatActionBanner?.visibility)
        assertEquals(1, restoreFocusCalls)
        assertTrue(notifications.any { !it.second && it.first.contains("dismissed", ignoreCase = true) })
    }

    @Test
    fun sharePhoneNumber_confirmsAndCallsTdLibFlow() {
        val sharedUserIds = mutableListOf<Long>()
        doAnswer { invocation ->
            sharedUserIds.add(invocation.getArgument(0))
            @Suppress("UNCHECKED_CAST")
            val cb = invocation.getArgument<(Boolean, String?) -> Unit>(1)
            cb(true, null)
            null
        }.`when`(telegramManager).sharePhoneNumber(anyLong(), anyKotlin())

        val flow = buildFlow()
        flow.updateActionBanner(sampleChat(3))
        binding.btnActionBannerPrimary?.performClick()
        shadowOf(Looper.getMainLooper()).idle()

        val dialog = ShadowDialog.getLatestDialog()
        assertTrue(dialog != null && dialog.isShowing)
        val positive = dialog!!.findViewById<Button>(R.id.btn_prompt_positive)
        positive.performClick()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(listOf(777L), sharedUserIds)
        assertTrue(notifications.any { !it.second && it.first.contains("Phone number shared") })
    }

    @Test
    fun directActions_invokeReportBlockAndInviteCallbacks() {
        val flow = buildFlow()

        flow.updateActionBanner(sampleChat(1))
        binding.btnActionBannerPrimary?.performClick()
        assertEquals(100L, reportedChatId)

        flow.updateActionBanner(sampleChat(5))
        binding.btnActionBannerPrimary?.performClick()
        assertEquals(100L, inviteMembersChatId)

        flow.updateActionBanner(sampleChat(7))
        binding.btnActionBannerSecondary?.performClick()
        assertEquals(777L, blockedUserId)
    }

    @Test
    fun liveUpdateToEmptyState_hidesBannerAndRestoresFocusWhenFocused() {
        val flow = buildFlow()
        flow.updateActionBanner(sampleChat(2))
        assertTrue(flow.focusBannerPrimary())
        assertTrue(binding.btnActionBannerPrimary?.hasFocus() == true)

        flow.updateActionBanner(sampleChat(0))
        assertEquals(View.GONE, binding.layoutChatActionBanner?.visibility)
        assertEquals(1, restoreFocusCalls)
    }

    @Test
    fun dpadNavigation_stepsBetweenBannerButtonsAndPinnedBanner() {
        val flow = buildFlow()
        flow.updateActionBanner(sampleChat(4, ChatActionBarInfo(state = 4)))
        binding.layoutPinnedBanner?.visibility = View.VISIBLE

        var cycledDelta = 0
        var steppedBelowMessages = false
        val dpadFlow =
            ConversationDpadFlow(
                activity = activity,
                inlineBotDrawerController = { mock(InlineBotDrawerController::class.java) },
                views =
                    ConversationDpadViews(
                        rvMessages = { binding.rvMessages },
                        etComposeInput = { binding.etComposeInput },
                        btnSendMessage = { binding.btnSendMessage },
                        btnCancelReplyEdit = { binding.btnCancelReplyEdit },
                        layoutReplyEditBar = { binding.layoutReplyEditBar },
                        layoutPinnedBanner = { binding.layoutPinnedBanner },
                        actionBannerButtons = { flow.visibleButtons() },
                    ),
                actions =
                    ConversationDpadActions(
                        messageCount = { 0 },
                        composeHasPendingInput = { false },
                        focusActiveCallOverlayIfVisible = { false },
                        focusMessageAt = { _, _ -> },
                        focusConversationZoneBelowMessages = {
                            steppedBelowMessages = true
                            true
                        },
                        focusConversationZoneAboveCompose = { _, _, _, _ -> false },
                        requestOlderMessagesFromTop = {},
                        clearFocusedMessageId = {},
                        focusActionBannerIfVisible = { flow.focusBannerPrimary() },
                        cycleTopBanner = { delta ->
                            cycledDelta = delta
                            binding.layoutPinnedBanner?.requestFocus() == true
                        },
                    ),
            )

        assertTrue(flow.focusBannerPrimary())
        assertTrue(binding.btnActionBannerPrimary?.hasFocus() == true)

        assertTrue(dpadFlow.handleConversationDpadKey(KeyEvent.KEYCODE_DPAD_RIGHT))
        assertTrue(binding.btnActionBannerSecondary?.hasFocus() == true)

        assertTrue(dpadFlow.handleConversationDpadKey(KeyEvent.KEYCODE_DPAD_RIGHT))
        assertTrue(binding.btnActionBannerDismiss?.hasFocus() == true)

        assertTrue(dpadFlow.handleConversationDpadKey(KeyEvent.KEYCODE_DPAD_RIGHT))
        assertEquals(1, cycledDelta)
        assertTrue(binding.layoutPinnedBanner?.hasFocus() == true)
        assertFalse(binding.btnActionBannerDismiss?.hasFocus() == true)

        assertTrue(dpadFlow.handleConversationDpadKey(KeyEvent.KEYCODE_DPAD_DOWN))
        assertTrue(steppedBelowMessages)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun narrow240dpDualButtonStates_stackLabelAboveButtonsAt1xAnd13x() {
        val dualButtonCases =
            listOf(
                sampleChat(
                    ChatActionBannerFlow.STATE_REPORT_ADD_BLOCK,
                    ChatActionBarInfo(state = ChatActionBannerFlow.STATE_REPORT_ADD_BLOCK, canUnarchive = true),
                ),
                sampleChat(
                    ChatActionBannerFlow.STATE_REPORT_SPAM,
                    ChatActionBarInfo(state = ChatActionBannerFlow.STATE_REPORT_SPAM, canUnarchive = true),
                ),
                sampleChat(
                    ChatActionBannerFlow.STATE_BOT_INVITE,
                    ChatActionBarInfo(state = ChatActionBannerFlow.STATE_BOT_INVITE),
                ),
            )

        for (fontScale in listOf(1.0f, 1.3f)) {
            for (chat in dualButtonCases) {
                val (scaledRoot, scaledBinding) = inflateConversationAtFontScale(fontScale)
                buildFlowFor(scaledBinding).updateActionBanner(chat)
                measureAndLayoutAtWidthDp(scaledRoot, widthDp = 240)

                val banner = scaledBinding.layoutChatActionBanner as LinearLayout
                val tvText = scaledBinding.tvActionBannerText!!
                val btnPrimary = scaledBinding.btnActionBannerPrimary!!
                val btnSecondary = scaledBinding.btnActionBannerSecondary!!
                val btnDismiss = scaledBinding.btnActionBannerDismiss!!
                val buttonRow = btnPrimary.parent as LinearLayout
                val density = scaledRoot.context.resources.displayMetrics.density
                val widthPx = (240 * density).toInt()
                val minBtnHeightPx = (28 * density).toInt()
                val expectedInnerWidth = banner.width - banner.paddingStart - banner.paddingEnd

                assertEquals(LinearLayout.VERTICAL, banner.orientation)
                assertEquals(LinearLayout.HORIZONTAL, buttonRow.orientation)
                assertEquals(
                    "Label should span full inner width at scale=$fontScale state=${chat.actionBarState}",
                    expectedInnerWidth,
                    tvText.width,
                )
                assertTrue(
                    "Label bottom (${tvText.bottom}) must not overlap button row top (${buttonRow.top})",
                    tvText.bottom <= buttonRow.top,
                )
                assertEquals(View.VISIBLE, btnPrimary.visibility)
                assertEquals(View.VISIBLE, btnSecondary.visibility)
                assertEquals(View.VISIBLE, btnDismiss.visibility)
                assertTrue("Primary height >= 28dp", btnPrimary.height >= minBtnHeightPx)
                assertTrue("Secondary height >= 28dp", btnSecondary.height >= minBtnHeightPx)
                assertTrue("Dismiss height >= 28dp", btnDismiss.height >= minBtnHeightPx)
                assertTrue("Primary must not overlap secondary", btnPrimary.right <= btnSecondary.left)
                assertTrue("Secondary must not overlap dismiss", btnSecondary.right <= btnDismiss.left)
                assertTrue(
                    "Dismiss button (${buttonRow.left + btnDismiss.right}px) must stay within 240dp ($widthPx px) at scale=$fontScale",
                    buttonRow.left + btnDismiss.right <= widthPx &&
                        buttonRow.left + btnDismiss.right <= banner.width - banner.paddingEnd,
                )
            }
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun narrow240dpJoinRequestAndSingleButton_wrapAndKeepCompactRow() {
        val (scaledRoot, scaledBinding) = inflateConversationAtFontScale(1.3f)
        val longJoinChat =
            sampleChat(
                ChatActionBannerFlow.STATE_JOIN_REQUEST,
                ChatActionBarInfo(
                    state = ChatActionBannerFlow.STATE_JOIN_REQUEST,
                    joinRequestTitle = "Extremely Long Community Announcements Channel Name For Narrow Displays",
                    joinRequestIsChannel = true,
                ),
            )
        buildFlowFor(scaledBinding).updateActionBanner(longJoinChat)
        measureAndLayoutAtWidthDp(scaledRoot, widthDp = 240)

        val banner = scaledBinding.layoutChatActionBanner as LinearLayout
        val tvText = scaledBinding.tvActionBannerText!!
        val btnPrimary = scaledBinding.btnActionBannerPrimary!!
        val btnSecondary = scaledBinding.btnActionBannerSecondary!!
        val btnDismiss = scaledBinding.btnActionBannerDismiss!!
        val buttonRow = btnPrimary.parent as LinearLayout
        val widthPx = (240 * scaledRoot.context.resources.displayMetrics.density).toInt()

        assertEquals(2, tvText.maxLines)
        assertNotNull(tvText.layout)
        assertTrue("Long join request title should wrap cleanly up to 2 lines", tvText.layout.lineCount in 1..2)
        assertTrue("Wrapped label must stay above button row", tvText.bottom <= buttonRow.top)
        assertEquals(View.GONE, btnSecondary.visibility)
        assertTrue("Primary must precede dismiss", btnPrimary.right <= btnDismiss.left)
        assertTrue(
            "Dismiss button must stay within 240dp bounds",
            buttonRow.left + btnDismiss.right <= widthPx &&
                buttonRow.left + btnDismiss.right <= banner.width - banner.paddingEnd,
        )
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun stackedBanner_propagatesButtonFocusStateAndPreservesAllFourDpadDirections() {
        activity.window?.decorView?.requestFocusFromTouch()
        val flow = buildFlow()
        flow.updateActionBanner(
            sampleChat(
                ChatActionBannerFlow.STATE_REPORT_ADD_BLOCK,
                ChatActionBarInfo(state = ChatActionBannerFlow.STATE_REPORT_ADD_BLOCK),
            ),
        )
        measureAndLayoutAtWidthDp(root, widthDp = 240)

        var focusedActiveCall = false
        var steppedBelowMessages = false
        val dpadFlow =
            ConversationDpadFlow(
                activity = activity,
                inlineBotDrawerController = { mock(InlineBotDrawerController::class.java) },
                views =
                    ConversationDpadViews(
                        rvMessages = { binding.rvMessages },
                        etComposeInput = { binding.etComposeInput },
                        btnSendMessage = { binding.btnSendMessage },
                        btnCancelReplyEdit = { binding.btnCancelReplyEdit },
                        layoutReplyEditBar = { binding.layoutReplyEditBar },
                        layoutPinnedBanner = { binding.layoutPinnedBanner },
                        actionBannerButtons = { flow.visibleButtons() },
                    ),
                actions =
                    ConversationDpadActions(
                        messageCount = { 0 },
                        composeHasPendingInput = { false },
                        focusActiveCallOverlayIfVisible = {
                            focusedActiveCall = true
                            true
                        },
                        focusMessageAt = { _, _ -> },
                        focusConversationZoneBelowMessages = {
                            steppedBelowMessages = true
                            true
                        },
                        focusConversationZoneAboveCompose = { _, _, _, _ -> false },
                        requestOlderMessagesFromTop = {},
                        clearFocusedMessageId = {},
                        focusActionBannerIfVisible = { flow.focusBannerPrimary() },
                        cycleTopBanner = { false },
                    ),
            )

        assertTrue(flow.focusBannerPrimary())
        assertTrue(binding.btnActionBannerPrimary?.hasFocus() == true)
        val bannerDrawableState = binding.layoutChatActionBanner?.drawableState ?: intArrayOf()
        assertTrue(
            "Nested button row must propagate state_focused to layout_chat_action_banner",
            bannerDrawableState.contains(android.R.attr.state_focused),
        )

        assertTrue(dpadFlow.handleConversationDpadKey(KeyEvent.KEYCODE_DPAD_RIGHT))
        assertTrue(binding.btnActionBannerSecondary?.hasFocus() == true)
        assertTrue(dpadFlow.handleConversationDpadKey(KeyEvent.KEYCODE_DPAD_RIGHT))
        assertTrue(binding.btnActionBannerDismiss?.hasFocus() == true)

        assertTrue(dpadFlow.handleConversationDpadKey(KeyEvent.KEYCODE_DPAD_LEFT))
        assertTrue(binding.btnActionBannerSecondary?.hasFocus() == true)
        assertTrue(dpadFlow.handleConversationDpadKey(KeyEvent.KEYCODE_DPAD_LEFT))
        assertTrue(binding.btnActionBannerPrimary?.hasFocus() == true)

        assertTrue(dpadFlow.handleConversationDpadKey(KeyEvent.KEYCODE_DPAD_UP))
        assertTrue(focusedActiveCall)

        assertTrue(dpadFlow.handleConversationDpadKey(KeyEvent.KEYCODE_DPAD_DOWN))
        assertTrue(steppedBelowMessages)
    }

    private fun buildFlowFor(targetBinding: ConversationBinding): ChatActionBannerFlow =
        ChatActionBannerFlow(
            activity = activity,
            telegramManager = { telegramManager },
            views =
                ChatActionBannerViews(
                    layoutActionBanner = { targetBinding.layoutChatActionBanner },
                    tvActionBannerText = { targetBinding.tvActionBannerText },
                    btnPrimary = { targetBinding.btnActionBannerPrimary },
                    btnSecondary = { targetBinding.btnActionBannerSecondary },
                    btnDismiss = { targetBinding.btnActionBannerDismiss },
                ),
            actions =
                ChatActionBannerActions(
                    audioCaptureMode = { AudioCaptureMode.NONE },
                    softkeyManager = { softkeyManager },
                    conversationRightSoftkeyLabel = { "Back" },
                    handleConversationRightSoftkey = {},
                    clearFocusedMessageId = {},
                    restoreFocusAfterBannerHidden = { restoreFocusCalls++ },
                    commitInputEngines = {},
                    notify = { msg, isErr -> notifications.add(msg to isErr) },
                    showReportChatMenu = { reportedChatId = it.id },
                    confirmBlockUser = { userId, _ -> blockedUserId = userId },
                    showAddMemberToGroupMenu = { inviteMembersChatId = it.id },
                ),
        )

    private fun inflateConversationAtFontScale(fontScale: Float): Pair<View, ConversationBinding> {
        val config = Configuration(activity.resources.configuration)
        config.fontScale = fontScale
        val scaledContext = ContextThemeWrapper(activity.createConfigurationContext(config), R.style.Theme_TeleFlip)
        val container = FrameLayout(scaledContext)
        val inflated = LayoutInflater.from(scaledContext).inflate(R.layout.view_chat_conversation, container, false)
        container.addView(inflated)
        return inflated to ConversationBinding(inflated, chatId = 100L)
    }

    private fun measureAndLayoutAtWidthDp(
        view: View,
        widthDp: Int,
        heightDp: Int = 320,
    ) {
        val density = view.context.resources.displayMetrics.density
        val widthPx = (widthDp * density).toInt()
        val heightPx = (heightDp * density).toInt()
        view.measure(
            View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, widthPx, heightPx)
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> anyKotlin(): T {
        any<T>()
        return null as T
    }
}
