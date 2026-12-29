// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.app.Application
import android.view.KeyEvent
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.R
import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.ContactModel
import com.teleflip.app.telegram.ChatHydration
import com.teleflip.app.telegram.TelegramFeatures
import com.teleflip.app.telegram.TelegramManager
import com.teleflip.app.telegram.UserHydration
import kotlinx.coroutines.flow.MutableStateFlow
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper
import java.util.ArrayDeque
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w320dp-h533dp-hdpi", application = Application::class)
class PrivacyMenusTest {
    @Test
    fun openListsExistingAndExpandedPrivacyCategoriesAcrossPages() {
        val activity = createActivity()
        val menus = createMenus(activity) { _, done -> done(TdApi.Ok()) }

        menus.privacy()
        val dialog = latestOptionsDialog()
        val page1 = optionLabels(dialog)
        assertEquals(9, page1.size)
        assertTrue(page1.contains("Last seen / online"))
        assertTrue(page1.contains("Phone number discovery"))
        assertTrue(page1.contains("Bio"))
        assertTrue(page1.contains("Birthdate"))

        pressKey(dialog, KeyEvent.KEYCODE_DPAD_RIGHT)
        val page2 = optionLabels(dialog)
        assertEquals(
            listOf(
                "Forwarded-message link",
                "Voice and video messages",
                "Archive Settings",
            ),
            page2,
        )
    }

    private fun exceptionTestHandler(sentRequests: MutableList<TdApi.Function<*>>): (TdApi.Function<*>, (TdApi.Object) -> Unit) -> Unit =
        { req, done ->
            sentRequests += req
            when (req) {
                is TdApi.GetUserPrivacySettingRules ->
                    done(
                        TdApi.UserPrivacySettingRules(
                            arrayOf(
                                TdApi.UserPrivacySettingRuleAllowUsers(longArrayOf(999L)),
                                TdApi.UserPrivacySettingRuleRestrictChatMembers(longArrayOf(-600L)),
                                TdApi.UserPrivacySettingRuleAllowPremiumUsers(),
                                TdApi.UserPrivacySettingRuleAllowContacts(),
                                TdApi.UserPrivacySettingRuleRestrictAll(),
                            ),
                        ),
                    )
                is TdApi.GetUser ->
                    done(
                        TdApi.User().apply {
                            id = req.userId
                            firstName = "Unknown"
                            lastName = "ClientUser"
                        },
                    )
                is TdApi.GetChat ->
                    done(
                        TdApi.Chat().apply {
                            id = req.chatId
                            title = "Remote Group"
                        },
                    )
                else -> done(TdApi.Ok())
            }
        }

