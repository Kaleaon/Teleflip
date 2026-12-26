package com.teleflip.app.ui

import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ConversationBannerCoordinatorTest {
    private lateinit var activity: AppCompatActivity
    private lateinit var root: FrameLayout
    private lateinit var binding: ConversationBinding

    @Before
    fun setUp() {
        val app = ApplicationProvider.getApplicationContext<android.content.Context>()
        app.setTheme(R.style.Theme_TeleFlip)
        activity = Robolectric.buildActivity(AppCompatActivity::class.java).setup().get()
        activity.setTheme(R.style.Theme_TeleFlip)
        root = FrameLayout(activity)
        val view = LayoutInflater.from(activity).inflate(R.layout.view_chat_conversation, root, false)
        root.addView(view)
        activity.setContentView(root)
        // Native graphics mode starts ViewRootImpl in touch mode; exit touch mode to match keypad focus.
        activity.window?.decorView?.requestFocusFromTouch()
        binding = ConversationBinding(view, chatId = 1L)
    }

    private fun newCoordinator(
        compactWidth240: Boolean = false,
        compactLandscape320x240: Boolean = false,
        onJumpReaction: () -> Unit = {},
        onJumpBottom: () -> Unit = {},
    ): ConversationBannerCoordinator =
        ConversationBannerCoordinator(
            views =
                ConversationBannerViews(
                    layoutTopBannerSlot = { binding.layoutTopBannerSlot },
                    tvTopBannerCounter = { binding.tvTopBannerCounter },
                    layoutChatActionBanner = { binding.layoutChatActionBanner },
                    btnActionBannerDismiss = { binding.btnActionBannerDismiss },
                    layoutSavedFilterBanner = { binding.layoutSavedFilterBanner },
                    layoutTranslationBanner = { binding.layoutTranslationBanner },
                    layoutPinnedBanner = { binding.layoutPinnedBanner },
                    layoutJumpControls = { binding.layoutJumpControls },
                    layoutUnreadJumpBar = { binding.layoutUnreadJumpBar },
                    btnJumpBack = { binding.btnJumpBack },
                    btnJumpUnreadMention = { binding.btnJumpUnreadMention },
                    btnJumpUnreadReaction = { binding.btnJumpUnreadReaction },
                    btnJumpToBottom = { binding.btnJumpToBottom },
                    layoutBottomContextSlot = { binding.layoutBottomContextSlot },
                    layoutReplyEditBar = { binding.layoutReplyEditBar },
                    tvReplyEditPreview = { binding.tvReplyEditPreview },
                    layoutSlowModeBanner = { binding.layoutSlowModeBanner },
                    tvSlowModeBannerText = { binding.tvSlowModeBannerText },
                    layoutPaidMessageBanner = { binding.layoutPaidMessageBanner },
                    tvPaidMessageBannerText = { binding.tvPaidMessageBannerText },
                ),
            host =
                ConversationBannerHost(
                    isCompactWidth240Dp = { compactWidth240 },
                    isCompactLandscape320x240 = { compactLandscape320x240 },
                    currentFocus = { activity.currentFocus ?: activity.window?.decorView?.findFocus() },
                    focusChatActionPrimary = { binding.btnActionBannerPrimary?.requestFocus() == true },
                    clearFocusedMessageId = {},
                    restoreFocusAfterTopBannerHidden = {},
                    restoreFocusAfterJumpPillHidden = {},
                    onInvokeJumpBack = {},
                    onInvokeJumpUnreadMention = {},
                    onInvokeJumpUnreadReaction = onJumpReaction,
                    onInvokeJumpToBottom = onJumpBottom,
                ),
        )

    private fun measureAndLayoutDp(
        widthDp: Int,
        heightDp: Int,
    ) {
        val density = activity.resources.displayMetrics.density
        val widthPx = (widthDp * density).toInt()
        val heightPx = (heightDp * density).toInt()
        val wSpec = View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY)
        val hSpec = View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY)
        root.measure(wSpec, hSpec)
        root.layout(0, 0, widthPx, heightPx)
    }

    @Test
    fun topBannerPriorityCounterCyclingAndDismissPromotion() {
        val coordinator = newCoordinator()

        coordinator.setTopBannerActive(TopBannerSlot.PINNED, true)
        coordinator.setTopBannerActive(TopBannerSlot.TRANSLATION, true)
        coordinator.setTopBannerActive(TopBannerSlot.CHAT_ACTION, true)

        assertEquals(TopBannerSlot.CHAT_ACTION, coordinator.displayedTopSlot())
        assertEquals(View.VISIBLE, binding.layoutTopBannerSlot?.visibility)
        assertEquals(View.VISIBLE, binding.layoutChatActionBanner?.visibility)
        assertEquals(View.GONE, binding.layoutTranslationBanner?.visibility)
        assertEquals(View.GONE, binding.layoutPinnedBanner?.visibility)
        assertEquals(View.VISIBLE, binding.tvTopBannerCounter?.visibility)
        assertEquals("1/3", binding.tvTopBannerCounter?.text?.toString())

        measureAndLayoutDp(240, 280)
        val actionBannerHeight = binding.layoutTopBannerSlot?.height ?: 0
        assertTrue("Stacked chat action top slot should be visible and <= 60dp", actionBannerHeight in 1..60)

        assertTrue(coordinator.cycleTopBanner(1))
        assertEquals(TopBannerSlot.TRANSLATION, coordinator.displayedTopSlot())
        assertEquals("2/3", binding.tvTopBannerCounter?.text?.toString())
        assertTrue(binding.layoutTranslationBanner?.hasFocus() == true)

        measureAndLayoutDp(240, 280)
        val singleRowSlotHeight = binding.layoutTopBannerSlot?.height ?: 0
        assertTrue("Single-row top slot should be visible and <= 32dp", singleRowSlotHeight in 1..32)

        assertTrue(coordinator.cycleTopBanner(1))
        assertEquals(TopBannerSlot.PINNED, coordinator.displayedTopSlot())
        assertEquals("3/3", binding.tvTopBannerCounter?.text?.toString())
        assertTrue(binding.layoutPinnedBanner?.hasFocus() == true)

        measureAndLayoutDp(240, 280)
        assertEquals(
            "Cycling between single-row banners must not cause vertical shift",
            singleRowSlotHeight,
            binding.layoutTopBannerSlot?.height,
        )

        assertTrue(coordinator.cycleTopBanner(1))
        assertEquals(TopBannerSlot.CHAT_ACTION, coordinator.displayedTopSlot())
        assertEquals("1/3", binding.tvTopBannerCounter?.text?.toString())
        assertTrue(binding.btnActionBannerPrimary?.hasFocus() == true)

        // Dismissing focused chat action banner immediately reveals and focuses next queued notice (TRANSLATION)
        coordinator.setTopBannerActive(TopBannerSlot.CHAT_ACTION, false)
        assertEquals(TopBannerSlot.TRANSLATION, coordinator.displayedTopSlot())
        assertEquals(View.GONE, binding.layoutChatActionBanner?.visibility)
        assertEquals(View.VISIBLE, binding.layoutTranslationBanner?.visibility)
        assertEquals("1/2", binding.tvTopBannerCounter?.text?.toString())
        assertTrue("Next queued top banner must receive focus on dismiss", binding.layoutTranslationBanner?.hasFocus() == true)
    }

    @Test
    fun unifiedJumpStripCapsToTwoPillsOn240DpAndExposesOverflowActions() {
        var reactionInvoked = false
        var bottomInvoked = false
        val coordinator =
            newCoordinator(
                compactWidth240 = true,
                onJumpReaction = { reactionInvoked = true },
                onJumpBottom = { bottomInvoked = true },
            )

        coordinator.setJumpBackActive(true)
        coordinator.setUnreadJumpCounts(mentionCount = 2, reactionCount = 3)
        coordinator.setJumpToBottomActive(true, "↓ 5")

        val visiblePills = coordinator.visibleJumpPills()
        assertEquals(2, visiblePills.size)
        assertEquals(binding.btnJumpBack, visiblePills[0])
        assertEquals(binding.btnJumpUnreadMention, visiblePills[1])
        assertEquals(View.VISIBLE, binding.btnJumpBack?.visibility)
        assertEquals(View.VISIBLE, binding.btnJumpUnreadMention?.visibility)
        assertEquals(View.GONE, binding.btnJumpUnreadReaction?.visibility)
        assertEquals(View.GONE, binding.btnJumpToBottom?.visibility)

        val overflow = coordinator.overflowJumpActions()
        assertEquals(2, overflow.size)
        assertEquals(JumpPillKind.UNREAD_REACTION, overflow[0].kind)
        assertEquals(JumpPillKind.JUMP_TO_BOTTOM, overflow[1].kind)

        overflow[0].onInvoke()
        overflow[1].onInvoke()
        assertTrue(reactionInvoked)
        assertTrue(bottomInvoked)
    }

    @Test
    fun bottomContextSlotCombinesReplySlowModeAndPaidStarsIntoSingle28DpRow() {
        val coordinator = newCoordinator()

        coordinator.setReplyEditState("Replying to Alice", editing = false)
        coordinator.setSlowModeRemainingSeconds(75)
        coordinator.setPaidMessageStarCount(15L)

        assertEquals(View.VISIBLE, binding.layoutBottomContextSlot?.visibility)
        assertEquals(View.VISIBLE, binding.layoutReplyEditBar?.visibility)
        assertEquals(View.GONE, binding.layoutSlowModeBanner?.visibility)
        assertEquals(View.GONE, binding.layoutPaidMessageBanner?.visibility)
        assertEquals(
            "Replying to Alice · Slow mode 1:15 · ⭐ 15",
            binding.tvReplyEditPreview?.text?.toString(),
        )

        // Clearing reply promotes slow mode with compact paid suffix
        coordinator.setReplyEditState(null, editing = false)
        assertEquals(View.GONE, binding.layoutReplyEditBar?.visibility)
        assertEquals(View.VISIBLE, binding.layoutSlowModeBanner?.visibility)
        assertEquals(View.GONE, binding.layoutPaidMessageBanner?.visibility)
        assertEquals(
            "Slow mode active: wait 01:15 to send next message · ⭐ 15",
            binding.tvSlowModeBannerText?.text?.toString(),
        )

        // Clearing slow mode promotes standalone paid message banner
        coordinator.setSlowModeRemainingSeconds(0)
        assertEquals(View.GONE, binding.layoutSlowModeBanner?.visibility)
        assertEquals(View.VISIBLE, binding.layoutPaidMessageBanner?.visibility)
    }

    @Test
    fun portrait240x320WithAllEightStatesActiveLeavesAtLeast85DpForMessages() {
        val coordinator = newCoordinator(compactWidth240 = true)
        coordinator.setTopBannerActive(TopBannerSlot.CHAT_ACTION, true)
        coordinator.setTopBannerActive(TopBannerSlot.SAVED_FILTER, true)
        coordinator.setTopBannerActive(TopBannerSlot.TRANSLATION, true)
        coordinator.setTopBannerActive(TopBannerSlot.PINNED, true)
        coordinator.setJumpBackActive(true)
        coordinator.setUnreadJumpCounts(mentionCount = 2, reactionCount = 1)
        coordinator.setJumpToBottomActive(true, "↓ 4")
        coordinator.setReplyEditState("Replying to Bob", editing = false)
        coordinator.setSlowModeRemainingSeconds(30)
        coordinator.setPaidMessageStarCount(5L)

        // 240x320 screen minus 40dp softkey bar = 240x280 conversation root
        measureAndLayoutDp(widthDp = 240, heightDp = 280)

        val density = activity.resources.displayMetrics.density
        val rvHeightDp = (binding.rvMessages?.height ?: 0) / density
        val topSlotHeightDp = (binding.layoutTopBannerSlot?.height ?: 0) / density
        val bottomSlotHeightDp = (binding.layoutBottomContextSlot?.height ?: 0) / density
        val jumpStripHeightDp = (binding.layoutJumpControls?.height ?: 0) / density

        assertTrue("Stacked chat action top banner slot should be <= 60dp, was $topSlotHeightDp", topSlotHeightDp <= 60f)
        assertTrue("Bottom context slot should be <= 28dp, was $bottomSlotHeightDp", bottomSlotHeightDp <= 28f)
        assertTrue("Jump strip should be <= 28dp, was $jumpStripHeightDp", jumpStripHeightDp <= 28f)
        assertTrue("rv_messages should be >= 64dp with stacked action banner on 240x320, was $rvHeightDp", rvHeightDp >= 64f)

        assertTrue(coordinator.cycleTopBanner(1))
        measureAndLayoutDp(widthDp = 240, heightDp = 280)
        val singleRowTopHeightDp = (binding.layoutTopBannerSlot?.height ?: 0) / density
        val singleRowRvHeightDp = (binding.rvMessages?.height ?: 0) / density
        assertTrue("Single-row top banner slot should be <= 32dp, was $singleRowTopHeightDp", singleRowTopHeightDp <= 32f)
        assertTrue("rv_messages should be >= 85dp with single-row banner on 240x320, was $singleRowRvHeightDp", singleRowRvHeightDp >= 85f)
    }

    @Test
    fun landscape320x240AutoCollapsesTopBannerOnComposeFocusAndRestoresOnUpPastFirstMessage() {
        val coordinator = newCoordinator(compactLandscape320x240 = true)
        coordinator.setTopBannerActive(TopBannerSlot.CHAT_ACTION, true)
        coordinator.setTopBannerActive(TopBannerSlot.TRANSLATION, true)
        coordinator.setTopBannerActive(TopBannerSlot.PINNED, true)
        coordinator.setReplyEditState("Replying to Bob", editing = false)
        coordinator.setSlowModeRemainingSeconds(20)
        coordinator.setJumpBackActive(true)

        // Focusing compose collapses the top banner slot on 320x240 landscape
        coordinator.onComposeFocusChanged(true)
        assertTrue(coordinator.isTopBannerCollapsedForLandscape())
        assertEquals(View.GONE, binding.layoutTopBannerSlot?.visibility)

        // 320x240 screen minus 40dp softkey bar = 320x200 conversation root
        measureAndLayoutDp(widthDp = 320, heightDp = 200)
        val density = activity.resources.displayMetrics.density
        val rvHeightDp = (binding.rvMessages?.height ?: 0) / density
        assertTrue("rv_messages must never collapse to 0dp and be >= 36dp, was $rvHeightDp", rvHeightDp >= 36f)

        // Pressing Up past first message expands and focuses top banner slot
        assertTrue(coordinator.expandTopBannerAndFocus())
        assertFalse(coordinator.isTopBannerCollapsedForLandscape())
        assertEquals(View.VISIBLE, binding.layoutTopBannerSlot?.visibility)
        assertTrue(binding.btnActionBannerPrimary?.hasFocus() == true)
    }

    @Test
    fun dpadUpFromComposeReachesMessagesInTwoPressesWithReplyBarAndJumpControlsActive() {
        val coordinator = newCoordinator()
        coordinator.setReplyEditState("Replying to Bob", editing = false)
        coordinator.setJumpBackActive(true)
        coordinator.setJumpToBottomActive(true, "↓ 3")

        var focusedMessagePosition = -1
        val focusFlow =
            ConversationFocusFlow(
                views =
                    ConversationFocusViews(
                        layoutPinnedBanner = { binding.layoutPinnedBanner },
                        btnJumpToBottom = { binding.btnJumpToBottom },
                        btnJumpUnreadMention = { binding.btnJumpUnreadMention },
                        btnJumpUnreadReaction = { binding.btnJumpUnreadReaction },
                        layoutReplyEditBar = { binding.layoutReplyEditBar },
                        btnCancelReplyEdit = { binding.btnCancelReplyEdit },
                        btnSendMessage = { binding.btnSendMessage },
                        etComposeInput = { binding.etComposeInput },
                        rvMessages = { binding.rvMessages },
                        messageAdapter = { null },
                        btnJumpBack = { binding.btnJumpBack },
                        topBanners =
                            ConversationTopBannerViews(
                                layoutTranslationBanner = { binding.layoutTranslationBanner },
                                layoutSavedFilterBanner = { binding.layoutSavedFilterBanner },
                            ),
                    ),
                state =
                    ConversationFocusState(
                        audioCaptureMode = { AudioCaptureMode.NONE },
                        isTabView = { false },
                        isViewInsideDrawer = { false },
                        drawerFocusFromAbove = { false },
                        drawerFocusFromCompose = { false },
                        currentFocus = { activity.currentFocus },
                        clearFocusedMessageId = {},
                    ),
                actions =
                    ConversationFocusActions(
                        softkeyManager = { mock(SoftkeyManager::class.java) },
                        conversationRightSoftkeyLabel = { "Back" },
                        handleConversationRightSoftkey = {},
                        showAttachMenu = {},
                        focusMessageAt = { pos, _ -> focusedMessagePosition = pos },
                        focusActiveCallOverlayIfVisible = { false },
                        focusActionBannerIfVisible = { binding.btnActionBannerPrimary?.requestFocus() == true },
                        isChatTranslationActive = { false },
                        showTranslationOptionsMenu = {},
                        clearAllUnreadMentions = {},
                        clearAllUnreadReactions = {},
                        clearSavedMessagesFilter = {},
                        focusDisplayedTopBanner = { coordinator.focusDisplayedTopBanner() },
                        expandTopBannerAndFocus = { coordinator.expandTopBannerAndFocus() },
                    ),
            )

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
                        btnJumpBack = { binding.btnJumpBack },
                        btnJumpUnreadMention = { binding.btnJumpUnreadMention },
                        btnJumpUnreadReaction = { binding.btnJumpUnreadReaction },
                        btnJumpToBottom = { binding.btnJumpToBottom },
                    ),
                actions =
                    ConversationDpadActions(
                        messageCount = { 4 },
                        composeHasPendingInput = { false },
                        focusActiveCallOverlayIfVisible = { false },
                        focusMessageAt = { pos, _ -> focusedMessagePosition = pos },
                        focusConversationZoneBelowMessages = { focusFlow.focusConversationZoneBelowMessages() },
                        focusConversationZoneAboveCompose = { count, reply, jump, drawer ->
                            focusFlow.focusConversationZoneAboveCompose(count, reply, jump, drawer)
                        },
                        requestOlderMessagesFromTop = {},
                        clearFocusedMessageId = {},
                        focusActionBannerIfVisible = { binding.btnActionBannerPrimary?.requestFocus() == true },
                        cycleTopBanner = { delta -> coordinator.cycleTopBanner(delta) },
                        expandTopBannerAndFocus = { coordinator.expandTopBannerAndFocus() },
                        visibleJumpPills = { coordinator.visibleJumpPills() },
                    ),
            )

        binding.etComposeInput?.requestFocus()
        assertTrue(binding.etComposeInput?.hasFocus() == true)

        // Press 1: et_message_input -> layout_reply_edit_bar
        assertTrue(dpadFlow.handleConversationDpadKey(KeyEvent.KEYCODE_DPAD_UP))
        assertTrue(binding.layoutReplyEditBar?.hasFocus() == true)

        // Press 2: layout_reply_edit_bar -> rv_messages (last message index 3)
        assertTrue(dpadFlow.handleConversationDpadKey(KeyEvent.KEYCODE_DPAD_UP))
        assertEquals(3, focusedMessagePosition)
    }
}
