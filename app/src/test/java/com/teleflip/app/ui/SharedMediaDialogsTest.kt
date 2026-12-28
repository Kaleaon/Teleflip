package com.teleflip.app.ui

import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.model.SharedMediaPolicy
import com.teleflip.app.telegram.TelegramManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.anyLong
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.robolectric.Robolectric
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper

@RunWith(AndroidJUnit4::class)
@Config(sdk = [33])
class SharedMediaDialogsTest {
    @Suppress("UNCHECKED_CAST")
    private fun extractOptions(dialog: OptionsMenuDialog): List<MenuOption> {
        val field = OptionsMenuDialog::class.java.getDeclaredField("options")
        field.isAccessible = true
        return field.get(dialog) as List<MenuOption>
    }

    private fun <T> anyKotlin(): T {
        org.mockito.Mockito.any<T>()
        @Suppress("UNCHECKED_CAST")
        return null as T
    }

    private fun buildItems(
        startId: Long,
        count: Int,
    ): List<SharedMediaPolicy.Item> =
        (0 until count).map { offset ->
            val id = startId - offset
            SharedMediaPolicy.Item(
                messageId = id,
                detail = "Photo #$id",
                senderName = "Alex",
                dateLabel = "2026-12-26 10:00",
            )
        }

    @Test
    fun loadMore_nullPage_keepsLoadMoreRowWithRetryableErrorAndCancelToCategories() {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume().visible()
        val activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)
        val tm = mock(TelegramManager::class.java)
        val notifications = mutableListOf<Pair<String, Boolean>>()
        val capturedFromIds = mutableListOf<Long>()

        val firstPageItems = buildItems(startId = 900L, count = 9)
        val firstPage =
            SharedMediaPolicy.Page(
                totalCount = 15,
                items = firstPageItems,
                nextFromMessageId = 892L,
            )

        doAnswer { invocation ->
            val fromId = invocation.getArgument<Long>(2)
            val callback = invocation.getArgument<(SharedMediaPolicy.Page?) -> Unit>(3)
            capturedFromIds.add(fromId)
            callback(null)
            null
        }.`when`(tm).loadSharedMedia(anyLong(), anyKotlin(), anyLong(), anyKotlin())

        val dialogs =
            SharedMediaDialogs(
                activity = activity,
                telegramManager = tm,
                notify = { msg, isError -> notifications.add(msg to isError) },
                onJumpToMessage = { _, _ -> },
            )
        dialogs.showItems(
            chatId = 42L,
            chatTitle = "Friends",
            category = SharedMediaPolicy.Category.PHOTOS,
            items = firstPageItems,
            lastPage = firstPage,
            initialPage = 0,
        )
        ShadowLooper.idleMainLooper()

        val initialDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(initialDialog)
        val initialOptions = extractOptions(initialDialog!!)
        assertEquals(10, initialOptions.size)
        assertTrue(initialOptions.last().title.contains("Load more (9 of 15 shown)"))
        initialDialog.dismiss()

        // Trigger Load more -> returns null (transient error)
        initialOptions.last().action.invoke()
        ShadowLooper.idleMainLooper()

        assertEquals(listOf(892L), capturedFromIds)
        assertEquals(1, notifications.size)
        assertTrue(notifications[0].second)
        assertTrue(notifications[0].first.contains("try again when connected"))

        val errorDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(errorDialog)
        assertEquals(1, errorDialog!!.currentPage)
        val errorOptions = extractOptions(errorDialog)
        assertEquals(10, errorOptions.size)
        assertTrue(errorOptions.last().title.contains("Load more (9 of 15 shown)"))

        // Back out from the reopened dialog -> returns to categories menu
        errorDialog.onBackPressed()
        ShadowLooper.idleMainLooper()
        val categoriesDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(categoriesDialog)
        val categoriesTitle = categoriesDialog!!.findViewById<TextView>(R.id.tv_menu_title)?.text?.toString().orEmpty()
        assertTrue(categoriesTitle.contains("Shared Media — Friends"))
        categoriesDialog.dismiss()

