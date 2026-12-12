package com.teleflip.app.ui

import android.net.Uri
import android.view.KeyEvent
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.model.MessageModel
import com.teleflip.app.telegram.StorySummary
import com.teleflip.app.telegram.TelegramManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper

@RunWith(AndroidJUnit4::class)
class StoriesDialogsTest {
    private lateinit var activity: AppCompatActivity
    private lateinit var telegramManager: TelegramManager
    private lateinit var dialogs: StoriesDialogs
    private val notifications = mutableListOf<Pair<String, Boolean>>()

    private val host =
        object : StoriesHost {
            override fun launchStoryPicker(mimeType: String) = Unit

            override fun takePickerUriPermission(uri: Uri): Boolean = true

            override fun openMediaViewer(
                msg: MessageModel,
                onStepAdjacent: ((Int) -> Boolean)?,
            ): MediaViewerDialog = error("MediaViewer not expected in text fallback tests")
        }

    @Before
    fun setUp() {
        notifications.clear()
        activity = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume().get()
        activity.setTheme(R.style.Theme_TeleFlip)
        telegramManager = mock(TelegramManager::class.java)
        `when`(telegramManager.keypadTimeoutMs).thenReturn(500L)
        dialogs =
            StoriesDialogs(
                activity = activity,
                telegramManager = telegramManager,
                notify = { msg, isErr -> notifications.add(msg to isErr) },
                commitInputEngines = {},
                host = host,
            )
    }

    @Test
    fun showStoryCaptionDialogOpensKeypadTextDialogWithActiveEngineAndHint() {
        val method =
            StoriesDialogs::class.java.getDeclaredMethod(
                "showStoryCaptionDialog",
                String::class.java,
                StorySummary.StoryKind::class.java,
            )
        method.isAccessible = true
        method.invoke(dialogs, "/tmp/story.jpg", StorySummary.StoryKind.PHOTO)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val captionDialog = ShadowDialog.getLatestDialog() as? KeypadTextDialog
        assertNotNull("Expected KeypadTextDialog for story caption", captionDialog)
        assertTrue(captionDialog!!.isShowing)
        assertNotNull("KeypadInputEngine should be active", captionDialog.engine)

        val input = captionDialog.findViewById<LabeledInputView>(R.id.liv_keypad_text_input).editText
        assertEquals("Caption (optional)", input.hint.toString())
        assertEquals("Next", captionDialog.findViewById<TextView>(R.id.tv_softkey_left).text.toString())
        assertEquals("Cancel", captionDialog.findViewById<TextView>(R.id.tv_softkey_right).text.toString())
    }

    private fun samplePoster(): StorySummary.PosterSummary =
        StorySummary.PosterSummary(
            chatId = 42L,
            order = 1L,
            stories =
                listOf(
                    StorySummary.StoryEntry(1, 1000, false, true, false, StorySummary.StoryKind.LIVE),
                    StorySummary.StoryEntry(2, 2000, false, true, true, StorySummary.StoryKind.LIVE),
                    StorySummary.StoryEntry(3, 3000, false, true, true, StorySummary.StoryKind.LIVE),
                ),
            unseenCount = 2,
            hasLive = true,
            hasCloseFriends = false,
            latestDateSeconds = 3000,
            firstUnseenStoryId = 2,
        )

    @Test
    fun showStoryTextDialogStepsViaSoftkeysAndDpadLeftRight() {
        val poster = samplePoster()
        val details =
            mapOf(
                1 to StorySummary.StoryDetail(kind = StorySummary.StoryKind.LIVE, caption = "First", dateSeconds = 1000),
                2 to StorySummary.StoryDetail(kind = StorySummary.StoryKind.LIVE, caption = "Second", dateSeconds = 2000),
                3 to StorySummary.StoryDetail(kind = StorySummary.StoryKind.LIVE, caption = "Third", dateSeconds = 3000),
            )

        doAnswer { invocation ->
            val storyId = invocation.getArgument<Int>(1)

            @Suppress("UNCHECKED_CAST")
            val cb = invocation.getArgument<(StorySummary.StoryDetail?, String?) -> Unit>(2)
            cb(details[storyId], null)
            null
        }.`when`(telegramManager).fetchStoryDetail(
            org.mockito.Mockito.anyLong(),
            org.mockito.Mockito.anyInt(),
            anyKotlin(),
        )

        val showMethod =
            StoriesDialogs::class.java.getDeclaredMethod(
                "showStoryTextDialog",
                StorySummary.PosterSummary::class.java,
                String::class.java,
                Int::class.javaPrimitiveType,
                StorySummary.StoryDetail::class.java,
            )
        showMethod.isAccessible = true
        showMethod.invoke(dialogs, poster, "Alice", 1, details[2])
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val middleDialog = ShadowDialog.getLatestDialog() as? PromptDialog
        assertNotNull(middleDialog)
        assertTrue(middleDialog!!.isShowing)
        assertEquals("📖 Alice (2/3)", middleDialog.findViewById<TextView>(R.id.tv_prompt_title).text.toString())
        assertEquals("◀ Previous", middleDialog.findViewById<TextView>(R.id.tv_softkey_left).text.toString())
        assertEquals("Next ▶", middleDialog.findViewById<TextView>(R.id.tv_softkey_center).text.toString())
        assertEquals("Back", middleDialog.findViewById<TextView>(R.id.tv_softkey_right).text.toString())

        // LSK steps to previous story (1/3)
        middleDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        assertFalse(middleDialog.isShowing)
        val firstDialog = ShadowDialog.getLatestDialog() as? PromptDialog
        assertNotNull(firstDialog)
        assertTrue(firstDialog!!.isShowing)
        assertEquals("📖 Alice (1/3)", firstDialog.findViewById<TextView>(R.id.tv_prompt_title).text.toString())

        // D-pad Right steps to next story (2/3)
        firstDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        assertFalse(firstDialog.isShowing)
        val secondAgain = ShadowDialog.getLatestDialog() as? PromptDialog
        assertNotNull(secondAgain)
        assertTrue(secondAgain!!.isShowing)
        assertEquals("📖 Alice (2/3)", secondAgain.findViewById<TextView>(R.id.tv_prompt_title).text.toString())

        // Center steps to third story (3/3)
        secondAgain.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val thirdDialog = ShadowDialog.getLatestDialog() as? PromptDialog
        assertNotNull(thirdDialog)
        assertTrue(thirdDialog!!.isShowing)
        assertEquals("📖 Alice (3/3)", thirdDialog.findViewById<TextView>(R.id.tv_prompt_title).text.toString())

        // D-pad Left steps back to second story (2/3)
        thirdDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val backToSecond = ShadowDialog.getLatestDialog() as? PromptDialog
        assertNotNull(backToSecond)
        assertTrue(backToSecond!!.isShowing)
        assertEquals("📖 Alice (2/3)", backToSecond.findViewById<TextView>(R.id.tv_prompt_title).text.toString())

        // RSK closes the modal
        backToSecond.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertFalse(backToSecond.isShowing)
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> anyKotlin(): T {
        org.mockito.Mockito.any<T>()
        return null as T
    }
}
