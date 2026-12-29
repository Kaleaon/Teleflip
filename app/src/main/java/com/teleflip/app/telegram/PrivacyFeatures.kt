// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import org.drinkless.tdlib.TdApi

/**
 * TDLib privacy setting and account TTL queries on [TelegramFeatures], kept in a
 * dedicated extension file so [TelegramFeatures] stays under Detekt's
 * TooManyFunctions threshold (same pattern as TwoStepFeatures.kt).
 */
fun TelegramFeatures.privacy(
    setting: TdApi.UserPrivacySetting,
    done: (Result<TdApi.UserPrivacySettingRules>) -> Unit,
) = query(TdApi.GetUserPrivacySettingRules(setting), done)

fun TelegramFeatures.setPrivacy(
    setting: TdApi.UserPrivacySetting,
    previous: TdApi.UserPrivacySettingRules,
    audience: TelegramFeatures.Audience,
    done: (Result<TdApi.Ok>) -> Unit,
) {
    // Keep explicit user/chat exceptions and unrecognized rules in their existing priority order.
    val exceptions =
        previous.rules.orEmpty().filterNot {
            it is TdApi.UserPrivacySettingRuleAllowAll ||
                it is TdApi.UserPrivacySettingRuleAllowContacts ||
                it is TdApi.UserPrivacySettingRuleRestrictAll ||
                it is TdApi.UserPrivacySettingRuleRestrictContacts
        }
    val base = PrivacyRulePolicy.baseRulesFor(audience)
    query(
        TdApi.SetUserPrivacySettingRules(
            setting,
            TdApi.UserPrivacySettingRules((exceptions + base).toTypedArray()),
        ),
        done,
    )
}

fun TelegramFeatures.setPrivacyRules(
    setting: TdApi.UserPrivacySetting,
    config: PrivacyRuleConfig,
    done: (Result<TdApi.Ok>) -> Unit,
) {
    query(TdApi.SetUserPrivacySettingRules(setting, PrivacyRulePolicy.build(config)), done)
}

fun TelegramFeatures.privacyUser(
    userId: Long,
    done: (Result<TdApi.User>) -> Unit,
) = query(TdApi.GetUser(userId), done)

fun TelegramFeatures.accountTtl(done: (Result<TdApi.AccountTtl>) -> Unit) {
    query(TdApi.GetAccountTtl(), done)
}

fun TelegramFeatures.setAccountTtl(
    days: Int,
    done: (Result<TdApi.Ok>) -> Unit,
) {
    if (!PrivacyRulePolicy.isValidAccountTtlDays(days)) {
        done(
            Result.failure(
                IllegalArgumentException(
                    "Account auto-delete period must be between " +
                        "${PrivacyRulePolicy.ACCOUNT_TTL_MIN_DAYS} and " +
                        "${PrivacyRulePolicy.ACCOUNT_TTL_MAX_DAYS} days",
                ),
            ),
        )
        return
    }
    query(TdApi.SetAccountTtl(TdApi.AccountTtl(days)), done)
}

fun TelegramFeatures.defaultMessageAutoDeleteTime(done: (Result<TdApi.MessageAutoDeleteTime>) -> Unit) {
    query(TdApi.GetDefaultMessageAutoDeleteTime(), done)
}

fun TelegramFeatures.setDefaultMessageAutoDeleteTime(
    seconds: Int,
    done: (Result<TdApi.Ok>) -> Unit,
) {
    if (!PrivacyRulePolicy.isValidDefaultAutoDeleteSeconds(seconds)) {
        done(
            Result.failure(
                IllegalArgumentException(
                    "Default auto-delete timer must be 0 or whole days up to " +
                        "${PrivacyRulePolicy.DEFAULT_AUTO_DELETE_MAX_DAYS} days",
                ),
            ),
        )
        return
    }
    query(TdApi.SetDefaultMessageAutoDeleteTime(TdApi.MessageAutoDeleteTime(seconds)), done)
}

fun TelegramFeatures.archiveChatListSettings(done: (Result<TdApi.ArchiveChatListSettings>) -> Unit) {
    query(TdApi.GetArchiveChatListSettings(), done)
}

fun TelegramFeatures.setArchiveChatListSettings(
    settings: TdApi.ArchiveChatListSettings,
    done: (Result<TdApi.Ok>) -> Unit,
) {
    query(TdApi.SetArchiveChatListSettings(settings), done)
}

fun TelegramFeatures.canArchiveAndMuteNonContacts(done: (Result<Boolean>) -> Unit) {
    query<TdApi.OptionValue>(TdApi.GetOption(PrivacyRulePolicy.OPTION_CAN_ARCHIVE_AND_MUTE_NON_CONTACTS)) { result ->
        done(
            result.map { option ->
                (option as? TdApi.OptionValueBoolean)?.value == true
            },
        )
    }
}
