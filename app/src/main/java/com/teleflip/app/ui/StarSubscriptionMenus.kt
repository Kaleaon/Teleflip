// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.StarSubscriptionPolicy
import com.teleflip.app.model.UiText
import com.teleflip.app.telegram.ChatHydration
import com.teleflip.app.telegram.TelegramFeatures
import com.teleflip.app.telegram.TelegramManager
import com.teleflip.app.telegram.editStarSubscription
import com.teleflip.app.telegram.reuseStarSubscription
import com.teleflip.app.telegram.starSubscriptions
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi
import java.util.concurrent.ConcurrentHashMap

/**
 * Keypad-first dialogs for paid channel invite links and Settings Star
 * subscription management. Kept in its own holder so TelegramFeatureMenus
 * stays under detekt's LargeClass / TooManyFunctions limits.
 */
class StarSubscriptionMenus(
    private val activity: AppCompatActivity,
    private val manager: TelegramManager,
    private val api: () -> TelegramFeatures,
    private val confirm: (String, String, () -> Unit) -> Unit,
    private val notify: (String, Boolean) -> Unit,
    private val openChat: (ChatModel) -> Unit,
    private val starsTopUpRecovery: StarsTopUpRecoveryCoordinator? = null,
    private val maxConcurrentChatFetches: Int = ChatHydration.DEFAULT_MAX_CONCURRENCY,
) {
    fun handleInvite(
        link: String,
        info: TdApi.ChatInviteLinkInfo,
    ) {
        if (info.chatId != 0L) {
            openChatById(info.chatId)
            return
        }
        val subInfo = info.subscriptionInfo ?: return
        if (subInfo.canReuse) {
            promptFreeRejoin(link, info)
            return
        }
        quoteAndPromptCheckout(link, info)
    }

    private fun promptFreeRejoin(
        link: String,
        info: TdApi.ChatInviteLinkInfo,
    ) {
        val body =
            StarSubscriptionPolicy.invitePreviewBody(
                memberCount = info.memberCount,
                description = info.description,
                priceLine = "Active subscription • Rejoin for free",
            )
        showMenu(
            title = "Rejoin ${info.title}?\n$body",
            options =
                listOf(
                    MenuOption(1, UiText.resource(R.string.menu_star_subscription_menus_cancel)) {},
                    MenuOption(2, UiText.resource(R.string.menu_star_subscription_menus_rejoin_for_free)) {
                        api().joinInvite(link) { joined ->
                            display(joined) { openChat(manager.featureChat(it)) }
                        }
                    },
                ),
        )
    }

    private fun quoteAndPromptCheckout(
        link: String,
        info: TdApi.ChatInviteLinkInfo,
    ) {
        manager.quoteSubscriptionInvite(link) { quote, error ->
            runOnActiveUi {
                if (quote == null) {
                    notify(error ?: "Unable to load subscription price", true)
                    return@runOnActiveUi
                }
                val priceText = StarSubscriptionPolicy.formatPricing(quote.stars, quote.periodSeconds)
                val body =
                    StarSubscriptionPolicy.invitePreviewBody(
                        memberCount = info.memberCount,
                        description = info.description,
                        priceLine = priceText,
                    )
                showMenu(
                    title = "Subscribe to ${info.title}?\n$body",
                    options =
                        listOf(
                            MenuOption(1, UiText.resource(R.string.menu_star_subscription_menus_cancel)) {},
                            MenuOption(2, UiText.resource(R.string.menu_star_subscription_menus_pay, priceText)) {
                                submitSubscriptionPurchase(link, info, quote, priceText, isRecoveryRetry = false)
                            },
                        ),
                )
            }
        }
    }

    private fun submitSubscriptionPurchase(
        link: String,
        info: TdApi.ChatInviteLinkInfo,
        quote: TelegramManager.SubscriptionInviteQuote,
        priceText: String,
        isRecoveryRetry: Boolean,
    ) {
        manager.purchaseSubscriptionInviteWithResult(quote) { result ->
            runOnActiveUi {
                when (result) {
                    is TelegramManager.StarsPurchaseResult.Success -> {
                        starsTopUpRecovery?.clearPendingRecovery()
                        notify("Subscription active", false)
                        openJoinedInviteChannel(link)
                    }
                    is TelegramManager.StarsPurchaseResult.Failure -> {
                        handleSubscriptionFailure(link, info, quote, priceText, isRecoveryRetry, result)
                    }
                }
            }
        }
    }

    private fun handleSubscriptionFailure(
        link: String,
        info: TdApi.ChatInviteLinkInfo,
        quote: TelegramManager.SubscriptionInviteQuote,
        priceText: String,
        isRecoveryRetry: Boolean,
        failure: TelegramManager.StarsPurchaseResult.Failure,
    ) {
        when (failure.kind) {
            TelegramManager.StarsPaymentErrorKind.INSUFFICIENT_STARS -> {
                if (starsTopUpRecovery != null) {
                    val channelTitle = info.title.orEmpty().trim().ifBlank { "this channel" }
                    starsTopUpRecovery.promptInsufficientStars(
                        StarsTopUpRecoveryCoordinator.RecoveryTarget.StarSubscription(
                            quote = quote,
                            inviteLink = link,
                            channelTitle = channelTitle,
                            priceText = priceText,
                            onRetry = { retryQuote ->
                                submitSubscriptionPurchase(link, info, retryQuote, priceText, isRecoveryRetry = true)
                            },
                        ),
                    )
                } else {
                    notify(failure.message, true)
                }
            }
            TelegramManager.StarsPaymentErrorKind.QUOTE_EXPIRED -> {
                starsTopUpRecovery?.clearPendingRecovery()
                if (isRecoveryRetry) {
                    quoteAndPromptCheckout(link, info)
                } else {
                    notify(failure.message, true)
                }
            }
            else -> {
                starsTopUpRecovery?.clearPendingRecovery()
                notify(failure.message, true)
            }
        }
    }

    private fun openJoinedInviteChannel(link: String) {
        api().checkInvite(link) { checked ->
            checked.fold(
                onSuccess = { info ->
                    if (info.chatId != 0L) {
                        openChatById(info.chatId)
                    } else {
                        fallbackJoinOpenedChannel(link)
                    }
                },
                onFailure = { fallbackJoinOpenedChannel(link) },
            )
        }
    }

    private fun fallbackJoinOpenedChannel(link: String) {
        api().joinInvite(link) { joined ->
            runOnActiveUi {
                joined.fold(
                    onSuccess = { openChat(manager.featureChat(it)) },
                    onFailure = { notify("Subscription active. Open the channel from your chat list.", false) },
                )
            }
        }
    }

    fun openSubscriptions() {
        loadSubscriptionsPage(accumulated = emptyList(), offset = "", initialPage = 0)
    }

    private fun loadSubscriptionsPage(
        accumulated: List<TdApi.StarSubscription>,
        offset: String,
        initialPage: Int,
    ) {
        api().starSubscriptions(onlyExpiring = false, offset = offset) { result ->
            display(result) { page ->
                val combined = accumulated + page.subscriptions.orEmpty().filterNotNull()
                if (combined.isEmpty()) {
                    notify("No Star subscriptions", false)
                    return@display
                }
                resolveTitles(combined) { titles ->
                    showSubscriptionsMenu(
                        subscriptions = combined,
                        titles = titles,
                        starAmount = page.starAmount,
                        nextOffset = page.nextOffset.orEmpty(),
                        initialPage = initialPage,
                    )
                }
            }
        }
    }

    private fun resolveTitles(
        subscriptions: List<TdApi.StarSubscription>,
        done: (Map<String, String>) -> Unit,
    ) {
        val cachedTitle = ChatHydration.cachedChatTitleLookup(manager)
        val titles = ConcurrentHashMap<String, String>()
        val missingChatIds = LinkedHashSet<Long>()
        for (sub in subscriptions) {
            val botTitle = (sub.type as? TdApi.StarSubscriptionTypeBot)?.title.orEmpty().trim()
            val cached = cachedTitle(sub.chatId)
            when {
                botTitle.isNotEmpty() -> titles[sub.id] = botTitle
                cached != null -> titles[sub.id] = cached
                sub.chatId != 0L -> missingChatIds.add(sub.chatId)
                else -> titles[sub.id] = fallbackTitle(sub)
            }
        }
        if (missingChatIds.isEmpty()) {
            done(titles)
            return
        }
        activity.lifecycleScope.launch {
            val chatTitles =
                ChatHydration.hydrateChatTitles(
                    chatIds = missingChatIds,
                    cachedTitle = cachedTitle,
                    maxConcurrency = maxConcurrentChatFetches,
                ) { chatId ->
                    ChatHydration.fetchChat(api(), chatId)
                }
            for (sub in subscriptions) {
                if (!titles.containsKey(sub.id)) {
                    titles[sub.id] = chatTitles[sub.chatId] ?: fallbackTitle(sub)
                }
            }
            runOnActiveUi { done(titles) }
        }
    }

    private fun showSubscriptionsMenu(
        subscriptions: List<TdApi.StarSubscription>,
        titles: Map<String, String>,
        starAmount: TdApi.StarAmount?,
        nextOffset: String,
        initialPage: Int,
    ) {
        val options =
            subscriptions.mapIndexed { index, sub ->
                val title = titles[sub.id] ?: fallbackTitle(sub)
                val label = StarSubscriptionPolicy.subscriptionRowLabel(title, sub)
                MenuOption(index + 1, label) { showSubscriptionActions(sub, title) }
            }.toMutableList()
        if (nextOffset.isNotBlank()) {
            val nextPageIndex = subscriptions.size / MENU_PAGE_SIZE
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_star_subscription_menus_load_more_subscriptions)) {
                    loadSubscriptionsPage(subscriptions, nextOffset, nextPageIndex)
                },
            )
        }
        val header =
            if (starAmount != null && starAmount.starCount >= 0) {
                "Star Subscriptions (${starAmount.starCount} ★)"
            } else {
                "Star Subscriptions"
            }
        showMenu(header, options, initialPage)
    }

    private fun showSubscriptionActions(
        sub: TdApi.StarSubscription,
        title: String,
    ) {
        val options = mutableListOf<MenuOption>()
        if (StarSubscriptionPolicy.canRejoinChannel(sub)) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_star_subscription_menus_rejoin_channel_free)) {
                    confirm(
                        "Rejoin $title?",
                        "Your active subscription covers access. Rejoin without charging Stars?",
                    ) {
                        api().reuseStarSubscription(sub.id) { result ->
                            display(result) {
                                notify("Rejoined $title", false)
                                if (sub.chatId != 0L) openChatById(sub.chatId)
                            }
                        }
                    }
                },
            )
        } else if (sub.chatId != 0L) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_star_subscription_menus_open_channel)) {
                    openChatById(sub.chatId)
                },
            )
        }
        val dateText = StarSubscriptionPolicy.formatDate(sub.expirationDate)
        if (StarSubscriptionPolicy.canCancelRenewal(sub)) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_star_subscription_menus_cancel_renewal)) {
                    confirm(
                        "Cancel renewal?",
                        "Stop automatic renewal for $title? Access continues until $dateText.",
                    ) {
                        api().editStarSubscription(sub.id, true) { result ->
                            display(result) {
                                notify("Automatic renewal canceled", false)
                                openSubscriptions()
                            }
                        }
                    }
                },
            )
        }
        if (StarSubscriptionPolicy.canResumeRenewal(sub)) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_star_subscription_menus_resume_renewal)) {
                    confirm(
                        "Resume renewal?",
                        "Resume automatic renewal for $title on $dateText?",
                    ) {
                        api().editStarSubscription(sub.id, false) { result ->
                            display(result) {
                                notify("Automatic renewal resumed", false)
                                openSubscriptions()
                            }
                        }
                    }
                },
            )
        }
        options.add(MenuOption(options.size + 1, UiText.resource(R.string.menu_star_subscription_menus_back_to_subscriptions)) { openSubscriptions() })
        showMenu(StarSubscriptionPolicy.subscriptionDetailHeader(title, sub), options)
    }

    private fun openChatById(chatId: Long) {
        api().chat(chatId) { result ->
            display(result) { chat -> openChat(manager.featureChat(chat)) }
        }
    }

    private fun fallbackTitle(sub: TdApi.StarSubscription): String = if (sub.chatId != 0L) "Channel #${sub.chatId}" else "Subscription"

    private fun <T> display(
        result: Result<T>,
        action: (T) -> Unit,
    ) {
        runOnActiveUi {
            result.fold(
                onSuccess = action,
                onFailure = { notify(it.message ?: "Telegram operation failed", true) },
            )
        }
    }

    private fun showMenu(
        title: String,
        options: List<MenuOption>,
        initialPage: Int = 0,
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        if (options.isEmpty()) {
            notify("No items available", false)
        } else {
            OptionsMenuDialog(activity, title, options, initialPage = initialPage).showSingleInstance("star-menu:$title")
        }
    }

    private fun runOnActiveUi(action: () -> Unit) {
        activity.runOnUiThread {
            if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
            action()
        }
    }

    companion object {
        private const val MENU_PAGE_SIZE = 9
    }
}
