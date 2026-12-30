// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.teleflip.app.R
import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.ContactModel
import com.teleflip.app.model.UiText
import com.teleflip.app.telegram.ChatHydration
import com.teleflip.app.telegram.PrivacyRuleConfig
import com.teleflip.app.telegram.PrivacyRulePolicy
import com.teleflip.app.telegram.TelegramFeatures
import com.teleflip.app.telegram.TelegramManager
import com.teleflip.app.telegram.UserHydration
import com.teleflip.app.telegram.accountTtl
import com.teleflip.app.telegram.archiveChatListSettings
import com.teleflip.app.telegram.canArchiveAndMuteNonContacts
import com.teleflip.app.telegram.defaultMessageAutoDeleteTime
import com.teleflip.app.telegram.privacy
import com.teleflip.app.telegram.privacyUser
import com.teleflip.app.telegram.setAccountTtl
import com.teleflip.app.telegram.setArchiveChatListSettings
import com.teleflip.app.telegram.setDefaultMessageAutoDeleteTime
import com.teleflip.app.telegram.setPrivacyRules
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import org.drinkless.tdlib.TdApi
import kotlin.coroutines.resume

/**
 * Keypad-first coordinator for Telegram privacy categories, base audience
 * selection, per-user/per-chat Always Share and Never Share exception pickers,
 * and Account auto-delete (TTL) presets.
 */
