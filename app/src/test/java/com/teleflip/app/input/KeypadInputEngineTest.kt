package com.teleflip.app.input

import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.widget.EditText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

class FakeEditable(private val sb: StringBuilder = StringBuilder()) : Editable, CharSequence by sb {
    override fun replace(
        st: Int,
        en: Int,
        source: CharSequence,
        start: Int,
        end: Int,
    ): Editable {
        val replacement = source.subSequence(start, end).toString()
        val safeSt = Math.max(0, Math.min(st, sb.length))
        val safeEn = Math.max(safeSt, Math.min(en, sb.length))
        sb.replace(safeSt, safeEn, replacement)
        return this
    }

    override fun replace(
        st: Int,
        en: Int,
        source: CharSequence,
    ): Editable {
        return replace(st, en, source, 0, source.length)
    }

    override fun insert(
        where: Int,
        text: CharSequence,
        start: Int,
        end: Int,
    ): Editable {
        return replace(where, where, text, start, end)
    }

    override fun insert(
        where: Int,
        text: CharSequence,
    ): Editable {
        return replace(where, where, text, 0, text.length)
    }

    override fun delete(
        st: Int,
        en: Int,
    ): Editable {
        return replace(st, en, "", 0, 0)
    }

    override fun append(text: CharSequence?): Editable {
        return replace(sb.length, sb.length, text ?: "", 0, text?.length ?: 0)
    }

    override fun append(
        text: CharSequence?,
        start: Int,
        end: Int,
    ): Editable {
        return replace(sb.length, sb.length, text ?: "", start, end)
    }

    override fun append(text: Char): Editable {
        return append(text.toString())
    }

    override fun clear() {
        sb.setLength(0)
    }

    override fun getChars(
        start: Int,
        end: Int,
        dest: CharArray,
        destoff: Int,
    ) {
        sb.getChars(start, end, dest, destoff)
    }

    override fun clearSpans() {}

    override fun setFilters(filters: Array<out InputFilter>?) {}

    override fun getFilters(): Array<InputFilter> = arrayOf()

    override fun setSpan(
        what: Any?,
        start: Int,
        end: Int,
        flags: Int,
    ) {}

    override fun removeSpan(what: Any?) {}

    @Suppress("UNCHECKED_CAST")
    override fun <T : Any?> getSpans(
        start: Int,
        end: Int,
        type: Class<T>?,
    ): Array<T> = java.lang.reflect.Array.newInstance(type ?: Any::class.java, 0) as Array<T>

    override fun getSpanStart(tag: Any?): Int = -1

    override fun getSpanEnd(tag: Any?): Int = -1

    override fun getSpanFlags(tag: Any?): Int = 0

    override fun nextSpanTransition(
        start: Int,
        limit: Int,
        type: Class<*>?,
    ): Int = limit

    override fun toString(): String = sb.toString()
}

class KeypadInputEngineTest {
    private lateinit var editText: EditText
    private lateinit var editable: FakeEditable
    private var selectionStart = 0
    private var selectionEnd = 0
    private var focusChangeListener: View.OnFocusChangeListener? = null
    private var attachStateChangeListener: View.OnAttachStateChangeListener? = null

    @Before
    fun setUp() {
        editText = mock(EditText::class.java)
        editable = FakeEditable()
        selectionStart = 0
        selectionEnd = 0

        `when`(editText.text).thenAnswer { editable }
        `when`(editText.selectionStart).thenAnswer { selectionStart }
        `when`(editText.selectionEnd).thenAnswer { selectionEnd }

        `when`(editText.setSelection(anyInt())).thenAnswer { invocation ->
            val pos = invocation.getArgument<Int>(0)
            selectionStart = pos
            selectionEnd = pos
            null
        }

        `when`(editText.setSelection(anyInt(), anyInt())).thenAnswer { invocation ->
            selectionStart = invocation.getArgument<Int>(0)
            selectionEnd = invocation.getArgument<Int>(1)
            null
        }

        `when`(editText.setOnFocusChangeListener(any())).thenAnswer { invocation ->
            focusChangeListener = invocation.getArgument(0)
            null
        }

        `when`(editText.addOnAttachStateChangeListener(any())).thenAnswer { invocation ->
            attachStateChangeListener = invocation.getArgument(0)
            null
        }
    }

