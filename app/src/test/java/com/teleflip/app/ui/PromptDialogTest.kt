package com.teleflip.app.ui

import android.util.TypedValue
import android.view.KeyEvent
import android.view.View
import android.widget.Button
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
}
