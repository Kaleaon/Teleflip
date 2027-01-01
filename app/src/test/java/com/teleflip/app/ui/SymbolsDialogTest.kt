package com.teleflip.app.ui

import android.app.Application
import android.view.KeyEvent
import android.view.View
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.input.KeypadShortcutPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.shadows.ShadowLooper

@RunWith(AndroidJUnit4::class)
class SymbolsDialogTest {
    private lateinit var context: Application

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.setTheme(R.style.Theme_TeleFlip)
        KeypadShortcutPolicy.setEnabled(context, true)
    }

    @After
    fun tearDown() {
        KeypadShortcutPolicy.setEnabled(context, true)
    }

    private fun layoutGrid(dialog: SymbolsDialog): RecyclerView {
        val rv = dialog.findViewById<RecyclerView>(R.id.rv_symbols_grid)
        rv.measure(
            View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.AT_MOST),
        )
        rv.layout(0, 0, rv.measuredWidth, rv.measuredHeight)
        ShadowLooper.idleMainLooper()
        return rv
    }

    @Test
    fun testSymbolsDialog_initialState() {
        val dialog = SymbolsDialog(context) { }
        dialog.show()
        ShadowLooper.idleMainLooper()

        assertTrue(dialog.isShowing)
        assertEquals(0, dialog.currentPage)
        assertEquals(5, dialog.totalPages)
        assertEquals(5, dialog.pageCount)

        val tvHeader = dialog.findViewById<TextView>(R.id.tv_symbols_header)
        assertNotNull(tvHeader)
        assertEquals("Page 1/5 (1-9)", tvHeader.text.toString())

        val rvGrid = dialog.findViewById<RecyclerView>(R.id.rv_symbols_grid)
        assertNotNull(rvGrid)
        assertEquals(9, rvGrid.adapter?.itemCount)

        val tvLeft = dialog.findViewById<TextView>(R.id.tv_softkey_left)
        val tvCenter = dialog.findViewById<TextView>(R.id.tv_softkey_center)
        val tvRight = dialog.findViewById<TextView>(R.id.tv_softkey_right)

        assertEquals("Page", tvLeft.text.toString())
        assertEquals("Select", tvCenter.text.toString())
        assertEquals("Back", tvRight.text.toString())
    }

    @Test
    fun testSymbolsDialog_numericKeySelectionPage1() {
        var selectedSymbol: String? = null
        val dialog =
            SymbolsDialog(context) { symbol ->
                selectedSymbol = symbol
            }
        dialog.show()
        ShadowLooper.idleMainLooper()

        // Key 1 corresponds to index 0 on Page 1: "?"
        val event1 = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1)
        val handled1 = dialog.onKeyDown(KeyEvent.KEYCODE_1, event1)

        assertTrue(handled1)
        assertFalse(dialog.isShowing)
        assertEquals("?", selectedSymbol)
    }

    @Test
    fun testSymbolsDialog_numericKeySelection9Page1() {
        var selectedSymbol: String? = null
        val dialog =
            SymbolsDialog(context) { symbol ->
                selectedSymbol = symbol
            }
        dialog.show()
        ShadowLooper.idleMainLooper()

        // Key 9 corresponds to index 8 on Page 1: "("
        val event9 = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_9)
        val handled9 = dialog.onKeyDown(KeyEvent.KEYCODE_9, event9)

        assertTrue(handled9)
        assertFalse(dialog.isShowing)
        assertEquals("(", selectedSymbol)
    }

    @Test
    fun testSymbolsDialog_numericKeySelectionPage2() {
        var selectedSymbol: String? = null
        val dialog =
            SymbolsDialog(context) { symbol ->
                selectedSymbol = symbol
            }
        dialog.show()
        ShadowLooper.idleMainLooper()

        // Advance to Page 2 via POUND key
        val poundEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_POUND)
        dialog.dispatchKeyEvent(poundEvent)
        assertEquals(1, dialog.currentPage)

        // Key 2 on Page 2 corresponds to index 1 on Page 2: "-"
        val num2Event = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)
        val handled = dialog.dispatchKeyEvent(num2Event)

        assertTrue(handled)
        assertEquals("-", selectedSymbol)
        assertFalse(dialog.isShowing)
    }

    @Test
    fun testSymbolsDialog_poundAndStarPageNavigation() {
        val dialog = SymbolsDialog(context) { }
        dialog.show()
        ShadowLooper.idleMainLooper()

        val tvHeader = dialog.findViewById<TextView>(R.id.tv_symbols_header)
        val rvGrid = dialog.findViewById<RecyclerView>(R.id.rv_symbols_grid)

        assertEquals("Page 1/5 (1-9)", tvHeader.text.toString())

        // Press '#' to cycle to Page 2
        val poundEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_POUND)
        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_POUND, poundEvent))
        assertEquals("Page 2/5 (1-9)", tvHeader.text.toString())
        assertEquals(9, rvGrid.adapter?.itemCount)

        // Press '#' to cycle to Page 3
        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_POUND, poundEvent))
        assertEquals("Page 3/5 (1-9)", tvHeader.text.toString())
        assertEquals(9, rvGrid.adapter?.itemCount)

        // Press '#' to cycle to Page 4
        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_POUND, poundEvent))
        assertEquals("Page 4/5 (1-9)", tvHeader.text.toString())
        assertEquals(9, rvGrid.adapter?.itemCount)

        // Press '#' to cycle to Page 5 (4 items)
        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_POUND, poundEvent))
        assertEquals("Page 5/5 (1-4)", tvHeader.text.toString())
        assertEquals(4, rvGrid.adapter?.itemCount)

        // Press '#' to wrap around to Page 1
        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_POUND, poundEvent))
        assertEquals("Page 1/5 (1-9)", tvHeader.text.toString())
        assertEquals(9, rvGrid.adapter?.itemCount)

        // Press '*' to cycle back wrapping to Page 5
        val starEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)
        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_STAR, starEvent))
        assertEquals("Page 5/5 (1-4)", tvHeader.text.toString())
        assertEquals(4, rvGrid.adapter?.itemCount)

        // Press '*' to cycle back to Page 4
        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_STAR, starEvent))
        assertEquals("Page 4/5 (1-9)", tvHeader.text.toString())
    }

    @Test
    fun testSymbolsDialog_page5PartialPageKeyFiltering() {
        var selectedSymbol: String? = null
        val dialog =
            SymbolsDialog(context) { symbol ->
                selectedSymbol = symbol
            }
        dialog.show()
        ShadowLooper.idleMainLooper()

        // Navigate to Page 5
        val poundEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_POUND)
        repeat(4) {
            dialog.onKeyDown(KeyEvent.KEYCODE_POUND, poundEvent)
        }

        val tvHeader = dialog.findViewById<TextView>(R.id.tv_symbols_header)
        assertEquals("Page 5/5 (1-4)", tvHeader.text.toString())
        assertEquals(listOf("🔥", "🎉", "👏", "🙏"), dialog.visibleSymbols)

        // Keys 5..9 are invalid on Page 5 (only 4 items)
        for (keyCode in KeyEvent.KEYCODE_5..KeyEvent.KEYCODE_9) {
            val event = KeyEvent(KeyEvent.ACTION_DOWN, keyCode)
            val handled = dialog.onKeyDown(keyCode, event)
            assertTrue(handled) // Handled/consumed safely
            assertTrue(dialog.isShowing) // Dialog remains open
            assertNull(selectedSymbol)
        }

        // Key 1 is valid on Page 5 (index 0 on page 5 is "🔥")
        val event1 = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1)
        val handled1 = dialog.onKeyDown(KeyEvent.KEYCODE_1, event1)

        assertTrue(handled1)
        assertFalse(dialog.isShowing)
        assertEquals("🔥", selectedSymbol)
    }

    @Test
    fun testSymbolsDialog_selectAllEightNewAsciiSymbols() {
        val cases =
            listOf(
                Triple(2, KeyEvent.KEYCODE_7, "["),
                Triple(2, KeyEvent.KEYCODE_8, "]"),
                Triple(2, KeyEvent.KEYCODE_9, "{"),
                Triple(3, KeyEvent.KEYCODE_1, "}"),
                Triple(3, KeyEvent.KEYCODE_2, "\\"),
                Triple(3, KeyEvent.KEYCODE_3, "|"),
                Triple(3, KeyEvent.KEYCODE_4, "^"),
                Triple(3, KeyEvent.KEYCODE_5, "`"),
            )

        for ((pageAdvances, keyCode, expectedSymbol) in cases) {
            var selectedSymbol: String? = null
            val dialog = SymbolsDialog(context) { selectedSymbol = it }
            dialog.show()
            ShadowLooper.idleMainLooper()

            val poundEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_POUND)
            repeat(pageAdvances) {
                dialog.onKeyDown(KeyEvent.KEYCODE_POUND, poundEvent)
            }

            val handled = dialog.onKeyDown(keyCode, KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            assertTrue(handled)
            assertFalse(dialog.isShowing)
            assertEquals(expectedSymbol, selectedSymbol)
        }
    }

    @Test
    fun testSymbolsDialog_softkeyPageAndBackActions() {
        val dialog = SymbolsDialog(context) { }
        dialog.show()
        ShadowLooper.idleMainLooper()

        val tvLeft = dialog.findViewById<TextView>(R.id.tv_softkey_left)
        val tvRight = dialog.findViewById<TextView>(R.id.tv_softkey_right)
        val tvHeader = dialog.findViewById<TextView>(R.id.tv_symbols_header)

        // Click LSK ("Page")
        tvLeft.performClick()
        assertEquals("Page 2/5 (1-9)", tvHeader.text.toString())

        // Click RSK ("Back")
        tvRight.performClick()
        assertFalse(dialog.isShowing)
    }

    @Test
    fun testSymbolsDialog_softkeySelectAction() {
        var selectedSymbol: String? = null
        val dialog =
            SymbolsDialog(context) { symbol ->
                selectedSymbol = symbol
            }
        dialog.show()
        ShadowLooper.idleMainLooper()

        val tvCenter = dialog.findViewById<TextView>(R.id.tv_softkey_center)
        tvCenter.performClick()

        assertFalse(dialog.isShowing)
        assertEquals("?", selectedSymbol)
    }

    @Test
    fun testSymbolsDialog_softkeyLeftKeyNavigation() {
        val dialog = SymbolsDialog(context) {}
        dialog.show()
        ShadowLooper.idleMainLooper()

        assertEquals(0, dialog.currentPage)

        // Left Soft Key -> Next page (Page 2)
        val lskEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT)
        val handled = dialog.dispatchKeyEvent(lskEvent)

        assertTrue(handled)
        assertEquals(1, dialog.currentPage)
    }

    @Test
    fun testSymbolsDialog_dismissOnRightSoftKeyAndBack() {
        var selectedSymbol: String? = null
        val dialog = SymbolsDialog(context) { selectedSymbol = it }
        dialog.show()
        ShadowLooper.idleMainLooper()

        val rskEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT)
        val handled = dialog.dispatchKeyEvent(rskEvent)

        assertTrue(handled)
        assertFalse(dialog.isShowing)
        assertNull(selectedSymbol)
    }

    @Test
    fun testSymbolsDialog_cellBadgesAndContentDescriptions() {
        val dialog = SymbolsDialog(context) {}
        dialog.show()
        ShadowLooper.idleMainLooper()

        val rv = dialog.findViewById<RecyclerView>(R.id.rv_symbols_grid)
        assertNotNull(rv)
        assertEquals(9, rv.adapter?.itemCount)

        val holder = rv.adapter?.createViewHolder(rv, 0) as SymbolsDialog.SymbolAdapter.SymbolViewHolder
        rv.adapter?.bindViewHolder(holder, 0)

        assertEquals("?", holder.tvSymbol.text.toString())
        assertEquals("1.", holder.tvShortcut?.text?.toString())
        assertEquals("1.", holder.tvShortcutBadge?.text?.toString())
        assertEquals("1. Question mark", holder.itemView.contentDescription)

        // Navigate to Page 4 (starts with "}" and "\") and verify new symbol content descriptions
        val poundEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_POUND)
        repeat(3) {
            dialog.onKeyDown(KeyEvent.KEYCODE_POUND, poundEvent)
        }
        rv.adapter?.bindViewHolder(holder, 0)
        assertEquals("}", holder.tvSymbol.text.toString())
        assertEquals("1.", holder.tvShortcut?.text?.toString())
        assertEquals("1. Close curly brace", holder.itemView.contentDescription)

        rv.adapter?.bindViewHolder(holder, 1)
        assertEquals("\\", holder.tvSymbol.text.toString())
        assertEquals("2.", holder.tvShortcut?.text?.toString())
        assertEquals("2. Backslash", holder.itemView.contentDescription)

        // Navigate to Page 5 (starts with "🔥") and verify emoji content description
        dialog.onKeyDown(KeyEvent.KEYCODE_POUND, poundEvent)
        rv.adapter?.bindViewHolder(holder, 0)

        assertEquals("🔥", holder.tvSymbol.text.toString())
        assertEquals("1.", holder.tvShortcut?.text?.toString())
        assertEquals("1. Fire", holder.itemView.contentDescription)
    }

    @Test
    fun testSymbolsDialog_withEmojiPickerShortcutShowsPunctuationPagesAndEmojisSoftkey() {
        var emojiPickerOpened = false
        val dialog =
            SymbolsDialog(
                context = context,
                onSymbolSelected = {},
                onOpenEmojiPicker = { emojiPickerOpened = true },
            )
        dialog.show()
        ShadowLooper.idleMainLooper()

        assertEquals(4, dialog.totalPages)
        assertEquals("Page 1/4 (1-9)", dialog.findViewById<TextView>(R.id.tv_symbols_header).text.toString())
        assertEquals("Emojis", dialog.findViewById<TextView>(R.id.tv_softkey_left).text.toString())

        val lsk = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT)
        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_SOFT_LEFT, lsk))
        assertTrue(emojiPickerOpened)
        assertFalse(dialog.isShowing)
    }

    @Test
    fun testSymbolsDialog_pageButtonsWrapAround() {
        val dialog = SymbolsDialog(context = context, onOpenEmojiPicker = {}, onSymbolSelected = {})
        dialog.show()
        ShadowLooper.idleMainLooper()

        val btnPrev = dialog.findViewById<TextView>(R.id.btn_symbols_prev_page)
        val btnNext = dialog.findViewById<TextView>(R.id.btn_symbols_next_page)
        val tvHeader = dialog.findViewById<TextView>(R.id.tv_symbols_header)

        assertNotNull(btnPrev)
        assertNotNull(btnNext)
        assertEquals("Previous page", btnPrev.contentDescription)
        assertEquals("Next page", btnNext.contentDescription)
        assertEquals(0, dialog.currentPage)

        // Prev from Page 1 wraps to Page 4
        btnPrev.performClick()
        ShadowLooper.idleMainLooper()
        assertEquals(3, dialog.currentPage)
        assertEquals("Page 4/4 (1-5)", tvHeader.text.toString())

        // Next from Page 4 wraps to Page 1
        btnNext.performClick()
        ShadowLooper.idleMainLooper()
        assertEquals(0, dialog.currentPage)
        assertEquals("Page 1/4 (1-9)", tvHeader.text.toString())
    }

    @Test
    fun testSymbolsDialog_centerKeyOnFocusedPageButtonTurnsPageAndKeepsFocus() {
        var selectedSymbol: String? = null
        val dialog = SymbolsDialog(context = context, onOpenEmojiPicker = {}, onSymbolSelected = { selectedSymbol = it })
        dialog.show()
        layoutGrid(dialog)

        val btnPrev = dialog.findViewById<TextView>(R.id.btn_symbols_prev_page)
        val btnNext = dialog.findViewById<TextView>(R.id.btn_symbols_next_page)

        assertTrue(btnNext.requestFocus())
        val centerEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)
        assertTrue(dialog.dispatchKeyEvent(centerEvent))
        ShadowLooper.idleMainLooper()

        assertTrue(dialog.isShowing)
        assertNull(selectedSymbol)
        assertEquals(1, dialog.currentPage)
        assertTrue("Focus should stay on Next page button", btnNext.hasFocus())

        assertTrue(btnPrev.requestFocus())
        assertTrue(dialog.dispatchKeyEvent(centerEvent))
        ShadowLooper.idleMainLooper()

        assertTrue(dialog.isShowing)
        assertNull(selectedSymbol)
        assertEquals(0, dialog.currentPage)
        assertTrue("Focus should stay on Previous page button", btnPrev.hasFocus())
    }

    @Test
    fun testSymbolsDialog_dpadEdgePagingComposerModeFullAndPartialPages() {
        val dialog = SymbolsDialog(context = context, onOpenEmojiPicker = {}, onSymbolSelected = {})
        dialog.show()
        val rv = layoutGrid(dialog)

        // Middle column (pos 1) does not trigger edge paging
        rv.findViewHolderForAdapterPosition(1)?.itemView?.requestFocus()
        assertFalse(dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT)))
        assertFalse(dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)))
        assertEquals(0, dialog.currentPage)

        // Column 0 (pos 0) + DPAD_LEFT wraps to partial final page (page 4, 5 items)
        rv.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT)))
        layoutGrid(dialog)
        assertEquals(3, dialog.currentPage)
        assertEquals(5, dialog.visibleSymbols.size)
        assertTrue("Focus should move to a valid grid cell", rv.findViewHolderForAdapterPosition(0)?.itemView?.hasFocus() == true)

        // Partial final page last item (pos 4) + DPAD_RIGHT wraps to page 1 without moving into an empty cell
        rv.findViewHolderForAdapterPosition(4)?.itemView?.requestFocus()
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)))
        layoutGrid(dialog)
        assertEquals(0, dialog.currentPage)
        assertEquals(9, dialog.visibleSymbols.size)

        // Full page row end (pos 2) + DPAD_RIGHT advances to page 2
        rv.findViewHolderForAdapterPosition(2)?.itemView?.requestFocus()
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)))
        layoutGrid(dialog)
        assertEquals(1, dialog.currentPage)
    }

    @Test
    fun testSymbolsDialog_dpadEdgePagingLegacyPartialFinalPage() {
        val dialog = SymbolsDialog(context) {}
        dialog.show()
        val rv = layoutGrid(dialog)

        // Wrap left from page 1 to page 5 (4 items: indices 0..3)
        rv.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT)))
        layoutGrid(dialog)
        assertEquals(4, dialog.currentPage)
        assertEquals(4, dialog.visibleSymbols.size)

        // DPAD_RIGHT on last visible item (pos 3) wraps to page 1
        rv.findViewHolderForAdapterPosition(3)?.itemView?.requestFocus()
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)))
        layoutGrid(dialog)
        assertEquals(0, dialog.currentPage)
    }

    @Test
    fun testSymbolsDialog_shortcutsOffHidesHeaderHintsAndCellBadges() {
        KeypadShortcutPolicy.setEnabled(context, false)
        val dialog = SymbolsDialog(context = context, onOpenEmojiPicker = {}, onSymbolSelected = {})
        dialog.show()
        ShadowLooper.idleMainLooper()

        val tvHeader = dialog.findViewById<TextView>(R.id.tv_symbols_header)
        assertEquals("Page 1/4", tvHeader.text.toString())

        val rv = dialog.findViewById<RecyclerView>(R.id.rv_symbols_grid)
        val holder = rv.adapter?.createViewHolder(rv, 0) as SymbolsDialog.SymbolAdapter.SymbolViewHolder
        rv.adapter?.bindViewHolder(holder, 0)

        assertEquals("?", holder.tvSymbol.text.toString())
        assertEquals(View.GONE, holder.tvShortcut?.visibility)
        assertEquals("", holder.tvShortcut?.text?.toString())
        assertEquals("Question mark", holder.itemView.contentDescription)

        dialog.findViewById<TextView>(R.id.btn_symbols_next_page).performClick()
        ShadowLooper.idleMainLooper()
        assertEquals("Page 2/4", tvHeader.text.toString())
    }
}