    @Test
    fun categoryDetailMarksActiveAudienceAndAllowsTogglingResolvedUserAndChatExceptions() {
        val activity = createActivity()
        val sentRequests = mutableListOf<TdApi.Function<*>>()
        val contacts =
            listOf(
                ContactModel(101L, "Alice", "Smith", "+1111"),
                ContactModel(102L, "Bob", "Jones", "+2222"),
            )
        val chats =
            listOf(
                ChatModel(
                    id = -500L,
                    title = "Family Group",
                    lastMessage = "",
                    time = "",
                    unreadCount = 0,
                    chatType = ChatType.GROUP,
                    avatarLetters = "FG",
                ),
            )
        val menus =
            createMenus(
                activity,
                contacts = contacts,
                chats = chats,
                handler = exceptionTestHandler(sentRequests),
            )

        menus.privacy()
        val categoryMenu = latestOptionsDialog()
        pressKey(categoryMenu, KeyEvent.KEYCODE_1)

        val detailDialog = latestOptionsDialog()
        val detailLabels = optionLabels(detailDialog)
        assertEquals(
            listOf(
                "Everyone",
                "✓ Contacts",
                "Nobody",
                "Always Share: Users (1)",
                "Always Share: Chats (0)",
                "Never Share: Users (0)",
                "Never Share: Chats (1)",
            ),
            detailLabels,
        )

        // Open Always Share: Users (option 4)
        pressKey(detailDialog, KeyEvent.KEYCODE_4)
        val userPicker = latestOptionsDialog()
        val userLabels = optionLabels(userPicker)
        assertEquals("Save (1)", userLabels[0])
        assertEquals("✓ Unknown ClientUser", userLabels[1])
        assertEquals("○ Alice Smith", userLabels[2])

        // Toggle Alice Smith (option 3) and save (option 1)
        pressKey(userPicker, KeyEvent.KEYCODE_3)
        val updatedUserPicker = latestOptionsDialog()
        assertEquals("Save (2)", optionLabels(updatedUserPicker)[0])
        pressKey(updatedUserPicker, KeyEvent.KEYCODE_1)

        val setUsersReq = sentRequests.filterIsInstance<TdApi.SetUserPrivacySettingRules>().last()
        assertArrayEquals(longArrayOf(999L, 101L), (setUsersReq.rules.rules[0] as TdApi.UserPrivacySettingRuleAllowUsers).userIds)
        assertArrayEquals(longArrayOf(-600L), (setUsersReq.rules.rules[1] as TdApi.UserPrivacySettingRuleRestrictChatMembers).chatIds)
        assertTrue(setUsersReq.rules.rules[2] is TdApi.UserPrivacySettingRuleAllowPremiumUsers)

        // Detail menu reopens with updated Always Share: Users (2); open Never Share: Chats (option 7)
        val refreshedDetail = latestOptionsDialog()
        assertTrue(optionLabels(refreshedDetail).contains("Always Share: Users (2)"))
        pressKey(refreshedDetail, KeyEvent.KEYCODE_7)

        val chatPicker = latestOptionsDialog()
        val chatLabels = optionLabels(chatPicker)
        assertEquals("Save (1)", chatLabels[0])
        assertEquals("✓ Remote Group", chatLabels[1])
        assertEquals("○ Family Group", chatLabels[2])

        // Toggle Family Group (option 3) and save (option 1)
        pressKey(chatPicker, KeyEvent.KEYCODE_3)
        pressKey(latestOptionsDialog(), KeyEvent.KEYCODE_1)

        val setChatsReq = sentRequests.filterIsInstance<TdApi.SetUserPrivacySettingRules>().last()
        assertArrayEquals(
            longArrayOf(-600L, -500L),
            (setChatsReq.rules.rules[1] as TdApi.UserPrivacySettingRuleRestrictChatMembers).chatIds,
        )
    }

    @Test
    fun accountTtlConfirmsWhenShorteningAndSavesDirectlyWhenExtending() {
        val activity = createActivity()
        val sentTtlDays = mutableListOf<Int>()
        var updatedCallbackDays: Int? = null
        val menus =
            createMenus(activity) { req, done ->
                when (req) {
                    is TdApi.GetAccountTtl -> done(TdApi.AccountTtl(180))
                    is TdApi.SetAccountTtl -> {
                        sentTtlDays += req.ttl.days
                        done(TdApi.Ok())
                    }
                    else -> done(TdApi.Ok())
                }
            }

        menus.privacyMenus.openAccountTtl(onUpdated = { updatedCallbackDays = it })
        val ttlDialog = latestOptionsDialog()
        val labels = optionLabels(ttlDialog)
        assertEquals(listOf("1 month", "3 months", "✓ 6 months", "12 months", "18 months", "24 months"), labels)

        // Shorten from 6 months (180) to 1 month (30) -> must prompt confirmation first
        pressKey(ttlDialog, KeyEvent.KEYCODE_1)
        assertTrue("Shortening TTL must not send before confirmation", sentTtlDays.isEmpty())
        val confirmDialog = latestOptionsDialog()
        assertEquals(listOf("Cancel", "Confirm"), optionLabels(confirmDialog))
        pressKey(confirmDialog, KeyEvent.KEYCODE_2)
        assertEquals(listOf(30), sentTtlDays)
        assertEquals(30, updatedCallbackDays)

        // Extend from 6 months (180) to 12 months (365) -> saves immediately without prompt
        menus.privacyMenus.openAccountTtl(onUpdated = { updatedCallbackDays = it })
        pressKey(latestOptionsDialog(), KeyEvent.KEYCODE_4)
        assertEquals(listOf(30, 365), sentTtlDays)
        assertEquals(365, updatedCallbackDays)
    }

