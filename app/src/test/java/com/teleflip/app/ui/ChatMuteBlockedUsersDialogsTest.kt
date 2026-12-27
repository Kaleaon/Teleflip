package com.teleflip.app.ui

import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.telegram.BadgeCounterPrefs
import com.teleflip.app.telegram.InAppNotificationPrefs
import com.teleflip.app.telegram.NotificationExceptionChat
import com.teleflip.app.telegram.TelegramManager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyBoolean
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.android.controller.ActivityController
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper

@RunWith(AndroidJUnit4::class)
class ChatMuteBlockedUsersDialogsTest {
    private lateinit var activityController: ActivityController<AppCompatActivity>
    private lateinit var activity: AppCompatActivity
    private lateinit var mockTelegramManager: TelegramManager
    private lateinit var dialogs: ChatMuteBlockedUsersDialogs
    private val notifications = mutableListOf<Pair<String, Boolean>>()

    @Suppress("UNCHECKED_CAST")
    private fun <T> anyKotlin(): T = any<T>() as T

    @Before
    fun setUp() {
        activityController = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume().visible()
        activity = activityController.get()
        activity.setTheme(R.style.Theme_TeleFlip)
        mockTelegramManager = mock(TelegramManager::class.java)
        notifications.clear()
        `when`(mockTelegramManager.isScopeMuted(anyKotlin())).thenReturn(false)
        `when`(mockTelegramManager.isScopeShowPreview(anyKotlin())).thenReturn(true)
        `when`(mockTelegramManager.isScopeSoundMuted(anyKotlin())).thenReturn(false)
        `when`(mockTelegramManager.getScopeSoundUri(anyKotlin())).thenReturn(null)
        `when`(mockTelegramManager.isScopeVibrateEnabled(anyKotlin())).thenReturn(true)
        `when`(mockTelegramManager.isScopeDisableMentions(anyKotlin())).thenReturn(false)
        `when`(mockTelegramManager.isScopeDisablePinnedMessages(anyKotlin())).thenReturn(false)
        `when`(mockTelegramManager.getBadgeCounterPrefs()).thenReturn(BadgeCounterPrefs())
        `when`(mockTelegramManager.getInAppNotificationPrefs()).thenReturn(InAppNotificationPrefs())
        `when`(mockTelegramManager.keypadTimeoutMs).thenReturn(1000L)
        dialogs =
            ChatMuteBlockedUsersDialogs(
                activity = activity,
                telegramManager = mockTelegramManager,
                notify = { msg, isErr -> notifications.add(msg to isErr) },
                commitInputEngines = {},
                isSettingsScreen = { true },
            )
    }

    @After
    fun tearDown() {
        activityController.pause().stop().destroy()
        ShadowLooper.idleMainLooper()
    }

