package com.teleflip.app.ui

import android.app.Application
import android.view.FocusFinder
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.input.KeypadInputEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LabeledInputViewTest {
    private lateinit var context: Application

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.setTheme(R.style.Theme_TeleFlip)
    }

    @Test
    fun testLabelForAutoLinking() {
        val view = LabeledInputView(context)
        assertNotEquals("Label view must have valid ID", View.NO_ID, view.labelView.id)
        assertNotEquals("EditText view must have valid ID", View.NO_ID, view.editText.id)
        assertEquals("Label view labelFor must point to editText id", view.editText.id, view.labelView.labelFor)
    }

    @Test
    fun testPropertiesGettersAndSetters() {
        val view = LabeledInputView(context)

        view.labelText = "Username:"
        assertEquals("Username:", view.labelText)
        assertEquals("Username:", view.labelView.text.toString())
        assertEquals(View.VISIBLE, view.labelView.visibility)

        view.labelText = ""
        assertEquals(View.GONE, view.labelView.visibility)

        view.text = "John Doe"
        assertEquals("John Doe", view.text)
        assertEquals("John Doe", view.editText.text.toString())

        view.errorText = "Invalid username"
        assertEquals("Invalid username", view.errorText)
        assertEquals(View.VISIBLE, view.errorView.visibility)

        view.errorText = null
        assertEquals(View.GONE, view.errorView.visibility)

        view.inputModeText = "[#] Abc"
        assertEquals("[#] Abc", view.inputModeText)
        assertEquals(View.VISIBLE, view.modeView.visibility)
    }

    @Test
    fun testFocusDelegation() {
        val view = LabeledInputView(context)
        view.requestFocus()
        assertTrue("Focus should be delegated to internal editText", view.editText.hasFocus())
        assertFalse("Wrapper should not retain focus directly", view.isFocused)
        assertEquals(
            "Wrapper must be IMPORTANT_FOR_ACCESSIBILITY_NO to avoid duplicate screen reader stops",
            View.IMPORTANT_FOR_ACCESSIBILITY_NO,
            view.importantForAccessibility,
        )
    }

    @Test
    fun testFocusFinderResolvesLivChainsAndAvoidsSpatialDuplicates() {
        val root =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
            }
        val first =
            LabeledInputView(context).apply {
                id = R.id.liv_proxy_server
                nextFocusDownId = R.id.liv_proxy_port
                nextFocusUpId = R.id.btn_proxy_close
                nextFocusLeftId = R.id.btn_proxy_type_socks5
                nextFocusRightId = R.id.btn_proxy_type_mtproto
                nextFocusForwardId = R.id.liv_proxy_port
            }
        val second =
            LabeledInputView(context).apply {
                id = R.id.liv_proxy_port
                nextFocusUpId = R.id.liv_proxy_server
                nextFocusDownId = R.id.btn_proxy_close
            }
        val btnClose =
            Button(context).apply {
                id = R.id.btn_proxy_close
                isFocusable = true
                isFocusableInTouchMode = true
                nextFocusUpId = R.id.liv_proxy_port
                nextFocusDownId = R.id.liv_proxy_server
            }
        root.addView(first)
        root.addView(second)
        root.addView(btnClose)

        // Runtime setNextFocus*Id forwarding must sync onto editText
        assertEquals(R.id.liv_proxy_port, first.editText.nextFocusDownId)
        assertEquals(R.id.btn_proxy_close, first.editText.nextFocusUpId)
        assertEquals(R.id.btn_proxy_type_socks5, first.editText.nextFocusLeftId)
        assertEquals(R.id.btn_proxy_type_mtproto, first.editText.nextFocusRightId)
        assertEquals(R.id.liv_proxy_port, first.editText.nextFocusForwardId)

        // addFocusables must not include LabeledInputView wrapper alongside editText (no spatial duplicates)
        val focusables = ArrayList<View>()
        root.addFocusables(focusables, View.FOCUS_DOWN)
        assertFalse("LabeledInputView wrapper must not appear in spatial focusables", focusables.contains(first))
        assertFalse("LabeledInputView wrapper must not appear in spatial focusables", focusables.contains(second))
        assertTrue("Internal editText must appear in spatial focusables", focusables.contains(first.editText))
        assertTrue("Internal editText must appear in spatial focusables", focusables.contains(second.editText))

        // Measure and layout so views are shown for FocusFinder
        root.measure(
            View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY),
        )
        root.layout(0, 0, 320, 480)

        val finder = FocusFinder.getInstance()
        first.requestFocus()
        assertSame(first.editText, root.findFocus())

        val nextDown = finder.findNextFocus(root, first.editText, View.FOCUS_DOWN)
        assertSame("FocusFinder should resolve @+id/liv_proxy_port", second, nextDown)
        nextDown?.requestFocus(View.FOCUS_DOWN)
        assertSame("requestFocus on LabeledInputView should focus its editText", second.editText, root.findFocus())

        val nextUp = finder.findNextFocus(root, btnClose, View.FOCUS_UP)
        assertSame("FocusFinder should resolve @+id/liv_proxy_port upward", second, nextUp)
        nextUp?.requestFocus(View.FOCUS_UP)
        assertSame(second.editText, root.findFocus())
    }

    @Test
    fun testCompositeFocusListenersPreserveKeypadEngineCommit() {
        val root = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val liv = LabeledInputView(context)
        val otherButton =
            Button(context).apply {
                isFocusable = true
                isFocusableInTouchMode = true
            }
        root.addView(liv)
        root.addView(otherButton)

        val engine = KeypadInputEngine(liv.editText, liv.modeView, timeoutMs = 5000L)
        val focusStates = mutableListOf<Boolean>()
        val listener = View.OnFocusChangeListener { _, hasFocus -> focusStates.add(hasFocus) }
        liv.addOnFocusChangeListener(listener)

        liv.requestFocus()
        assertTrue(engine.handleKeyEvent(KeyEvent.KEYCODE_2, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)))
        assertEquals("A", liv.editText.text.toString())

        otherButton.requestFocus()
        assertEquals(listOf(true, false), focusStates)

        // Refocus and press KEYCODE_2: because focus loss committed 'A', it appends 'a' -> "Aa"
        liv.requestFocus()
        assertTrue(engine.handleKeyEvent(KeyEvent.KEYCODE_2, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)))
        assertEquals("Aa", liv.editText.text.toString())

        liv.removeOnFocusChangeListener(listener)
        otherButton.requestFocus()
        assertEquals(listOf(true, false, true), focusStates)
    }

    @Test
    fun testModeBadgeStaysRightAlignedWhenLabelIsOmitted() {
        val liv = LabeledInputView(context)
        liv.labelText = null
        liv.inputModeText = "[#] Abc"

        liv.measure(
            View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(120, View.MeasureSpec.AT_MOST),
        )
        liv.layout(0, 0, liv.measuredWidth, liv.measuredHeight)

        val header = liv.findViewById<LinearLayout>(R.id.layout_labeled_input_header)
        assertEquals(View.GONE, liv.labelView.visibility)
        assertEquals(View.VISIBLE, liv.modeView.visibility)
        assertEquals(header.width, liv.modeView.right)
        assertTrue("Mode badge should be right-aligned, not at left edge", liv.modeView.left > 0)
    }
}
