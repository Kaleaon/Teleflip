package com.teleflip.app.search

import android.content.Context
import android.content.SharedPreferences
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageSearchResult
import com.teleflip.app.model.MessageStatus
import com.teleflip.app.model.SearchOutcome
import com.teleflip.app.telegram.TelegramManager
import com.teleflip.app.ui.LabeledInputView
import com.teleflip.app.ui.MessageSearchResultAdapter
import com.teleflip.app.ui.RecentSearchQueryStore
import com.teleflip.app.ui.SearchDialog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.Shadows
import java.time.Duration

@RunWith(AndroidJUnit4::class)
@Suppress("LargeClass", "TooManyFunctions")
class SearchDialogTest {
    private fun <T> anyKotlin(): T {
        org.mockito.Mockito.any<T>()
        @Suppress("UNCHECKED_CAST")
        return null as T
    }

    private fun <T> eqKotlin(obj: T): T {
        org.mockito.Mockito.eq(obj)
        @Suppress("UNCHECKED_CAST")
        return null as T
    }

    private fun createTelegramManager(): TelegramManager {
        val context = mock(Context::class.java)
        val prefs = mock(SharedPreferences::class.java)
        val editor = mock(SharedPreferences.Editor::class.java)
        `when`(prefs.edit()).thenReturn(editor)
        `when`(editor.putInt(anyString(), anyInt())).thenReturn(editor)
        `when`(editor.putString(anyString(), anyString())).thenReturn(editor)
        `when`(context.getSharedPreferences(anyString(), anyInt())).thenReturn(prefs)

        val tm = TelegramManager(context)
        val testChats =
            listOf(
                ChatModel(1L, "Telegram News", "Welcome to TeleFlip!", "12:00", 1, ChatType.CHANNEL, "TN"),
                ChatModel(2L, "Alice Smith", "Dinner at 7 PM", "12:35", 0, ChatType.DIRECT, "AS"),
            )
        tm.setChatsForTesting(testChats)

        val testMessages: Map<Long, List<MessageModel>> =
            mapOf(
                2L to
                    listOf(
                        MessageModel(201L, 2L, "Alice Smith", "Meeting for dinner tonight", "12:35", false, MessageStatus.READ),
                    ),
            )
        tm.setMessagesForTesting(testMessages)
        return tm
    }

    @Test
    fun testMessageSearchResultModel() {
        val result =
            MessageSearchResult(
                messageId = 101L,
                chatId = 1L,
                chatTitle = "Telegram News",
                senderName = "News Bot",
                text = "Meeting at dinner tonight",
                time = "12:00",
            )

        assertEquals(101L, result.messageId)
        assertEquals(1L, result.chatId)
        assertEquals("Telegram News", result.chatTitle)
        assertEquals("News Bot", result.senderName)
        assertEquals("Meeting at dinner tonight", result.text)
        assertEquals("12:00", result.time)
    }

    @Test
    fun testChatsSearch() {
        val tm = createTelegramManager()
        var searchResults: List<ChatModel>? = null

        tm.searchChats("News") { outcome ->
            searchResults = outcome.items
        }

        assertNotNull(searchResults)
        assertTrue("Expected search results for 'News'", searchResults!!.isNotEmpty())
        assertTrue("Expected 'Telegram News' in results", searchResults!!.any { it.title.contains("News") })
    }

    @Test
    fun testContactsSearch() {
        val tm = createTelegramManager()
        var searchResults: List<ChatModel>? = null

        tm.searchContacts("Alice") { outcome ->
            searchResults = outcome.items
        }

        assertNotNull(searchResults)
        assertTrue("Expected search results for 'Alice'", searchResults!!.isNotEmpty())
        assertEquals(ChatType.DIRECT, searchResults!![0].chatType)
        assertTrue(searchResults!![0].title.contains("Alice"))
    }

    @Test
    fun testMessagesSearch() {
        val tm = createTelegramManager()
        var msgResults: List<MessageSearchResult>? = null

        tm.searchMessages("dinner") { outcome ->
            msgResults = outcome.items
        }

        assertNotNull(msgResults)
        assertTrue("Expected at least 1 message snippet matching 'dinner'", msgResults!!.isNotEmpty())
        assertTrue("Message snippet should contain 'dinner'", msgResults!![0].text.lowercase().contains("dinner"))
    }

    @Test
    fun testEmptySearchQueryReturnsEmptyList() {
        val tm = createTelegramManager()
        var chatResults: List<ChatModel>? = null
        var messageResults: List<MessageSearchResult>? = null

        tm.searchChats("   ") { outcome ->
            chatResults = outcome.items
        }
        tm.searchMessages("") { outcome ->
            messageResults = outcome.items
        }

        assertNotNull(chatResults)
        assertTrue("Empty query should return empty chat results", chatResults!!.isEmpty())
        assertNotNull(messageResults)
        assertTrue("Empty query should return empty message results", messageResults!!.isEmpty())
    }

    @Test
    fun testResultsEnforceLimitOf50() {
        val tm = createTelegramManager()
        var messageResults: List<MessageSearchResult>? = null

        tm.searchMessages("a") { outcome ->
            messageResults = outcome.items
        }

        assertNotNull(messageResults)
        assertTrue("Result count should be <= 50 entries", messageResults!!.size <= 50)
    }

    @Test
    fun testDpadLeftRightSwitchTabsWhenSearchInputHasFocus() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.setTheme(R.style.Theme_TeleFlip)
        val tm = createTelegramManager()
        val dialog = SearchDialog(context, tm, {}, { _, _ -> })
        dialog.show()

        val etSearchInput = dialog.findViewById<com.teleflip.app.ui.LabeledInputView>(R.id.liv_search_input).editText
        assertTrue("Search input should have focus initially", etSearchInput.hasFocus())
        assertEquals(SearchDialog.SearchTab.CHATS, dialog.currentTab)

