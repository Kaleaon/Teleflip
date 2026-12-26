package com.teleflip.app.telegram

import com.teleflip.app.model.ActiveStoryLabel
import com.teleflip.app.model.BotActiveUsersLabel
import com.teleflip.app.model.BotInlinePlaceholderLabel
import com.teleflip.app.model.BotVerificationIconLabel
import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.PublicUsernameLabel
import com.teleflip.app.model.RestrictedChatLabel
import com.teleflip.app.model.SecondaryUsernameLabel
import com.teleflip.app.model.UserLanguageLabel
import com.teleflip.app.model.VerificationWarningLabel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.drinkless.tdlib.TdApi

/**
 * User-cache updates: a TDLib user object refreshes the user,
 * subscriber and phone caches, folds premium state into cached
 * and pending direct chats, and backfills sender names on
 * messages that arrived before the user was known. Extracted
 * verbatim from TelegramManager (CODE-01 slice 119);
 * TelegramManager keeps delegating stubs with the original
 * signatures. Caches and chat maps stay owned by the manager
 * and arrive by reference; applyUserStatus,
 * scheduleChatListFlush and removePendingSenderRefs arrive as
 * lambda seams. userSubscriberCache is a getter alias of
 * subscriberCache, so both writes land on subscriberCache.
 */
