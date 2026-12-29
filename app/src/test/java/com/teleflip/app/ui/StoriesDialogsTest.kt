package com.teleflip.app.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Looper
import android.view.KeyEvent
import android.widget.Button
import android.widget.TextView
import androidx.activity.result.ActivityResult
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.MessageModel
import com.teleflip.app.storage.StorageManager
import com.teleflip.app.telegram.StorySummary
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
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
import org.robolectric.Shadows
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

@OptIn(ExperimentalCoroutinesApi::class)
@Suppress("LargeClass")
@RunWith(AndroidJUnit4::class)
class StoriesDialogsTest {
    private lateinit var activity: AppCompatActivity
    private lateinit var telegramManager: TelegramManager
    private lateinit var dialogs: StoriesDialogs
    private val notifications = mutableListOf<Pair<String, Boolean>>()
    private val openedUrls = mutableListOf<String>()
    private val openedLocations = mutableListOf<Pair<Double, Double>>()

    private val host =
        object : StoriesHost {
            override fun launchStoryPicker(mimeType: String) = Unit

            override fun takePickerUriPermission(uri: Uri): Boolean = true

            override fun openMediaViewer(
                msg: MessageModel,
                onStepAdjacent: ((Int) -> Boolean)?,
                onOptions: (() -> Unit)?,
            ): MediaViewerDialog = error("MediaViewer not expected in text fallback tests")

            override fun openUrl(url: String) {
                openedUrls.add(url)
            }

            override fun openLocation(
                latitude: Double,
                longitude: Double,
            ) {
                openedLocations.add(latitude to longitude)
            }
        }

