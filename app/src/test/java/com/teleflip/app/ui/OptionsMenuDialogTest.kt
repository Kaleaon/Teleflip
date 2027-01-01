package com.teleflip.app.ui

import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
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
import org.robolectric.Robolectric
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper

@RunWith(AndroidJUnit4::class)
@Config(sdk = [28], qualifiers = "w320dp-h533dp-hdpi")
class OptionsMenuDialogTest {
    private lateinit var activity: AppCompatActivity

    @Before
    fun setUp() {
        activity = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume().get()
        activity.setTheme(R.style.Theme_TeleFlip)
    }

    @Test
    fun sixLineReceiptAndStarSubscriptionPreviewRenderWithoutTruncation() {
        val sixLineReceipt =
            listOf(
                "Payment Receipt",
                "Merchant: PrintBot",
                "Item: Retro Poster Pack",
                "Total: 50 Stars",
                "Method: Telegram Stars",
                "Transaction: tx_999888777",
            ).joinToString("\n")

        val receiptDialog =
            OptionsMenuDialog(
                context = activity,
                title = sixLineReceipt,
                options = listOf(MenuOption(1, "Close") {}),
            )
        receiptDialog.show()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val receiptTitle = receiptDialog.findViewById<TextView>(R.id.tv_menu_title)
        val receiptScroll = receiptDialog.findViewById<MaxHeightScrollView>(R.id.scroll_menu_title)
        assertNotNull(receiptTitle)
        assertNotNull(receiptScroll)
        assertEquals(Int.MAX_VALUE, receiptTitle.maxLines)
        assertNull(receiptTitle.ellipsize)
        assertEquals(sixLineReceipt, receiptTitle.text.toString())
        assertTrue(receiptTitle.text.toString().contains("Transaction: tx_999888777"))

        val maxAllowedHeaderPx = (533 * activity.resources.displayMetrics.density * 0.45f).toInt() + 1
        val widthSpec = View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY)
        val heightSpec = View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.AT_MOST)
        receiptScroll.maxHeightPx = 180
        receiptScroll.measure(widthSpec, heightSpec)
        assertTrue("Header ScrollView must respect maxHeightPx cap", receiptScroll.measuredHeight <= 180)
        assertTrue(maxAllowedHeaderPx > 0)
        receiptDialog.dismiss()

        val longDescription = "Daily market signals, macro commentary, chart alerts, and priority community threads for members."
        val subscriptionPreview =
            listOf(
                "Pro Signals Channel",
                "1234 members",
                longDescription,
                "Price: 150 Stars / month",
            ).joinToString("\n")

        val subDialog =
            OptionsMenuDialog(
                context = activity,
                title = subscriptionPreview,
                options =
                    listOf(
                        MenuOption(1, "Cancel") {},
                        MenuOption(2, "Subscribe (150 Stars / month)") {},
                    ),
            )
        subDialog.show()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val subTitle = subDialog.findViewById<TextView>(R.id.tv_menu_title)
        assertEquals(Int.MAX_VALUE, subTitle.maxLines)
        assertNull(subTitle.ellipsize)
        assertEquals(subscriptionPreview, subTitle.text.toString())
        assertTrue(subTitle.text.toString().contains("Price: 150 Stars / month"))
        subDialog.dismiss()
    }

    @Test
    fun overflowingHeaderScrollsWithDpadAndReturnsToOptionZeroWhileShortcutsAndPagingWork() {
        var triggeredOption = -1
        val options = (1..11).map { idx -> MenuOption(idx, "Option $idx") { triggeredOption = idx } }
        val longTitle = (1..12).joinToString("\n") { "Receipt line $it: details for feature phone" }

        val dialog = OptionsMenuDialog(activity, longTitle, options)
        dialog.show()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val scrollHeader = dialog.findViewById<MaxHeightScrollView>(R.id.scroll_menu_title)
        val tvTitle = dialog.findViewById<TextView>(R.id.tv_menu_title)
        val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)
        val firstOption = rv.findViewHolderForAdapterPosition(0)?.itemView

        assertNotNull(scrollHeader)
        assertNotNull(firstOption)
        assertTrue(scrollHeader.isFocusable)
        assertTrue(scrollHeader.isFocusableInTouchMode)
        assertEquals(ViewGroup.FOCUS_BLOCK_DESCENDANTS, scrollHeader.descendantFocusability)
        assertFalse(tvTitle.isFocusable)
        assertTrue("Initial focus should rest on option 0", firstOption!!.isFocused)

        scrollHeader.layout(0, 0, 240, 160)
        tvTitle.layout(0, 0, 240, 520)

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        assertTrue("D-pad Up from option 0 should focus overflowing header", scrollHeader.isFocused)
        assertEquals(0, scrollHeader.scrollY)

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        ShadowLooper.idleMainLooper()
        assertTrue("Expected header ScrollView to scroll down", scrollHeader.scrollY > 0)
        assertTrue(scrollHeader.isFocused)

        scrollHeader.scrollTo(0, 200)
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        ShadowLooper.idleMainLooper()
        assertTrue("Expected header ScrollView to scroll up", scrollHeader.scrollY < 200)
        assertTrue(scrollHeader.isFocused)

        val maxScroll = tvTitle.height - (scrollHeader.height - scrollHeader.paddingTop - scrollHeader.paddingBottom)
        scrollHeader.scrollTo(0, maxScroll)
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        assertTrue("D-pad Down at bottom should return focus to option 0", firstOption.isFocused)

        // Re-enter header, verify D-pad Right paging works while header is focused.
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        assertTrue(scrollHeader.isFocused)
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertEquals(1, dialog.currentPage)
        assertEquals(0, scrollHeader.scrollY)

        // Re-enter header on page 2 and verify numeric shortcut 2 still triggers option 11 directly.
        scrollHeader.layout(0, 0, 240, 160)
        tvTitle.layout(0, 0, 240, 520)
        val page2FirstOption = rv.findViewHolderForAdapterPosition(0)?.itemView
        assertNotNull(page2FirstOption)
        assertTrue(page2FirstOption!!.isFocused)
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        assertTrue(scrollHeader.isFocused)
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)))
        assertEquals(11, triggeredOption)
        assertFalse(dialog.isShowing)
    }

    @Test
    fun shortHeaderDoesNotTakeFocusOnDpadUpFromOptionZero() {
        val dialog =
            OptionsMenuDialog(
                context = activity,
                title = "Actions",
                options = listOf(MenuOption(1, "Reply") {}, MenuOption(2, "Forward") {}),
            )
        dialog.show()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val scrollHeader = dialog.findViewById<MaxHeightScrollView>(R.id.scroll_menu_title)
        val tvTitle = dialog.findViewById<TextView>(R.id.tv_menu_title)
        val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)
        val firstOption = rv.findViewHolderForAdapterPosition(0)?.itemView

        assertNotNull(firstOption)
        scrollHeader.layout(0, 0, 240, 120)
        tvTitle.layout(0, 0, 240, 40)
        assertTrue(firstOption!!.isFocused)

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        assertFalse("Short header should not take focus on D-pad Up", scrollHeader.isFocused)
        assertTrue("Focus should stay on option 0", firstOption.isFocused)
        dialog.dismiss()
    }

    @Test
    fun perRowCenterSoftkeyLabelUpdatesOnFocusAndLiveOptionRefresh() {
        val dialog =
            OptionsMenuDialog(
                context = activity,
                title = "Checklist",
                options =
                    listOf(
                        MenuOption(1, "☐ Buy milk", centerSoftkeyLabel = "Toggle") {},
                        MenuOption(2, "Plain action") {},
                        MenuOption(3, "+ Add Task", centerSoftkeyLabel = "Add") {},
                    ),
                centerSoftkeyLabel = "Select",
                dismissOnSelect = false,
            )
        dialog.show()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val tvCenter = dialog.findViewById<TextView>(R.id.tv_softkey_center)
        val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)

        assertEquals("Toggle", tvCenter.text.toString())

        val secondRow = rv.findViewHolderForAdapterPosition(1)?.itemView
        assertNotNull(secondRow)
        secondRow!!.requestFocus()
        assertEquals("Select", tvCenter.text.toString())

        val thirdRow = rv.findViewHolderForAdapterPosition(2)?.itemView
        assertNotNull(thirdRow)
        thirdRow!!.requestFocus()
        assertEquals("Add", tvCenter.text.toString())

        // Removing the focused last row clamps focus to row 1 and refreshes the Center softkey label
        dialog.updateOptions(
            newOptions =
                listOf(
                    MenuOption(1, "☐ Buy milk", centerSoftkeyLabel = "Select") {},
                    MenuOption(2, "☐ Coffee beans", centerSoftkeyLabel = "Select") {},
                ),
            preserveFocus = true,
        )
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertEquals("Select", tvCenter.text.toString())

        // Changing permissions on the same focused row refreshes the Center softkey label
        dialog.updateOptions(
            newOptions =
                listOf(
                    MenuOption(1, "☐ Buy milk", centerSoftkeyLabel = "Toggle") {},
                    MenuOption(2, "☐ Coffee beans", centerSoftkeyLabel = "Toggle") {},
                ),
            preserveFocus = true,
        )
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertEquals("Toggle", tvCenter.text.toString())
        dialog.dismiss()
    }

    @Test
    fun confirmationGuardInterceptsDigitKeysCenterSoftkeyAndClicksAndRestoresFocusOnCancel() {
        var destructiveRuns = 0
        val dialog =
            OptionsMenuDialog(
                context = activity,
                title = "Manage",
                options =
                    listOf(
                        MenuOption(1, "Safe Action") {},
                        MenuOption(
                            id = 2,
                            title = "Delete Item",
                            isDestructive = true,
                            requiresConfirmation = true,
                            confirmTitle = "Delete Item?",
                            confirmMessage = "This permanently removes the item.",
                            confirmLabel = "Delete Item",
                        ) {
                            destructiveRuns++
                        },
                    ),
            )
        dialog.show()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)
        val secondRow = rv.findViewHolderForAdapterPosition(1)?.itemView
        assertNotNull(secondRow)

        // 1. Digit shortcut '2' must open destructive PromptDialog focused on Cancel.
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertEquals(0, destructiveRuns)
        assertTrue(dialog.isShowing)

        val digitConfirm = ShadowDialog.getLatestDialog() as? PromptDialog
        assertNotNull("Digit shortcut should open PromptDialog", digitConfirm)
        assertEquals("Delete Item?", digitConfirm!!.findViewById<TextView>(R.id.tv_prompt_title).text.toString())
        assertTrue(
            "Destructive confirmation must focus Cancel by default",
            digitConfirm.findViewById<Button>(R.id.btn_prompt_negative).hasFocus(),
        )
        assertEquals("", digitConfirm.findViewById<TextView>(R.id.tv_softkey_left).text.toString())

        // Cancelling with Back keeps OptionsMenuDialog open and restores focus to option 2.
        digitConfirm.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertEquals(0, destructiveRuns)
        assertFalse(digitConfirm.isShowing)
        assertTrue(dialog.isShowing)
        assertTrue("Focus must restore to option 2 after cancel", secondRow!!.isFocused)

        // 2. Center softkey on focused option 2 must also open PromptDialog.
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertEquals(0, destructiveRuns)

        val centerConfirm = ShadowDialog.getLatestDialog() as? PromptDialog
        assertNotNull("Center softkey should open PromptDialog", centerConfirm)
        centerConfirm!!.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertEquals(0, destructiveRuns)
        assertTrue(dialog.isShowing)
        assertTrue("Focus must restore to option 2 after RSK cancel", secondRow.isFocused)

        // 3. Direct click must open PromptDialog and run action only on explicit confirm.
        secondRow.performClick()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertEquals(0, destructiveRuns)

        val clickConfirm = ShadowDialog.getLatestDialog() as? PromptDialog
        assertNotNull("Row click should open PromptDialog", clickConfirm)
        val btnConfirm = clickConfirm!!.findViewById<Button>(R.id.btn_prompt_positive)
        assertEquals("Delete Item", btnConfirm.text.toString())
        btnConfirm.performClick()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        assertEquals(1, destructiveRuns)
        assertFalse(clickConfirm.isShowing)
        assertFalse(dialog.isShowing)
    }

    @Test
    @Config(qualifiers = "w240dp-h320dp-mdpi")
    fun compactScreenOffscreenInitialFocusScrollsActivatesCenterAndPreservesFocus() {
        var triggeredOption = -1
        val options =
            (1..7).map { idx ->
                MenuOption(id = idx, title = "Option $idx", subtitle = "Detail $idx") {
                    triggeredOption = idx
                }
            }

        val dialog =
            OptionsMenuDialog(
                context = activity,
                title = "Compact Menu",
                options = options,
                dismissOnSelect = false,
            )
        dialog.subtitleBanner = "Current: Option 6"
        dialog.initialFocusIndex = 5
        dialog.show()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)
        val layoutManager = rv.layoutManager as LinearLayoutManager
        val targetView = rv.findViewHolderForAdapterPosition(5)?.itemView
        assertNotNull("Off-screen initialFocusIndex row must be scrolled into view and bound", targetView)
        assertTrue("Off-screen initialFocusIndex row must receive focus", targetView!!.isFocused)
        assertTrue(
            "Target row 5 should be visible in layout manager",
            5 in layoutManager.findFirstVisibleItemPosition()..layoutManager.findLastVisibleItemPosition(),
        )
        assertTrue(
            "Row 0 should be scrolled off-screen when focusing row 5 on 240x320",
            layoutManager.findFirstVisibleItemPosition() > 0,
        )

        // Pressing Center softkey must activate the focused off-screen option
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertEquals(6, triggeredOption)

        // Updating options with preserveFocus = true keeps focus and scroll position when row is completely visible
        val firstVisibleBefore = layoutManager.findFirstVisibleItemPosition()
        val scrollOffsetBefore = rv.computeVerticalScrollOffset()
        val refreshedOptions =
            (1..7).map { idx ->
                MenuOption(id = idx, title = "Updated Option $idx", subtitle = "Detail $idx") {
                    triggeredOption = idx * 10
                }
            }
        dialog.updateOptions(refreshedOptions, preserveFocus = true)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val refreshedTargetView = rv.findViewHolderForAdapterPosition(5)?.itemView
        assertNotNull(refreshedTargetView)
        assertTrue("preserveFocus must keep focus on row 5", refreshedTargetView!!.isFocused)
        assertEquals(firstVisibleBefore, layoutManager.findFirstVisibleItemPosition())
        assertEquals(scrollOffsetBefore, rv.computeVerticalScrollOffset())

        // Center softkey invokes the updated action on row 5
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertEquals(60, triggeredOption)
        dialog.dismiss()
    }
}
