// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivacyFeaturesTest {
    private var request: TdApi.Function<*>? = null
    private var response: TdApi.Object = TdApi.Ok()
    private val api =
        TelegramFeatures { sent, done ->
            request = sent
            done(response)
        }

    @Test
    fun parseDetectsActiveBaseAudiencesAndDefaultNobody() {
        val everyone =
            PrivacyRulePolicy.parse(
                TdApi.UserPrivacySettingRules(arrayOf(TdApi.UserPrivacySettingRuleAllowAll())),
            )
        assertEquals(TelegramFeatures.Audience.EVERYONE, everyone.audience)

        val contacts =
            PrivacyRulePolicy.parse(
                TdApi.UserPrivacySettingRules(
                    arrayOf(
                        TdApi.UserPrivacySettingRuleAllowContacts(),
                        TdApi.UserPrivacySettingRuleRestrictAll(),
                    ),
                ),
            )
        assertEquals(TelegramFeatures.Audience.CONTACTS, contacts.audience)

        val nobody =
            PrivacyRulePolicy.parse(
                TdApi.UserPrivacySettingRules(arrayOf(TdApi.UserPrivacySettingRuleRestrictAll())),
            )
        assertEquals(TelegramFeatures.Audience.NOBODY, nobody.audience)

        val empty = PrivacyRulePolicy.parse(TdApi.UserPrivacySettingRules(emptyArray()))
        assertEquals(TelegramFeatures.Audience.NOBODY, empty.audience)
    }

    @Test
    fun parseExtractsUserAndChatExceptionsAndPreservesUnknownRules() {
        val premiumRule = TdApi.UserPrivacySettingRuleAllowPremiumUsers()
        val botsRule = TdApi.UserPrivacySettingRuleAllowBots()
        val rules =
            TdApi.UserPrivacySettingRules(
                arrayOf(
                    TdApi.UserPrivacySettingRuleAllowUsers(longArrayOf(11L, 12L)),
                    TdApi.UserPrivacySettingRuleRestrictUsers(longArrayOf(21L)),
                    TdApi.UserPrivacySettingRuleAllowChatMembers(longArrayOf(-1001L)),
                    TdApi.UserPrivacySettingRuleRestrictChatMembers(longArrayOf(-1002L, -1003L)),
                    premiumRule,
                    botsRule,
                    TdApi.UserPrivacySettingRuleAllowContacts(),
                    TdApi.UserPrivacySettingRuleRestrictAll(),
                ),
            )

        val parsed = PrivacyRulePolicy.parse(rules)
        assertEquals(TelegramFeatures.Audience.CONTACTS, parsed.audience)
        assertEquals(setOf(11L, 12L), parsed.allowUserIds)
        assertEquals(setOf(21L), parsed.restrictUserIds)
        assertEquals(setOf(-1001L), parsed.allowChatIds)
        assertEquals(setOf(-1002L, -1003L), parsed.restrictChatIds)
        assertEquals(2, parsed.preservedOtherRules.size)
        assertSame(premiumRule, parsed.preservedOtherRules[0])
        assertSame(botsRule, parsed.preservedOtherRules[1])
    }

    @Test
    fun buildOrdersExceptionsAndPreservedRulesAheadOfBaseAudience() {
        val premiumRule = TdApi.UserPrivacySettingRuleAllowPremiumUsers()
        val config =
            PrivacyRuleConfig(
                audience = TelegramFeatures.Audience.CONTACTS,
                allowUserIds = linkedSetOf(10L, 20L),
                restrictUserIds = linkedSetOf(30L),
                allowChatIds = linkedSetOf(-100L),
                restrictChatIds = linkedSetOf(-200L),
                preservedOtherRules = listOf(premiumRule),
            )

        val built = PrivacyRulePolicy.build(config).rules
        assertEquals(7, built.size)
        assertArrayEquals(longArrayOf(10L, 20L), (built[0] as TdApi.UserPrivacySettingRuleAllowUsers).userIds)
        assertArrayEquals(longArrayOf(30L), (built[1] as TdApi.UserPrivacySettingRuleRestrictUsers).userIds)
        assertArrayEquals(longArrayOf(-100L), (built[2] as TdApi.UserPrivacySettingRuleAllowChatMembers).chatIds)
        assertArrayEquals(longArrayOf(-200L), (built[3] as TdApi.UserPrivacySettingRuleRestrictChatMembers).chatIds)
        assertSame(premiumRule, built[4])
        assertTrue(built[5] is TdApi.UserPrivacySettingRuleAllowContacts)
        assertTrue(built[6] is TdApi.UserPrivacySettingRuleRestrictAll)
    }

    @Test
    fun exceptionUpdatesResolveAllowAndRestrictOverlap() {
        val initial =
            PrivacyRuleConfig(
                audience = TelegramFeatures.Audience.NOBODY,
                allowUserIds = setOf(1L, 2L),
                restrictUserIds = setOf(3L),
                allowChatIds = setOf(-10L),
                restrictChatIds = setOf(-20L),
            )

        val afterRestrictUser = PrivacyRulePolicy.withUserExceptions(initial, isAllow = false, selectedUserIds = setOf(2L, 3L))
        assertEquals(setOf(1L), afterRestrictUser.allowUserIds)
        assertEquals(setOf(2L, 3L), afterRestrictUser.restrictUserIds)

        val afterAllowChat = PrivacyRulePolicy.withChatExceptions(initial, isAllow = true, selectedChatIds = setOf(-10L, -20L))
        assertEquals(setOf(-10L, -20L), afterAllowChat.allowChatIds)
        assertTrue(afterAllowChat.restrictChatIds.isEmpty())
    }

    @Test
    fun setPrivacyRulesSendsTdLibRequestWithOrderedRules() {
        val config =
            PrivacyRuleConfig(
                audience = TelegramFeatures.Audience.NOBODY,
                allowUserIds = linkedSetOf(42L),
                restrictChatIds = linkedSetOf(-999L),
                preservedOtherRules = listOf(TdApi.UserPrivacySettingRuleAllowBots()),
            )
        api.setPrivacyRules(TdApi.UserPrivacySettingAllowFindingByPhoneNumber(), config) {
            assertTrue(it.isSuccess)
        }

        val sent = request as TdApi.SetUserPrivacySettingRules
        assertTrue(sent.setting is TdApi.UserPrivacySettingAllowFindingByPhoneNumber)
        assertEquals(4, sent.rules.rules.size)
        assertTrue(sent.rules.rules[0] is TdApi.UserPrivacySettingRuleAllowUsers)
        assertTrue(sent.rules.rules[1] is TdApi.UserPrivacySettingRuleRestrictChatMembers)
        assertTrue(sent.rules.rules[2] is TdApi.UserPrivacySettingRuleAllowBots)
        assertTrue(sent.rules.rules[3] is TdApi.UserPrivacySettingRuleRestrictAll)
    }

    @Test
    fun privacyUserAndAccountTtlWrappersSendExpectedRequests() {
        response = TdApi.User().apply { id = 77L }
        api.privacyUser(77L) { result ->
            assertTrue(result.isSuccess)
            assertEquals(77L, result.getOrNull()?.id)
        }
        assertEquals(77L, (request as TdApi.GetUser).userId)

        response = TdApi.AccountTtl(180)
        api.accountTtl { result ->
            assertTrue(result.isSuccess)
            assertEquals(180, result.getOrNull()?.days)
        }
        assertTrue(request is TdApi.GetAccountTtl)
    }

    @Test
    fun setAccountTtlValidatesRangeAndFormatsPresets() {
        api.setAccountTtl(29) { assertTrue(it.isFailure) }
        assertNull(request)

        api.setAccountTtl(731) { assertTrue(it.isFailure) }
        assertNull(request)

        response = TdApi.Ok()
        api.setAccountTtl(30) { assertTrue(it.isSuccess) }
        assertEquals(30, (request as TdApi.SetAccountTtl).ttl.days)

        api.setAccountTtl(730) { assertTrue(it.isSuccess) }
        assertEquals(730, (request as TdApi.SetAccountTtl).ttl.days)

        assertTrue(PrivacyRulePolicy.isShorteningTtl(365, 180))
        assertFalse(PrivacyRulePolicy.isShorteningTtl(180, 180))
        assertFalse(PrivacyRulePolicy.isShorteningTtl(180, 365))
        assertFalse(PrivacyRulePolicy.isShorteningTtl(null, 30))

        assertEquals("1 month", PrivacyRulePolicy.formatTtl(30))
        assertEquals("18 months", PrivacyRulePolicy.formatTtl(548))
        assertEquals("120 days", PrivacyRulePolicy.formatTtl(120))
    }

    @Test
    fun archiveChatListSettingsWrappersSendExpectedRequests() {
        response = TdApi.ArchiveChatListSettings(true, false, true)
        api.archiveChatListSettings { result ->
            assertTrue(result.isSuccess)
            val settings = result.getOrNull()!!
            assertTrue(settings.archiveAndMuteNewChatsFromUnknownUsers)
            assertFalse(settings.keepUnmutedChatsArchived)
            assertTrue(settings.keepChatsFromFoldersArchived)
        }
        assertTrue(request is TdApi.GetArchiveChatListSettings)

        val updated = TdApi.ArchiveChatListSettings(false, true, true)
        response = TdApi.Ok()
        api.setArchiveChatListSettings(updated) { result ->
            assertTrue(result.isSuccess)
        }
        val sent = request as TdApi.SetArchiveChatListSettings
        assertFalse(sent.settings.archiveAndMuteNewChatsFromUnknownUsers)
        assertTrue(sent.settings.keepUnmutedChatsArchived)
        assertTrue(sent.settings.keepChatsFromFoldersArchived)
    }

    @Test
    fun canArchiveAndMuteNonContactsReadsOptionAndPropagatesError() {
        response = TdApi.OptionValueBoolean(true)
        api.canArchiveAndMuteNonContacts { result ->
            assertTrue(result.isSuccess)
            assertEquals(true, result.getOrNull())
        }
        assertEquals(
            PrivacyRulePolicy.OPTION_CAN_ARCHIVE_AND_MUTE_NON_CONTACTS,
            (request as TdApi.GetOption).name,
        )

        response = TdApi.OptionValueBoolean(false)
        api.canArchiveAndMuteNonContacts { result ->
            assertTrue(result.isSuccess)
            assertEquals(false, result.getOrNull())
        }

        response = TdApi.OptionValueEmpty()
        api.canArchiveAndMuteNonContacts { result ->
            assertTrue(result.isSuccess)
            assertEquals(false, result.getOrNull())
        }

        response = TdApi.Error(400, "Option lookup failed")
        api.canArchiveAndMuteNonContacts { result ->
            assertTrue(result.isFailure)
            assertEquals("Option lookup failed", result.exceptionOrNull()?.message)
        }
    }

    @Test
    fun toggleArchiveAndMuteNonContactsPreservesOtherFieldsAndFormatsLabels() {
        val initial = TdApi.ArchiveChatListSettings(false, true, false)
        val toggledOn = PrivacyRulePolicy.toggleArchiveAndMuteNonContacts(initial)
        assertTrue(toggledOn.archiveAndMuteNewChatsFromUnknownUsers)
        assertTrue(toggledOn.keepUnmutedChatsArchived)
        assertFalse(toggledOn.keepChatsFromFoldersArchived)

        val toggledOff = PrivacyRulePolicy.toggleArchiveAndMuteNonContacts(toggledOn)
        assertFalse(toggledOff.archiveAndMuteNewChatsFromUnknownUsers)
        assertTrue(toggledOff.keepUnmutedChatsArchived)
        assertFalse(toggledOff.keepChatsFromFoldersArchived)

        assertEquals(
            "Archive & mute non-contacts: ON",
            PrivacyRulePolicy.formatArchiveMuteNonContactsLabel(enabled = true),
        )
        assertEquals(
            "Archive & mute non-contacts: OFF",
            PrivacyRulePolicy.formatArchiveMuteNonContactsLabel(enabled = false),
        )
        assertEquals(
            "Archive & mute non-contacts",
            PrivacyRulePolicy.formatArchiveMuteNonContactsLabel(enabled = null),
        )
        assertEquals(
            "Archive & mute non-contacts: Unavailable",
            PrivacyRulePolicy.formatArchiveMuteNonContactsLabel(enabled = true, available = false),
        )
    }

    @Test
    fun toggleKeepUnmutedAndFolderChatsArchivedPreserveOtherFieldsAndFormatLabels() {
        val initial = TdApi.ArchiveChatListSettings(true, false, true)

        val unmutedOn = PrivacyRulePolicy.toggleKeepUnmutedChatsArchived(initial)
        assertTrue(unmutedOn.archiveAndMuteNewChatsFromUnknownUsers)
        assertTrue(unmutedOn.keepUnmutedChatsArchived)
        assertTrue(unmutedOn.keepChatsFromFoldersArchived)

        val unmutedOff = PrivacyRulePolicy.toggleKeepUnmutedChatsArchived(unmutedOn)
        assertTrue(unmutedOff.archiveAndMuteNewChatsFromUnknownUsers)
        assertFalse(unmutedOff.keepUnmutedChatsArchived)
        assertTrue(unmutedOff.keepChatsFromFoldersArchived)

        val foldersOff = PrivacyRulePolicy.toggleKeepChatsFromFoldersArchived(initial)
        assertTrue(foldersOff.archiveAndMuteNewChatsFromUnknownUsers)
        assertFalse(foldersOff.keepUnmutedChatsArchived)
        assertFalse(foldersOff.keepChatsFromFoldersArchived)

        val foldersOn = PrivacyRulePolicy.toggleKeepChatsFromFoldersArchived(foldersOff)
        assertTrue(foldersOn.archiveAndMuteNewChatsFromUnknownUsers)
        assertFalse(foldersOn.keepUnmutedChatsArchived)
        assertTrue(foldersOn.keepChatsFromFoldersArchived)

        assertEquals(
            "Keep unmuted archived: ON",
            PrivacyRulePolicy.formatKeepUnmutedArchivedLabel(enabled = true),
        )
        assertEquals(
            "Keep unmuted archived: OFF",
            PrivacyRulePolicy.formatKeepUnmutedArchivedLabel(enabled = false),
        )
        assertEquals(
            "Keep unmuted archived",
            PrivacyRulePolicy.formatKeepUnmutedArchivedLabel(enabled = null),
        )
        assertEquals(
            "Keep folder chats archived: ON",
            PrivacyRulePolicy.formatKeepFolderChatsArchivedLabel(enabled = true),
        )
        assertEquals(
            "Keep folder chats archived: OFF",
            PrivacyRulePolicy.formatKeepFolderChatsArchivedLabel(enabled = false),
        )
        assertEquals(
            "Keep folder chats archived",
            PrivacyRulePolicy.formatKeepFolderChatsArchivedLabel(enabled = null),
        )
    }

    @Test
    fun defaultMessageAutoDeleteValidationFormattingAndWrappers() {
        assertTrue(PrivacyRulePolicy.isValidDefaultAutoDeleteSeconds(0))
        assertTrue(PrivacyRulePolicy.isValidDefaultAutoDeleteSeconds(86_400))
        assertTrue(PrivacyRulePolicy.isValidDefaultAutoDeleteSeconds(14 * 86_400))
        assertTrue(PrivacyRulePolicy.isValidDefaultAutoDeleteSeconds(365 * 86_400))

        assertFalse(PrivacyRulePolicy.isValidDefaultAutoDeleteSeconds(-86_400))
        assertFalse(PrivacyRulePolicy.isValidDefaultAutoDeleteSeconds(3_600))
        assertFalse(PrivacyRulePolicy.isValidDefaultAutoDeleteSeconds(86_401))
        assertFalse(PrivacyRulePolicy.isValidDefaultAutoDeleteSeconds(366 * 86_400))

        assertEquals("Off", PrivacyRulePolicy.formatDefaultAutoDelete(0))
        assertEquals("24 Hours", PrivacyRulePolicy.formatDefaultAutoDelete(86_400))
        assertEquals("7 Days", PrivacyRulePolicy.formatDefaultAutoDelete(604_800))
        assertEquals("30 Days", PrivacyRulePolicy.formatDefaultAutoDelete(2_592_000))
        assertEquals("1 Year", PrivacyRulePolicy.formatDefaultAutoDelete(31_536_000))
        assertEquals("14 Days", PrivacyRulePolicy.formatDefaultAutoDelete(14 * 86_400))
        assertEquals("Off", PrivacyRulePolicy.formatDefaultAutoDelete(-1))

        response = TdApi.MessageAutoDeleteTime(604_800)
        api.defaultMessageAutoDeleteTime { result ->
            assertTrue(result.isSuccess)
            assertEquals(604_800, result.getOrNull()?.time)
        }
        assertTrue(request is TdApi.GetDefaultMessageAutoDeleteTime)

        request = null
        api.setDefaultMessageAutoDeleteTime(3_600) { assertTrue(it.isFailure) }
        assertNull(request)

        api.setDefaultMessageAutoDeleteTime(366 * 86_400) { assertTrue(it.isFailure) }
        assertNull(request)

        response = TdApi.Ok()
        api.setDefaultMessageAutoDeleteTime(0) { assertTrue(it.isSuccess) }
        assertEquals(0, (request as TdApi.SetDefaultMessageAutoDeleteTime).messageAutoDeleteTime.time)

        api.setDefaultMessageAutoDeleteTime(604_800) { assertTrue(it.isSuccess) }
        assertEquals(604_800, (request as TdApi.SetDefaultMessageAutoDeleteTime).messageAutoDeleteTime.time)
    }
}