        val dpadRightDown = KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT, 0)
        dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT, dpadRightDown)
        assertEquals(
            "DPAD_RIGHT should switch tab to CONTACTS when input has focus and no multi-tap active",
            SearchDialog.SearchTab.CONTACTS,
            dialog.currentTab,
        )

        dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT, dpadRightDown)
        assertEquals("DPAD_RIGHT should switch tab to MESSAGES", SearchDialog.SearchTab.MESSAGES, dialog.currentTab)

        val dpadLeftDown = KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, 0)
        dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_LEFT, dpadLeftDown)
        assertEquals("DPAD_LEFT should switch tab back to CONTACTS", SearchDialog.SearchTab.CONTACTS, dialog.currentTab)

        dialog.dismiss()
    }

    @Test
    fun testVendorSoftkeyKeycodes() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.setTheme(R.style.Theme_TeleFlip)
        val tm = createTelegramManager()
        val dialog = SearchDialog(context, tm, {}, { _, _ -> })
        dialog.show()

        val etSearchInput = dialog.findViewById<LabeledInputView>(R.id.liv_search_input).editText
        etSearchInput.setText("Hello")
        assertEquals("Hello", etSearchInput.text.toString())

        // Vendor soft left key (132) -> Clear
        val softLeftEvent = KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, 132, 0)
        val handledLeft = dialog.onKeyDown(132, softLeftEvent)
        assertTrue(handledLeft)
        assertEquals("", etSearchInput.text.toString())

        // Vendor soft left key (228) -> Clear
        etSearchInput.setText("World")
        val softLeft228Event = KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, 228, 0)
        dialog.onKeyDown(228, softLeft228Event)
        assertEquals("", etSearchInput.text.toString())

        // Vendor soft right key (229) -> Dismiss
        val softRightEvent = KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, 229, 0)
        val handledRight = dialog.onKeyDown(229, softRightEvent)
        assertTrue(handledRight)
        assertFalse("Dialog should be dismissed on vendor soft right key 229", dialog.isShowing)
    }

    @Test
    fun testSoftkeyManagerIntegrationAndLabels() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.setTheme(R.style.Theme_TeleFlip)
        val tm = createTelegramManager()
        val dialog = SearchDialog(context, tm, {}, { _, _ -> })
        dialog.show()

        val tvLeft = dialog.findViewById<TextView>(R.id.tv_softkey_left)
        val tvCenter = dialog.findViewById<TextView>(R.id.tv_softkey_center)
        val tvRight = dialog.findViewById<TextView>(R.id.tv_softkey_right)

        assertEquals("Clear", tvLeft.text.toString())
        assertEquals("Select", tvCenter.text.toString())
        assertEquals("Back", tvRight.text.toString())

        val etSearchInput = dialog.findViewById<LabeledInputView>(R.id.liv_search_input).editText
        etSearchInput.setText("Test Query")

        tvLeft.performClick()
        assertEquals("", etSearchInput.text.toString())

        tvRight.performClick()
        assertFalse("Dialog should be dismissed when right softkey clicked", dialog.isShowing)
    }

    @Test
    fun testDpadDownWhenEmptyFocusesActiveTabHeader() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.setTheme(R.style.Theme_TeleFlip)
        RecentSearchQueryStore(context).clear()
        val tm = createTelegramManager()
        tm.setChatsForTesting(emptyList())
        val dialog = SearchDialog(context, tm, {}, { _, _ -> })
        dialog.show()

        val etSearchInput = dialog.findViewById<LabeledInputView>(R.id.liv_search_input).editText
        val tabChats = dialog.findViewById<TextView>(R.id.tab_search_chats)
        assertTrue(etSearchInput.hasFocus())

        val dpadDownEvent = KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN, 0)
        val handled = dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_DOWN, dpadDownEvent)

        assertTrue(handled)
        assertTrue("Tab chats should have focus when search results are empty", tabChats.hasFocus())

        dialog.dismiss()
    }

    @Test
    fun testDpadLeftRightSwitchTabsWhenSearchInputDoesNotHaveFocus() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.setTheme(R.style.Theme_TeleFlip)
        val tm = createTelegramManager()
        val dialog = SearchDialog(context, tm, {}, { _, _ -> })
        dialog.show()

        val etSearchInput = dialog.findViewById<com.teleflip.app.ui.LabeledInputView>(R.id.liv_search_input).editText
        val tabChats = dialog.findViewById<android.view.View>(R.id.tab_search_chats)

        tabChats.isFocusableInTouchMode = true
        tabChats.requestFocus()
        etSearchInput.clearFocus()
        assertFalse("Search input should not have focus", etSearchInput.hasFocus())
        assertEquals(SearchDialog.SearchTab.CHATS, dialog.currentTab)

        val dpadRightDown = KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT, 0)
        dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT, dpadRightDown)
        assertEquals("DPAD_RIGHT should switch tab to CONTACTS when input lacks focus", SearchDialog.SearchTab.CONTACTS, dialog.currentTab)

        dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT, dpadRightDown)
        assertEquals("DPAD_RIGHT should switch tab to MESSAGES when input lacks focus", SearchDialog.SearchTab.MESSAGES, dialog.currentTab)

        val dpadLeftDown = KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, 0)
        dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_LEFT, dpadLeftDown)
        assertEquals("DPAD_LEFT should switch tab back to CONTACTS when input lacks focus", SearchDialog.SearchTab.CONTACTS, dialog.currentTab)

        dialog.dismiss()
    }

    @Test
    fun testDpadRightCommitsMultiTapWhenSearchInputHasFocus() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.setTheme(R.style.Theme_TeleFlip)
        val tm = createTelegramManager()
        val dialog = SearchDialog(context, tm, {}, { _, _ -> })
        dialog.show()

        val etSearchInput = dialog.findViewById<com.teleflip.app.ui.LabeledInputView>(R.id.liv_search_input).editText
        assertTrue("Search input should have focus", etSearchInput.hasFocus())

        // Key '2' -> 'A' (CAP_FIRST mode)
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2, 0)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_2, 0)))
        assertEquals("A", etSearchInput.text.toString())

        // KEYCODE_DPAD_RIGHT commits 'A' manually and is consumed
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT, 0)))

        // Key '2' again -> inserts new char 'a' instead of cycling 'A' to 'b'
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2, 0)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_2, 0)))
        assertEquals("Aa", etSearchInput.text.toString())
        assertEquals(SearchDialog.SearchTab.CHATS, dialog.currentTab)

        dialog.dismiss()
    }

    @Test
    fun testSearchInputDebouncesBy300ms() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.setTheme(R.style.Theme_TeleFlip)
        var searchCallCount = 0
        var lastSearchQuery = ""

        val tm = mock(TelegramManager::class.java)
        doAnswer { invocation ->
            searchCallCount++
            lastSearchQuery = invocation.getArgument(0) as String
            @Suppress("UNCHECKED_CAST")
            val callback = invocation.getArgument(1) as (SearchOutcome<ChatModel>) -> Unit
            callback(SearchOutcome.Success(emptyList()))
            null
        }.`when`(tm).searchChats(anyString(), anyKotlin())

        val dialog = SearchDialog(context, tm, {}, { _, _ -> })
        dialog.show()

        val input = dialog.findViewById<com.teleflip.app.ui.LabeledInputView>(R.id.liv_search_input).editText
        input.setText("News")

        // Before 300ms delay: no search should be dispatched
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200))
        assertEquals("Search should not be dispatched before 300ms", 0, searchCallCount)

        // After 300ms delay total: search should be dispatched
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(150))
        assertEquals("Search should be dispatched after 300ms", 1, searchCallCount)
        assertEquals("News", lastSearchQuery)

        dialog.dismiss()
    }

    @Test
    fun testRapidTypingCancelsPendingDebouncedJob() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.setTheme(R.style.Theme_TeleFlip)
        val searchedQueries = mutableListOf<String>()

        val tm = mock(TelegramManager::class.java)
        doAnswer { invocation ->
            val q = invocation.getArgument(0) as String
            searchedQueries.add(q)
            @Suppress("UNCHECKED_CAST")
            val callback = invocation.getArgument(1) as (SearchOutcome<ChatModel>) -> Unit
            callback(SearchOutcome.Success(emptyList()))
            null
        }.`when`(tm).searchChats(anyString(), anyKotlin())

        val dialog = SearchDialog(context, tm, {}, { _, _ -> })
        dialog.show()

        val input = dialog.findViewById<com.teleflip.app.ui.LabeledInputView>(R.id.liv_search_input).editText

        // Rapid keypresses
        input.setText("N")
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))

        input.setText("Ne")
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))

        input.setText("News")
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))

        // No queries dispatched yet
        assertTrue("Intermediate queries should be debounced", searchedQueries.isEmpty())

        // Wait until 300ms after last keypress
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(250))

        assertEquals("Only final query should be dispatched", 1, searchedQueries.size)
        assertEquals("News", searchedQueries.first())

        dialog.dismiss()
    }

    @Test
    fun testStaleSearchResponsesAreDropped() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.setTheme(R.style.Theme_TeleFlip)

        var pendingCallback: ((SearchOutcome<ChatModel>) -> Unit)? = null
        var secondCallback: ((SearchOutcome<ChatModel>) -> Unit)? = null

        val tm = mock(TelegramManager::class.java)
        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            pendingCallback = invocation.getArgument(1) as (SearchOutcome<ChatModel>) -> Unit
            null
        }.`when`(tm).searchChats(eqKotlin("Query1"), anyKotlin())

        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            secondCallback = invocation.getArgument(1) as (SearchOutcome<ChatModel>) -> Unit
            null
        }.`when`(tm).searchChats(eqKotlin("Query2"), anyKotlin())

        // Chats tab chains public group/channel search after own chats;
        // the mock must answer it or the spinner never hides.
        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            val callback = invocation.getArgument(1) as (SearchOutcome<ChatModel>) -> Unit
            callback(SearchOutcome.Success(emptyList()))
            null
        }.`when`(tm).searchPublicChats(anyString(), anyKotlin())

        val dialog = SearchDialog(context, tm, {}, { _, _ -> })
        dialog.show()

        val input = dialog.findViewById<com.teleflip.app.ui.LabeledInputView>(R.id.liv_search_input).editText
        val progressBar = dialog.findViewById<ProgressBar>(R.id.progress_search)

        // First query
        input.setText("Query1")
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(350))
        assertNotNull("Callback for Query1 should be captured", pendingCallback)

        // Second query before first callback returns
        input.setText("Query2")
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(350))
        assertNotNull("Callback for Query2 should be captured", secondCallback)

        // Now invoke first (stale) callback
        val staleResult = listOf(ChatModel(99L, "Stale Chat", "Old msg", "10:00", 0, ChatType.DIRECT, "SC"))
        pendingCallback?.invoke(SearchOutcome.Success(staleResult))

        // Progress bar should still be visible because Query2 is active and hasn't finished
        assertEquals(View.VISIBLE, progressBar.visibility)

        // Now invoke second callback
        val validResult = listOf(ChatModel(100L, "Valid Chat", "New msg", "10:05", 0, ChatType.DIRECT, "VC"))
        secondCallback?.invoke(SearchOutcome.Success(validResult))

        // Progress bar should now be GONE
        assertEquals(View.GONE, progressBar.visibility)

        dialog.dismiss()
    }

    @Test
    fun testClearingInputResetsResultsAndHidesSpinnerImmediately() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.setTheme(R.style.Theme_TeleFlip)
        RecentSearchQueryStore(context).clear()

        val tm = createTelegramManager()
        val dialog = SearchDialog(context, tm, {}, { _, _ -> })
        dialog.show()

        val input = dialog.findViewById<com.teleflip.app.ui.LabeledInputView>(R.id.liv_search_input).editText
        val progressBar = dialog.findViewById<ProgressBar>(R.id.progress_search)
        val emptyLayout = dialog.findViewById<View>(R.id.layout_search_empty)
        val emptyTitle = dialog.findViewById<TextView>(R.id.tv_search_empty_title)
        val recentChatsHeader = dialog.findViewById<View>(R.id.tv_search_recent_chats_header)

        // Type search term and wait for search to complete
        input.setText("News")
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(350))

        assertEquals(View.GONE, progressBar.visibility)
        assertEquals(View.GONE, emptyLayout.visibility)

        // Clear search input on CHATS tab: spinner stays hidden and offline getRecentlyFoundChats returns empty
        input.setText("")
        assertEquals(View.GONE, progressBar.visibility)
        assertEquals(View.GONE, recentChatsHeader.visibility)
        assertEquals(View.VISIBLE, emptyLayout.visibility)

        // On CONTACTS tab (no recent chats section), clearing shows the text prompt immediately
        dialog.selectTab(SearchDialog.SearchTab.CONTACTS)
        assertEquals(View.GONE, progressBar.visibility)
        assertEquals(View.VISIBLE, emptyLayout.visibility)
        assertEquals("Type a keyword to search", emptyTitle.text.toString())

        dialog.dismiss()
    }

    @Test
    fun testDismissCommitsCharacterInSearchDialog() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.setTheme(R.style.Theme_TeleFlip)

        val tm = createTelegramManager()
        val dialog = SearchDialog(context, tm, {}, { _, _ -> })
        dialog.show()

        val input = dialog.findViewById<com.teleflip.app.ui.LabeledInputView>(R.id.liv_search_input).editText
        assertTrue("Search input should have focus", input.hasFocus())

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2, 0)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_2, 0)))
        assertEquals("A", input.text.toString())

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK, 0)))

        assertEquals("A", input.text.toString())
    }

    @Test
    fun testVendorSoftLeftKeycodesClearSearchInput() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.setTheme(R.style.Theme_TeleFlip)

        val tm = createTelegramManager()
        val dialog = SearchDialog(context, tm, {}, { _, _ -> })
        dialog.show()

        val input = dialog.findViewById<LabeledInputView>(R.id.liv_search_input).editText
        val vendorLeftCodes = listOf(132, 60, 228)

        for (code in vendorLeftCodes) {
            input.setText("TestQuery")
            val event = KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, code, 0)
            val handled = dialog.onKeyDown(code, event)
            assertTrue("Vendor soft left keycode $code should be handled by SearchDialog", handled)
            assertEquals("Search input should be cleared by keycode $code", "", input.text.toString())
        }

        dialog.dismiss()
    }

    @Test
    fun testVendorSoftRightKeycodesDismissSearchDialog() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.setTheme(R.style.Theme_TeleFlip)

        val tm = createTelegramManager()
        val vendorRightCodes = listOf(229, 230, 61, 158)

        for (code in vendorRightCodes) {
            val dialog = SearchDialog(context, tm, {}, { _, _ -> })
            dialog.show()
            assertTrue("SearchDialog should be showing", dialog.isShowing)

            val event = KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, code, 0)
            val handled = dialog.onKeyDown(code, event)
            assertTrue("Vendor soft right keycode $code should be handled", handled)
            assertFalse("SearchDialog should be dismissed after keycode $code", dialog.isShowing)
        }
    }

    @Test
    fun testSearchDialogSoftkeyBarInitializedWithLabelsAndClickListener() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.setTheme(R.style.Theme_TeleFlip)

        val tm = createTelegramManager()
        val dialog = SearchDialog(context, tm, {}, { _, _ -> })
        dialog.show()

        val tvLeft = dialog.findViewById<TextView>(R.id.tv_softkey_left)
        val tvCenter = dialog.findViewById<TextView>(R.id.tv_softkey_center)
        val tvRight = dialog.findViewById<TextView>(R.id.tv_softkey_right)

        assertNotNull("tv_softkey_left should exist", tvLeft)
        assertNotNull("tv_softkey_center should exist", tvCenter)
        assertNotNull("tv_softkey_right should exist", tvRight)

        assertEquals("Clear", tvLeft.text.toString())
        assertEquals("Select", tvCenter.text.toString())
        assertEquals("Back", tvRight.text.toString())

        val input = dialog.findViewById<LabeledInputView>(R.id.liv_search_input).editText
        input.setText("Some Text")
        tvLeft.performClick()
        assertEquals("Clicking left softkey view should clear input", "", input.text.toString())

        tvRight.performClick()
        assertFalse("Clicking right softkey view should dismiss dialog", dialog.isShowing)
    }

    @Test
    fun testSearchInputModeBadgeVisibleAndUpdatesOnPound() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.setTheme(R.style.Theme_TeleFlip)
        val tm = createTelegramManager()
        val dialog = SearchDialog(context, tm, {}, { _, _ -> })
        dialog.show()

        val livSearch = dialog.findViewById<LabeledInputView>(R.id.liv_search_input)
        assertEquals(View.VISIBLE, livSearch.modeView.visibility)
        assertEquals("[#] Abc", livSearch.modeView.text.toString())

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_POUND, 0)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_POUND, 0)))
        assertEquals(View.VISIBLE, livSearch.modeView.visibility)
        assertEquals("[#] abc", livSearch.modeView.text.toString())

        // Type-to-search while focus is on a tab moves focus to search input and inserts char
        val tabContacts = dialog.findViewById<TextView>(R.id.tab_search_contacts)
        tabContacts.requestFocus()
        assertFalse(livSearch.editText.hasFocus())
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2, 0)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_2, 0)))
        assertTrue(livSearch.editText.hasFocus())
        assertEquals("a", livSearch.editText.text.toString())

        dialog.dismiss()
    }

    private fun sampleMessageResults(
        count: Int,
        startId: Long = 1L,
    ): List<MessageSearchResult> =
        (0 until count).map { idx ->
            MessageSearchResult(
                messageId = startId + idx,
                chatId = 10L,
                chatTitle = "Test Chat",
                senderName = "Alice",
                text = "Sample message #${startId + idx}",
                time = "12:0$idx",
            )
        }

    @Test
    fun testMessageSearchResultAdapterLoadingFooterToggle() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.setTheme(R.style.Theme_TeleFlip)
        val adapter = MessageSearchResultAdapter(onItemClick = {})
        adapter.submitList(sampleMessageResults(2))

        assertFalse(adapter.isLoadingMore)
        assertEquals(2, adapter.itemCount)
        assertEquals(MessageSearchResultAdapter.VIEW_TYPE_ITEM, adapter.getItemViewType(0))
        assertEquals(MessageSearchResultAdapter.VIEW_TYPE_ITEM, adapter.getItemViewType(1))

        adapter.setLoadingMore(true)
        assertTrue(adapter.isLoadingMore)
        assertEquals(3, adapter.itemCount)
        assertEquals(MessageSearchResultAdapter.VIEW_TYPE_LOADING, adapter.getItemViewType(2))
        assertNull(adapter.getItemAt(2))

        // Repeated calls must not add duplicate loading footers
        adapter.setLoadingMore(true)
        assertEquals(3, adapter.itemCount)

        val parent = FrameLayout(context)
        val footerHolder = adapter.onCreateViewHolder(parent, MessageSearchResultAdapter.VIEW_TYPE_LOADING)
        assertTrue(footerHolder is MessageSearchResultAdapter.LoadingViewHolder)
        assertNotNull(footerHolder.itemView.findViewById<ProgressBar>(R.id.progress_search_loading_more))
        adapter.onBindViewHolder(footerHolder, 2)
        adapter.onViewRecycled(footerHolder)

        adapter.setLoadingMore(false)
        assertFalse(adapter.isLoadingMore)
        assertEquals(2, adapter.itemCount)

        // submitList resets any active loading footer
        adapter.setLoadingMore(true)
        assertTrue(adapter.isLoadingMore)
        adapter.submitList(sampleMessageResults(1, startId = 100L))
        assertFalse(adapter.isLoadingMore)
        assertEquals(1, adapter.itemCount)
    }

    private fun layoutSearchRecyclerView(dialog: SearchDialog): RecyclerView {
        val rvResults = dialog.findViewById<RecyclerView>(R.id.rv_search_results)
        rvResults.measure(
            View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY),
        )
        rvResults.layout(0, 0, 320, 480)
        return rvResults
    }

    private fun triggerDpadDown(
        dialog: SearchDialog,
        times: Int,
    ) {
        val dpadDown = KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN, 0)
        repeat(times) { dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_DOWN, dpadDown) }
    }

    @Test
    fun testMessagePaginationTogglesLoadingFooterOnSuccessAndFailure() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.setTheme(R.style.Theme_TeleFlip)

        var page2Callback: ((SearchOutcome<MessageSearchResult>) -> Unit)? = null
        var page3Callback: ((SearchOutcome<MessageSearchResult>) -> Unit)? = null
        var page2CallCount = 0

        val tm = mock(TelegramManager::class.java)
        doAnswer { invocation ->
            val offset = invocation.getArgument(1) as String

            @Suppress("UNCHECKED_CAST")
            val cb = invocation.getArgument(6) as (SearchOutcome<MessageSearchResult>) -> Unit
            when (offset) {
                "" -> cb(SearchOutcome.Success(sampleMessageResults(5, startId = 1L), totalCount = 10, nextOffset = "page2"))
                "page2" -> {
                    page2CallCount++
                    page2Callback = cb
                }
                "page3" -> page3Callback = cb
            }
            null
        }.`when`(tm).searchMessages(anyString(), anyString(), anyInt(), anyKotlin(), anyInt(), anyInt(), anyKotlin())

        val dialog = SearchDialog(context, tm, {}, { _, _ -> })
        dialog.show()
        dialog.selectTab(SearchDialog.SearchTab.MESSAGES)

        val input = dialog.findViewById<LabeledInputView>(R.id.liv_search_input).editText
        val rvResults = layoutSearchRecyclerView(dialog)
        input.setText("dinner")
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(350))
        rvResults.layout(0, 0, 320, 480)

        val adapter = rvResults.adapter as MessageSearchResultAdapter
        assertFalse(adapter.isLoadingMore)
        assertEquals(5, adapter.itemCount)

        // Navigate down via D-pad (input -> filter bar -> item 0 -> item 1 -> item 2) to trigger pagination
        triggerDpadDown(dialog, 4)

        assertEquals("Pagination should fire once", 1, page2CallCount)
        assertNotNull("Page 2 callback should be pending", page2Callback)
        assertTrue("Footer should be shown while loading page 2", adapter.isLoadingMore)
        assertEquals(6, adapter.itemCount)
        assertEquals(MessageSearchResultAdapter.VIEW_TYPE_LOADING, adapter.getItemViewType(5))

        // Rapid D-pad down while loading must not create duplicate footers or duplicate requests
        triggerDpadDown(dialog, 1)
        assertEquals("Duplicate pagination request should be suppressed", 1, page2CallCount)
        assertEquals(6, adapter.itemCount)

        // Deliver page 2 results
        page2Callback?.invoke(SearchOutcome.Success(sampleMessageResults(2, startId = 6L), totalCount = 10, nextOffset = "page3"))
        assertFalse("Footer should hide after page 2 arrives", adapter.isLoadingMore)
        assertEquals(7, adapter.itemCount)
        assertEquals(MessageSearchResultAdapter.VIEW_TYPE_ITEM, adapter.getItemViewType(6))

        // Trigger page 3 and simulate empty final page
        rvResults.layout(0, 0, 320, 480)
        triggerDpadDown(dialog, 1)
        assertNotNull("Page 3 callback should be pending", page3Callback)
        assertTrue("Footer should be shown while loading page 3", adapter.isLoadingMore)
        assertEquals(8, adapter.itemCount)

        page3Callback?.invoke(SearchOutcome.Success(emptyList(), totalCount = 0, nextOffset = ""))
        assertFalse("Footer should hide when pagination returns empty", adapter.isLoadingMore)
        assertEquals(7, adapter.itemCount)

        dialog.dismiss()
    }

    @Test
    fun testChangingSearchTextAndSwitchingTabsClearsLoadingFooter() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.setTheme(R.style.Theme_TeleFlip)

        var pendingPaginationCallback: ((SearchOutcome<MessageSearchResult>) -> Unit)? = null
        val tm = mock(TelegramManager::class.java)
        doAnswer { invocation ->
            val offset = invocation.getArgument(1) as String

            @Suppress("UNCHECKED_CAST")
            val cb = invocation.getArgument(6) as (SearchOutcome<MessageSearchResult>) -> Unit
            if (offset.isEmpty()) {
                cb(SearchOutcome.Success(sampleMessageResults(5, startId = 1L), totalCount = 10, nextOffset = "page2"))
            } else {
                pendingPaginationCallback = cb
            }
            null
        }.`when`(tm).searchMessages(anyString(), anyString(), anyInt(), anyKotlin(), anyInt(), anyInt(), anyKotlin())

        val emptyChatsAnswer: (org.mockito.invocation.InvocationOnMock) -> Unit = { invocation ->
            @Suppress("UNCHECKED_CAST")
            (invocation.getArgument(1) as (SearchOutcome<ChatModel>) -> Unit)(SearchOutcome.Success(emptyList()))
        }
        doAnswer(emptyChatsAnswer).`when`(tm).searchChats(anyString(), anyKotlin())
        doAnswer(emptyChatsAnswer).`when`(tm).searchPublicChats(anyString(), anyKotlin())

        val dialog = SearchDialog(context, tm, {}, { _, _ -> })
        dialog.show()
        dialog.selectTab(SearchDialog.SearchTab.MESSAGES)

        val input = dialog.findViewById<LabeledInputView>(R.id.liv_search_input).editText
        val rvResults = layoutSearchRecyclerView(dialog)
        input.setText("dinner")
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(350))
        rvResults.layout(0, 0, 320, 480)

        val adapter = rvResults.adapter as MessageSearchResultAdapter
        triggerDpadDown(dialog, 4)
        assertTrue("Footer should be active before tab switch", adapter.isLoadingMore)

        // Switching tabs must immediately reset loading footer
        dialog.selectTab(SearchDialog.SearchTab.CHATS)
        assertFalse("Switching tabs should reset isLoadingMore", adapter.isLoadingMore)
        assertEquals(5, adapter.itemCount)

        // Stale pagination response after tab switch must be ignored
        pendingPaginationCallback?.invoke(SearchOutcome.Success(sampleMessageResults(2, startId = 20L), totalCount = 10, nextOffset = ""))
        assertFalse(adapter.isLoadingMore)
        assertEquals(5, adapter.itemCount)

        // Switch back to MESSAGES, trigger pagination again, then change search text
        dialog.selectTab(SearchDialog.SearchTab.MESSAGES)
        layoutSearchRecyclerView(dialog)
        input.requestFocus()
        triggerDpadDown(dialog, 4)
        assertTrue("Footer should be active before query change", adapter.isLoadingMore)

        input.setText("lunch")
        assertFalse("Changing search text should immediately reset isLoadingMore", adapter.isLoadingMore)

        dialog.dismiss()
    }

    @Test
    fun testSearchDialogDefaultsToSavedKeypadTimeoutAndRespectsOverride() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.setTheme(R.style.Theme_TeleFlip)
        val prefs = context.getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE)
        val tm = mock(TelegramManager::class.java)

        prefs.edit().clear().commit()
        val defaultDialog = SearchDialog(context, tm, {}, { _, _ -> })
        defaultDialog.show()
        assertEquals(500L, defaultDialog.keypadEngine?.timeoutMs)
        defaultDialog.dismiss()

        prefs.edit().putLong("keypad_timeout_ms", 900L).commit()
        val slowDialog = SearchDialog(context, tm, {}, { _, _ -> })
        slowDialog.show()
        assertEquals(900L, slowDialog.keypadEngine?.timeoutMs)
        slowDialog.dismiss()

        prefs.edit().putLong("keypad_timeout_ms", 300L).commit()
        val fastDialog = SearchDialog(context, tm, {}, { _, _ -> })
        fastDialog.show()
        assertEquals(300L, fastDialog.keypadEngine?.timeoutMs)
        fastDialog.dismiss()

        prefs.edit().putLong("keypad_timeout_ms", 777L).commit()
        val invalidDialog = SearchDialog(context, tm, {}, { _, _ -> })
        invalidDialog.show()
        assertEquals(500L, invalidDialog.keypadEngine?.timeoutMs)
        invalidDialog.dismiss()

        prefs.edit().putLong("keypad_timeout_ms", 900L).commit()
        val overrideDialog = SearchDialog(context, tm, {}, { _, _ -> }, timeoutMs = 300L)
        overrideDialog.show()
        assertEquals(300L, overrideDialog.keypadEngine?.timeoutMs)
        overrideDialog.dismiss()

        prefs.edit().clear().commit()
    }

    @Test
    fun testRecentSearchQueryStorePersistsUpToFiveUniqueQueriesInMostRecentOrder() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = RecentSearchQueryStore(context)
        store.clear()

        listOf("  ", "one", "two", "three", "four", "five", "six", "THREE").forEach { store.recordQuery(it) }

        assertEquals(listOf("THREE", "six", "five", "four", "two"), store.getRecentQueries())
        store.clear()
    }

    @Test
    fun testBlankChatsStateShowsRecentQueriesAndRecentChatsAndRunsSelectedQuery() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.setTheme(R.style.Theme_TeleFlip)
        val store = RecentSearchQueryStore(context)
        store.clear()
        store.recordQuery("alice")
        store.recordQuery("dinner")

        val recentChat = ChatModel(42L, "Alice Smith", "Dinner at 7 PM", "12:35", 0, ChatType.DIRECT, "AS")
        val searchedQueries = mutableListOf<String>()
        val tm = mock(TelegramManager::class.java)
        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            (invocation.getArgument(1) as (List<ChatModel>) -> Unit)(listOf(recentChat))
            null
        }.`when`(tm).getRecentlyFoundChats(anyInt(), anyKotlin())
        doAnswer { invocation ->
            searchedQueries.add(invocation.getArgument(0) as String)
            @Suppress("UNCHECKED_CAST")
            (invocation.getArgument(1) as (SearchOutcome<ChatModel>) -> Unit)(SearchOutcome.Success(listOf(recentChat)))
            null
        }.`when`(tm).searchChats(anyString(), anyKotlin())
        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            (invocation.getArgument(1) as (SearchOutcome<ChatModel>) -> Unit)(SearchOutcome.Success(emptyList()))
            null
        }.`when`(tm).searchPublicChats(anyString(), anyKotlin())

        val dialog = SearchDialog(context, tm, {}, { _, _ -> })
        dialog.show()

        val recentQueriesLayout = dialog.findViewById<View>(R.id.layout_search_recent_queries)
        val chipsRow = dialog.findViewById<LinearLayout>(R.id.layout_search_recent_query_chips)
        val recentChatsHeader = dialog.findViewById<View>(R.id.tv_search_recent_chats_header)
        val emptyLayout = dialog.findViewById<View>(R.id.layout_search_empty)
        val rvResults = dialog.findViewById<RecyclerView>(R.id.rv_search_results)

        assertEquals(View.VISIBLE, recentQueriesLayout.visibility)
        assertEquals(2, chipsRow.childCount)
        assertEquals(View.VISIBLE, recentChatsHeader.visibility)
        assertEquals(View.GONE, emptyLayout.visibility)
        assertEquals(1, rvResults.adapter?.itemCount)

        // Selecting a recent query chip populates input and triggers immediate search
        chipsRow.getChildAt(0).performClick()
        val input = dialog.findViewById<LabeledInputView>(R.id.liv_search_input).editText
        assertEquals("dinner", input.text.toString())
        assertEquals(listOf("dinner"), searchedQueries)
        assertEquals(View.GONE, recentQueriesLayout.visibility)
        assertEquals(View.GONE, recentChatsHeader.visibility)

        dialog.dismiss()
        store.clear()
    }

    @Test
    fun testBlankChatsStateShowsEmptyPromptOnlyWhenBothRecentsAreEmpty() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.setTheme(R.style.Theme_TeleFlip)
        RecentSearchQueryStore(context).clear()

        val tm = mock(TelegramManager::class.java)
        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            (invocation.getArgument(1) as (List<ChatModel>) -> Unit)(emptyList())
            null
        }.`when`(tm).getRecentlyFoundChats(anyInt(), anyKotlin())

        val dialog = SearchDialog(context, tm, {}, { _, _ -> })
        dialog.show()

        assertEquals(View.GONE, dialog.findViewById<View>(R.id.layout_search_recent_queries).visibility)
        assertEquals(View.GONE, dialog.findViewById<View>(R.id.tv_search_recent_chats_header).visibility)
        assertEquals(View.VISIBLE, dialog.findViewById<View>(R.id.layout_search_empty).visibility)
        assertEquals(View.GONE, dialog.findViewById<ProgressBar>(R.id.progress_search).visibility)

        dialog.dismiss()
    }

    @Test
    fun testStaleRecentChatsCallbackIsIgnoredAfterTypingLiveQuery() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.setTheme(R.style.Theme_TeleFlip)
        RecentSearchQueryStore(context).clear()

        var pendingRecentsCallback: ((List<ChatModel>) -> Unit)? = null
        val liveChat = ChatModel(77L, "Live Match", "Hello", "12:10", 0, ChatType.DIRECT, "LM")
        val staleRecent = ChatModel(88L, "Stale Recent", "Old", "11:00", 0, ChatType.DIRECT, "SR")
        val tm = mock(TelegramManager::class.java)
        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            pendingRecentsCallback = invocation.getArgument(1) as (List<ChatModel>) -> Unit
            null
        }.`when`(tm).getRecentlyFoundChats(anyInt(), anyKotlin())
        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            (invocation.getArgument(1) as (SearchOutcome<ChatModel>) -> Unit)(SearchOutcome.Success(listOf(liveChat)))
            null
        }.`when`(tm).searchChats(anyString(), anyKotlin())
        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            (invocation.getArgument(1) as (SearchOutcome<ChatModel>) -> Unit)(SearchOutcome.Success(emptyList()))
            null
        }.`when`(tm).searchPublicChats(anyString(), anyKotlin())

        val dialog = SearchDialog(context, tm, {}, { _, _ -> })
        dialog.show()
        assertNotNull(pendingRecentsCallback)

        val input = dialog.findViewById<LabeledInputView>(R.id.liv_search_input).editText
        input.setText("Live")
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(350))

        // Deliver stale recent-chats response after live search completed
        pendingRecentsCallback?.invoke(listOf(staleRecent))

        val rvResults = dialog.findViewById<RecyclerView>(R.id.rv_search_results)
        assertEquals(1, rvResults.adapter?.itemCount)
        assertEquals(View.GONE, dialog.findViewById<View>(R.id.tv_search_recent_chats_header).visibility)

        dialog.dismiss()
    }

    @Test
    fun testNumericShortcutsOpenResultsWhenResultsFocusedAndTypeWhenTabsOrInputFocused() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.setTheme(R.style.Theme_TeleFlip)
        val store = RecentSearchQueryStore(context)
        store.clear()

        val chats =
            listOf(
                ChatModel(1L, "First Chat", "One", "12:00", 0, ChatType.DIRECT, "FC"),
                ChatModel(2L, "Second Chat", "Two", "12:01", 0, ChatType.DIRECT, "SC"),
            )
        val recordedChatIds = mutableListOf<Long>()
        val tm = mock(TelegramManager::class.java)
        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            (invocation.getArgument(1) as (List<ChatModel>) -> Unit)(chats)
            null
        }.`when`(tm).getRecentlyFoundChats(anyInt(), anyKotlin())
        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            (invocation.getArgument(1) as (SearchOutcome<ChatModel>) -> Unit)(SearchOutcome.Success(chats))
            null
        }.`when`(tm).searchChats(anyString(), anyKotlin())
        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            (invocation.getArgument(1) as (SearchOutcome<ChatModel>) -> Unit)(SearchOutcome.Success(emptyList()))
            null
        }.`when`(tm).searchPublicChats(anyString(), anyKotlin())
        doAnswer { invocation ->
            recordedChatIds.add(invocation.getArgument(0) as Long)
            null
        }.`when`(tm).addRecentlyFoundChat(org.mockito.ArgumentMatchers.anyLong())

        var selectedChat: ChatModel? = null
        val dialog = SearchDialog(context, tm, { selectedChat = it }, { _, _ -> })
        dialog.show()

        val input = dialog.findViewById<LabeledInputView>(R.id.liv_search_input).editText
        input.setText("Chat")
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(350))
        val rvResults = layoutSearchRecyclerView(dialog)

        // Move focus into rvResults
        triggerDpadDown(dialog, 1)
        assertNotNull(rvResults.findContainingItemView(dialog.currentFocus!!))

        // Press key '2' while focused in results -> opens 2nd result, records query and recently found chat
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2, 0)))
        assertEquals(2L, selectedChat?.id)
        assertEquals(listOf(2L), recordedChatIds)
        assertEquals(listOf("Chat"), store.getRecentQueries())
        assertFalse(dialog.isShowing)

        // Reopen and verify key '2' while filter chip is focused still routes to T9 input
        val dialog2 = SearchDialog(context, tm, {}, { _, _ -> })
        dialog2.show()
        dialog2.selectTab(SearchDialog.SearchTab.MESSAGES)
        val filterType = dialog2.findViewById<View>(R.id.btn_search_filter_type)
        filterType.requestFocus()
        assertTrue(filterType.hasFocus())

        assertTrue(dialog2.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2, 0)))
        assertTrue(dialog2.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_2, 0)))
        val input2 = dialog2.findViewById<LabeledInputView>(R.id.liv_search_input).editText
        assertTrue(input2.hasFocus())
        assertEquals("A", input2.text.toString())

        dialog2.dismiss()
        store.clear()
    }

    @Test
    fun testParallelChatSearchRendersOwnChatsProgressivelyAndMergesPublicChats() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.setTheme(R.style.Theme_TeleFlip)
        RecentSearchQueryStore(context).clear()

        var ownCallback: ((SearchOutcome<ChatModel>) -> Unit)? = null
        var publicCallback: ((SearchOutcome<ChatModel>) -> Unit)? = null
        val tm = mock(TelegramManager::class.java)
        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            ownCallback = invocation.getArgument(1) as (SearchOutcome<ChatModel>) -> Unit
            null
        }.`when`(tm).searchChats(eqKotlin("flip"), anyKotlin())
        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            publicCallback = invocation.getArgument(1) as (SearchOutcome<ChatModel>) -> Unit
            null
        }.`when`(tm).searchPublicChats(eqKotlin("flip"), anyKotlin())

        val dialog = SearchDialog(context, tm, {}, { _, _ -> })
        dialog.show()

        val input = dialog.findViewById<LabeledInputView>(R.id.liv_search_input).editText
        val progressBar = dialog.findViewById<ProgressBar>(R.id.progress_search)
        val rvResults = layoutSearchRecyclerView(dialog)

        input.setText("flip")
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(350))

        assertNotNull("searchChats should be dispatched immediately", ownCallback)
        assertNotNull("searchPublicChats should be dispatched in parallel", publicCallback)
        assertEquals(View.VISIBLE, progressBar.visibility)

        val ownChat = ChatModel(1L, "Own Flip Chat", "Hi", "12:00", 0, ChatType.GROUP, "OF")
        val dupPublic = ChatModel(1L, "Own Flip Chat", "Hi", "12:00", 0, ChatType.GROUP, "OF")
        val publicGroup = ChatModel(2L, "Public Flip Group", "Welcome", "12:01", 0, ChatType.GROUP, "PF")

        // Own chats arrive first: rendered immediately while spinner stays visible
        ownCallback?.invoke(SearchOutcome.Success(listOf(ownChat)))
        val adapter = rvResults.adapter as com.teleflip.app.ui.ChatListAdapter
        awaitAdapterCount(adapter, 1)
        assertEquals(1, adapter.itemCount)
        assertEquals(1L, adapter.getItemAt(0)?.id)
        assertEquals(View.VISIBLE, progressBar.visibility)

        // Public chats arrive second: deduplicated and appended after own chats; spinner hides
        publicCallback?.invoke(SearchOutcome.Success(listOf(dupPublic, publicGroup)))
        awaitAdapterCount(adapter, 2)
        assertEquals(2, adapter.itemCount)
        assertEquals(listOf(1L, 2L), listOf(adapter.getItemAt(0)?.id, adapter.getItemAt(1)?.id))
        assertEquals(View.GONE, progressBar.visibility)

        dialog.dismiss()
    }

    @Test
    fun testParallelChatSearchWallClockMatchesLongestBranchNotSum() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.setTheme(R.style.Theme_TeleFlip)
        RecentSearchQueryStore(context).clear()

        val handler = android.os.Handler(Looper.getMainLooper())
        val ownChat = ChatModel(11L, "Own Chat", "Hi", "12:00", 0, ChatType.DIRECT, "OC")
        val publicChat = ChatModel(12L, "Public Chat", "Hello", "12:01", 0, ChatType.GROUP, "PC")
        val tm = mock(TelegramManager::class.java)
        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            val cb = invocation.getArgument(1) as (SearchOutcome<ChatModel>) -> Unit
            handler.postDelayed({ cb(SearchOutcome.Success(listOf(ownChat))) }, 500L)
            null
        }.`when`(tm).searchChats(eqKotlin("timing"), anyKotlin())
        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            val cb = invocation.getArgument(1) as (SearchOutcome<ChatModel>) -> Unit
            handler.postDelayed({ cb(SearchOutcome.Success(listOf(publicChat))) }, 500L)
            null
        }.`when`(tm).searchPublicChats(eqKotlin("timing"), anyKotlin())

        val dialog = SearchDialog(context, tm, {}, { _, _ -> })
        dialog.show()

        val input = dialog.findViewById<LabeledInputView>(R.id.liv_search_input).editText
        val progressBar = dialog.findViewById<ProgressBar>(R.id.progress_search)
        val rvResults = layoutSearchRecyclerView(dialog)

        input.setText("timing")
        // Advance past 300ms debounce so both branches start concurrently
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(300))
        assertEquals(View.VISIBLE, progressBar.visibility)

        // Advance 500ms: in parallel both 500ms branches complete together (serial would take 1000ms)
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
        val adapter = rvResults.adapter as com.teleflip.app.ui.ChatListAdapter
        awaitAdapterCount(adapter, 2)
        assertEquals(View.GONE, progressBar.visibility)
        assertEquals(listOf(11L, 12L), listOf(adapter.getItemAt(0)?.id, adapter.getItemAt(1)?.id))

        dialog.dismiss()
    }

    @Test
    fun testSelectingUncreatedContactCallsOpenDirectChatBeforeOnChatSelected() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.setTheme(R.style.Theme_TeleFlip)
        RecentSearchQueryStore(context).clear()

        val previewContact = ChatModel(501L, "New Contact", "", "", 0, ChatType.DIRECT, "NC")
        val createdChat = ChatModel(501L, "New Contact", "", "", 0, ChatType.DIRECT, "NC")
        val existingContact = ChatModel(502L, "Existing Contact", "Hey", "12:00", 0, ChatType.DIRECT, "EC")
        val openDirectCalls = mutableListOf<Long>()
        var pendingOpenCallback: ((ChatModel?, String?) -> Unit)? = null

        val tm = mock(TelegramManager::class.java)
        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            (invocation.getArgument(1) as (SearchOutcome<ChatModel>) -> Unit)(
                SearchOutcome.Success(listOf(previewContact, existingContact)),
            )
            null
        }.`when`(tm).searchContacts(anyString(), anyKotlin())
        `when`(tm.hasCachedChat(501L)).thenReturn(false)
        `when`(tm.hasCachedChat(502L)).thenReturn(true)
        doAnswer { invocation ->
            openDirectCalls.add(invocation.getArgument(0) as Long)
            @Suppress("UNCHECKED_CAST")
            pendingOpenCallback = invocation.getArgument(1) as (ChatModel?, String?) -> Unit
            null
        }.`when`(tm).openDirectChat(org.mockito.ArgumentMatchers.anyLong(), anyKotlin())

        val selectedChats = mutableListOf<ChatModel>()
        val dialog = SearchDialog(context, tm, { selectedChats.add(it) }, { _, _ -> })
        dialog.show()
        dialog.selectTab(SearchDialog.SearchTab.CONTACTS)

        val input = dialog.findViewById<LabeledInputView>(R.id.liv_search_input).editText
        input.setText("contact")
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(350))

        // Selecting uncreated contact defers onChatSelected until openDirectChat completes
        assertTrue(dialog.openResultAt(0))
        assertEquals(listOf(501L), openDirectCalls)
        assertTrue("onChatSelected must wait for openDirectChat", selectedChats.isEmpty())
        assertTrue("Dialog should remain open while creating private chat", dialog.isShowing)

        pendingOpenCallback?.invoke(createdChat, null)
        assertEquals(listOf(501L), selectedChats.map { it.id })
        assertFalse("Dialog should dismiss once private chat is created", dialog.isShowing)

        // Selecting an existing cached contact opens immediately without openDirectChat
        val dialog2 = SearchDialog(context, tm, { selectedChats.add(it) }, { _, _ -> })
        dialog2.show()
        dialog2.selectTab(SearchDialog.SearchTab.CONTACTS)
        val input2 = dialog2.findViewById<LabeledInputView>(R.id.liv_search_input).editText
        input2.setText("contact")
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(350))

        assertTrue(dialog2.openResultAt(1))
        assertEquals("openDirectChat must not be called for cached contact", listOf(501L), openDirectCalls)
        assertEquals(listOf(501L, 502L), selectedChats.map { it.id })
        assertFalse(dialog2.isShowing)
    }

    @Test
    fun testRecentChipActivationMovesAndKeepsFocusOnSearchInput() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.setTheme(R.style.Theme_TeleFlip)
        val store = RecentSearchQueryStore(context)
        store.clear()
        store.recordQuery("alice")
        store.recordQuery("dinner")

        val matchedChat = ChatModel(42L, "Alice Smith", "Dinner at 7 PM", "12:35", 0, ChatType.DIRECT, "AS")
        var pendingChatsCallback: ((SearchOutcome<ChatModel>) -> Unit)? = null
        var pendingPublicCallback: ((SearchOutcome<ChatModel>) -> Unit)? = null
        val tm = mock(TelegramManager::class.java)
        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            (invocation.getArgument(1) as (List<ChatModel>) -> Unit)(emptyList())
            null
        }.`when`(tm).getRecentlyFoundChats(anyInt(), anyKotlin())
        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            pendingChatsCallback = invocation.getArgument(1) as (SearchOutcome<ChatModel>) -> Unit
            null
        }.`when`(tm).searchChats(anyString(), anyKotlin())
        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            pendingPublicCallback = invocation.getArgument(1) as (SearchOutcome<ChatModel>) -> Unit
            null
        }.`when`(tm).searchPublicChats(anyString(), anyKotlin())

        val dialog = SearchDialog(context, tm, {}, { _, _ -> })
        dialog.show()

        val input = dialog.findViewById<LabeledInputView>(R.id.liv_search_input).editText
        val chipsRow = dialog.findViewById<LinearLayout>(R.id.layout_search_recent_query_chips)
        val recentQueriesLayout = dialog.findViewById<View>(R.id.layout_search_recent_queries)

        // Move focus down from input to first recent query chip
        triggerDpadDown(dialog, 1)
        assertTrue("First recent chip should hold focus", chipsRow.getChildAt(0).hasFocus())

        // Activate chip with Center OK -> recents hide immediately and focus must move to input
        dialog.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, 0))
        dialog.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER, 0))

        assertEquals("dinner", input.text.toString())
        assertEquals(View.GONE, recentQueriesLayout.visibility)
        assertTrue("Search input should hold focus while loading after chip activation", input.hasFocus())

        // Deliver async search results -> focus stays on search input
        pendingChatsCallback?.invoke(SearchOutcome.Success(listOf(matchedChat)))
        pendingPublicCallback?.invoke(SearchOutcome.Success(emptyList()))
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertTrue("Search input should retain focus after chip search completes", input.hasFocus())

        dialog.dismiss()
        store.clear()
    }

    @Test
    fun testHorizontalDpadFromFocusedResultRowSwitchesTabAndFocusesActiveTab() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.setTheme(R.style.Theme_TeleFlip)
        RecentSearchQueryStore(context).clear()

        val chats = listOf(ChatModel(1L, "Alpha Chat", "Hello", "12:00", 0, ChatType.DIRECT, "AC"))
        val contacts = listOf(ChatModel(2L, "Beta Contact", "Hi", "12:01", 0, ChatType.DIRECT, "BC"))
        val messages = sampleMessageResults(1, startId = 10L)
        val tm = mock(TelegramManager::class.java)
        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            (invocation.getArgument(1) as (SearchOutcome<ChatModel>) -> Unit)(SearchOutcome.Success(chats))
            null
        }.`when`(tm).searchChats(anyString(), anyKotlin())
        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            (invocation.getArgument(1) as (SearchOutcome<ChatModel>) -> Unit)(SearchOutcome.Success(emptyList()))
            null
        }.`when`(tm).searchPublicChats(anyString(), anyKotlin())
        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            (invocation.getArgument(1) as (SearchOutcome<ChatModel>) -> Unit)(SearchOutcome.Success(contacts))
            null
        }.`when`(tm).searchContacts(anyString(), anyKotlin())
        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            (invocation.getArgument(6) as (SearchOutcome<MessageSearchResult>) -> Unit)(
                SearchOutcome.Success(messages, totalCount = 1, nextOffset = ""),
            )
            null
        }.`when`(tm).searchMessages(anyString(), anyString(), anyInt(), anyKotlin(), anyInt(), anyInt(), anyKotlin())

        val dialog = SearchDialog(context, tm, {}, { _, _ -> })
        dialog.show()

        val input = dialog.findViewById<LabeledInputView>(R.id.liv_search_input).editText
        val tabContacts = dialog.findViewById<View>(R.id.tab_search_contacts)
        val tabMessages = dialog.findViewById<View>(R.id.tab_search_messages)
        input.setText("alpha")
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(350))
        val rvResults = layoutSearchRecyclerView(dialog)

        // Move focus into a Chats result row
        triggerDpadDown(dialog, 1)
        assertNotNull("Focus should be inside Chats results", rvResults.findContainingItemView(dialog.currentFocus!!))

        // Press D-pad Right -> switches to Contacts tab and focuses Contacts tab
        dialog.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT, 0))
        dialog.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_RIGHT, 0))
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals(SearchDialog.SearchTab.CONTACTS, dialog.currentTab)
        assertTrue("Contacts tab should be focused after horizontal switch from result row", tabContacts.hasFocus())

        // Move focus into Contacts result row and press D-pad Right -> Messages tab focused
        layoutSearchRecyclerView(dialog)
        triggerDpadDown(dialog, 1)
        assertNotNull("Focus should be inside Contacts results", rvResults.findContainingItemView(dialog.currentFocus!!))
        dialog.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT, 0))
        dialog.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_RIGHT, 0))
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals(SearchDialog.SearchTab.MESSAGES, dialog.currentTab)
        assertTrue("Messages tab should be focused after horizontal switch from result row", tabMessages.hasFocus())

        // Move focus down through filter bar into Messages result row and press D-pad Left -> Contacts tab focused
        layoutSearchRecyclerView(dialog)
        triggerDpadDown(dialog, 2)
        assertNotNull("Focus should be inside Messages results", rvResults.findContainingItemView(dialog.currentFocus!!))
        dialog.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, 0))
        dialog.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_LEFT, 0))
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals(SearchDialog.SearchTab.CONTACTS, dialog.currentTab)
        assertTrue("Contacts tab should be focused after D-pad Left from Messages result row", tabContacts.hasFocus())

        dialog.dismiss()
    }

    @Test
    fun testRecentSearchQueryStoreRemoveQueryCaseInsensitiveAndClearsKeyWhenEmpty() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences(RecentSearchQueryStore.PREFS_NAME, Context.MODE_PRIVATE)
        val store = RecentSearchQueryStore(prefs)
        store.clear()
        store.recordQuery("alpha")
        store.recordQuery("Beta")
        store.recordQuery("gamma")

        assertFalse(store.removeQuery("missing"))
        assertTrue(store.removeQuery("beta"))
        assertEquals(listOf("gamma", "alpha"), store.getRecentQueries())

        assertTrue(store.removeQuery("GAMMA"))
        assertTrue(store.removeQuery("alpha"))
        assertEquals(emptyList<String>(), store.getRecentQueries())
        assertFalse(prefs.contains(RecentSearchQueryStore.KEY_RECENT_QUERIES))
    }

    @Test
    fun testTdlibRecentlyFoundChatsDispatchAndOfflineEmptyFallback() {
        // Offline (tdClient == null): getRecentlyFoundChats returns empty list even if chatMap has chats
        val offlineTm = createTelegramManager()
        var offlineResult: List<ChatModel>? = null
        offlineTm.getRecentlyFoundChats(limit = 10) { offlineResult = it }
        assertEquals(emptyList<ChatModel>(), offlineResult)

        // Online: verify SearchChats("", null, limit), RemoveRecentlyFoundChat, and ClearRecentlyFoundChats
        val context = ApplicationProvider.getApplicationContext<Context>()
        val mockClient = mock(org.drinkless.tdlib.Client::class.java)
        val captured = mutableListOf<Pair<org.drinkless.tdlib.TdApi.Function<*>, org.drinkless.tdlib.Client.ResultHandler>>()
        doAnswer { invocation ->
            val fn = invocation.getArgument<org.drinkless.tdlib.TdApi.Function<*>>(0)
            val handler = invocation.getArgument<org.drinkless.tdlib.Client.ResultHandler>(1)
            captured.add(fn to handler)
            null
        }.`when`(mockClient).send(anyKotlin(), anyKotlin())

        val tm = TelegramManager(context)
        tm.setTdClientForTesting(mockClient)
        tm.setChatsForTesting(
            listOf(
                ChatModel(711L, "Alice Found", "Hello", "12:00", 0, ChatType.DIRECT, "AF"),
                ChatModel(712L, "Bob Found", "Hi", "12:01", 0, ChatType.DIRECT, "BF"),
            ),
        )

        var foundChats: List<ChatModel>? = null
        tm.getRecentlyFoundChats(limit = 5) { foundChats = it }
        val searchSend = captured.first { it.first is org.drinkless.tdlib.TdApi.SearchChats }
        val searchReq = searchSend.first as org.drinkless.tdlib.TdApi.SearchChats
        assertEquals("", searchReq.query)
        assertEquals(5, searchReq.limit)
        searchSend.second.onResult(
            org.drinkless.tdlib.TdApi.Chats().apply {
                totalCount = 2
                chatIds = longArrayOf(711L, 712L)
            },
        )
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf(711L, 712L), foundChats?.map { it.id })

        var removedOk: Boolean? = null
        tm.removeRecentlyFoundChat(711L) { removedOk = it }
        val removeSend = captured.first { it.first is org.drinkless.tdlib.TdApi.RemoveRecentlyFoundChat }
        assertEquals(711L, (removeSend.first as org.drinkless.tdlib.TdApi.RemoveRecentlyFoundChat).chatId)
        removeSend.second.onResult(org.drinkless.tdlib.TdApi.Ok())
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals(true, removedOk)

        var clearedOk: Boolean? = null
        tm.clearRecentlyFoundChats { clearedOk = it }
        val clearSend = captured.first { it.first is org.drinkless.tdlib.TdApi.ClearRecentlyFoundChats }
        clearSend.second.onResult(org.drinkless.tdlib.TdApi.Ok())
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals(true, clearedOk)
    }

    @Test
    fun testClearAndClearAllHeaderButtonsClearRecentsAndRecoverFocus() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.setTheme(R.style.Theme_TeleFlip)
        val store = RecentSearchQueryStore(context)
        store.clear()
        store.recordQuery("alice")
        store.recordQuery("design")

        val recentChats =
            listOf(
                ChatModel(11L, "Alex Rivera", "Sent mockups", "12:00", 0, ChatType.DIRECT, "AR"),
                ChatModel(12L, "Family Group", "Dinner at 7", "12:05", 0, ChatType.GROUP, "FG"),
            )
        var clearChatsCalls = 0
        val tm = mock(TelegramManager::class.java)
        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            (invocation.getArgument(1) as (List<ChatModel>) -> Unit)(recentChats)
            null
        }.`when`(tm).getRecentlyFoundChats(anyInt(), anyKotlin())
        doAnswer {
            clearChatsCalls++
            null
        }.`when`(tm).clearRecentlyFoundChats(anyKotlin())

        val dialog = SearchDialog(context, tm, {}, { _, _ -> })
        dialog.show()

        val input = dialog.findViewById<LabeledInputView>(R.id.liv_search_input).editText
        val recentQueriesLayout = dialog.findViewById<View>(R.id.layout_search_recent_queries)
        val recentChatsHeader = dialog.findViewById<View>(R.id.tv_search_recent_chats_header)
        val btnClearQueries = dialog.findViewById<View>(R.id.btn_search_clear_recent_queries)
        val btnClearChats = dialog.findViewById<View>(R.id.btn_search_clear_recent_chats)
        val emptyLayout = dialog.findViewById<View>(R.id.layout_search_empty)
        val rvResults = dialog.findViewById<RecyclerView>(R.id.rv_search_results)

        assertEquals(View.VISIBLE, recentQueriesLayout.visibility)
        assertEquals(View.VISIBLE, recentChatsHeader.visibility)
        assertEquals(View.GONE, emptyLayout.visibility)

        // Click Clear on Recent Searches -> queries cleared, focus moves to Clear All, empty state still hidden
        btnClearQueries.performClick()
        assertEquals(View.GONE, recentQueriesLayout.visibility)
        assertEquals(emptyList<String>(), store.getRecentQueries())
        assertEquals(View.VISIBLE, recentChatsHeader.visibility)
        assertEquals(View.GONE, emptyLayout.visibility)
        assertTrue("Focus should move to Clear All button after clearing queries", btnClearChats.hasFocus())

        // Click Clear All on Recent Chats -> TDLib clear dispatched, empty state shown, focus returns to input
        btnClearChats.performClick()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, clearChatsCalls)
        assertEquals(View.GONE, recentChatsHeader.visibility)
        assertEquals(0, rvResults.adapter?.itemCount)
        assertEquals(View.VISIBLE, emptyLayout.visibility)
        assertTrue("Focus should return to search input when both recents sections are empty", input.hasFocus())

        dialog.dismiss()
        store.clear()
    }

    @Test
    fun testClearSoftkeyRemovesFocusedQueryChipAndFocusedRecentChatAndClearsAllWhenElsewhere() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.setTheme(R.style.Theme_TeleFlip)
        val store = RecentSearchQueryStore(context)
        store.clear()
        store.recordQuery("groceries")
        store.recordQuery("Alex")

        val recentChats =
            listOf(
                ChatModel(21L, "Alex Rivera", "Hello", "12:00", 0, ChatType.DIRECT, "AR"),
                ChatModel(22L, "Design Team", "Standup", "12:05", 0, ChatType.GROUP, "DT"),
            )
        val removedChatIds = mutableListOf<Long>()
        var clearAllChatsCalls = 0
        val tm = mock(TelegramManager::class.java)
        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            (invocation.getArgument(1) as (List<ChatModel>) -> Unit)(recentChats)
            null
        }.`when`(tm).getRecentlyFoundChats(anyInt(), anyKotlin())
        doAnswer { invocation ->
            removedChatIds.add(invocation.getArgument(0) as Long)
            null
        }.`when`(tm).removeRecentlyFoundChat(org.mockito.ArgumentMatchers.anyLong(), anyKotlin())
        doAnswer {
            clearAllChatsCalls++
            null
        }.`when`(tm).clearRecentlyFoundChats(anyKotlin())

        val dialog = SearchDialog(context, tm, {}, { _, _ -> })
        dialog.show()
        val rvResults = layoutSearchRecyclerView(dialog)

        val input = dialog.findViewById<LabeledInputView>(R.id.liv_search_input).editText
        val chipsRow = dialog.findViewById<LinearLayout>(R.id.layout_search_recent_query_chips)
        val btnClearChats = dialog.findViewById<View>(R.id.btn_search_clear_recent_chats)
        val emptyLayout = dialog.findViewById<View>(R.id.layout_search_empty)

        // Move focus down to first query chip ("Alex") and press left Clear softkey -> removes only "Alex"
        triggerDpadDown(dialog, 1)
        assertTrue(chipsRow.getChildAt(0).hasFocus())
        dialog.onKeyDown(KeyEvent.KEYCODE_MENU, KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MENU, 0))
        assertEquals(listOf("groceries"), store.getRecentQueries())
        assertEquals(1, chipsRow.childCount)
        assertTrue("Remaining query chip should take focus", chipsRow.getChildAt(0).hasFocus())

        // Navigate down to Clear All then down to first recent chat row and press Clear -> removes only chat 21
        triggerDpadDown(dialog, 1)
        assertTrue("Clear All button should be reachable via DPAD_DOWN from query chips", btnClearChats.hasFocus())
        triggerDpadDown(dialog, 1)
        assertNotNull("Focus should be inside recent chats RecyclerView", rvResults.findContainingItemView(dialog.currentFocus!!))
        dialog.onKeyDown(KeyEvent.KEYCODE_MENU, KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MENU, 0))
        val adapter = rvResults.adapter as com.teleflip.app.ui.ChatListAdapter
        awaitAdapterCount(adapter, 1)
        assertEquals(listOf(21L), removedChatIds)
        assertEquals(listOf(22L), adapter.currentList.map { it.id })

        // Return focus to search input and press Clear -> clears all remaining visible recents
        input.requestFocus()
        assertTrue(input.hasFocus())
        dialog.onKeyDown(KeyEvent.KEYCODE_MENU, KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MENU, 0))
        awaitAdapterCount(adapter, 0)
        assertEquals(emptyList<String>(), store.getRecentQueries())
        assertEquals(1, clearAllChatsCalls)
        assertEquals(View.VISIBLE, emptyLayout.visibility)
        assertTrue(input.hasFocus())

        dialog.dismiss()
        store.clear()
    }

    @Test
    fun testDpadReachesClearQueriesButtonAndAccessibilityActionsRemoveSingleItems() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.setTheme(R.style.Theme_TeleFlip)
        val store = RecentSearchQueryStore(context)
        store.clear()
        store.recordQuery("invoice")

        val recentChat = ChatModel(31L, "Saved Messages", "Notes", "12:00", 0, ChatType.DIRECT, "SM")
        val removedChatIds = mutableListOf<Long>()
        val tm = mock(TelegramManager::class.java)
        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            (invocation.getArgument(1) as (List<ChatModel>) -> Unit)(listOf(recentChat))
            null
        }.`when`(tm).getRecentlyFoundChats(anyInt(), anyKotlin())
        doAnswer { invocation ->
            removedChatIds.add(invocation.getArgument(0) as Long)
            null
        }.`when`(tm).removeRecentlyFoundChat(org.mockito.ArgumentMatchers.anyLong(), anyKotlin())

        val dialog = SearchDialog(context, tm, {}, { _, _ -> })
        dialog.show()
        val rvResults = layoutSearchRecyclerView(dialog)

        val chipsRow = dialog.findViewById<LinearLayout>(R.id.layout_search_recent_query_chips)
        val btnClearQueries = dialog.findViewById<View>(R.id.btn_search_clear_recent_queries)
        val input = dialog.findViewById<LabeledInputView>(R.id.liv_search_input).editText

        // DPAD_DOWN to chip, then DPAD_RIGHT reaches Clear button
        triggerDpadDown(dialog, 1)
        val chip = chipsRow.getChildAt(0)
        assertTrue(chip.hasFocus())
        dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT, 0))
        assertTrue("DPAD_RIGHT from last query chip should focus Clear button", btnClearQueries.hasFocus())

        // Long-press on query chip removes it
        assertTrue(chip.performLongClick())
        assertEquals(emptyList<String>(), store.getRecentQueries())
        assertEquals(View.GONE, dialog.findViewById<View>(R.id.layout_search_recent_queries).visibility)

        // Blank-state recent chat row exposes and executes R.id.action_search_remove_recent_chat
        val holder = rvResults.findViewHolderForAdapterPosition(0)
        assertNotNull(holder)
        val nodeInfo = androidx.core.view.accessibility.AccessibilityNodeInfoCompat.obtain()
        androidx.core.view.ViewCompat.onInitializeAccessibilityNodeInfo(holder!!.itemView, nodeInfo)
        assertTrue(
            "Recent chat row should expose remove-from-recent-chats accessibility action",
            nodeInfo.actionList.any { it.id == R.id.action_search_remove_recent_chat },
        )
        assertTrue(holder.itemView.performAccessibilityAction(R.id.action_search_remove_recent_chat, null))
        val adapter = rvResults.adapter as com.teleflip.app.ui.ChatListAdapter
        awaitAdapterCount(adapter, 0)
        assertEquals(listOf(31L), removedChatIds)
        assertEquals(View.VISIBLE, dialog.findViewById<View>(R.id.layout_search_empty).visibility)
        assertTrue("Focus should return to search input after last recent chat is removed", input.hasFocus())

        dialog.dismiss()
        store.clear()
    }
}

private fun awaitAdapterCount(
    adapter: com.teleflip.app.ui.ChatListAdapter,
    expected: Int,
) {
    val deadline = System.currentTimeMillis() + 1000L
    while (adapter.itemCount != expected && System.currentTimeMillis() < deadline) {
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        if (adapter.itemCount != expected) {
            Thread.sleep(10)
        }
    }
    Shadows.shadowOf(Looper.getMainLooper()).idle()
}
