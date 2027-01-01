package com.teleflip.app.ui

import android.view.KeyEvent
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.model.GroupMember
import com.teleflip.app.model.GroupMembersPage
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
@Config(sdk = [28], qualifiers = "w320dp-h533dp-hdpi")
class GroupMembersDialogTest {
    private lateinit var controller: ActivityController<AppCompatActivity>
    private lateinit var activity: AppCompatActivity

    @Before
    fun setUp() {
        controller = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume().visible()
        activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)
    }

    @After
    fun tearDown() {
        ShadowDialog.getShownDialogs().forEach { dialog ->
            if (dialog.isShowing) dialog.dismiss()
        }
        controller.pause().stop().destroy()
        ShadowLooper.idleMainLooper()
    }

    private fun member(
        id: Long,
        name: String,
        role: String = "Member",
        status: String = "online",
        isAdmin: Boolean = role == "Admin" || role == "Owner",
        isCreator: Boolean = role == "Owner",
    ): GroupMember =
        GroupMember(
            userId = id,
            name = name,
            role = role,
            status = status,
            isAdmin = isAdmin,
            isCreator = isCreator,
        )

    @Test
    fun showsHeaderTabsSoftkeysAndSelectsMemberOnlyWhenListHasFocus() {
        val members =
            listOf(
                member(1L, "Maria Chen", role = "Admin", status = "online"),
                member(2L, "Marcus Rivera", role = "Owner", status = "offline"),
                member(3L, "Marta Kowalski", role = "Member", status = "online"),
            )
        var selected: GroupMember? = null
        var toolsOpened = false

        val dialog =
            GroupMembersDialog(
                context = activity,
                loadMembersPage = { _, _, cb ->
                    cb(GroupMembersPage(members, totalCount = 342, hasMore = true, nextOffset = 3), null)
                },
                loadAdministrators = { cb -> cb(emptyList(), null) },
                searchMembers = { _, _, cb -> cb(emptyList(), null) },
                onMemberSelected = { selected = it },
                onOpenTools = { toolsOpened = true },
            )
        dialog.show()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        assertEquals("Members (342) • 1/38", dialog.findViewById<TextView>(R.id.tv_group_members_title).text.toString())
        assertEquals("Tools", dialog.findViewById<TextView>(R.id.tv_softkey_left).text.toString())
        assertEquals("Select", dialog.findViewById<TextView>(R.id.tv_softkey_center).text.toString())
        assertEquals("Back", dialog.findViewById<TextView>(R.id.tv_softkey_right).text.toString())

        val filter = dialog.findViewById<LabeledInputView>(R.id.liv_group_members_filter).editText
        assertTrue("Search filter should start focused", filter.hasFocus())

        // Pressing 2 while filter has focus must NOT select a member row
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_2))
        assertEquals(null, selected)

        // Move focus down to list, then press 2 to select Marcus Rivera
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN))
        ShadowLooper.idleMainLooper()
        assertFalse(filter.hasFocus())

        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))
        ShadowLooper.idleMainLooper()
        assertNotNull(selected)
        assertEquals(2L, selected!!.userId)
        assertFalse(toolsOpened)
    }

    @Test
    fun debouncesSearchAndDiscardsStaleResponses() {
        val pendingCallbacks = mutableListOf<Pair<String, (List<GroupMember>, String?) -> Unit>>()
        val dialog =
            GroupMembersDialog(
                context = activity,
                loadMembersPage = { _, _, cb ->
                    cb(GroupMembersPage(listOf(member(1L, "Initial")), totalCount = 1, hasMore = false, nextOffset = 1), null)
                },
                loadAdministrators = { cb -> cb(emptyList(), null) },
                searchMembers = { query, _, cb -> pendingCallbacks.add(query to cb) },
                onMemberSelected = {},
                onOpenTools = {},
            )
        dialog.show()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val filter: EditText = dialog.findViewById<LabeledInputView>(R.id.liv_group_members_filter).editText
        filter.setText("m")
        ShadowLooper.shadowMainLooper().idleFor(100, TimeUnit.MILLISECONDS)
        assertTrue("Debounce should not fire early", pendingCallbacks.isEmpty())

        filter.setText("mar")
        ShadowLooper.shadowMainLooper().idleFor(250, TimeUnit.MILLISECONDS)
        assertEquals(listOf("mar"), pendingCallbacks.map { it.first })

        // Issue a second query before the first resolves
        filter.setText("mart")
        ShadowLooper.shadowMainLooper().idleFor(250, TimeUnit.MILLISECONDS)
        assertEquals(2, pendingCallbacks.size)

        // Resolve the newer query first, then the stale query
        pendingCallbacks[1].second(listOf(member(10L, "Marta Kowalski")), null)
        pendingCallbacks[0].second(listOf(member(99L, "Stale Result")), null)
        ShadowLooper.idleMainLooper()

        val rv = dialog.findViewById<RecyclerView>(R.id.rv_group_members)
        assertEquals(1, rv.adapter?.itemCount)
        assertEquals("Members (1)", dialog.findViewById<TextView>(R.id.tv_group_members_title).text.toString())
    }

    @Test
    fun switchingToAdminsTabLoadsAdministratorsAndUpdatesBadge() {
        val adminList =
            listOf(
                member(1L, "Marcus Rivera", role = "Owner", status = "offline"),
                member(2L, "Maria Chen", role = "Admin", status = "online"),
            )
        var adminCalls = 0
        val dialog =
            GroupMembersDialog(
                context = activity,
                loadMembersPage = { _, _, cb ->
                    cb(GroupMembersPage(listOf(member(3L, "Regular")), totalCount = 1, hasMore = false, nextOffset = 1), null)
                },
                loadAdministrators = { cb ->
                    adminCalls++
                    cb(adminList, null)
                },
                searchMembers = { _, _, cb -> cb(emptyList(), null) },
                onMemberSelected = {},
                onOpenTools = {},
            )
        dialog.show()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        dialog.findViewById<TextView>(R.id.tab_group_members_admins).performClick()
        ShadowLooper.idleMainLooper()

        assertEquals(GroupMembersDialog.Tab.ADMINS, dialog.currentTab)
        assertEquals(1, adminCalls)
        assertEquals("Admins (2)", dialog.findViewById<TextView>(R.id.tab_group_members_admins).text.toString())
        assertEquals("Admins (2)", dialog.findViewById<TextView>(R.id.tv_group_members_title).text.toString())
        assertEquals(2, dialog.findViewById<RecyclerView>(R.id.rv_group_members).adapter?.itemCount)
    }

    @Test
    fun pagingPastLastLoadedPageFetchesNextTdlibOffset() {
        val page1Members = (1L..9L).map { member(it, "User $it") }
        val page2Members = (10L..12L).map { member(it, "User $it") }
        val requestedOffsets = mutableListOf<Int>()

        val dialog =
            GroupMembersDialog(
                context = activity,
                loadMembersPage = { offset, _, cb ->
                    requestedOffsets.add(offset)
                    if (offset == 0) {
                        cb(GroupMembersPage(page1Members, totalCount = 12, hasMore = true, nextOffset = 9), null)
                    } else {
                        cb(GroupMembersPage(page2Members, totalCount = 12, hasMore = false, nextOffset = 12), null)
                    }
                },
                loadAdministrators = { cb -> cb(emptyList(), null) },
                searchMembers = { _, _, cb -> cb(emptyList(), null) },
                onMemberSelected = {},
                onOpenTools = {},
            )
        dialog.show()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        // Focus list
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN))
        ShadowLooper.idleMainLooper()
        assertEquals(0, dialog.currentPage)

        // Advance past page 1 -> fetches offset 9
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        assertEquals(listOf(0, 9), requestedOffsets)
        assertEquals(1, dialog.currentPage)
        assertEquals("Members (12) • 2/2", dialog.findViewById<TextView>(R.id.tv_group_members_title).text.toString())
        assertEquals(3, dialog.findViewById<RecyclerView>(R.id.rv_group_members).adapter?.itemCount)
    }

    @Test
    fun pressingLeftSoftkeyOpensToolsCallback() {
        var toolsOpened = false
        val dialog =
            GroupMembersDialog(
                context = activity,
                loadMembersPage = { _, _, cb ->
                    cb(GroupMembersPage(emptyList(), totalCount = 0, hasMore = false, nextOffset = 0), null)
                },
                loadAdministrators = { cb -> cb(emptyList(), null) },
                searchMembers = { _, _, cb -> cb(emptyList(), null) },
                onMemberSelected = {},
                onOpenTools = { toolsOpened = true },
            )
        dialog.show()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MENU))
        ShadowLooper.idleMainLooper()

        assertTrue(toolsOpened)
        assertFalse(dialog.isShowing)
    }

    @Test
    fun capsLoadedMembersAtMaxLoadedMembersDeduplicatesAndPreservesFullHeaderCount() {
        val requestedOffsets = mutableListOf<Int>()
        val dialog =
            GroupMembersDialog(
                context = activity,
                loadMembersPage = { offset, _, cb ->
                    requestedOffsets.add(offset)
                    when (offset) {
                        0 ->
                            cb(
                                GroupMembersPage(
                                    members = (1L..200L).map { member(it, "User $it") },
                                    totalCount = 2000,
                                    hasMore = true,
                                    nextOffset = 200,
                                ),
                                null,
                            )
                        200 ->
                            // Overlap IDs 191..200 to verify incremental deduplication
                            cb(
                                GroupMembersPage(
                                    members = (191L..410L).map { member(it, "User $it") },
                                    totalCount = 2000,
                                    hasMore = true,
                                    nextOffset = 410,
                                ),
                                null,
                            )
                        else ->
                            // Return more than remaining slots to verify cap at MAX_LOADED_MEMBERS (600)
                            cb(
                                GroupMembersPage(
                                    members = (405L..650L).map { member(it, "User $it") },
                                    totalCount = 2000,
                                    hasMore = true,
                                    nextOffset = 650,
                                ),
                                null,
                            )
                    }
                },
                loadAdministrators = { cb -> cb(emptyList(), null) },
                searchMembers = { _, _, cb -> cb(emptyList(), null) },
                onMemberSelected = {},
                onOpenTools = {},
            )
        dialog.show()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val title = dialog.findViewById<TextView>(R.id.tv_group_members_title)
        assertEquals("Members (2000) • 1/67", title.text.toString())

        // Focus list and page through all 67 capped pages
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN))
        ShadowLooper.idleMainLooper()
        repeat(66) {
            dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT))
            ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        }

        assertEquals(listOf(0, 200, 410), requestedOffsets)
        assertEquals(GroupMembersDialog.MAX_LOADED_MEMBERS, dialog.cachedDisplayedMembers.size)
        assertEquals(
            GroupMembersDialog.MAX_LOADED_MEMBERS,
            dialog.cachedDisplayedMembers.map { it.userId }.distinct().size,
        )
        assertEquals(66, dialog.currentPage)
        assertEquals("Members (2000) • 67/67", title.text.toString())

        // Pressing Right on the final capped page must wrap to page 0 instead of fetching more
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertEquals(0, dialog.currentPage)
        assertEquals(listOf(0, 200, 410), requestedOffsets)
    }

    @Test
    fun adminsTabCachesFilteredListAcrossBindsAndClampsOutOfRangePage() {
        val adminList = (1L..25L).map { member(it, "Admin $it", role = "Admin") }
        val dialog =
            GroupMembersDialog(
                context = activity,
                loadMembersPage = { _, _, cb ->
                    cb(GroupMembersPage(emptyList(), totalCount = 0, hasMore = false, nextOffset = 0), null)
                },
                loadAdministrators = { cb -> cb(adminList, null) },
                searchMembers = { _, _, cb -> cb(emptyList(), null) },
                onMemberSelected = {},
                onOpenTools = {},
            )
        dialog.show()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        dialog.findViewById<TextView>(R.id.tab_group_members_admins).performClick()
        ShadowLooper.idleMainLooper()

        val filter = dialog.findViewById<LabeledInputView>(R.id.liv_group_members_filter).editText
        filter.setText("Admin")
        ShadowLooper.idleMainLooper()

        val displayedBeforeBind = dialog.cachedDisplayedMembers
        val visibleBeforeBind = dialog.cachedVisibleMembers
        assertEquals(25, displayedBeforeBind.size)
        assertEquals(9, visibleBeforeBind.size)

        val rv = dialog.findViewById<RecyclerView>(R.id.rv_group_members)

        @Suppress("UNCHECKED_CAST")
        val adapter = rv.adapter as RecyclerView.Adapter<RecyclerView.ViewHolder>
        val holder = adapter.onCreateViewHolder(rv, 0)
        repeat(5) {
            assertEquals(9, adapter.itemCount)
            for (pos in 0 until adapter.itemCount) {
                adapter.onBindViewHolder(holder, pos)
            }
        }
        assertSame(displayedBeforeBind, dialog.cachedDisplayedMembers)
        assertSame(visibleBeforeBind, dialog.cachedVisibleMembers)

        // Focus list and move to page 2 -> cachedDisplayedMembers must stay the same instance
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN))
        ShadowLooper.idleMainLooper()
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT))
        ShadowLooper.idleMainLooper()
        assertEquals(1, dialog.currentPage)
        assertSame(displayedBeforeBind, dialog.cachedDisplayedMembers)
        assertEquals(10L, dialog.cachedVisibleMembers.first().userId)

        // Narrow query while on page 2 -> must reset/clamp safely without IndexOutOfBoundsException
        filter.setText("Admin 25")
        ShadowLooper.idleMainLooper()
        assertEquals(0, dialog.currentPage)
        assertEquals(listOf(25L), dialog.cachedVisibleMembers.map { it.userId })
    }

    @Test
    fun cachedVisibleSliceBindsFasterThanUncachedDropAndFilterOn2000Members() {
        val largeAdminList = (1L..2000L).map { member(it, "Admin Member $it", role = "Admin") }
        val dialog =
            GroupMembersDialog(
                context = activity,
                loadMembersPage = { _, _, cb ->
                    cb(GroupMembersPage(emptyList(), totalCount = 0, hasMore = false, nextOffset = 0), null)
                },
                loadAdministrators = { cb -> cb(largeAdminList, null) },
                searchMembers = { _, _, cb -> cb(emptyList(), null) },
                onMemberSelected = {},
                onOpenTools = {},
            )
        dialog.show()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        dialog.findViewById<TextView>(R.id.tab_group_members_admins).performClick()
        ShadowLooper.idleMainLooper()

        val filter = dialog.findViewById<LabeledInputView>(R.id.liv_group_members_filter).editText
        filter.setText("Admin")
        ShadowLooper.idleMainLooper()

        val rv = dialog.findViewById<RecyclerView>(R.id.rv_group_members)

        @Suppress("UNCHECKED_CAST")
        val adapter = rv.adapter as RecyclerView.Adapter<RecyclerView.ViewHolder>
        val holder = adapter.onCreateViewHolder(rv, 0)
        val cachedBefore = dialog.cachedVisibleMembers
        assertEquals(9, cachedBefore.size)

        // Warmup
        repeat(10) {
            for (pos in 0 until adapter.itemCount) {
                adapter.onBindViewHolder(holder, pos)
            }
        }

        val bindPasses = 150
        val cachedStartNs = System.nanoTime()
        repeat(bindPasses) {
            val count = adapter.itemCount
            for (pos in 0 until count) {
                adapter.onBindViewHolder(holder, pos)
            }
        }
        val cachedElapsedNs = System.nanoTime() - cachedStartNs

        // Legacy uncached path: filterMembersLocally + drop(page * 9).take(9) on getItemCount and each bind
        val legacyQuery = "admin"
        val legacyPage = 100
        var legacySink = 0L
        val uncachedStartNs = System.nanoTime()
        repeat(bindPasses) {
            val count =
                largeAdminList
                    .filter { it.name.lowercase().contains(legacyQuery) || it.username.lowercase().contains(legacyQuery) }
                    .drop(legacyPage * 9)
                    .take(9)
                    .size
            for (pos in 0 until count) {
                val m =
                    largeAdminList
                        .filter { it.name.lowercase().contains(legacyQuery) || it.username.lowercase().contains(legacyQuery) }
                        .drop(legacyPage * 9)
                        .take(9)[pos]
                legacySink += m.userId
            }
        }
        val uncachedElapsedNs = System.nanoTime() - uncachedStartNs

        assertTrue(legacySink > 0L)
        assertSame(cachedBefore, dialog.cachedVisibleMembers)
        assertTrue(
            "Expected cached adapter binds (${cachedElapsedNs / 1_000_000}ms) to be faster than " +
                "uncached drop+filter binds (${uncachedElapsedNs / 1_000_000}ms)",
            cachedElapsedNs < uncachedElapsedNs,
        )
    }
}