    private fun readOptionTexts(dialog: OptionsMenuDialog): List<String> {
        val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)
        assertNotNull(rv)
        rv.measure(480, 800)
        rv.layout(0, 0, 480, 800)
        val count = rv.adapter?.itemCount ?: 0
        return (0 until count).map { pos ->
            rv.findViewHolderForAdapterPosition(pos)?.itemView?.findViewById<TextView>(R.id.tv_option_label)?.text?.toString().orEmpty()
        }
    }

    private fun clickOption(
        dialog: OptionsMenuDialog,
        position: Int,
    ) {
        val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)
        rv.measure(480, 800)
        rv.layout(0, 0, 480, 800)
        rv.findViewHolderForAdapterPosition(position)!!.itemView.performClick()
        ShadowLooper.idleMainLooper()
    }

    @Test
    fun testNotificationScopesMenu_includesResetAllNotificationsWithConfirmation() {
        var resetCalled = false
        `when`(mockTelegramManager.resetAllNotificationSettings(any())).thenAnswer { invocation ->
            resetCalled = true
            @Suppress("UNCHECKED_CAST")
            val cb = invocation.getArgument<((Boolean, String?) -> Unit)?>(0)
            cb?.invoke(true, null)
            Unit
        }

        dialogs.showNotificationScopesMenu()
        ShadowLooper.idleMainLooper()

        val scopesDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(scopesDialog)
        val labels = readOptionTexts(scopesDialog!!)
        assertEquals(6, labels.size)
        assertTrue(labels[3].contains("Badge Counter"))
        assertTrue(labels[4].contains("In-App Notifications"))
        assertTrue(labels[5].contains("Reset All Notifications"))

        clickOption(scopesDialog, 5)

        val confirmDialog = ShadowDialog.getLatestDialog() as? PromptDialog
        assertNotNull("Expected confirmation PromptDialog for Reset All Notifications", confirmDialog)
        confirmDialog!!.findViewById<Button>(R.id.btn_prompt_positive).performClick()
        ShadowLooper.idleMainLooper()

        assertTrue(resetCalled)
        assertTrue(notifications.any { it.first == "Notification settings reset to defaults" && !it.second })
        assertTrue(ShadowDialog.getLatestDialog() is OptionsMenuDialog)
    }

    @Test
    fun testScopeExceptionsMenu_displaysExceptionsAndOpensChatSettingsDialog() {
        val exceptions =
            listOf(
                NotificationExceptionChat(101L, "Family Chat", isMuted = true),
                NotificationExceptionChat(102L, "Work Updates", isMuted = false, isSoundMuted = true),
                NotificationExceptionChat(103L, "Weekend Trip", isMuted = false, hasCustomSound = true),
            )
        `when`(mockTelegramManager.getChatNotificationSettingsExceptions(anyKotlin(), anyBoolean(), anyKotlin())).thenAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            val cb = invocation.getArgument<(List<NotificationExceptionChat>, String?) -> Unit>(2)
            cb(exceptions, null)
            Unit
        }

        dialogs.showNotificationScopesMenu()
        ShadowLooper.idleMainLooper()
        val scopesDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        clickOption(scopesDialog, 1) // Groups

        val detailDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val detailLabels = readOptionTexts(detailDialog)
        assertEquals(7, detailLabels.size)
        assertTrue(detailLabels[0].contains("Mute:"))
        assertTrue(detailLabels[1].contains("Sound:"))
        assertTrue(detailLabels[2].contains("Vibration:"))
        assertTrue(detailLabels[3].contains("Message Previews:"))
        assertTrue(detailLabels[4].contains("Mentions:"))
        assertTrue(detailLabels[5].contains("Pinned Messages:"))
        assertTrue(detailLabels[6].contains("Exceptions"))

        clickOption(detailDialog, 6)

        val exceptionsDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals(
            "Exceptions: Groups (3)",
            exceptionsDialog.findViewById<TextView>(R.id.tv_menu_title).text.toString(),
        )
        val exceptionLabels = readOptionTexts(exceptionsDialog)
        assertEquals(3, exceptionLabels.size)
        assertTrue(exceptionLabels[0].contains("Family Chat (Muted)"))
        assertTrue(exceptionLabels[1].contains("Work Updates (Sound Off)"))
        assertTrue(exceptionLabels[2].contains("Weekend Trip (Custom Tone)"))

        clickOption(exceptionsDialog, 0)
        assertTrue(
            "Selecting an exception row should open ChatNotificationSettingsDialog",
            ShadowDialog.getLatestDialog() is ChatNotificationSettingsDialog,
        )
    }

    @Test
    fun testScopeExceptionsMenu_emptyShowsInPlaceEmptyRowAndBackReturnsToScopeDetail() {
        `when`(mockTelegramManager.getChatNotificationSettingsExceptions(anyKotlin(), anyBoolean(), anyKotlin())).thenAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            val cb = invocation.getArgument<(List<NotificationExceptionChat>, String?) -> Unit>(2)
            cb(emptyList(), null)
            Unit
        }

        dialogs.showNotificationScopesMenu()
        ShadowLooper.idleMainLooper()
        clickOption(ShadowDialog.getLatestDialog() as OptionsMenuDialog, 0) // Private Chats
        clickOption(ShadowDialog.getLatestDialog() as OptionsMenuDialog, 6) // Exceptions

        val emptyDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(emptyDialog)
        assertEquals(
            "Exceptions: Private Chats (0)",
            emptyDialog!!.findViewById<TextView>(R.id.tv_menu_title).text.toString(),
        )
        val labels = readOptionTexts(emptyDialog)
        assertEquals(listOf("✓ No notification exceptions for Private Chats"), labels)

        // Pressing Back returns to Scope Detail menu
        emptyDialog.onBackPressed()
        ShadowLooper.idleMainLooper()
        val returnedDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(returnedDialog)
        assertEquals(
            "Notifications: Private Chats",
            returnedDialog!!.findViewById<TextView>(R.id.tv_menu_title).text.toString(),
        )
    }

    @Test
    fun testBadgeCounterAndInAppSubmenus_togglePreferences() {
        dialogs.showNotificationScopesMenu()
        ShadowLooper.idleMainLooper()
        clickOption(ShadowDialog.getLatestDialog() as OptionsMenuDialog, 3) // Badge Counter

        val badgeDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals("Badge Counter", badgeDialog.findViewById<TextView>(R.id.tv_menu_title).text.toString())
        val badgeLabels = readOptionTexts(badgeDialog)
        assertEquals(3, badgeLabels.size)
        assertTrue(badgeLabels[0].contains("Show Badge: ON"))
        assertTrue(badgeLabels[1].contains("Include Muted Chats: ON"))
        assertTrue(badgeLabels[2].contains("Count Unread Messages: ON"))

        clickOption(badgeDialog, 1) // Toggle Include Muted Chats OFF
        verify(mockTelegramManager).setBadgeCounterPrefs(
            BadgeCounterPrefs(showBadge = true, includeMutedChats = false, countUnreadMessages = true),
        )

        dialogs.showNotificationScopesMenu()
        ShadowLooper.idleMainLooper()
        clickOption(ShadowDialog.getLatestDialog() as OptionsMenuDialog, 4) // In-App Notifications

        val inAppDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals("In-App Notifications", inAppDialog.findViewById<TextView>(R.id.tv_menu_title).text.toString())
        val inAppLabels = readOptionTexts(inAppDialog)
        assertEquals(3, inAppLabels.size)
        assertTrue(inAppLabels[0].contains("In-App Sounds: ON"))
        assertTrue(inAppLabels[1].contains("In-App Vibrate: ON"))
        assertTrue(inAppLabels[2].contains("In-App Preview: ON"))

        clickOption(inAppDialog, 0) // Toggle In-App Sounds OFF
        verify(mockTelegramManager).setInAppNotificationPrefs(
            InAppNotificationPrefs(soundsEnabled = false, vibrateEnabled = true, previewEnabled = true),
        )
    }

    @Test
    fun testScopeDetailMenu_soundOpensTonePickerAndVibrationToggles() {
        dialogs.showNotificationScopesMenu()
        ShadowLooper.idleMainLooper()
        clickOption(ShadowDialog.getLatestDialog() as OptionsMenuDialog, 1) // Groups

        val detailDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        clickOption(detailDialog, 2) // Vibration
        verify(mockTelegramManager).setScopeVibrateEnabled(anyKotlin(), anyBoolean())

        val refreshedDetail = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        clickOption(refreshedDetail, 1) // Sound -> opens NotificationTonePickerDialog
        assertTrue(
            "Selecting Sound in scope detail should open NotificationTonePickerDialog",
            ShadowDialog.getLatestDialog() is NotificationTonePickerDialog,
        )
    }
}