    private fun createDownEvent(keyCode: Int): KeyEvent {
        return KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, keyCode, 0)
    }

    private fun createUpEvent(keyCode: Int): KeyEvent {
        return KeyEvent(0L, 0L, KeyEvent.ACTION_UP, keyCode, 0)
    }

    @Test
    fun testDefaultAndCustomTimeoutMs() {
        val engineDefault = KeypadInputEngine(editText)
        assertEquals(500L, engineDefault.timeoutMs)

        val engineCustom = KeypadInputEngine(editText, timeoutMs = 300L)
        assertEquals(300L, engineCustom.timeoutMs)

        engineCustom.timeoutMs = 900L
        assertEquals(900L, engineCustom.timeoutMs)
    }

    @Test
    fun testHandleDpadRightManualCommit() {
        val engine = KeypadInputEngine(editText)
        val eventDown = createDownEvent(KeyEvent.KEYCODE_DPAD_RIGHT)
        val eventUp = createUpEvent(KeyEvent.KEYCODE_DPAD_RIGHT)

        // Press DPAD_RIGHT without an active multi-tap buffer: it falls
        // through so the focused view can move the cursor (one-way cursor
        // fix). Manual commit is covered by
        // testDpadRightCommitsCharacterImmediatelyInCapFirstMode.
        val handledDown = engine.handleKeyEvent(KeyEvent.KEYCODE_DPAD_RIGHT, eventDown)
        val handledUp = engine.handleKeyEvent(KeyEvent.KEYCODE_DPAD_RIGHT, eventUp)

        assertFalse("DPAD_RIGHT ACTION_DOWN should fall through with no pending char", handledDown)
        assertFalse("DPAD_RIGHT ACTION_UP should fall through with no pending char", handledUp)
    }

    @Test
    fun testDpadRightCommitsCharacterImmediatelyInCapFirstMode() {
        val engine = KeypadInputEngine(editText, timeoutMs = 900L)

        // Press key '2' ('A' in CAP_FIRST)
        engine.handleKeyEvent(KeyEvent.KEYCODE_2, createDownEvent(KeyEvent.KEYCODE_2))

        // Press DPAD_RIGHT to manually commit 'A'
        val handledRight = engine.handleKeyEvent(KeyEvent.KEYCODE_DPAD_RIGHT, createDownEvent(KeyEvent.KEYCODE_DPAD_RIGHT))
        assertTrue("DPAD_RIGHT should be handled for manual commit", handledRight)

        // Next press of key '2' immediately after manual commit
        engine.handleKeyEvent(KeyEvent.KEYCODE_2, createDownEvent(KeyEvent.KEYCODE_2))

        assertEquals("Aa", editable.toString())
    }

    @Test
    fun testDpadRightCommitsCharacterImmediatelyInLowerMode() {
        val engine = KeypadInputEngine(editText, timeoutMs = 900L)
        engine.setMode(InputMode.LOWER)

        // Press key '2' ('a' in LOWER)
        engine.handleKeyEvent(KeyEvent.KEYCODE_2, createDownEvent(KeyEvent.KEYCODE_2))

        // Press DPAD_RIGHT to manually commit 'a'
        engine.handleKeyEvent(KeyEvent.KEYCODE_DPAD_RIGHT, createDownEvent(KeyEvent.KEYCODE_DPAD_RIGHT))

        // Next press of key '2' immediately after manual commit
        engine.handleKeyEvent(KeyEvent.KEYCODE_2, createDownEvent(KeyEvent.KEYCODE_2))

        assertEquals("aa", editable.toString())
    }

    @Test
    fun testCapitalizationCycleAtSentenceStart() {
        val engine = KeypadInputEngine(editText)

        // 1st press: 'a' -> 'A' at sentence start
        engine.handleKeyEvent(KeyEvent.KEYCODE_2, createDownEvent(KeyEvent.KEYCODE_2))
        assertEquals("A", editable.toString())

        // 2nd press within timeout: 'A' -> 'B'
        engine.handleKeyEvent(KeyEvent.KEYCODE_2, createDownEvent(KeyEvent.KEYCODE_2))
        assertEquals("B", editable.toString())

        // 3rd press: 'B' -> 'C'
        engine.handleKeyEvent(KeyEvent.KEYCODE_2, createDownEvent(KeyEvent.KEYCODE_2))
        assertEquals("C", editable.toString())

        // 4th press: 'C' -> '2'
        engine.handleKeyEvent(KeyEvent.KEYCODE_2, createDownEvent(KeyEvent.KEYCODE_2))
        assertEquals("2", editable.toString())

        // 5th press: '2' -> 'A' (wraps back to charIndex 0)
        engine.handleKeyEvent(KeyEvent.KEYCODE_2, createDownEvent(KeyEvent.KEYCODE_2))
        assertEquals("A", editable.toString())
    }

    @Test
    fun testSentenceBoundaries() {
        val engine = KeypadInputEngine(editText)

        // 1. Start of text -> Capitalized 'A', then multi-tap 'B' and 'C'
        engine.handleKeyEvent(KeyEvent.KEYCODE_2, createDownEvent(KeyEvent.KEYCODE_2))
        assertEquals("A", editable.toString())
        engine.handleKeyEvent(KeyEvent.KEYCODE_2, createDownEvent(KeyEvent.KEYCODE_2))
        assertEquals("B", editable.toString())
        engine.handleKeyEvent(KeyEvent.KEYCODE_2, createDownEvent(KeyEvent.KEYCODE_2))
        assertEquals("C", editable.toString())

        // Commit character
        engine.commitCurrentChar()

        // 2. After space following dot: "A. " -> Capitalized multi-tap 'B'
        editable.clear()
        editable.append("A. ")
        selectionStart = 3
        selectionEnd = 3
        engine.handleKeyEvent(KeyEvent.KEYCODE_2, createDownEvent(KeyEvent.KEYCODE_2))
        assertEquals("A. A", editable.toString())
        engine.handleKeyEvent(KeyEvent.KEYCODE_2, createDownEvent(KeyEvent.KEYCODE_2))
        assertEquals("A. B", editable.toString())

        engine.commitCurrentChar()

        // 3. After space following question mark: "A? " -> Capitalized multi-tap 'B'
        editable.clear()
        editable.append("A? ")
        selectionStart = 3
        selectionEnd = 3
        engine.handleKeyEvent(KeyEvent.KEYCODE_2, createDownEvent(KeyEvent.KEYCODE_2))
        assertEquals("A? A", editable.toString())
        engine.handleKeyEvent(KeyEvent.KEYCODE_2, createDownEvent(KeyEvent.KEYCODE_2))
        assertEquals("A? B", editable.toString())

        engine.commitCurrentChar()

        // 4. After space following exclamation mark: "A! " -> Capitalized multi-tap 'B'
        editable.clear()
        editable.append("A! ")
        selectionStart = 3
        selectionEnd = 3
        engine.handleKeyEvent(KeyEvent.KEYCODE_2, createDownEvent(KeyEvent.KEYCODE_2))
        assertEquals("A! A", editable.toString())
        engine.handleKeyEvent(KeyEvent.KEYCODE_2, createDownEvent(KeyEvent.KEYCODE_2))
        assertEquals("A! B", editable.toString())

        engine.commitCurrentChar()

        // 5. After newline: "A\n" -> Capitalized multi-tap 'B'
        editable.clear()
        editable.append("A\n")
        selectionStart = 2
        selectionEnd = 2
        engine.handleKeyEvent(KeyEvent.KEYCODE_2, createDownEvent(KeyEvent.KEYCODE_2))
        assertEquals("A\nA", editable.toString())
        engine.handleKeyEvent(KeyEvent.KEYCODE_2, createDownEvent(KeyEvent.KEYCODE_2))
        assertEquals("A\nB", editable.toString())

        engine.commitCurrentChar()

        // 6. Mid-sentence (after word and space): "Hello " -> Lowercase 'a', multi-tap 'b' and 'c'
        editable.clear()
        editable.append("Hello ")
        selectionStart = 6
        selectionEnd = 6
        engine.handleKeyEvent(KeyEvent.KEYCODE_2, createDownEvent(KeyEvent.KEYCODE_2))
        assertEquals("Hello a", editable.toString())
        engine.handleKeyEvent(KeyEvent.KEYCODE_2, createDownEvent(KeyEvent.KEYCODE_2))
        assertEquals("Hello b", editable.toString())
        engine.handleKeyEvent(KeyEvent.KEYCODE_2, createDownEvent(KeyEvent.KEYCODE_2))
        assertEquals("Hello c", editable.toString())
    }

    @Test
    fun testFocusLossCommit() {
        val engine = KeypadInputEngine(editText)

        // Type key 2 once -> "A"
        engine.handleKeyEvent(KeyEvent.KEYCODE_2, createDownEvent(KeyEvent.KEYCODE_2))
        assertEquals("A", editable.toString())

        // Simulate focus loss
        focusChangeListener?.onFocusChange(editText, false)

        // Next key 2 press should NOT cycle "A" to "b", but insert a new "a" (mid-sentence) or "A"
        engine.handleKeyEvent(KeyEvent.KEYCODE_2, createDownEvent(KeyEvent.KEYCODE_2))
        assertEquals("Aa", editable.toString())
    }

    @Test
    fun testViewDetachCommit() {
        val engine = KeypadInputEngine(editText)

        // Type key 2 once -> "A"
        engine.handleKeyEvent(KeyEvent.KEYCODE_2, createDownEvent(KeyEvent.KEYCODE_2))
        assertEquals("A", editable.toString())

        // Simulate view detach
        attachStateChangeListener?.onViewDetachedFromWindow(editText)

        // Next press treated as new input sequence
        engine.handleKeyEvent(KeyEvent.KEYCODE_2, createDownEvent(KeyEvent.KEYCODE_2))
        assertEquals("Aa", editable.toString())
    }

    @Test
    fun testCursorSelectionChangeSafeguard() {
        val engine = KeypadInputEngine(editText)

        // Type key 2 once -> "A", selection at 1
        engine.handleKeyEvent(KeyEvent.KEYCODE_2, createDownEvent(KeyEvent.KEYCODE_2))
        assertEquals("A", editable.toString())

        // User moves cursor back to index 0
        selectionStart = 0
        selectionEnd = 0

        // Type key 3 ('d') at index 0. Since selection changed from 1 to 0, current char committed
        // and new char 'D' (sentence boundary at index 0) is inserted at index 0.
        engine.handleKeyEvent(KeyEvent.KEYCODE_3, createDownEvent(KeyEvent.KEYCODE_3))
        assertEquals("DA", editable.toString())
    }

    @Test
    fun testModeSwitchingDisabled() {
        val engine = KeypadInputEngine(editText)
        engine.setMode(InputMode.NUMERIC)
        engine.isModeSwitchingEnabled = false

        // Press #
        engine.handleKeyEvent(KeyEvent.KEYCODE_POUND, createDownEvent(KeyEvent.KEYCODE_POUND))
        assertEquals(InputMode.NUMERIC, engine.currentMode)

        // Type digits 1, 2, 3
        engine.handleKeyEvent(KeyEvent.KEYCODE_1, createDownEvent(KeyEvent.KEYCODE_1))
        engine.handleKeyEvent(KeyEvent.KEYCODE_2, createDownEvent(KeyEvent.KEYCODE_2))
        engine.handleKeyEvent(KeyEvent.KEYCODE_3, createDownEvent(KeyEvent.KEYCODE_3))
        assertEquals("123", editable.toString())
    }

    @Test
    fun testSymbolPickerDisabled() {
        var symbolRequested = false
        val engine =
            KeypadInputEngine(
                editText = editText,
                onSymbolRequested = { symbolRequested = true },
            )
        engine.isSymbolPickerEnabled = false

        engine.handleKeyEvent(KeyEvent.KEYCODE_STAR, createDownEvent(KeyEvent.KEYCODE_STAR))
        org.junit.Assert.assertFalse(symbolRequested)

        engine.isSymbolPickerEnabled = true
        engine.handleKeyEvent(KeyEvent.KEYCODE_STAR, createDownEvent(KeyEvent.KEYCODE_STAR))
        org.junit.Assert.assertTrue(symbolRequested)
    }

    @Test
    fun testInsertTextInsertsAtCursorAndMovesCursor() {
        val engine = KeypadInputEngine(editText)
        editable.append("hello world")
        editText.setSelection(5)

        engine.insertText(" dear")

        assertEquals("hello dear world", editable.toString())
        assertEquals(10, selectionStart)
        assertEquals(10, selectionEnd)
    }

    @Test
    fun testInsertTextCommitsPendingMultiTapChar() {
        val engine = KeypadInputEngine(editText, timeoutMs = 900L)

        // Press key '2' ('A' in CAP_FIRST, still pending until committed).
        engine.handleKeyEvent(KeyEvent.KEYCODE_2, createDownEvent(KeyEvent.KEYCODE_2))
        assertEquals("A", editable.toString())

        // Dictated text must not eat the pending char, nor cycle it.
        engine.insertText("bc")
        assertEquals("Abc", editable.toString())
        assertEquals(3, selectionStart)

        // The next '2' press starts a fresh char instead of cycling the committed one.
        engine.handleKeyEvent(KeyEvent.KEYCODE_2, createDownEvent(KeyEvent.KEYCODE_2))
        assertEquals("Abca", editable.toString())
    }

    @Test
    fun testInsertTextReplacesSelection() {
        val engine = KeypadInputEngine(editText)
        editable.append("hello world")
        editText.setSelection(5, 11)

        engine.insertText(" there")

        assertEquals("hello there", editable.toString())
        assertEquals(11, selectionStart)
    }

    @Test
    fun testInsertSymbolStillInsertsAfterDelegation() {
        val engine = KeypadInputEngine(editText, timeoutMs = 900L)

        engine.handleKeyEvent(KeyEvent.KEYCODE_2, createDownEvent(KeyEvent.KEYCODE_2))
        engine.insertSymbol("!")

        assertEquals("A!", editable.toString())
        assertEquals(2, selectionStart)
    }

    @Test
    fun testNumericPhonePlusCyclesZeroAndPlusWhenEnabled() {
        val engine = KeypadInputEngine(editText, timeoutMs = 900L)
        engine.setMode(InputMode.NUMERIC)
        engine.isPhonePlusEnabled = true

        engine.handleKeyEvent(KeyEvent.KEYCODE_0, createDownEvent(KeyEvent.KEYCODE_0))
        assertEquals("0", editable.toString())

        engine.handleKeyEvent(KeyEvent.KEYCODE_0, createDownEvent(KeyEvent.KEYCODE_0))
        assertEquals("+", editable.toString())

        // Following with digit '1' commits '+' and appends '1'
        engine.handleKeyEvent(KeyEvent.KEYCODE_1, createDownEvent(KeyEvent.KEYCODE_1))
        assertEquals("+1", editable.toString())

        // Cycling 0 three times wraps back to '0'
        engine.handleKeyEvent(KeyEvent.KEYCODE_0, createDownEvent(KeyEvent.KEYCODE_0))
        engine.handleKeyEvent(KeyEvent.KEYCODE_0, createDownEvent(KeyEvent.KEYCODE_0))
        engine.handleKeyEvent(KeyEvent.KEYCODE_0, createDownEvent(KeyEvent.KEYCODE_0))
        assertEquals("+10", editable.toString())
    }

    @Test
    fun testNumericZeroStaysStrictlyNumericWhenPhonePlusDisabled() {
        val engine = KeypadInputEngine(editText, timeoutMs = 900L)
        engine.setMode(InputMode.NUMERIC)
        engine.isPhonePlusEnabled = false

        engine.handleKeyEvent(KeyEvent.KEYCODE_0, createDownEvent(KeyEvent.KEYCODE_0))
        engine.handleKeyEvent(KeyEvent.KEYCODE_0, createDownEvent(KeyEvent.KEYCODE_0))
        assertEquals("00", editable.toString())
    }

    @Test
    fun testModeIndicatorVisibilityTracksIsModeSwitchingEnabled() {
        val modeIndicator = mock(android.widget.TextView::class.java)
        val engine = KeypadInputEngine(editText, modeIndicator = modeIndicator)

        org.mockito.Mockito.verify(modeIndicator).visibility = View.VISIBLE
        org.mockito.Mockito.verify(modeIndicator).text = "[#] Abc"

        engine.isModeSwitchingEnabled = false
        org.mockito.Mockito.verify(modeIndicator).visibility = View.GONE

        engine.setMode(InputMode.NUMERIC)
        org.mockito.Mockito.verify(modeIndicator, org.mockito.Mockito.atLeast(2)).visibility = View.GONE

        engine.isModeSwitchingEnabled = true
        org.mockito.Mockito.verify(modeIndicator, org.mockito.Mockito.atLeast(2)).visibility = View.VISIBLE

        engine.handleKeyEvent(KeyEvent.KEYCODE_POUND, createDownEvent(KeyEvent.KEYCODE_POUND))
        org.mockito.Mockito.verify(modeIndicator, org.mockito.Mockito.atLeast(2)).text = "[#] Abc"
    }

    @Test
    fun testCompositeFocusListenersPreserveCommitOnFocusLoss() {
        val engine = KeypadInputEngine(editText)
        val events = mutableListOf<Boolean>()
        val listener = View.OnFocusChangeListener { _, hasFocus -> events.add(hasFocus) }
        engine.addOnFocusChangeListener(listener)

        engine.handleKeyEvent(KeyEvent.KEYCODE_2, createDownEvent(KeyEvent.KEYCODE_2))
        assertEquals("A", editable.toString())

        focusChangeListener?.onFocusChange(editText, false)
        assertEquals(listOf(false), events)

        // Pending char must have been committed despite external composite listener
        engine.handleKeyEvent(KeyEvent.KEYCODE_2, createDownEvent(KeyEvent.KEYCODE_2))
        assertEquals("Aa", editable.toString())

        engine.removeOnFocusChangeListener(listener)
        focusChangeListener?.onFocusChange(editText, true)
        assertEquals(listOf(false), events)
    }

    @Test
    fun testHeldRepeatsIgnoredForOneShotKeysButPreservedForDelete() {
        var symbolCount = 0
        var committedCount = 0
        val engine =
            KeypadInputEngine(
                editText = editText,
                timeoutMs = 900L,
                onSymbolRequested = { symbolCount++ },
                onCharCommitted = { committedCount++ },
            )

        fun keyEvent(
            action: Int,
            keyCode: Int,
            repeatCount: Int = 0,
        ): KeyEvent =
            mock(KeyEvent::class.java).apply {
                `when`(this.action).thenReturn(action)
                `when`(this.keyCode).thenReturn(keyCode)
                `when`(this.repeatCount).thenReturn(repeatCount)
            }

        // Held '*' opens symbol picker once
        assertTrue(engine.handleKeyEvent(KeyEvent.KEYCODE_STAR, keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR, 0)))
        assertTrue(engine.handleKeyEvent(KeyEvent.KEYCODE_STAR, keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR, 1)))
        assertTrue(engine.handleKeyEvent(KeyEvent.KEYCODE_STAR, keyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_STAR, 0)))
        assertEquals(1, symbolCount)

        // Held '#' switches mode once (CAP_FIRST -> LOWER)
        assertTrue(engine.handleKeyEvent(KeyEvent.KEYCODE_POUND, keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_POUND, 0)))
        assertTrue(engine.handleKeyEvent(KeyEvent.KEYCODE_POUND, keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_POUND, 1)))
        assertTrue(engine.handleKeyEvent(KeyEvent.KEYCODE_POUND, keyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_POUND, 0)))
        assertEquals(InputMode.LOWER, engine.currentMode)

        // Held digit '2' inserts one multi-tap step ('a'), ignores repeat
        assertTrue(engine.handleKeyEvent(KeyEvent.KEYCODE_2, keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2, 0)))
        assertTrue(engine.handleKeyEvent(KeyEvent.KEYCODE_2, keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2, 1)))
        assertTrue(engine.handleKeyEvent(KeyEvent.KEYCODE_2, keyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_2, 0)))
        assertEquals("a", editable.toString())
        assertTrue(engine.hasPendingInput)

        // Repeated DPAD_RIGHT while pending is swallowed without committing; initial DOWN commits once
        assertTrue(engine.handleKeyEvent(KeyEvent.KEYCODE_DPAD_RIGHT, keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT, 1)))
        assertTrue(engine.hasPendingInput)
        assertEquals(0, committedCount)
        assertTrue(engine.handleKeyEvent(KeyEvent.KEYCODE_DPAD_RIGHT, keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT, 0)))
        assertFalse(engine.hasPendingInput)
        assertEquals(1, committedCount)

        // Numeric mode digit repeat is also ignored
        engine.setMode(InputMode.NUMERIC)
        assertTrue(engine.handleKeyEvent(KeyEvent.KEYCODE_5, keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_5, 0)))
        assertTrue(engine.handleKeyEvent(KeyEvent.KEYCODE_5, keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_5, 1)))
        assertEquals("a5", editable.toString())

        // Held KEYCODE_DEL continues deleting on repeat
        assertTrue(engine.handleKeyEvent(KeyEvent.KEYCODE_DEL, keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL, 0)))
        assertEquals("a", editable.toString())
        assertTrue(engine.handleKeyEvent(KeyEvent.KEYCODE_DEL, keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL, 1)))
        assertEquals("", editable.toString())
    }

    @Test
    fun testNumericAndPhoneInputTypesLockNumericModeAndHideIndicator() {
        val numericTypes =
            listOf(
                InputType.TYPE_CLASS_NUMBER,
                InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL,
                InputType.TYPE_CLASS_PHONE,
            )
        val digitKeys =
            listOf(
                KeyEvent.KEYCODE_2,
                KeyEvent.KEYCODE_3,
                KeyEvent.KEYCODE_4,
                KeyEvent.KEYCODE_5,
                KeyEvent.KEYCODE_6,
                KeyEvent.KEYCODE_7,
                KeyEvent.KEYCODE_8,
                KeyEvent.KEYCODE_9,
            )
        for (inputType in numericTypes) {
            editable.clear()
            selectionStart = 0
            selectionEnd = 0
            `when`(editText.inputType).thenReturn(inputType)
            val modeIndicator = mock(android.widget.TextView::class.java)
            val engine = KeypadInputEngine(editText, modeIndicator = modeIndicator)

            assertEquals(InputMode.NUMERIC, engine.currentMode)
            org.mockito.Mockito.verify(modeIndicator).visibility = View.GONE

            // Pressing '#' must keep numeric mode even if isModeSwitchingEnabled is true
            engine.isModeSwitchingEnabled = true
            engine.handleKeyEvent(KeyEvent.KEYCODE_POUND, createDownEvent(KeyEvent.KEYCODE_POUND))
            assertEquals(InputMode.NUMERIC, engine.currentMode)

            digitKeys.forEach { key -> engine.handleKeyEvent(key, createDownEvent(key)) }
            assertEquals("23456789", editable.toString())
        }
    }

    @Test
    fun testFocusGatedModeIndicatorUpdatesAndAnnouncesOnlyWhenFocused() {
        val modeIndicator = mock(android.widget.TextView::class.java)
        `when`(editText.hasFocus()).thenReturn(false)

        val engine =
            KeypadInputEngine(
                editText = editText,
                modeIndicator = modeIndicator,
                showModeIndicatorOnlyWhenFocused = true,
            )

        org.mockito.Mockito.verify(modeIndicator).accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        org.mockito.Mockito.verify(modeIndicator).visibility = View.GONE
        org.mockito.Mockito.verify(modeIndicator, org.mockito.Mockito.never()).visibility = View.VISIBLE
        org.mockito.Mockito.verify(modeIndicator, org.mockito.Mockito.never()).contentDescription = org.mockito.Mockito.any()

        // Unfocused setMode and isModeSwitchingEnabled must not show or announce
        engine.setMode(InputMode.LOWER)
        engine.isModeSwitchingEnabled = true
        org.mockito.Mockito.verify(modeIndicator, org.mockito.Mockito.never()).visibility = View.VISIBLE
        org.mockito.Mockito.verify(modeIndicator, org.mockito.Mockito.never()).contentDescription = org.mockito.Mockito.any()

        // Gaining focus shows badge and updates live-region description once
        `when`(editText.hasFocus()).thenReturn(true)
        focusChangeListener?.onFocusChange(editText, true)
        org.mockito.Mockito.verify(modeIndicator).visibility = View.VISIBLE
        org.mockito.Mockito.verify(modeIndicator).text = "[#] abc"
        org.mockito.Mockito.verify(modeIndicator).contentDescription = "Input mode abc"

        // Pressing '#' while focused updates text and live-region description
        engine.handleKeyEvent(KeyEvent.KEYCODE_POUND, createDownEvent(KeyEvent.KEYCODE_POUND))
        org.mockito.Mockito.verify(modeIndicator).text = "[#] ABC"
        org.mockito.Mockito.verify(modeIndicator).contentDescription = "Input mode ABC"

        // Pending char + focus loss commits char and hides badge
        engine.handleKeyEvent(KeyEvent.KEYCODE_2, createDownEvent(KeyEvent.KEYCODE_2))
        assertTrue(engine.hasPendingInput)
        `when`(editText.hasFocus()).thenReturn(false)
        focusChangeListener?.onFocusChange(editText, false)
        assertFalse(engine.hasPendingInput)
        org.mockito.Mockito.verify(modeIndicator, org.mockito.Mockito.atLeast(2)).visibility = View.GONE
    }

    @Test
    fun testPasswordEmailAndUriInputTypesDefaultToLowerAndAllowModeSwitching() {
        val lowercaseTypes =
            listOf(
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI,
            )
        for (inputType in lowercaseTypes) {
            editable.clear()
            selectionStart = 0
            selectionEnd = 0
            `when`(editText.inputType).thenReturn(inputType)
            val modeIndicator = mock(android.widget.TextView::class.java)
            val engine = KeypadInputEngine(editText, modeIndicator = modeIndicator)

            assertEquals(InputMode.LOWER, engine.currentMode)
            assertTrue(engine.isModeSwitchingEnabled)
            org.mockito.Mockito.verify(modeIndicator).visibility = View.VISIBLE
            org.mockito.Mockito.verify(modeIndicator).text = "[#] abc"

            // First tap produces lowercase letter
            engine.handleKeyEvent(KeyEvent.KEYCODE_2, createDownEvent(KeyEvent.KEYCODE_2))
            assertEquals("a", editable.toString())

            // Pressing '#' cycles LOWER -> UPPER
            engine.handleKeyEvent(KeyEvent.KEYCODE_POUND, createDownEvent(KeyEvent.KEYCODE_POUND))
            assertEquals(InputMode.UPPER, engine.currentMode)
            org.mockito.Mockito.verify(modeIndicator).text = "[#] ABC"
        }
    }
}
