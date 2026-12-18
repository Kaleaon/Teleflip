package com.teleflip.app.ui

import android.util.TypedValue
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.shadows.ShadowLooper
import java.io.File

@RunWith(AndroidJUnit4::class)
class PromptDialogTest {
    private lateinit var activity: AppCompatActivity

    @Before
    fun setUp() {
        activity = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume().get()
        activity.setTheme(R.style.Theme_TeleFlip)
    }

    @Test
    fun singleButtonNoticeShowsOnlyPositiveAndHandlesSoftkeysAndTouch() {
        var confirmed = false
        val dialog =
            PromptDialog(
                activity,
                PromptSpec(
                    title = "Notice",
                    message = "All done.",
                    positive = PromptAction("OK") { confirmed = true },
                ),
            )
        dialog.show()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val btnPositive = dialog.findViewById<Button>(R.id.btn_prompt_positive)
        val btnNeutral = dialog.findViewById<Button>(R.id.btn_prompt_neutral)
        val btnNegative = dialog.findViewById<Button>(R.id.btn_prompt_negative)

        assertEquals(View.VISIBLE, btnPositive.visibility)
        assertEquals(View.GONE, btnNeutral.visibility)
        assertEquals(View.GONE, btnNegative.visibility)
        assertEquals("OK", dialog.findViewById<TextView>(R.id.tv_softkey_left).text.toString())
        assertEquals("OK", dialog.findViewById<TextView>(R.id.tv_softkey_center).text.toString())
        assertEquals("Back", dialog.findViewById<TextView>(R.id.tv_softkey_right).text.toString())

        btnPositive.performClick()
        assertTrue(confirmed)
        assertFalse(dialog.isShowing)
    }

