package com.teleflip.app.ui

import android.app.Application
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [33])
class PollDialogTest {
    private lateinit var context: Application

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        // Robolectric's application context does not carry the manifest
        // theme; without it dialog inflation throws
        // UnsupportedOperationException at show() (CI #2099: all 26
        // tests). Same setTheme every other dialog test does.
        context.setTheme(R.style.Theme_TeleFlip)
    }

    @Test
    fun testPollSubmissionMissingQuestionShowsInlineErrorAndFocusesQuestionInput() {
        val dialog = PollDialog(context, onCreatePoll = { _, _, _ -> })
        dialog.show()

        val btnNext = dialog.findViewById<Button>(R.id.btn_poll_next)
        val tvError = dialog.findViewById<TextView>(R.id.tv_poll_error)
        val etQuestion = dialog.findViewById<LabeledInputView>(R.id.liv_poll_question).editText

        btnNext.performClick()

        assertEquals(View.VISIBLE, tvError.visibility)
        assertEquals("Please enter a poll question", tvError.text.toString())
        assertTrue("et_poll_question should have focus when question is missing", etQuestion.hasFocus())
    }

    @Test
    fun testPollSubmissionMissingOptionsShowsInlineErrorAndFocusesOptionInput() {
        val dialog = PollDialog(context, onCreatePoll = { _, _, _ -> })
        dialog.show()

        val etQuestion = dialog.findViewById<LabeledInputView>(R.id.liv_poll_question).editText
        val btnNext = dialog.findViewById<Button>(R.id.btn_poll_next)
        val tvError = dialog.findViewById<TextView>(R.id.tv_poll_error)
        val etOpt1 = dialog.findViewById<LabeledInputView>(R.id.liv_poll_opt1).editText

        etQuestion.setText("Sample Question")
        btnNext.performClick()

        assertEquals(View.VISIBLE, tvError.visibility)
        assertEquals("Please enter at least 2 poll options", tvError.text.toString())
        assertTrue("et_poll_opt1 should have focus when options are missing", etOpt1.hasFocus())
    }

    @Test
    fun testPollSubmissionValidInputClearsErrorAndSubmits() {
        var createdQuestion = ""
        var createdOptions = emptyList<String>()
        val dialog =
            PollDialog(
                context,
                onCreatePoll = { q, opts, _ ->
                    createdQuestion = q
                    createdOptions = opts
                },
            )
        dialog.show()

        val etQuestion = dialog.findViewById<LabeledInputView>(R.id.liv_poll_question).editText
        val etOpt1 = dialog.findViewById<LabeledInputView>(R.id.liv_poll_opt1).editText
        val etOpt2 = dialog.findViewById<LabeledInputView>(R.id.liv_poll_opt2).editText
        val btnNext = dialog.findViewById<Button>(R.id.btn_poll_next)
        val btnSubmit = dialog.findViewById<Button>(R.id.btn_poll_submit)

        etQuestion.setText("Favorite Color?")
        etOpt1.setText("Red")
        etOpt2.setText("Blue")

        btnNext.performClick()
        btnSubmit.performClick()

        assertEquals("Favorite Color?", createdQuestion)
        assertEquals(listOf("Red", "Blue"), createdOptions)
    }

    @Test
    fun testInitialFocusIsOnQuestion() {
        val dialog = PollDialog(context, onCreatePoll = { _, _, _ -> })
        dialog.show()

        val etQuestion = dialog.findViewById<LabeledInputView>(R.id.liv_poll_question).editText
        assertTrue(etQuestion.isFocused)
    }

    @Test
    fun testKeypadNumberTypingInQuestion() {
        val dialog = PollDialog(context, timeoutMs = 200L, onCreatePoll = { _, _, _ -> })
        dialog.show()

        val etQuestion = dialog.findViewById<LabeledInputView>(R.id.liv_poll_question).editText
        etQuestion.requestFocus()

        // Press '2' once -> "A" (in Default Abc mode, first char of 2 is uppercase)
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_2)))

        assertEquals("A", etQuestion.text.toString())
    }

    @Test
    fun testDpadRightCommitsCharacter() {
        val dialog = PollDialog(context, timeoutMs = 1000L, onCreatePoll = { _, _, _ -> })
        dialog.show()

        val etQuestion = dialog.findViewById<LabeledInputView>(R.id.liv_poll_question).editText
        etQuestion.requestFocus()

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_2)))
        assertEquals("A", etQuestion.text.toString())

        val handled = dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT))
        assertTrue("KEYCODE_DPAD_RIGHT should commit and consume pending multi-tap input", handled)

        // Key '2' again should now append 'a' rather than cycling 'A' to 'b'
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_2)))
        assertEquals("Aa", etQuestion.text.toString())
    }

    @Test
    fun testDismissCommitsCharacterInPollDialog() {
        val dialog = PollDialog(context, onCreatePoll = { _, _, _ -> })
        dialog.show()

        val etQuestion = dialog.findViewById<LabeledInputView>(R.id.liv_poll_question).editText
        etQuestion.requestFocus()

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_2)))
        assertEquals("A", etQuestion.text.toString())

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK)))

        assertEquals("A", etQuestion.text.toString())
    }

    @Test
    fun testOnKeyDownInputKeysConsumedWhenEditTextFocused() {
        val dialog = PollDialog(context, onCreatePoll = { _, _, _ -> })
        dialog.show()

        val etQuestion = dialog.findViewById<LabeledInputView>(R.id.liv_poll_question).editText
        etQuestion.requestFocus()

        assertTrue(
            "KEYCODE_2 ACTION_DOWN should be consumed when EditText is focused",
            dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)),
        )
        assertTrue(
            "KEYCODE_2 ACTION_UP should be consumed when EditText is focused",
            dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_2)),
        )
    }

    @Test
    fun testFocusChangeCommitsCharacter() {
        val dialog = PollDialog(context, onCreatePoll = { _, _, _ -> })
        dialog.show()

        val etQuestion = dialog.findViewById<LabeledInputView>(R.id.liv_poll_question).editText
        val etOpt1 = dialog.findViewById<LabeledInputView>(R.id.liv_poll_opt1).editText

        etQuestion.requestFocus()
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_2)))

        // Text initially contains uncommitted character cycling
        assertEquals("A", etQuestion.text.toString())

        // Move focus to etOpt1
        etOpt1.requestFocus()

        // Active character should be committed upon focus loss
        assertEquals("A", etQuestion.text.toString())
    }

    @Test
    fun testSubmitEmptyQuestionSetsFieldErrorFocusesAndPreservesDialog() {
        var callbackCalled = false
        val dialog = PollDialog(context, onCreatePoll = { _, _, _ -> callbackCalled = true })
        dialog.show()

        val etQuestion = dialog.findViewById<LabeledInputView>(R.id.liv_poll_question).editText
        val btnSubmit = dialog.findViewById<Button>(R.id.btn_poll_submit)

        btnSubmit.performClick()

        assertEquals("Question cannot be empty", etQuestion.error.toString())
        assertTrue("Question field should gain focus on validation failure", etQuestion.isFocused)
        assertTrue("Dialog should remain showing on validation failure", dialog.isShowing)
        assertFalse("onCreatePoll callback should not be invoked when question is empty", callbackCalled)
    }

    @Test
    fun testSubmitFewerThanTwoOptionsSetsFieldErrorFocusesAndPreservesDialog() {
        var callbackCalled = false
        val dialog = PollDialog(context, onCreatePoll = { _, _, _ -> callbackCalled = true })
        dialog.show()

        val etQuestion = dialog.findViewById<LabeledInputView>(R.id.liv_poll_question).editText
        val etOpt1 = dialog.findViewById<LabeledInputView>(R.id.liv_poll_opt1).editText
        val etOpt2 = dialog.findViewById<LabeledInputView>(R.id.liv_poll_opt2).editText
        val btnSubmit = dialog.findViewById<Button>(R.id.btn_poll_submit)

        etQuestion.setText("Valid Question?")

        // Attempt 1: 0 options provided -> etOpt1 should get error and focus
        btnSubmit.performClick()

        assertEquals("At least 2 options required", etOpt1.error.toString())
        assertTrue("Option 1 field should gain focus when option count is invalid", etOpt1.isFocused)
        assertTrue("Dialog should remain showing", dialog.isShowing)
        assertFalse("onCreatePoll should not be invoked", callbackCalled)

        // Attempt 2: Only 1 option provided -> etOpt2 should get error and focus
        etOpt1.setText("Option 1")
        btnSubmit.performClick()

        assertEquals("At least 2 options required", etOpt2.error.toString())
        assertTrue("Option 2 field should gain focus when only 1 option provided", etOpt2.isFocused)
        assertTrue("Dialog should remain showing", dialog.isShowing)
        assertFalse("onCreatePoll should not be invoked", callbackCalled)
    }

    @Test
    fun testSubmitWhitespaceOnlyOptionsTreatedAsEmpty() {
        var callbackCalled = false
        val dialog = PollDialog(context, onCreatePoll = { _, _, _ -> callbackCalled = true })
        dialog.show()

        val etQuestion = dialog.findViewById<LabeledInputView>(R.id.liv_poll_question).editText
        val etOpt1 = dialog.findViewById<LabeledInputView>(R.id.liv_poll_opt1).editText
        val etOpt2 = dialog.findViewById<LabeledInputView>(R.id.liv_poll_opt2).editText
        val btnSubmit = dialog.findViewById<Button>(R.id.btn_poll_submit)

        etQuestion.setText("Question?")
        etOpt1.setText("   ")
        etOpt2.setText("   ")

        btnSubmit.performClick()

        assertEquals("At least 2 options required", etOpt1.error.toString())
        assertTrue(dialog.isShowing)
        assertFalse(callbackCalled)
    }

    @Test
    fun testTypingClearsFieldError() {
        val dialog = PollDialog(context, onCreatePoll = { _, _, _ -> })
        dialog.show()

        val etQuestion = dialog.findViewById<LabeledInputView>(R.id.liv_poll_question).editText
        val btnSubmit = dialog.findViewById<Button>(R.id.btn_poll_submit)

        btnSubmit.performClick()
        assertNotNull(etQuestion.error)

        etQuestion.setText("Updated Question")
        assertNull("Error should be cleared when text is modified", etQuestion.error)
    }

    @Test
    fun testNextEmptyQuestionSetsFieldErrorFocusesAndPreservesStep1() {
        var callbackCalled = false
        val dialog = PollDialog(context, onCreatePoll = { _, _, _ -> callbackCalled = true })
        dialog.show()

        val etQuestion = dialog.findViewById<LabeledInputView>(R.id.liv_poll_question).editText
        val btnNext = dialog.findViewById<Button>(R.id.btn_poll_next)
        val layoutStep1 = dialog.findViewById<LinearLayout>(R.id.layout_step1)

        btnNext.performClick()

        assertEquals("Question cannot be empty", etQuestion.error.toString())
        assertTrue("Question field should gain focus on validation failure", etQuestion.isFocused)
        assertEquals(View.VISIBLE, layoutStep1.visibility)
        assertFalse("onCreatePoll callback should not be invoked when question is empty", callbackCalled)
    }

    @Test
    fun testNextFewerThanTwoOptionsSetsFieldErrorFocusesAndPreservesStep1() {
        var callbackCalled = false
        val dialog = PollDialog(context, onCreatePoll = { _, _, _ -> callbackCalled = true })
        dialog.show()

        val etQuestion = dialog.findViewById<LabeledInputView>(R.id.liv_poll_question).editText
        val etOpt1 = dialog.findViewById<LabeledInputView>(R.id.liv_poll_opt1).editText
        val etOpt2 = dialog.findViewById<LabeledInputView>(R.id.liv_poll_opt2).editText
        val btnNext = dialog.findViewById<Button>(R.id.btn_poll_next)
        val layoutStep1 = dialog.findViewById<LinearLayout>(R.id.layout_step1)

        etQuestion.setText("Valid Question?")

        btnNext.performClick()

        assertEquals("At least 2 options required", etOpt1.error.toString())
        assertTrue("Option 1 field should gain focus when option count is invalid", etOpt1.isFocused)
        assertEquals(View.VISIBLE, layoutStep1.visibility)
        assertFalse("onCreatePoll should not be invoked", callbackCalled)

        etOpt1.setText("Option 1")
        btnNext.performClick()

        assertEquals("At least 2 options required", etOpt2.error.toString())
        assertTrue("Option 2 field should gain focus when only 1 option provided", etOpt2.isFocused)
        assertEquals(View.VISIBLE, layoutStep1.visibility)
        assertFalse("onCreatePoll should not be invoked", callbackCalled)
    }

    @Test
    fun testSubmitValidSubmissionInvokesCallbackAndDismissesDialog() {
        var submittedQuestion = ""
        var submittedOptions = emptyList<String>()
        var submittedAnon = false
        var callbackCalled = false

        val dialog =
            PollDialog(
                context,
                onCreatePoll = { q, opts, anon ->
                    submittedQuestion = q
                    submittedOptions = opts
                    submittedAnon = anon
                    callbackCalled = true
                },
            )
        dialog.show()

        val etQuestion = dialog.findViewById<LabeledInputView>(R.id.liv_poll_question).editText
        val etOpt1 = dialog.findViewById<LabeledInputView>(R.id.liv_poll_opt1).editText
        val etOpt2 = dialog.findViewById<LabeledInputView>(R.id.liv_poll_opt2).editText
        val btnSubmit = dialog.findViewById<Button>(R.id.btn_poll_submit)

        etQuestion.setText("What is your favorite color?")
        etOpt1.setText("Red")
        etOpt2.setText("Blue")

        btnSubmit.performClick()

        assertTrue(callbackCalled)
        assertEquals("What is your favorite color?", submittedQuestion)
        assertEquals(listOf("Red", "Blue"), submittedOptions)
        assertTrue(submittedAnon)
        assertFalse(dialog.isShowing)
    }

    @Test
    fun testStepNavigationAndStatePersistence() {
        val dialog = PollDialog(context, onCreatePoll = { _, _, _ -> })
        dialog.show()

        val layoutStep1 = dialog.findViewById<LinearLayout>(R.id.layout_step1)
        val layoutStep2 = dialog.findViewById<LinearLayout>(R.id.layout_step2)
        val etQuestion = dialog.findViewById<LabeledInputView>(R.id.liv_poll_question).editText
        val etOpt1 = dialog.findViewById<LabeledInputView>(R.id.liv_poll_opt1).editText
        val etOpt2 = dialog.findViewById<LabeledInputView>(R.id.liv_poll_opt2).editText
        val btnNext = dialog.findViewById<Button>(R.id.btn_poll_next)

        // Step 1 initially visible
        assertEquals(View.VISIBLE, layoutStep1.visibility)
        assertEquals(View.GONE, layoutStep2.visibility)

        // Enter input
        etQuestion.setText("Capital of France?")
        etOpt1.setText("London")
        etOpt2.setText("Paris")

        // Click Next
        btnNext.performClick()

        // Now in Step 2
        assertEquals(View.GONE, layoutStep1.visibility)
        assertEquals(View.VISIBLE, layoutStep2.visibility)

        // Click Back
        val btnBack = dialog.findViewById<Button>(R.id.btn_poll_back)
        btnBack.performClick()

        // Returned to Step 1 without losing form state
        assertEquals(View.VISIBLE, layoutStep1.visibility)
        assertEquals(View.GONE, layoutStep2.visibility)
        assertEquals("Capital of France?", etQuestion.text.toString())
        assertEquals("London", etOpt1.text.toString())
        assertEquals("Paris", etOpt2.text.toString())
    }

    @Test
    fun testQuizModeToggleAndOptionSelection() {
        var createdQuestion = ""
        var createdOpts = emptyList<String>()
        var createdQuiz = false
        var createdCorrectIdx = -1
        var createdExp = ""
        var createdAllowAdding = true

        val dialog =
            PollDialog(
                context,
                onCreatePoll = { question, options, _, isQuiz, correctIndex, explanation, _, allowAddingOptions ->
                    createdQuestion = question
                    createdOpts = options
                    createdQuiz = isQuiz
                    createdCorrectIdx = correctIndex
                    createdExp = explanation
                    createdAllowAdding = allowAddingOptions
                },
            )
        dialog.show()

        dialog.findViewById<LabeledInputView>(R.id.liv_poll_question).editText.setText("What is 5 x 5?")
        dialog.findViewById<LabeledInputView>(R.id.liv_poll_opt1).editText.setText("10")
        dialog.findViewById<LabeledInputView>(R.id.liv_poll_opt2).editText.setText("25")
        dialog.findViewById<LabeledInputView>(R.id.liv_poll_opt3).editText.setText("50")

        dialog.findViewById<Button>(R.id.btn_poll_next).performClick()

        val btnModeToggle = dialog.findViewById<Button>(R.id.btn_poll_mode_toggle)
        val layoutQuizSettings = dialog.findViewById<LinearLayout>(R.id.layout_quiz_settings)
        val btnCorrectChoice = dialog.findViewById<Button>(R.id.btn_poll_correct_choice)

        // Toggle Quiz Mode ON
        btnModeToggle.performClick()
        assertEquals(View.VISIBLE, layoutQuizSettings.visibility)

        // Cycle correct answer to index 1 ("25")
        btnCorrectChoice.performClick() // correctOptionIndex becomes 1

        dialog.findViewById<LabeledInputView>(R.id.liv_poll_explanation).editText.setText("5 multiplied by 5 is 25")

        // Submit poll
        dialog.findViewById<Button>(R.id.btn_poll_submit).performClick()

        assertTrue(createdQuestion == "What is 5 x 5?" && createdOpts == listOf("10", "25", "50"))
        assertTrue(createdQuiz && !createdAllowAdding)
        assertEquals(1, createdCorrectIdx)
        assertEquals("5 multiplied by 5 is 25", createdExp)
    }

    @Test
    fun testRegularPollMultipleAnswersSubmission() {
        var createdQuiz = true
        var createdMulti = false

        val dialog =
            PollDialog(
                context,
                onCreatePoll = { _, _, _, isQuiz, _, _, allowsMultipleAnswers, _ ->
                    createdQuiz = isQuiz
                    createdMulti = allowsMultipleAnswers
                },
            )
        dialog.show()

        dialog.findViewById<LabeledInputView>(R.id.liv_poll_question).editText.setText("Which fruits do you like?")
        dialog.findViewById<LabeledInputView>(R.id.liv_poll_opt1).editText.setText("Apple")
        dialog.findViewById<LabeledInputView>(R.id.liv_poll_opt2).editText.setText("Banana")

        dialog.findViewById<Button>(R.id.btn_poll_next).performClick()

        // Toggle Multiple Answers ON
        dialog.findViewById<Button>(R.id.btn_poll_multiple_answers_toggle).performClick()

        // Submit
        dialog.findViewById<Button>(R.id.btn_poll_submit).performClick()

        assertFalse(createdQuiz)
        assertTrue(createdMulti)
    }

    @Test
    fun testStep2BackPressedNavigatesToStep1() {
        val dialog = PollDialog(context, onCreatePoll = { _, _, _ -> })
        dialog.show()

        dialog.findViewById<LabeledInputView>(R.id.liv_poll_question).editText.setText("Test Question")
        dialog.findViewById<LabeledInputView>(R.id.liv_poll_opt1).editText.setText("Opt 1")
        dialog.findViewById<LabeledInputView>(R.id.liv_poll_opt2).editText.setText("Opt 2")

        dialog.findViewById<Button>(R.id.btn_poll_next).performClick()

        val layoutStep1 = dialog.findViewById<LinearLayout>(R.id.layout_step1)
        val layoutStep2 = dialog.findViewById<LinearLayout>(R.id.layout_step2)
        assertEquals(View.VISIBLE, layoutStep2.visibility)

        // Send BACK key event while in Step 2
        val backEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK)
        val handled = dialog.onKeyDown(KeyEvent.KEYCODE_BACK, backEvent)

        assertTrue("Back key should be handled on Step 2", handled)
        assertEquals(View.VISIBLE, layoutStep1.visibility)
        assertEquals(View.GONE, layoutStep2.visibility)
        assertTrue("Dialog should remain showing when navigating back from Step 2", dialog.isShowing)
    }

    @Test
    fun testSoftkeyBarBindingAndLabels() {
        val dialog = PollDialog(context, onCreatePoll = { _, _, _ -> })
        dialog.show()

        val tvLeft = dialog.findViewById<TextView>(R.id.tv_softkey_left)
        val tvCenter = dialog.findViewById<TextView>(R.id.tv_softkey_center)
        val tvRight = dialog.findViewById<TextView>(R.id.tv_softkey_right)

        assertNotNull("LSK view should be bound", tvLeft)
        assertNotNull("Center softkey view should be bound", tvCenter)
        assertNotNull("RSK view should be bound", tvRight)

        // Step 1 labels
        assertEquals("Clear", tvLeft.text.toString())
        assertEquals("Next", tvCenter.text.toString())
        assertEquals("Cancel", tvRight.text.toString())
    }

    @Test
    fun testSoftkeyActions() {
        var pollCreated = false
        var capturedQuestion = ""
        var capturedOpts = listOf<String>()
        var capturedAnon = false

        val dialog =
            PollDialog(
                context,
                onCreatePoll = { q, opts, anon ->
                    pollCreated = true
                    capturedQuestion = q
                    capturedOpts = opts
                    capturedAnon = anon
                },
            )
        dialog.show()

        val etQuestion = dialog.findViewById<LabeledInputView>(R.id.liv_poll_question).editText
        val etOpt1 = dialog.findViewById<LabeledInputView>(R.id.liv_poll_opt1).editText
        val etOpt2 = dialog.findViewById<LabeledInputView>(R.id.liv_poll_opt2).editText

        etQuestion.setText("Sample Question")
        etOpt1.setText("Option 1")
        etOpt2.setText("Option 2")

        // Test LSK clears focused EditText
        etQuestion.requestFocus()
        val softLeftEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT)
        val handledLeft = dialog.onKeyDown(KeyEvent.KEYCODE_SOFT_LEFT, softLeftEvent)
        assertTrue("LSK should be handled", handledLeft)
        assertEquals("", etQuestion.text.toString())

        // Restore question text
        etQuestion.setText("Sample Question")

        // Test Center key when on EditText triggers Next (advance to Step 2)
        val centerEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)
        val handledNext = dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_CENTER, centerEvent)
        assertTrue("Center key on Step 1 should advance to Step 2", handledNext)

        // Now on Step 2 (btn_poll_mode_toggle receives initial focus)
        val tvLeft = dialog.findViewById<TextView>(R.id.tv_softkey_left)
        val tvCenter = dialog.findViewById<TextView>(R.id.tv_softkey_center)
        val tvRight = dialog.findViewById<TextView>(R.id.tv_softkey_right)
        assertEquals("", tvLeft.text.toString())
        assertEquals("Select", tvCenter.text.toString())
        assertEquals("Back", tvRight.text.toString())

        val btnAnon = dialog.findViewById<Button>(R.id.btn_poll_anonymous_toggle)
        btnAnon.requestFocus()
        val handledCenterBtn = dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_CENTER, centerEvent)
        assertTrue("Center key on Button should be handled", handledCenterBtn)
        assertEquals("☐ Anonymous Voting: OFF", btnAnon.text.toString())

        // Test Center key on non-button submits the poll
        val etExplanation = dialog.findViewById<LabeledInputView>(R.id.liv_poll_explanation).editText
        etExplanation.requestFocus()
        val handledSubmit = dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_CENTER, centerEvent)
        assertTrue("Center key should trigger submit", handledSubmit)
        assertTrue("Poll should be created", pollCreated)
        assertEquals("Sample Question", capturedQuestion)
        assertEquals(2, capturedOpts.size)
        assertFalse("Anonymous voting was toggled OFF", capturedAnon)
        assertFalse("Dialog should be dismissed", dialog.isShowing)

        // Test RSK dismisses dialog on Step 1
        val dialog2 = PollDialog(context, onCreatePoll = { _, _, _ -> })
        dialog2.show()
        val softRightEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT)
        val handledRight = dialog2.onKeyDown(KeyEvent.KEYCODE_SOFT_RIGHT, softRightEvent)
        assertTrue("RSK should be handled", handledRight)
        assertFalse("Dialog should be dismissed by RSK on Step 1", dialog2.isShowing)
    }

    @Test
    fun testVerticalDpadFocusMovementSequence() {
        val dialog = PollDialog(context, onCreatePoll = { _, _, _ -> })
        dialog.show()

        val livQuestion = dialog.findViewById<LabeledInputView>(R.id.liv_poll_question)
        val livOpt1 = dialog.findViewById<LabeledInputView>(R.id.liv_poll_opt1)
        val livOpt2 = dialog.findViewById<LabeledInputView>(R.id.liv_poll_opt2)
        val livOpt3 = dialog.findViewById<LabeledInputView>(R.id.liv_poll_opt3)
        val livOpt4 = dialog.findViewById<LabeledInputView>(R.id.liv_poll_opt4)
        val btnNext = dialog.findViewById<Button>(R.id.btn_poll_next)
        val btnCancel = dialog.findViewById<Button>(R.id.btn_poll_cancel)

        assertEquals(R.id.liv_poll_opt1, livQuestion.nextFocusDownId)
        assertEquals(R.id.btn_poll_cancel, livQuestion.nextFocusUpId)

        assertEquals(R.id.liv_poll_opt2, livOpt1.nextFocusDownId)
        assertEquals(R.id.liv_poll_question, livOpt1.nextFocusUpId)

        assertEquals(R.id.liv_poll_opt3, livOpt2.nextFocusDownId)
        assertEquals(R.id.liv_poll_opt1, livOpt2.nextFocusUpId)

        assertEquals(R.id.liv_poll_opt4, livOpt3.nextFocusDownId)
        assertEquals(R.id.liv_poll_opt2, livOpt3.nextFocusUpId)

        assertEquals(R.id.btn_poll_next, livOpt4.nextFocusDownId)
        assertEquals(R.id.liv_poll_opt3, livOpt4.nextFocusUpId)

        assertEquals(R.id.btn_poll_cancel, btnNext.nextFocusDownId)
        assertEquals(R.id.liv_poll_opt4, btnNext.nextFocusUpId)

        assertEquals(R.id.liv_poll_question, btnCancel.nextFocusDownId)
        assertEquals(R.id.btn_poll_next, btnCancel.nextFocusUpId)
    }

    @Test
    fun testMultiTapCharacterCommittedOnDpadNavigation() {
        val dialog = PollDialog(context, onCreatePoll = { _, _, _ -> })
        dialog.show()

        val etQuestion = dialog.findViewById<LabeledInputView>(R.id.liv_poll_question).editText
        val etOpt1 = dialog.findViewById<LabeledInputView>(R.id.liv_poll_opt1).editText

        etQuestion.requestFocus()

        // Press KEYCODE_2 -> multi-tap buffer has uncommitted 'A'
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_2)))
        assertEquals("A", etQuestion.text.toString())

        // Press DPAD_DOWN
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN))

        // Character 'A' must be committed before focus moves
        assertEquals("A", etQuestion.text.toString())

        // Focus etOpt1 and type KEYCODE_3 ('D')
        etOpt1.requestFocus()
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_3)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_3)))
        assertEquals("D", etOpt1.text.toString())

        // Press DPAD_UP
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP))

        // Character 'D' must be committed
        assertEquals("D", etOpt1.text.toString())

        // Test DPAD_LEFT committing multi-tap
        etOpt1.requestFocus()
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_4)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_4)))
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT))
        assertTrue(etOpt1.text.toString().contains("g", ignoreCase = true))
    }

    @Test
    fun testFocusFinderTraversesStep1AndQuizStep2Bidirectionally() {
        val dialog = PollDialog(context, onCreatePoll = { _, _, _ -> })
        dialog.show()

        val root = dialog.window!!.decorView as android.view.ViewGroup
        val finder = android.view.FocusFinder.getInstance()

        val livQuestion = dialog.findViewById<LabeledInputView>(R.id.liv_poll_question)
        val livOpt1 = dialog.findViewById<LabeledInputView>(R.id.liv_poll_opt1)
        val livOpt2 = dialog.findViewById<LabeledInputView>(R.id.liv_poll_opt2)
        val livOpt3 = dialog.findViewById<LabeledInputView>(R.id.liv_poll_opt3)
        val livOpt4 = dialog.findViewById<LabeledInputView>(R.id.liv_poll_opt4)
        val livExplanation = dialog.findViewById<LabeledInputView>(R.id.liv_poll_explanation)
        val btnNext = dialog.findViewById<Button>(R.id.btn_poll_next)
        val btnCancel = dialog.findViewById<Button>(R.id.btn_poll_cancel)

        fun stepFocus(
            from: View,
            direction: Int,
        ): View? {
            val next = finder.findNextFocus(root, from, direction)
            next?.requestFocus(direction)
            return root.findFocus()
        }

        // Only the initially focused question field shows its mode badge on open
        assertEquals(View.VISIBLE, livQuestion.modeView.visibility)
        assertEquals("[#] Abc", livQuestion.modeView.text.toString())
        listOf(livOpt1, livOpt2, livOpt3, livOpt4, livExplanation).forEach { liv ->
            assertEquals(View.GONE, liv.modeView.visibility)
        }

        // Step 1 forward (DPAD_DOWN)
        livQuestion.requestFocus()
        assertEquals(livOpt1.editText, stepFocus(livQuestion.editText, View.FOCUS_DOWN))
        assertEquals(livOpt2.editText, stepFocus(livOpt1.editText, View.FOCUS_DOWN))
        assertEquals(livOpt3.editText, stepFocus(livOpt2.editText, View.FOCUS_DOWN))
        assertEquals(livOpt4.editText, stepFocus(livOpt3.editText, View.FOCUS_DOWN))
        assertEquals(btnNext, stepFocus(livOpt4.editText, View.FOCUS_DOWN))
        assertEquals(btnCancel, stepFocus(btnNext, View.FOCUS_DOWN))
        assertEquals(livQuestion.editText, stepFocus(btnCancel, View.FOCUS_DOWN))

        // Step 1 backward (DPAD_UP) including btn_poll_next -> opt4
        btnNext.requestFocus()
        assertEquals(livOpt4.editText, stepFocus(btnNext, View.FOCUS_UP))
        assertEquals(livOpt3.editText, stepFocus(livOpt4.editText, View.FOCUS_UP))
        assertEquals(livOpt2.editText, stepFocus(livOpt3.editText, View.FOCUS_UP))
        assertEquals(livOpt1.editText, stepFocus(livOpt2.editText, View.FOCUS_UP))
        assertEquals(livQuestion.editText, stepFocus(livOpt1.editText, View.FOCUS_UP))

        // Advance to Step 2 and enable Quiz mode
        livQuestion.text = "Capital of France?"
        livOpt1.text = "Paris"
        livOpt2.text = "London"
        btnNext.performClick()

        val btnModeToggle = dialog.findViewById<Button>(R.id.btn_poll_mode_toggle)
        val btnCorrectChoice = dialog.findViewById<Button>(R.id.btn_poll_correct_choice)
        val btnSubmit = dialog.findViewById<Button>(R.id.btn_poll_submit)
        btnModeToggle.performClick()

        // Step 2 Quiz mode reaches liv_poll_explanation in both directions
        btnCorrectChoice.requestFocus()
        assertEquals(livExplanation.editText, stepFocus(btnCorrectChoice, View.FOCUS_DOWN))
        assertEquals(btnSubmit, stepFocus(livExplanation.editText, View.FOCUS_DOWN))
        assertEquals(livExplanation.editText, stepFocus(btnSubmit, View.FOCUS_UP))
        assertEquals(btnCorrectChoice, stepFocus(livExplanation.editText, View.FOCUS_UP))

        dialog.dismiss()
    }

    @Test
    fun testSoftkeyLabelsAndDescriptionsSyncWithFocusAcrossStepsAndModes() {
        val dialog = PollDialog(context, onCreatePoll = { _, _, _ -> })
        dialog.show()

        val etQuestion = dialog.findViewById<LabeledInputView>(R.id.liv_poll_question).editText
        val btnNext = dialog.findViewById<Button>(R.id.btn_poll_next)
        val btnCancel = dialog.findViewById<Button>(R.id.btn_poll_cancel)

        // Step 1: initial EditText focus -> Clear / Next / Cancel
        assertPollSoftkeys(dialog, "Clear", "Next", "Cancel")

        // Step 1: button focus -> blank Left / Select / Cancel
        btnNext.requestFocus()
        assertPollSoftkeys(dialog, "", "Select", "Cancel")
        btnCancel.requestFocus()
        assertPollSoftkeys(dialog, "", "Select", "Cancel")

        // Step 1: returning to EditText restores Clear / Next
        etQuestion.requestFocus()
        assertPollSoftkeys(dialog, "Clear", "Next", "Cancel")

        // Step 2 regular mode: initial focus on btn_poll_mode_toggle
        val livExplanation = dialog.findViewById<LabeledInputView>(R.id.liv_poll_explanation)

        advancePollToStep2(dialog)
        assertPollSoftkeys(dialog, "", "Select", "Back")
        assertPollModeBadgesHidden(dialog)
        dialog.findViewById<Button>(R.id.btn_poll_multiple_answers_toggle).requestFocus()
        assertPollSoftkeys(dialog, "", "Select", "Back")
        assertPollModeBadgesHidden(dialog)

        // Step 2 quiz mode: toggle reveals liv_poll_explanation
        val btnModeToggle = dialog.findViewById<Button>(R.id.btn_poll_mode_toggle)
        btnModeToggle.requestFocus()
        btnModeToggle.performClick()
        assertPollSoftkeys(dialog, "", "Select", "Back")
        assertPollModeBadgesHidden(dialog)

        // Focus explanation EditText -> Clear / Submit / Back and shows explanation badge; moving to Submit button hides it
        livExplanation.editText.requestFocus()
        assertPollSoftkeys(dialog, "Clear", "Submit", "Back")
        assertEquals(View.VISIBLE, livExplanation.modeView.visibility)
        assertEquals("[#] Abc", livExplanation.modeView.text.toString())
        dialog.findViewById<Button>(R.id.btn_poll_submit).requestFocus()
        assertPollSoftkeys(dialog, "", "Select", "Back")
        assertEquals(View.GONE, livExplanation.modeView.visibility)

        // Navigate back to Step 1 -> restores etQuestion focus and Clear / Next / Cancel
        dialog.findViewById<Button>(R.id.btn_poll_back).performClick()
        assertTrue(etQuestion.isFocused)
        assertPollSoftkeys(dialog, "Clear", "Next", "Cancel")
        dialog.dismiss()

        // forcedQuiz = true focuses btn_poll_correct_choice; forcedQuiz = false focuses btn_poll_multiple_answers_toggle
        val quizDialog = PollDialog(context, forcedQuiz = true, onCreatePoll = { _, _, _, _, _, _, _, _ -> })
        quizDialog.show()
        advancePollToStep2(quizDialog)
        assertTrue(quizDialog.findViewById<Button>(R.id.btn_poll_correct_choice).isFocused)
        assertPollSoftkeys(quizDialog, "", "Select", "Back")
        quizDialog.dismiss()

        val regularDialog = PollDialog(context, forcedQuiz = false, onCreatePoll = { _, _, _, _, _, _, _, _ -> })
        regularDialog.show()
        advancePollToStep2(regularDialog)
        assertTrue(regularDialog.findViewById<Button>(R.id.btn_poll_multiple_answers_toggle).isFocused)
        assertPollSoftkeys(regularDialog, "", "Select", "Back")
        regularDialog.dismiss()
    }
}