    @Before
    fun setUp() {
        notifications.clear()
        openedUrls.clear()
        openedLocations.clear()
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
        assertEquals("Actions", middleDialog.findViewById<TextView>(R.id.tv_softkey_left).text.toString())
        assertEquals("Next ▶", middleDialog.findViewById<TextView>(R.id.tv_softkey_center).text.toString())
        assertEquals("Back", middleDialog.findViewById<TextView>(R.id.tv_softkey_right).text.toString())

        // Focusing Previous updates Center softkey label and Center steps to previous story (1/3)
        val btnPrevious = middleDialog.findViewById<Button>(R.id.btn_prompt_neutral)
        assertTrue(btnPrevious.requestFocus())
        assertEquals("◀ Previous", middleDialog.findViewById<TextView>(R.id.tv_softkey_center).text.toString())
        middleDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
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

    @Test
    fun storyActionsDeleteUsesDestructiveDialogWithInitialFocusOnCancel() {
        val poster = samplePoster()
        val detail =
            StorySummary.StoryDetail(
                kind = StorySummary.StoryKind.LIVE,
                caption = "My story",
                dateSeconds = 2000,
                canBeDeleted = true,
                canBeEdited = true,
                canGetInteractions = true,
                viewCount = 5,
            )
        var deletedArgs: Pair<Long, Int>? = null
        doAnswer { invocation ->
            deletedArgs = invocation.getArgument<Long>(0) to invocation.getArgument<Int>(1)

            @Suppress("UNCHECKED_CAST")
            val cb = invocation.getArgument<(Boolean, String?) -> Unit>(2)
            cb(true, null)
            null
        }.`when`(telegramManager).deleteStory(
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
        showMethod.invoke(dialogs, poster, "Me", 1, detail)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val textDialog = ShadowDialog.getLatestDialog() as PromptDialog
        assertEquals("Actions", textDialog.findViewById<TextView>(R.id.tv_softkey_left).text.toString())
        // Pressing Left Softkey opens Story Actions menu even on middle story (2/3)
        textDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val actionsMenu = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull("Expected Story Actions OptionsMenuDialog", actionsMenu)
        val labels = optionLabels(actionsMenu!!)
        assertTrue(labels.any { it.contains("Viewers and reactions") })
        assertTrue(labels.any { it.contains("Edit caption") })
        assertTrue(labels.any { it.contains("Delete story") })

        // Pick Delete story (4th item: React, Viewers, Edit, Delete)
        val deleteIdx = labels.indexOfFirst { it.contains("Delete story") }
        actionsMenu.findViewById<RecyclerView>(R.id.rv_menu_options).findViewHolderForAdapterPosition(deleteIdx)?.itemView?.performClick()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val confirmDialog = ShadowDialog.getLatestDialog() as? DestructiveActionDialog
        assertNotNull("Expected DestructiveActionDialog for story deletion", confirmDialog)
        val btnCancel = confirmDialog!!.findViewById<Button>(R.id.btn_destructive_cancel)
        val btnConfirm = confirmDialog.findViewById<Button>(R.id.btn_destructive_confirm)
        assertTrue("Initial focus must be on Cancel", btnCancel.isFocused)

        btnConfirm.performClick()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        assertEquals(42L to 2, deletedArgs)
        assertTrue(notifications.any { it.first == "Story deleted" && !it.second })
        assertFalse(textDialog.isShowing)
    }

    @Test
    fun middleStoryLeftSoftkeyCodesAllOpenStoryActions() {
        val poster = samplePoster()
        val detail =
            StorySummary.StoryDetail(
                kind = StorySummary.StoryKind.LIVE,
                caption = "Middle story",
                dateSeconds = 2000,
                canBeDeleted = true,
                canBeEdited = true,
                canGetInteractions = true,
                viewCount = 5,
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

        val leftSoftkeyCodes =
            listOf(
                KeyEvent.KEYCODE_SOFT_LEFT,
                KeyEvent.KEYCODE_MENU,
                132,
                60,
                228,
            )
        for (keyCode in leftSoftkeyCodes) {
            showMethod.invoke(dialogs, poster, "Me", 1, detail)
            ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

            val textDialog = ShadowDialog.getLatestDialog() as PromptDialog
            assertEquals("Actions", textDialog.findViewById<TextView>(R.id.tv_softkey_left).text.toString())

            textDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

            val actionsMenu = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
            assertNotNull("Expected Story Actions OptionsMenuDialog for keyCode=$keyCode", actionsMenu)
            assertTrue("Expected Story Actions dialog to be showing for keyCode=$keyCode", actionsMenu!!.isShowing)
            actionsMenu.dismiss()
            textDialog.dismiss()
            ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        }
    }

    @Test
    fun storyActionsReplyAndEditCaptionUseKeypadTextDialog() {
        var repliedText: String? = null
        doAnswer { invocation ->
            repliedText = invocation.getArgument(2)

            @Suppress("UNCHECKED_CAST")
            val cb = invocation.getArgument<(Boolean, String?) -> Unit>(3)
            cb(true, null)
            null
        }.`when`(telegramManager).replyToStory(
            org.mockito.Mockito.anyLong(),
            org.mockito.Mockito.anyInt(),
            org.mockito.Mockito.anyString(),
            anyKotlin(),
        )

        var editedCaption: String? = null
        doAnswer { invocation ->
            editedCaption = invocation.getArgument(2)

            @Suppress("UNCHECKED_CAST")
            val cb = invocation.getArgument<(Boolean, String?) -> Unit>(3)
            cb(true, null)
            null
        }.`when`(telegramManager).editStoryCaption(
            org.mockito.Mockito.anyLong(),
            org.mockito.Mockito.anyInt(),
            org.mockito.Mockito.anyString(),
            anyKotlin(),
        )

        val replyMethod =
            StoriesDialogs::class.java.getDeclaredMethod(
                "showStoryReplyDialog",
                Long::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
            )
        replyMethod.isAccessible = true
        replyMethod.invoke(dialogs, 42L, 2)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val replyDialog = ShadowDialog.getLatestDialog() as KeypadTextDialog
        replyDialog.findViewById<LabeledInputView>(R.id.liv_keypad_text_input).editText.setText("Great!")
        replyDialog.findViewById<Button>(R.id.btn_keypad_text_submit).performClick()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertEquals("Great!", repliedText)

        val detail = StorySummary.StoryDetail(StorySummary.StoryKind.LIVE, "Old caption", 2000, canBeEdited = true)
        var updatedCaption: String? = null
        val editMethod =
            StoriesDialogs::class.java.getDeclaredMethod(
                "showEditStoryCaptionDialog",
                Long::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                StorySummary.StoryDetail::class.java,
                Function1::class.java,
            )
        editMethod.isAccessible = true
        editMethod.invoke(dialogs, 42L, 2, detail, { updated: StorySummary.StoryDetail -> updatedCaption = updated.caption })
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val editDialog = ShadowDialog.getLatestDialog() as KeypadTextDialog
        val input = editDialog.findViewById<LabeledInputView>(R.id.liv_keypad_text_input).editText
        assertEquals("Old caption", input.text.toString())
        input.setText("New caption")
        editDialog.findViewById<Button>(R.id.btn_keypad_text_submit).performClick()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertEquals("New caption", editedCaption)
        assertEquals("New caption", updatedCaption)
    }

    @Test
    fun storyActionsReactAndViewersShowMarkerAndLoadMore() {
        val detail =
            StorySummary.StoryDetail(
                kind = StorySummary.StoryKind.LIVE,
                caption = "Old caption",
                dateSeconds = 2000,
                canGetInteractions = true,
                chosenReactionKey = "❤️",
                viewCount = 10,
            )
        var reactedKey: String? = "unset"
        doAnswer { invocation ->
            reactedKey = invocation.getArgument(2)

            @Suppress("UNCHECKED_CAST")
            val cb = invocation.getArgument<(Boolean, String?) -> Unit>(3)
            cb(true, null)
            null
        }.`when`(telegramManager).setStoryReaction(
            org.mockito.Mockito.anyLong(),
            org.mockito.Mockito.anyInt(),
            org.mockito.Mockito.nullable(String::class.java),
            anyKotlin(),
        )

        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            val cb = invocation.getArgument<(StorySummary.StoryInteractionsPage?, String?) -> Unit>(3)
            cb(
                StorySummary.StoryInteractionsPage(
                    totalCount = 10,
                    items = listOf(StorySummary.StoryInteractionItem("Alice", reactionKey = "🔥")),
                    nextOffset = "next_cursor",
                ),
                null,
            )
            null
        }.`when`(telegramManager).getStoryInteractions(
            org.mockito.Mockito.anyInt(),
            org.mockito.Mockito.anyString(),
            org.mockito.Mockito.anyInt(),
            anyKotlin(),
        )

        val reactMethod =
            StoriesDialogs::class.java.getDeclaredMethod(
                "showStoryReactionMenu",
                Long::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                StorySummary.StoryDetail::class.java,
                Function1::class.java,
            )
        reactMethod.isAccessible = true
        reactMethod.invoke(dialogs, 42L, 2, detail, { _: StorySummary.StoryDetail -> Unit })
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val reactMenu = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val reactLabels = optionLabels(reactMenu)
        assertTrue(reactLabels.any { it.startsWith("✓ ❤️") })
        val heartIdx = reactLabels.indexOfFirst { it.startsWith("✓ ❤️") }
        reactMenu.findViewById<RecyclerView>(R.id.rv_menu_options).findViewHolderForAdapterPosition(heartIdx)?.itemView?.performClick()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertEquals(null, reactedKey)

        val viewersMethod =
            StoriesDialogs::class.java.getDeclaredMethod(
                "showStoryInteractions",
                Int::class.javaPrimitiveType,
                String::class.java,
            )
        viewersMethod.isAccessible = true
        viewersMethod.invoke(dialogs, 2, "")
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val viewersMenu = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val viewerLabels = optionLabels(viewersMenu)
        assertTrue(viewerLabels.any { it.contains("Alice 🔥") })
        assertTrue(viewerLabels.any { it.contains("Load more") })
    }

    @Test
    fun openSharedStoryOpensActiveStoryAndNotifiesWhenExpired() {
        `when`(telegramManager.chats).thenReturn(MutableStateFlow(emptyList<ChatModel>()))
        doAnswer { invocation ->
            val storyId = invocation.getArgument<Int>(1)

            @Suppress("UNCHECKED_CAST")
            val cb = invocation.getArgument<(StorySummary.StoryDetail?, String?) -> Unit>(2)
            if (storyId == 10) {
                cb(StorySummary.StoryDetail(StorySummary.StoryKind.LIVE, "Active story", 1000), null)
            } else {
                cb(null, "Story not found")
            }
            null
        }.`when`(telegramManager).fetchStoryDetail(
            org.mockito.Mockito.anyLong(),
            org.mockito.Mockito.anyInt(),
            anyKotlin(),
        )

        dialogs.openSharedStory(99L, 10, "Bob")
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val activeDialog = ShadowDialog.getLatestDialog() as? PromptDialog
        assertNotNull(activeDialog)
        assertTrue(activeDialog!!.isShowing)
        assertEquals("📖 Bob (1/1)", activeDialog.findViewById<TextView>(R.id.tv_prompt_title).text.toString())

        dialogs.openSharedStory(99L, 11, "Bob")
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertTrue(notifications.any { it.first.contains("expired", ignoreCase = true) && it.second })
    }

    @Test
    fun handleStoryPickerResultCopiesOffMainThreadAndSweepsStaleStoryFiles() {
        val cacheDir = StorageManager.getCacheDirectory(activity)
        cacheDir.listFiles()?.forEach { it.delete() }
        val staleStory =
            File(cacheDir, "story_old.jpg").apply {
                writeBytes(byteArrayOf(1, 2))
                setLastModified(System.currentTimeMillis() - TimeUnit.HOURS.toMillis(25))
            }
        val freshStory =
            File(cacheDir, "story_fresh.jpg").apply {
                writeBytes(byteArrayOf(3, 4))
                setLastModified(System.currentTimeMillis() - TimeUnit.HOURS.toMillis(1))
            }
        val chatCache =
            File(cacheDir, "chat_cache_entry.json").apply {
                writeBytes(byteArrayOf(5, 6))
                setLastModified(System.currentTimeMillis() - TimeUnit.HOURS.toMillis(48))
            }

        val ranOffMainThread = AtomicBoolean(false)
        val permissionLatch = CountDownLatch(1)
        val ioDialogs =
            StoriesDialogs(
                activity = activity,
                telegramManager = telegramManager,
                notify = { msg, isErr -> notifications.add(msg to isErr) },
                commitInputEngines = {},
                host =
                    object : StoriesHost {
                        override fun launchStoryPicker(mimeType: String) = Unit

                        override fun takePickerUriPermission(uri: Uri): Boolean {
                            ranOffMainThread.set(Thread.currentThread() !== Looper.getMainLooper().thread)
                            permissionLatch.countDown()
                            return true
                        }

                        override fun openMediaViewer(
                            msg: MessageModel,
                            onStepAdjacent: ((Int) -> Boolean)?,
                            onOptions: (() -> Unit)?,
                        ): MediaViewerDialog = error("Not expected")
                    },
                ioDispatcher = Dispatchers.IO,
            )

        val uri = Uri.parse("content://com.teleflip.test/picked_photo.jpg")
        Shadows.shadowOf(activity.contentResolver).registerInputStream(uri, ByteArrayInputStream(byteArrayOf(10, 20, 30)))

        ioDialogs.handleStoryPickerResult(ActivityResult(Activity.RESULT_OK, Intent().setData(uri)))
        assertTrue("Expected picker copy to run on background thread", permissionLatch.await(5, TimeUnit.SECONDS))
        assertTrue("Expected takePickerUriPermission off main thread", ranOffMainThread.get())

        val captionDialog = awaitLatestDialog<KeypadTextDialog>()
        assertNotNull("Expected KeypadTextDialog after background copy", captionDialog)
        assertTrue(captionDialog!!.isShowing)
        assertFalse("Stale story_* file (>24h) should be swept", staleStory.exists())
        assertTrue("Fresh story_* file (<24h) should be kept", freshStory.exists())
        assertTrue("Non-story cache file must not be swept", chatCache.exists())

        val copiedFiles =
            cacheDir.listFiles()?.filter { it.name.startsWith("story_") && it.name != freshStory.name }.orEmpty()
        assertEquals(1, copiedFiles.size)
        assertEquals(3L, copiedFiles.single().length())

        // Clean up copied file by cancelling the caption dialog
        captionDialog.dismiss()
        awaitCondition { !copiedFiles.single().exists() }
        assertFalse("Copied story file should be deleted when caption dialog is cancelled", copiedFiles.single().exists())
    }

    @Test
    fun handleStoryPickerResultDeletesPartialFileOnReadFailure() {
        val cacheDir = StorageManager.getCacheDirectory(activity)
        cacheDir.listFiles()?.forEach { it.delete() }

        val syncDialogs =
            StoriesDialogs(
                activity = activity,
                telegramManager = telegramManager,
                notify = { msg, isErr -> notifications.add(msg to isErr) },
                commitInputEngines = {},
                host = host,
                ioDispatcher = UnconfinedTestDispatcher(),
            )
        val uri = Uri.parse("content://com.teleflip.test/broken_video.mp4")
        val failingStream =
            object : InputStream() {
                private var reads = 0

                override fun read(): Int {
                    reads++
                    if (reads == 1) return 0x42
                    throw IOException("read boom")
                }
            }
        Shadows.shadowOf(activity.contentResolver).registerInputStream(uri, failingStream)

        syncDialogs.handleStoryPickerResult(ActivityResult(Activity.RESULT_OK, Intent().setData(uri)))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val leftover = cacheDir.listFiles()?.filter { it.name.startsWith("story_") }.orEmpty()
        assertTrue("Partial story file must be deleted on read failure", leftover.isEmpty())
        assertTrue(notifications.any { it.second && !it.first.contains("read boom") })
    }

    @Test
    fun handleStoryPickerResultDeletesCopiedFileWhenActivityIsFinishing() {
        val cacheDir = StorageManager.getCacheDirectory(activity)
        cacheDir.listFiles()?.forEach { it.delete() }

        val copyStarted = CountDownLatch(1)
        val allowFinishCopy = CountDownLatch(1)
        val ioDialogs =
            StoriesDialogs(
                activity = activity,
                telegramManager = telegramManager,
                notify = { msg, isErr -> notifications.add(msg to isErr) },
                commitInputEngines = {},
                host =
                    object : StoriesHost {
                        override fun launchStoryPicker(mimeType: String) = Unit

                        override fun takePickerUriPermission(uri: Uri): Boolean {
                            copyStarted.countDown()
                            allowFinishCopy.await(5, TimeUnit.SECONDS)
                            return true
                        }

                        override fun openMediaViewer(
                            msg: MessageModel,
                            onStepAdjacent: ((Int) -> Boolean)?,
                            onOptions: (() -> Unit)?,
                        ): MediaViewerDialog = error("Not expected")
                    },
                ioDispatcher = Dispatchers.IO,
            )

        val uri = Uri.parse("content://com.teleflip.test/late_photo.jpg")
        // Signal when the copy has read the stream to close: only then
        // does "no story_ file" prove deletion -- before the copy creates
        // the file that predicate is already true, so awaiting it alone
        // races file creation (CI #1910 failure).
        val copyRead = CountDownLatch(1)
        val signallingStream =
            object : InputStream() {
                private val delegate = ByteArrayInputStream(byteArrayOf(1, 2, 3, 4))

                override fun read(): Int = delegate.read()

                override fun read(
                    b: ByteArray,
                    off: Int,
                    len: Int,
                ): Int = delegate.read(b, off, len)

                override fun close() {
                    copyRead.countDown()
                    delegate.close()
                }
            }
        Shadows.shadowOf(activity.contentResolver).registerInputStream(uri, signallingStream)

        ioDialogs.handleStoryPickerResult(ActivityResult(Activity.RESULT_OK, Intent().setData(uri)))
        assertTrue(copyStarted.await(5, TimeUnit.SECONDS))
        activity.finish()
        allowFinishCopy.countDown()
        assertTrue(copyRead.await(5, TimeUnit.SECONDS))

        awaitCondition {
            cacheDir.listFiles()?.none { it.name.startsWith("story_") } == true
        }
        val leftover = cacheDir.listFiles()?.filter { it.name.startsWith("story_") }.orEmpty()
        assertTrue("Copied story file must be deleted when activity is finishing", leftover.isEmpty())
    }

    @Test
    fun showStoryCaptionAndPrivacyDialogsDeleteFileOnCancelAndPostFailureOnly() {
        val syncDialogs =
            StoriesDialogs(
                activity = activity,
                telegramManager = telegramManager,
                notify = { msg, isErr -> notifications.add(msg to isErr) },
                commitInputEngines = {},
                host = host,
                ioDispatcher = UnconfinedTestDispatcher(),
            )
        val captionMethod =
            StoriesDialogs::class.java.getDeclaredMethod(
                "showStoryCaptionDialog",
                String::class.java,
                StorySummary.StoryKind::class.java,
            ).apply { isAccessible = true }

        // 1. Caption cancel deletes temp file
        val cancelledCaptionFile = File.createTempFile("story_cap_cancel_", ".jpg").apply { writeBytes(byteArrayOf(1, 2)) }
        captionMethod.invoke(syncDialogs, cancelledCaptionFile.absolutePath, StorySummary.StoryKind.PHOTO)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        (ShadowDialog.getLatestDialog() as KeypadTextDialog).dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertFalse("Caption cancel must delete story file", cancelledCaptionFile.exists())

        // 2. Privacy cancel deletes temp file
        val cancelledPrivacyFile = File.createTempFile("story_priv_cancel_", ".jpg").apply { writeBytes(byteArrayOf(1, 2)) }
        captionMethod.invoke(syncDialogs, cancelledPrivacyFile.absolutePath, StorySummary.StoryKind.PHOTO)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        (ShadowDialog.getLatestDialog() as KeypadTextDialog).findViewById<Button>(R.id.btn_keypad_text_submit).performClick()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertTrue("Submitting caption must keep story file for privacy menu", cancelledPrivacyFile.exists())
        (ShadowDialog.getLatestDialog() as OptionsMenuDialog).onBackPressedDispatcher.onBackPressed()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertFalse("Privacy cancel must delete story file", cancelledPrivacyFile.exists())

        // 3. postStory failure deletes temp file, success preserves temp file
        var postResult = false
        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            val cb = invocation.getArgument<(Boolean, String?) -> Unit>(4)
            cb(postResult, if (postResult) null else "Blocked")
            null
        }.`when`(telegramManager).postStory(
            org.mockito.Mockito.anyString(),
            anyKotlin(),
            org.mockito.Mockito.anyString(),
            anyKotlin(),
            anyKotlin(),
        )

        val failedPostFile = File.createTempFile("story_post_fail_", ".jpg").apply { writeBytes(byteArrayOf(1, 2)) }
        captionMethod.invoke(syncDialogs, failedPostFile.absolutePath, StorySummary.StoryKind.PHOTO)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        (ShadowDialog.getLatestDialog() as KeypadTextDialog).findViewById<Button>(R.id.btn_keypad_text_submit).performClick()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val failPrivacyMenu = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        failPrivacyMenu.findViewById<RecyclerView>(R.id.rv_menu_options).findViewHolderForAdapterPosition(0)?.itemView?.performClick()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertFalse("Failed postStory callback must delete story file", failedPostFile.exists())

        postResult = true
        val succeededPostFile = File.createTempFile("story_post_ok_", ".jpg").apply { writeBytes(byteArrayOf(1, 2)) }
        try {
            captionMethod.invoke(syncDialogs, succeededPostFile.absolutePath, StorySummary.StoryKind.PHOTO)
            ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
            (ShadowDialog.getLatestDialog() as KeypadTextDialog).findViewById<Button>(R.id.btn_keypad_text_submit).performClick()
            ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
            val okPrivacyMenu = ShadowDialog.getLatestDialog() as OptionsMenuDialog
            okPrivacyMenu.findViewById<RecyclerView>(R.id.rv_menu_options).findViewHolderForAdapterPosition(0)?.itemView?.performClick()
            ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
            assertTrue("Successful postStory callback must keep story file for async TDLib upload", succeededPostFile.exists())
        } finally {
            succeededPostFile.delete()
        }
    }

    @Test
    fun storyActionsOmitsLinksAndLocationsOptionForPlainStory() {
        val poster = samplePoster()
        val detail =
            StorySummary.StoryDetail(
                kind = StorySummary.StoryKind.LIVE,
                caption = "Just a plain story",
                dateSeconds = 2000,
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
        showMethod.invoke(dialogs, poster, "Alice", 0, detail)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val textDialog = ShadowDialog.getLatestDialog() as PromptDialog
        textDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val actionsMenu = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val labels = optionLabels(actionsMenu)
        assertTrue(labels.none { it.contains("link", ignoreCase = true) || it.contains("location", ignoreCase = true) })
    }

    @Test
    fun storyActionsRequiresConfirmationForUrlsAndLaunchesLocations() {
        val poster = samplePoster()
        val detail =
            StorySummary.StoryDetail(
                kind = StorySummary.StoryKind.LIVE,
                caption = "Check this out",
                dateSeconds = 2000,
                links = listOf(StorySummary.StoryLink("https://example.com/story", "Example")),
                locations = listOf(StorySummary.StoryLocation(35.65858, 139.74543, "Tokyo Tower", "Minato, Tokyo")),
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
        showMethod.invoke(dialogs, poster, "Alice", 0, detail)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val textDialog = ShadowDialog.getLatestDialog() as PromptDialog
        textDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val actionsMenu = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val actionLabels = optionLabels(actionsMenu)
        val interactiveIdx = actionLabels.indexOfFirst { it.contains("Links & locations (2)") }
        assertTrue("Expected Links & locations entry in $actionLabels", interactiveIdx >= 0)

        // Open picker and click link -> must show confirmation dialog first
        actionsMenu.findViewById<RecyclerView>(R.id.rv_menu_options)
            .findViewHolderForAdapterPosition(interactiveIdx)?.itemView?.performClick()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val picker = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val pickerLabels = optionLabels(picker)
        assertTrue(pickerLabels.any { it.contains("Example") })
        assertTrue(pickerLabels.any { it.contains("Tokyo Tower") })

        val linkIdx = pickerLabels.indexOfFirst { it.contains("Example") }
        picker.findViewById<RecyclerView>(R.id.rv_menu_options)
            .findViewHolderForAdapterPosition(linkIdx)?.itemView?.performClick()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        // Cancel must NOT invoke host.openUrl
        val cancelConfirm = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals(listOf("Cancel", "Confirm"), optionLabels(cancelConfirm))
        cancelConfirm.findViewById<RecyclerView>(R.id.rv_menu_options)
            .findViewHolderForAdapterPosition(0)?.itemView?.performClick()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertTrue("Cancel must not open URL", openedUrls.isEmpty())

        // Re-open actions -> picker -> link -> Confirm invokes host.openUrl
        textDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        (ShadowDialog.getLatestDialog() as OptionsMenuDialog)
            .findViewById<RecyclerView>(R.id.rv_menu_options)
            .findViewHolderForAdapterPosition(interactiveIdx)?.itemView?.performClick()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        (ShadowDialog.getLatestDialog() as OptionsMenuDialog)
            .findViewById<RecyclerView>(R.id.rv_menu_options)
            .findViewHolderForAdapterPosition(linkIdx)?.itemView?.performClick()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val confirmDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        confirmDialog.findViewById<RecyclerView>(R.id.rv_menu_options)
            .findViewHolderForAdapterPosition(1)?.itemView?.performClick()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertEquals(listOf("https://example.com/story"), openedUrls)

        // Re-open actions -> picker -> location launches host.openLocation directly
        textDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        (ShadowDialog.getLatestDialog() as OptionsMenuDialog)
            .findViewById<RecyclerView>(R.id.rv_menu_options)
            .findViewHolderForAdapterPosition(interactiveIdx)?.itemView?.performClick()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val locPicker = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val locIdx = optionLabels(locPicker).indexOfFirst { it.contains("Tokyo Tower") }
        locPicker.findViewById<RecyclerView>(R.id.rv_menu_options)
            .findViewHolderForAdapterPosition(locIdx)?.itemView?.performClick()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertEquals(listOf(35.65858 to 139.74543), openedLocations)
    }

    @Test
    fun photoStoryActionsMenuExposesOpenLinkViaMediaViewerOptions() {
        val poster = samplePoster()
        val detail =
            StorySummary.StoryDetail(
                kind = StorySummary.StoryKind.PHOTO,
                caption = "Photo with link",
                dateSeconds = 2000,
                localPath = "/tmp/story.jpg",
                links = listOf(StorySummary.StoryLink("https://example.org/photo")),
            )
        var capturedOptions: (() -> Unit)? = null
        val mediaUrls = mutableListOf<String>()
        val mediaDialogs =
            StoriesDialogs(
                activity = activity,
                telegramManager = telegramManager,
                notify = { msg, isErr -> notifications.add(msg to isErr) },
                commitInputEngines = {},
                host =
                    object : StoriesHost {
                        override fun launchStoryPicker(mimeType: String) = Unit

                        override fun takePickerUriPermission(uri: Uri): Boolean = true

                        override fun openMediaViewer(
                            msg: MessageModel,
                            onStepAdjacent: ((Int) -> Boolean)?,
                            onOptions: (() -> Unit)?,
                        ): MediaViewerDialog {
                            capturedOptions = onOptions
                            return mock(MediaViewerDialog::class.java)
                        }

                        override fun openUrl(url: String) {
                            mediaUrls.add(url)
                        }
                    },
            )

        val displayMethod =
            StoriesDialogs::class.java.getDeclaredMethod(
                "displayStoryDetail",
                StorySummary.PosterSummary::class.java,
                String::class.java,
                Int::class.javaPrimitiveType,
                StorySummary.StoryDetail::class.java,
            )
        displayMethod.isAccessible = true
        displayMethod.invoke(mediaDialogs, poster, "Alice", 0, detail)
        assertNotNull("Expected MediaViewer onOptions callback", capturedOptions)

        capturedOptions!!.invoke()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val actionsMenu = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val labels = optionLabels(actionsMenu)
        val openLinkIdx = labels.indexOfFirst { it.contains("Open link") }
        assertTrue("Expected Open link action in photo story menu: $labels", openLinkIdx >= 0)

        actionsMenu.findViewById<RecyclerView>(R.id.rv_menu_options)
            .findViewHolderForAdapterPosition(openLinkIdx)?.itemView?.performClick()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val picker = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        picker.findViewById<RecyclerView>(R.id.rv_menu_options)
            .findViewHolderForAdapterPosition(0)?.itemView?.performClick()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val confirmDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        confirmDialog.findViewById<RecyclerView>(R.id.rv_menu_options)
            .findViewHolderForAdapterPosition(1)?.itemView?.performClick()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertEquals(listOf("https://example.org/photo"), mediaUrls)
    }

    private inline fun <reified T> awaitLatestDialog(timeoutMs: Long = 5_000L): T? {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
            val latest = ShadowDialog.getLatestDialog()
            if (latest is T) return latest
            Thread.sleep(10)
        }
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        return ShadowDialog.getLatestDialog() as? T
    }

    private fun awaitCondition(
        timeoutMs: Long = 5_000L,
        predicate: () -> Boolean,
    ) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
            if (predicate()) return
            Thread.sleep(10)
        }
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
    }

    private fun optionLabels(dialog: OptionsMenuDialog): List<String> {
        val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)
        val count = rv.adapter?.itemCount ?: 0
        return (0 until count).mapNotNull { idx ->
            rv.findViewHolderForAdapterPosition(idx)?.itemView?.findViewById<TextView>(R.id.tv_option_label)?.text?.toString()
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> anyKotlin(): T {
        org.mockito.Mockito.any<T>()
        return null as T
    }
}