    @Test
    fun twoButtonConfirmationSupportsLskCenterRskBackAndTouch() {
        var positiveCount = 0
        var cancelCount = 0

        val dialogLsk =
            PromptDialog(
                activity,
                PromptSpec(
                    title = "Confirm",
                    message = "Proceed?",
                    positive = PromptAction("Continue") { positiveCount++ },
                    negative = PromptAction("Cancel") { cancelCount++ },
                ),
            )
        dialogLsk.show()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        dialogLsk.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT))
        assertEquals(1, positiveCount)
        assertFalse(dialogLsk.isShowing)

        val dialogCenter =
            PromptDialog(
                activity,
                PromptSpec(
                    title = "Confirm",
                    message = "Proceed?",
                    positive = PromptAction("Continue") { positiveCount++ },
                    negative = PromptAction("Cancel") { cancelCount++ },
                ),
            )
        dialogCenter.show()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        dialogCenter.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
        assertEquals(2, positiveCount)
        assertFalse(dialogCenter.isShowing)

        val dialogRsk =
            PromptDialog(
                activity,
                PromptSpec(
                    title = "Confirm",
                    message = "Proceed?",
                    positive = PromptAction("Continue") { positiveCount++ },
                    negative = PromptAction("Cancel") { cancelCount++ },
                    onCancel = { cancelCount++ },
                ),
            )
        dialogRsk.show()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        dialogRsk.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT))
        assertEquals(1, cancelCount)
        assertFalse(dialogRsk.isShowing)

        val dialogBack =
            PromptDialog(
                activity,
                PromptSpec(
                    title = "Confirm",
                    message = "Proceed?",
                    positive = PromptAction("Continue") { positiveCount++ },
                    negative = PromptAction("Cancel"),
                    onCancel = { cancelCount++ },
                ),
            )
        dialogBack.show()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        dialogBack.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK))
        assertEquals(2, cancelCount)
        assertFalse(dialogBack.isShowing)
    }

    @Test
    fun vendorSoftLeftAndSoftRightKeycodesTriggerExpectedActions() {
        for (keyCode in listOf(132, 60, 228)) {
            var confirmed = false
            val dialog =
                PromptDialog(
                    activity,
                    PromptSpec(
                        title = "Vendor LSK $keyCode",
                        message = "Confirm action",
                        positive = PromptAction("Accept") { confirmed = true },
                        negative = PromptAction("Cancel"),
                    ),
                )
            dialog.show()
            ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

            dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            assertTrue("Vendor LSK keycode $keyCode should trigger positive action", confirmed)
            assertFalse("Dialog should dismiss on vendor LSK $keyCode", dialog.isShowing)
        }

        for (keyCode in listOf(229, 230, 61, 158)) {
            var cancelled = false
            val dialog =
                PromptDialog(
                    activity,
                    PromptSpec(
                        title = "Vendor RSK $keyCode",
                        message = "Cancel action",
                        positive = PromptAction("Accept"),
                        negative = PromptAction("Cancel"),
                        onCancel = { cancelled = true },
                    ),
                )
            dialog.show()
            ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

            dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            assertTrue("Vendor RSK keycode $keyCode should trigger cancel action", cancelled)
            assertFalse("Dialog should dismiss on vendor RSK $keyCode", dialog.isShowing)
        }
    }

    @Test
    fun destructivePromptFocusesCancelAndStylesPositiveWithErrorColor() {
        var confirmed = false
        var cancelled = false
        val dialog =
            PromptDialog(
                activity,
                PromptSpec(
                    title = "Reset Account?",
                    message = "This cannot be undone.",
                    positive = PromptAction("Reset Account") { confirmed = true },
                    negative = PromptAction("Cancel"),
                    destructive = true,
                    onCancel = { cancelled = true },
                ),
            )
        dialog.show()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val btnPositive = dialog.findViewById<Button>(R.id.btn_prompt_positive)
        val btnNegative = dialog.findViewById<Button>(R.id.btn_prompt_negative)
        assertNotNull(btnPositive)
        assertNotNull(btnNegative)
        assertTrue("Destructive prompt must place initial focus on Cancel", btnNegative.hasFocus())
        assertEquals("", dialog.findViewById<TextView>(R.id.tv_softkey_left).text.toString())

        val expectedErrorColor = TypedValue()
        assertTrue(activity.theme.resolveAttribute(R.attr.tfTextError, expectedErrorColor, true))
        assertEquals(expectedErrorColor.data, btnPositive.currentTextColor)

        // Pressing Center while Cancel is focused cancels safely without executing destructive action.
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
        assertTrue(cancelled)
        assertFalse(confirmed)
        assertFalse(dialog.isShowing)
    }

    @Test
    fun softkeyBarTouchClicksWorkWithoutPhysicalKeys() {
        var confirmed = false
        val dialog =
            PromptDialog(
                activity,
                PromptSpec(
                    title = "Touch test",
                    message = "Tap softkey",
                    positive = PromptAction("Confirm") { confirmed = true },
                    negative = PromptAction("Cancel"),
                ),
            )
        dialog.show()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        dialog.findViewById<TextView>(R.id.tv_softkey_left).performClick()
        assertTrue(confirmed)
        assertFalse(dialog.isShowing)
    }

    @Test
    fun noRawAlertDialogRemainsInMainSources() {
        val candidates =
            listOf(
                File("app/src/main/java/com/teleflip/app"),
                File("../app/src/main/java/com/teleflip/app"),
                File("src/main/java/com/teleflip/app"),
            )
        val sourceRoot = candidates.firstOrNull { it.exists() && it.isDirectory }
        assertNotNull("Could not locate main source directory", sourceRoot)

        val offenders = mutableListOf<String>()
        sourceRoot!!.walkTopDown().filter { it.isFile && it.extension == "kt" }.forEach { file ->
            file.readLines().forEachIndexed { idx, line ->
                if (line.contains("AlertDialog")) {
                    offenders.add("${file.path}:${idx + 1}: ${line.trim()}")
                }
            }
        }
        assertTrue(
            "Found raw AlertDialog references in main sources:\n${offenders.joinToString("\n")}",
            offenders.isEmpty(),
        )
    }

    @Test
    fun multiButtonOverflowingPromptScrollsBodyWithDpadUpAndDownAndReturnsFocusAtBottom() {
        var negativeClicked = false
        val longMessage = (1..25).joinToString("\n") { "Story caption line $it with extra detail for scrolling." }
        val dialog =
            PromptDialog(
                activity,
                PromptSpec(
                    title = "Story Caption",
                    message = longMessage,
                    positive = PromptAction("Next"),
                    negative = PromptAction("Close") { negativeClicked = true },
                ),
            )
        dialog.show()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val scrollBody = dialog.findViewById<ScrollView>(R.id.scroll_prompt_body)
        val tvMessage = dialog.findViewById<TextView>(R.id.tv_prompt_message)
        val btnPositive = dialog.findViewById<Button>(R.id.btn_prompt_positive)
        val btnNegative = dialog.findViewById<Button>(R.id.btn_prompt_negative)

        assertNotNull(scrollBody)
        assertTrue(scrollBody.isFocusable)
        assertTrue(scrollBody.isFocusableInTouchMode)
        assertEquals(ViewGroup.FOCUS_BLOCK_DESCENDANTS, scrollBody.descendantFocusability)
        assertNotNull(scrollBody.background)
        assertFalse(tvMessage.isFocusable)

        scrollBody.layout(0, 0, 240, 180)
        tvMessage.layout(0, 0, 240, 600)
        assertTrue("Initial focus should start on top positive button", btnPositive.isFocused)

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        assertTrue("D-pad Up from top button should focus overflowing body", scrollBody.isFocused)
        assertEquals(0, scrollBody.scrollY)

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        ShadowLooper.idleMainLooper()
        val scrolledDownY = scrollBody.scrollY
        assertTrue("Expected scroll_prompt_body to scroll down", scrolledDownY > 0)
        assertTrue("Focus should remain on scroll_prompt_body while scrolling", scrollBody.isFocused)

        scrollBody.scrollTo(0, 220)
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        ShadowLooper.idleMainLooper()
        assertTrue("Expected scroll_prompt_body to scroll up", scrollBody.scrollY < 220)
        assertTrue(scrollBody.isFocused)

        val maxScroll = tvMessage.height - (scrollBody.height - scrollBody.paddingTop - scrollBody.paddingBottom)
        scrollBody.scrollTo(0, maxScroll)
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        assertTrue("D-pad Down at bottom should return focus to top button", btnPositive.isFocused)

        btnNegative.performClick()
        assertTrue(negativeClicked)
        assertFalse(dialog.isShowing)
    }

    @Test
    fun shortMultiButtonPromptKeepsClosedButtonRingDestructiveFocusAndHorizontalStepping() {
        val shortDialog =
            PromptDialog(
                activity,
                PromptSpec(
                    title = "Confirm",
                    message = "Short prompt.",
                    positive = PromptAction("Yes"),
                    negative = PromptAction("No"),
                ),
            )
        shortDialog.show()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val shortScroll = shortDialog.findViewById<ScrollView>(R.id.scroll_prompt_body)
        val shortMessage = shortDialog.findViewById<TextView>(R.id.tv_prompt_message)
        val shortPositive = shortDialog.findViewById<Button>(R.id.btn_prompt_positive)
        val shortNegative = shortDialog.findViewById<Button>(R.id.btn_prompt_negative)
        shortScroll.layout(0, 0, 240, 200)
        shortMessage.layout(0, 0, 240, 80)

        assertEquals(shortNegative.id, shortPositive.nextFocusUpId)
        assertEquals(shortNegative.id, shortPositive.nextFocusDownId)
        assertEquals(shortPositive.id, shortNegative.nextFocusUpId)
        assertEquals(shortPositive.id, shortNegative.nextFocusDownId)
        assertTrue(shortPositive.isFocused)

        shortDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP))
        assertFalse("Short prompt body should not take focus on D-pad Up", shortScroll.isFocused)
        shortDialog.dismiss()

        val destructiveDialog =
            PromptDialog(
                activity,
                PromptSpec(
                    title = "Delete Chat?",
                    message = "Long warning.\n".repeat(20),
                    positive = PromptAction("Delete"),
                    negative = PromptAction("Cancel"),
                    destructive = true,
                ),
            )
        destructiveDialog.show()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val destructiveScroll = destructiveDialog.findViewById<ScrollView>(R.id.scroll_prompt_body)
        val destructiveMessage = destructiveDialog.findViewById<TextView>(R.id.tv_prompt_message)
        val destructiveNegative = destructiveDialog.findViewById<Button>(R.id.btn_prompt_negative)
        destructiveScroll.layout(0, 0, 240, 180)
        destructiveMessage.layout(0, 0, 240, 500)
        assertTrue("Destructive prompt must still focus Cancel first", destructiveNegative.isFocused)
        destructiveDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP))
        assertFalse("D-pad Up from bottom Cancel button should not jump straight to body", destructiveScroll.isFocused)
        destructiveDialog.dismiss()

        var steppedLeft = 0
        var steppedRight = 0
        val steppingDialog =
            PromptDialog(
                activity,
                PromptSpec(
                    title = "Story 2/3",
                    message = "Caption line\n".repeat(25),
                    positive = PromptAction("Next"),
                    neutral = PromptAction("Previous"),
                    negative = PromptAction("Back"),
                    onStepLeft = {
                        steppedLeft++
                        false
                    },
                    onStepRight = {
                        steppedRight++
                        false
                    },
                ),
            )
        steppingDialog.show()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val steppingScroll = steppingDialog.findViewById<ScrollView>(R.id.scroll_prompt_body)
        val steppingMessage = steppingDialog.findViewById<TextView>(R.id.tv_prompt_message)
        steppingScroll.layout(0, 0, 240, 180)
        steppingMessage.layout(0, 0, 240, 600)

        assertTrue(steppingDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        assertTrue(steppingScroll.isFocused)
        assertTrue(steppingDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT)))
        assertTrue(steppingDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)))
        assertEquals(1, steppedLeft)
        assertEquals(1, steppedRight)
        steppingDialog.dismiss()
    }

    @Test
    fun steppingPromptSyncsCenterLabelWithFocusedButtonAndBodyScroll() {
        var positiveClicks = 0
        var neutralClicks = 0
        val dialog =
            PromptDialog(
                activity,
                PromptSpec(
                    title = "Story 2/3",
                    message = "Long caption line\n".repeat(25),
                    positive = PromptAction("Next ▶") { positiveClicks++ },
                    neutral = PromptAction("◀ Previous") { neutralClicks++ },
                    negative = PromptAction("Back"),
                    onStepLeft = { false },
                    onStepRight = { false },
                    onMenu = {},
                ),
            )
        dialog.show()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val tvLeft = dialog.findViewById<TextView>(R.id.tv_softkey_left)
        val tvCenter = dialog.findViewById<TextView>(R.id.tv_softkey_center)
        val btnPositive = dialog.findViewById<Button>(R.id.btn_prompt_positive)
        val btnNeutral = dialog.findViewById<Button>(R.id.btn_prompt_neutral)
        val btnNegative = dialog.findViewById<Button>(R.id.btn_prompt_negative)
        val scrollBody = dialog.findViewById<ScrollView>(R.id.scroll_prompt_body)
        val tvMessage = dialog.findViewById<TextView>(R.id.tv_prompt_message)
        scrollBody.layout(0, 0, 240, 180)
        tvMessage.layout(0, 0, 240, 600)

        assertEquals("Actions", tvLeft.text.toString())
        assertTrue(btnPositive.isFocused)
        assertEquals("Next ▶", tvCenter.text.toString())

        assertTrue(btnNeutral.requestFocus())
        assertEquals("◀ Previous", tvCenter.text.toString())

        assertTrue(btnNegative.requestFocus())
        assertEquals("Back", tvCenter.text.toString())

        // Focusing scroll_prompt_body falls back to defaultFocusButton() ("Next ▶").
        assertTrue(scrollBody.requestFocus())
        assertEquals("Next ▶", tvCenter.text.toString())

        // Pressing Center while scroll_prompt_body is focused invokes the matching fallback target.
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
        assertEquals(1, positiveClicks)
        assertEquals(0, neutralClicks)
        assertFalse(dialog.isShowing)

        // Pressing Center while neutral button is focused invokes neutral action.
        val dialogNeutral =
            PromptDialog(
                activity,
                PromptSpec(
                    title = "Story 2/3",
                    message = "Short caption",
                    positive = PromptAction("Next ▶") { positiveClicks++ },
                    neutral = PromptAction("◀ Previous") { neutralClicks++ },
                    negative = PromptAction("Back"),
                    onStepLeft = { false },
                    onStepRight = { false },
                    onMenu = {},
                ),
            )
        dialogNeutral.show()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val neutralBtn = dialogNeutral.findViewById<Button>(R.id.btn_prompt_neutral)
        assertTrue(neutralBtn.requestFocus())
        assertEquals("◀ Previous", dialogNeutral.findViewById<TextView>(R.id.tv_softkey_center).text.toString())
        dialogNeutral.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
        assertEquals(1, neutralClicks)
        assertFalse(dialogNeutral.isShowing)
    }

    @Test
    fun steppingPromptWithoutMenuFallsBackToNeutralOnLeftSoftkey() {
        var neutralClicks = 0
        val dialog =
            PromptDialog(
                activity,
                PromptSpec(
                    title = "Step 2/3",
                    message = "No menu callback.",
                    positive = PromptAction("Next ▶"),
                    neutral = PromptAction("◀ Previous") { neutralClicks++ },
                    negative = PromptAction("Back"),
                    onStepLeft = { false },
                    onStepRight = { false },
                ),
            )
        dialog.show()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        assertEquals("◀ Previous", dialog.findViewById<TextView>(R.id.tv_softkey_left).text.toString())
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT))
        assertEquals(1, neutralClicks)
        assertFalse(dialog.isShowing)
    }

    @Test
    fun steppingPromptRoutesAllLeftSoftkeyCodesToOnMenuWithRepeatAndCompletedGuards() {
        var menuCount = 0
        val dialog =
            PromptDialog(
                activity,
                PromptSpec(
                    title = "Story 2/3",
                    message = "Caption",
                    positive = PromptAction("Next ▶"),
                    neutral = PromptAction("◀ Previous"),
                    negative = PromptAction("Back"),
                    onStepLeft = { false },
                    onStepRight = { false },
                    onMenu = { menuCount++ },
                    menuLabel = "Options",
                ),
            )
        dialog.show()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        assertEquals("Options", dialog.findViewById<TextView>(R.id.tv_softkey_left).text.toString())

        // Repeat key-down events should be ignored by SoftkeyManager.
        dialog.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MENU, 1))
        assertEquals(0, menuCount)

        val lskCodes = listOf(KeyEvent.KEYCODE_SOFT_LEFT, KeyEvent.KEYCODE_MENU, 132, 60, 228)
        lskCodes.forEachIndexed { idx, keyCode ->
            dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            assertEquals("Expected onMenu invocation for keyCode=$keyCode", idx + 1, menuCount)
            assertTrue(dialog.isShowing)
        }

        // Complete the dialog via RSK, then ensure LSK no longer invokes onMenu.
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT))
        assertFalse(dialog.isShowing)
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT))
        assertEquals(lskCodes.size, menuCount)
    }
}