private fun assertPollSoftkeys(
    dialog: PollDialog,
    left: String,
    center: String,
    right: String,
) {
    val tvLeft = dialog.findViewById<TextView>(R.id.tv_softkey_left)
    val tvCenter = dialog.findViewById<TextView>(R.id.tv_softkey_center)
    val tvRight = dialog.findViewById<TextView>(R.id.tv_softkey_right)
    assertEquals(left, tvLeft.text.toString())
    assertEquals(if (left.isNotEmpty()) "$left softkey" else "", tvLeft.contentDescription.toString())
    assertEquals(center, tvCenter.text.toString())
    assertEquals(if (center.isNotEmpty()) "$center softkey" else "", tvCenter.contentDescription.toString())
    assertEquals(right, tvRight.text.toString())
}

private fun advancePollToStep2(dialog: PollDialog) {
    dialog.findViewById<LabeledInputView>(R.id.liv_poll_question).editText.setText("Capital of France?")
    dialog.findViewById<LabeledInputView>(R.id.liv_poll_opt1).editText.setText("Paris")
    dialog.findViewById<LabeledInputView>(R.id.liv_poll_opt2).editText.setText("London")
    dialog.findViewById<Button>(R.id.btn_poll_next).performClick()
}

private fun assertPollModeBadgesHidden(dialog: PollDialog) {
    listOf(
        R.id.liv_poll_question,
        R.id.liv_poll_opt1,
        R.id.liv_poll_opt2,
        R.id.liv_poll_opt3,
        R.id.liv_poll_opt4,
        R.id.liv_poll_explanation,
    ).forEach { id ->
        assertEquals(View.GONE, dialog.findViewById<LabeledInputView>(id).modeView.visibility)
    }
}
