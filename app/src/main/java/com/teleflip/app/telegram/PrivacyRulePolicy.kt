// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import org.drinkless.tdlib.TdApi

data class PrivacyRuleConfig(
    val audience: TelegramFeatures.Audience,
    val allowUserIds: Set<Long> = emptySet(),
    val restrictUserIds: Set<Long> = emptySet(),
    val allowChatIds: Set<Long> = emptySet(),
    val restrictChatIds: Set<Long> = emptySet(),
    val preservedOtherRules: List<TdApi.UserPrivacySettingRule> = emptyList(),
)

data class AccountTtlPreset(
    val days: Int,
    val label: String,
)

/**
 * Pure parser, builder, and validator for TDLib [TdApi.UserPrivacySettingRules]
 * and [TdApi.AccountTtl] values. Preserves TDLib rule precedence (explicit user
 * and chat exceptions before base audience rules) and retains unrecognized or
 * Premium-only rules without stripping them.
 */
@Suppress("TooManyFunctions")
object PrivacyRulePolicy {
    const val ACCOUNT_TTL_MIN_DAYS = 30
    const val ACCOUNT_TTL_MAX_DAYS = 730
    const val OPTION_CAN_ARCHIVE_AND_MUTE_NON_CONTACTS = "can_archive_and_mute_new_chats_from_unknown_users"

    val ACCOUNT_TTL_PRESETS: List<AccountTtlPreset> =
        listOf(
            AccountTtlPreset(30, "1 month"),
            AccountTtlPreset(90, "3 months"),
            AccountTtlPreset(180, "6 months"),
            AccountTtlPreset(365, "12 months"),
            AccountTtlPreset(548, "18 months"),
            AccountTtlPreset(730, "24 months"),
        )

    fun parse(rules: TdApi.UserPrivacySettingRules?): PrivacyRuleConfig {
        var audience: TelegramFeatures.Audience? = null
        val allowUsers = linkedSetOf<Long>()
        val restrictUsers = linkedSetOf<Long>()
        val allowChats = linkedSetOf<Long>()
        val restrictChats = linkedSetOf<Long>()
        val preserved = mutableListOf<TdApi.UserPrivacySettingRule>()

        rules?.rules.orEmpty().forEach { rule ->
            val mappedAudience = audienceForRule(rule)
            when {
                mappedAudience != null -> if (audience == null) audience = mappedAudience
                rule is TdApi.UserPrivacySettingRuleAllowUsers -> rule.userIds?.forEach(allowUsers::add)
                rule is TdApi.UserPrivacySettingRuleRestrictUsers -> rule.userIds?.forEach(restrictUsers::add)
                rule is TdApi.UserPrivacySettingRuleAllowChatMembers -> rule.chatIds?.forEach(allowChats::add)
                rule is TdApi.UserPrivacySettingRuleRestrictChatMembers -> rule.chatIds?.forEach(restrictChats::add)
                rule is TdApi.UserPrivacySettingRuleRestrictContacts -> Unit
                else -> preserved += rule
            }
        }

        return PrivacyRuleConfig(
            audience = audience ?: TelegramFeatures.Audience.NOBODY,
            allowUserIds = allowUsers,
            restrictUserIds = restrictUsers,
            allowChatIds = allowChats,
            restrictChatIds = restrictChats,
            preservedOtherRules = preserved,
        )
    }

    fun build(config: PrivacyRuleConfig): TdApi.UserPrivacySettingRules {
        val rules = mutableListOf<TdApi.UserPrivacySettingRule>()
        if (config.allowUserIds.isNotEmpty()) {
            rules += TdApi.UserPrivacySettingRuleAllowUsers(config.allowUserIds.toLongArray())
        }
        if (config.restrictUserIds.isNotEmpty()) {
            rules += TdApi.UserPrivacySettingRuleRestrictUsers(config.restrictUserIds.toLongArray())
        }
        if (config.allowChatIds.isNotEmpty()) {
            rules += TdApi.UserPrivacySettingRuleAllowChatMembers(config.allowChatIds.toLongArray())
        }
        if (config.restrictChatIds.isNotEmpty()) {
            rules += TdApi.UserPrivacySettingRuleRestrictChatMembers(config.restrictChatIds.toLongArray())
        }
        rules += config.preservedOtherRules
        rules += baseRulesFor(config.audience)
        return TdApi.UserPrivacySettingRules(rules.toTypedArray())
    }

