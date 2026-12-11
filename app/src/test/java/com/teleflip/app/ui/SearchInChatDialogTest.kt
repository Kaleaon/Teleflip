package com.teleflip.app.ui

import android.app.Application
import android.view.KeyEvent
import android.view.View
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SearchInChatDialogTest {
    private lateinit var context: Application

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.setTheme(R.style.Theme_TeleFlip)
    }

    @Test
    fun testSoftkeyBarLabelsAndInitialState() {
        val dialog = SearchInChatDialog(context, chatTitle = "Alice") {}
        dialog.show()

        val title = dialog.findViewById<TextView>(R.id.tv_search_in_chat_title)
        val livInput = dialog.findViewById<LabeledInputView>(R.id.liv_search_in_chat_input)
        val softkeyBar = dialog.findViewById<View>(R.id.softkey_bar)
        val tvLeft = dialog.findViewById<TextView>(R.id.tv_softkey_left)
        val tvCenter = dialog.findViewById<TextView>(R.id.tv_softkey_center)
        val tvRight = dialog.findViewById<TextView>(R.id.tv_softkey_right)

        assertNotNull("Title should be present", title)
        assertEquals("🔍 Search in Alice", title.text.toString())
        assertNotNull("Softkey bar should be present", softkeyBar)
        assertEquals("Clear", tvLeft.text.toString())
        assertEquals("Search", tvCenter.text.toString())
        assertEquals("Cancel", tvRight.text.toString())
        assertTrue("Search input should have focus initially", livInput.editText.hasFocus())
        assertEquals(View.VISIBLE, livInput.modeView.visibility)
        assertEquals("[#] Abc", livInput.modeView.text.toString())
    }

    @Test
    fun testMultiTapKeypadInputAndModeToggle() {
        val dialog = SearchInChatDialog(context, chatTitle = "Project Chat", timeoutMs = 5000L) {}
        dialog.show()

        val livInput = dialog.findViewById<LabeledInputView>(R.id.liv_search_in_chat_input)
        val etSearch = livInput.editText
        val tvMode = livInput.modeView

        // First tap on 2 inserts 'A' (CAP_FIRST at start), second tap cycles to 'b'
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)))
        assertEquals("A", etSearch.text.toString())

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)))
        assertEquals("b", etSearch.text.toString())

        // Press # to switch mode from Abc -> abc and commit pending char
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_POUND)))
        assertEquals("[#] abc", tvMode.text.toString())

        // Next tap on 2 inserts 'a'
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)))
        assertEquals("ba", etSearch.text.toString())
    }

    @Test
    fun testDpadCenterCommitsPendingCharAndExecutesTrimmedSearch() {
        var submittedQuery: String? = null
        val dialog =
            SearchInChatDialog(context, chatTitle = "Family", timeoutMs = 5000L) { query ->
                submittedQuery = query
            }
        dialog.show()

        val livInput = dialog.findViewById<LabeledInputView>(R.id.liv_search_in_chat_input)
        livInput.editText.setText("  hello ")
        livInput.editText.setSelection(livInput.editText.text.length)

        // Add pending multi-tap character 'a' (key 2)
        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_2, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)))

        // Execute search with D-pad Center
        val handled = dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
        assertTrue("D-pad center should be handled", handled)
        assertEquals("hello a", submittedQuery)
        assertFalse("Dialog should dismiss after valid search", dialog.isShowing)
    }

    @Test
    fun testEmptyQueryShowsErrorAndKeepsDialogOpen() {
        var submittedQuery: String? = null
        val dialog =
            SearchInChatDialog(context, chatTitle = "General") { query ->
                submittedQuery = query
            }
        dialog.show()

        val livInput = dialog.findViewById<LabeledInputView>(R.id.liv_search_in_chat_input)
        livInput.editText.setText("   ")

        val handled = dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
        assertTrue(handled)
        assertNull("Empty query should not trigger onSearch", submittedQuery)
        assertTrue("Dialog should remain open on empty query", dialog.isShowing)
        assertEquals(View.VISIBLE, livInput.errorView.visibility)
        assertEquals("Enter a search keyword", livInput.errorView.text.toString())

        // Typing clears the error
        livInput.editText.setText("test")
        assertEquals(View.GONE, livInput.errorView.visibility)
    }

    @Test
    fun testLeftSoftkeyClearsInput() {
        val dialog = SearchInChatDialog(context, chatTitle = "Work") {}
        dialog.show()

        val livInput = dialog.findViewById<LabeledInputView>(R.id.liv_search_in_chat_input)
        livInput.editText.setText("invoice")

        val handled = dialog.onKeyDown(KeyEvent.KEYCODE_SOFT_LEFT, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT))
        assertTrue("Left softkey should be handled", handled)
        assertEquals("", livInput.editText.text.toString())
        assertTrue("Dialog should remain open after clearing", dialog.isShowing)
    }

    @Test
    fun testRightSoftkeyAndBackDismissDialogWithoutSearching() {
        var searchCount = 0
        val dialog = SearchInChatDialog(context, chatTitle = "Notes") { searchCount++ }
        dialog.show()
        assertTrue(dialog.isShowing)

        // Right softkey dismisses
        val rskHandled = dialog.onKeyDown(KeyEvent.KEYCODE_SOFT_RIGHT, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT))
        assertTrue(rskHandled)
        assertFalse("Dialog should dismiss on RSK", dialog.isShowing)
        assertEquals(0, searchCount)

        // Back key dismisses
        dialog.show()
        assertTrue(dialog.isShowing)
        val backHandled = dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK))
        assertTrue(backHandled)
        assertFalse("Dialog should dismiss on Back", dialog.isShowing)
        assertEquals(0, searchCount)
    }

    @Test
    fun testSoftkeyClicksTriggerActions() {
        var submittedQuery: String? = null
        val dialog = SearchInChatDialog(context, chatTitle = "Clicks") { submittedQuery = it }
        dialog.show()

        val livInput = dialog.findViewById<LabeledInputView>(R.id.liv_search_in_chat_input)
        val tvLeft = dialog.findViewById<TextView>(R.id.tv_softkey_left)
        val tvCenter = dialog.findViewById<TextView>(R.id.tv_softkey_center)

        livInput.editText.setText("draft")
        tvLeft.performClick()
        assertEquals("", livInput.editText.text.toString())

        livInput.editText.setText("  budget  ")
        tvCenter.performClick()
        assertEquals("budget", submittedQuery)
        assertFalse("Dialog should dismiss after center softkey click", dialog.isShowing)
    }
}