class PrivacyMenus(
    private val activity: AppCompatActivity,
    private val manager: TelegramManager,
    private val api: () -> TelegramFeatures,
    private val menu: (String, List<MenuOption>) -> Unit,
    private val confirm: (String, String, () -> Unit) -> Unit,
    private val notify: (String, Boolean) -> Unit,
    private val maxConcurrentFetches: Int = UserHydration.DEFAULT_MAX_CONCURRENCY,
) {
    data class PrivacyCategory(
        val name: String,
        val setting: TdApi.UserPrivacySetting,
    )

    fun open() {
        val options =
            PRIVACY_CATEGORIES.mapIndexed { index, category ->
                MenuOption(index + 1, category.name) {
                    openCategory(category)
                }
            } +
                MenuOption(PRIVACY_CATEGORIES.size + 1, UiText.resource(R.string.menu_privacy_menus_archive_settings)) {
                    openArchiveSettings()
                }
        menu("Privacy", options)
    }

    fun openArchiveSettings() {
        api().archiveChatListSettings { settingsResult ->
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                settingsResult.fold(
                    onSuccess = { settings ->
                        api().canArchiveAndMuteNonContacts { canResult ->
                            activity.runOnUiThread {
                                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                                showArchiveSettings(settings, canResult.getOrNull())
                            }
                        }
                    },
                    onFailure = { error ->
                        notify(
                            com.teleflip.app.model.UserErrorFormatter.formatCallbackError(
                                error,
                                "Unable to load archive settings.",
                            ),
                            true,
                        )
                    },
                )
            }
        }
    }

    private fun showArchiveSettings(
        settings: TdApi.ArchiveChatListSettings,
        canArchiveNonContacts: Boolean?,
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        val options =
            listOf(
                MenuOption(
                    1,
                    PrivacyRulePolicy.formatArchiveMuteNonContactsLabel(
                        enabled = settings.archiveAndMuteNewChatsFromUnknownUsers,
                        available = canArchiveNonContacts != false,
                    ),
                ) {
                    toggleArchiveAndMuteNonContacts(
                        cachedSettings = settings,
                        available = canArchiveNonContacts,
                        onUpdated = { updated -> showArchiveSettings(updated, true) },
                        onUnavailable = { showArchiveSettings(settings, false) },
                    )
                },
                MenuOption(2, PrivacyRulePolicy.formatKeepUnmutedArchivedLabel(settings.keepUnmutedChatsArchived)) {
                    toggleKeepUnmutedChatsArchived(
                        cachedSettings = settings,
                        onUpdated = { updated -> showArchiveSettings(updated, canArchiveNonContacts) },
                    )
                },
                MenuOption(3, PrivacyRulePolicy.formatKeepFolderChatsArchivedLabel(settings.keepChatsFromFoldersArchived)) {
                    toggleKeepChatsFromFoldersArchived(
                        cachedSettings = settings,
                        onUpdated = { updated -> showArchiveSettings(updated, canArchiveNonContacts) },
                    )
                },
            )
        OptionsMenuDialog(context = activity, title = "Archive Settings", options = options, onCancel = { open() }).showSingleInstance("privacy-archive")
    }

    fun toggleArchiveAndMuteNonContacts(
        cachedSettings: TdApi.ArchiveChatListSettings? = null,
        available: Boolean? = null,
        onUpdated: (TdApi.ArchiveChatListSettings) -> Unit = {},
        onUnavailable: () -> Unit = {},
        onDone: () -> Unit = {},
    ) {
        when (available) {
            false -> {
                notify("Archive & mute non-contacts is unavailable for this account", false)
                onUnavailable()
                onDone()
            }
            true ->
                toggleArchiveSetting(
                    cachedSettings = cachedSettings,
                    transform = PrivacyRulePolicy::toggleArchiveAndMuteNonContacts,
                    successMessage = { updated ->
                        "Archive & mute non-contacts ${if (updated.archiveAndMuteNewChatsFromUnknownUsers) "enabled" else "disabled"}"
                    },
                    onUpdated = onUpdated,
                    onDone = onDone,
                )
            null -> {
                api().canArchiveAndMuteNonContacts { canResult ->
                    activity.runOnUiThread {
                        if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                        canResult.fold(
                            onSuccess = { canArchive ->
                                if (canArchive) {
                                    toggleArchiveAndMuteNonContacts(cachedSettings, true, onUpdated, onUnavailable, onDone)
                                } else {
                                    notify("Archive & mute non-contacts is unavailable for this account", false)
                                    onUnavailable()
                                    onDone()
                                }
                            },
                            onFailure = { error ->
                                notify(
                                    com.teleflip.app.model.UserErrorFormatter.formatCallbackError(
                                        error,
                                        "Unable to check archive settings.",
                                    ),
                                    true,
                                )
                                onDone()
                            },
                        )
                    }
                }
            }
        }
    }

    fun toggleKeepUnmutedChatsArchived(
        cachedSettings: TdApi.ArchiveChatListSettings? = null,
        onUpdated: (TdApi.ArchiveChatListSettings) -> Unit = {},
        onDone: () -> Unit = {},
    ) {
        toggleArchiveSetting(
            cachedSettings = cachedSettings,
            transform = PrivacyRulePolicy::toggleKeepUnmutedChatsArchived,
            successMessage = { updated ->
                "Keep unmuted archived ${if (updated.keepUnmutedChatsArchived) "enabled" else "disabled"}"
            },
            onUpdated = onUpdated,
            onDone = onDone,
        )
    }

    fun toggleKeepChatsFromFoldersArchived(
        cachedSettings: TdApi.ArchiveChatListSettings? = null,
        onUpdated: (TdApi.ArchiveChatListSettings) -> Unit = {},
        onDone: () -> Unit = {},
    ) {
        toggleArchiveSetting(
            cachedSettings = cachedSettings,
            transform = PrivacyRulePolicy::toggleKeepChatsFromFoldersArchived,
            successMessage = { updated ->
                "Keep folder chats archived ${if (updated.keepChatsFromFoldersArchived) "enabled" else "disabled"}"
            },
            onUpdated = onUpdated,
            onDone = onDone,
        )
    }

    private fun toggleArchiveSetting(
        cachedSettings: TdApi.ArchiveChatListSettings?,
        transform: (TdApi.ArchiveChatListSettings) -> TdApi.ArchiveChatListSettings,
        successMessage: (TdApi.ArchiveChatListSettings) -> String,
        onUpdated: (TdApi.ArchiveChatListSettings) -> Unit,
        onDone: () -> Unit,
    ) {
        if (cachedSettings != null) {
            val updated = transform(cachedSettings)
            saveArchiveChatListSettings(updated, successMessage(updated), onUpdated, onDone)
            return
        }
        api().archiveChatListSettings { result ->
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                result.fold(
                    onSuccess = { current ->
                        val updated = transform(current)
                        saveArchiveChatListSettings(updated, successMessage(updated), onUpdated, onDone)
                    },
                    onFailure = { error ->
                        notify(
                            com.teleflip.app.model.UserErrorFormatter.formatCallbackError(
                                error,
                                "Unable to load archive settings.",
                            ),
                            true,
                        )
                        onDone()
                    },
                )
            }
        }
    }

    private fun saveArchiveChatListSettings(
        updated: TdApi.ArchiveChatListSettings,
        successMessage: String,
        onUpdated: (TdApi.ArchiveChatListSettings) -> Unit,
        onDone: () -> Unit,
    ) {
        api().setArchiveChatListSettings(updated) { result ->
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                result.fold(
                    onSuccess = {
                        notify(successMessage, false)
                        onUpdated(updated)
                    },
                    onFailure = { error ->
                        notify(
                            com.teleflip.app.model.UserErrorFormatter.formatCallbackError(
                                error,
                                "Unable to update archive settings.",
                            ),
                            true,
                        )
                    },
                )
                onDone()
            }
        }
    }

    internal fun openCategory(category: PrivacyCategory) {
        api().privacy(category.setting) { result ->
            display(result) { rules ->
                showCategoryDetail(category, PrivacyRulePolicy.parse(rules))
            }
        }
    }

    internal fun showCategoryDetail(
        category: PrivacyCategory,
        config: PrivacyRuleConfig,
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        val options = buildCategoryDetailOptions(category, config)
        OptionsMenuDialog(
            context = activity,
            title = category.name,
            options = options,
            onCancel = { open() },
        ).showSingleInstance("privacy-category:${category.name}")
    }

    internal fun buildCategoryDetailOptions(
        category: PrivacyCategory,
        config: PrivacyRuleConfig,
    ): List<MenuOption> {
        val actions = mutableListOf<Pair<String, () -> Unit>>()
        TelegramFeatures.Audience.entries.forEach { audience ->
            val prefix = if (audience == config.audience) "✓ " else ""
            actions += "$prefix${audienceLabel(audience)}" to {
                val updated = config.copy(audience = audience)
                savePrivacyConfig(category, updated)
            }
        }
        actions += "Always Share: Users (${config.allowUserIds.size})" to {
            openUserExceptionPicker(category, config, isAllow = true)
        }
        actions += "Always Share: Chats (${config.allowChatIds.size})" to {
            openChatExceptionPicker(category, config, isAllow = true)
        }
        actions += "Never Share: Users (${config.restrictUserIds.size})" to {
            openUserExceptionPicker(category, config, isAllow = false)
        }
        actions += "Never Share: Chats (${config.restrictChatIds.size})" to {
            openChatExceptionPicker(category, config, isAllow = false)
        }
        return actions.mapIndexed { index, (title, action) -> MenuOption(index + 1, title, action) }
    }

    fun openAccountTtl(
        cachedDays: Int? = null,
        onUpdated: (Int) -> Unit = {},
        onCancel: (() -> Unit)? = null,
    ) {
        api().accountTtl { result ->
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                result.fold(
                    onSuccess = { ttl -> showAccountTtlPicker(ttl.days, onUpdated, onCancel) },
                    onFailure = { error ->
                        if (cachedDays != null) {
                            showAccountTtlPicker(cachedDays, onUpdated, onCancel)
                        } else {
                            notify(
                                com.teleflip.app.model.UserErrorFormatter.formatCallbackError(
                                    error,
                                    "Unable to load account auto-delete timer.",
                                ),
                                true,
                            )
                            onCancel?.invoke()
                        }
                    },
                )
            }
        }
    }

    private fun showAccountTtlPicker(
        currentDays: Int,
        onUpdated: (Int) -> Unit,
        onCancel: (() -> Unit)?,
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        val options =
            PrivacyRulePolicy.ACCOUNT_TTL_PRESETS.mapIndexed { index, preset ->
                val prefix = if (preset.days == currentDays) "✓ " else ""
                MenuOption(index + 1, UiText.resource(R.string.menu_privacy_menus_option, prefix, preset.label)) {
                    if (PrivacyRulePolicy.isShorteningTtl(currentDays, preset.days)) {
                        confirm(
                            "Shorten auto-delete timer?",
                            "Your account will be deleted after ${preset.label} of inactivity.",
                        ) {
                            saveAccountTtl(preset.days, onUpdated)
                        }
                    } else {
                        saveAccountTtl(preset.days, onUpdated)
                    }
                }
            }
        OptionsMenuDialog(
            context = activity,
            title = "Account auto-delete (${PrivacyRulePolicy.formatTtl(currentDays)})",
            options = options,
            onCancel = onCancel,
        ).showSingleInstance("privacy-account-ttl")
    }

    private fun saveAccountTtl(
        days: Int,
        onUpdated: (Int) -> Unit,
    ) {
        api().setAccountTtl(days) { result ->
            display(result) {
                notify("Account auto-delete set to ${PrivacyRulePolicy.formatTtl(days)}", false)
                onUpdated(days)
            }
        }
    }

    fun openDefaultAutoDeleteTimer(
        cachedSeconds: Int? = null,
        onUpdated: (Int) -> Unit = {},
        onCancel: (() -> Unit)? = null,
    ) {
        api().defaultMessageAutoDeleteTime { result ->
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                result.fold(
                    onSuccess = { timer -> showDefaultAutoDeletePicker(timer.time, onUpdated, onCancel) },
                    onFailure = { error ->
                        if (cachedSeconds != null) {
                            showDefaultAutoDeletePicker(cachedSeconds, onUpdated, onCancel)
                        } else {
                            notify(
                                com.teleflip.app.model.UserErrorFormatter.formatCallbackError(
                                    error,
                                    "Unable to load auto-delete timer.",
                                ),
                                true,
                            )
                            onCancel?.invoke()
                        }
                    },
                )
            }
        }
    }

    private fun showDefaultAutoDeletePicker(
        currentSeconds: Int,
        onUpdated: (Int) -> Unit,
        onCancel: (() -> Unit)?,
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        val presets = PrivacyRulePolicy.DEFAULT_AUTO_DELETE_PRESETS
        val options =
            presets.mapIndexed { index, preset ->
                val prefix = if (preset.seconds == currentSeconds) "✓ " else ""
                MenuOption(index + 1, UiText.resource(R.string.menu_privacy_menus_option, prefix, preset.label)) {
                    saveDefaultAutoDeleteTimer(preset.seconds, onUpdated)
                }
            }
        OptionsMenuDialog(
            context = activity,
            title = "Auto-Delete Messages (${PrivacyRulePolicy.formatDefaultAutoDelete(currentSeconds)})",
            options = options,
            onCancel = onCancel,
        ).apply {
            secondaryHint = "Applies to all new private chats and groups you create."
            initialFocusIndex = presets.indexOfFirst { it.seconds == currentSeconds }.takeIf { it >= 0 } ?: 0
        }.showSingleInstance("privacy-default-auto-delete")
    }

    private fun saveDefaultAutoDeleteTimer(
        seconds: Int,
        onUpdated: (Int) -> Unit,
    ) {
        api().setDefaultMessageAutoDeleteTime(seconds) { result ->
            display(result) {
                val label = PrivacyRulePolicy.formatDefaultAutoDelete(seconds)
                notify(
                    if (seconds == 0) "Auto-delete messages turned off" else "Auto-delete messages set to $label",
                    false,
                )
                onUpdated(seconds)
            }
        }
    }

    private fun savePrivacyConfig(
        category: PrivacyCategory,
        config: PrivacyRuleConfig,
    ) {
        api().setPrivacyRules(category.setting, config) { result ->
            display(result) {
                notify("Privacy updated", false)
                showCategoryDetail(category, config)
            }
        }
    }

    private fun openUserExceptionPicker(
        category: PrivacyCategory,
        config: PrivacyRuleConfig,
        isAllow: Boolean,
    ) {
        val existingIds = if (isAllow) config.allowUserIds else config.restrictUserIds
        manager.loadContacts { contacts ->
            val knownById = contacts.associate { it.userId to formatContactName(it) }
            val missingIds = existingIds.filterNot { it in knownById }
            resolveMissingUsers(missingIds) { resolved ->
                val candidates = buildCandidates(knownById, resolved, existingIds)
                activity.runOnUiThread {
                    if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                    if (candidates.isEmpty()) {
                        notify("No contacts available", false)
                        showCategoryDetail(category, config)
                    } else {
                        val header = if (isAllow) "Always Share: Users" else "Never Share: Users"
                        showExceptionPicker(header, candidates, existingIds, category, config) { selected ->
                            savePrivacyConfig(
                                category,
                                PrivacyRulePolicy.withUserExceptions(config, isAllow, selected),
                            )
                        }
                    }
                }
            }
        }
    }

    private fun openChatExceptionPicker(
        category: PrivacyCategory,
        config: PrivacyRuleConfig,
        isAllow: Boolean,
    ) {
        val existingIds = if (isAllow) config.allowChatIds else config.restrictChatIds
        val groupChats = manager.chats.value.filter { it.chatType == ChatType.GROUP && !it.isSecretChat }
        val knownById = groupChats.associate { it.id to it.title.ifBlank { "Chat #${it.id}" } }
        val missingIds = existingIds.filterNot { it in knownById }
        resolveMissingChats(missingIds) { resolved ->
            val candidates = buildCandidates(knownById, resolved, existingIds)
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                if (candidates.isEmpty()) {
                    notify("No group chats available", false)
                    showCategoryDetail(category, config)
                } else {
                    val header = if (isAllow) "Always Share: Chats" else "Never Share: Chats"
                    showExceptionPicker(header, candidates, existingIds, category, config) { selected ->
                        savePrivacyConfig(
                            category,
                            PrivacyRulePolicy.withChatExceptions(config, isAllow, selected),
                        )
                    }
                }
            }
        }
    }

    private fun resolveMissingUsers(
        missingIds: List<Long>,
        onComplete: (Map<Long, String>) -> Unit,
    ) {
        if (missingIds.isEmpty()) {
            onComplete(emptyMap())
            return
        }
        @Suppress("USELESS_ELVIS")
        val userCache = manager.userCache ?: BoundedCache(TelegramManager.USER_CACHE_LIMIT)
        activity.lifecycleScope.launch {
            val hydrated =
                UserHydration.hydrateUsers(
                    userIds = missingIds,
                    userCache = userCache,
                    maxConcurrency = maxConcurrentFetches,
                ) { userId ->
                    fetchPrivacyUser(userId)
                }
            val byId = hydrated.associateBy { it.id }
            val resolved =
                missingIds.associateWith { userId ->
                    byId[userId]?.let { user -> formatTdUserName(user, userId) }
                        ?: "User #$userId"
                }
            onComplete(resolved)
        }
    }

    private fun resolveMissingChats(
        missingIds: List<Long>,
        onComplete: (Map<Long, String>) -> Unit,
    ) {
        if (missingIds.isEmpty()) {
            onComplete(emptyMap())
            return
        }
        val cachedTitle = ChatHydration.cachedChatTitleLookup(manager)
        activity.lifecycleScope.launch {
            val fetchedTitles =
                ChatHydration.hydrateChatTitles(
                    chatIds = missingIds,
                    cachedTitle = cachedTitle,
                    maxConcurrency = maxConcurrentFetches,
                ) { chatId ->
                    ChatHydration.fetchChat(api(), chatId)
                }
            val resolved =
                missingIds.associateWith { chatId ->
                    fetchedTitles[chatId] ?: "Chat #$chatId"
                }
            onComplete(resolved)
        }
    }

    private suspend fun fetchPrivacyUser(userId: Long): TdApi.User? =
        suspendCancellableCoroutine { continuation ->
            try {
                api().privacyUser(userId) { result ->
                    if (continuation.isActive) {
                        continuation.resume(result.getOrNull())
                    }
                }
            } catch (_: Exception) {
                if (continuation.isActive) {
                    continuation.resume(null)
                }
            }
        }

    private fun showExceptionPicker(
        title: String,
        candidates: List<ExceptionCandidate>,
        initialSelected: Set<Long>,
        category: PrivacyCategory,
        config: PrivacyRuleConfig,
        onSave: (Set<Long>) -> Unit,
    ) {
        val selected = LinkedHashSet(initialSelected)

        fun renderPage(page: Int) {
            if (activity.isFinishing || activity.isDestroyed) return
            lateinit var dialog: OptionsMenuDialog
            val options = mutableListOf<MenuOption>()
            options +=
                MenuOption(1, UiText.resource(R.string.menu_privacy_menus_save, selected.size)) {
                    onSave(LinkedHashSet(selected))
                }
            candidates.forEach { candidate ->
                val mark = if (candidate.id in selected) "✓" else "○"
                options +=
                    MenuOption(options.size + 1, UiText.resource(R.string.menu_privacy_menus_option_2, mark, candidate.label)) {
                        if (!selected.add(candidate.id)) selected.remove(candidate.id)
                        renderPage(dialog.currentPage)
                    }
            }
            dialog =
                OptionsMenuDialog(
                    context = activity,
                    title = "$title • ${selected.size} selected",
                    options = options,
                    initialPage = page,
                    onCancel = { showCategoryDetail(category, config) },
                )
            dialog.showSingleInstance("privacy-exception-picker:$title")
        }

        renderPage(0)
    }

    private fun <T> display(
        result: Result<T>,
        action: (T) -> Unit,
    ) {
        activity.runOnUiThread {
            if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
            result.fold(
                onSuccess = action,
                onFailure = {
                    notify(
                        com.teleflip.app.model.UserErrorFormatter.formatCallbackError(it, "Could not complete privacy action."),
                        true,
                    )
                },
            )
        }
    }

    companion object {
        internal val PRIVACY_CATEGORIES: List<PrivacyCategory> =
            listOf(
                PrivacyCategory("Last seen / online", TdApi.UserPrivacySettingShowStatus()),
                PrivacyCategory("Phone number", TdApi.UserPrivacySettingShowPhoneNumber()),
                PrivacyCategory("Phone number discovery", TdApi.UserPrivacySettingAllowFindingByPhoneNumber()),
                PrivacyCategory("Profile photo", TdApi.UserPrivacySettingShowProfilePhoto()),
                PrivacyCategory("Bio", TdApi.UserPrivacySettingShowBio()),
                PrivacyCategory("Birthdate", TdApi.UserPrivacySettingShowBirthdate()),
                PrivacyCategory("Who can call", TdApi.UserPrivacySettingAllowCalls()),
                PrivacyCategory("Peer-to-peer calls", TdApi.UserPrivacySettingAllowPeerToPeerCalls()),
                PrivacyCategory("Group invitations", TdApi.UserPrivacySettingAllowChatInvites()),
                PrivacyCategory("Forwarded-message link", TdApi.UserPrivacySettingShowLinkInForwardedMessages()),
                PrivacyCategory(
                    "Voice and video messages",
                    TdApi.UserPrivacySettingAllowPrivateVoiceAndVideoNoteMessages(),
                ),
            )

        internal fun audienceLabel(audience: TelegramFeatures.Audience): String =
            when (audience) {
                TelegramFeatures.Audience.EVERYONE -> "Everyone"
                TelegramFeatures.Audience.CONTACTS -> "Contacts"
                TelegramFeatures.Audience.NOBODY -> "Nobody"
            }
    }
}