    @Test
    fun archiveAndMuteToggleFromPrivacyMenuPreservesOtherFieldsAndShowsToast() {
        val activity = createActivity()
        val sentRequests = mutableListOf<TdApi.Function<*>>()
        val toasts = mutableListOf<Pair<String, Boolean>>()
        val menus =
            createMenus(activity, toasts = toasts) { req, done ->
                sentRequests += req
                when (req) {
                    is TdApi.GetOption -> done(TdApi.OptionValueBoolean(true))
                    is TdApi.GetArchiveChatListSettings -> done(TdApi.ArchiveChatListSettings(false, true, true))
                    is TdApi.SetArchiveChatListSettings -> done(TdApi.Ok())
                    else -> done(TdApi.Ok())
                }
            }

        menus.privacy()
        val dialog = latestOptionsDialog()
        pressKey(dialog, KeyEvent.KEYCODE_DPAD_RIGHT)
        pressKey(dialog, KeyEvent.KEYCODE_3)

        val archiveDialog = latestOptionsDialog()
        assertEquals(
            listOf(
                "Archive & mute non-contacts: OFF",
                "Keep unmuted archived: ON",
                "Keep folder chats archived: ON",
            ),
            optionLabels(archiveDialog),
        )
        pressKey(archiveDialog, KeyEvent.KEYCODE_1)

        val setReq = sentRequests.filterIsInstance<TdApi.SetArchiveChatListSettings>().single()
        assertTrue(setReq.settings.archiveAndMuteNewChatsFromUnknownUsers)
        assertTrue(setReq.settings.keepUnmutedChatsArchived)
        assertTrue(setReq.settings.keepChatsFromFoldersArchived)
        assertEquals("Archive & mute non-contacts enabled" to false, toasts.last())
    }

    @Test
    fun archiveSettingsSubmenuLoadsAndTogglesKeepArchivedWhenNonContactsGateIsFalse() {
        val activity = createActivity()
        val sentRequests = mutableListOf<TdApi.Function<*>>()
        val toasts = mutableListOf<Pair<String, Boolean>>()
        val menus =
            createMenus(activity, toasts = toasts) { req, done ->
                sentRequests += req
                when (req) {
                    is TdApi.GetOption -> done(TdApi.OptionValueBoolean(false))
                    is TdApi.GetArchiveChatListSettings -> done(TdApi.ArchiveChatListSettings(false, false, true))
                    is TdApi.SetArchiveChatListSettings -> done(TdApi.Ok())
                    else -> done(TdApi.Ok())
                }
            }

        menus.privacyMenus.openArchiveSettings()
        val archiveDialog = latestOptionsDialog()
        assertEquals(
            listOf(
                "Archive & mute non-contacts: Unavailable",
                "Keep unmuted archived: OFF",
                "Keep folder chats archived: ON",
            ),
            optionLabels(archiveDialog),
        )

        // Toggle Keep unmuted archived ON
        pressKey(archiveDialog, KeyEvent.KEYCODE_2)
        val firstSet = sentRequests.filterIsInstance<TdApi.SetArchiveChatListSettings>().last()
        assertFalse(firstSet.settings.archiveAndMuteNewChatsFromUnknownUsers)
        assertTrue(firstSet.settings.keepUnmutedChatsArchived)
        assertTrue(firstSet.settings.keepChatsFromFoldersArchived)
        assertEquals("Keep unmuted archived enabled" to false, toasts.last())

        // Toggle Keep folder chats archived OFF from refreshed submenu
        val refreshedDialog = latestOptionsDialog()
        assertEquals(
            listOf(
                "Archive & mute non-contacts: Unavailable",
                "Keep unmuted archived: ON",
                "Keep folder chats archived: ON",
            ),
            optionLabels(refreshedDialog),
        )
        pressKey(refreshedDialog, KeyEvent.KEYCODE_3)
        val secondSet = sentRequests.filterIsInstance<TdApi.SetArchiveChatListSettings>().last()
        assertFalse(secondSet.settings.archiveAndMuteNewChatsFromUnknownUsers)
        assertTrue(secondSet.settings.keepUnmutedChatsArchived)
        assertFalse(secondSet.settings.keepChatsFromFoldersArchived)
        assertEquals("Keep folder chats archived disabled" to false, toasts.last())

        // Non-contacts option stays unavailable and skips SetArchiveChatListSettings
        val setCountBefore = sentRequests.filterIsInstance<TdApi.SetArchiveChatListSettings>().size
        pressKey(latestOptionsDialog(), KeyEvent.KEYCODE_1)
        assertEquals(setCountBefore, sentRequests.filterIsInstance<TdApi.SetArchiveChatListSettings>().size)
        assertEquals("Archive & mute non-contacts is unavailable for this account" to false, toasts.last())
    }

