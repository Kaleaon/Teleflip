package com.teleflip.app.telegram

import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.ChatStatisticsPolicy
import com.teleflip.app.model.GiveawayBoostPolicy
import com.teleflip.app.model.GroupInfoEditPolicy
import com.teleflip.app.model.PremiumStarsPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi

/**
 * Chat statistics (parity C6), boost status and prepaid giveaways
 * (C13/D3), and Premium/Stars/gifts rows (C11) extracted verbatim
 * from TelegramManager (CODE-01 slice 73). TelegramManager keeps
 * delegating stubs for every entry point; the coroutine scope,
 * TDLib client lookup, query funnel, and user cache arrive as
 * seams so behaviour is unchanged.
 */
class StatisticsPremiumFlow(
    private val scope: CoroutineScope,
    private val tdClient: () -> Client?,
    private val sendQuery: suspend (TdApi.Function<*>) -> TdApi.Object,
    private val userCache: BoundedCache<Long, TdApi.User>,
) {
    /**
     * C6: group/channel statistics as plain menu rows. The
     * administrator gate is checked first so the refusal is
     * plain instead of a raw TDLib error; Telegram itself
     * decides whether the chat is big enough to have statistics.
     */
    fun loadChatStatistics(
        chatId: Long,
        onResult: (List<String>, String?) -> Unit,
    ) {
        if (tdClient() == null) {
            onResult(emptyList(), TelegramCallbackErrors.notInitialized("StatisticsPremiumFlow"))
            return
        }
        scope.launch {
            try {
                statisticsRefusal(chatId)?.let { error(it) }
                val stats =
                    sendQuery(TdApi.GetChatStatistics(chatId, false))
                        as TdApi.ChatStatistics
                val lines =
                    when (stats) {
                        is TdApi.ChatStatisticsSupergroup ->
                            ChatStatisticsPolicy.supergroupLines(
                                supergroupStatsOf(stats),
                            )
                        is TdApi.ChatStatisticsChannel ->
                            ChatStatisticsPolicy.channelLines(
                                channelStatsOf(stats),
                            )
                        else -> error("No statistics for this chat")
                    }
                withContext(Dispatchers.Main) { onResult(lines, null) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(emptyList(), e.message)
                }
            }
        }
    }

    /**
     * C13/D3: a chat's boost level, boost count and prepaid
     * giveaways as D-pad menu rows, plus the prepaid list
     * itself so the menu can offer launching one. Boosting a
     * chat is a later step.
     */
    fun loadChatBoostStatus(
        chatId: Long,
        onResult: (
            List<String>,
            List<GiveawayBoostPolicy.Prepaid>,
            String?,
        ) -> Unit,
    ) {
        if (tdClient() == null) {
            onResult(emptyList(), emptyList(), TelegramCallbackErrors.notInitialized("StatisticsPremiumFlow"))
            return
        }
        scope.launch {
            try {
                val status =
                    sendQuery(TdApi.GetChatBoostStatus(chatId))
                        as TdApi.ChatBoostStatus
                val prepaid =
                    status.prepaidGiveaways.orEmpty().map {
                        GiveawayBoostPolicy.Prepaid(
                            id = it.id,
                            winnerCount = it.winnerCount,
                            monthCount =
                                (
                                    it.prize as?
                                        TdApi.GiveawayPrizePremium
                                )
                                    ?.monthCount ?: 0,
                            starCount =
                                (
                                    it.prize as?
                                        TdApi.GiveawayPrizeStars
                                )
                                    ?.starCount ?: 0,
                            boostCount = it.boostCount,
                        )
                    }
                val lines =
                    GiveawayBoostPolicy.boostStatusLines(
                        GiveawayBoostPolicy.BoostStatus(
                            level = status.level,
                            boostCount = status.boostCount,
                            currentLevelBoostCount =
                                status.currentLevelBoostCount,
                            nextLevelBoostCount =
                                status.nextLevelBoostCount,
                            giftCodeBoostCount =
                                status.giftCodeBoostCount,
                            appliedSlotCount =
                                status.appliedSlotIds?.size ?: 0,
                            premiumMemberCount =
                                status.premiumMemberCount,
                            premiumMemberPercentage =
                                status.premiumMemberPercentage,
                            boostUrl = status.boostUrl.orEmpty(),
                            prepaidGiveaways = prepaid,
                        ),
                    )
                withContext(Dispatchers.Main) {
                    onResult(lines, prepaid, null)
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(emptyList(), emptyList(), e.message)
                }
            }
        }
    }

    /**
     * D3: launch a prepaid giveaway already paid for and
     * waiting on [chatId]. All members eligible, winners
     * list public — the confirm menu says both before this
     * runs. Buying a new giveaway is not done here.
     */
    fun launchPrepaidGiveaway(
        chatId: Long,
        prepaid: GiveawayBoostPolicy.Prepaid,
        winnersSelectionDate: Int,
        onResult: (Boolean, String?) -> Unit,
    ) {
        if (tdClient() == null) {
            onResult(false, TelegramCallbackErrors.notInitialized("StatisticsPremiumFlow"))
            return
        }
        if (prepaid.id == 0L) {
            onResult(false, "That giveaway cannot be launched")
            return
        }
        scope.launch {
            try {
                sendQuery(
                    TdApi.LaunchPrepaidGiveaway(
                        prepaid.id,
                        TdApi.GiveawayParameters(
                            chatId,
                            longArrayOf(),
                            winnersSelectionDate,
                            false,
                            true,
                            emptyArray(),
                            "",
                        ),
                        prepaid.winnerCount,
                        prepaid.starCount,
                    ),
                )
                withContext(Dispatchers.Main) { onResult(true, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(false, e.message)
                }
            }
        }
    }

    /**
     * C11: Premium status, Stars balance with recent
     * transactions, and received gifts, as D-pad menu rows.
     * Display only — nothing here buys anything. Each section
     * loads on its own so one failing call (say, gifts on an
     * account that has none) never blanks the rest.
     */
    fun loadPremiumStars(onResult: (List<String>, String?) -> Unit) {
        if (tdClient() == null) {
            onResult(emptyList(), TelegramCallbackErrors.notInitialized("StatisticsPremiumFlow"))
            return
        }
        scope.launch {
            try {
                val me = sendQuery(TdApi.GetMe()) as TdApi.User
                val lines = mutableListOf<String>()
                lines.addAll(premiumSection(me))
                lines.addAll(starsSection(me.id))
                lines.addAll(giftsSection(me.id))
                withContext(Dispatchers.Main) { onResult(lines, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(emptyList(), e.message)
                }
            }
        }
    }

    private suspend fun premiumSection(me: TdApi.User): List<String> {
        val state =
            runCatching {
                sendQuery(TdApi.GetPremiumState()) as TdApi.PremiumState
            }.getOrNull()
        val options =
            state?.paymentOptions.orEmpty().map { option ->
                PremiumStarsPolicy.PaymentOption(
                    monthCount = option.paymentOption?.monthCount ?: 0,
                    amount = option.paymentOption?.amount ?: 0,
                    currency = option.paymentOption?.currency.orEmpty(),
                    discountPercentage =
                        option.paymentOption?.discountPercentage ?: 0,
                    isCurrent = option.isCurrent,
                    isUpgrade = option.isUpgrade,
                )
            }
        return PremiumStarsPolicy.premiumLines(
            isPremium = me.isPremium,
            stateText = state?.state?.text.orEmpty(),
            options = options,
        )
    }

    private suspend fun starsSection(myUserId: Long): List<String> {
        val result =
            runCatching {
                sendQuery(
                    TdApi.GetStarTransactions(
                        TdApi.MessageSenderUser(myUserId),
                        "",
                        null,
                        "",
                        20,
                    ),
                ) as TdApi.StarTransactions
            }.getOrNull()
                ?: return listOf("⭐ Stars balance: could not load")
        val transactions =
            result.transactions.orEmpty().map { transaction ->
                PremiumStarsPolicy.Transaction(
                    starCount = transaction.starAmount?.starCount ?: 0,
                    nanostarCount =
                        transaction.starAmount?.nanostarCount ?: 0,
                    isRefund = transaction.isRefund,
                    date = transaction.date,
                    kind =
                        transaction.type?.javaClass?.simpleName
                            ?.removePrefix("StarTransactionType")
                            .orEmpty(),
                )
            }
        return PremiumStarsPolicy.starsLines(
            balanceStarCount = result.starAmount?.starCount ?: 0,
            balanceNanostarCount = result.starAmount?.nanostarCount ?: 0,
            transactions = transactions,
            hasMore = !result.nextOffset.isNullOrBlank(),
        )
    }

    private suspend fun giftsSection(myUserId: Long): List<String> {
        val result =
            runCatching {
                sendQuery(
                    TdApi.GetReceivedGifts(
                        "",
                        TdApi.MessageSenderUser(myUserId),
                        0,
                        false,
                        false,
                        false,
                        false,
                        false,
                        false,
                        false,
                        false,
                        false,
                        "",
                        20,
                    ),
                ) as TdApi.ReceivedGifts
            }.getOrNull()
                ?: return listOf("🎁 Gifts received: could not load")
        val rawGifts = result.gifts.orEmpty()
        val giftUserIds =
            rawGifts.mapNotNull { (it.senderId as? TdApi.MessageSenderUser)?.userId }
        val resolvedUsers =
            UserBatchResolver.resolveUsers(
                userIds = giftUserIds,
                userCache = userCache,
                sendQuery = sendQuery,
                ignoreErrors = true,
            )
        val gifts =
            rawGifts.map { gift ->
                val regular = gift.gift as? TdApi.SentGiftRegular
                PremiumStarsPolicy.Gift(
                    senderName = giftSenderName(gift.senderId, resolvedUsers),
                    starCount = regular?.gift?.starCount ?: 0,
                    isUpgraded = gift.gift is TdApi.SentGiftUpgraded,
                    uniqueNumber = gift.uniqueGiftNumber,
                    isSaved = gift.isSaved,
                    isPinned = gift.isPinned,
                    date = gift.date,
                )
            }
        return PremiumStarsPolicy.giftsLines(result.totalCount, gifts)
    }

    private suspend fun giftSenderName(
        senderId: TdApi.MessageSender?,
        resolvedUsers: Map<Long, TdApi.User>,
    ): String =
        when (senderId) {
            is TdApi.MessageSenderUser ->
                resolvedUsers[senderId.userId]?.let(::formatUserName).orEmpty()
            is TdApi.MessageSenderChat ->
                try {
                    (sendQuery(TdApi.GetChat(senderId.chatId)) as TdApi.Chat)
                        .title.orEmpty()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    ""
                }
            else -> ""
        }

    /** C6 gate: supergroup/channel administrator or creator only. */
    private suspend fun statisticsRefusal(chatId: Long): String? {
        val chat = sendQuery(TdApi.GetChat(chatId)) as TdApi.Chat
        val me = sendQuery(TdApi.GetMe()) as TdApi.User
        val self =
            sendQuery(
                TdApi.GetChatMember(chatId, TdApi.MessageSenderUser(me.id)),
            ) as TdApi.ChatMember
        val status =
            when (self.status) {
                is TdApi.ChatMemberStatusCreator ->
                    GroupInfoEditPolicy.SelfStatus.CREATOR
                is TdApi.ChatMemberStatusAdministrator ->
                    GroupInfoEditPolicy.SelfStatus.ADMINISTRATOR
                is TdApi.ChatMemberStatusMember ->
                    GroupInfoEditPolicy.SelfStatus.MEMBER
                else -> GroupInfoEditPolicy.SelfStatus.OTHER
            }
        return ChatStatisticsPolicy.refusalReason(
            selfStatus = status,
            isSupergroup = chat.type is TdApi.ChatTypeSupergroup,
        )
    }

    private fun valueOf(value: TdApi.StatisticalValue?) =
        ChatStatisticsPolicy.Value(
            value = value?.value ?: 0.0,
            previousValue = value?.previousValue ?: 0.0,
            growthRatePercentage = value?.growthRatePercentage ?: 0.0,
        )

    private fun formatUserName(user: TdApi.User): String =
        "${user.firstName} ${user.lastName}".trim()
            .ifBlank {
                user.usernames?.activeUsernames?.firstOrNull()
                    ?.let { "@$it" }.orEmpty()
            }

    private suspend fun supergroupStatsOf(stats: TdApi.ChatStatisticsSupergroup): ChatStatisticsPolicy.SupergroupStats {
        val topSenders = stats.topSenders.orEmpty()
        val topAdministrators = stats.topAdministrators.orEmpty()
        val topInviters = stats.topInviters.orEmpty()
        val userIds =
            buildList(topSenders.size + topAdministrators.size + topInviters.size) {
                topSenders.forEach { add(it.userId) }
                topAdministrators.forEach { add(it.userId) }
                topInviters.forEach { add(it.userId) }
            }
        val users = UserBatchResolver.resolveUsers(userIds, userCache, sendQuery)
        return ChatStatisticsPolicy.SupergroupStats(
            periodStart = stats.period?.startDate ?: 0,
            periodEnd = stats.period?.endDate ?: 0,
            memberCount = valueOf(stats.memberCount),
            messageCount = valueOf(stats.messageCount),
            viewerCount = valueOf(stats.viewerCount),
            senderCount = valueOf(stats.senderCount),
            topSenders =
                topSenders.map { sender ->
                    ChatStatisticsPolicy.TopInfo(
                        name = formatUserName(users.getValue(sender.userId)),
                        count = sender.sentMessageCount,
                        detail = "avg ${sender.averageCharacterCount} chars",
                    )
                },
            topAdministrators =
                topAdministrators.map { admin ->
                    ChatStatisticsPolicy.TopInfo(
                        name = formatUserName(users.getValue(admin.userId)),
                        detail =
                            "${admin.deletedMessageCount} deleted, " +
                                "${admin.bannedUserCount} banned, " +
                                "${admin.restrictedUserCount} restricted",
                    )
                },
            topInviters =
                topInviters.map { inviter ->
                    ChatStatisticsPolicy.TopInfo(
                        name = formatUserName(users.getValue(inviter.userId)),
                        count = inviter.addedMemberCount,
                    )
                },
        )
    }

    private fun channelStatsOf(stats: TdApi.ChatStatisticsChannel): ChatStatisticsPolicy.ChannelStats {
        return ChatStatisticsPolicy.ChannelStats(
            periodStart = stats.period?.startDate ?: 0,
            periodEnd = stats.period?.endDate ?: 0,
            memberCount = valueOf(stats.memberCount),
            meanMessageViewCount = valueOf(stats.meanMessageViewCount),
            meanMessageShareCount = valueOf(stats.meanMessageShareCount),
            meanMessageReactionCount =
                valueOf(stats.meanMessageReactionCount),
            meanStoryViewCount = valueOf(stats.meanStoryViewCount),
            meanStoryShareCount = valueOf(stats.meanStoryShareCount),
            meanStoryReactionCount = valueOf(stats.meanStoryReactionCount),
            enabledNotificationsPercentage =
                stats.enabledNotificationsPercentage,
            recentInteractions =
                stats.recentInteractions.orEmpty().map { interaction ->
                    ChatStatisticsPolicy.interactionLine(
                        isStory =
                            interaction.objectType
                                is TdApi.ChatStatisticsObjectTypeStory,
                        viewCount = interaction.viewCount,
                        forwardCount = interaction.forwardCount,
                        reactionCount = interaction.reactionCount,
                    )
                },
        )
    }
}
