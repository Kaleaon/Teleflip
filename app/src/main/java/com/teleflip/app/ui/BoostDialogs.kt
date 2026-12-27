// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.teleflip.app.R
import com.teleflip.app.model.ChatBoostPolicy
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.GiveawayBoostPolicy
import com.teleflip.app.model.GiveawayLaunchPolicy
import com.teleflip.app.model.UiText
import com.teleflip.app.telegram.ChatHydration
import com.teleflip.app.telegram.TelegramFeatures
import com.teleflip.app.telegram.TelegramManager
import com.teleflip.app.telegram.boostChat
import com.teleflip.app.telegram.getChatBoostLinkInfo
import com.teleflip.app.telegram.getChatBoostSlots
import com.teleflip.app.telegram.getChatBoostStatus
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi
import java.util.concurrent.ConcurrentHashMap

/**
 * Interactive D-pad dialogs for channel/supergroup boosts, boost slot
 * management, boost link copying, prepaid giveaway launches, and boost
 * link deep-link resolution.
 *
 * All boost status, slot arrays, and chat titles are fetched on demand
 * and discarded when the dialog closes to respect the 48 MiB heap budget.
 */
class BoostDialogs(
    private val activity: AppCompatActivity,
    private val manager: TelegramManager,
    private val api: () -> TelegramFeatures,
    private val menu: (String, List<MenuOption>) -> Unit,
    private val confirm: (String, String, () -> Unit) -> Unit,
    private val copy: (String) -> Unit,
    private val notify: (String, Boolean) -> Unit,
    private val openChat: (ChatModel) -> Unit,
    private val nowSeconds: () -> Long = { System.currentTimeMillis() / 1000L },
) {
    internal var maxConcurrentChatFetches: Int = ChatHydration.DEFAULT_MAX_CONCURRENCY

    /** Load boost status on demand and open the interactive boost dialog for [chat]. */
    fun openForChat(chat: ChatModel) {
        api().getChatBoostStatus(chat.id) { result ->
            onUi {
                result.fold(
                    onSuccess = { status -> showBoostStatusMenu(chat, status) },
                    onFailure = { error -> notify(ChatBoostPolicy.formatError(error.message), true) },
                )
            }
        }
    }

    /**
     * Dispatch a Telegram URL if it targets a boost link route.
     * Returns true when handled (valid boost link or malformed boost route).
     */
    fun tryOpenLink(url: String): Boolean {
        val parsed = ChatBoostPolicy.parseBoostLink(url)
        if (parsed != null) {
            openByLink(parsed)
            return true
        }
        if (ChatBoostPolicy.isBoostRoute(url)) {
            showError(ChatBoostPolicy.formatError("BOOST_LINK_INVALID"))
            return true
        }
        return false
    }

    /** Resolve a boost link via `TdApi.GetChatBoostLinkInfo` and open its boost dialog. */
    fun openByLink(url: String) {
        val parsed = ChatBoostPolicy.parseBoostLink(url)
        if (parsed == null) {
            showError(ChatBoostPolicy.formatError("BOOST_LINK_INVALID"))
            return
        }
        api().getChatBoostLinkInfo(parsed) { result ->
            onUi {
                result.fold(
                    onSuccess = { info ->
                        if (info.chatId == 0L) {
                            showError(ChatBoostPolicy.formatError("CHAT_INVALID"))
                        } else {
                            resolveChatAndOpen(info.chatId)
                        }
                    },
                    onFailure = { error -> showError(ChatBoostPolicy.formatError(error.message)) },
                )
            }
        }
    }

    /** Display a plain-text boost error dialog. */
    fun showError(message: String) {
        onUi {
            menu("Chat Boosts\n$message", listOf(MenuOption(1, UiText.resource(R.string.menu_boost_dialogs_close)) {}))
        }
    }

    private fun resolveChatAndOpen(chatId: Long) {
        val cached = manager.chats.value.firstOrNull { it.id == chatId }
        if (cached != null) {
            openForChat(cached)
            return
        }
        api().chat(chatId) { result ->
            onUi {
                result.fold(
                    onSuccess = { tdChat -> openForChat(manager.featureChat(tdChat)) },
                    onFailure = { error -> showError(ChatBoostPolicy.formatError(error.message)) },
                )
            }
        }
    }

    private fun showBoostStatusMenu(
        chat: ChatModel,
        status: TdApi.ChatBoostStatus,
    ) {
        val prepaid = mapPrepaidGiveaways(status)
        val lines = buildStatusLines(status, prepaid)
        val options = mutableListOf<MenuOption>()
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_boost_dialogs_boost_this_chat)) {
                openSlotPicker(chat)
            },
        )
        val boostUrl = status.boostUrl.orEmpty().trim()
        if (boostUrl.isNotEmpty()) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_boost_dialogs_copy_boost_link)) {
                    copy(boostUrl)
                },
            )
        }
        lines.forEach { line ->
            options.add(MenuOption(options.size + 1, line) {})
        }
        prepaid.filter { it.id != 0L }.forEach { giveaway ->
            options.add(
                MenuOption(options.size + 1, GiveawayLaunchPolicy.launchLabel(giveaway)) {
                    showGiveawayLaunchMenu(chat, giveaway)
                },
            )
        }
        menu("🚀 Boosts & Giveaways: ${chat.title}", options)
    }

    private fun openSlotPicker(chat: ChatModel) {
        api().getChatBoostSlots { result ->
            onUi {
                result.fold(
                    onSuccess = { slotsObj ->
                        val slots =
                            slotsObj.slots.orEmpty().filterNotNull().map {
                                ChatBoostPolicy.BoostSlot(
                                    slotId = it.slotId,
                                    currentlyBoostedChatId = it.currentlyBoostedChatId,
                                    startDate = it.startDate,
                                    expirationDate = it.expirationDate,
                                    cooldownUntilDate = it.cooldownUntilDate,
                                )
                            }
                        if (slots.isEmpty()) {
                            showNoSlotsMenu(chat)
                        } else {
                            resolveSlotChatTitlesAndShow(chat, slots)
                        }
                    },
                    onFailure = { error -> showUnavailableMenu(ChatBoostPolicy.formatError(error.message)) },
                )
            }
        }
    }

    private fun showNoSlotsMenu(chat: ChatModel) {
        menu(
            "Boost ${chat.title}\nYou have no boost slots. Telegram Premium is required to boost channels.",
            listOf(
                MenuOption(1, UiText.resource(R.string.menu_boost_dialogs_open, TelegramManager.PREMIUM_BOT_USERNAME)) { openPremiumBot() },
                MenuOption(2, UiText.resource(R.string.menu_boost_dialogs_close)) {},
            ),
        )
    }

    private fun showUnavailableMenu(message: String) {
        menu(
            "Chat Boosts\n$message",
            listOf(
                MenuOption(1, UiText.resource(R.string.menu_boost_dialogs_open, TelegramManager.PREMIUM_BOT_USERNAME)) { openPremiumBot() },
                MenuOption(2, UiText.resource(R.string.menu_boost_dialogs_close)) {},
            ),
        )
    }

    private fun resolveSlotChatTitlesAndShow(
        targetChat: ChatModel,
        slots: List<ChatBoostPolicy.BoostSlot>,
    ) {
        val titles = ConcurrentHashMap<Long, String>()
        val missingIds = LinkedHashSet<Long>()
        val cachedTitle = ChatHydration.cachedChatTitleLookup(manager)
        slots.forEach { slot ->
            val id = slot.currentlyBoostedChatId
            if (id != 0L && id != targetChat.id) {
                val title = cachedTitle(id)
                if (title != null) {
                    titles[id] = title
                } else {
                    missingIds.add(id)
                }
            }
        }
        if (missingIds.isEmpty()) {
            showSlotPickerMenu(targetChat, slots, titles)
            return
        }
        activity.lifecycleScope.launch {
            val hydrated =
                ChatHydration.hydrateChatTitles(
                    chatIds = missingIds,
                    cachedTitle = cachedTitle,
                    maxConcurrency = maxConcurrentChatFetches,
                ) { missingId ->
                    ChatHydration.fetchChat(api(), missingId)
                }
            titles.putAll(hydrated)
            onUi { showSlotPickerMenu(targetChat, slots, titles) }
        }
    }

    private fun showSlotPickerMenu(
        targetChat: ChatModel,
        slots: List<ChatBoostPolicy.BoostSlot>,
        chatTitles: Map<Long, String>,
    ) {
        val now = nowSeconds()
        val classified =
            slots
                .map { slot -> slot to ChatBoostPolicy.classifySlot(slot, targetChat.id, now) }
                .sortedBy { (_, state) -> slotSortOrder(state) }
        val hasActionable =
            classified.any { (_, state) ->
                state == ChatBoostPolicy.SlotState.FREE || state == ChatBoostPolicy.SlotState.REASSIGNABLE
            }
        val options = mutableListOf<MenuOption>()
        classified.forEach { (slot, state) ->
            val prevTitle = chatTitles[slot.currentlyBoostedChatId].orEmpty()
            val label = ChatBoostPolicy.slotLabel(slot, state, prevTitle)
            options.add(
                MenuOption(options.size + 1, label) {
                    handleSlotSelection(targetChat, slot, state, prevTitle)
                },
            )
        }
        if (!hasActionable) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_boost_dialogs_open, TelegramManager.PREMIUM_BOT_USERNAME)) {
                    openPremiumBot()
                },
            )
        }
        options.add(MenuOption(options.size + 1, UiText.resource(R.string.menu_boost_dialogs_close)) {})
        val title =
            if (hasActionable) {
                "🚀 Choose boost slot: ${targetChat.title}"
            } else {
                "🚀 Boost ${targetChat.title}\nNo boost slots are currently available."
            }
        menu(title, options)
    }

    private fun handleSlotSelection(
        targetChat: ChatModel,
        slot: ChatBoostPolicy.BoostSlot,
        state: ChatBoostPolicy.SlotState,
        previousChatTitle: String,
    ) {
        when (state) {
            ChatBoostPolicy.SlotState.FREE,
            ChatBoostPolicy.SlotState.REASSIGNABLE,
            -> {
                val confirmTitle =
                    if (state == ChatBoostPolicy.SlotState.REASSIGNABLE) {
                        "Reassign boost slot?"
                    } else {
                        "Boost ${targetChat.title}?"
                    }
                val description = ChatBoostPolicy.confirmBoostText(targetChat.title, slot, state, previousChatTitle)
                confirm(confirmTitle, description) {
                    applyBoostSlot(targetChat, slot.slotId)
                }
            }
            ChatBoostPolicy.SlotState.LOCKED -> {
                notify("Slot #${slot.slotId} is locked until ${ChatBoostPolicy.formatUnlockDate(slot.cooldownUntilDate)}", true)
            }
            ChatBoostPolicy.SlotState.APPLIED_HERE -> {
                notify("Slot #${slot.slotId} is already boosting ${targetChat.title}", false)
            }
        }
    }

    private fun applyBoostSlot(
        targetChat: ChatModel,
        slotId: Int,
    ) {
        api().boostChat(targetChat.id, intArrayOf(slotId)) { result ->
            onUi {
                result.fold(
                    onSuccess = {
                        notify("Boosted ${targetChat.title}!", false)
                        openForChat(targetChat)
                    },
                    onFailure = { error -> notify(ChatBoostPolicy.formatError(error.message), true) },
                )
            }
        }
    }

    private fun showGiveawayLaunchMenu(
        chat: ChatModel,
        prepaid: GiveawayBoostPolicy.Prepaid,
    ) {
        val options =
            GiveawayLaunchPolicy.durationDays.mapIndexed { idx, days ->
                MenuOption(idx + 1, GiveawayLaunchPolicy.durationLabel(days)) {
                    showGiveawayLaunchConfirm(chat, prepaid, days)
                }
            }
        menu(GiveawayLaunchPolicy.launchLabel(prepaid), options)
    }

    private fun showGiveawayLaunchConfirm(
        chat: ChatModel,
        prepaid: GiveawayBoostPolicy.Prepaid,
        days: Int,
    ) {
        val options =
            listOf(
                MenuOption(1, GiveawayLaunchPolicy.confirmLabel(prepaid, days)) {},
                MenuOption(2, UiText.resource(R.string.menu_boost_dialogs_launch_giveaway)) {
                    val date = GiveawayLaunchPolicy.selectionDate(nowSeconds(), days)
                    manager.launchPrepaidGiveaway(chat.id, prepaid, date) { ok, error ->
                        onUi {
                            if (ok) {
                                notify("Giveaway launched in ${chat.title}", false)
                                openForChat(chat)
                            } else {
                                notify(error ?: "Could not launch giveaway", true)
                            }
                        }
                    }
                },
                MenuOption(3, UiText.resource(R.string.menu_boost_dialogs_cancel)) {},
            )
        menu("🎁 Launch giveaway?", options)
    }

    private fun openPremiumBot() {
        notify("Opening @${TelegramManager.PREMIUM_BOT_USERNAME}…", false)
        manager.openPremiumBotChat { botChat, error ->
            onUi {
                if (botChat != null) {
                    openChat(botChat)
                } else {
                    notify(error ?: "Could not open @${TelegramManager.PREMIUM_BOT_USERNAME}", true)
                }
            }
        }
    }

    private fun onUi(block: () -> Unit) {
        activity.runOnUiThread {
            if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
            block()
        }
    }
}