    @Test
    fun keepArchivedTogglesWorkWithoutCachedSettingsAndHandleSaveFailure() {
        val activity = createActivity()
        val toasts = mutableListOf<Pair<String, Boolean>>()
        var failSaves = false
        val savedSettings = mutableListOf<TdApi.ArchiveChatListSettings>()
        val menus =
            createMenus(activity, toasts = toasts) { req, done ->
                when (req) {
                    is TdApi.GetArchiveChatListSettings -> done(TdApi.ArchiveChatListSettings(false, true, false))
                    is TdApi.SetArchiveChatListSettings -> {
                        if (failSaves) {
                            done(TdApi.Error(500, "Save failed"))
                        } else {
                            savedSettings += req.settings
                            done(TdApi.Ok())
                        }
                    }
                    else -> done(TdApi.Ok())
                }
            }

        var updatedFromUnmuted: TdApi.ArchiveChatListSettings? = null
        menus.privacyMenus.toggleKeepUnmutedChatsArchived(onUpdated = { updatedFromUnmuted = it })
        ShadowLooper.idleMainLooper()
        assertEquals(false, updatedFromUnmuted?.keepUnmutedChatsArchived)
        assertEquals(false, updatedFromUnmuted?.keepChatsFromFoldersArchived)
        assertEquals("Keep unmuted archived disabled" to false, toasts.last())

        failSaves = true
        var updatedOnFailure = false
        var doneOnFailure = false
        menus.privacyMenus.toggleKeepChatsFromFoldersArchived(
            cachedSettings = TdApi.ArchiveChatListSettings(false, false, false),
            onUpdated = { updatedOnFailure = true },
            onDone = { doneOnFailure = true },
        )
        ShadowLooper.idleMainLooper()
        assertFalse(updatedOnFailure)
        assertTrue(doneOnFailure)
        assertEquals("Save failed" to true, toasts.last())
        assertEquals(1, savedSettings.size)
    }

    @Test
    fun archiveAndMuteToggleSkipsSetWhenOptionGateIsFalse() {
        val activity = createActivity()
        val sentRequests = mutableListOf<TdApi.Function<*>>()
        val toasts = mutableListOf<Pair<String, Boolean>>()
        var unavailableCalled = false
        var doneCalled = false
        val menus =
            createMenus(activity, toasts = toasts) { req, done ->
                sentRequests += req
                when (req) {
                    is TdApi.GetOption -> done(TdApi.OptionValueBoolean(false))
                    else -> done(TdApi.Ok())
                }
            }

        menus.privacyMenus.toggleArchiveAndMuteNonContacts(
            onUnavailable = { unavailableCalled = true },
            onDone = { doneCalled = true },
        )
        ShadowLooper.idleMainLooper()

        assertTrue(unavailableCalled)
        assertTrue(doneCalled)
        assertTrue(sentRequests.filterIsInstance<TdApi.SetArchiveChatListSettings>().isEmpty())
        assertTrue(sentRequests.filterIsInstance<TdApi.GetArchiveChatListSettings>().isEmpty())
        assertEquals("Archive & mute non-contacts is unavailable for this account" to false, toasts.last())
    }

    @Test
    fun archiveAndMuteToggleShowsTdLibErrorToastOnSaveFailureAndKeepsState() {
        val activity = createActivity()
        val toasts = mutableListOf<Pair<String, Boolean>>()
        var updatedCalled = false
        var doneCalled = false
        val menus =
            createMenus(activity, toasts = toasts) { req, done ->
                when (req) {
                    is TdApi.SetArchiveChatListSettings -> done(TdApi.Error(500, "Server unavailable"))
                    else -> done(TdApi.Ok())
                }
            }

        menus.privacyMenus.toggleArchiveAndMuteNonContacts(
            cachedSettings = TdApi.ArchiveChatListSettings(true, false, false),
            available = true,
            onUpdated = { updatedCalled = true },
            onDone = { doneCalled = true },
        )
        ShadowLooper.idleMainLooper()

        assertFalse(updatedCalled)
        assertTrue(doneCalled)
        assertEquals("Server unavailable" to true, toasts.last())
    }

