// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import com.teleflip.app.storage.AutoSaveGalleryConfig
import com.teleflip.app.storage.AutoSaveGalleryPolicy
import com.teleflip.app.storage.AutoSaveScope
import com.teleflip.app.storage.AutoSaveScopeRule
import org.drinkless.tdlib.TdApi

/**
 * Pure mapper between Teleflip's per-scope / per-chat gallery auto-save
 * rules and TDLib `TdApi.AutosaveSettings` / `TdApi.ScopeAutosaveSettings`.
 */
object AutoSaveTdMapper {
    fun toTdScope(scope: AutoSaveScope): TdApi.AutosaveSettingsScope =
        when (scope) {
            AutoSaveScope.PRIVATE_CHATS -> TdApi.AutosaveSettingsScopePrivateChats()
            AutoSaveScope.GROUPS -> TdApi.AutosaveSettingsScopeGroupChats()
            AutoSaveScope.CHANNELS -> TdApi.AutosaveSettingsScopeChannelChats()
        }

    fun toTdChatScope(chatId: Long): TdApi.AutosaveSettingsScopeChat = TdApi.AutosaveSettingsScopeChat(chatId)

    fun toTdScopeSettings(rule: AutoSaveScopeRule): TdApi.ScopeAutosaveSettings =
        TdApi.ScopeAutosaveSettings(
            rule.autosavePhotos,
            rule.autosaveVideos,
            AutoSaveGalleryPolicy.clampVideoFileSize(rule.maxVideoFileSize),
        )

    fun fromTdScopeSettings(td: TdApi.ScopeAutosaveSettings?): AutoSaveScopeRule {
        if (td == null) return AutoSaveScopeRule()
        return AutoSaveScopeRule(
            autosavePhotos = td.autosavePhotos,
            autosaveVideos = td.autosaveVideos,
            maxVideoFileSize = AutoSaveGalleryPolicy.clampVideoFileSize(td.maxVideoFileSize),
        )
    }

    fun fromTdAutosaveSettings(td: TdApi.AutosaveSettings): AutoSaveGalleryConfig {
        val exceptions = LinkedHashMap<Long, AutoSaveScopeRule>()
        td.exceptions?.forEach { exc ->
            if (exc != null && exc.settings != null) {
                exceptions[exc.chatId] = fromTdScopeSettings(exc.settings)
            }
        }
        return AutoSaveGalleryConfig(
            privateChats = fromTdScopeSettings(td.privateChatSettings),
            groups = fromTdScopeSettings(td.groupSettings),
            channels = fromTdScopeSettings(td.channelSettings),
            exceptions = exceptions,
        )
    }

    fun applyTdUpdate(
        current: AutoSaveGalleryConfig,
        update: TdApi.UpdateAutosaveSettings,
    ): AutoSaveGalleryConfig {
        val scope = update.scope ?: return current
        val tdSettings = update.settings
        return when (scope) {
            is TdApi.AutosaveSettingsScopePrivateChats ->
                current.withScopeRule(AutoSaveScope.PRIVATE_CHATS, fromTdScopeSettings(tdSettings))
            is TdApi.AutosaveSettingsScopeGroupChats ->
                current.withScopeRule(AutoSaveScope.GROUPS, fromTdScopeSettings(tdSettings))
            is TdApi.AutosaveSettingsScopeChannelChats ->
                current.withScopeRule(AutoSaveScope.CHANNELS, fromTdScopeSettings(tdSettings))
            is TdApi.AutosaveSettingsScopeChat ->
                if (tdSettings == null) {
                    current.withoutException(scope.chatId)
                } else {
                    current.withException(scope.chatId, fromTdScopeSettings(tdSettings))
                }
            else -> current
        }
    }
}