        controller.pause().stop().destroy()
        ShadowLooper.idleMainLooper()
    }

    @Test
    fun loadMore_retryAfterNullPage_reusesCursorAndAppendsSecondPage() {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume().visible()
        val activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)
        val tm = mock(TelegramManager::class.java)
        val notifications = mutableListOf<Pair<String, Boolean>>()
        val capturedFromIds = mutableListOf<Long>()

        val firstPageItems = buildItems(startId = 200L, count = 2)
        val firstPage =
            SharedMediaPolicy.Page(
                totalCount = 4,
                items = firstPageItems,
                nextFromMessageId = 199L,
            )
        val secondPageItems = buildItems(startId = 198L, count = 2)
        val secondPage =
            SharedMediaPolicy.Page(
                totalCount = 4,
                items = secondPageItems,
                nextFromMessageId = 0L,
            )

        var callCount = 0
        doAnswer { invocation ->
            val fromId = invocation.getArgument<Long>(2)
            val callback = invocation.getArgument<(SharedMediaPolicy.Page?) -> Unit>(3)
            capturedFromIds.add(fromId)
            callCount++
            if (callCount == 1) {
                callback(null)
            } else {
                callback(secondPage)
            }
            null
        }.`when`(tm).loadSharedMedia(anyLong(), anyKotlin(), anyLong(), anyKotlin())

        val dialogs =
            SharedMediaDialogs(
                activity = activity,
                telegramManager = tm,
                notify = { msg, isError -> notifications.add(msg to isError) },
                onJumpToMessage = { _, _ -> },
            )
        dialogs.showItems(
            chatId = 42L,
            chatTitle = "Friends",
            category = SharedMediaPolicy.Category.PHOTOS,
            items = firstPageItems,
            lastPage = firstPage,
            initialPage = 0,
        )
        ShadowLooper.idleMainLooper()

        val initialDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val initialOptions = extractOptions(initialDialog)
        initialDialog.dismiss()

        // First Load more fails with null
        initialOptions.last().action.invoke()
        ShadowLooper.idleMainLooper()

        val retryDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val retryOptions = extractOptions(retryDialog)
        assertEquals(3, retryOptions.size)
        assertTrue(retryOptions.last().title.contains("Load more (2 of 4 shown)"))
        retryDialog.dismiss()

        // Retry Load more -> reuses 199L and appends page two
        retryOptions.last().action.invoke()
        ShadowLooper.idleMainLooper()

        assertEquals(listOf(199L, 199L), capturedFromIds)
        val mergedDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val mergedOptions = extractOptions(mergedDialog)
        assertEquals(4, mergedOptions.size)
        assertTrue(mergedOptions[0].title.contains("Photo #200"))
        assertTrue(mergedOptions[1].title.contains("Photo #199"))
        assertTrue(mergedOptions[2].title.contains("Photo #198"))
        assertTrue(mergedOptions[3].title.contains("Photo #197"))
        assertFalse(mergedOptions.any { it.title.contains("Load more") })
        mergedDialog.dismiss()

        controller.pause().stop().destroy()
        ShadowLooper.idleMainLooper()
    }

    @Test
    fun loadMore_repeatedNullPages_stayRetryableWithoutDuplicatingItems() {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume().visible()
        val activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)
        val tm = mock(TelegramManager::class.java)
        val notifications = mutableListOf<Pair<String, Boolean>>()
        val capturedFromIds = mutableListOf<Long>()

        val firstPageItems = buildItems(startId = 300L, count = 2)
        val firstPage =
            SharedMediaPolicy.Page(
                totalCount = 6,
                items = firstPageItems,
                nextFromMessageId = 299L,
            )

        doAnswer { invocation ->
            val fromId = invocation.getArgument<Long>(2)
            val callback = invocation.getArgument<(SharedMediaPolicy.Page?) -> Unit>(3)
            capturedFromIds.add(fromId)
            callback(null)
            null
        }.`when`(tm).loadSharedMedia(anyLong(), anyKotlin(), anyLong(), anyKotlin())

        val dialogs =
            SharedMediaDialogs(
                activity = activity,
                telegramManager = tm,
                notify = { msg, isError -> notifications.add(msg to isError) },
                onJumpToMessage = { _, _ -> },
            )
        dialogs.showItems(
            chatId = 42L,
            chatTitle = "Friends",
            category = SharedMediaPolicy.Category.FILES,
            items = firstPageItems,
            lastPage = firstPage,
            initialPage = 0,
        )
        ShadowLooper.idleMainLooper()

        var currentDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        repeat(3) {
            val options = extractOptions(currentDialog)
            assertEquals(3, options.size)
            assertTrue(options[0].title.contains("Photo #300"))
            assertTrue(options[1].title.contains("Photo #299"))
            assertTrue(options[2].title.contains("Load more (2 of 6 shown)"))
            currentDialog.dismiss()

            options.last().action.invoke()
            ShadowLooper.idleMainLooper()
            currentDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        }

        assertEquals(listOf(299L, 299L, 299L), capturedFromIds)
        assertEquals(3, notifications.size)
        assertTrue(notifications.all { it.second && it.first.contains("try again when connected") })
        val finalOptions = extractOptions(currentDialog)
        assertEquals(3, finalOptions.size)
        assertTrue(finalOptions[0].title.contains("Photo #300"))
        assertTrue(finalOptions[1].title.contains("Photo #299"))
        assertTrue(finalOptions[2].title.contains("Load more (2 of 6 shown)"))
        currentDialog.dismiss()

        controller.pause().stop().destroy()
        ShadowLooper.idleMainLooper()
    }

    @Test
    fun loadMore_emptyPage_removesLoadMoreRowAndNotifiesNonError() {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume().visible()
        val activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)
        val tm = mock(TelegramManager::class.java)
        val notifications = mutableListOf<Pair<String, Boolean>>()

        val firstPageItems = buildItems(startId = 400L, count = 9)
        val firstPage =
            SharedMediaPolicy.Page(
                totalCount = 12,
                items = firstPageItems,
                nextFromMessageId = 392L,
            )

        doAnswer { invocation ->
            val callback = invocation.getArgument<(SharedMediaPolicy.Page?) -> Unit>(3)
            callback(SharedMediaPolicy.Page(totalCount = 9, items = emptyList(), nextFromMessageId = 0L))
            null
        }.`when`(tm).loadSharedMedia(anyLong(), anyKotlin(), anyLong(), anyKotlin())

        val dialogs =
            SharedMediaDialogs(
                activity = activity,
                telegramManager = tm,
                notify = { msg, isError -> notifications.add(msg to isError) },
                onJumpToMessage = { _, _ -> },
            )
        dialogs.showItems(
            chatId = 42L,
            chatTitle = "Friends",
            category = SharedMediaPolicy.Category.PHOTOS,
            items = firstPageItems,
            lastPage = firstPage,
            initialPage = 0,
        )
        ShadowLooper.idleMainLooper()

        val initialDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val initialOptions = extractOptions(initialDialog)
        assertEquals(10, initialOptions.size)
        initialDialog.dismiss()

        // Valid empty page ends pagination and removes Load more row
        initialOptions.last().action.invoke()
        ShadowLooper.idleMainLooper()

        assertEquals(1, notifications.size)
        assertFalse(notifications[0].second)
        assertEquals("No more ${SharedMediaPolicy.Category.PHOTOS.label} could be loaded", notifications[0].first)

        val endDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(endDialog)
        assertEquals(0, endDialog!!.currentPage)
        val endOptions = extractOptions(endDialog)
        assertEquals(9, endOptions.size)
        assertFalse(endOptions.any { it.title.contains("Load more") })
        endDialog.dismiss()

        controller.pause().stop().destroy()
        ShadowLooper.idleMainLooper()
    }
}