    @Test
    fun userExceptionPickerUsesUserCachePopulatesFetchedUsersAndCapsGetUserBurstAtSix() {
        val activity = createActivity()
        val userCache = BoundedCache<Long, TdApi.User>(TelegramManager.USER_CACHE_LIMIT)
        userCache[1L] =
            TdApi.User().apply {
                id = 1L
                firstName = "Cached"
                lastName = "Person"
            }

        val allIds = LongArray(101) { (it + 1).toLong() }
        val fetchedIds = mutableListOf<Long>()
        val pendingGetUsers = ArrayDeque<Pair<Long, (TdApi.Object) -> Unit>>()
        val inFlight = AtomicInteger(0)
        var peakInFlight = 0

        val menus =
            createMenus(activity, userCache = userCache) { req, done ->
                when (req) {
                    is TdApi.GetUserPrivacySettingRules ->
                        done(
                            TdApi.UserPrivacySettingRules(
                                arrayOf(
                                    TdApi.UserPrivacySettingRuleAllowUsers(allIds),
                                    TdApi.UserPrivacySettingRuleRestrictAll(),
                                ),
                            ),
                        )
                    is TdApi.GetUser -> {
                        fetchedIds.add(req.userId)
                        val current = inFlight.incrementAndGet()
                        if (current > peakInFlight) peakInFlight = current
                        pendingGetUsers.addLast(req.userId to done)
                    }
                    else -> done(TdApi.Ok())
                }
            }

        menus.privacy()
        pressKey(latestOptionsDialog(), KeyEvent.KEYCODE_1)
        pressKey(latestOptionsDialog(), KeyEvent.KEYCODE_4)

        assertEquals(UserHydration.DEFAULT_MAX_CONCURRENCY, pendingGetUsers.size)
        assertFalse("Cached user 1L must not trigger TdApi.GetUser", fetchedIds.contains(1L))

        while (pendingGetUsers.isNotEmpty()) {
            val (uid, done) = pendingGetUsers.removeFirst()
            inFlight.decrementAndGet()
            if (uid == 50L) {
                done(TdApi.Error(404, "USER_NOT_FOUND"))
            } else {
                done(
                    TdApi.User().apply {
                        id = uid
                        firstName = "User$uid"
                        lastName = ""
                    },
                )
            }
            assertTrue(
                "In-flight GetUser RPCs must stay <= ${UserHydration.DEFAULT_MAX_CONCURRENCY}",
                inFlight.get() <= UserHydration.DEFAULT_MAX_CONCURRENCY,
            )
        }

        val picker = latestOptionsDialog()
        val labels = optionLabels(picker)
        assertEquals(UserHydration.DEFAULT_MAX_CONCURRENCY, peakInFlight)
        assertEquals(100, fetchedIds.size)
        assertNotNull("Fetched user should populate manager.userCache", userCache[101L])
        assertTrue(labels.any { it.contains("Cached Person") })
    }

    @Test
    fun chatExceptionPickerCapsGetChatBurstAtSixAndStopsOnActivityDestroy() {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java).setup()
        ApplicationProvider.getApplicationContext<Application>().setTheme(R.style.Theme_TeleFlip)
        val activity = controller.get().apply { setTheme(R.style.Theme_TeleFlip) }

        val allIds = LongArray(100) { -(it + 1).toLong() }
        val fetchedIds = mutableListOf<Long>()
        val pendingGetChats = ArrayDeque<Pair<Long, (TdApi.Object) -> Unit>>()
        val inFlight = AtomicInteger(0)
        var peakInFlight = 0

