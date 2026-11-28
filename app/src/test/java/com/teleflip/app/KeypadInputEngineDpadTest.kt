package com.teleflip.app

import android.view.KeyEvent
import android.widget.EditText
import com.teleflip.app.input.KeypadInputEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * Regression tests for the one-way cursor bug: D-Pad Right was consumed
 * unconditionally as the multi-tap commit key, so after navigating left
 * the cursor could never move right again.
 */
@RunWith(RobolectricTestRunner::class)
class KeypadInputEngineDpadTest {
    private fun newEngine(
        text: String,
        selection: Int,
    ): Pair<KeypadInputEngine, EditText> {
        val editText = EditText(RuntimeEnvironment.getApplication())
        editText.setText(text)
        editText.setSelection(selection)
        return KeypadInputEngine(editText) to editText
    }

    private fun down(keyCode: Int) = KeyEvent(KeyEvent.ACTION_DOWN, keyCode)

    private fun up(keyCode: Int) = KeyEvent(KeyEvent.ACTION_UP, keyCode)

    @Test
    fun dpadRightFallsThroughWhenNoCharPending() {
        val (engine, _) = newEngine("abcd", 2)
        assertFalse(engine.handleKeyEvent(KeyEvent.KEYCODE_DPAD_RIGHT, down(KeyEvent.KEYCODE_DPAD_RIGHT)))
        assertFalse(engine.handleKeyEvent(KeyEvent.KEYCODE_DPAD_RIGHT, up(KeyEvent.KEYCODE_DPAD_RIGHT)))
    }

    @Test
    fun dpadRightCommitsPendingChar() {
        val (engine, editText) = newEngine("", 0)
        assertTrue(engine.handleKeyEvent(KeyEvent.KEYCODE_2, down(KeyEvent.KEYCODE_2)))
        assertTrue(engine.hasPendingInput)
        assertTrue(engine.handleKeyEvent(KeyEvent.KEYCODE_DPAD_RIGHT, down(KeyEvent.KEYCODE_DPAD_RIGHT)))
        assertFalse(engine.hasPendingInput)
        assertEquals(1, editText.text.length)
    }

    @Test
    fun dpadRightFallsThroughAgainAfterCommit() {
        val (engine, _) = newEngine("", 0)
        engine.handleKeyEvent(KeyEvent.KEYCODE_2, down(KeyEvent.KEYCODE_2))
        engine.handleKeyEvent(KeyEvent.KEYCODE_DPAD_RIGHT, down(KeyEvent.KEYCODE_DPAD_RIGHT))
        assertFalse(engine.handleKeyEvent(KeyEvent.KEYCODE_DPAD_RIGHT, down(KeyEvent.KEYCODE_DPAD_RIGHT)))
    }
}