    fun baseRulesFor(audience: TelegramFeatures.Audience): List<TdApi.UserPrivacySettingRule> =
        when (audience) {
            TelegramFeatures.Audience.EVERYONE -> listOf(TdApi.UserPrivacySettingRuleAllowAll())
            TelegramFeatures.Audience.CONTACTS ->
                listOf(
                    TdApi.UserPrivacySettingRuleAllowContacts(),
                    TdApi.UserPrivacySettingRuleRestrictAll(),
                )
            TelegramFeatures.Audience.NOBODY -> listOf(TdApi.UserPrivacySettingRuleRestrictAll())
        }

    fun withUserExceptions(
        config: PrivacyRuleConfig,
        isAllow: Boolean,
        selectedUserIds: Set<Long>,
    ): PrivacyRuleConfig {
        val normalized = LinkedHashSet(selectedUserIds)
        return if (isAllow) {
            config.copy(
                allowUserIds = normalized,
                restrictUserIds = config.restrictUserIds - normalized,
            )
        } else {
            config.copy(
                allowUserIds = config.allowUserIds - normalized,
                restrictUserIds = normalized,
            )
        }
    }

    fun withChatExceptions(
        config: PrivacyRuleConfig,
        isAllow: Boolean,
        selectedChatIds: Set<Long>,
    ): PrivacyRuleConfig {
        val normalized = LinkedHashSet(selectedChatIds)
        return if (isAllow) {
            config.copy(
                allowChatIds = normalized,
                restrictChatIds = config.restrictChatIds - normalized,
            )
        } else {
            config.copy(
                allowChatIds = config.allowChatIds - normalized,
                restrictChatIds = normalized,
            )
        }
    }

    fun isValidAccountTtlDays(days: Int): Boolean = days in ACCOUNT_TTL_MIN_DAYS..ACCOUNT_TTL_MAX_DAYS

    fun isShorteningTtl(
        currentDays: Int?,
        newDays: Int,
    ): Boolean = currentDays != null && newDays < currentDays

    fun formatTtl(days: Int): String =
        ACCOUNT_TTL_PRESETS.firstOrNull { it.days == days }?.label
            ?: "$days days"

    fun toggleArchiveAndMuteNonContacts(current: TdApi.ArchiveChatListSettings): TdApi.ArchiveChatListSettings =
        TdApi.ArchiveChatListSettings(
            !current.archiveAndMuteNewChatsFromUnknownUsers,
            current.keepUnmutedChatsArchived,
            current.keepChatsFromFoldersArchived,
        )

    fun toggleKeepUnmutedChatsArchived(current: TdApi.ArchiveChatListSettings): TdApi.ArchiveChatListSettings =
        TdApi.ArchiveChatListSettings(
            current.archiveAndMuteNewChatsFromUnknownUsers,
            !current.keepUnmutedChatsArchived,
            current.keepChatsFromFoldersArchived,
        )

    fun toggleKeepChatsFromFoldersArchived(current: TdApi.ArchiveChatListSettings): TdApi.ArchiveChatListSettings =
        TdApi.ArchiveChatListSettings(
            current.archiveAndMuteNewChatsFromUnknownUsers,
            current.keepUnmutedChatsArchived,
            !current.keepChatsFromFoldersArchived,
        )

    fun formatArchiveMuteNonContactsLabel(
        enabled: Boolean?,
        available: Boolean = true,
    ): String =
        when {
            !available -> "Archive & mute non-contacts: Unavailable"
            enabled == true -> "Archive & mute non-contacts: ON"
            enabled == false -> "Archive & mute non-contacts: OFF"
            else -> "Archive & mute non-contacts"
        }

    fun formatKeepUnmutedArchivedLabel(enabled: Boolean?): String =
        when (enabled) {
            true -> "Keep unmuted archived: ON"
            false -> "Keep unmuted archived: OFF"
            null -> "Keep unmuted archived"
        }

    fun formatKeepFolderChatsArchivedLabel(enabled: Boolean?): String =
        when (enabled) {
            true -> "Keep folder chats archived: ON"
            false -> "Keep folder chats archived: OFF"
            null -> "Keep folder chats archived"
        }
}

private fun audienceForRule(rule: TdApi.UserPrivacySettingRule): TelegramFeatures.Audience? =
    when (rule) {
        is TdApi.UserPrivacySettingRuleAllowAll -> TelegramFeatures.Audience.EVERYONE
        is TdApi.UserPrivacySettingRuleAllowContacts -> TelegramFeatures.Audience.CONTACTS
        is TdApi.UserPrivacySettingRuleRestrictAll -> TelegramFeatures.Audience.NOBODY
        else -> null
    }
