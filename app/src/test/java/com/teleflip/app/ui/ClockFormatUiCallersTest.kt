// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.provider.Settings
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.R
import com.teleflip.app.Screen
import com.teleflip.app.model.ActiveLiveShare
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.ContactModel
import com.teleflip.app.model.ListLoadOutcome
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.flow.MutableStateFlow
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowDialog
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
class ClockFormatUiCallersTest {
    private var savedLocale: Locale = Locale.getDefault()

    @Before
    fun setUp() {
        savedLocale = Locale.getDefault()
        Locale.setDefault(Locale.US)
        TelegramManager.resetInstanceForTesting()
    }

    @After
    fun tearDown() {
        TelegramManager.resetInstanceForTesting()
        Locale.setDefault(savedLocale)
    }

    @Test
    fun contactsMenuReadsClockFormatFromTelegramManagerInsteadOfSystemDirect() {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java).setup()
        try {
            val activity = controller.get()
            activity.setTheme(R.style.Theme_TeleFlip)
            // System setting is 24-hour, but mock manager returns 12-hour to prove
            // ContactsProfileDialogs reads telegramManager.is24HourClock().
            Settings.System.putString(activity.contentResolver, Settings.System.TIME_12_24, "24")

            val seenMillis =
                LocalDateTime.of(2026, 12, 26, 21, 30)
                    .atZone(ZoneId.systemDefault())
                    .toInstant()
                    .toEpochMilli()
            val contacts =
                (1..50).map { idx ->
                    ContactModel(
                        userId = idx.toLong(),
                        firstName = "Contact$idx",
                        lastName = "",
                        phoneNumber = "+1555000$idx",
                        isOnline = false,
                        lastSeenMillis = seenMillis,
                    )
                }

            val manager = mock(TelegramManager::class.java)
            `when`(manager.is24HourClock()).thenReturn(false)
            doAnswer { invocation ->
                @Suppress("UNCHECKED_CAST")
                val callback = invocation.getArgument<(ListLoadOutcome<List<ContactModel>>) -> Unit>(0)
                callback(ListLoadOutcome.Success(contacts))
                null
            }.`when`(manager).loadContactsOutcome(anyNonNull())

            val dialogs =
                ContactsProfileDialogs(
                    activity = activity,
                    telegramManager = manager,
                    notify = { _, _ -> },
                    commitInputEngines = {},
                    host =
                        object : ContactsProfileHost {
                            override fun openConversation(chat: ChatModel) = Unit

                            override fun launchProfilePhotoPicker(): Boolean = false

                            override fun refreshSettingsScreenIfShowing() = Unit
                        },
                )

            dialogs.showContactsMenu()

            verify(manager, times(1)).is24HourClock()
            val dialog = ShadowDialog.getLatestDialog() as? ContactsDialog
            assertNotNull("Expected ContactsDialog to be shown", dialog)
            val contactsDialog = dialog!!
            assertEquals(50, contactsDialog.visibleContactsForTesting().size)
            val rv = contactsDialog.rvContacts
            rv.measure(
                android.view.View.MeasureSpec.makeMeasureSpec(320, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(480, android.view.View.MeasureSpec.EXACTLY),
            )
            rv.layout(0, 0, 320, 480)
            val holder = rv.findViewHolderForAdapterPosition(0)
            assertNotNull("Expected first contact ViewHolder to be bound", holder)
            val subtitle =
                holder!!.itemView.findViewById<android.widget.TextView>(R.id.tv_contact_subtitle)
                    .text
                    .toString()
            assertTrue(
                "Expected 12-hour format from telegramManager.is24HourClock(), got: $subtitle",
                subtitle.contains("9:30 PM"),
            )
            contactsDialog.dismiss()
        } finally {
            controller.pause().stop().destroy()
            shadowOf(android.os.Looper.getMainLooper()).idle()
        }
    }