        val menus =
            createMenus(activity) { req, done ->
                when (req) {
                    is TdApi.GetUserPrivacySettingRules ->
                        done(
                            TdApi.UserPrivacySettingRules(
                                arrayOf(
                                    TdApi.UserPrivacySettingRuleRestrictChatMembers(allIds),
                                    TdApi.UserPrivacySettingRuleAllowAll(),
                                ),
                            ),
                        )
                    is TdApi.GetChat -> {
                        fetchedIds.add(req.chatId)
                        val current = inFlight.incrementAndGet()
                        if (current > peakInFlight) peakInFlight = current
                        pendingGetChats.addLast(req.chatId to done)
                    }
                    else -> done(TdApi.Ok())
                }
            }

        menus.privacy()
        pressKey(latestOptionsDialog(), KeyEvent.KEYCODE_1)
        pressKey(latestOptionsDialog(), KeyEvent.KEYCODE_7)

        assertEquals(ChatHydration.DEFAULT_MAX_CONCURRENCY, pendingGetChats.size)
        assertEquals(ChatHydration.DEFAULT_MAX_CONCURRENCY, peakInFlight)

        controller.pause().stop().destroy()
        ShadowLooper.idleMainLooper()

        while (pendingGetChats.isNotEmpty()) {
            val (chatId, done) = pendingGetChats.removeFirst()
            inFlight.decrementAndGet()
            done(
                TdApi.Chat().apply {
                    id = chatId
                    title = "Late $chatId"
                },
            )
        }

        assertEquals(
            "Destroying activity must stop queued GetChat dispatches",
            ChatHydration.DEFAULT_MAX_CONCURRENCY,
            fetchedIds.size,
        )
    }

    @Test
    fun defaultAutoDeletePickerShowsPresetsSubtitleAndSavesSelectedPreset() {
        val activity = createActivity()
        val sentTimers = mutableListOf<Int>()
        val toasts = mutableListOf<Pair<String, Boolean>>()
        var updatedCallbackSeconds: Int? = null
        val menus =
            createMenus(activity, toasts = toasts) { req, done ->
                when (req) {
                    is TdApi.GetDefaultMessageAutoDeleteTime -> done(TdApi.MessageAutoDeleteTime(604_800))
                    is TdApi.SetDefaultMessageAutoDeleteTime -> {
                        sentTimers += req.messageAutoDeleteTime.time
                        done(TdApi.Ok())
                    }
                    else -> done(TdApi.Ok())
                }
            }

        menus.privacyMenus.openDefaultAutoDeleteTimer(onUpdated = { updatedCallbackSeconds = it })
        val dialog = latestOptionsDialog()
        assertEquals(
            "Auto-Delete Messages (7 Days)",
            dialog.findViewById<TextView>(R.id.tv_menu_title).text.toString(),
        )
        assertEquals(
            "Applies to all new private chats and groups you create.",
            dialog.findViewById<TextView>(R.id.tv_menu_subhint).text.toString(),
        )
        assertEquals(
            listOf("Off", "24 Hours", "✓ 7 Days", "30 Days", "1 Year"),
            optionLabels(dialog),
        )

        // Select 30 Days (option 4)
        pressKey(dialog, KeyEvent.KEYCODE_4)
        assertEquals(listOf(2_592_000), sentTimers)
        assertEquals(2_592_000, updatedCallbackSeconds)
        assertEquals("Auto-delete messages set to 30 Days" to false, toasts.last())
    }

    @Test
    fun defaultAutoDeletePickerPreservesCustomDayTitleAndFallsBackToCacheOrError() {
        val activity = createActivity()
        val toasts = mutableListOf<Pair<String, Boolean>>()
        var cancelCalled = false
        val menus =
            createMenus(activity, toasts = toasts) { req, done ->
                when (req) {
                    is TdApi.GetDefaultMessageAutoDeleteTime -> done(TdApi.Error(500, "Network error"))
                    else -> done(TdApi.Ok())
                }
            }

        // With cached custom value (14 days), falls back to picker showing "14 Days"
        menus.privacyMenus.openDefaultAutoDeleteTimer(cachedSeconds = 14 * 86_400)
        val cachedDialog = latestOptionsDialog()
        assertEquals(
            "Auto-Delete Messages (14 Days)",
            cachedDialog.findViewById<TextView>(R.id.tv_menu_title).text.toString(),
        )
        assertEquals(
            listOf("Off", "24 Hours", "7 Days", "30 Days", "1 Year"),
            optionLabels(cachedDialog),
        )
        cachedDialog.dismiss()
        ShadowLooper.idleMainLooper()

        // Without cached value, shows formatted error toast and invokes onCancel
        menus.privacyMenus.openDefaultAutoDeleteTimer(
            cachedSeconds = null,
            onCancel = { cancelCalled = true },
        )
        ShadowLooper.idleMainLooper()
        assertTrue(cancelCalled)
        assertEquals("Connection problem. Check your signal and try again." to true, toasts.last())
    }

    @Test
    fun privacySettingsLayoutWiresDefaultAutoDeleteFocusLinks() {
        val activity = createActivity()
        val view = activity.layoutInflater.inflate(R.layout.view_settings_cat_privacy, null)
        val btnKeepFolderChats = view.findViewById<android.widget.Button>(R.id.btn_keep_folder_chats_archived)
        val btnDefaultAutoDelete = view.findViewById<android.widget.Button>(R.id.btn_default_auto_delete)
        val btnAccountTtl = view.findViewById<android.widget.Button>(R.id.btn_account_ttl)

        assertNotNull(btnDefaultAutoDelete)
        assertEquals(R.id.btn_default_auto_delete, btnKeepFolderChats.nextFocusDownId)
        assertEquals(R.id.btn_keep_folder_chats_archived, btnDefaultAutoDelete.nextFocusUpId)
        assertEquals(R.id.btn_account_ttl, btnDefaultAutoDelete.nextFocusDownId)
        assertEquals(R.id.btn_default_auto_delete, btnAccountTtl.nextFocusUpId)
    }
}