private fun slotSortOrder(state: ChatBoostPolicy.SlotState): Int =
    when (state) {
        ChatBoostPolicy.SlotState.FREE -> 0
        ChatBoostPolicy.SlotState.REASSIGNABLE -> 1
        ChatBoostPolicy.SlotState.LOCKED -> 2
        ChatBoostPolicy.SlotState.APPLIED_HERE -> 3
    }

private fun mapPrepaidGiveaways(status: TdApi.ChatBoostStatus): List<GiveawayBoostPolicy.Prepaid> =
    status.prepaidGiveaways.orEmpty().filterNotNull().map {
        GiveawayBoostPolicy.Prepaid(
            id = it.id,
            winnerCount = it.winnerCount,
            monthCount = (it.prize as? TdApi.GiveawayPrizePremium)?.monthCount ?: 0,
            starCount = (it.prize as? TdApi.GiveawayPrizeStars)?.starCount ?: 0,
            boostCount = it.boostCount,
        )
    }

private fun buildStatusLines(
    status: TdApi.ChatBoostStatus,
    prepaid: List<GiveawayBoostPolicy.Prepaid>,
): List<String> =
    GiveawayBoostPolicy.boostStatusLines(
        GiveawayBoostPolicy.BoostStatus(
            level = status.level,
            boostCount = status.boostCount,
            currentLevelBoostCount = status.currentLevelBoostCount,
            nextLevelBoostCount = status.nextLevelBoostCount,
            giftCodeBoostCount = status.giftCodeBoostCount,
            appliedSlotCount = status.appliedSlotIds?.size ?: 0,
            premiumMemberCount = status.premiumMemberCount,
            premiumMemberPercentage = status.premiumMemberPercentage,
            boostUrl = status.boostUrl.orEmpty(),
            prepaidGiveaways = prepaid,
        ),
    )
