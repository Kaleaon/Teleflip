package com.teleflip.app.ui

import android.app.Activity
import android.content.Context
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.calls.CallLogEntry
import com.teleflip.app.calls.CallOutcome
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageStatus
import com.teleflip.app.telegram.TelegramManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.robolectric.Robolectric
import org.robolectric.Shadows

@RunWith(AndroidJUnit4::class)
class ListFocusPreservationTest {
    @Test
    fun testChatListAdapterPreservesFocusOnItemId() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)

        val recyclerView = RecyclerView(activity)
        recyclerView.layoutManager = LinearLayoutManager(activity)
        activity.setContentView(recyclerView)

        val adapter = ChatListAdapter(onChatSelected = {})
        recyclerView.adapter = adapter

        val chat1 = ChatModel(101L, "Chat 1", "Msg 1", "10:00", 0, ChatType.DIRECT, "C1")
        val chat2 = ChatModel(102L, "Chat 2", "Msg 2", "10:05", 0, ChatType.DIRECT, "C2")

        adapter.submitList(listOf(chat1, chat2))
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        recyclerView.measure(
            View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
        )
        recyclerView.layout(0, 0, 400, 800)

        val holder1 = recyclerView.findViewHolderForAdapterPosition(0)
        assertNotNull("ViewHolder for position 0 should exist", holder1)
        holder1!!.itemView.requestFocus()
        assertTrue("Position 0 should have focus", holder1.itemView.hasFocus())

        // Reorder list: chat2 first, chat1 second
        val reorderedChats = listOf(chat2, chat1)
        var commitExecuted = false
        adapter.submitList(reorderedChats, Runnable { commitExecuted = true })
        Thread.sleep(100)
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertTrue("Commit callback should execute", commitExecuted)
        // Chat 1 is now at position 1
        val holderChat1New = recyclerView.findViewHolderForAdapterPosition(1)
        assertNotNull("ViewHolder at position 1 should exist", holderChat1New)
        assertTrue("Chat 1 at new position should retain focus", holderChat1New!!.itemView.hasFocus())

        controller.destroy()
    }

    @Test
    fun testChatListAdapterFallbackFocusWhenItemDeleted() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)

        val recyclerView = RecyclerView(activity)
        recyclerView.layoutManager = LinearLayoutManager(activity)
        activity.setContentView(recyclerView)

        val adapter = ChatListAdapter(onChatSelected = {})
        recyclerView.adapter = adapter

        val chat1 = ChatModel(101L, "Chat 1", "Msg 1", "10:00", 0, ChatType.DIRECT, "C1")
        val chat2 = ChatModel(102L, "Chat 2", "Msg 2", "10:05", 0, ChatType.DIRECT, "C2")

        adapter.submitList(listOf(chat1, chat2))
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        recyclerView.measure(
            View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
        )
        recyclerView.layout(0, 0, 400, 800)

        val holder2 = recyclerView.findViewHolderForAdapterPosition(1)
        assertNotNull(holder2)
        holder2!!.itemView.requestFocus()

        // Submit list with chat2 deleted
        adapter.submitList(listOf(chat1))
        Thread.sleep(100)
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val holder1 = recyclerView.findViewHolderForAdapterPosition(0)
        assertNotNull(holder1)
        assertTrue("Focus should fallback to nearest position 0 when item deleted", holder1!!.itemView.hasFocus())

        controller.destroy()
    }

    @Test
    fun testMessageAdapterPreservesFocusOnMessageId() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)

        val recyclerView = RecyclerView(activity)
        recyclerView.layoutManager = LinearLayoutManager(activity)
        activity.setContentView(recyclerView)

        val adapter = MessageAdapter()
        recyclerView.adapter = adapter

        val msg1 = MessageModel(201L, 1L, "Alice", "Hello", "10:00", false, MessageStatus.READ)
        val msg2 = MessageModel(202L, 1L, "Bob", "World", "10:01", false, MessageStatus.READ)

        adapter.submitList(listOf(msg1, msg2))
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        recyclerView.measure(
            View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
        )
        recyclerView.layout(0, 0, 400, 800)

        val holder2 = recyclerView.findViewHolderForAdapterPosition(1)
        assertNotNull(holder2)
        holder2!!.itemView.requestFocus()

        // Update list: msg2 text modified
        val msg2Updated = msg2.copy(text = "World (edited)")
        var commitExecuted = false
        adapter.submitList(listOf(msg1, msg2Updated), Runnable { commitExecuted = true })
        Thread.sleep(100)
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertTrue(commitExecuted)
        val holder2New = recyclerView.findViewHolderForAdapterPosition(1)
        assertNotNull(holder2New)
        assertTrue("Message 2 should retain focus across list update", holder2New!!.itemView.hasFocus())

        controller.destroy()
    }

    @Test
    fun testSearchDialogPreservesSearchInputAndTabFocus() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)

        val tm = mock(TelegramManager::class.java)
        val dialog = SearchDialog(activity, tm, {}, { _, _ -> })
        dialog.show()

        val etSearchInput = dialog.findViewById<com.teleflip.app.ui.LabeledInputView>(R.id.liv_search_input).editText
        val tabChats = dialog.findViewById<TextView>(R.id.tab_search_chats)
        val tabContacts = dialog.findViewById<TextView>(R.id.tab_search_contacts)

        assertTrue("Input should be focused initially", etSearchInput.hasFocus())

        // Switching tab while input is focused keeps focus on input
        dialog.selectTab(SearchDialog.SearchTab.CONTACTS)
        assertTrue("Focus should remain on search input after selectTab", etSearchInput.hasFocus())

        // Focus tab directly
        tabContacts.isFocusableInTouchMode = true
        tabContacts.requestFocus()
        assertTrue("Tab Contacts should have focus", tabContacts.hasFocus())

        // Switching tab while tab is focused shifts focus to selected tab
        dialog.selectTab(SearchDialog.SearchTab.CHATS)
        assertTrue("Focus should move to Tab Chats when switching tabs from tab bar", tabChats.hasFocus())

        dialog.dismiss()
        controller.destroy()
    }

    @Test
    fun testSearchDialogDpadDownEmptyListRetainsInputAndTabFocus() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)

        val tm = mock(TelegramManager::class.java)
        val dialog = SearchDialog(activity, tm, {}, { _, _ -> })
        dialog.show()

        val etSearchInput = dialog.findViewById<com.teleflip.app.ui.LabeledInputView>(R.id.liv_search_input).editText
        val tabChats = dialog.findViewById<TextView>(R.id.tab_search_chats)

        // D-pad DOWN on empty search results moves focus to active tab
        assertTrue(etSearchInput.hasFocus())
        val dpadDown = KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN, 0)
        dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_DOWN, dpadDown)
        assertTrue("D-pad DOWN on empty results should focus active tab", tabChats.hasFocus())

        // D-pad DOWN on empty search results when tab is focused keeps focus on tab
        dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_DOWN, dpadDown)
        assertTrue("D-pad DOWN on empty results should keep focus on tab", tabChats.hasFocus())

        dialog.dismiss()
        controller.destroy()
    }

    @Test
    fun testCallLogAdapterPreservesFocusOnMessageId() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)

        val recyclerView = TrackingRecyclerView(activity)
        recyclerView.layoutManager = LinearLayoutManager(activity)
        activity.setContentView(recyclerView)

        val adapter = CallLogAdapter()
        recyclerView.adapter = adapter

        val call1 = sampleCallLogEntry(301L, "Alice")
        val call2 = sampleCallLogEntry(302L, "Bob")

        adapter.submitList(listOf(call1, call2))
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        layoutRecyclerView(recyclerView, height = 800)

        val holder1 = recyclerView.findViewHolderForAdapterPosition(0)
        assertNotNull("ViewHolder for position 0 should exist", holder1)
        holder1!!.itemView.requestFocus()
        assertTrue("Position 0 should have focus", holder1.itemView.hasFocus())

        var commitExecuted = false
        adapter.submitList(listOf(call2, call1), Runnable { commitExecuted = true })
        drainDiffAndMainLooper()

        assertTrue("Commit callback should execute", commitExecuted)
        val holderCall1New = recyclerView.findViewHolderForAdapterPosition(1)
        assertNotNull("ViewHolder at position 1 should exist", holderCall1New)
        assertTrue("Call 1 at new position should retain focus", holderCall1New!!.itemView.hasFocus())
        assertEquals(
            "Visible row focus restoration should not register an attach listener",
            0,
            recyclerView.activeAttachListeners.size,
        )

        controller.destroy()
    }

    @Test
    fun testChatListAdapterRepeatedOffScreenUpdatesBoundAttachListenersToOne() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)

        val recyclerView = TrackingRecyclerView(activity)
        recyclerView.layoutManager = LinearLayoutManager(activity)
        activity.setContentView(recyclerView)

        val adapter = ChatListAdapter(onChatSelected = {})
        recyclerView.adapter = adapter

        val initialItems = (0 until 80).map { index -> sampleChat(1000L + index, "Chat $index") }
        adapter.submitList(initialItems)
        drainDiffAndMainLooper()
        layoutRecyclerView(recyclerView, height = 1000)

        var currentItems = initialItems
        val emissions = 6
        recyclerView.deferLayout = true
        repeat(emissions) { step ->
            val holder0 = recyclerView.findViewHolderForAdapterPosition(0)
            assertNotNull("Position 0 should be bound at step $step", holder0)
            holder0!!.itemView.requestFocus()
            assertTrue("Position 0 should have focus at step $step", holder0.itemView.hasFocus())

            // Move the focused item from position 0 to the off-screen tail.
            val movedItem = currentItems.first()
            currentItems = currentItems.drop(1) + movedItem
            adapter.submitList(currentItems)
            drainDiffAndMainLooper()

            assertEquals(
                "Active attach listener count must stay bounded at 1 (O(1)) on step $step instead of O(N)",
                1,
                recyclerView.activeAttachListeners.size,
            )
        }
        assertEquals(
            "All $emissions off-screen emissions should have exercised the attach listener path",
            emissions,
            recyclerView.totalAttachListenersAdded,
        )
        assertTrue(
            "Registered listener count should be strictly bounded below emission count ($emissions)",
            recyclerView.activeAttachListeners.size < emissions,
        )

        // Laying out after scroll attaches the target row, focuses it, and clears the tracked listener.
        recyclerView.deferLayout = false
        recyclerView.requestLayout()
        layoutRecyclerView(recyclerView, height = 1000)
        val targetHolder = recyclerView.findViewHolderForAdapterPosition(currentItems.lastIndex)
        assertNotNull("Off-screen target row should now be attached", targetHolder)
        assertTrue("Off-screen target row should receive focus on attach", targetHolder!!.itemView.hasFocus())
        assertEquals(
            "Attach listener should be removed once target row attaches",
            0,
            recyclerView.activeAttachListeners.size,
        )

        controller.destroy()
    }

    @Test
    fun testMessageAdapterRepeatedOffScreenUpdatesBoundAttachListenersToOne() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)

        val recyclerView = TrackingRecyclerView(activity)
        recyclerView.layoutManager = LinearLayoutManager(activity)
        activity.setContentView(recyclerView)

        val adapter = MessageAdapter()
        recyclerView.adapter = adapter

        val initialItems = (0 until 80).map { index -> sampleMessage(2000L + index, "Message $index") }
        adapter.submitList(initialItems)
        drainDiffAndMainLooper()
        layoutRecyclerView(recyclerView, height = 1000)

        var currentItems = initialItems
        val emissions = 6
        recyclerView.deferLayout = true
        repeat(emissions) { step ->
            val holder0 = recyclerView.findViewHolderForAdapterPosition(0)
            assertNotNull("Position 0 should be bound at step $step", holder0)
            holder0!!.itemView.requestFocus()
            assertTrue("Position 0 should have focus at step $step", holder0.itemView.hasFocus())

            val movedItem = currentItems.first()
            currentItems = currentItems.drop(1) + movedItem
            adapter.submitList(currentItems)
            drainDiffAndMainLooper()

            assertEquals(
                "Active attach listener count must stay bounded at 1 (O(1)) on step $step instead of O(N)",
                1,
                recyclerView.activeAttachListeners.size,
            )
        }
        assertEquals(emissions, recyclerView.totalAttachListenersAdded)

        recyclerView.deferLayout = false
        recyclerView.requestLayout()
        layoutRecyclerView(recyclerView, height = 1000)
        val targetHolder = recyclerView.findViewHolderForAdapterPosition(currentItems.lastIndex)
        assertNotNull("Off-screen target row should now be attached", targetHolder)
        assertTrue("Off-screen target row should receive focus on attach", targetHolder!!.itemView.hasFocus())
        assertEquals(
            "Attach listener should be removed once target row attaches",
            0,
            recyclerView.activeAttachListeners.size,
        )

        controller.destroy()
    }

    @Test
    fun testCallLogAdapterRepeatedOffScreenUpdatesBoundAttachListenersToOne() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)

        val recyclerView = TrackingRecyclerView(activity)
        recyclerView.layoutManager = LinearLayoutManager(activity)
        activity.setContentView(recyclerView)

        val adapter = CallLogAdapter()
        recyclerView.adapter = adapter

        val initialItems = (0 until 80).map { index -> sampleCallLogEntry(3000L + index, "Caller $index") }
        adapter.submitList(initialItems)
        drainDiffAndMainLooper()
        layoutRecyclerView(recyclerView, height = 1000)

        var currentItems = initialItems
        val emissions = 6
        recyclerView.deferLayout = true
        repeat(emissions) { step ->
            val holder0 = recyclerView.findViewHolderForAdapterPosition(0)
            assertNotNull("Position 0 should be bound at step $step", holder0)
            holder0!!.itemView.requestFocus()
            assertTrue("Position 0 should have focus at step $step", holder0.itemView.hasFocus())

            val movedItem = currentItems.first()
            currentItems = currentItems.drop(1) + movedItem
            adapter.submitList(currentItems)
            drainDiffAndMainLooper()

            assertEquals(
                "Active attach listener count must stay bounded at 1 (O(1)) on step $step instead of O(N)",
                1,
                recyclerView.activeAttachListeners.size,
            )
        }
        assertEquals(emissions, recyclerView.totalAttachListenersAdded)

        recyclerView.deferLayout = false
        recyclerView.requestLayout()
        layoutRecyclerView(recyclerView, height = 1000)
        val targetHolder = recyclerView.findViewHolderForAdapterPosition(currentItems.lastIndex)
        assertNotNull("Off-screen target row should now be attached", targetHolder)
        assertTrue("Off-screen target row should receive focus on attach", targetHolder!!.itemView.hasFocus())
        assertEquals(
            "Attach listener should be removed once target row attaches",
            0,
            recyclerView.activeAttachListeners.size,
        )

        controller.destroy()
    }

    @Test
    fun testAdapterDetachRemovesPendingAttachListenerForAllAdapters() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)

        // 1. ChatListAdapter: detach by swapping to another adapter (like SearchDialog switching tabs)
        run {
            val recyclerView = TrackingRecyclerView(activity)
            recyclerView.layoutManager = LinearLayoutManager(activity)
            activity.setContentView(recyclerView)

            val adapter = ChatListAdapter(onChatSelected = {})
            recyclerView.adapter = adapter

            val items = (0 until 40).map { index -> sampleChat(4000L + index, "Chat $index") }
            adapter.submitList(items)
            drainDiffAndMainLooper()
            layoutRecyclerView(recyclerView, height = 200)

            recyclerView.deferLayout = true
            recyclerView.findViewHolderForAdapterPosition(0)!!.itemView.requestFocus()
            adapter.submitList(items.drop(1) + items.first())
            drainDiffAndMainLooper()
            assertEquals(1, recyclerView.activeAttachListeners.size)

            recyclerView.adapter = ChatListAdapter(onChatSelected = {})
            assertEquals(
                "Detaching ChatListAdapter must immediately remove pending attach listener",
                0,
                recyclerView.activeAttachListeners.size,
            )
        }

        // 2. MessageAdapter: detach while attach listener is pending
        run {
            val recyclerView = TrackingRecyclerView(activity)
            recyclerView.layoutManager = LinearLayoutManager(activity)
            activity.setContentView(recyclerView)

            val adapter = MessageAdapter()
            recyclerView.adapter = adapter

            val items = (0 until 40).map { index -> sampleMessage(5000L + index, "Msg $index") }
            adapter.submitList(items)
            drainDiffAndMainLooper()
            layoutRecyclerView(recyclerView, height = 200)

            recyclerView.deferLayout = true
            recyclerView.findViewHolderForAdapterPosition(0)!!.itemView.requestFocus()
            adapter.submitList(items.drop(1) + items.first())
            drainDiffAndMainLooper()
            assertEquals(1, recyclerView.activeAttachListeners.size)

            recyclerView.adapter = null
            assertEquals(
                "Detaching MessageAdapter must immediately remove pending attach listener",
                0,
                recyclerView.activeAttachListeners.size,
            )
        }

        // 3. CallLogAdapter: detach while attach listener is pending
        run {
            val recyclerView = TrackingRecyclerView(activity)
            recyclerView.layoutManager = LinearLayoutManager(activity)
            activity.setContentView(recyclerView)

            val adapter = CallLogAdapter()
            recyclerView.adapter = adapter

            val items = (0 until 40).map { index -> sampleCallLogEntry(6000L + index, "Peer $index") }
            adapter.submitList(items)
            drainDiffAndMainLooper()
            layoutRecyclerView(recyclerView, height = 200)

            recyclerView.deferLayout = true
            recyclerView.findViewHolderForAdapterPosition(0)!!.itemView.requestFocus()
            adapter.submitList(items.drop(1) + items.first())
            drainDiffAndMainLooper()
            assertEquals(1, recyclerView.activeAttachListeners.size)

            recyclerView.adapter = null
            assertEquals(
                "Detaching CallLogAdapter must immediately remove pending attach listener",
                0,
                recyclerView.activeAttachListeners.size,
            )
        }

        controller.destroy()
    }

    @Test
    fun testFocusRestorerCancelsPendingRunnableOnDetachAndCleansUpOnReattach() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)

        val rv1 = TrackingRecyclerView(activity)
        rv1.layoutManager = LinearLayoutManager(activity)
        val rv2 = TrackingRecyclerView(activity)
        rv2.layoutManager = LinearLayoutManager(activity)
        activity.setContentView(rv1)

        val restorer = RecyclerViewFocusRestorer()
        restorer.onAttachedToRecyclerView(rv1)

        // Post a focus restoration and detach before the main looper runs it
        val removedBefore = rv1.removedCallbacksCount
        restorer.restoreFocusTo(rv1, 25)
        restorer.onDetachedFromRecyclerView(rv1)
        assertTrue(
            "Detaching should cancel pending posted focus runnable",
            rv1.removedCallbacksCount > removedBefore,
        )
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals(
            "Cancelled focus runnable must not register an attach listener",
            0,
            rv1.activeAttachListeners.size,
        )

        // Re-attach to rv1, register an attach listener, then attach to rv2
        restorer.onAttachedToRecyclerView(rv1)
        restorer.restoreFocusTo(rv1, 25)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, rv1.activeAttachListeners.size)

        restorer.onAttachedToRecyclerView(rv2)
        assertEquals(
            "Attaching to a new RecyclerView must remove pending attach listener from the old one",
            0,
            rv1.activeAttachListeners.size,
        )
        assertEquals(rv2, restorer.attachedRecyclerView)

        controller.destroy()
    }

    private fun layoutRecyclerView(
        recyclerView: RecyclerView,
        height: Int,
    ) {
        recyclerView.measure(
            View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
        )
        recyclerView.layout(0, 0, 400, height)
    }

    private fun drainDiffAndMainLooper() {
        Thread.sleep(100)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    private fun sampleChat(
        id: Long,
        title: String,
    ): ChatModel = ChatModel(id, title, "Last msg", "10:00", 0, ChatType.DIRECT, "CH")

    private fun sampleMessage(
        id: Long,
        text: String,
    ): MessageModel = MessageModel(id, 1L, "Alice", text, "10:00", false, MessageStatus.READ)

    private fun sampleCallLogEntry(
        id: Long,
        peerName: String,
    ): CallLogEntry =
        CallLogEntry(
            messageId = id,
            chatId = 10L + id,
            userId = 20L + id,
            peerName = peerName,
            avatarLetters = "AL",
            avatarFilePath = null,
            isOutgoing = false,
            isVideo = false,
            outcome = CallOutcome.COMPLETED,
            durationSec = 42,
            dateSec = 1_700_000_000,
            timeLabel = "10:00",
        )

    private class TrackingRecyclerView(context: Context) : RecyclerView(context) {
        val activeAttachListeners = mutableSetOf<OnChildAttachStateChangeListener>()
        var totalAttachListenersAdded = 0
        var removedCallbacksCount = 0
        var deferLayout = false

        override fun requestLayout() {
            if (deferLayout) {
                return
            }
            super.requestLayout()
        }

        override fun addOnChildAttachStateChangeListener(listener: OnChildAttachStateChangeListener) {
            totalAttachListenersAdded++
            activeAttachListeners.add(listener)
            super.addOnChildAttachStateChangeListener(listener)
        }

        override fun removeOnChildAttachStateChangeListener(listener: OnChildAttachStateChangeListener) {
            activeAttachListeners.remove(listener)
            super.removeOnChildAttachStateChangeListener(listener)
        }

        override fun removeCallbacks(action: Runnable?): Boolean {
            if (action != null) {
                removedCallbacksCount++
            }
            return super.removeCallbacks(action)
        }
    }
}