private fun createActivity(): AppCompatActivity {
    ApplicationProvider.getApplicationContext<Application>().setTheme(R.style.Theme_TeleFlip)
    return Robolectric.buildActivity(AppCompatActivity::class.java).setup().get().apply {
        setTheme(R.style.Theme_TeleFlip)
    }
}

private fun createMenus(
    activity: AppCompatActivity,
    contacts: List<ContactModel> = emptyList(),
    chats: List<ChatModel> = emptyList(),
    userCache: BoundedCache<Long, TdApi.User> = BoundedCache(TelegramManager.USER_CACHE_LIMIT),
    toasts: MutableList<Pair<String, Boolean>> = mutableListOf(),
    handler: (TdApi.Function<*>, (TdApi.Object) -> Unit) -> Unit,
): TelegramFeatureMenus {
    val features = TelegramFeatures(handler)
    val manager = mock(TelegramManager::class.java)
    `when`(manager.features).thenReturn(features)
    `when`(manager.keypadTimeoutMs).thenReturn(500L)
    `when`(manager.chats).thenReturn(MutableStateFlow(chats))
    `when`(manager.userCache).thenReturn(userCache)
    doAnswer { invocation ->
        @Suppress("UNCHECKED_CAST")
        val callback = invocation.getArgument<((List<ContactModel>) -> Unit)?>(0)
        callback?.invoke(contacts)
        null
    }.`when`(manager).loadContacts(org.mockito.ArgumentMatchers.any())
    return TelegramFeatureMenus(
        activity = activity,
        manager = manager,
        notify = { msg, err -> toasts.add(msg to err) },
        openChat = {},
        openMessage = { _, _ -> },
        shareLocation = {},
        openBrowserUrl = {},
    )
}

private fun latestOptionsDialog(): OptionsMenuDialog {
    ShadowLooper.idleMainLooper()
    return ShadowDialog.getLatestDialog() as OptionsMenuDialog
}

private fun pressKey(
    dialog: OptionsMenuDialog,
    keyCode: Int,
) {
    dialog.onKeyDown(keyCode, KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
    ShadowLooper.idleMainLooper()
}

private fun optionLabels(dialog: OptionsMenuDialog): List<String> {
    val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)
    val adapter = rv.adapter!!
    return (0 until adapter.itemCount).map { index ->
        val holder = adapter.createViewHolder(rv, adapter.getItemViewType(index))
        adapter.bindViewHolder(holder, index)
        holder.itemView.findViewById<TextView>(R.id.tv_option_label).text.toString()
    }
}