@Suppress("LongParameterList")
class UserCacheFlow(
    private val userCache: BoundedCache<Long, TdApi.User>,
    private val subscriberCache: BoundedCache<Long, Boolean>,
    private val userPhoneCache: BoundedCache<Long, String>,
    private val chatIdToUserId: BoundedCache<Long, Long>,
    private val chatMap: MutableMap<Long, ChatModel>,
    private val pendingChats: MutableMap<Long, ChatModel>,
    private val messages: MutableStateFlow<Map<Long, List<MessageModel>>>,
    private val applyUserStatus: (Long, TdApi.UserStatus?) -> Unit,
    private val scheduleChatListFlush: () -> Unit,
    private val removePendingSenderRefs: (Long) -> MutableSet<Pair<Long, Long>>?,
    private val userChatIndex: UserChatIndex = UserChatIndex(),
) {
    fun updateUserCache(user: TdApi.User) {
        userCache[user.id] = user
        user.status?.let { applyUserStatus(user.id, it) }
        subscriberCache[user.id] = user.isPremium
        if (!user.phoneNumber.isNullOrBlank()) {
            userPhoneCache[user.id] = user.phoneNumber
        }
        val candidateChatIds = candidateChatIdsFor(user.id)
        var updated = false
        synchronized(chatMap) {
            for (id in candidateChatIds) {
                val chat = chatMap[id] ?: continue
                val folded = foldUserFlags(id, chat, user)
                if (folded != null) {
                    chatMap[id] = folded
                    updated = true
                }
            }
        }
        if (updated) {
            scheduleChatListFlush()
        }
        synchronized(pendingChats) {
            for (id in candidateChatIds) {
                val chat = pendingChats[id] ?: continue
                foldUserFlags(id, chat, user)?.let { pendingChats[id] = it }
            }
        }
        val pendingRefs = removePendingSenderRefs(user.id)
        val fullName = "${user.firstName} ${user.lastName.orEmpty()}".trim()
        if (fullName.isNotBlank() && !pendingRefs.isNullOrEmpty()) {
            messages.update { current ->
                current.mapValues { (cId, msgList) ->
                    if (pendingRefs.any { it.first == cId }) {
                        msgList.map { m ->
                            if (pendingRefs.contains(cId to m.id) && !m.isOutbound) {
                                m.copy(senderName = fullName)
                            } else {
                                m
                            }
                        }
                    } else {
                        msgList
                    }
                }
            }
        }
    }

    private fun candidateChatIdsFor(userId: Long): Collection<Long> {
        val indexed = userChatIndex.chatIdsForUser(userId)
        return when {
            indexed.isEmpty() -> listOf(userId)
            userId in indexed -> indexed
            else ->
                LinkedHashSet<Long>(indexed.size + 1).apply {
                    addAll(indexed)
                    add(userId)
                }
        }
    }

    /**
     * The chat with this user's display flags folded
     * in, or null when the chat is not this user's
     * direct chat or nothing changed.
     */
    private fun foldUserFlags(
        id: Long,
        chat: ChatModel,
        user: TdApi.User,
    ): ChatModel? {
        val uId = chatIdToUserId[id] ?: if (chat.chatType == ChatType.DIRECT) id else null
        if (uId != user.id) return null
        // Stars this user charges per incoming
        // message (TdApi.User.paidMessageStarCount,
        // slice 337); same chat field the supergroup
        // fold fills, so the paid-messages suffix,
        // populate carry-over and ChatCache
        // persistence already cover direct chats.
        val paidStars = user.paidMessageStarCount.coerceAtLeast(0L)
        // Scam/fake marking (TdApi.User
        // .verificationStatus, slice 342); same
        // chat field the supergroup fold fills,
        // so the warning suffix/spoken form,
        // populate carry-over and ChatCache
        // persistence already cover direct
        // chats. Unmarked/verified-only users
        // stay 0 and silent.
        val verificationWarningState =
            VerificationWarningLabel.stateOf(
                isScam = user.verificationStatus?.isScam ?: false,
                isFake = user.verificationStatus?.isFake ?: false,
            )
        // Restriction/sensitive-content marking
        // (TdApi.User.restrictionInfo, slice 345);
        // same chat field the supergroup fold
        // fills, so the warning suffix/spoken
        // form, populate carry-over and ChatCache
        // persistence already cover direct chats.
        // Unrestricted users stay 0 and silent.
        val restrictionState =
            RestrictedChatLabel.stateOf(
                hasRestriction = user.restrictionInfo != null,
                hasSensitiveContent =
                    user.restrictionInfo?.hasSensitiveContent ?: false,
            )
        // Active-story state (TdApi.User
        // .activeStoryState, slice 346); same chat
        // field the supergroup fold fills and
        // UpdateChatActiveStories keeps live, so
        // the existing story suffix/spoken hint and
        // populate carry-over cover direct chats
        // from the first user object, not only
        // after a story update arrives. Live-only,
        // never persisted; none/read stay silent.
        val activeStoryState =
            ActiveStoryLabel.stateOf(
                isUnread = user.activeStoryState is TdApi.ActiveStoryStateUnread,
                isRead = user.activeStoryState is TdApi.ActiveStoryStateRead,
                isLive = user.activeStoryState is TdApi.ActiveStoryStateLive,
            )
        // Public @username (TdApi.User.usernames,
        // slice 347); same chat field the
        // supergroup fold fills, so the existing
        // " · @name" suffix, spoken form, populate
        // carry-over and ChatCache persistence
        // cover direct chats. Users with no public
        // handle stay empty and silent.
        val publicUsername =
            PublicUsernameLabel.normalize(
                user.usernames?.activeUsernames,
            )
        // User language (TdApi.User.languageCode,
        // slice 348); folded into its own chat
        // field so the language meta suffix,
        // spoken form, populate carry-over and
        // ChatCache persistence cover direct
        // chats. No reported language stays
        // empty and silent.
        val userLanguageCode =
            UserLanguageLabel.normalize(user.languageCode)
        val botType = user.type as? TdApi.UserTypeBot
        // Candidate-copy comparison instead of a
        // per-flag changed chain: equal means no
        // flag moved (and keeps detekt complexity
        // in bounds as flags accumulate).
        val folded =
            chat.copy(
                isPremium = user.isPremium,
                isCloseFriend = user.isCloseFriend,
                restrictsNewChats = user.restrictsNewChats,
                isSupport = user.isSupport,
                isMutualContact = user.isMutualContact,
                isContact = user.isContact,
                isInaccessibleUser = !user.haveAccess,
                addedToAttachmentMenu = user.addedToAttachmentMenu,
                isDeletedAccount = user.type is TdApi.UserTypeDeleted,
                isVerified = user.verificationStatus?.isVerified ?: false,
                isBot = user.type is TdApi.UserTypeBot,
                botReadsAllGroupMessages = botType?.canReadAllGroupMessages == true,
                botCanJoinGroups = botType?.canJoinGroups == true,
                botNeedsLocation = botType?.needLocation == true,
                botConnectsToBusiness = botType?.canConnectToBusiness == true,
                botCanManageBots = botType?.canManageBots == true,
                botHasTopics = botType?.hasTopics == true,
                botAllowsTopicCreation = botType?.allowsUsersToCreateTopics == true,
                botIsGuard = botType?.isGuard == true,
                botSupportsGuestQueries = botType?.supportsGuestQueries == true,
                botCanJoinAttachmentMenu = botType?.canBeAddedToAttachmentMenu == true,
                botHasTopicSidebar = botType?.hasTopicSidebar == true,
                botActiveUserCount = BotActiveUsersLabel.normalize(botType?.activeUserCount),
                botInlinePlaceholder = BotInlinePlaceholderLabel.normalize(botType?.inlineQueryPlaceholder),
                paidMessageStarCount = paidStars,
                verificationWarningState = verificationWarningState,
                restrictionState = restrictionState,
                activeStoryState = activeStoryState,
                publicUsername = publicUsername,
                hasCollectibleUsername = PublicUsernameLabel.hasCollectible(user.usernames?.collectibleUsernames),
                hasDisabledUsername = PublicUsernameLabel.hasDisabled(user.usernames?.disabledUsernames),
                hasSecondaryUsername = SecondaryUsernameLabel.hasSecondary(user.usernames?.secondaryUsername),
                hasBotVerificationIcon = BotVerificationIconLabel.hasIcon(user.verificationStatus?.botVerificationIconCustomEmojiId),
                userLanguageCode = userLanguageCode,
            )
        return if (folded != chat) folded else null
    }

    fun handleUserUpdate(user: TdApi.User) {
        updateUserCache(user)
    }
}