    @Test
    fun conversationPresenceReadsClockFormatFromTelegramManagerInsteadOfSystemDirect() {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java).setup()
        try {
            val activity = controller.get()
            // System setting is 24-hour, but mock manager returns 12-hour to prove
            // ConversationPresenceReadFlow reads telegramManager.is24HourClock().
            Settings.System.putString(activity.contentResolver, Settings.System.TIME_12_24, "24")

            val seenSeconds =
                LocalDateTime.of(2026, 12, 26, 21, 30)
                    .atZone(ZoneId.systemDefault())
                    .toEpochSecond()
                    .toInt()
            val manager = mock(TelegramManager::class.java)
            `when`(manager.getDirectChatUserId(99L)).thenReturn(77L)
            `when`(manager.getUserStatus(77L)).thenReturn(TdApi.UserStatusOffline(seenSeconds))
            `when`(manager.is24HourClock()).thenReturn(false)

            val flow =
                ConversationPresenceReadFlow(
                    activity = activity,
                    telegramManager = { manager },
                    scope = { activity.lifecycleScope },
                    currentScreen = { Screen.CONVERSATION },
                    activeChat = { null },
                    tvConvSubtitle = { null },
                )

            val status =
                flow.conversationStatusText(
                    ChatModel(
                        id = 99L,
                        title = "Bob",
                        lastMessage = "",
                        time = "",
                        unreadCount = 0,
                        chatType = ChatType.DIRECT,
                        avatarLetters = "B",
                    ),
                )

            verify(manager, times(1)).is24HourClock()
            assertTrue("Expected 12-hour format from telegramManager.is24HourClock(), got: $status", status.contains("9:30 PM"))
        } finally {
            controller.pause().stop().destroy()
            shadowOf(android.os.Looper.getMainLooper()).idle()
        }
    }

    @Test
    fun lifecycleFlowOnResumeRefreshesClockFormat() {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java).setup()
        try {
            val activity = controller.get()
            val manager = mock(TelegramManager::class.java)
            `when`(manager.activeLiveShares).thenReturn(MutableStateFlow(emptyList<ActiveLiveShare>()))

            val lifecycleFlow =
                LifecycleFlow(
                    activity = activity,
                    state =
                        LifecycleState(
                            telegramManager = { manager },
                            currentScreen = { Screen.CHAT_LIST },
                            activeChat = { null },
                            pendingTargetMessageId = { null },
                        ),
                    views =
                        LifecycleViews(
                            rvChats = { null },
                            chatListAdapter = { null },
                            focusedChatId = { null },
                            rvMessages = { null },
                            messageAdapter = { null },
                            focusedMessageId = { null },
                            etComposeInput = { null },
                        ),
                    actions =
                        LifecycleActions(
                            navigateTo = { _, _ -> },
                            renderConversation = { _, _ -> },
                            renderProfileScreen = { _ -> },
                            renderSettingsScreen = { },
                            renderCallsScreen = { },
                            renderLoginScreen = { },
                            renderChatListScreen = { },
                            markVisibleConversationRead = { },
                            ensureLiveLocationRefreshLoop = { },
                        ),
                    focusActions =
                        LifecycleFocusActions(
                            isActiveCallOverlayFocused = { false },
                            isTabViewFocused = { false },
                            focusChatAt = { _ -> },
                            restoreCallsFocus = { },
                            isConversationControlFocused = { false },
                            focusMessageAt = { _ -> },
                        ),
                    teardown =
                        LifecycleTeardown(
                            cancelLiveLocationRefresh = {},
                            unregisterReportFlushNetworkCallback = {},
                            cancelMcpAssist = {},
                            cancelJobs = {},
                            cancelActiveVoiceOperations = {},
                            cancelVoiceRecorder = {},
                            cancelDictationPcm = {},
                            stopVoicePlayer = {},
                            shutdownDeviceTts = {},
                        ),
                    shutdown =
                        LifecycleShutdown(
                            shutdownDeviceStt = {},
                            cleanupInCallAudio = {},
                            commitPendingUndo = {},
                        ),
                )

            lifecycleFlow.onResume()

            verify(manager, times(1)).refreshClockFormat()
        } finally {
            controller.pause().stop().destroy()
            shadowOf(android.os.Looper.getMainLooper()).idle()
        }
    }

    @Test
    fun telegramManagerRegistersObserverInvalidatesOnChangeAndUnregistersOnClose() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val uri = Settings.System.getUriFor(Settings.System.TIME_12_24)
        val shadowResolver = shadowOf(context.contentResolver)

        Settings.System.putString(context.contentResolver, Settings.System.TIME_12_24, "24")
        val manager = TelegramManager(context)
        try {
            assertTrue(
                "Expected ContentObserver to be registered for TIME_12_24",
                shadowResolver.getContentObservers(uri).isNotEmpty(),
            )
            assertTrue(manager.is24HourClock())

            Settings.System.putString(context.contentResolver, Settings.System.TIME_12_24, "12")
            shadowResolver.getContentObservers(uri).forEach { it.onChange(false) }

            assertFalse(manager.is24HourClock())
        } finally {
            manager.close()
        }

        assertTrue(
            "Expected ContentObserver to be unregistered after close()",
            shadowResolver.getContentObservers(uri).isEmpty(),
        )
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> anyNonNull(): T {
        org.mockito.ArgumentMatchers.any<T>()
        return null as T
    }
}
