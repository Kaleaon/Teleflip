package com.teleflip.app.ui

import android.view.KeyEvent
import android.view.View
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentCaptor
import org.mockito.Mockito.mock
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`

class SoftkeyManagerTest {
    private lateinit var tvLeft: TextView
    private lateinit var tvCenter: TextView
    private lateinit var tvRight: TextView
    private lateinit var softkeyManager: SoftkeyManager

    @Before
    fun setUp() {
        tvLeft = mock(TextView::class.java)
        tvCenter = mock(TextView::class.java)
        tvRight = mock(TextView::class.java)
        softkeyManager = SoftkeyManager(tvLeft, tvCenter, tvRight)
    }

    @Test
    fun testUpdateSetsTextAndContentDescription() {
        softkeyManager.update(
            left = "Options",
            center = "Open",
            right = "Back",
        )

        verify(tvLeft).text = "Options"
        verify(tvCenter).text = "Open"
        verify(tvRight).text = "Back"

        val leftDescCaptor = ArgumentCaptor.forClass(CharSequence::class.java)
        verify(tvLeft).contentDescription = leftDescCaptor.capture()
        assertEquals("Options softkey", leftDescCaptor.value.toString())

        val centerDescCaptor = ArgumentCaptor.forClass(CharSequence::class.java)
        verify(tvCenter).contentDescription = centerDescCaptor.capture()
        assertEquals("Open softkey", centerDescCaptor.value.toString())

        val rightDescCaptor = ArgumentCaptor.forClass(CharSequence::class.java)
        verify(tvRight).contentDescription = rightDescCaptor.capture()
        assertEquals("Back softkey", rightDescCaptor.value.toString())
    }

    @Test
    fun testUpdateEmptyLabelsSetsEmptyContentDescription() {
        softkeyManager.update(
            left = "",
            center = "",
            right = "",
        )

        val leftDescCaptor = ArgumentCaptor.forClass(CharSequence::class.java)
        verify(tvLeft).contentDescription = leftDescCaptor.capture()
        assertEquals("", leftDescCaptor.value.toString())
    }

    @Test
    fun testHandleKeyEventSoftLeft() {
        var leftClicked = false
        softkeyManager.update(
            left = "Options",
            onLeft = { leftClicked = true },
        )

        val event = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT)
        val handled = softkeyManager.handleKeyEvent(KeyEvent.KEYCODE_SOFT_LEFT, event)

        assertTrue(handled)
        assertTrue(leftClicked)
    }

    @Test
    fun testHandleKeyEventSoftRight() {
        var rightClicked = false
        softkeyManager.update(
            right = "Back",
            onRight = { rightClicked = true },
        )

        val event = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT)
        val handled = softkeyManager.handleKeyEvent(KeyEvent.KEYCODE_SOFT_RIGHT, event)

        assertTrue(handled)
        assertTrue(rightClicked)
    }

    @Test
    fun testHandleKeyEventCenter() {
        var centerClicked = false
        softkeyManager.update(
            center = "Open",
            onCenter = { centerClicked = true },
        )

        val event = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)
        val handled = softkeyManager.handleKeyEvent(KeyEvent.KEYCODE_DPAD_CENTER, event)

        assertTrue(handled)
        assertTrue(centerClicked)
    }

    @Test
    fun testRightOverrideSupersedesAndRestoresBaseRightSoftkey() {
        var baseRightClicked = false
        var overrideClicked = false
        softkeyManager.update(
            left = "Options",
            center = "Open",
            right = "Exit",
            onRight = { baseRightClicked = true },
        )

        softkeyManager.setRightOverride("Undo (5s)") { overrideClicked = true }
        verify(tvRight).text = "Undo (5s)"

        val event = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT)
        assertTrue(softkeyManager.handleKeyEvent(KeyEvent.KEYCODE_SOFT_RIGHT, event))
        assertTrue(overrideClicked)
        assertTrue(!baseRightClicked)

        softkeyManager.clearRightOverride()
        assertTrue(softkeyManager.handleKeyEvent(KeyEvent.KEYCODE_SOFT_RIGHT, event))
        assertTrue(baseRightClicked)
    }

    @Test
    fun testLeftOverrideSupersedesAndRestoresBaseLeftSoftkey() {
        var baseLeftClicked = false
        var overrideClicked = false
        softkeyManager.update(
            left = "Options",
            center = "Open",
            right = "Exit",
            onLeft = { baseLeftClicked = true },
        )

        softkeyManager.setLeftOverride("Confirm") { overrideClicked = true }
        verify(tvLeft).text = "Confirm"

        val event = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT)
        assertTrue(softkeyManager.handleKeyEvent(KeyEvent.KEYCODE_SOFT_LEFT, event))
        assertTrue(overrideClicked)
        assertFalse(baseLeftClicked)

        softkeyManager.clearLeftOverride()
        assertTrue(softkeyManager.handleKeyEvent(KeyEvent.KEYCODE_SOFT_LEFT, event))
        assertTrue(baseLeftClicked)
    }

    @Test
    fun testClearRightOverrideRestoresBaseRightUpdatedDuringOverride() {
        var clearClicks = 0
        var undoClicks = 0
        softkeyManager.update(
            right = "Exit",
            onRight = {},
        )
        softkeyManager.setRightOverride("Undo (5s)") { undoClicks++ }

        softkeyManager.update(
            left = "Forgot",
            center = "",
            right = "Clear",
            onRight = { clearClicks++ },
        )
        verify(tvRight, times(2)).text = "Undo (5s)"

        softkeyManager.clearRightOverride()
        verify(tvRight).text = "Clear"

        val event = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT)
        assertTrue(softkeyManager.handleKeyEvent(KeyEvent.KEYCODE_SOFT_RIGHT, event))
        assertEquals(1, clearClicks)
        assertEquals(0, undoClicks)
    }

    private fun mockKeyEvent(
        action: Int,
        keyCode: Int,
        repeatCount: Int = 0,
    ): KeyEvent =
        mock(KeyEvent::class.java).apply {
            `when`(this.action).thenReturn(action)
            `when`(this.keyCode).thenReturn(keyCode)
            `when`(this.repeatCount).thenReturn(repeatCount)
        }

    @Test
    fun testBoundSoftkeysIgnoreRepeatsAndSwallowActionUp() {
        var leftCount = 0
        var centerCount = 0
        var rightCount = 0
        softkeyManager.update(
            left = "Menu",
            center = "Open",
            right = "Back",
            onLeft = { leftCount++ },
            onCenter = { centerCount++ },
            onRight = { rightCount++ },
        )

        val keys =
            listOf(
                KeyEvent.KEYCODE_SOFT_LEFT,
                KeyEvent.KEYCODE_SOFT_RIGHT,
                KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.KEYCODE_CALL,
            )
        for (code in keys) {
            assertTrue(softkeyManager.handleKeyEvent(code, mockKeyEvent(KeyEvent.ACTION_DOWN, code, 0)))
            assertTrue(softkeyManager.handleKeyEvent(code, mockKeyEvent(KeyEvent.ACTION_DOWN, code, 1)))
            assertTrue(softkeyManager.handleKeyEvent(code, mockKeyEvent(KeyEvent.ACTION_UP, code, 0)))
        }

        assertEquals(1, leftCount)
        assertEquals(1, rightCount)
        assertEquals(2, centerCount) // 1 from DPAD_CENTER + 1 from KEYCODE_CALL
    }

    @Test
    fun testUnboundSoftLeftSoftRightAndCallAreSwallowed() {
        softkeyManager.update(left = "", center = "", right = "", onLeft = null, onCenter = null, onRight = null)

        val unboundHardwareKeys =
            listOf(
                KeyEvent.KEYCODE_SOFT_LEFT,
                KeyEvent.KEYCODE_MENU,
                132,
                KeyEvent.KEYCODE_SOFT_RIGHT,
                61,
                229,
                KeyEvent.KEYCODE_CALL,
            )
        for (code in unboundHardwareKeys) {
            assertTrue("Expected DOWN consumed for $code", softkeyManager.handleKeyEvent(code, mockKeyEvent(KeyEvent.ACTION_DOWN, code, 0)))
            assertTrue("Expected repeat consumed for $code", softkeyManager.handleKeyEvent(code, mockKeyEvent(KeyEvent.ACTION_DOWN, code, 1)))
            assertTrue("Expected UP consumed for $code", softkeyManager.handleKeyEvent(code, mockKeyEvent(KeyEvent.ACTION_UP, code, 0)))
        }
    }

    @Test
    fun testUnboundCenterReturnsFalseSoFocusedViewsStillReceiveClicks() {
        softkeyManager.update(left = "Menu", center = "", right = "Back", onCenter = null)

        for (code in listOf(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER)) {
            assertFalse(softkeyManager.handleKeyEvent(code, mockKeyEvent(KeyEvent.ACTION_DOWN, code, 0)))
            assertFalse(softkeyManager.handleKeyEvent(code, mockKeyEvent(KeyEvent.ACTION_DOWN, code, 1)))
            assertFalse(softkeyManager.handleKeyEvent(code, mockKeyEvent(KeyEvent.ACTION_UP, code, 0)))
        }
    }

    @Test
    fun testTouchClickListenersRemainFunctional() {
        var leftClicks = 0
        var centerClicks = 0
        var rightClicks = 0
        softkeyManager.update(
            left = "Menu",
            center = "OK",
            right = "Back",
            onLeft = { leftClicks++ },
            onCenter = { centerClicks++ },
            onRight = { rightClicks++ },
        )

        val leftCaptor = ArgumentCaptor.forClass(View.OnClickListener::class.java)
        val centerCaptor = ArgumentCaptor.forClass(View.OnClickListener::class.java)
        val rightCaptor = ArgumentCaptor.forClass(View.OnClickListener::class.java)
        verify(tvLeft).setOnClickListener(leftCaptor.capture())
        verify(tvCenter).setOnClickListener(centerCaptor.capture())
        verify(tvRight).setOnClickListener(rightCaptor.capture())

        leftCaptor.value.onClick(tvLeft)
        centerCaptor.value.onClick(tvCenter)
        rightCaptor.value.onClick(tvRight)

        assertEquals(1, leftClicks)
        assertEquals(1, centerClicks)
        assertEquals(1, rightClicks)
    }

    @Test(expected = IllegalArgumentException::class)
    fun testStrictLabelLengthRejectsLongLeftLabelInDebug() {
        softkeyManager.enforceMaxLabelLength = true
        softkeyManager.update(left = "Log Out & Reset", center = "Select", right = "Cancel")
    }

    @Test(expected = IllegalArgumentException::class)
    fun testStrictLabelLengthRejectsLongCenterLabelInDebug() {
        softkeyManager.enforceMaxLabelLength = true
        softkeyManager.update(left = "", center = "123456789", right = "Cancel")
    }

    @Test(expected = IllegalArgumentException::class)
    fun testStrictLabelLengthRejectsLongRightLabelInDebug() {
        softkeyManager.enforceMaxLabelLength = true
        softkeyManager.update(left = "", center = "Select", right = "123456789")
    }

    @Test
    fun testStrictLabelLengthAllowsUpToEightCharacters() {
        softkeyManager.enforceMaxLabelLength = true
        softkeyManager.update(left = "12345678", center = "Select", right = "Cancel")
        verify(tvLeft).text = "12345678"
        verify(tvCenter).text = "Select"
        verify(tvRight).text = "Cancel"
    }
}
