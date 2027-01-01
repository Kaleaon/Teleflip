// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.content.Context
import android.view.View
import android.widget.Button
import android.widget.TextView
import com.teleflip.app.R
import com.teleflip.app.model.InChatSearchSession
import com.teleflip.app.model.MessageSearchResult
import com.teleflip.app.model.SearchErrorReason
import com.teleflip.app.model.SearchFilterPolicy
import com.teleflip.app.model.SearchOutcome
import com.teleflip.app.telegram.TelegramManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentMatchers.anyBoolean
import org.mockito.Mockito.clearInvocations
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`

class InChatSearchSessionControllerTest {
    private lateinit var layoutBanner: View
    private lateinit var tvQuery: TextView
    private lateinit var tvCounter: TextView
    private lateinit var btnPrev: Button
    private lateinit var btnNext: Button
    private lateinit var btnList: Button
    private lateinit var btnClose: Button

    private var activeChatId: Long? = 42L
    private var conversationVisible: Boolean = true
    private var loadedMessageIds: MutableSet<Long> = mutableSetOf(101L, 102L, 103L)
    private val focusedMessages = mutableListOf<Long>()
    private val jumpedMessages = mutableListOf<Pair<Long, Long>>()
    private val announcements = mutableListOf<String>()
    private val toasts = mutableListOf<Pair<String, Boolean>>()
    private val searchRequests = mutableListOf<TelegramManager.ChatMessageSearchParams>()
    private var pendingSearchCallback: ((SearchOutcome<MessageSearchResult>) -> Unit)? = null
    private var reopenedSession: InChatSearchSession? = null
    private var restoreFocusCount = 0
    private var stateChangeCount = 0
    private var currentFocusView: View? = null
    private val buttonEnabledState = mutableMapOf<Button, Boolean>()

    private lateinit var controller: InChatSearchSessionController

    @Before
    fun setUp() {
        layoutBanner = mock(View::class.java)
        tvQuery = mock(TextView::class.java)
        tvCounter = mock(TextView::class.java)
        btnPrev = mock(Button::class.java)
        btnNext = mock(Button::class.java)
        btnList = mock(Button::class.java)
        btnClose = mock(Button::class.java)
        `when`(layoutBanner.visibility).thenReturn(View.VISIBLE)
        listOf(btnPrev, btnNext, btnList, btnClose).forEach { wireMockButton(it) }
        // renderBanner resolves the query label through the banner's
        // context (string resource), so the mock TextView needs one.
        val context = mock(Context::class.java)
        `when`(context.getString(R.string.ui_in_chat_search_query, "dinner"))
            .thenReturn("🔍 dinner")
        `when`(tvQuery.context).thenReturn(context)

        controller =
            InChatSearchSessionController(
                views =
                    InChatSearchBannerViews(
                        layoutBanner = { layoutBanner },
                        tvQuery = { tvQuery },
                        tvCounter = { tvCounter },
                        btnPrev = { btnPrev },
                        btnNext = { btnNext },
                        btnList = { btnList },
                        btnClose = { btnClose },
                    ),
                host =
                    InChatSearchSessionHost(
                        activeChatId = { activeChatId },
                        isConversationVisible = { conversationVisible },
                        currentFocus = { currentFocusView },
                        searchChatMessagesFiltered = { params, callback ->
                            searchRequests.add(params)
                            pendingSearchCallback = callback
                        },
                        focusLoadedMessage = { msgId ->
                            if (msgId in loadedMessageIds) {
                                focusedMessages.add(msgId)
                                true
                            } else {
                                false
                            }
                        },
                        jumpToUnloadedMessage = { chatId, msgId ->
                            jumpedMessages.add(chatId to msgId)
                        },
                        reopenSearchDialog = { session -> reopenedSession = session },
                        restoreFocusToMessages = { restoreFocusCount++ },
                        announce = { announcements.add(it) },
                        showToast = { text, err -> toasts.add(text to err) },
                        onSessionStateChanged = { stateChangeCount++ },
                    ),
            )
    }

    private fun result(
        id: Long,
        text: String = "dinner $id",
    ): MessageSearchResult =
        MessageSearchResult(
            messageId = id,
            chatId = 42L,
            chatTitle = "Family Chat",
            senderName = "Dad",
            text = text,
            time = "7:00 PM",
        )

    @Test
    fun startSessionAndStepWithinBoundsUpdatesCounterAndAnnounces() {
        val session =
            InChatSearchSession(
                chatId = 42L,
                query = "dinner",
                results = listOf(result(101L), result(102L), result(103L)),
                currentIndex = 0,
                nextFromMessageId = 0L,
            )

        controller.startSession(session)

        assertTrue(controller.isActiveForChat(42L))
        assertEquals("1 of 3", controller.activeSession?.counterText())
        assertEquals(listOf(101L), focusedMessages)
        assertEquals(listOf("Match 1 of 3"), announcements)
        verify(layoutBanner).visibility = View.VISIBLE
        verify(tvCounter).text = "1 of 3"
        verify(tvQuery).text = "🔍 dinner"

        // Stepping prev at index 0 stays at 0 and announces first match.
        assertTrue(controller.stepPrevious())
        assertEquals(0, controller.activeSession?.currentIndex)
        assertEquals("First match", announcements.last())

        // Step next to 2 of 3 and 3 of 3.
        assertTrue(controller.stepNext())
        assertEquals(1, controller.activeSession?.currentIndex)
        assertEquals("2 of 3", controller.activeSession?.counterText())
        assertEquals("Match 2 of 3", announcements.last())

        assertTrue(controller.stepNext())
        assertEquals(2, controller.activeSession?.currentIndex)
        assertEquals("3 of 3", controller.activeSession?.counterText())
        assertEquals(listOf(101L, 102L, 103L), focusedMessages)

        // Stepping next at last loaded match with no more pages announces last match.
        assertTrue(controller.stepNext())
        assertEquals(2, controller.activeSession?.currentIndex)
        assertEquals("Last match", announcements.last())
    }

    @Test
    fun stepNextPastLoadedPageFetchesNextPageAndJumpsToUnloadedMessage() {
        val dateBounds = SearchFilterPolicy.DateBounds(minDateSec = 1000, maxDateSec = 2000, chipLabel = "7d")
        val session =
            InChatSearchSession(
                chatId = 42L,
                query = "dinner",
                attachmentFilter = SearchFilterPolicy.AttachmentFilter.MEDIA,
                dateBounds = dateBounds,
                senderUserId = 99L,
                senderName = "Dad",
                results = listOf(result(101L), result(102L)),
                currentIndex = 1,
                nextFromMessageId = 102L,
            )

        controller.startSession(session)
        assertEquals("2 of 2+", controller.activeSession?.counterText())

        assertTrue(controller.stepNext())
        assertTrue(controller.isLoadingMore)
        assertEquals(1, searchRequests.size)
        val req = searchRequests.single()
        assertEquals(42L, req.chatId)
        assertEquals("dinner", req.query)
        assertEquals(SearchFilterPolicy.AttachmentFilter.MEDIA, req.attachmentFilter)
        assertEquals(99L, req.senderUserId)
        assertEquals("Dad", req.senderNameFilter)
        assertEquals(1000, req.minDate)
        assertEquals(2000, req.maxDate)
        assertEquals(102L, req.fromMessageId)

        // Deliver page 2 containing an unloaded message (201L) and no further cursor.
        pendingSearchCallback?.invoke(
            SearchOutcome.Success(
                items = listOf(result(201L), result(202L)),
                totalCount = 4,
                nextFromMessageId = 0L,
            ),
        )

        assertFalse(controller.isLoadingMore)
        assertEquals(2, controller.activeSession?.currentIndex)
        assertEquals("3 of 4", controller.activeSession?.counterText())
        assertEquals(listOf(42L to 201L), jumpedMessages)
        assertEquals("Match 3 of 4", announcements.last())
    }

    @Test
    fun paginationFailureShowsToastAndPreservesSession() {
        val session =
            InChatSearchSession(
                chatId = 42L,
                query = "dinner",
                results = listOf(result(101L)),
                currentIndex = 0,
                nextFromMessageId = 101L,
            )

        controller.startSession(session)
        assertTrue(controller.stepNext())
        pendingSearchCallback?.invoke(SearchOutcome.Failure(SearchErrorReason.NETWORK_UNAVAILABLE))

        assertFalse(controller.isLoadingMore)
        assertEquals(0, controller.activeSession?.currentIndex)
        assertEquals(1, toasts.size)
        assertTrue(toasts.single().second)
    }

    @Test
    fun reopenMatchListAndClearSessionBehaveAsExpected() {
        val session =
            InChatSearchSession(
                chatId = 42L,
                query = "dinner",
                results = listOf(result(101L), result(102L)),
                currentIndex = 1,
                nextFromMessageId = 0L,
            )
        controller.startSession(session)

        assertTrue(controller.reopenMatchList())
        assertEquals(session, reopenedSession)

        assertTrue(controller.clearSession(restoreFocus = true, announce = true))
        assertNull(controller.activeSession)
        assertFalse(controller.isActive())
        assertEquals(1, restoreFocusCount)
        assertEquals("Search closed", announcements.last())
        assertTrue(stateChangeCount >= 2)
    }

    @Test
    fun clearIfDifferentChatDropsSessionWithoutFocusRestoreOrAnnouncement() {
        val session =
            InChatSearchSession(
                chatId = 42L,
                query = "dinner",
                results = listOf(result(101L)),
                currentIndex = 0,
            )
        controller.startSession(session)
        announcements.clear()

        controller.clearIfDifferentChat(42L)
        assertTrue(controller.isActiveForChat(42L))

        controller.clearIfDifferentChat(99L)
        assertFalse(controller.isActive())
        assertEquals(0, restoreFocusCount)
        assertTrue(announcements.isEmpty())
    }

    @Test
    fun focusFirstButtonSkipsDisabledPrevOnFirstMatch() {
        val session =
            InChatSearchSession(
                chatId = 42L,
                query = "dinner",
                results = listOf(result(101L), result(102L), result(103L)),
                currentIndex = 0,
                nextFromMessageId = 0L,
            )
        controller.startSession(session)

        assertTrue(controller.focusFirstButton())
        verify(btnPrev, never()).requestFocus()
        verify(btnNext).requestFocus()
    }

    @Test
    fun focusFirstButtonFallsThroughToListOnSingleMatch() {
        val session =
            InChatSearchSession(
                chatId = 42L,
                query = "dinner",
                results = listOf(result(101L)),
                currentIndex = 0,
                nextFromMessageId = 0L,
            )
        controller.startSession(session)

        assertTrue(controller.focusFirstButton())
        verify(btnPrev, never()).requestFocus()
        verify(btnNext, never()).requestFocus()
        verify(btnList).requestFocus()
    }

    @Test
    fun focusFirstButtonFallsThroughToListWhileLoadingMoreOnFirstMatch() {
        val session =
            InChatSearchSession(
                chatId = 42L,
                query = "dinner",
                results = listOf(result(101L)),
                currentIndex = 0,
                nextFromMessageId = 101L,
            )
        controller.startSession(session)
        assertTrue(controller.stepNext())
        assertTrue(controller.isLoadingMore)

        assertTrue(controller.focusFirstButton())
        verify(btnPrev, never()).requestFocus()
        verify(btnNext, never()).requestFocus()
        verify(btnList).requestFocus()
    }

    @Test
    fun renderBannerMovesFocusWhenFocusedPrevOrNextBecomesDisabled() {
        val twoMatchSession =
            InChatSearchSession(
                chatId = 42L,
                query = "dinner",
                results = listOf(result(101L), result(102L)),
                currentIndex = 1,
                nextFromMessageId = 0L,
            )
        controller.startSession(twoMatchSession, navigateToCurrent = false)

        // Focus btnPrev on match 2 of 2, then step to match 1 of 2 where btnPrev becomes disabled.
        currentFocusView = btnPrev
        assertTrue(controller.stepPrevious())
        verify(btnNext).requestFocus()
        assertEquals(btnNext, currentFocusView)

        // Step forward to match 2 of 2 while btnNext holds focus; btnNext becomes disabled.
        assertTrue(controller.stepNext())
        verify(btnPrev).requestFocus()
        assertEquals(btnPrev, currentFocusView)

        // Start a 1-of-1+ session, focus btnNext, and trigger pagination load so both Prev and Next disable.
        val pagedSession =
            InChatSearchSession(
                chatId = 42L,
                query = "dinner",
                results = listOf(result(101L)),
                currentIndex = 0,
                nextFromMessageId = 101L,
            )
        controller.startSession(pagedSession, navigateToCurrent = false)
        currentFocusView = btnNext
        assertTrue(controller.stepNext())
        verify(btnList).requestFocus()
        assertEquals(btnList, currentFocusView)
    }

    @Test
    fun stepNextStopsAtFiftyResultCapAndClampsFinalPageLimit() {
        val page1 = (1L..20L).map { result(it) }
        val session =
            InChatSearchSession(
                chatId = 42L,
                query = "dinner",
                results = page1,
                currentIndex = 19,
                nextFromMessageId = 20L,
                totalCount = 120,
            )

        controller.startSession(session)
        assertEquals("20 of 20+", controller.activeSession?.counterText())

        // Page 2: 20 more results -> 40 total, remaining capacity 10.
        assertTrue(controller.stepNext())
        assertEquals(1, searchRequests.size)
        assertEquals(InChatSearchSessionController.PAGE_SIZE, searchRequests[0].limit)
        pendingSearchCallback?.invoke(
            SearchOutcome.Success(
                items = (21L..40L).map { result(it) },
                totalCount = 120,
                nextFromMessageId = 40L,
            ),
        )
        assertEquals(40, controller.activeSession?.results?.size)
        assertEquals(10, controller.activeSession?.remainingCapacity)
        assertEquals("21 of 40+", controller.activeSession?.counterText())

        // Step to the end of page 2 (index 39).
        repeat(19) { assertTrue(controller.stepNext()) }
        assertEquals(39, controller.activeSession?.currentIndex)

        // Page 3: final partial page should clamp limit to 10 (remainingCapacity).
        assertTrue(controller.stepNext())
        assertEquals(2, searchRequests.size)
        assertEquals(10, searchRequests[1].limit)
        // Even if TDLib returns more than 10 items with a non-zero cursor, session stops at 50 and clears cursor.
        pendingSearchCallback?.invoke(
            SearchOutcome.Success(
                items = (41L..55L).map { result(it) },
                totalCount = 120,
                nextFromMessageId = 55L,
            ),
        )

        val cappedSession = controller.activeSession!!
        assertEquals(InChatSearchSession.MAX_RESULTS, cappedSession.results.size)
        assertEquals(0, cappedSession.remainingCapacity)
        assertEquals(0L, cappedSession.nextFromMessageId)
        assertFalse(cappedSession.hasMorePages)
        assertEquals(40, cappedSession.currentIndex)
        assertEquals("41 of 50", cappedSession.counterText())

        // Step to index 49 (50th match).
        repeat(8) { assertTrue(controller.stepNext()) }
        clearInvocations(btnNext)
        assertTrue(controller.stepNext())
        assertEquals(49, controller.activeSession?.currentIndex)
        assertEquals("50 of 50", controller.activeSession?.counterText())
        assertFalse(controller.activeSession!!.canStepNext)
        verify(btnNext).isEnabled = false

        // Stepping past the 50th match announces "Last match" without triggering another TDLib call.
        assertTrue(controller.stepNext())
        assertEquals(49, controller.activeSession?.currentIndex)
        assertEquals("Last match", announcements.last())
        assertEquals(2, searchRequests.size)
    }

    @Test
    fun partialPageWithDuplicatesKeepsCursorActiveUntilCapReached() {
        val initial = (1L..45L).map { result(it) }
        val session =
            InChatSearchSession(
                chatId = 42L,
                query = "dinner",
                results = initial,
                currentIndex = 44,
                nextFromMessageId = 45L,
                totalCount = 100,
            )

        controller.startSession(session)
        assertEquals(5, controller.activeSession?.remainingCapacity)

        // Request 1: clamped to 5. Return 2 duplicates + 3 unique items -> 48 total, cursor remains active.
        assertTrue(controller.stepNext())
        assertEquals(1, searchRequests.size)
        assertEquals(5, searchRequests[0].limit)
        pendingSearchCallback?.invoke(
            SearchOutcome.Success(
                items = listOf(result(44L), result(45L), result(46L), result(47L), result(48L)),
                totalCount = 100,
                nextFromMessageId = 48L,
            ),
        )

        val afterPartial = controller.activeSession!!
        assertEquals(48, afterPartial.results.size)
        assertEquals(2, afterPartial.remainingCapacity)
        assertEquals(48L, afterPartial.nextFromMessageId)
        assertTrue(afterPartial.hasMorePages)
        assertEquals("46 of 48+", afterPartial.counterText())

        // Step to 48th match (index 47), then stepNext to fill the final 2 slots.
        assertTrue(controller.stepNext())
        assertTrue(controller.stepNext())
        assertEquals(47, controller.activeSession?.currentIndex)

        assertTrue(controller.stepNext())
        assertEquals(2, searchRequests.size)
        assertEquals(2, searchRequests[1].limit)
        pendingSearchCallback?.invoke(
            SearchOutcome.Success(
                items = listOf(result(48L), result(49L), result(50L), result(51L)),
                totalCount = 100,
                nextFromMessageId = 51L,
            ),
        )

        val finalSession = controller.activeSession!!
        assertEquals(50, finalSession.results.size)
        assertEquals(0, finalSession.remainingCapacity)
        assertEquals(0L, finalSession.nextFromMessageId)
        assertFalse(finalSession.hasMorePages)
        assertEquals("49 of 50", finalSession.counterText())
        assertEquals((1L..50L).toList(), finalSession.results.map { it.messageId })
    }

    @Test
    fun startSessionNormalizesOversizedAndAtCapSessions() {
        val oversized =
            InChatSearchSession(
                chatId = 42L,
                query = "dinner",
                results = (1L..65L).map { result(it) },
                currentIndex = 60,
                nextFromMessageId = 65L,
                totalCount = 80,
            )

        controller.startSession(oversized)
        val active = controller.activeSession!!
        assertEquals(InChatSearchSession.MAX_RESULTS, active.results.size)
        assertEquals(49, active.currentIndex)
        assertEquals(0L, active.nextFromMessageId)
        assertFalse(active.hasMorePages)
        assertFalse(active.canStepNext)
        assertEquals("50 of 50", active.counterText())
        verify(btnNext).isEnabled = false

        // Stepping next does not fetch more pages.
        assertTrue(controller.stepNext())
        assertEquals("Last match", announcements.last())
        assertTrue(searchRequests.isEmpty())
    }

    @Test
    fun appendPageReturnsEarlyWhenAlreadyAtCap() {
        val fullSession =
            InChatSearchSession(
                chatId = 42L,
                query = "dinner",
                results = (1L..50L).map { result(it) },
                currentIndex = 49,
                nextFromMessageId = 0L,
                totalCount = 50,
            )

        val unchanged = fullSession.appendPage(listOf(result(51L), result(52L)), newNextFromMessageId = 52L, newTotalCount = 50)
        assertSame(fullSession, unchanged)
        assertEquals(50, unchanged.results.size)
        assertEquals(0L, unchanged.nextFromMessageId)

        val withStaleCursor = fullSession.copy(nextFromMessageId = 50L)
        val cleared = withStaleCursor.appendPage(listOf(result(51L)), newNextFromMessageId = 51L, newTotalCount = 60)
        assertEquals(50, cleared.results.size)
        assertEquals(0L, cleared.nextFromMessageId)
        assertEquals(60, cleared.totalCount)
    }

    private fun wireMockButton(button: Button) {
        buttonEnabledState[button] = true
        `when`(button.visibility).thenReturn(View.VISIBLE)
        `when`(button.isEnabled).thenAnswer { buttonEnabledState[button] == true }
        doAnswer { invocation ->
            buttonEnabledState[button] = invocation.getArgument(0)
            null
        }.`when`(button).isEnabled = anyBoolean()
        `when`(button.isFocused).thenAnswer { currentFocusView === button }
        `when`(button.hasFocus()).thenAnswer { currentFocusView === button }
        `when`(button.requestFocus()).thenAnswer {
            if (buttonEnabledState[button] == true) {
                currentFocusView = button
                true
            } else {
                false
            }
        }
    }
}
