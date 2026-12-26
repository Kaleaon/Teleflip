package com.teleflip.app.ui

import android.view.KeyEvent
import android.widget.EditText
import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.input.KeypadInputEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`

class ConversationKeypadSoftkeyFlowTest {
    private lateinit var activity: AppCompatActivity
    private lateinit var etComposeInput: EditText
    private lateinit var composeInputEngine: KeypadInputEngine
    private lateinit var softkeyManager: SoftkeyManager

    private var captureMode: AudioCaptureMode = AudioCaptureMode.NONE
    private var toggleCalls = 0
    private var toggleResult = false
    private var quickReactCalls = 0
    private var quickReactResult = false
    private val seekDeltas = mutableListOf<Int>()
    private var seekResult = false

    private lateinit var flow: ConversationKeypadSoftkeyFlow

    @Before
    fun setUp() {
        activity = mock(AppCompatActivity::class.java)
        etComposeInput = mock(EditText::class.java)
        composeInputEngine = mock(KeypadInputEngine::class.java)
        softkeyManager = mock(SoftkeyManager::class.java)

        `when`(etComposeInput.isShown).thenReturn(true)
        `when`(etComposeInput.hasFocus()).thenReturn(false)
        `when`(composeInputEngine.handleKeyEvent(anyInt(), anyKotlin())).thenReturn(true)

        flow =
            ConversationKeypadSoftkeyFlow(
                activity = activity,
                state =
                    ConversationKeypadState(
                        audioCaptureMode = { captureMode },
                        etComposeInput = { etComposeInput },
                        composeInputEngine = { composeInputEngine },
                        inlineDrawerVisible = { false },
                        replyOrEditActive = { false },
                    ),
                actions =
                    ConversationKeypadActions(
                        seekFocusedVoiceMessage = { delta ->
                            seekDeltas.add(delta)
                            seekResult
                        },
                        softkeyManager = { softkeyManager },
                        showAttachMenu = {},
                        dispatchOutbound = {},
                        jumpToQuotedMessage = { false },
                        handleTranscribeVoiceMessage = {},
                        showReactionPickerDialog = {},
                        showMessageOptionsMenu = {},
                        toggleFocusedVoiceMessage = {
                            toggleCalls++
                            toggleResult
                        },
                        quickReactFocusedMessage = {
                            quickReactCalls++
                            quickReactResult
                        },
                    ),
            )
    }

    private fun keyEvent(
        action: Int,
        keyCode: Int,
        repeatCount: Int = 0,
    ): KeyEvent {
        val event = mock(KeyEvent::class.java)
        `when`(event.action).thenReturn(action)
        `when`(event.keyCode).thenReturn(keyCode)
        `when`(event.repeatCount).thenReturn(repeatCount)
        return event
    }

    @Test
    fun keypadFiveTogglesPlaybackWhenComposeUnfocusedAndSwallowsRepeatAndUp() {
        toggleResult = true

        assertTrue(flow.handleConversationKeypadEvent(KeyEvent.KEYCODE_5, keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_5)))
        assertEquals(1, toggleCalls)

        // Held repeat does not double-toggle or leak into compose.
        assertTrue(
            flow.handleConversationKeypadEvent(
                KeyEvent.KEYCODE_5,
                keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_5, repeatCount = 1),
            ),
        )
        assertEquals(1, toggleCalls)

        // Matching ACTION_UP is consumed without reaching compose.
        assertTrue(flow.handleConversationKeypadEvent(KeyEvent.KEYCODE_5, keyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_5)))
        verify(etComposeInput, never()).requestFocus()
        verify(composeInputEngine, never()).handleKeyEvent(anyInt(), anyKotlin())
    }

    @Test
    fun keypadFiveDoesNotInterceptWhenComposeHasFocus() {
        `when`(etComposeInput.hasFocus()).thenReturn(true)
        toggleResult = true

        val down = keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_5)
        assertTrue(flow.handleConversationKeypadEvent(KeyEvent.KEYCODE_5, down))
        assertEquals(0, toggleCalls)
        verify(composeInputEngine).handleKeyEvent(KeyEvent.KEYCODE_5, down)
    }

    @Test
    fun keypadFiveIgnoredDuringAudioCaptureMode() {
        captureMode = AudioCaptureMode.VOICE_RECORDING
        toggleResult = true

        assertTrue(flow.handleConversationKeypadEvent(KeyEvent.KEYCODE_5, keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_5)))
        assertEquals(0, toggleCalls)
        verify(composeInputEngine, never()).handleKeyEvent(anyInt(), anyKotlin())
    }

    @Test
    fun keypadFiveFallsThroughToComposeWhenNoVoiceNoteActive() {
        toggleResult = false

        val down = keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_5)
        assertTrue(flow.handleConversationKeypadEvent(KeyEvent.KEYCODE_5, down))
        assertEquals(1, toggleCalls)
        verify(etComposeInput).requestFocus()
        verify(composeInputEngine).handleKeyEvent(KeyEvent.KEYCODE_5, down)
    }

    @Test
    fun keypadFourAndSixSeekWithoutTriggeringToggle() {
        seekResult = true

        assertTrue(flow.handleConversationKeypadEvent(KeyEvent.KEYCODE_4, keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_4)))
        assertTrue(flow.handleConversationKeypadEvent(KeyEvent.KEYCODE_4, keyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_4)))
        assertTrue(flow.handleConversationKeypadEvent(KeyEvent.KEYCODE_6, keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_6)))
        assertTrue(flow.handleConversationKeypadEvent(KeyEvent.KEYCODE_6, keyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_6)))

        assertEquals(listOf(-5000, 5000), seekDeltas)
        assertEquals(0, toggleCalls)
        verify(composeInputEngine, never()).handleKeyEvent(anyInt(), anyKotlin())
        assertFalse(flow.handleConversationKeypadEvent(KeyEvent.KEYCODE_MENU, keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MENU)))
    }

    @Test
    fun starKeyQuickReactsWhenComposeUnfocusedAndSwallowsRepeatAndUp() {
        quickReactResult = true

        assertTrue(flow.handleConversationKeypadEvent(KeyEvent.KEYCODE_STAR, keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)))
        assertEquals(1, quickReactCalls)

        // Held repeat does not double-toggle or leak into compose.
        assertTrue(
            flow.handleConversationKeypadEvent(
                KeyEvent.KEYCODE_STAR,
                keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR, repeatCount = 1),
            ),
        )
        assertEquals(1, quickReactCalls)

        // Matching ACTION_UP is consumed without focusing compose or opening symbol picker.
        assertTrue(flow.handleConversationKeypadEvent(KeyEvent.KEYCODE_STAR, keyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_STAR)))
        verify(etComposeInput, never()).requestFocus()
        verify(composeInputEngine, never()).handleKeyEvent(anyInt(), anyKotlin())
    }

    @Test
    fun starKeyFallsThroughToComposeWhenComposeHasFocus() {
        `when`(etComposeInput.hasFocus()).thenReturn(true)
        quickReactResult = true

        val down = keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)
        assertTrue(flow.handleConversationKeypadEvent(KeyEvent.KEYCODE_STAR, down))
        assertEquals(0, quickReactCalls)
        verify(composeInputEngine).handleKeyEvent(KeyEvent.KEYCODE_STAR, down)
    }

    @Test
    fun starKeyFallsThroughToComposeWhenNoMessageFocused() {
        quickReactResult = false

        val down = keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)
        assertTrue(flow.handleConversationKeypadEvent(KeyEvent.KEYCODE_STAR, down))
        assertEquals(1, quickReactCalls)
        verify(etComposeInput).requestFocus()
        verify(composeInputEngine).handleKeyEvent(KeyEvent.KEYCODE_STAR, down)
    }

    @Test
    fun starKeyIgnoredDuringAudioCaptureMode() {
        captureMode = AudioCaptureMode.VOICE_RECORDING
        quickReactResult = true

        assertTrue(flow.handleConversationKeypadEvent(KeyEvent.KEYCODE_STAR, keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)))
        assertEquals(0, quickReactCalls)
        verify(composeInputEngine, never()).handleKeyEvent(anyInt(), anyKotlin())
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> anyKotlin(): T {
        any<T>()
        return null as T
    }
}
