package com.teleflip.app.ui

import android.view.KeyEvent
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.model.BotControlsGrid
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

@RunWith(AndroidJUnit4::class)
@Config(sdk = [28], qualifiers = "w320dp-h533dp-hdpi")
class BotControlsDialogTest {
    private lateinit var activity: AppCompatActivity

    @Before
    fun setUp() {
        activity = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume().get()
        activity.setTheme(R.style.Theme_TeleFlip)
    }

    @Test
    fun unevenRowsKeepDistinctVisualSpanGroups() {
        val rows = buildUnevenRows {}
        val dialog = BotControlsDialog(activity, "Bot controls", rows)
        dialog.show()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)
        assertNotNull(rv)
        val layoutManager = rv.layoutManager as? GridLayoutManager
        assertNotNull(layoutManager)
        assertEquals(6, layoutManager!!.spanCount)

        val lookup = layoutManager.spanSizeLookup
        assertEquals(listOf(3, 3, 2, 2, 2, 6), (0 until 6).map { lookup.getSpanSize(it) })
        assertEquals(
            listOf(0, 0, 1, 1, 1, 2),
            (0 until 6).map { lookup.getSpanGroupIndex(it, layoutManager.spanCount) },
        )

        val itemViews = (0 until 6).map { requireNotNull(rv.findViewHolderForAdapterPosition(it)).itemView }
        // Each logical row sits on its own visual row (same top within a row, strictly below previous row).
        assertEquals(itemViews[0].top, itemViews[1].top)
        assertTrue(itemViews[2].top > itemViews[0].top)
        assertEquals(itemViews[2].top, itemViews[3].top)
        assertEquals(itemViews[3].top, itemViews[4].top)
        assertTrue(itemViews[5].top > itemViews[2].top)
        // Balanced widths within each row, and single-button row spans the full width.
        assertEquals(itemViews[0].width, itemViews[1].width)
        assertEquals(itemViews[2].width, itemViews[3].width)
        assertEquals(itemViews[3].width, itemViews[4].width)
        assertTrue(itemViews[5].width > itemViews[0].width)

        dialog.dismiss()
    }

    @Test
    fun dispatchKeyEventRoutesDpadStrictlyThroughBotControlsGrid() {
        val rowSizes = listOf(2, 3, 1)
        val dialog = BotControlsDialog(activity, "Bot controls", buildUnevenRows {})
        dialog.show()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)
        assertNotNull(rv)
        assertEquals(0, focusedAdapterPosition(dialog, rv))

        val steps =
            listOf(
                KeyEvent.KEYCODE_DPAD_RIGHT to BotControlsGrid.Direction.RIGHT,
                KeyEvent.KEYCODE_DPAD_RIGHT to BotControlsGrid.Direction.RIGHT,
                KeyEvent.KEYCODE_DPAD_RIGHT to BotControlsGrid.Direction.RIGHT,
                KeyEvent.KEYCODE_DPAD_RIGHT to BotControlsGrid.Direction.RIGHT,
                KeyEvent.KEYCODE_DPAD_UP to BotControlsGrid.Direction.UP,
                KeyEvent.KEYCODE_DPAD_DOWN to BotControlsGrid.Direction.DOWN,
                KeyEvent.KEYCODE_DPAD_RIGHT to BotControlsGrid.Direction.RIGHT,
                KeyEvent.KEYCODE_DPAD_DOWN to BotControlsGrid.Direction.DOWN,
                KeyEvent.KEYCODE_DPAD_UP to BotControlsGrid.Direction.UP,
                KeyEvent.KEYCODE_DPAD_LEFT to BotControlsGrid.Direction.LEFT,
            )

        var expected = 0
        for ((keyCode, direction) in steps) {
            expected = BotControlsGrid.move(rowSizes, expected, direction)
            assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode)))
            // Bound view holders must receive focus synchronously so rapid presses never read stale focus.
            assertEquals(expected, focusedAdapterPosition(dialog, rv))
        }

        dialog.dismiss()
    }

    @Test
    fun numericShortcutCenterSoftkeyClickAndBackRemainFunctional() {
        val selected = mutableListOf<Int>()

        val shortcutDialog = BotControlsDialog(activity, "Bot controls", buildUnevenRows { selected.add(it) })
        shortcutDialog.show()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertTrue(shortcutDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_3)))
        assertFalse(shortcutDialog.isShowing)
        assertEquals(listOf(3), selected)

        val centerDialog = BotControlsDialog(activity, "Bot controls", buildUnevenRows { selected.add(it) })
        centerDialog.show()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertTrue(centerDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        assertTrue(centerDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)))
        assertFalse(centerDialog.isShowing)
        assertEquals(listOf(3, 3), selected)

        val clickDialog = BotControlsDialog(activity, "Bot controls", buildUnevenRows { selected.add(it) })
        clickDialog.show()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val clickRv = clickDialog.findViewById<RecyclerView>(R.id.rv_menu_options)
        clickRv.findViewHolderForAdapterPosition(5)?.itemView?.performClick()
        assertFalse(clickDialog.isShowing)
        assertEquals(listOf(3, 3, 6), selected)

        val backDialog = BotControlsDialog(activity, "Bot controls", buildUnevenRows { selected.add(it) })
        backDialog.show()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertTrue(backDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK)))
        assertFalse(backDialog.isShowing)
        assertEquals(listOf(3, 3, 6), selected)
    }

    private fun buildUnevenRows(onSelect: (Int) -> Unit): List<List<MenuOption>> =
        listOf(
            listOf(
                MenuOption(1, "Row 1 A") { onSelect(1) },
                MenuOption(2, "Row 1 B") { onSelect(2) },
            ),
            listOf(
                MenuOption(3, "Row 2 A") { onSelect(3) },
                MenuOption(4, "Row 2 B") { onSelect(4) },
                MenuOption(5, "Row 2 C") { onSelect(5) },
            ),
            listOf(
                MenuOption(6, "Row 3 A") { onSelect(6) },
            ),
        )

    private fun focusedAdapterPosition(
        dialog: BotControlsDialog,
        rv: RecyclerView,
    ): Int? {
        val focused = dialog.currentFocus ?: return null
        return rv.findContainingViewHolder(focused)?.bindingAdapterPosition
    }
}
