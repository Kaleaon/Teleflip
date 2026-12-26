// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.search

import android.content.Context
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.widget.ProgressBar
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MessageSearchResult
import com.teleflip.app.model.SearchErrorReason
import com.teleflip.app.model.SearchFilterPolicy
import com.teleflip.app.model.SearchOutcome
import com.teleflip.app.telegram.TelegramManager
import com.teleflip.app.ui.LabeledInputView
import com.teleflip.app.ui.MessageSearchResultAdapter
import com.teleflip.app.ui.SearchDialog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.robolectric.Shadows
import java.time.Duration

@RunWith(AndroidJUnit4::class)
class SearchDialogErrorRetryTest {
    @Suppress("UNCHECKED_CAST")
    private fun <T> anyKotlin(): T {
        org.mockito.Mockito.any<T>()
        return null as T
    }

    private fun themedContext(): Context =
        ApplicationProvider.getApplicationContext<Context>().apply {
            setTheme(R.style.Theme_TeleFlip)
        }

    private fun layoutRecycler(dialog: SearchDialog): RecyclerView {
        val rv = dialog.findViewById<RecyclerView>(R.id.rv_search_results)
        rv.measure(
            View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY),
        )
        rv.layout(0, 0, 320, 480)
        return rv
    }

    private fun sampleMessages(
        count: Int,
        startId: Long = 1L,
    ): List<MessageSearchResult> =
        (0 until count).map { idx ->
            MessageSearchResult(
                messageId = startId + idx,
                chatId = 1L,
                chatTitle = "Team Chat",
                senderName = "Alice",
                text = "Dinner message #${startId + idx}",
                time = "12:0$idx",
            )
        }

    private fun dispatchKey(
        dialog: SearchDialog,
        keyCode: Int,
    ) {
        dialog.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, keyCode, 0))
        dialog.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_UP, keyCode, 0))
    }

    @Test
    fun messageSearchFailureShowsErrorCardWithFocusedRetryAndPreservesQueryAndFilters() {
        val context = themedContext()
        val tm = mock(TelegramManager::class.java)
        var attempts = 0
        val capturedFilters = mutableListOf<SearchFilterPolicy.AttachmentFilter>()

        doAnswer { invocation ->
            val query = invocation.getArgument(0) as String

            @Suppress("UNCHECKED_CAST")
            val cb = invocation.getArgument(6) as (SearchOutcome<MessageSearchResult>) -> Unit
            if (query != "dinner") {
                cb(SearchOutcome.Success(emptyList(), totalCount = 0, nextOffset = ""))
                return@doAnswer null
            }
            attempts++
            capturedFilters.add(invocation.getArgument(3) as SearchFilterPolicy.AttachmentFilter)
            if (attempts == 1) {
                cb(SearchOutcome.Failure(SearchErrorReason.NETWORK_UNAVAILABLE))
            } else {
                cb(SearchOutcome.Success(sampleMessages(1), totalCount = 1, nextOffset = ""))
            }
            null
        }.`when`(tm).searchMessages(anyString(), anyString(), anyInt(), anyKotlin(), anyInt(), anyInt(), anyKotlin())

        val dialog =
            SearchDialog(
                context = context,
                telegramManager = tm,
                onChatSelected = {},
                onMessageSelected = { _, _ -> },
                initialAttachmentFilter = SearchFilterPolicy.AttachmentFilter.FILES,
            )
        dialog.show()

        val input = dialog.findViewById<LabeledInputView>(R.id.liv_search_input).editText
        input.setText("dinner")
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(350))
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val errorLayout = dialog.findViewById<View>(R.id.layout_search_error)
        val emptyLayout = dialog.findViewById<View>(R.id.layout_search_empty)
        val progress = dialog.findViewById<ProgressBar>(R.id.progress_search)
        val errorTitle = dialog.findViewById<TextView>(R.id.tv_search_error_title)
        val retryBtn = dialog.findViewById<TextView>(R.id.btn_search_retry)

        assertEquals(View.GONE, progress.visibility)
        assertEquals(View.GONE, emptyLayout.visibility)
        assertEquals(View.VISIBLE, errorLayout.visibility)
        assertEquals(SearchErrorReason.NETWORK_UNAVAILABLE.title, errorTitle.text.toString())
        assertTrue("Retry button should be focused on error", retryBtn.hasFocus())

        // Press Center OK to retry without clearing query or active attachment filter
        dispatchKey(dialog, KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(2, attempts)
        assertEquals("dinner", input.text.toString())
        assertEquals(SearchFilterPolicy.AttachmentFilter.FILES, dialog.currentAttachmentFilter)
        assertEquals(listOf(SearchFilterPolicy.AttachmentFilter.FILES, SearchFilterPolicy.AttachmentFilter.FILES), capturedFilters)
        assertEquals(View.GONE, errorLayout.visibility)
        assertEquals(1, dialog.findViewById<RecyclerView>(R.id.rv_search_results).adapter?.itemCount)

        dialog.dismiss()
    }

    @Test
    fun partialLocalContactsAndPublicChatsFailureShowFocusableWarningBannerAndRetry() {
        val context = themedContext()
        val tm = mock(TelegramManager::class.java)
        val localChat = ChatModel(10L, "Alpha Local", "Hi", "12:00", 0, ChatType.GROUP, "AL")
        val localContact = ChatModel(20L, "Bob Local", "Hey", "12:01", 0, ChatType.DIRECT, "BL")
        var chatAttempts = 0

        doAnswer { invocation ->
            chatAttempts++
            @Suppress("UNCHECKED_CAST")
            val cb = invocation.getArgument(1) as (SearchOutcome<ChatModel>) -> Unit
            cb(SearchOutcome.Success(listOf(localChat)))
            null
        }.`when`(tm).searchChats(anyString(), anyKotlin())

        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            val cb = invocation.getArgument(1) as (SearchOutcome<ChatModel>) -> Unit
            if (chatAttempts == 1) {
                cb(SearchOutcome.Failure(SearchErrorReason.TIMEOUT))
            } else {
                cb(SearchOutcome.Success(emptyList()))
            }
            null
        }.`when`(tm).searchPublicChats(anyString(), anyKotlin())

        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            val cb = invocation.getArgument(1) as (SearchOutcome<ChatModel>) -> Unit
            cb(SearchOutcome.Partial(listOf(localContact), SearchErrorReason.NETWORK_UNAVAILABLE))
            null
        }.`when`(tm).searchContacts(anyString(), anyKotlin())

        val dialog = SearchDialog(context, tm, {}, { _, _ -> })
        dialog.show()

        val input = dialog.findViewById<LabeledInputView>(R.id.liv_search_input).editText
        val banner = dialog.findViewById<TextView>(R.id.banner_search_partial_error)
        val rv = layoutRecycler(dialog)

        // Chats tab: searchChats succeeds, searchPublicChats fails -> keep user chats + show banner
        input.setText("Alpha")
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(350))
        assertEquals(View.VISIBLE, banner.visibility)
        assertEquals(1, rv.adapter?.itemCount)
        assertEquals(View.GONE, dialog.findViewById<View>(R.id.layout_search_error).visibility)

        // D-pad Down from input -> tab bar -> partial warning banner; OK retries and clears banner on success
        dispatchKey(dialog, KeyEvent.KEYCODE_DPAD_DOWN)
        dispatchKey(dialog, KeyEvent.KEYCODE_DPAD_DOWN)
        assertTrue("D-pad Down should reach warning banner", banner.hasFocus())
        dispatchKey(dialog, KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(2, chatAttempts)
        assertEquals(View.GONE, banner.visibility)

        // Contacts tab: Partial outcome shows local contact + warning banner
        dialog.selectTab(SearchDialog.SearchTab.CONTACTS)
        assertEquals(View.VISIBLE, banner.visibility)
        assertEquals(1, rv.adapter?.itemCount)

        dialog.dismiss()
    }

    @Test
    fun paginationFailurePreservesOffsetCursorAndRetriesFromFocusableFooter() {
        val context = themedContext()
        val tm = mock(TelegramManager::class.java)
        val requestedOffsets = mutableListOf<String>()
        var page2Attempts = 0

        doAnswer { invocation ->
            val offset = invocation.getArgument(1) as String
            requestedOffsets.add(offset)
            @Suppress("UNCHECKED_CAST")
            val cb = invocation.getArgument(6) as (SearchOutcome<MessageSearchResult>) -> Unit
            when (offset) {
                "" -> cb(SearchOutcome.Success(sampleMessages(4, startId = 1L), totalCount = 8, nextOffset = "cursor_page_2"))
                "cursor_page_2" -> {
                    page2Attempts++
                    if (page2Attempts == 1) {
                        cb(SearchOutcome.Failure(SearchErrorReason.NETWORK_UNAVAILABLE))
                    } else {
                        cb(SearchOutcome.Success(sampleMessages(2, startId = 5L), totalCount = 8, nextOffset = ""))
                    }
                }
            }
            null
        }.`when`(tm).searchMessages(anyString(), anyString(), anyInt(), anyKotlin(), anyInt(), anyInt(), anyKotlin())

        val dialog = SearchDialog(context, tm, {}, { _, _ -> })
        dialog.show()
        dialog.selectTab(SearchDialog.SearchTab.MESSAGES)

        val input = dialog.findViewById<LabeledInputView>(R.id.liv_search_input).editText
        val rv = layoutRecycler(dialog)
        input.setText("dinner")
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(350))
        rv.layout(0, 0, 320, 480)

        val adapter = rv.adapter as MessageSearchResultAdapter
        assertEquals(4, adapter.itemCount)

        // Trigger pagination -> page 2 fails -> retry footer appears and existing items remain
        dialog.loadMoreMessageResults()
        rv.layout(0, 0, 320, 480)

        assertEquals(1, page2Attempts)
        assertFalse(adapter.isLoadingMore)
        assertNotNull(adapter.retryFooterMessage)
        assertEquals(5, adapter.itemCount)
        assertEquals(MessageSearchResultAdapter.VIEW_TYPE_RETRY, adapter.getItemViewType(4))

        // Focus retry footer via D-pad Down through items and press OK to retry from preserved cursor
        dialog.selectTab(SearchDialog.SearchTab.MESSAGES)
        // Re-trigger error cleanly on a fresh state to verify D-pad traversal into footer
        input.setText("lunch")
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(350))
        rv.layout(0, 0, 320, 480)

        page2Attempts = 0
        requestedOffsets.clear()
        dialog.loadMoreMessageResults()
        rv.layout(0, 0, 320, 480)

        assertEquals(listOf("cursor_page_2"), requestedOffsets)
        assertEquals(MessageSearchResultAdapter.VIEW_TYPE_RETRY, adapter.getItemViewType(4))

        // Navigate: input -> tab bar -> filter bar -> item 0 -> 1 -> 2 -> 3 -> retry footer (index 4)
        repeat(7) { dispatchKey(dialog, KeyEvent.KEYCODE_DPAD_DOWN) }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val focused = dialog.currentFocus
        assertNotNull(focused)
        val containing = rv.findContainingItemView(focused!!)
        assertNotNull(containing)
        assertEquals(4, rv.getChildAdapterPosition(containing!!))

        // Press OK on retry footer -> retries with preserved "cursor_page_2" and appends page 2
        dispatchKey(dialog, KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(listOf("cursor_page_2", "cursor_page_2"), requestedOffsets)
        assertEquals(6, adapter.resultCount)
        assertEquals(6, adapter.itemCount)
        assertEquals(null, adapter.retryFooterMessage)

        dialog.dismiss()
    }

    @Test
    fun inChatPaginationFailurePreservesFromMessageIdCursorAndRetries() {
        val context = themedContext()
        val tm = mock(TelegramManager::class.java)
        val scopedChat = ChatModel(77L, "Dev Group", "Hi", "12:00", 0, ChatType.GROUP, "DG")
        val requestedCursors = mutableListOf<Long>()
        var page2Attempts = 0

        doAnswer { invocation ->
            val params = invocation.getArgument(0) as TelegramManager.ChatMessageSearchParams
            requestedCursors.add(params.fromMessageId)
            @Suppress("UNCHECKED_CAST")
            val cb = invocation.getArgument(1) as (SearchOutcome<MessageSearchResult>) -> Unit
            if (params.fromMessageId == 0L) {
                cb(SearchOutcome.Success(sampleMessages(3, startId = 100L), totalCount = 6, nextFromMessageId = 555L))
            } else {
                page2Attempts++
                if (page2Attempts == 1) {
                    cb(SearchOutcome.Failure(SearchErrorReason.TIMEOUT))
                } else {
                    cb(SearchOutcome.Success(sampleMessages(2, startId = 200L), totalCount = 6, nextFromMessageId = 0L))
                }
            }
            null
        }.`when`(tm).searchChatMessagesFiltered(anyKotlin(), anyKotlin())

        val dialog = SearchDialog(context, tm, {}, { _, _ -> }, scopedChat = scopedChat)
        dialog.show()

        val input = dialog.findViewById<LabeledInputView>(R.id.liv_search_input).editText
        val rv = layoutRecycler(dialog)
        input.setText("release")
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(350))

        val adapter = rv.adapter as MessageSearchResultAdapter
        assertEquals(3, adapter.resultCount)

        dialog.loadMoreMessageResults()
        assertEquals(MessageSearchResultAdapter.VIEW_TYPE_RETRY, adapter.getItemViewType(3))
        assertEquals(listOf(0L, 555L), requestedCursors)

        dialog.retryLoadMoreMessageResults()
        assertEquals(listOf(0L, 555L, 555L), requestedCursors)
        assertEquals(5, adapter.resultCount)
        assertEquals(null, adapter.retryFooterMessage)

        dialog.dismiss()
    }

    @Test
    fun btnSearchRetryPreservesFocusAcrossLoadingSuccessEmptyAndRepeatedFailure() {
        val context = themedContext()
        val tm = mock(TelegramManager::class.java)
        var pendingCallback: ((SearchOutcome<MessageSearchResult>) -> Unit)? = null

        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            pendingCallback = invocation.getArgument(6) as (SearchOutcome<MessageSearchResult>) -> Unit
            null
        }.`when`(tm).searchMessages(anyString(), anyString(), anyInt(), anyKotlin(), anyInt(), anyInt(), anyKotlin())

        val dialog = SearchDialog(context, tm, {}, { _, _ -> })
        dialog.show()
        dialog.selectTab(SearchDialog.SearchTab.MESSAGES)

        val input = dialog.findViewById<LabeledInputView>(R.id.liv_search_input).editText
        val retryBtn = dialog.findViewById<TextView>(R.id.btn_search_retry)
        val rv = layoutRecycler(dialog)

        input.setText("dinner")
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(350))
        pendingCallback?.invoke(SearchOutcome.Failure(SearchErrorReason.NETWORK_UNAVAILABLE))
        assertTrue("Initial failure should focus retry button", retryBtn.hasFocus())

        // Retry -> focus moves to input while loading -> repeated failure refocuses retry button
        dispatchKey(dialog, KeyEvent.KEYCODE_DPAD_CENTER)
        assertTrue("Input should hold focus while inline retry is loading", input.hasFocus())
        pendingCallback?.invoke(SearchOutcome.Failure(SearchErrorReason.TIMEOUT))
        assertTrue("Repeated failure should refocus retry button", retryBtn.hasFocus())

        // Retry -> focus moves to input while loading -> empty success keeps focus on input
        dispatchKey(dialog, KeyEvent.KEYCODE_DPAD_CENTER)
        assertTrue("Input should hold focus while retrying", input.hasFocus())
        pendingCallback?.invoke(SearchOutcome.Success(emptyList(), totalCount = 0, nextOffset = ""))
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertTrue("Empty retry result should keep focus on search input", input.hasFocus())

        // Fail again and retry with non-empty results -> focus moves to first result row
        input.setText("lunch")
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(350))
        pendingCallback?.invoke(SearchOutcome.Failure(SearchErrorReason.NETWORK_UNAVAILABLE))
        assertTrue(retryBtn.hasFocus())

        dispatchKey(dialog, KeyEvent.KEYCODE_DPAD_CENTER)
        assertTrue(input.hasFocus())
        pendingCallback?.invoke(SearchOutcome.Success(sampleMessages(2), totalCount = 2, nextOffset = ""))
        rv.layout(0, 0, 320, 480)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val focused = dialog.currentFocus
        assertNotNull("Focus should remain set after successful inline retry", focused)
        val containing = rv.findContainingItemView(focused!!)
        assertNotNull("Focus should move to results after successful inline retry", containing)
        assertEquals(0, rv.getChildAdapterPosition(containing!!))

        dialog.dismiss()
    }

    @Test
    fun partialErrorBannerRetryPreservesFocusAcrossSuccessPartialAndTotalFailure() {
        val context = themedContext()
        val tm = mock(TelegramManager::class.java)
        val localContact = ChatModel(20L, "Bob Local", "Hey", "12:01", 0, ChatType.DIRECT, "BL")
        var pendingContactsCallback: ((SearchOutcome<ChatModel>) -> Unit)? = null

        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            pendingContactsCallback = invocation.getArgument(1) as (SearchOutcome<ChatModel>) -> Unit
            null
        }.`when`(tm).searchContacts(anyString(), anyKotlin())

        val dialog = SearchDialog(context, tm, {}, { _, _ -> })
        dialog.show()
        dialog.selectTab(SearchDialog.SearchTab.CONTACTS)

        val input = dialog.findViewById<LabeledInputView>(R.id.liv_search_input).editText
        val banner = dialog.findViewById<TextView>(R.id.banner_search_partial_error)
        val retryBtn = dialog.findViewById<TextView>(R.id.btn_search_retry)
        val rv = layoutRecycler(dialog)

        input.setText("Bob")
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(350))
        pendingContactsCallback?.invoke(SearchOutcome.Partial(listOf(localContact), SearchErrorReason.NETWORK_UNAVAILABLE))
        rv.layout(0, 0, 320, 480)
        assertEquals(View.VISIBLE, banner.visibility)

        // Focus partial error banner (input -> tab bar -> banner) and retry
        dispatchKey(dialog, KeyEvent.KEYCODE_DPAD_DOWN)
        dispatchKey(dialog, KeyEvent.KEYCODE_DPAD_DOWN)
        assertTrue("Banner should be focused", banner.hasFocus())
        dispatchKey(dialog, KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(View.GONE, banner.visibility)
        assertTrue("Input should hold focus while partial banner retry is loading", input.hasFocus())

        pendingContactsCallback?.invoke(SearchOutcome.Partial(listOf(localContact), SearchErrorReason.TIMEOUT))
        rv.layout(0, 0, 320, 480)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals(View.VISIBLE, banner.visibility)
        val partialFocused = rv.findContainingItemView(dialog.currentFocus!!)
        assertNotNull("Repeated partial retry with items should focus first result", partialFocused)
        assertEquals(0, rv.getChildAdapterPosition(partialFocused!!))

        // Navigate back up to banner and retry -> full success focuses first result
        dispatchKey(dialog, KeyEvent.KEYCODE_DPAD_UP)
        assertTrue(banner.hasFocus())
        dispatchKey(dialog, KeyEvent.KEYCODE_DPAD_CENTER)
        assertTrue(input.hasFocus())
        pendingContactsCallback?.invoke(SearchOutcome.Success(listOf(localContact)))
        rv.layout(0, 0, 320, 480)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals(View.GONE, banner.visibility)
        val successFocused = rv.findContainingItemView(dialog.currentFocus!!)
        assertNotNull("Successful banner retry should focus first result", successFocused)
        assertEquals(0, rv.getChildAdapterPosition(successFocused!!))

        // Trigger partial again -> retry fails completely -> retry button takes focus
        input.setText("Bobby")
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(350))
        pendingContactsCallback?.invoke(SearchOutcome.Partial(listOf(localContact), SearchErrorReason.NETWORK_UNAVAILABLE))
        banner.requestFocus()
        assertTrue(banner.hasFocus())
        dispatchKey(dialog, KeyEvent.KEYCODE_DPAD_CENTER)
        assertTrue(input.hasFocus())
        pendingContactsCallback?.invoke(SearchOutcome.Failure(SearchErrorReason.TIMEOUT))
        assertTrue("Total failure after banner retry should focus retry button", retryBtn.hasFocus())

        dialog.dismiss()
    }

    @Test
    fun paginationRetryFooterPreservesFocusAcrossSuccessFailureZeroItemsAndNavigation() {
        val context = themedContext()
        val tm = mock(TelegramManager::class.java)
        var pendingPageCallback: ((SearchOutcome<MessageSearchResult>) -> Unit)? = null

        doAnswer { invocation ->
            val offset = invocation.getArgument(1) as String

            @Suppress("UNCHECKED_CAST")
            val cb = invocation.getArgument(6) as (SearchOutcome<MessageSearchResult>) -> Unit
            if (offset.isEmpty()) {
                cb(SearchOutcome.Success(sampleMessages(4, startId = 1L), totalCount = 10, nextOffset = "cursor_2"))
            } else {
                pendingPageCallback = cb
            }
            null
        }.`when`(tm).searchMessages(anyString(), anyString(), anyInt(), anyKotlin(), anyInt(), anyInt(), anyKotlin())

        val dialog = SearchDialog(context, tm, {}, { _, _ -> })
        dialog.show()
        dialog.selectTab(SearchDialog.SearchTab.MESSAGES)

        val input = dialog.findViewById<LabeledInputView>(R.id.liv_search_input).editText
        val rv = layoutRecycler(dialog)
        input.setText("dinner")
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(350))
        rv.layout(0, 0, 320, 480)

        // Trigger page 2 failure so retry footer appears at position 4
        dialog.loadMoreMessageResults()
        pendingPageCallback?.invoke(SearchOutcome.Failure(SearchErrorReason.NETWORK_UNAVAILABLE))
        rv.layout(0, 0, 320, 480)

        // Navigate down to retry footer (index 4): input -> tab bar -> filter -> 0 -> 1 -> 2 -> 3 -> 4
        repeat(7) { dispatchKey(dialog, KeyEvent.KEYCODE_DPAD_DOWN) }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals(4, rv.getChildAdapterPosition(rv.findContainingItemView(dialog.currentFocus!!)!!))

        // Press OK on retry footer -> focus moves temporarily to previousCount - 1 (index 3) while loading
        dispatchKey(dialog, KeyEvent.KEYCODE_DPAD_CENTER)
        rv.layout(0, 0, 320, 480)
        assertEquals(3, rv.getChildAdapterPosition(rv.findContainingItemView(dialog.currentFocus!!)!!))

        // Repeated pagination failure -> focus returns to re-inserted retry footer (index 4)
        pendingPageCallback?.invoke(SearchOutcome.Failure(SearchErrorReason.TIMEOUT))
        rv.layout(0, 0, 320, 480)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals(4, rv.getChildAdapterPosition(rv.findContainingItemView(dialog.currentFocus!!)!!))

        // Retry again with zero-item response -> focus stays on previousCount - 1 (index 3)
        dispatchKey(dialog, KeyEvent.KEYCODE_DPAD_CENTER)
        rv.layout(0, 0, 320, 480)
        assertEquals(3, rv.getChildAdapterPosition(rv.findContainingItemView(dialog.currentFocus!!)!!))
        pendingPageCallback?.invoke(SearchOutcome.Success(emptyList(), totalCount = 10, nextOffset = "cursor_2"))
        rv.layout(0, 0, 320, 480)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals(3, rv.getChildAdapterPosition(rv.findContainingItemView(dialog.currentFocus!!)!!))

        // Trigger failure again, retry with appended items -> focus moves to first appended item (index 4)
        dialog.loadMoreMessageResults()
        pendingPageCallback?.invoke(SearchOutcome.Failure(SearchErrorReason.NETWORK_UNAVAILABLE))
        rv.layout(0, 0, 320, 480)
        dispatchKey(dialog, KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals(4, rv.getChildAdapterPosition(rv.findContainingItemView(dialog.currentFocus!!)!!))

        dispatchKey(dialog, KeyEvent.KEYCODE_DPAD_CENTER)
        rv.layout(0, 0, 320, 480)
        assertEquals(3, rv.getChildAdapterPosition(rv.findContainingItemView(dialog.currentFocus!!)!!))
        pendingPageCallback?.invoke(SearchOutcome.Success(sampleMessages(2, startId = 5L), totalCount = 10, nextOffset = "cursor_3"))
        rv.layout(0, 0, 320, 480)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals(4, rv.getChildAdapterPosition(rv.findContainingItemView(dialog.currentFocus!!)!!))

        // Guard: if user navigates to search input while pagination retry is loading, completion must not steal focus
        dialog.loadMoreMessageResults()
        pendingPageCallback?.invoke(SearchOutcome.Failure(SearchErrorReason.NETWORK_UNAVAILABLE))
        rv.layout(0, 0, 320, 480)
        repeat(2) { dispatchKey(dialog, KeyEvent.KEYCODE_DPAD_DOWN) }
        assertEquals(6, rv.getChildAdapterPosition(rv.findContainingItemView(dialog.currentFocus!!)!!))

        dispatchKey(dialog, KeyEvent.KEYCODE_DPAD_CENTER)
        input.requestFocus()
        assertTrue(input.hasFocus())
        pendingPageCallback?.invoke(SearchOutcome.Success(sampleMessages(2, startId = 7L), totalCount = 10, nextOffset = ""))
        rv.layout(0, 0, 320, 480)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertTrue("Pagination completion must not steal focus from search input", input.hasFocus())

        dialog.dismiss()
    }
}