private data class ExceptionCandidate(
    val id: Long,
    val label: String,
)

private fun buildCandidates(
    knownById: Map<Long, String>,
    resolvedMissing: Map<Long, String>,
    existingIds: Set<Long>,
): List<ExceptionCandidate> {
    val combined = LinkedHashMap<Long, String>()
    existingIds.forEach { id ->
        val label = knownById[id] ?: resolvedMissing[id] ?: "#$id"
        combined[id] = label
    }
    knownById.entries
        .sortedBy { it.value.lowercase() }
        .forEach { (id, label) -> combined.putIfAbsent(id, label) }
    return combined.map { (id, label) -> ExceptionCandidate(id, label) }
}

private fun formatContactName(contact: ContactModel): String {
    val fullName = "${contact.firstName} ${contact.lastName}".trim()
    return when {
        fullName.isNotEmpty() -> fullName
        contact.username.isNotBlank() -> "@${contact.username}"
        else -> "User #${contact.userId}"
    }
}

private fun formatTdUserName(
    user: TdApi.User,
    fallbackId: Long,
): String {
    val fullName = "${user.firstName.orEmpty()} ${user.lastName.orEmpty()}".trim()
    val username = user.usernames?.activeUsernames?.firstOrNull().orEmpty()
    return when {
        fullName.isNotEmpty() -> fullName
        username.isNotBlank() -> "@$username"
        else -> "User #$fallbackId"
    }
}
