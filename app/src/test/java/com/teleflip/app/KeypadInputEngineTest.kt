package com.teleflip.app

import android.content.Context
import android.widget.EditText
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.input.InputMode
import com.teleflip.app.input.KeypadInputEngine
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class KeypadInputEngineTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun testInputModeCycle() {
        var mode = InputMode.CAP_FIRST
        assertEquals("Abc", mode.label)

        mode = mode.next()
        assertEquals(InputMode.LOWER, mode)
        assertEquals("abc", mode.label)

        mode = mode.next()
        assertEquals(InputMode.UPPER, mode)
        assertEquals("ABC", mode.label)

        mode = mode.next()
        assertEquals(InputMode.NUMERIC, mode)
        assertEquals("123", mode.label)

        mode = mode.next()
        assertEquals(InputMode.CAP_FIRST, mode)
    }

    @Test
    fun testInputModeValues() {
        val modes = InputMode.values()
        assertEquals(4, modes.size)
        assertEquals(InputMode.CAP_FIRST, InputMode.valueOf("CAP_FIRST"))
        assertEquals(InputMode.LOWER, InputMode.valueOf("LOWER"))
        assertEquals(InputMode.UPPER, InputMode.valueOf("UPPER"))
        assertEquals(InputMode.NUMERIC, InputMode.valueOf("NUMERIC"))
    }

    @Test
    fun testDefaultTimeoutReadsSavedPreferencesAndFallsBackTo500Ms() {
        val prefs = context.getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE)
        val editText = EditText(context)

        assertEquals(500L, KeypadInputEngine.readTimeoutMs(null))
        assertEquals(500L, KeypadInputEngine(editText).timeoutMs)

        prefs.edit().putLong("keypad_timeout_ms", 900L).commit()
        assertEquals(900L, KeypadInputEngine.readTimeoutMs(context))
        assertEquals(900L, KeypadInputEngine(editText).timeoutMs)

        prefs.edit().putLong("keypad_timeout_ms", 300L).commit()
        assertEquals(300L, KeypadInputEngine.readTimeoutMs(context))
        assertEquals(300L, KeypadInputEngine(editText).timeoutMs)

        prefs.edit().putLong("keypad_timeout_ms", 1234L).commit()
        assertEquals(500L, KeypadInputEngine.readTimeoutMs(context))
        assertEquals(500L, KeypadInputEngine(editText).timeoutMs)
    }

    @Test
    fun testExplicitTimeoutOverridesSavedPreference() {
        val prefs = context.getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE)
        prefs.edit().putLong("keypad_timeout_ms", 900L).commit()

        val engine = KeypadInputEngine(EditText(context), timeoutMs = 300L)
        assertEquals(300L, engine.timeoutMs)
    }
}
