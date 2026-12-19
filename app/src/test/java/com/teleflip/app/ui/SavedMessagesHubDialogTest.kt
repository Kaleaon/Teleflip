// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.app.Activity
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.SavedMessagesTopicKind
import com.teleflip.app.model.SavedMessagesTopicModel
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mockito.any
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class SavedMessagesHubDialogTest {
    private fun createActivity(themeResId: Int = R.style.Theme_TeleFlip): AppCompatActivity {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java)
        controller.get().setTheme(themeResId)
        return controller.setup().get()
    }

    private fun sampleRows(
        count: Int,
        onPicked: (String) -> Unit,
    ): List<SavedHubRow> =
        (1..count).map { idx ->
            SavedHubRow(
                id = "row_$idx",
                title = "Topic $idx",
                subtitle = "Preview $idx",
                action = { onPicked("row_$idx") },
            )
        }

    @Test
    fun digitShortcutAndPaginationWorkEndToEnd() {
        val activity: Activity = createActivity()
        var picked: String? = null
        val dialog =
            SavedMessagesHubDialog(
                context = activity,
                items = sampleRows(12) { picked = it },
                totalCountLabel = "12",
            )
        dialog.show()

        val title = dialog.findViewById<TextView>(R.id.tv_saved_hub_title)
        assertTrue(title.text.toString().contains("1/2"))
        assertEquals(0, dialog.currentPage)

        // D-pad Right advances to page 2 (items 10..12)
        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)))
        assertEquals(1, dialog.currentPage)
        assertTrue(title.text.toString().contains("2/2"))

        // Pressing digit 2 on page 2 activates item 11 ("row_11") and dismisses
        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_2, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)))
        assertEquals("row_11", picked)
        assertFalse(dialog.isShowing)
    }

    @Test
    fun optionsSoftkeyAndLightThemeRenderCleanly() {
        val activity = createActivity(R.style.Theme_TeleFlip_Light)
        var optionsOpened = false
        val dialog =
            SavedMessagesHubDialog(
                context = activity,
                items = sampleRows(3) {},
                totalCountLabel = "3",
                statusMessage = "Tags require Telegram Premium",
                onOptions = { optionsOpened = true },
            )
        dialog.show()

        val status = dialog.findViewById<TextView>(R.id.tv_saved_hub_status)
        assertEquals("Tags require Telegram Premium", status.text.toString())

        // LSK triggers Options
        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_MENU, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MENU)))
        assertTrue(optionsOpened)
        assertFalse(dialog.isShowing)
    }

    @Test
    fun updateContentDiffsVisiblePageWithoutNotifyDataSetChangedAndPreservesFocus() {
        val activity = createActivity()
        var picked: String? = null
        val dialog =
            SavedMessagesHubDialog(
                context = activity,
                items = sampleRows(5) { picked = it },
                totalCountLabel = "5",
            )
        dialog.show()
        shadowOf(Looper.getMainLooper()).idle()

        val rv = dialog.findViewById<RecyclerView>(R.id.rv_saved_hub_items)
        rv.measure(
            View.MeasureSpec.makeMeasureSpec(240, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
        )
        rv.layout(0, 0, 240, 320)

        val adapter = rv.adapter!!
        var fullDataSetResets = 0
        var rangeChanges = 0
        adapter.registerAdapterDataObserver(
            object : RecyclerView.AdapterDataObserver() {
                override fun onChanged() {
                    fullDataSetResets++
                }

                override fun onItemRangeChanged(
                    positionStart: Int,
                    itemCount: Int,
                ) {
                    rangeChanges += itemCount
                }

                override fun onItemRangeChanged(
                    positionStart: Int,
                    itemCount: Int,
                    payload: Any?,
                ) {
                    rangeChanges += itemCount
                }
            },
        )

        // Focus row at position 2 before update
        val row2View = rv.findViewHolderForAdapterPosition(2)!!.itemView
        assertTrue(row2View.requestFocus())

        // Update only row 2's title (index 1); layout (row IDs and count) is unchanged
        val updatedRows =
            (1..5).map { idx ->
                val title = if (idx == 2) "Resolved Alice" else "Topic $idx"
                SavedHubRow(
                    id = "row_$idx",
                    title = title,
                    subtitle = "Preview $idx",
                    action = { picked = "updated_$idx" },
                )
            }
        dialog.updateContent(newItems = updatedRows, newCountLabel = "5")
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(0, fullDataSetResets)
        assertEquals(1, rangeChanges)
        assertTrue(row2View.isFocused)

        // Digit shortcut 2 invokes updated action
        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_2, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)))
        assertEquals("updated_2", picked)
    }

    @Test
    fun showPinTopicMenuSkipsReopeningHubWhenActivityIsFinishing() {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java)
        controller.get().setTheme(R.style.Theme_TeleFlip)
        val activity = controller.setup().get()

        val topic =
            SavedMessagesTopicModel(
                topicId = 77L,
                kind = SavedMessagesTopicKind.MY_NOTES,
                title = "My Notes",
                isPinned = false,
                order = 100L,
            )
        var capturedPinCallback: ((Boolean, String?) -> Unit)? = null
        val tm = mock(TelegramManager::class.java)
        `when`(tm.savedMessagesTopics).thenReturn(MutableStateFlow(listOf(topic)))
        `when`(tm.savedMessagesTags).thenReturn(MutableStateFlow(emptyMap()))
        `when`(tm.savedMessagesTopicCount).thenReturn(MutableStateFlow(1))
        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            capturedPinCallback = invocation.getArgument(2) as (Boolean, String?) -> Unit
            Unit
        }.`when`(tm).toggleSavedMessagesTopicPin(eq(77L), eq(false), anyNonNull())

        val host =
            object : SavedMessagesHost {
                override fun openConversation(
                    chat: ChatModel,
                    forceConversation: Boolean,
                ) = Unit

                override fun refreshActiveSavedMessagesUI(chat: ChatModel) = Unit
            }
        val dialogs =
            SavedMessagesDialogs(
                activity = activity,
                telegramManager = tm,
                notify = { _, _ -> },
                commitInputEngines = {},
                host = host,
            )
        val savedChat =
            ChatModel(
                id = 999L,
                title = "Saved Messages",
                lastMessage = "",
                time = "",
                unreadCount = 0,
                chatType = ChatType.DIRECT,
                avatarLetters = "S",
                isSavedMessages = true,
            )

        // Open hub -> pick "Pin or Unpin Topic" (row 4: All, Tags, My Notes, Pin or Unpin Topic)
        dialogs.showSavedMessagesHub(savedChat)
        val hubDialog = ShadowDialog.getLatestDialog() as SavedMessagesHubDialog
        assertTrue(hubDialog.onKeyDown(KeyEvent.KEYCODE_4, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_4)))

        // Pick option 1 in Pin or Unpin Topic menu
        val pinMenu = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertTrue(pinMenu.onKeyDown(KeyEvent.KEYCODE_1, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1)))
        assertTrue(capturedPinCallback != null)

        // Finish activity before async pin callback returns
        ShadowDialog.reset()
        activity.finish()
        assertTrue(activity.isFinishing)

        capturedPinCallback?.invoke(true, null)
        shadowOf(Looper.getMainLooper()).idle()

        // Must NOT reopen SavedMessagesHubDialog on finishing activity
        assertEquals(null, ShadowDialog.getLatestDialog())
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> anyNonNull(): T {
        any<T>()
        return null as T
    }
}
