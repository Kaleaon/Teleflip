package com.teleflip.app.ui

import android.app.Application
import android.view.KeyEvent
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.shadows.ShadowDialog

@RunWith(AndroidJUnit4::class)
class CountrySelectDialogTest {
    private lateinit var context: Application

    private val sampleCountries =
        listOf(
            CountryEntry(name = "Australia", isoCode = "AU", callingCode = "61"),
            CountryEntry(name = "Brazil", isoCode = "BR", callingCode = "55"),
            CountryEntry(name = "Canada", isoCode = "CA", callingCode = "1"),
            CountryEntry(name = "United States", isoCode = "US", callingCode = "1"),
        )

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.setTheme(R.style.Theme_TeleFlip)
    }

    @Test
    fun testDispatchKeyEventMultiTapModeToggleDeleteAndPendingDpadRight() {
        val dialog = CountrySelectDialog(context, sampleCountries, keypadTimeoutMs = 5000L) {}
        dialog.show()

        val livSearch = dialog.findViewById<LabeledInputView>(R.id.liv_country_search)
        val etSearch = livSearch.editText
        val tvMode = livSearch.modeView

        assertTrue(etSearch.hasFocus())
        assertEquals("[#] Abc", tvMode.text.toString())

        // Key 2 (DOWN + UP) -> "A", second tap -> "B"
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_2)))
        assertEquals("A", etSearch.text.toString())

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_2)))
        assertEquals("B", etSearch.text.toString())

        // Pending DPAD_RIGHT commits 'B' and is consumed
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)))

        // Next key 2 appends 'a' instead of cycling 'B'
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_2)))
        assertEquals("Ba", etSearch.text.toString())

        // POUND switches mode Abc -> abc (DOWN + UP)
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_POUND)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_POUND)))
        assertEquals("[#] abc", tvMode.text.toString())

        // DEL removes last character (DOWN + UP)
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DEL)))
        assertEquals("B", etSearch.text.toString())

        dialog.dismiss()
    }

    @Test
    fun testStarOpensSymbolsDialogViaDispatchKeyEvent() {
        val dialog = CountrySelectDialog(context, sampleCountries, keypadTimeoutMs = 5000L) {}
        dialog.show()

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_STAR)))

        val latest = ShadowDialog.getLatestDialog()
        assertNotNull(latest)
        assertTrue("Expected SymbolsDialog to open on *", latest is SymbolsDialog)
        latest.dismiss()
        dialog.dismiss()
    }

    @Test
    fun testListToSearchAutoFocusOnKeypadKeyViaDispatchKeyEvent() {
        val dialog = CountrySelectDialog(context, sampleCountries, keypadTimeoutMs = 5000L) {}
        dialog.show()

        val etSearch = dialog.findViewById<LabeledInputView>(R.id.liv_country_search).editText
        val rvCountries = dialog.findViewById<RecyclerView>(R.id.rv_country_list)

        // Layout RecyclerView so list items can take focus
        rvCountries.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(320, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(480, android.view.View.MeasureSpec.EXACTLY),
        )
        rvCountries.layout(0, 0, 320, 480)

        // Move focus to the first country list item
        val firstItem = rvCountries.findViewHolderForAdapterPosition(0)?.itemView
        assertNotNull("Expected first country item view to be laid out", firstItem)
        firstItem!!.isFocusableInTouchMode = true
        assertTrue("First country item should accept focus", firstItem.requestFocus())
        assertFalse("Search field should lose focus to country list", etSearch.hasFocus())

        // Pressing key 2 while list has focus must auto-focus search field and insert 'A'
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_2)))
        assertTrue("Search field should regain focus on keypad input", etSearch.hasFocus())
        assertEquals("A", etSearch.text.toString())

        dialog.dismiss()
    }
}
