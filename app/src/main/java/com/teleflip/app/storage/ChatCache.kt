// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.storage

import com.teleflip.app.model.BotInfoStateLabel
import com.teleflip.app.model.BusinessAwayMessageLabel
import com.teleflip.app.model.BusinessGreetingLabel
import com.teleflip.app.model.BusinessInfoLabel
import com.teleflip.app.model.BusinessLocationLabel
import com.teleflip.app.model.BusinessOpeningHoursLabel
import com.teleflip.app.model.ChatFolderPolicy
import com.teleflip.app.model.ChatFolderPolicy.decodeFolderPositions
import com.teleflip.app.model.ChatFolderPosition
import com.teleflip.app.model.ChatMessageSenderInfo
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageReactionSummary
import com.teleflip.app.model.MessageStatus
import com.teleflip.app.model.PollOption
import com.teleflip.app.model.RevenueStateLabel
import java.io.BufferedWriter
import java.io.File
import java.io.IOException

/*
 * Persistent chat cache (Joe-reported 1.0.7 bug (b), Dec 3 2026: "the
 * app has no working persistent chat cache").
 *
 * Diagnosis (traced in main `a84fcc8d`): the chat list and every
 * conversation live only in memory — `TelegramManager._chats` /
 * `_messages` (plus the `chatMap` behind them) are populated
 * exclusively by TDLib `GetChats` / `GetChatHistory` calls, and
 * nothing in the app ever writes a chat or a message to disk. The
 * only on-disk state is TDLib's own database
 * (`filesDir/tdlib_<apiId>`), which the app treats as a black box:
 * on a cold start (or with no network) the UI is empty until TDLib
 * syncs, and every message page is re-fetched. The existing
 * "cache" is media-only (`StorageManager.getCacheDirectory`,
 * `TelegramManager.clearMediaCache`, the Settings "Clear cache"
 * button) — it holds downloaded files, never chat data, and it has
 * no size limit at all.
 *
 * This file is the cache's dependency-free core: snapshot models
 * (`CachedChat` / `CachedMessage`), a hand-rolled JSON-lines codec
 * (no org.json — its android.jar stubs throw under plain JUnit, the
 * same reason `UpdateCheck` parses by hand), and a file-backed
 * `ChatCacheStore` with atomic writes, size accounting and LRU
 * eviction. It knows nothing about Android: the directory it writes
 * under is injected, so `TelegramManager` will hand it
 * `StorageManager.getCacheDirectory()` (SD when selected, internal
 * otherwise) and a later step adds the Settings size-limit control.
 * Media bytes are NOT duplicated here — messages snapshot the
 * `mediaFileId` (and the media cache keeps the file); the live path
 * re-links them. Absolute `mediaFilePath`s are deliberately dropped
 * (they do not survive a reinstall or a storage-location switch).
 *
 * Layout under the root dir:
 *   chats.jsonl            one CachedChat JSON object per line
 *   messages/<chatId>.jsonl  one CachedMessage JSON object per line
 *   meta.json              {"version":1,"maxBytes":<limit>}
 * A corrupt line is skipped, never fatal; a missing file reads as
 * empty. Eviction deletes the oldest-accessed unpinned chat's
 * messages first and never touches `chats.jsonl` — the list is
 * small and is what makes the cold start instant.
 */

/** Size-limit rules for the chat cache (bytes). */
object ChatCacheLimits {
    /** Default cap: 2 GiB. Large enough for years of text, small enough to never surprise. */
    const val DEFAULT_MAX_BYTES: Long = 2L * 1024L * 1024L * 1024L

    /** Smallest limit the Settings control offers: 100 MiB. */
    const val MIN_MAX_BYTES: Long = 100L * 1024L * 1024L

    /** Largest limit the Settings control offers: 100 GiB (Joe's SD-card ceiling). */
    const val MAX_MAX_BYTES: Long = 100L * 1024L * 1024L * 1024L

    /** Clamp a requested limit into the [MIN_MAX_BYTES, MAX_MAX_BYTES] band. */
    fun clamp(bytes: Long): Long = bytes.coerceIn(MIN_MAX_BYTES, MAX_MAX_BYTES)
}

/**
 * Snapshot of one chat row — the fields the chat list renders, plus
 * the identity fields a restore needs. Detail-screen fields
 * (`isPremium`, `isSecretChat`, `isForum`, …) are left out on
 * purpose: they are re-fetched live when the chat is opened.
 */
data class CachedChat(
    val id: Long,
    val title: String,
    val lastMessage: String,
    val time: String,
    val unreadCount: Int,
    val chatType: ChatType,
    val avatarLetters: String,
    val isPinned: Boolean,
    val avatarFileId: Int,
    val isMuted: Boolean,
    val draftText: String,
    val pinnedMessageIds: List<Long>,
    val isArchived: Boolean,
    val folderName: String,
    val order: Long,
    val lastMessageDate: Long,
    val lastMessageId: Long,
    val isMarkedUnread: Boolean,
    val avatarPath: String? = null,
    val folderPositions: Map<Int, ChatFolderPosition> = emptyMap(),
    // Slice 274 chat-level unread breakdown (mentions / reactions /
    // poll votes), persisted so a cold start shows the same badges
    // as the live list until TDLib refreshes. Display only; reading
    // them back never marks anything read. Default 0 keeps cache
    // lines written before these fields existed decoding as none.
    val unreadMentionCount: Int = 0,
    val unreadReactionCount: Int = 0,
    val unreadPollVoteCount: Int = 0,
    // Slice 276 scheduled-messages marker, persisted for the
    // same cold-start reason. Default false keeps older cache
    // lines decoding as none.
    val hasScheduledMessages: Boolean = false,
    // Slice 277 protected-content marker, persisted for the
    // same cold-start reason. Default false keeps older cache
    // lines decoding as unprotected.
    val hasProtectedContent: Boolean = false,
    // Slice 278 view-as-topics marker, persisted for the
    // same cold-start reason. Default false keeps older cache
    // lines decoding as a plain message stream.
    val viewAsTopics: Boolean = false,
    // Slice 279 translatable marker, persisted for the
    // same cold-start reason. Default false keeps older
    // cache lines decoding as not translatable.
    val isTranslatable: Boolean = false,
    // Slice 280 welcome-messages marker, persisted for
    // the same cold-start reason. Default false keeps
    // older cache lines decoding as no welcome messages.
    val hasWelcomeMessages: Boolean = false,
    // Slice 491 welcome-message count,
    // persisted for the same cold-start
    // reason. Default 0 keeps older lines
    // decoding as count unknown.
    val welcomeMessageCount: Int = 0,
    // Slice 281 silent-by-default marker, persisted
    // for the same cold-start reason. Default false
    // keeps older lines decoding as not silent.
    val defaultDisableNotification: Boolean = false,
    // Slice 282 blocked marker, persisted for the
    // same cold-start reason. Default 0 keeps older
    // lines decoding as not blocked.
    val blockListState: Int = 0,
    // Slice 283 video-chat marker, persisted for
    // the same cold-start reason. Default 0 keeps
    // older lines decoding as no video chat.
    val videoChatState: Int = 0,
    // Slice 432 video-chat default-participant
    // marker, persisted for the same cold-start
    // reason. Default false keeps older lines
    // decoding as no default participant.
    val videoChatHasDefaultParticipant: Boolean = false,
    // Slice 284 pending-join-requests marker,
    // persisted for the same cold-start reason.
    // Default 0 keeps older lines decoding as
    // no pending requests.
    val pendingJoinRequestCount: Int = 0,
    // Slice 285 emoji-status marker, persisted
    // for the same cold-start reason. Default
    // false keeps older lines decoding as no
    // emoji status.
    val hasEmojiStatus: Boolean = false,
    // Slice 479 emoji-status expiry, persisted
    // for the same cold-start reason. Default
    // 0 keeps older lines decoding as no
    // expiry known.
    val emojiStatusExpirationDate: Int = 0,
    // Slice 286 reply-keyboard marker, persisted
    // for the same cold-start reason. Default
    // false keeps older lines decoding as no
    // reply keyboard.
    val hasReplyKeyboard: Boolean = false,
    // Slice 288 gift-colors marker, persisted
    // for the same cold-start reason. Default
    // false keeps older lines decoding as no
    // gift colors.
    val hasGiftColors: Boolean = false,
    // Slice 289 emoji-background marker,
    // persisted for the same cold-start reason.
    // Default false keeps older lines decoding
    // as no emoji background.
    val hasEmojiBackground: Boolean = false,
    // Slice 385 profile-accent-color marker,
    // persisted for the same cold-start
    // reason. Default false keeps older
    // lines decoding as no profile accent
    // color.
    val hasProfileAccentColor: Boolean = false,
    // Slice 291 business-bot marker,
    // persisted for the same cold-start reason.
    // Default false keeps older lines decoding
    // as no business bot.
    val hasBusinessBotManageBar: Boolean = false,
    // Slice 293 action-bar marker, persisted
    // for the same cold-start reason. Default 0
    // keeps older lines decoding as no action bar.
    val actionBarState: Int = 0,
    // Slice 294 text-composition marker,
    // persisted for the same cold-start reason.
    // Default false keeps older lines decoding
    // as no AI text composition.
    val hasTextComposition: Boolean = false,
    // Slice 295 available-reactions marker,
    // persisted for the same cold-start reason.
    // Default 0 keeps older lines decoding as
    // all reactions available.
    val availableReactionsState: Int = 0,
    // Slice 296 send-as marker, persisted for
    // the same cold-start reason. Default false
    // keeps older lines decoding as no send-as
    // choice.
    val hasMessageSenderChoice: Boolean = false,
    // Slice 299 read-only-group marker, persisted
    // for the same cold-start reason. Default false
    // keeps older lines decoding as writable.
    val isReadOnlyGroup: Boolean = false,
    // Slice 300 text-only-group marker, persisted
    // for the same cold-start reason. Default
    // false keeps older lines decoding as media
    // allowed.
    val isTextOnlyGroup: Boolean = false,
    // Slice 301 reactions-off marker, persisted
    // for the same cold-start reason. Default
    // false keeps older lines decoding as
    // reactions allowed.
    val isReactionsOffGroup: Boolean = false,
    // Slice 302 link-previews-off marker,
    // persisted for the same cold-start reason.
    // Default false keeps older lines decoding
    // as link previews allowed.
    val isLinkPreviewsOffGroup: Boolean = false,
    // Slice 303 pinning-off marker, persisted
    // for the same cold-start reason. Default
    // false keeps older lines decoding as
    // pinning allowed.
    val isPinningOffGroup: Boolean = false,
    // Slice 304 invites-off marker, persisted
    // for the same cold-start reason. Default
    // false keeps older lines decoding as
    // invites allowed.
    val isInvitesOffGroup: Boolean = false,
    // Slice 305 other-messages-off marker,
    // persisted for the same cold-start reason.
    // Default false keeps older lines decoding
    // as other messages allowed.
    val isOtherMessagesOffGroup: Boolean = false,
    // Slice 306 polls-off marker, persisted
    // for the same cold-start reason. Default
    // false keeps older lines decoding as
    // polls allowed.
    val isPollsOffGroup: Boolean = false,
    // Slice 307 info-locked marker, persisted
    // for the same cold-start reason. Default
    // false keeps older lines decoding as
    // info editable.
    val isInfoLockedGroup: Boolean = false,
    // Slice 308 topics-locked marker, persisted
    // for the same cold-start reason. Default
    // false keeps older lines decoding as
    // topics allowed.
    val isTopicsLockedGroup: Boolean = false,
    val isTagEditableGroup: Boolean = false,
    // Slice 352 secret-chat state, persisted so
    // the pending/closed warning shows on cold
    // start before UpdateSecretChat answers.
    // Default 0 keeps older lines decoding as
    // unknown or ready.
    val secretChatState: Int = 0,
    // Slice 412 secret-chat origin, persisted
    // for the same cold-start reason. Default
    // 0 keeps older lines decoding as unknown.
    val secretChatOrigin: Int = 0,
    // Slice 431 secret-chat layer, persisted for
    // the same cold-start reason. Default 0
    // keeps older lines decoding as unknown.
    val secretChatLayer: Int = 0,
    // Slice 353 hidden-members marker, persisted
    // so it shows on cold start before
    // UpdateSupergroupFullInfo answers. Default
    // false keeps older lines decoding as
    // members visible.
    val hasHiddenMembers: Boolean = false,
    // Slice 354 aggressive-anti-spam marker,
    // persisted so it shows on cold start before
    // UpdateSupergroupFullInfo answers. Default
    // false keeps older lines decoding as
    // ordinary anti-spam.
    val hasAggressiveAntiSpamEnabled: Boolean = false,
    // Slice 355 unofficial-app marker, persisted
    // so it shows on cold start before
    // UpdateUserFullInfo answers. Default false
    // keeps older lines decoding as official.
    val usesUnofficialApp: Boolean = false,
    // Slice 356 groups-in-common count, persisted
    // so it shows on cold start before
    // UpdateUserFullInfo answers. Default 0 keeps
    // older lines decoding as none known.
    val groupInCommonCount: Int = 0,
    // Slice 357 pinned-stories marker,
    // persisted so it shows on cold start
    // before UpdateSupergroupFullInfo
    // answers. Default false keeps older
    // lines decoding as no pinned stories.
    val hasPinnedStories: Boolean = false,
    // Slice 358 profile gift count,
    // persisted so it shows on cold start
    // before a FullInfo update answers.
    // Default 0 keeps older lines decoding
    // as none known.
    val giftCount: Int = 0,
    // Slice 359 own-boost count, persisted
    // so it shows on cold start before
    // UpdateSupergroupFullInfo answers.
    // Default 0 keeps older lines decoding
    // as none known.
    val myBoostCount: Int = 0,
    // Slice 360 profile-stories marker,
    // persisted so it shows on cold start
    // before UpdateUserFullInfo answers.
    // Default false keeps older lines
    // decoding as no profile stories.
    val hasPostedToProfileStories: Boolean = false,
    // Slice 361 unrestrict-boost count,
    // persisted so it shows on cold start
    // before UpdateSupergroupFullInfo
    // answers. Default 0 keeps older lines
    // decoding as none known.
    val unrestrictBoostCount: Int = 0,
    // Slice 362 restricted-member count,
    // persisted so it shows on cold start
    // before UpdateSupergroupFullInfo
    // answers. Default 0 keeps older lines
    // decoding as none known.
    val restrictedCount: Int = 0,
    // Slice 363 banned-member count,
    // persisted so it shows on cold start
    // before UpdateSupergroupFullInfo
    // answers. Default 0 keeps older lines
    // decoding as none known.
    val bannedCount: Int = 0,
    // Slice 364 administrator count,
    // persisted so it shows on cold start
    // before UpdateSupergroupFullInfo
    // answers. Default 0 keeps older lines
    // decoding as none known.
    val administratorCount: Int = 0,
    // Slice 365 gift-accepted marker,
    // persisted so it shows on cold start
    // before UpdateSupergroupFullInfo
    // answers. Default false keeps older
    // lines decoding as not known.
    val canSendGift: Boolean = false,
    // Slice 366 sponsored-messages marker,
    // persisted so it shows on cold start
    // before UpdateSupergroupFullInfo
    // answers. Default false keeps older
    // lines decoding as not known.
    val canHaveSponsoredMessages: Boolean = false,
    // Slice 367 paid-media-allowed marker,
    // persisted so it shows on cold start
    // before UpdateSupergroupFullInfo
    // answers. Default false keeps older
    // lines decoding as not known.
    val hasPaidMediaAllowed: Boolean = false,
    // Slice 368 guard-bot marker, persisted
    // so it shows on cold start before
    // UpdateSupergroupFullInfo answers.
    // Default false keeps older lines
    // decoding as not known.
    val hasGuardBot: Boolean = false,
    // Slice 483 primary-invite-link marker,
    // persisted so it shows on cold start
    // before the full-info update answers.
    // Presence only, never the link text.
    // Default false keeps older lines
    // decoding as not known.
    val hasPrimaryInviteLink: Boolean = false,
    // Slice 512 paid-invite-link marker, cold-start.
    val hasPaidInviteLink: Boolean = false,
    // Slice 513 invite-link expiry, cold-start; 0 omitted.
    val inviteLinkExpirationDate: Int = 0,
    // Slice 515 expired invite members, cold-start; 0 omitted.
    val inviteLinkExpiredMemberCount: Int = 0,
    // Slice 369 in-community marker,
    // persisted so it shows on cold start
    // before UpdateSupergroupFullInfo
    // answers. Default false keeps older
    // lines decoding as not known.
    val isInCommunity: Boolean = false,
    // Slice 484 hidden-in-community marker,
    // persisted so it shows on cold start
    // before UpdateCommunityFullInfo
    // answers. Default false keeps older
    // lines decoding as not known.
    val isHiddenInCommunity: Boolean = false,
    val communityHistoryHidden: Boolean = false,
    val communityAddChatRequestCount: Int = 0,
    val revenueWithdrawalEnabled: Boolean = false,
    val hasAvailableRevenue: Boolean = false,
    val hasRevenueBalance: Boolean = false,
    val hasRevenueTotal: Boolean = false,
    // Slice 370 upgraded-group marker,
    // persisted so it shows on cold start
    // before UpdateSupergroupFullInfo
    // answers. Default false keeps older
    // lines decoding as not known.
    val wasUpgradedFromBasicGroup: Boolean = false,
    // Slice 371 can-hide-members marker,
    // persisted so it shows on cold start
    // before UpdateSupergroupFullInfo
    // answers. Default false keeps older
    // lines decoding as not known.
    val canHideMembers: Boolean = false,
    val basicGroupCreatedByYou: Boolean = false,
    // Slice 372 can-set-location marker,
    // persisted so it shows on cold start
    // before UpdateSupergroupFullInfo
    // answers. Default false keeps older
    // lines decoding as not known.
    val canSetLocation: Boolean = false,
    // Slice 373 can-set-sticker-set marker,
    // persisted so it shows on cold start
    // before UpdateSupergroupFullInfo
    // answers. Default false keeps older
    // lines decoding as not known.
    val canSetStickerSet: Boolean = false,
    // Slice 374 can-toggle-anti-spam
    // marker, persisted so it shows on
    // cold start before
    // UpdateSupergroupFullInfo answers.
    // Default false keeps older lines
    // decoding as not known.
    val canToggleAggressiveAntiSpam: Boolean = false,
    val canGetStatistics: Boolean = false,
    val canGetRevenueStatistics: Boolean = false,
    val canGetStarRevenueStatistics: Boolean = false,
    val canEnablePaidReaction: Boolean = false,
    // Slice 468 can-enable-paid-messages
    // marker, cold-start.
    val canEnablePaidMessages: Boolean = false,
    // Slice 469 history-visible marker,
    // cold-start.
    val historyVisibleToNewMembers: Boolean = false,
    // Slice 470 group-sticker-set marker,
    // cold-start.
    val hasGroupStickerSet: Boolean = false,
    val setChatBackground: Boolean = false,
    val hasPersonalChat: Boolean = false,
    val hasSharedTheme: Boolean = false,
    val botVerified: Boolean = false,
    // Slice 494 bot-verification description, cold-start.
    val botVerificationDescription: String = "",
    val sponsoredMessagesEnabled: Boolean = false,
    val voiceNotesRestricted: Boolean = false,
    val privateForwards: Boolean = false,
    val privateCalls: Boolean = false,
    val phonePrivacyException: Boolean = false,
    val cannotBeCalled: Boolean = false,
    val memberListUnavailable: Boolean = false,
    val cannotBeReported: Boolean = false,
    val noVideoCalls: Boolean = false,
    val hasProfileAudio: Boolean = false,
    val hasTonWalletCard: Boolean = false,
    val hasBusinessInfo: Boolean = false,
    val hasBusinessStartPage: Boolean = false,
    // Slice 509 business start-page sticker presence, cold-start.
    val hasBusinessStartPageSticker: Boolean = false,
    // Slice 495 business start-page title, cold-start.
    val businessStartPageTitle: String = "",
    // Slice 496 business start-page message, cold-start.
    val businessStartPageMessage: String = "",
    val hasBusinessOpeningHours: Boolean = false,
    // Slice 501 business opening-hours interval count, cold-start.
    val businessOpeningHoursIntervalCount: Int = 0,
    // Slice 504 business opening-hours days covered, cold-start.
    val businessOpeningHoursDaysCovered: Int = 0,
    // Slice 508 business opening-hours weekly open quarter-hours, cold-start.
    val businessOpeningHoursWeeklyQuarterHours: Int = 0,
    // Slice 510 business opening-hours time zone id, cold-start.
    val businessOpeningHoursTimeZoneId: String = "",
    val hasBusinessLocation: Boolean = false,
    // Slice 500 business location detail code, cold-start.
    val businessLocationDetailCode: Int = 0,
    val hasBusinessGreetingMessage: Boolean = false,
    // Slice 498 greeting inactivity days, cold-start.
    val businessGreetingInactivityDays: Int = 0,
    // Slice 503 business greeting recipients code, cold-start.
    val businessGreetingRecipientsCode: Int = 0,
    // Slice 505 business greeting named-chat count, cold-start.
    val businessGreetingNamedChats: Int = 0,
    val hasBusinessAwayMessage: Boolean = false,
    // Slice 497 business away offline-only, cold-start.
    val businessAwayOfflineOnly: Boolean = false,
    // Slice 499 business away schedule code, cold-start.
    val businessAwayScheduleCode: Int = 0,
    // Slice 502 business away recipients code, cold-start.
    val businessAwayRecipientsCode: Int = 0,
    // Slice 506 business away named-chat count, cold-start.
    val businessAwayNamedChats: Int = 0,
    // Slice 507 business away custom-window days, cold-start.
    val businessAwayCustomWindowDays: Int = 0,
    val hasPublicPhoto: Boolean = false,
    val hasPersonalPhoto: Boolean = false,
    val showsGiftButton: Boolean = false,
    val acceptedGiftTypeMask: Int = 0,
    val userRatingLevel: Int = 0,
    val hasCustomEmojiStickerSet: Boolean = false,
    val mentionAlertsOff: Boolean = false,
    val pinnedAlertsOff: Boolean = false,
    val storiesMuted: Boolean = false,
    val previewHidden: Boolean = false,
    val storyPosterHidden: Boolean = false,
    val hasCustomStorySound: Boolean = false,
    val hasCustomSound: Boolean = false,
    val muteUntilEpochSeconds: Long = 0L,
    val birthdateCode: Int = 0,
    val mainProfileTabState: Int = 0,
    // Slice 309 scam/fake warning marker,
    // persisted so the warning shows on cold
    // start before GetSupergroup answers.
    // Default 0 keeps older lines decoding as
    // unmarked.
    val verificationWarningState: Int = 0,
    // Slice 310 restriction marker, persisted
    // for the same cold-start reason. Default
    // 0 keeps older lines decoding as
    // unrestricted.
    val restrictionState: Int = 0,
    // Slice 311 paid-messages cost, persisted
    // for the same cold-start reason. Default
    // 0 keeps older lines decoding as free.
    val paidMessageStarCount: Long = 0L,
    // Slice 464 incoming paid-message price,
    // persisted for the same cold-start
    // reason. Default 0 keeps older lines
    // decoding as unknown/free.
    val incomingPaidMessageStarCount: Long = 0L,
    // Slice 312 automatic-translation flag,
    // persisted for the same cold-start
    // reason. Default false keeps older lines
    // decoding as not auto-translated.
    val hasAutomaticTranslation: Boolean = false,
    // Slice 313 linked-discussion flag,
    // persisted for the same cold-start
    // reason. Default false keeps older lines
    // decoding as no linked chat.
    val hasLinkedChat: Boolean = false,
    // Slice 314 join-by-request flag,
    // persisted for the same cold-start
    // reason. Default false keeps older lines
    // decoding as instant join.
    val joinByRequest: Boolean = false,
    // Slice 315 join-to-send flag, persisted
    // for the same cold-start reason. Default
    // false keeps older lines decoding as
    // send-without-joining.
    val joinToSendMessages: Boolean = false,
    // Slice 316 location-group flag, persisted
    // for the same cold-start reason. Default
    // false keeps older lines decoding as an
    // ordinary group.
    val hasLocation: Boolean = false,
    // Slice 317 direct-messages-group flag,
    // persisted for the same cold-start reason.
    // Default false keeps older lines decoding
    // as an ordinary group.
    val isDirectMessagesGroup: Boolean = false,
    // Slice 318 broadcast-group flag, persisted
    // for the same cold-start reason. Default
    // false keeps older lines decoding as an
    // ordinary group.
    val isBroadcastGroup: Boolean = false,
    // Slice 319 has-direct-messages flag,
    // persisted for the same cold-start reason.
    // Default false keeps older lines decoding
    // as no direct messages group.
    val hasDirectMessagesGroup: Boolean = false,
    // Slice 321 forum-tabs flag, persisted for
    // the same cold-start reason. Default false
    // keeps older lines decoding as no forum tabs.
    val hasForumTabs: Boolean = false,
    // Slice 322 administered-direct-messages
    // flag, persisted for the same cold-start
    // reason. Default false keeps older lines
    // decoding as not administered.
    val isAdministeredDirectMessagesGroup: Boolean = false,
    // Slice 323 signed-posts flag, persisted for
    // the same cold-start reason. Default false
    // keeps older lines decoding as unsigned.
    val signMessages: Boolean = false,
    // Slice 324 sender-names flag, persisted for
    // the same cold-start reason. Default false
    // keeps older lines decoding as unnamed.
    val showMessageSender: Boolean = false,
    // Slice 325 forum-sidebar flag, persisted for
    // the same cold-start reason. Default false
    // keeps older lines decoding as no sidebar.
    val hasForumSidebar: Boolean = false,
    // Slice 326 slow-mode flag, persisted for
    // the same cold-start reason. Default false
    // keeps older lines decoding as no slow mode.
    val isSlowModeEnabled: Boolean = false,
    // Slice 327 boost level, persisted for the
    // same cold-start reason. Default 0 keeps
    // older lines decoding as unboosted.
    val boostLevel: Int = 0,
    // Slice 328 member count, persisted for the
    // same cold-start reason. Default 0 keeps
    // older lines decoding as unknown size.
    val memberCount: Int = 0,
    // Slice 329 creation date, persisted for the
    // same cold-start reason. Default 0 keeps
    // older lines decoding as unknown date.
    val supergroupCreatedDate: Int = 0,
    // Slice 330 own-role state, persisted for the
    // same cold-start reason. Default 0 keeps
    // older lines decoding as plain member.
    val myRoleState: Int = 0,
    // Slice 516 membership-end, cold-start; 0 = permanent/unknown.
    val myMemberUntilDate: Int = 0,
    // Slice 350 basic-group state, persisted
    // for the same cold-start reason. Default
    // 0 keeps older lines decoding as active.
    val basicGroupState: Int = 0,
    // Slice 331 public username, persisted for
    // the same cold-start reason. Default ""
    // keeps older lines decoding as private.
    val publicUsername: String = "",
    // Slice 460 collectible-username flag, cold-start.
    val hasCollectibleUsername: Boolean = false,
    // Slice 461 disabled-username flag, cold-start.
    val hasDisabledUsername: Boolean = false,
    // Slice 462 secondary-username flag, cold-start.
    val hasSecondaryUsername: Boolean = false,
    // Slice 463 bot-verification-icon flag, cold-start.
    val hasBotVerificationIcon: Boolean = false,
    // Slice 348 user language tag, persisted
    // for the same cold-start reason. Default
    // "" keeps older lines decoding as unknown.
    val userLanguageCode: String = "",
    // Slice 333 close-friend flag, persisted for
    // the same cold-start reason. Default false
    // keeps older lines decoding as not close.
    val isCloseFriend: Boolean = false,
    // Slice 334 restricts-new-chats flag, persisted
    // for the same cold-start reason. Default false
    // keeps older lines decoding as unrestricted.
    val restrictsNewChats: Boolean = false,
    // Slice 335 support-account flag, persisted
    // for the same cold-start reason. Default
    // false keeps older lines decoding as
    // ordinary users.
    val isSupport: Boolean = false,
    // Slice 336 mutual-contact flag, persisted
    // for the same cold-start reason. Default
    // false keeps older lines decoding as
    // non-mutual.
    val isMutualContact: Boolean = false,
    // Slice 338 contact flag, persisted for the
    // same cold-start reason. Default false keeps
    // older lines decoding as non-contact.
    val isContact: Boolean = false,
    // Slice 339 inaccessible-user flag, persisted
    // for the same cold-start reason. Default
    // false keeps older lines decoding as
    // accessible.
    val isInaccessibleUser: Boolean = false,
    // Slice 340 attachment-menu flag, persisted
    // for the same cold-start reason. Default
    // false keeps older lines decoding as not
    // added to the attachment menu.
    val addedToAttachmentMenu: Boolean = false,
    // Slice 341 deleted-account flag, persisted
    // for the same cold-start reason. Default
    // false keeps older lines decoding as not
    // deleted.
    val isDeletedAccount: Boolean = false,
    // Slice 343 verified flag, persisted for
    // the same cold-start reason. Default
    // false keeps older lines decoding as
    // unverified.
    val isVerified: Boolean = false,
    // Slice 344 bot flag, persisted for the same
    // cold-start reason. Default false keeps
    // older lines decoding as not a bot.
    val isBot: Boolean = false,
    // Slice 413 bot group-read marker, persisted
    // for the same cold-start reason. Default
    // false keeps older lines decoding as
    // unknown or privacy mode on.
    val botReadsAllGroupMessages: Boolean = false,
    // Slice 414 bot group-join marker, persisted
    // for the same cold-start reason. Default
    // false keeps older lines decoding as
    // unknown or direct chat only.
    val botCanJoinGroups: Boolean = false,
    // Slice 415 bot location marker, persisted
    // for the same cold-start reason. Default
    // false keeps older lines decoding as
    // unknown or no location needed.
    val botNeedsLocation: Boolean = false,
    // Slice 416 bot business-connect marker,
    // persisted for the same cold-start reason.
    // Default false keeps older lines decoding as
    // unknown or no business connection.
    val botConnectsToBusiness: Boolean = false,
    // Slice 417 bot manage-bots marker, persisted
    // for the same cold-start reason. Default
    // false keeps older lines decoding as
    // unknown or cannot manage bots.
    val botCanManageBots: Boolean = false,
    // Slice 418 bot topics marker, persisted
    // for the same cold-start reason. Default
    // false keeps older lines decoding as
    // unknown or no topics.
    val botHasTopics: Boolean = false,
    // Slice 419 bot topic-creation marker,
    // persisted for the same cold-start reason.
    // Default false keeps older lines decoding as
    // unknown or topic creation not allowed.
    val botAllowsTopicCreation: Boolean = false,
    // Slice 420 bot guard marker, persisted for
    // the same cold-start reason. Default false
    // keeps older lines decoding as unknown or
    // not a guard.
    val botIsGuard: Boolean = false,
    // Slice 421 bot guest-queries marker,
    // persisted for the same cold-start reason.
    // Default false keeps older lines decoding
    // as unknown or no guest queries.
    val botSupportsGuestQueries: Boolean = false,
    // Slice 422 bot attachment-menu-capability
    // marker, persisted for the same cold-start
    // reason. Default false keeps older lines
    // decoding as unknown or cannot be added.
    val botCanJoinAttachmentMenu: Boolean = false,
    // Slice 423 bot topic-sidebar marker,
    // persisted for the same cold-start
    // reason. Default false keeps older lines
    // decoding as unknown or no topic sidebar.
    val botHasTopicSidebar: Boolean = false,
    // Slice 424 bot active-user count,
    // persisted for the same cold-start
    // reason. Default 0 keeps older lines
    // decoding as unknown or no users.
    val botActiveUserCount: Int = 0,
    // Slice 426 bot inline-query placeholder,
    // persisted for the same cold-start
    // reason. Default empty keeps older lines
    // decoding as unknown or no placeholder.
    val botInlinePlaceholder: String = "",
    // Slice 427 bot privacy-policy URL,
    // persisted for the same cold-start
    // reason. Default empty keeps older lines
    // decoding as unknown or no policy.
    val botPrivacyPolicyUrl: String = "",
    // Slice 428 manager-bot marker, cold-start.
    val botHasManager: Boolean = false,
    // Slice 429 maximum-rating marker, cold-start.
    val ratingAtMaximumLevel: Boolean = false,
    // Slice 430 pending-rating level, cold-start.
    val pendingRatingLevel: Int = 0,
    // Slice 466 pending-rating date, cold-start.
    val pendingRatingDate: Int = 0,
    // Slice 492 rating progress percent, cold-start.
    val ratingProgressPercent: Int = 0,
    // Slice 467 your-note marker, cold-start.
    val hasUserNote: Boolean = false,
    // Slice 433 bot media-previews marker, cold-start.
    val botHasMediaPreviews: Boolean = false,
    // Slice 434 bot emoji-status marker, cold-start.
    val botCanManageEmojiStatus: Boolean = false,
    // Slice 435 bot menu-button marker, cold-start.
    val botHasMenuButton: Boolean = false,
    // Slice 436 bot affiliate-program marker, cold-start.
    val botHasAffiliateProgram: Boolean = false,
    // Slice 437 bot can-verify marker, cold-start.
    val botCanVerifyAccounts: Boolean = false,
    // Slice 511 bot verification-description marker, cold-start.
    val botCanSetVerificationDescription: Boolean = false,
    // Slice 438 bot group-admin-rights marker, cold-start.
    val botGroupAdminRights: Boolean = false,
    // Slice 439 bot channel-admin-rights marker, cold-start.
    val botChannelAdminRights: Boolean = false,
    // Slice 440 bot-you-can-edit marker, cold-start.
    val botCanEdit: Boolean = false,
    // Slice 441 bot short description, cold-start.
    val botShortDescription: String = "",
    // Slice 442 bot command count, cold-start.
    val botCommandCount: Int = 0,
    // Slice 443 bot long description, cold-start.
    val botDescription: String = "",
    // Slice 444 bot description-photo, cold-start.
    val botHasDescriptionPhoto: Boolean = false,
    // Slice 445 bot description-animation, cold-start.
    val botHasDescriptionAnimation: Boolean = false,
    // Slice 446 bot revenue statistics, cold-start.
    val botRevenueStatistics: Boolean = false,
    // Slice 447 bot web app colors, cold-start.
    val botHasWebAppColors: Boolean = false,
    // Slice 448 animated chat photo, cold-start.
    val hasAnimatedChatPhoto: Boolean = false,
    // Slice 465 photo set by you, cold-start.
    val photoByYou: Boolean = false,
    // Slice 449 business bot paused, cold-start.
    val businessBotPaused: Boolean = false,
    // Slice 459 business bot can't reply, cold-start.
    val businessBotCannotReply: Boolean = false,
    // Slice 450 AI compose fix-text, cold-start.
    val textCompositionFixText: Boolean = false,
    // Slice 451 AI compose add-emojis, cold-start.
    val textCompositionAddEmojis: Boolean = false,
    // Slice 452 AI compose translate-to, cold-start.
    val aiTranslateLanguage: String = "",
    // Slice 458 AI compose style, cold-start.
    val aiStyleName: String = "",
) {
    /**
     * Active Send-As sender identity & resolved display name. Kept in the body
     * rather than the primary constructor because [CachedChat]'s generated
     * default-arg constructor is already at the JVM 255-slot signature limit.
     */
    var messageSenderInfo: ChatMessageSenderInfo? = null

    val messageSenderUserId: Long
        get() = messageSenderInfo?.userId ?: 0L

    val messageSenderChatId: Long
        get() = messageSenderInfo?.chatId ?: 0L

    val messageSenderName: String
        get() = messageSenderInfo?.displayName.orEmpty()

    // Slice 514: the five separately stored
    // botInfo flags as the packed ChatModel mask.
    private fun packedBotInfoState(): Int =
        BotInfoStateLabel.stateOf(
            botHasMediaPreviews,
            botCanManageEmojiStatus,
            botHasMenuButton,
            botHasAffiliateProgram,
            botCanVerifyAccounts,
        )

    fun toModel(): ChatModel =
        ChatModel(
            id = id, title = title, botVerificationDescription = botVerificationDescription, businessStartPageTitle = businessStartPageTitle,
            lastMessage = lastMessage, businessStartPageMessage = businessStartPageMessage, time = time,
            businessOpeningHoursState =
                BusinessOpeningHoursLabel.stateOf(
                    hasBusinessOpeningHours,
                    businessOpeningHoursIntervalCount,
                    businessOpeningHoursDaysCovered,
                    businessOpeningHoursWeeklyQuarterHours,
                ),
            businessLocationState = BusinessLocationLabel.stateOfDetail(hasBusinessLocation, businessLocationDetailCode), unreadCount = unreadCount,
            businessGreetingState =
                BusinessGreetingLabel.stateOf(
                    hasBusinessGreetingMessage,
                    businessGreetingInactivityDays,
                    businessGreetingRecipientsCode,
                    businessGreetingNamedChats,
                ),
            chatType = chatType, ratingProgressPercent = ratingProgressPercent, avatarLetters = avatarLetters, isPinned = isPinned,
            businessAwayState =
                BusinessAwayMessageLabel.stateOf(
                    hasBusinessAwayMessage,
                    businessAwayOfflineOnly,
                    businessAwayScheduleCode,
                    businessAwayRecipientsCode,
                    businessAwayNamedChats,
                    businessAwayCustomWindowDays,
                ),
            hasPrimaryInviteLink = hasPrimaryInviteLink, hasPaidInviteLink = hasPaidInviteLink, inviteLinkExpirationDate = inviteLinkExpirationDate,
            inviteLinkExpiredMemberCount = inviteLinkExpiredMemberCount,
            isHiddenInCommunity = isHiddenInCommunity, avatarFileId = avatarFileId, communityHistoryHidden = communityHistoryHidden,
            communityAddChatRequestCount = communityAddChatRequestCount, isMuted = isMuted, draftText = draftText,
            revenueState = RevenueStateLabel.stateOf(revenueWithdrawalEnabled, hasAvailableRevenue, hasRevenueBalance, hasRevenueTotal),
            botCanSetVerificationDescription = botCanSetVerificationDescription, pinnedMessageIds = pinnedMessageIds,
            basicGroupCreatedByYou = basicGroupCreatedByYou, isArchived = isArchived, folderName = folderName, folderPositions = folderPositions,
            order = order, incomingPaidMessageStarCount = incomingPaidMessageStarCount, lastMessageDate = lastMessageDate, lastMessageId = lastMessageId,
            isMarkedUnread = isMarkedUnread, avatarPath = avatarPath, businessOpeningHoursTimeZoneId = businessOpeningHoursTimeZoneId,
            unreadMentionCount = unreadMentionCount, unreadReactionCount = unreadReactionCount, unreadPollVoteCount = unreadPollVoteCount,
            hasScheduledMessages = hasScheduledMessages, hasProtectedContent = hasProtectedContent, viewAsTopics = viewAsTopics,
            isTranslatable = isTranslatable, hasWelcomeMessages = hasWelcomeMessages, welcomeMessageCount = welcomeMessageCount,
            defaultDisableNotification = defaultDisableNotification, blockListState = blockListState,
            videoChatState = videoChatState, videoChatHasDefaultParticipant = videoChatHasDefaultParticipant,
            pendingJoinRequestCount = pendingJoinRequestCount, hasEmojiStatus = hasEmojiStatus, emojiStatusExpirationDate = emojiStatusExpirationDate,
            hasReplyKeyboard = hasReplyKeyboard, hasGiftColors = hasGiftColors, hasProfileAccentColor = hasProfileAccentColor,
            hasEmojiBackground = hasEmojiBackground, hasBusinessBotManageBar = hasBusinessBotManageBar, actionBarState = actionBarState,
            hasTextComposition = hasTextComposition, textCompositionFixText = textCompositionFixText,
            availableReactionsState = availableReactionsState, textCompositionAddEmojis = textCompositionAddEmojis, aiTranslateLanguage = aiTranslateLanguage,
            aiStyleName = aiStyleName, hasMessageSenderChoice = hasMessageSenderChoice, isReadOnlyGroup = isReadOnlyGroup,
            photoByYou = photoByYou, messageSenderInfo = messageSenderInfo, isTextOnlyGroup = isTextOnlyGroup, isReactionsOffGroup = isReactionsOffGroup,
            isLinkPreviewsOffGroup = isLinkPreviewsOffGroup, isPinningOffGroup = isPinningOffGroup, isInvitesOffGroup = isInvitesOffGroup,
            isOtherMessagesOffGroup = isOtherMessagesOffGroup, isPollsOffGroup = isPollsOffGroup, botRevenueStatistics = botRevenueStatistics,
            isInfoLockedGroup = isInfoLockedGroup, botHasWebAppColors = botHasWebAppColors,
            isTopicsLockedGroup = isTopicsLockedGroup, hasAnimatedChatPhoto = hasAnimatedChatPhoto, businessBotPaused = businessBotPaused,
            isTagEditableGroup = isTagEditableGroup, businessBotCannotReply = businessBotCannotReply,
            secretChatState = secretChatState, secretChatOrigin = secretChatOrigin, secretChatLayer = secretChatLayer,
            hasHiddenMembers = hasHiddenMembers, canHideMembers = canHideMembers, canSetLocation = canSetLocation, canSetStickerSet = canSetStickerSet,
            hasAggressiveAntiSpamEnabled = hasAggressiveAntiSpamEnabled,
            usesUnofficialApp = usesUnofficialApp, canToggleAggressiveAntiSpam = canToggleAggressiveAntiSpam, canGetStatistics = canGetStatistics,
            groupInCommonCount = groupInCommonCount, canGetRevenueStatistics = canGetRevenueStatistics,
            hasPinnedStories = hasPinnedStories, canGetStarRevenueStatistics = canGetStarRevenueStatistics, canEnablePaidReaction = canEnablePaidReaction,
            giftCount = giftCount, myBoostCount = myBoostCount, setChatBackground = setChatBackground, hasPersonalChat = hasPersonalChat,
            hasPostedToProfileStories = hasPostedToProfileStories, hasSharedTheme = hasSharedTheme, sponsoredMessagesEnabled = sponsoredMessagesEnabled,
            unrestrictBoostCount = unrestrictBoostCount, canSendGift = canSendGift, botVerified = botVerified, acceptedGiftTypeMask = acceptedGiftTypeMask,
            restrictedCount = restrictedCount, bannedCount = bannedCount, administratorCount = administratorCount,
            verificationWarningState = verificationWarningState, canHaveSponsoredMessages = canHaveSponsoredMessages,
            restrictionState = restrictionState, hasPaidMediaAllowed = hasPaidMediaAllowed, showsGiftButton = showsGiftButton,
            paidMessageStarCount = paidMessageStarCount, hasGuardBot = hasGuardBot, hasTonWalletCard = hasTonWalletCard,
            businessInfoState = BusinessInfoLabel.stateOf(hasBusinessInfo, hasBusinessStartPage, hasBusinessStartPageSticker),
            hasAutomaticTranslation = hasAutomaticTranslation, isInCommunity = isInCommunity, hasPublicPhoto = hasPublicPhoto,
            hasLinkedChat = hasLinkedChat, wasUpgradedFromBasicGroup = wasUpgradedFromBasicGroup, hasPersonalPhoto = hasPersonalPhoto,
            joinByRequest = joinByRequest, mainProfileTabState = mainProfileTabState, voiceNotesRestricted = voiceNotesRestricted,
            joinToSendMessages = joinToSendMessages, privateForwards = privateForwards, privateCalls = privateCalls,
            hasLocation = hasLocation, phonePrivacyException = phonePrivacyException, cannotBeCalled = cannotBeCalled,
            isDirectMessagesGroup = isDirectMessagesGroup, memberListUnavailable = memberListUnavailable, userRatingLevel = userRatingLevel,
            isBroadcastGroup = isBroadcastGroup, cannotBeReported = cannotBeReported, noVideoCalls = noVideoCalls, hasProfileAudio = hasProfileAudio,
            hasDirectMessagesGroup = hasDirectMessagesGroup, hasCustomEmojiStickerSet = hasCustomEmojiStickerSet,
            hasForumTabs = hasForumTabs, mentionAlertsOff = mentionAlertsOff, pinnedAlertsOff = pinnedAlertsOff, storiesMuted = storiesMuted,
            isAdministeredDirectMessagesGroup = isAdministeredDirectMessagesGroup, previewHidden = previewHidden,
            signMessages = signMessages, storyPosterHidden = storyPosterHidden, hasCustomStorySound = hasCustomStorySound, hasCustomSound = hasCustomSound,
            showMessageSender = showMessageSender, muteUntilEpochSeconds = muteUntilEpochSeconds,
            hasForumSidebar = hasForumSidebar, birthdateCode = birthdateCode, pendingRatingDate = pendingRatingDate, hasUserNote = hasUserNote,
            isSlowModeEnabled = isSlowModeEnabled, botHasDescriptionPhoto = botHasDescriptionPhoto, botHasDescriptionAnimation = botHasDescriptionAnimation,
            boostLevel = boostLevel, botHasManager = botHasManager, ratingAtMaximumLevel = ratingAtMaximumLevel, pendingRatingLevel = pendingRatingLevel,
            memberCount = memberCount, botInfoState = packedBotInfoState(), botGroupAdminRights = botGroupAdminRights,
            supergroupCreatedDate = supergroupCreatedDate, myRoleState = myRoleState, myMemberUntilDate = myMemberUntilDate, basicGroupState = basicGroupState,
            publicUsername = publicUsername, hasCollectibleUsername = hasCollectibleUsername, botInlinePlaceholder = botInlinePlaceholder,
            hasDisabledUsername = hasDisabledUsername, hasSecondaryUsername = hasSecondaryUsername, hasBotVerificationIcon = hasBotVerificationIcon,
            userLanguageCode = userLanguageCode, canEnablePaidMessages = canEnablePaidMessages, historyVisibleToNewMembers = historyVisibleToNewMembers,
            isCloseFriend = isCloseFriend, botChannelAdminRights = botChannelAdminRights, botCanEdit = botCanEdit, botShortDescription = botShortDescription,
            restrictsNewChats = restrictsNewChats, botCommandCount = botCommandCount, botDescription = botDescription,
            isSupport = isSupport, botCanJoinAttachmentMenu = botCanJoinAttachmentMenu, hasGroupStickerSet = hasGroupStickerSet,
            isMutualContact = isMutualContact, botHasTopicSidebar = botHasTopicSidebar, botActiveUserCount = botActiveUserCount,
            isContact = isContact, botCanManageBots = botCanManageBots, botHasTopics = botHasTopics,
            isInaccessibleUser = isInaccessibleUser, botAllowsTopicCreation = botAllowsTopicCreation, botIsGuard = botIsGuard,
            addedToAttachmentMenu = addedToAttachmentMenu, botSupportsGuestQueries = botSupportsGuestQueries,
            isDeletedAccount = isDeletedAccount, botPrivacyPolicyUrl = botPrivacyPolicyUrl,
            isVerified = isVerified, botCanJoinGroups = botCanJoinGroups, botConnectsToBusiness = botConnectsToBusiness,
            isBot = isBot, botReadsAllGroupMessages = botReadsAllGroupMessages, botNeedsLocation = botNeedsLocation,
        )

    companion object {
        fun fromModel(model: ChatModel): CachedChat =
            CachedChat(
                id = model.id, botRevenueStatistics = model.botRevenueStatistics, title = model.title, botHasWebAppColors = model.botHasWebAppColors,
                lastMessage = model.lastMessage, hasAnimatedChatPhoto = model.hasAnimatedChatPhoto, businessBotPaused = model.businessBotPaused,
                time = model.time, businessBotCannotReply = model.businessBotCannotReply, avatarFileId = model.avatarFileId, hasUserNote = model.hasUserNote,
                unreadCount = model.unreadCount, hasDisabledUsername = model.hasDisabledUsername, hasSecondaryUsername = model.hasSecondaryUsername,
                hasBotVerificationIcon = model.hasBotVerificationIcon, incomingPaidMessageStarCount = model.incomingPaidMessageStarCount,
                chatType = model.chatType, avatarLetters = model.avatarLetters, isPinned = model.isPinned, photoByYou = model.photoByYou,
                isMuted = model.isMuted, historyVisibleToNewMembers = model.historyVisibleToNewMembers,
                draftText = model.draftText, hasGroupStickerSet = model.hasGroupStickerSet, pinnedMessageIds = model.pinnedMessageIds,
                botVerificationDescription = model.botVerificationDescription, isArchived = model.isArchived, acceptedGiftTypeMask = model.acceptedGiftTypeMask,
                folderName = model.folderName, hasPrimaryInviteLink = model.hasPrimaryInviteLink, isHiddenInCommunity = model.isHiddenInCommunity,
                order = model.order, hasBusinessOpeningHours = model.hasBusinessOpeningHours, hasBusinessLocation = model.hasBusinessLocation,
                businessOpeningHoursIntervalCount = model.businessOpeningHoursIntervalCount,
                businessOpeningHoursDaysCovered = model.businessOpeningHoursDaysCovered,
                businessOpeningHoursWeeklyQuarterHours = model.businessOpeningHoursWeeklyQuarterHours,
                lastMessageDate = model.lastMessageDate, businessGreetingNamedChats = model.businessGreetingNamedChats, lastMessageId = model.lastMessageId,
                hasBusinessGreetingMessage = model.hasBusinessGreetingMessage, businessGreetingRecipientsCode = model.businessGreetingRecipientsCode,
                hasBusinessAwayMessage = model.hasBusinessAwayMessage, businessOpeningHoursTimeZoneId = model.businessOpeningHoursTimeZoneId,
                businessGreetingInactivityDays = model.businessGreetingInactivityDays, isMarkedUnread = model.isMarkedUnread,
                communityAddChatRequestCount = model.communityAddChatRequestCount, businessLocationDetailCode = model.businessLocationDetailCode,
                avatarPath = model.avatarPath, communityHistoryHidden = model.communityHistoryHidden,
                folderPositions = model.folderPositions, revenueWithdrawalEnabled = model.revenueWithdrawalEnabled,
                unreadMentionCount = model.unreadMentionCount, hasAvailableRevenue = model.hasAvailableRevenue,
                unreadReactionCount = model.unreadReactionCount, unreadPollVoteCount = model.unreadPollVoteCount,
                hasScheduledMessages = model.hasScheduledMessages, hasProtectedContent = model.hasProtectedContent,
                viewAsTopics = model.viewAsTopics, botHasDescriptionPhoto = model.botHasDescriptionPhoto,
                isTranslatable = model.isTranslatable, botHasDescriptionAnimation = model.botHasDescriptionAnimation,
                hasWelcomeMessages = model.hasWelcomeMessages, welcomeMessageCount = model.welcomeMessageCount,
                defaultDisableNotification = model.defaultDisableNotification,
                blockListState = model.blockListState, hasRevenueBalance = model.hasRevenueBalance, hasRevenueTotal = model.hasRevenueTotal,
                videoChatState = model.videoChatState, videoChatHasDefaultParticipant = model.videoChatHasDefaultParticipant,
                pendingJoinRequestCount = model.pendingJoinRequestCount, hasEmojiStatus = model.hasEmojiStatus,
                emojiStatusExpirationDate = model.emojiStatusExpirationDate, hasPaidInviteLink = model.hasPaidInviteLink,
                inviteLinkExpirationDate = model.inviteLinkExpirationDate, inviteLinkExpiredMemberCount = model.inviteLinkExpiredMemberCount,
                hasReplyKeyboard = model.hasReplyKeyboard, businessStartPageTitle = model.businessStartPageTitle,
                hasGiftColors = model.hasGiftColors, hasProfileAccentColor = model.hasProfileAccentColor,
                hasEmojiBackground = model.hasEmojiBackground, businessStartPageMessage = model.businessStartPageMessage,
                hasBusinessBotManageBar = model.hasBusinessBotManageBar, actionBarState = model.actionBarState,
                ratingProgressPercent = model.ratingProgressPercent, botCanSetVerificationDescription = model.botCanSetVerificationDescription,
                hasTextComposition = model.hasTextComposition, textCompositionFixText = model.textCompositionFixText,
                availableReactionsState = model.availableReactionsState, textCompositionAddEmojis = model.textCompositionAddEmojis,
                hasMessageSenderChoice = model.hasMessageSenderChoice, aiTranslateLanguage = model.aiTranslateLanguage,
                aiStyleName = model.aiStyleName, isReadOnlyGroup = model.isReadOnlyGroup,
                isTextOnlyGroup = model.isTextOnlyGroup, hasBusinessStartPage = model.hasBusinessStartPage,
                hasBusinessStartPageSticker = model.hasBusinessStartPageSticker,
                isReactionsOffGroup = model.isReactionsOffGroup, isLinkPreviewsOffGroup = model.isLinkPreviewsOffGroup,
                isPinningOffGroup = model.isPinningOffGroup, businessAwayOfflineOnly = model.businessAwayOfflineOnly,
                businessAwayScheduleCode = model.businessAwayScheduleCode, businessAwayRecipientsCode = model.businessAwayRecipientsCode,
                businessAwayNamedChats = model.businessAwayNamedChats, businessAwayCustomWindowDays = model.businessAwayCustomWindowDays,
                isInvitesOffGroup = model.isInvitesOffGroup, isOtherMessagesOffGroup = model.isOtherMessagesOffGroup,
                isPollsOffGroup = model.isPollsOffGroup, canEnablePaidMessages = model.canEnablePaidMessages,
                isInfoLockedGroup = model.isInfoLockedGroup, isTopicsLockedGroup = model.isTopicsLockedGroup,
                isTagEditableGroup = model.isTagEditableGroup, basicGroupCreatedByYou = model.basicGroupCreatedByYou,
                secretChatState = model.secretChatState, secretChatOrigin = model.secretChatOrigin, secretChatLayer = model.secretChatLayer,
                hasHiddenMembers = model.hasHiddenMembers, canHideMembers = model.canHideMembers, canSetLocation = model.canSetLocation,
                hasAggressiveAntiSpamEnabled = model.hasAggressiveAntiSpamEnabled, canGetRevenueStatistics = model.canGetRevenueStatistics,
                usesUnofficialApp = model.usesUnofficialApp, canToggleAggressiveAntiSpam = model.canToggleAggressiveAntiSpam,
                groupInCommonCount = model.groupInCommonCount, canGetStatistics = model.canGetStatistics, hasBusinessInfo = model.hasBusinessInfo,
                hasPinnedStories = model.hasPinnedStories, canSetStickerSet = model.canSetStickerSet, canEnablePaidReaction = model.canEnablePaidReaction,
                giftCount = model.giftCount, myBoostCount = model.myBoostCount, setChatBackground = model.setChatBackground,
                hasPostedToProfileStories = model.hasPostedToProfileStories, hasPersonalChat = model.hasPersonalChat,
                unrestrictBoostCount = model.unrestrictBoostCount, canSendGift = model.canSendGift, hasSharedTheme = model.hasSharedTheme,
                restrictedCount = model.restrictedCount, bannedCount = model.bannedCount, administratorCount = model.administratorCount,
                verificationWarningState = model.verificationWarningState, canHaveSponsoredMessages = model.canHaveSponsoredMessages,
                restrictionState = model.restrictionState, hasPaidMediaAllowed = model.hasPaidMediaAllowed, showsGiftButton = model.showsGiftButton,
                paidMessageStarCount = model.paidMessageStarCount, hasGuardBot = model.hasGuardBot, hasTonWalletCard = model.hasTonWalletCard,
                hasAutomaticTranslation = model.hasAutomaticTranslation, isInCommunity = model.isInCommunity, hasPersonalPhoto = model.hasPersonalPhoto,
                hasLinkedChat = model.hasLinkedChat, wasUpgradedFromBasicGroup = model.wasUpgradedFromBasicGroup, botVerified = model.botVerified,
                joinByRequest = model.joinByRequest, sponsoredMessagesEnabled = model.sponsoredMessagesEnabled, userRatingLevel = model.userRatingLevel,
                joinToSendMessages = model.joinToSendMessages, mainProfileTabState = model.mainProfileTabState, hasPublicPhoto = model.hasPublicPhoto,
                hasLocation = model.hasLocation, voiceNotesRestricted = model.voiceNotesRestricted, hasProfileAudio = model.hasProfileAudio,
                isDirectMessagesGroup = model.isDirectMessagesGroup, privateForwards = model.privateForwards, privateCalls = model.privateCalls,
                isBroadcastGroup = model.isBroadcastGroup, phonePrivacyException = model.phonePrivacyException, cannotBeCalled = model.cannotBeCalled,
                hasDirectMessagesGroup = model.hasDirectMessagesGroup, memberListUnavailable = model.memberListUnavailable,
                hasForumTabs = model.hasForumTabs, cannotBeReported = model.cannotBeReported, noVideoCalls = model.noVideoCalls,
                hasCustomEmojiStickerSet = model.hasCustomEmojiStickerSet, mentionAlertsOff = model.mentionAlertsOff, pinnedAlertsOff = model.pinnedAlertsOff,
                isAdministeredDirectMessagesGroup = model.isAdministeredDirectMessagesGroup, storiesMuted = model.storiesMuted,
                signMessages = model.signMessages, previewHidden = model.previewHidden, hasCustomSound = model.hasCustomSound,
                showMessageSender = model.showMessageSender, storyPosterHidden = model.storyPosterHidden, hasCustomStorySound = model.hasCustomStorySound,
                hasForumSidebar = model.hasForumSidebar, muteUntilEpochSeconds = model.muteUntilEpochSeconds,
                isSlowModeEnabled = model.isSlowModeEnabled, birthdateCode = model.birthdateCode, pendingRatingDate = model.pendingRatingDate,
                boostLevel = model.boostLevel, botHasManager = model.botHasManager, ratingAtMaximumLevel = model.ratingAtMaximumLevel,
                memberCount = model.memberCount, pendingRatingLevel = model.pendingRatingLevel, botHasMediaPreviews = model.botHasMediaPreviews,
                supergroupCreatedDate = model.supergroupCreatedDate, botCanManageEmojiStatus = model.botCanManageEmojiStatus,
                myRoleState = model.myRoleState, myMemberUntilDate = model.myMemberUntilDate, botHasMenuButton = model.botHasMenuButton,
                botGroupAdminRights = model.botGroupAdminRights, basicGroupState = model.basicGroupState, botHasAffiliateProgram = model.botHasAffiliateProgram,
                publicUsername = model.publicUsername, hasCollectibleUsername = model.hasCollectibleUsername, botPrivacyPolicyUrl = model.botPrivacyPolicyUrl,
                userLanguageCode = model.userLanguageCode, botInlinePlaceholder = model.botInlinePlaceholder, botCanVerifyAccounts = model.botCanVerifyAccounts,
                isCloseFriend = model.isCloseFriend, botChannelAdminRights = model.botChannelAdminRights, botCanEdit = model.botCanEdit,
                restrictsNewChats = model.restrictsNewChats, botShortDescription = model.botShortDescription, botCommandCount = model.botCommandCount,
                isSupport = model.isSupport, botCanJoinAttachmentMenu = model.botCanJoinAttachmentMenu, botDescription = model.botDescription,
                isMutualContact = model.isMutualContact, botHasTopicSidebar = model.botHasTopicSidebar, botActiveUserCount = model.botActiveUserCount,
                isContact = model.isContact, botCanManageBots = model.botCanManageBots, botHasTopics = model.botHasTopics,
                isInaccessibleUser = model.isInaccessibleUser, botAllowsTopicCreation = model.botAllowsTopicCreation, botIsGuard = model.botIsGuard,
                addedToAttachmentMenu = model.addedToAttachmentMenu, botSupportsGuestQueries = model.botSupportsGuestQueries,
                isDeletedAccount = model.isDeletedAccount, botCanJoinGroups = model.botCanJoinGroups,
                isVerified = model.isVerified, botReadsAllGroupMessages = model.botReadsAllGroupMessages, botConnectsToBusiness = model.botConnectsToBusiness,
                isBot = model.isBot, botNeedsLocation = model.botNeedsLocation, canGetStarRevenueStatistics = model.canGetStarRevenueStatistics,
            ).apply { messageSenderInfo = model.messageSenderInfo }
    }
}

/**
 * Snapshot of one message — the fields a conversation renders.
 * `mediaFilePath` round-trips so a picture downloaded in an earlier
 * session still shows after a restart instead of re-downloading:
 * TDLib's files dir is stable across restarts, and every place that
 * consumes the path re-validates it through
 * FallbackMediaResolver (a moved or deleted file degrades to the
 * old re-download behaviour). `formatting` is rebuilt live;
 * everything else round-trips.
 */
data class CachedMessage(
    val id: Long,
    val chatId: Long,
    val senderName: String,
    val text: String,
    val time: String,
    val isOutbound: Boolean,
    val status: MessageStatus,
    val mediaType: MediaType,
    val mediaCaption: String,
    val mediaFileId: Int,
    val durationSeconds: Int,
    val latitude: Double,
    val longitude: Double,
    val stickerEmoji: String,
    val isPremiumSticker: Boolean,
    val replyToMessageId: Long,
    val replyToPreview: String,
    val isEdited: Boolean,
    val isPinned: Boolean,
    val reactions: List<MessageReactionSummary>,
    val forwardedFrom: String,
    val pollQuestion: String,
    val pollOptions: List<PollOption>,
    val pollIsAnonymous: Boolean,
    val pollIsClosed: Boolean,
    val pollTotalVoters: Int,
    val pollIsQuiz: Boolean,
    val pollCorrectOptionIndex: Int,
    val pollExplanation: String,
    val pollAllowsMultipleAnswers: Boolean,
    val messageThreadId: Long,
    val selfDestructSeconds: Int,
    val transcript: String,
    val starCount: Long,
    val isPaidMediaLocked: Boolean,
    val mediaMimeType: String,
    val stickerFormat: String,
    val hasBotButtons: Boolean,
    val mediaFilePath: String? = null,
    val effectId: Long = 0L,
    val effectEmoji: String = "",
    val effectIsPremium: Boolean = false,
    val venueTitle: String = "",
    val venueAddress: String = "",
    val venueType: String = "",
    val canGetAddedReactions: Boolean = false,
    val hasSpoiler: Boolean = false,
    val senderUserId: Long = 0L,
    val isViewOnce: Boolean = false,
    val isExpiredMedia: Boolean = false,
    val dateSeconds: Int = 0,
    val pollMembersOnly: Boolean = false,
    val pollVoteRestriction: String = "",
    val pollCountryCodes: String = "",
    val pollAllowsRevoting: Boolean = false,
    val pollCanGetVoters: Boolean = false,
    val pollResultsHidden: Boolean = false,
    val pollCloseDate: Int = 0,
    val pollCanAddOption: Boolean = false,
    val pollDescription: String = "",
    val pollMediaKind: String = "",
    val locationAccuracyMeters: Double = 0.0,
    val videoStartTimestampSeconds: Int = 0,
    val voiceNoteListened: Boolean = false,
    val videoNoteViewed: Boolean = false,
    val videoSupportsStreaming: Boolean = false,
    val videoHasStickers: Boolean = false,
    val liveHeadingDegrees: Int = 0,
    val liveProximityRadiusMeters: Int = 0,
    val invoiceNeedShippingAddress: Boolean = false,
) {
    fun toModel(): MessageModel =
        MessageModel(
            id = id,
            chatId = chatId,
            senderName = senderName,
            text = text,
            time = time,
            isOutbound = isOutbound,
            status = status,
            mediaType = mediaType,
            mediaCaption = mediaCaption,
            mediaFileId = mediaFileId,
            durationSeconds = durationSeconds,
            latitude = latitude,
            longitude = longitude,
            stickerEmoji = stickerEmoji,
            isPremiumSticker = isPremiumSticker,
            replyToMessageId = replyToMessageId,
            replyToPreview = replyToPreview,
            isEdited = isEdited,
            isPinned = isPinned,
            reactions = reactions,
            canGetAddedReactions = canGetAddedReactions,
            forwardedFrom = forwardedFrom,
            pollQuestion = pollQuestion,
            pollOptions = pollOptions,
            pollIsAnonymous = pollIsAnonymous,
            pollIsClosed = pollIsClosed,
            pollTotalVoters = pollTotalVoters,
            pollIsQuiz = pollIsQuiz,
            pollCorrectOptionIndex = pollCorrectOptionIndex,
            pollExplanation = pollExplanation,
            pollAllowsMultipleAnswers = pollAllowsMultipleAnswers,
            messageThreadId = messageThreadId,
            selfDestructSeconds = selfDestructSeconds,
            transcript = transcript, videoNoteViewed = videoNoteViewed, videoSupportsStreaming = videoSupportsStreaming, videoHasStickers = videoHasStickers,
            starCount = starCount,
            isPaidMediaLocked = isPaidMediaLocked,
            mediaMimeType = mediaMimeType,
            stickerFormat = stickerFormat,
            hasBotButtons = hasBotButtons,
            mediaFilePath = mediaFilePath,
            effectId = effectId,
            effectEmoji = effectEmoji,
            effectIsPremium = effectIsPremium,
            venueTitle = venueTitle,
            venueAddress = venueAddress,
            venueType = venueType,
            hasSpoiler = hasSpoiler, liveHeadingDegrees = liveHeadingDegrees, liveProximityRadiusMeters = liveProximityRadiusMeters,
            invoiceNeedShippingAddress = invoiceNeedShippingAddress,
            senderUserId = senderUserId,
            isViewOnce = isViewOnce,
            isExpiredMedia = isExpiredMedia,
            dateSeconds = dateSeconds,
            pollMembersOnly = pollMembersOnly,
            pollVoteRestriction = pollVoteRestriction,
            pollCountryCodes = pollCountryCodes,
            pollAllowsRevoting = pollAllowsRevoting,
            pollCanGetVoters = pollCanGetVoters,
            pollResultsHidden = pollResultsHidden,
            pollCloseDate = pollCloseDate,
            pollCanAddOption = pollCanAddOption,
            pollDescription = pollDescription,
            pollMediaKind = pollMediaKind,
            locationAccuracyMeters = locationAccuracyMeters, videoStartTimestampSeconds = videoStartTimestampSeconds, voiceNoteListened = voiceNoteListened,
        )

    companion object {
        fun fromModel(model: MessageModel): CachedMessage =
            CachedMessage(
                id = model.id,
                chatId = model.chatId,
                senderName = model.senderName,
                text = model.text,
                time = model.time,
                isOutbound = model.isOutbound,
                status = model.status,
                mediaType = model.mediaType,
                mediaCaption = model.mediaCaption,
                mediaFileId = model.mediaFileId,
                durationSeconds = model.durationSeconds,
                latitude = model.latitude,
                longitude = model.longitude,
                stickerEmoji = model.stickerEmoji,
                isPremiumSticker = model.isPremiumSticker,
                replyToMessageId = model.replyToMessageId,
                replyToPreview = model.replyToPreview,
                isEdited = model.isEdited,
                isPinned = model.isPinned,
                reactions = model.reactions,
                forwardedFrom = model.forwardedFrom,
                pollQuestion = model.pollQuestion,
                pollOptions = model.pollOptions,
                pollIsAnonymous = model.pollIsAnonymous,
                pollIsClosed = model.pollIsClosed,
                pollTotalVoters = model.pollTotalVoters,
                pollIsQuiz = model.pollIsQuiz,
                pollCorrectOptionIndex = model.pollCorrectOptionIndex,
                pollExplanation = model.pollExplanation,
                pollAllowsMultipleAnswers = model.pollAllowsMultipleAnswers,
                messageThreadId = model.messageThreadId,
                selfDestructSeconds = model.selfDestructSeconds,
                transcript = model.transcript, voiceNoteListened = model.voiceNoteListened, videoNoteViewed = model.videoNoteViewed,
                videoSupportsStreaming = model.videoSupportsStreaming, videoHasStickers = model.videoHasStickers, liveHeadingDegrees = model.liveHeadingDegrees,
                starCount = model.starCount, liveProximityRadiusMeters = model.liveProximityRadiusMeters,
                invoiceNeedShippingAddress = model.invoiceNeedShippingAddress,
                isPaidMediaLocked = model.isPaidMediaLocked,
                mediaMimeType = model.mediaMimeType,
                stickerFormat = model.stickerFormat,
                hasBotButtons = model.hasBotButtons,
                mediaFilePath = model.mediaFilePath,
                effectId = model.effectId,
                effectEmoji = model.effectEmoji,
                effectIsPremium = model.effectIsPremium,
                venueTitle = model.venueTitle,
                venueAddress = model.venueAddress,
                venueType = model.venueType,
                canGetAddedReactions = model.canGetAddedReactions,
                hasSpoiler = model.hasSpoiler,
                senderUserId = model.senderUserId,
                isViewOnce = model.isViewOnce,
                isExpiredMedia = model.isExpiredMedia,
                dateSeconds = model.dateSeconds,
                pollMembersOnly = model.pollMembersOnly,
                pollVoteRestriction = model.pollVoteRestriction,
                pollCountryCodes = model.pollCountryCodes,
                pollAllowsRevoting = model.pollAllowsRevoting,
                pollCanGetVoters = model.pollCanGetVoters,
                pollResultsHidden = model.pollResultsHidden,
                pollCloseDate = model.pollCloseDate,
                pollCanAddOption = model.pollCanAddOption,
                pollDescription = model.pollDescription,
                pollMediaKind = model.pollMediaKind,
                locationAccuracyMeters = model.locationAccuracyMeters, videoStartTimestampSeconds = model.videoStartTimestampSeconds,
            )
    }
}

/** Minimal JSON string escaping (encode) shared by the codec below. */
internal fun jsonQuote(value: String): String {
    val out = StringBuilder(value.length + 2)
    appendJsonQuoted(out, value)
    return out.toString()
}

private fun appendJsonQuoted(
    out: Appendable,
    value: String,
) {
    out.append('"')
    for (i in 0 until value.length) {
        when (val ch = value[i]) {
            '"' -> out.append("\\\"")
            '\\' -> out.append("\\\\")
            '\n' -> out.append("\\n")
            '\r' -> out.append("\\r")
            '\t' -> out.append("\\t")
            '\b' -> out.append("\\b")
            '\u000C' -> out.append("\\f")
            else -> {
                if (ch.code < 0x20) {
                    out.append("\\u%04x".format(ch.code))
                } else {
                    out.append(ch)
                }
            }
        }
    }
    out.append('"')
}

/** Builds one flat JSON object into [out]; keys are written in call order. */
private class JsonObjectWriter(
    private val out: Appendable = StringBuilder(),
) {
    private var first = true

    init {
        out.append('{')
    }

    private fun separator() {
        if (first) {
            first = false
        } else {
            out.append(',')
        }
    }

    private fun writeKey(name: String) {
        separator()
        appendJsonQuoted(out, name)
        out.append(':')
    }

    fun stringField(
        name: String,
        value: String,
    ) {
        writeKey(name)
        appendJsonQuoted(out, value)
    }

    fun nonEmptyStringField(
        name: String,
        value: String,
    ) {
        if (value.isNotEmpty()) {
            stringField(name, value)
        }
    }

    fun nonBlankStringField(
        name: String,
        value: String?,
    ) {
        if (!value.isNullOrBlank()) {
            stringField(name, value)
        }
    }

    fun longField(
        name: String,
        value: Long,
    ) {
        writeKey(name)
        out.append(value.toString())
    }

    fun nonZeroLongField(
        name: String,
        value: Long,
    ) {
        if (value != 0L) {
            longField(name, value)
        }
    }

    fun intField(
        name: String,
        value: Int,
    ) {
        writeKey(name)
        out.append(value.toString())
    }

    fun nonZeroIntField(
        name: String,
        value: Int,
    ) {
        if (value != 0) {
            intField(name, value)
        }
    }

    fun doubleField(
        name: String,
        value: Double,
    ) {
        writeKey(name)
        out.append(value.toString())
    }

    fun booleanField(
        name: String,
        value: Boolean,
    ) {
        writeKey(name)
        out.append(if (value) "true" else "false")
    }

    fun trueBooleanField(
        name: String,
        value: Boolean,
    ) {
        if (value) {
            booleanField(name, true)
        }
    }

    fun stringListField(
        name: String,
        values: List<String>,
    ) {
        writeKey(name)
        out.append('[')
        for (i in values.indices) {
            if (i > 0) out.append(',')
            appendJsonQuoted(out, values[i])
        }
        out.append(']')
    }

    fun longListField(
        name: String,
        values: List<Long>,
    ) {
        writeKey(name)
        out.append('[')
        for (i in values.indices) {
            if (i > 0) out.append(',')
            out.append(values[i].toString())
        }
        out.append(']')
    }

    fun nonEmptyLongListField(
        name: String,
        values: List<Long>,
    ) {
        if (values.isNotEmpty()) {
            longListField(name, values)
        }
    }

    fun pollOptionsField(
        name: String,
        options: List<PollOption>,
    ) {
        writeKey(name)
        out.append('[')
        for (i in options.indices) {
            if (i > 0) out.append(',')
            val option = options[i]
            out.append("{\"text\":")
            appendJsonQuoted(out, option.text)
            out.append(",\"voterCount\":")
            out.append(option.voterCount.toString())
            out.append(",\"votePercentage\":")
            out.append(option.votePercentage.toString())
            out.append(",\"isChosen\":")
            out.append(if (option.isChosen) "true" else "false")
            if (option.id.isNotEmpty()) {
                out.append(",\"id\":")
                appendJsonQuoted(out, option.id)
            }
            if (option.authorUserId != 0L) {
                out.append(",\"authorUserId\":")
                out.append(option.authorUserId.toString())
            }
            if (option.additionDate > 0) {
                out.append(",\"additionDate\":")
                out.append(option.additionDate.toString())
            }
            if (option.recentVoterCount > 0) {
                out.append(",\"recentVoterCount\":")
                out.append(option.recentVoterCount.toString())
            }
            if (option.mediaKind.isNotEmpty()) {
                out.append(",\"mediaKind\":")
                appendJsonQuoted(out, option.mediaKind)
            }
            if (option.originalIndex >= 0 && option.originalIndex != i) {
                out.append(",\"originalIndex\":")
                out.append(option.originalIndex.toString())
            }
            out.append('}')
        }
        out.append(']')
    }

    fun reactionsField(
        name: String,
        reactions: List<MessageReactionSummary>,
    ) {
        writeKey(name)
        out.append('[')
        for (i in reactions.indices) {
            if (i > 0) out.append(',')
            val reaction = reactions[i]
            out.append("{\"key\":")
            appendJsonQuoted(out, reaction.key)
            out.append(",\"totalCount\":")
            out.append(reaction.totalCount.toString())
            out.append(",\"isChosen\":")
            out.append(if (reaction.isChosen) "true" else "false")
            out.append(",\"recentSenderIds\":[")
            for (sIdx in reaction.recentSenderIds.indices) {
                if (sIdx > 0) out.append(',')
                out.append(reaction.recentSenderIds[sIdx].toString())
            }
            out.append("]}")
        }
        out.append(']')
    }

    fun finish() {
        out.append('}')
    }

    fun build(): String {
        finish()
        return out.toString()
    }
}

/** Sentinel for "malformed JSON" inside [JsonParser] (distinct from JSON null). */
private object ParseFailed

private val CHAT_TYPE_NAMES: Array<String> = ChatType.values().map { it.name }.toTypedArray()

private const val KEY_INVALID = -1
private const val KEY_OTHER = 0
private const val KEY_ID = 1
private const val KEY_IS_PINNED = 2
private const val KEY_CHAT_TYPE = 3
private const val MAX_FAST_LONG_DIGITS = 18

/**
 * Minimal JSON parser: objects, arrays, strings, numbers, booleans,
 * null. Unknown keys are kept (callers ignore them) so a newer writer
 * stays readable by an older reader. Returns null on any malformed
 * input instead of throwing.
 */
private class JsonParser(
    private val text: String,
) {
    private var pos = 0
    private var scannedId = 0L
    private var scannedPinned = false
    private var scannedChatTypeValid = true

    fun scanPinnedChatId(): Long? {
        skipWhitespace()
        if (!consume('{')) return null
        skipWhitespace()
        if (consume('}')) return null
        scannedId = 0L
        scannedPinned = false
        scannedChatTypeValid = true
        while (true) {
            skipWhitespace()
            val keyKind = scanKeyKind()
            if (keyKind == KEY_INVALID) return null
            skipWhitespace()
            if (!consume(':')) return null
            skipWhitespace()
            if (!scanFieldValue(keyKind)) return null
            skipWhitespace()
            if (consume('}')) return if (scannedPinned && scannedChatTypeValid) scannedId else null
            if (!consume(',')) return null
        }
    }

    private fun scanFieldValue(keyKind: Int): Boolean =
        when (keyKind) {
            KEY_ID -> scanIdField()
            KEY_IS_PINNED -> scanIsPinnedField()
            KEY_CHAT_TYPE -> scanChatTypeField()
            else -> skipValue()
        }

    private fun scanKeyKind(): Int {
        val openPos = pos
        if (!consume('"')) return KEY_INVALID
        val contentStart = pos
        while (pos < text.length) {
            val ch = text[pos++]
            when {
                ch == '"' -> return classifyKeySlice(contentStart, pos - 1)
                ch == '\\' -> {
                    pos = openPos
                    val decoded = parseString() ?: return KEY_INVALID
                    return classifyKey(decoded)
                }
                ch.code < 0x20 -> return KEY_INVALID
            }
        }
        return KEY_INVALID
    }

    private fun classifyKeySlice(
        start: Int,
        end: Int,
    ): Int {
        val len = end - start
        return when {
            len == 2 && text.regionMatches(start, "id", 0, 2) -> KEY_ID
            len == 8 && text.regionMatches(start, "isPinned", 0, 8) -> KEY_IS_PINNED
            len == 8 && text.regionMatches(start, "chatType", 0, 8) -> KEY_CHAT_TYPE
            else -> KEY_OTHER
        }
    }

    private fun classifyKey(key: String): Int =
        when (key) {
            "id" -> KEY_ID
            "isPinned" -> KEY_IS_PINNED
            "chatType" -> KEY_CHAT_TYPE
            else -> KEY_OTHER
        }

    private fun scanIdField(): Boolean {
        if (pos < text.length && (text[pos] == '-' || text[pos] in '0'..'9')) {
            val parsed = parseLongValue() ?: return false
            scannedId = parsed
            return true
        }
        if (!skipValue()) return false
        scannedId = 0L
        return true
    }

    private fun parseLongValue(): Long? {
        val start = pos
        val negative = consume('-')
        val digitsStart = pos
        var acc = 0L
        while (pos < text.length && text[pos] in '0'..'9') {
            acc = acc * 10L + (text[pos] - '0')
            pos++
        }
        val digitCount = pos - digitsStart
        if (digitCount == 0) return null
        if (digitCount <= MAX_FAST_LONG_DIGITS && (pos >= text.length || !isNumberChar(text[pos]))) {
            return if (negative) -acc else acc
        }
        pos = start
        return parseNumber()?.toLong()
    }

    private fun scanIsPinnedField(): Boolean {
        if (pos < text.length && text[pos] == 't') {
            if (!consumeLiteral("true")) return false
            scannedPinned = true
            return true
        }
        if (pos < text.length && text[pos] == 'f') {
            if (!consumeLiteral("false")) return false
            scannedPinned = false
            return true
        }
        if (!skipValue()) return false
        scannedPinned = false
        return true
    }

    private fun scanChatTypeField(): Boolean {
        if (pos < text.length && text[pos] == '"') {
            return scanChatTypeString()
        }
        if (!skipValue()) return false
        scannedChatTypeValid = true
        return true
    }

    private fun scanChatTypeString(): Boolean {
        val openPos = pos
        if (!consume('"')) return false
        val contentStart = pos
        while (pos < text.length) {
            val ch = text[pos++]
            when {
                ch == '"' -> {
                    scannedChatTypeValid = isValidChatTypeSlice(contentStart, pos - 1)
                    return true
                }
                ch == '\\' -> {
                    pos = openPos
                    val decoded = parseString() ?: return false
                    scannedChatTypeValid = CHAT_TYPE_NAMES.any { it == decoded }
                    return true
                }
                ch.code < 0x20 -> return false
            }
        }
        return false
    }

    private fun isValidChatTypeSlice(
        start: Int,
        end: Int,
    ): Boolean {
        val len = end - start
        for (name in CHAT_TYPE_NAMES) {
            if (name.length == len && text.regionMatches(start, name, 0, len)) {
                return true
            }
        }
        return false
    }

    private fun skipValue(): Boolean {
        skipWhitespace()
        if (pos >= text.length) return false
        return when (text[pos]) {
            '"' -> skipString()
            '{' -> skipObject()
            '[' -> skipArray()
            't' -> consumeLiteral("true")
            'f' -> consumeLiteral("false")
            'n' -> consumeLiteral("null")
            '-', in '0'..'9' -> skipNumber()
            else -> false
        }
    }

    private fun skipObject(): Boolean {
        if (!consume('{')) return false
        skipWhitespace()
        if (consume('}')) return true
        while (true) {
            skipWhitespace()
            if (!skipString()) return false
            skipWhitespace()
            if (!consume(':')) return false
            if (!skipValue()) return false
            skipWhitespace()
            if (consume('}')) return true
            if (!consume(',')) return false
        }
    }

    private fun skipArray(): Boolean {
        if (!consume('[')) return false
        skipWhitespace()
        if (consume(']')) return true
        while (true) {
            if (!skipValue()) return false
            skipWhitespace()
            if (consume(']')) return true
            if (!consume(',')) return false
        }
    }

    private fun skipString(): Boolean {
        if (!consume('"')) return false
        while (pos < text.length) {
            val ch = text[pos++]
            when {
                ch == '"' -> return true
                ch == '\\' -> if (!skipEscape()) return false
                ch.code < 0x20 -> return false
            }
        }
        return false
    }

    private fun skipEscape(): Boolean {
        if (pos >= text.length) return false
        return when (text[pos++]) {
            '"', '\\', '/', 'b', 'f', 'n', 'r', 't' -> true
            'u' -> skipUnicodeEscape()
            else -> false
        }
    }

    private fun skipUnicodeEscape(): Boolean {
        if (pos + 4 > text.length) return false
        for (i in 0 until 4) {
            if (!isHexDigit(text[pos + i])) return false
        }
        pos += 4
        return true
    }

    private fun isHexDigit(ch: Char): Boolean = ch in '0'..'9' || ch in 'a'..'f' || ch in 'A'..'F'

    private fun skipNumber(): Boolean {
        val start = pos
        consume('-')
        val digitsStart = pos
        while (pos < text.length && text[pos] in '0'..'9') {
            pos++
        }
        if (pos > digitsStart && (pos >= text.length || !isNumberChar(text[pos]))) {
            return true
        }
        pos = start
        return parseNumber() != null
    }

    private fun consumeLiteral(word: String): Boolean {
        if (text.startsWith(word, pos)) {
            pos += word.length
            return true
        }
        return false
    }

    fun parseObject(): Map<String, Any?>? {
        skipWhitespace()
        if (!consume('{')) return null
        val result = linkedMapOf<String, Any?>()
        skipWhitespace()
        if (consume('}')) return result
        while (true) {
            skipWhitespace()
            val key = parseString() ?: return null
            skipWhitespace()
            if (!consume(':')) return null
            val value = parseValue()
            if (value === ParseFailed) return null
            result[key] = value
            skipWhitespace()
            if (consume('}')) return result
            if (!consume(',')) return null
        }
    }

    /**
     * One parsed value, or [ParseFailed] when the input is malformed.
     * A JSON `null` is a real value (Kotlin null), not a failure — the
     * sentinel keeps the two apart.
     */
    private fun parseValue(): Any? {
        skipWhitespace()
        if (pos >= text.length) return ParseFailed
        return when (text[pos]) {
            '"' -> parseString() ?: ParseFailed
            '{' -> parseObject() ?: ParseFailed
            '[' -> parseArray() ?: ParseFailed
            't' -> parseLiteral("true", true)
            'f' -> parseLiteral("false", false)
            'n' -> parseLiteral("null", null)
            '-', in '0'..'9' -> parseNumber() ?: ParseFailed
            else -> ParseFailed
        }
    }

    private fun parseArray(): List<Any?>? {
        if (!consume('[')) return null
        val result = mutableListOf<Any?>()
        skipWhitespace()
        if (consume(']')) return result
        while (true) {
            val value = parseValue()
            if (value === ParseFailed) return null
            result.add(value)
            skipWhitespace()
            if (consume(']')) return result
            if (!consume(',')) return null
        }
    }

    private fun parseLiteral(
        word: String,
        value: Any?,
    ): Any? {
        if (text.startsWith(word, pos)) {
            pos += word.length
            return value
        }
        return ParseFailed
    }

    private fun parseNumber(): Number? {
        val start = pos
        if (pos < text.length && text[pos] == '-') pos++
        while (pos < text.length && isNumberChar(text[pos])) {
            pos++
        }
        val raw = text.substring(start, pos)
        if (raw.isEmpty() || raw == "-") return null
        return if (raw.contains('.') || raw.contains('e') || raw.contains('E')) {
            raw.toDoubleOrNull() ?: return null
        } else {
            raw.toLongOrNull() ?: raw.toDoubleOrNull() ?: return null
        }
    }

    private fun isNumberChar(ch: Char): Boolean = ch in '0'..'9' || ch == '.' || ch == 'e' || ch == 'E' || ch == '+' || ch == '-'

    private fun parseString(): String? {
        if (!consume('"')) return null
        val out = StringBuilder()
        while (pos < text.length) {
            val ch = text[pos++]
            when (ch) {
                '"' -> return out.toString()
                '\\' -> {
                    if (!appendEscape(out)) return null
                }
                else -> {
                    if (ch.code < 0x20) return null
                    out.append(ch)
                }
            }
        }
        return null
    }

    /** Consume one `\x` escape after the backslash and append its char. False when malformed. */
    private fun appendEscape(out: StringBuilder): Boolean {
        if (pos >= text.length) return false
        when (val esc = text[pos++]) {
            '"' -> out.append('"')
            '\\' -> out.append('\\')
            '/' -> out.append('/')
            'b' -> out.append('\b')
            'f' -> out.append('\u000C')
            'n' -> out.append('\n')
            'r' -> out.append('\r')
            't' -> out.append('\t')
            'u' -> {
                if (pos + 4 > text.length) return false
                val hex = text.substring(pos, pos + 4)
                val code = hex.toIntOrNull(16) ?: return false
                pos += 4
                out.append(code.toChar())
            }
            else -> return false
        }
        return true
    }

    private fun skipWhitespace() {
        while (pos < text.length && text[pos] in " \t\n\r") pos++
    }

    private fun consume(expected: Char): Boolean {
        if (pos < text.length && text[pos] == expected) {
            pos++
            return true
        }
        return false
    }
}

private fun fieldString(
    fields: Map<String, Any?>,
    name: String,
    default: String,
): String = fields[name] as? String ?: default

private fun fieldLong(
    fields: Map<String, Any?>,
    name: String,
    default: Long,
): Long = (fields[name] as? Number)?.toLong() ?: default

private fun fieldInt(
    fields: Map<String, Any?>,
    name: String,
    default: Int,
): Int = (fields[name] as? Number)?.toInt() ?: default

private fun fieldDouble(
    fields: Map<String, Any?>,
    name: String,
    default: Double,
): Double = (fields[name] as? Number)?.toDouble() ?: default

private fun fieldBoolean(
    fields: Map<String, Any?>,
    name: String,
    default: Boolean,
): Boolean = fields[name] as? Boolean ?: default

private fun fieldStringList(
    fields: Map<String, Any?>,
    name: String,
): List<String> = (fields[name] as? List<*>)?.filterIsInstance<String>() ?: emptyList()

private fun fieldLongList(
    fields: Map<String, Any?>,
    name: String,
): List<Long> = (fields[name] as? List<*>)?.mapNotNull { (it as? Number)?.toLong() } ?: emptyList()

private fun fieldReactions(
    fields: Map<String, Any?>,
    name: String,
): List<MessageReactionSummary> {
    val raw = fields[name] as? List<*> ?: return emptyList()
    return raw.mapNotNull { item ->
        when (item) {
            is Map<*, *> -> {
                val key = (item["key"] as? String).orEmpty()
                if (key.isBlank()) {
                    null
                } else {
                    val count = ((item["totalCount"] as? Number)?.toInt() ?: 1).coerceAtLeast(1)
                    val chosen = item["isChosen"] as? Boolean ?: false
                    val senders =
                        (item["recentSenderIds"] as? List<*>)
                            ?.mapNotNull { (it as? Number)?.toLong() }
                            ?: emptyList()
                    MessageReactionSummary(
                        key = key,
                        totalCount = count,
                        isChosen = chosen,
                        recentSenderIds = senders,
                    )
                }
            }
            is String -> {
                if (item.isBlank()) {
                    null
                } else {
                    MessageReactionSummary(
                        key = item,
                        totalCount = 1,
                        isChosen = false,
                        recentSenderIds = emptyList(),
                    )
                }
            }
            else -> null
        }
    }
}

private fun fieldPollOptions(
    fields: Map<String, Any?>,
    name: String,
): List<PollOption> {
    val raw = fields[name] as? List<*> ?: return emptyList()
    return raw.mapNotNull { item ->
        val obj = item as? Map<*, *> ?: return@mapNotNull null

        @Suppress("UNCHECKED_CAST")
        val typed = obj as Map<String, Any?>
        PollOption(
            text = fieldString(typed, "text", ""),
            voterCount = fieldInt(typed, "voterCount", 0),
            votePercentage = fieldInt(typed, "votePercentage", 0),
            isChosen = fieldBoolean(typed, "isChosen", false),
            id = fieldString(typed, "id", ""),
            authorUserId = fieldLong(typed, "authorUserId", 0L),
            additionDate = fieldInt(typed, "additionDate", 0),
            recentVoterCount = fieldInt(typed, "recentVoterCount", 0),
            mediaKind = fieldString(typed, "mediaKind", ""),
            originalIndex = fieldInt(typed, "originalIndex", -1),
        )
    }
}

/** Encode/decode for one-line JSON snapshots. Decode returns null on malformed input. */
object ChatCacheCodec {
    fun encodeChat(chat: CachedChat): String {
        val sb = StringBuilder(256)
        encodeChatTo(chat, sb)
        return sb.toString()
    }

    fun encodeChatTo(
        chat: CachedChat,
        out: Appendable,
    ) {
        val w = JsonObjectWriter(out)
        w.longField("id", chat.id)
        w.stringField("title", chat.title)
        w.stringField("lastMessage", chat.lastMessage)
        w.stringField("time", chat.time)
        w.nonZeroIntField("unreadCount", chat.unreadCount)
        writeOptionalChatMetadata(w, chat)
        w.trueBooleanField("hasCollectibleUsername", chat.hasCollectibleUsername)
        w.trueBooleanField("hasDisabledUsername", chat.hasDisabledUsername)
        w.trueBooleanField("hasSecondaryUsername", chat.hasSecondaryUsername)
        w.trueBooleanField("hasBotVerificationIcon", chat.hasBotVerificationIcon)
        w.nonZeroLongField("incomingPaidMessageStarCount", chat.incomingPaidMessageStarCount)
        writePermissionFlags(w, chat)
        w.stringField("chatType", chat.chatType.name)
        w.stringField("avatarLetters", chat.avatarLetters)
        w.trueBooleanField("isPinned", chat.isPinned)
        w.nonZeroIntField("avatarFileId", chat.avatarFileId)
        w.trueBooleanField("isMuted", chat.isMuted)
        w.nonEmptyStringField("draftText", chat.draftText)
        w.nonEmptyLongListField("pinnedMessageIds", chat.pinnedMessageIds)
        w.trueBooleanField("isArchived", chat.isArchived)
        w.nonEmptyStringField("folderName", chat.folderName)
        w.nonZeroLongField("order", chat.order)
        w.nonZeroLongField("lastMessageDate", chat.lastMessageDate)
        w.nonZeroLongField("lastMessageId", chat.lastMessageId)
        w.trueBooleanField("isMarkedUnread", chat.isMarkedUnread)
        w.trueBooleanField("memberListUnavailable", chat.memberListUnavailable)
        w.trueBooleanField("cannotBeReported", chat.cannotBeReported)
        w.trueBooleanField("noVideoCalls", chat.noVideoCalls)
        w.trueBooleanField("hasProfileAudio", chat.hasProfileAudio)
        w.trueBooleanField("hasTonWalletCard", chat.hasTonWalletCard)
        w.trueBooleanField("hasBusinessInfo", chat.hasBusinessInfo)
        w.trueBooleanField("hasBusinessStartPage", chat.hasBusinessStartPage)
        w.trueBooleanField("hasBusinessOpeningHours", chat.hasBusinessOpeningHours)
        w.trueBooleanField("hasBusinessLocation", chat.hasBusinessLocation)
        w.trueBooleanField("hasBusinessGreetingMessage", chat.hasBusinessGreetingMessage)
        w.trueBooleanField("hasPublicPhoto", chat.hasPublicPhoto)
        w.trueBooleanField("hasPersonalPhoto", chat.hasPersonalPhoto)
        w.trueBooleanField("showsGiftButton", chat.showsGiftButton)
        w.trueBooleanField("botReadsAllGroupMessages", chat.botReadsAllGroupMessages)
        w.trueBooleanField("botCanJoinGroups", chat.botCanJoinGroups)
        w.trueBooleanField("botNeedsLocation", chat.botNeedsLocation)
        w.trueBooleanField("botConnectsToBusiness", chat.botConnectsToBusiness)
        w.trueBooleanField("botCanManageBots", chat.botCanManageBots)
        w.trueBooleanField("botHasTopics", chat.botHasTopics)
        w.trueBooleanField("botAllowsTopicCreation", chat.botAllowsTopicCreation)
        w.trueBooleanField("botIsGuard", chat.botIsGuard)
        w.trueBooleanField("botSupportsGuestQueries", chat.botSupportsGuestQueries)
        w.trueBooleanField("botCanJoinAttachmentMenu", chat.botCanJoinAttachmentMenu)
        w.trueBooleanField("botHasTopicSidebar", chat.botHasTopicSidebar)
        w.nonZeroIntField("botActiveUserCount", chat.botActiveUserCount.coerceAtLeast(0))
        w.nonEmptyStringField("botInlinePlaceholder", chat.botInlinePlaceholder.trim())
        w.nonEmptyStringField("botPrivacyPolicyUrl", chat.botPrivacyPolicyUrl.trim())
        w.trueBooleanField("botHasManager", chat.botHasManager)
        w.trueBooleanField("botHasMediaPreviews", chat.botHasMediaPreviews)
        w.trueBooleanField("botCanManageEmojiStatus", chat.botCanManageEmojiStatus)
        w.trueBooleanField("botHasMenuButton", chat.botHasMenuButton)
        w.trueBooleanField("botHasAffiliateProgram", chat.botHasAffiliateProgram)
        w.trueBooleanField("botCanVerifyAccounts", chat.botCanVerifyAccounts)
        w.trueBooleanField("botGroupAdminRights", chat.botGroupAdminRights)
        w.trueBooleanField("botChannelAdminRights", chat.botChannelAdminRights)
        w.trueBooleanField("botCanEdit", chat.botCanEdit)
        w.nonEmptyStringField("botShortDescription", chat.botShortDescription.trim())
        w.nonZeroIntField("botCommandCount", chat.botCommandCount.coerceAtLeast(0))
        w.nonEmptyStringField("botDescription", chat.botDescription.trim())
        w.trueBooleanField("botHasDescriptionPhoto", chat.botHasDescriptionPhoto)
        w.trueBooleanField("botHasDescriptionAnimation", chat.botHasDescriptionAnimation)
        w.trueBooleanField("botRevenueStatistics", chat.botRevenueStatistics)
        w.trueBooleanField("botHasWebAppColors", chat.botHasWebAppColors)
        w.trueBooleanField("hasAnimatedChatPhoto", chat.hasAnimatedChatPhoto)
        w.trueBooleanField("photoByYou", chat.photoByYou)
        w.trueBooleanField("businessBotPaused", chat.businessBotPaused)
        w.trueBooleanField("businessBotCannotReply", chat.businessBotCannotReply)
        w.trueBooleanField("textCompositionFixText", chat.textCompositionFixText)
        w.trueBooleanField("textCompositionAddEmojis", chat.textCompositionAddEmojis)
        w.nonEmptyStringField("aiTranslateLanguage", chat.aiTranslateLanguage.trim())
        w.nonEmptyStringField("aiStyleName", chat.aiStyleName.trim())
        w.nonZeroIntField("userRatingLevel", chat.userRatingLevel)
        w.trueBooleanField("ratingAtMaximumLevel", chat.ratingAtMaximumLevel)
        w.nonZeroIntField("pendingRatingLevel", chat.pendingRatingLevel.coerceAtLeast(0))
        w.nonZeroIntField("pendingRatingDate", chat.pendingRatingDate.coerceAtLeast(0))
        w.trueBooleanField("hasUserNote", chat.hasUserNote)
        w.trueBooleanField("hasCustomEmojiStickerSet", chat.hasCustomEmojiStickerSet)
        w.trueBooleanField("mentionAlertsOff", chat.mentionAlertsOff)
        w.trueBooleanField("pinnedAlertsOff", chat.pinnedAlertsOff)
        w.trueBooleanField("storiesMuted", chat.storiesMuted)
        w.trueBooleanField("previewHidden", chat.previewHidden)
        w.trueBooleanField("storyPosterHidden", chat.storyPosterHidden)
        w.trueBooleanField("hasCustomStorySound", chat.hasCustomStorySound)
        w.trueBooleanField("hasCustomSound", chat.hasCustomSound)
        w.nonZeroLongField("muteUntilEpochSeconds", chat.muteUntilEpochSeconds)
        w.nonZeroIntField("birthdateCode", chat.birthdateCode)
        w.nonBlankStringField("avatarPath", chat.avatarPath)
        if (chat.folderPositions.isNotEmpty()) {
            w.stringListField("folderPositions", ChatFolderPolicy.encodeFolderPositions(chat.folderPositions))
        }
        w.finish()
    }

    private fun writeOptionalChatMetadata(
        w: JsonObjectWriter,
        chat: CachedChat,
    ) {
        w.nonZeroIntField("unreadMentionCount", chat.unreadMentionCount)
        w.nonZeroIntField("unreadReactionCount", chat.unreadReactionCount)
        w.nonZeroIntField("unreadPollVoteCount", chat.unreadPollVoteCount)
        w.trueBooleanField("hasScheduledMessages", chat.hasScheduledMessages)
        w.trueBooleanField("hasProtectedContent", chat.hasProtectedContent)
        w.trueBooleanField("viewAsTopics", chat.viewAsTopics)
        w.trueBooleanField("isTranslatable", chat.isTranslatable)
        w.trueBooleanField("hasWelcomeMessages", chat.hasWelcomeMessages)
        w.trueBooleanField("defaultDisableNotification", chat.defaultDisableNotification)
        w.nonZeroIntField("blockListState", chat.blockListState)
        w.nonZeroIntField("videoChatState", chat.videoChatState)
        w.trueBooleanField("videoChatHasDefaultParticipant", chat.videoChatHasDefaultParticipant)
        w.nonZeroIntField("pendingJoinRequestCount", chat.pendingJoinRequestCount)
        w.trueBooleanField("hasEmojiStatus", chat.hasEmojiStatus)
        w.trueBooleanField("hasReplyKeyboard", chat.hasReplyKeyboard)
        w.trueBooleanField("hasGiftColors", chat.hasGiftColors)
        w.trueBooleanField("hasEmojiBackground", chat.hasEmojiBackground)
        w.trueBooleanField("hasProfileAccentColor", chat.hasProfileAccentColor)
        w.trueBooleanField("hasBusinessBotManageBar", chat.hasBusinessBotManageBar)
        w.nonZeroIntField("actionBarState", chat.actionBarState)
        w.trueBooleanField("hasTextComposition", chat.hasTextComposition)
        w.nonZeroIntField("availableReactionsState", chat.availableReactionsState)
        w.trueBooleanField("hasMessageSenderChoice", chat.hasMessageSenderChoice)
        w.nonZeroIntField("secretChatState", chat.secretChatState)
        w.nonZeroIntField("secretChatOrigin", chat.secretChatOrigin)
        w.nonZeroIntField("secretChatLayer", chat.secretChatLayer.coerceAtLeast(0))
        w.trueBooleanField("hasHiddenMembers", chat.hasHiddenMembers)
        w.trueBooleanField("hasAggressiveAntiSpamEnabled", chat.hasAggressiveAntiSpamEnabled)
        w.trueBooleanField("usesUnofficialApp", chat.usesUnofficialApp)
        w.nonZeroIntField("groupInCommonCount", chat.groupInCommonCount)
        w.trueBooleanField("hasPinnedStories", chat.hasPinnedStories)
        w.nonZeroIntField("giftCount", chat.giftCount)
        w.nonZeroIntField("myBoostCount", chat.myBoostCount)
        w.trueBooleanField("hasPostedToProfileStories", chat.hasPostedToProfileStories)
        w.nonZeroIntField("unrestrictBoostCount", chat.unrestrictBoostCount)
        w.nonZeroIntField("restrictedCount", chat.restrictedCount)
        w.nonZeroIntField("bannedCount", chat.bannedCount)
        w.nonZeroIntField("administratorCount", chat.administratorCount)
        w.trueBooleanField("canSendGift", chat.canSendGift)
        w.trueBooleanField("canHaveSponsoredMessages", chat.canHaveSponsoredMessages)
        w.trueBooleanField("hasPaidMediaAllowed", chat.hasPaidMediaAllowed)
        w.trueBooleanField("hasGuardBot", chat.hasGuardBot)
        w.trueBooleanField("isInCommunity", chat.isInCommunity)
        w.trueBooleanField("wasUpgradedFromBasicGroup", chat.wasUpgradedFromBasicGroup)
        w.trueBooleanField("canHideMembers", chat.canHideMembers)
        w.trueBooleanField("canSetLocation", chat.canSetLocation)
        w.trueBooleanField("canSetStickerSet", chat.canSetStickerSet)
        w.trueBooleanField("canToggleAggressiveAntiSpam", chat.canToggleAggressiveAntiSpam)
        w.trueBooleanField("canGetStatistics", chat.canGetStatistics)
        w.trueBooleanField("canGetRevenueStatistics", chat.canGetRevenueStatistics)
        w.trueBooleanField("canGetStarRevenueStatistics", chat.canGetStarRevenueStatistics)
        w.trueBooleanField("canEnablePaidReaction", chat.canEnablePaidReaction)
        w.trueBooleanField("setChatBackground", chat.setChatBackground)
        w.trueBooleanField("hasPersonalChat", chat.hasPersonalChat)
        w.trueBooleanField("hasSharedTheme", chat.hasSharedTheme)
        w.trueBooleanField("botVerified", chat.botVerified)
        w.trueBooleanField("sponsoredMessagesEnabled", chat.sponsoredMessagesEnabled)
        w.trueBooleanField("voiceNotesRestricted", chat.voiceNotesRestricted)
        w.trueBooleanField("privateForwards", chat.privateForwards)
        w.trueBooleanField("privateCalls", chat.privateCalls)
        w.trueBooleanField("phonePrivacyException", chat.phonePrivacyException)
        w.trueBooleanField("cannotBeCalled", chat.cannotBeCalled)
        w.nonZeroIntField("mainProfileTabState", chat.mainProfileTabState)
        w.nonZeroIntField("verificationWarningState", chat.verificationWarningState)
        w.nonZeroIntField("restrictionState", chat.restrictionState)
        w.nonZeroLongField("paidMessageStarCount", chat.paidMessageStarCount)
        w.trueBooleanField("hasAutomaticTranslation", chat.hasAutomaticTranslation)
        w.trueBooleanField("hasLinkedChat", chat.hasLinkedChat)
        w.trueBooleanField("joinByRequest", chat.joinByRequest)
        w.trueBooleanField("joinToSendMessages", chat.joinToSendMessages)
        w.trueBooleanField("hasLocation", chat.hasLocation)
        w.trueBooleanField("isDirectMessagesGroup", chat.isDirectMessagesGroup)
        w.trueBooleanField("isBroadcastGroup", chat.isBroadcastGroup)
        w.trueBooleanField("hasDirectMessagesGroup", chat.hasDirectMessagesGroup)
        w.trueBooleanField("hasForumTabs", chat.hasForumTabs)
        w.trueBooleanField("isAdministeredDirectMessagesGroup", chat.isAdministeredDirectMessagesGroup)
        w.trueBooleanField("signMessages", chat.signMessages)
        w.trueBooleanField("showMessageSender", chat.showMessageSender)
        w.trueBooleanField("hasForumSidebar", chat.hasForumSidebar)
        w.trueBooleanField("isSlowModeEnabled", chat.isSlowModeEnabled)
        w.nonZeroIntField("boostLevel", chat.boostLevel)
        w.nonZeroIntField("memberCount", chat.memberCount)
        w.nonZeroIntField("supergroupCreatedDate", chat.supergroupCreatedDate)
        w.nonZeroIntField("myRoleState", chat.myRoleState)
        w.nonZeroIntField("basicGroupState", chat.basicGroupState)
        w.nonEmptyStringField("publicUsername", chat.publicUsername)
        w.nonEmptyStringField("userLanguageCode", chat.userLanguageCode)
        w.trueBooleanField("isCloseFriend", chat.isCloseFriend)
        w.trueBooleanField("restrictsNewChats", chat.restrictsNewChats)
        w.trueBooleanField("isSupport", chat.isSupport)
        w.trueBooleanField("isMutualContact", chat.isMutualContact)
        w.trueBooleanField("isContact", chat.isContact)
        w.trueBooleanField("isInaccessibleUser", chat.isInaccessibleUser)
        w.trueBooleanField("addedToAttachmentMenu", chat.addedToAttachmentMenu)
        w.trueBooleanField("isDeletedAccount", chat.isDeletedAccount)
        w.trueBooleanField("isVerified", chat.isVerified)
        w.trueBooleanField("isBot", chat.isBot)
    }

    private fun writePermissionFlags(
        w: JsonObjectWriter,
        chat: CachedChat,
    ) {
        // Slice 509: here, not encodeChatTo (detekt LongMethod budget).
        w.nonZeroIntField("myMemberUntilDate", chat.myMemberUntilDate)
        w.trueBooleanField("hasBusinessStartPageSticker", chat.hasBusinessStartPageSticker)
        // Slice 510: here for the same ceiling; empty omitted.
        w.nonEmptyStringField("businessOpeningHoursTimeZoneId", chat.businessOpeningHoursTimeZoneId.trim())
        // Slice 511: here for the same ceiling; false omitted.
        w.trueBooleanField("botCanSetVerificationDescription", chat.botCanSetVerificationDescription)
        w.nonZeroIntField("businessGreetingInactivityDays", chat.businessGreetingInactivityDays.coerceAtLeast(0))
        w.trueBooleanField("isReadOnlyGroup", chat.isReadOnlyGroup)
        w.trueBooleanField("isTextOnlyGroup", chat.isTextOnlyGroup)
        w.trueBooleanField("isReactionsOffGroup", chat.isReactionsOffGroup)
        w.trueBooleanField("isLinkPreviewsOffGroup", chat.isLinkPreviewsOffGroup)
        w.trueBooleanField("isPinningOffGroup", chat.isPinningOffGroup)
        w.trueBooleanField("isInvitesOffGroup", chat.isInvitesOffGroup)
        w.trueBooleanField("isOtherMessagesOffGroup", chat.isOtherMessagesOffGroup)
        w.trueBooleanField("isPollsOffGroup", chat.isPollsOffGroup)
        w.trueBooleanField("isInfoLockedGroup", chat.isInfoLockedGroup)
        w.trueBooleanField("isTopicsLockedGroup", chat.isTopicsLockedGroup)
        w.trueBooleanField("isTagEditableGroup", chat.isTagEditableGroup)
        w.trueBooleanField("canEnablePaidMessages", chat.canEnablePaidMessages)
        w.trueBooleanField("historyVisibleToNewMembers", chat.historyVisibleToNewMembers)
        w.trueBooleanField("hasGroupStickerSet", chat.hasGroupStickerSet)
        // Slice 477: here because encodeChatTo is at the detekt LongMethod ceiling.
        w.trueBooleanField("hasBusinessAwayMessage", chat.hasBusinessAwayMessage)
        // Slice 478: here for the same LongMethod ceiling; 0 omitted.
        w.nonZeroIntField("acceptedGiftTypeMask", chat.acceptedGiftTypeMask)
        // Slice 479: here for the same LongMethod ceiling; 0 omitted.
        w.nonZeroIntField("emojiStatusExpirationDate", chat.emojiStatusExpirationDate)
        w.trueBooleanField("hasPrimaryInviteLink", chat.hasPrimaryInviteLink)
        // Slice 512: here for the same ceiling; false omitted.
        w.trueBooleanField("hasPaidInviteLink", chat.hasPaidInviteLink)
        // Slice 513: here for the same ceiling; 0 omitted.
        w.nonZeroIntField("inviteLinkExpirationDate", chat.inviteLinkExpirationDate)
        // Slice 515: here for the same ceiling; 0 omitted.
        w.nonZeroIntField("inviteLinkExpiredMemberCount", chat.inviteLinkExpiredMemberCount)
        // Slices 484-486: here for the same ceiling; false/0 omitted.
        w.trueBooleanField("isHiddenInCommunity", chat.isHiddenInCommunity)
        w.trueBooleanField("communityHistoryHidden", chat.communityHistoryHidden)
        w.nonZeroIntField("communityAddChatRequestCount", chat.communityAddChatRequestCount)
        // Slice 487: here for the same ceiling; false omitted.
        w.trueBooleanField("revenueWithdrawalEnabled", chat.revenueWithdrawalEnabled)
        w.trueBooleanField("hasAvailableRevenue", chat.hasAvailableRevenue)
        w.trueBooleanField("hasRevenueBalance", chat.hasRevenueBalance)
        w.trueBooleanField("hasRevenueTotal", chat.hasRevenueTotal)
        // Slice 491: here for the same ceiling; 0 omitted.
        w.nonZeroIntField("welcomeMessageCount", chat.welcomeMessageCount.coerceAtLeast(0))
        // Slice 492: here for the same ceiling; 0 omitted.
        w.nonZeroIntField("ratingProgressPercent", chat.ratingProgressPercent.coerceIn(0, 99))
        // Slice 493: here for the same ceiling; false omitted.
        w.trueBooleanField("basicGroupCreatedByYou", chat.basicGroupCreatedByYou)
        // Slice 494: here for the same ceiling; empty omitted.
        w.nonEmptyStringField("botVerificationDescription", chat.botVerificationDescription.trim())
        // Slice 495: here for the same ceiling; empty omitted.
        w.nonEmptyStringField("businessStartPageTitle", chat.businessStartPageTitle.trim())
        // Slice 496: here for the same ceiling; empty omitted.
        w.nonEmptyStringField("businessStartPageMessage", chat.businessStartPageMessage.trim())
        // Slice 497: here for the same ceiling; false omitted.
        w.trueBooleanField("businessAwayOfflineOnly", chat.businessAwayOfflineOnly)
        // Slice 499: here for the same ceiling; 0 omitted.
        w.nonZeroIntField("businessAwayScheduleCode", chat.businessAwayScheduleCode.coerceIn(0, 3))
        // Slice 500: here for the same ceiling; 0 omitted.
        w.nonZeroIntField("businessLocationDetailCode", chat.businessLocationDetailCode.coerceIn(0, 3))
        // Slice 501: here for the same ceiling; 0 omitted.
        w.nonZeroIntField("businessOpeningHoursIntervalCount", chat.businessOpeningHoursIntervalCount.coerceAtLeast(0))
        // Slice 502: here for the same ceiling; 0 omitted.
        w.nonZeroIntField("businessAwayRecipientsCode", chat.businessAwayRecipientsCode.coerceIn(0, 32))
        // Slice 503: here for the same ceiling; 0 omitted.
        w.nonZeroIntField("businessGreetingRecipientsCode", chat.businessGreetingRecipientsCode.coerceIn(0, 32))
        // Slice 504: here for the same ceiling; 0 omitted.
        w.nonZeroIntField("businessOpeningHoursDaysCovered", chat.businessOpeningHoursDaysCovered.coerceIn(0, 7))
        // Slice 505: here for the same ceiling; 0 omitted.
        w.nonZeroIntField("businessGreetingNamedChats", chat.businessGreetingNamedChats.coerceIn(0, 1000))
        // Slice 506: here for the same ceiling; 0 omitted.
        w.nonZeroIntField("businessAwayNamedChats", chat.businessAwayNamedChats.coerceIn(0, 1000))
        // Slice 507: here for the same ceiling; 0 omitted.
        w.nonZeroIntField("businessAwayCustomWindowDays", chat.businessAwayCustomWindowDays.coerceIn(0, 1000))
        // Slice 508: here for the same ceiling; 0 omitted.
        w.nonZeroIntField("businessOpeningHoursWeeklyQuarterHours", chat.businessOpeningHoursWeeklyQuarterHours.coerceIn(0, 672))
        w.nonZeroLongField("messageSenderUserId", chat.messageSenderUserId)
        w.nonZeroLongField("messageSenderChatId", chat.messageSenderChatId)
        w.nonEmptyStringField("messageSenderName", chat.messageSenderName.trim())
    }

    fun decodeChat(line: String): CachedChat? {
        val fields = JsonParser(line).parseObject() ?: return null
        return CachedChat(
            id = fieldLong(fields, "id", 0L), secretChatLayer = fieldInt(fields, "secretChatLayer", 0), aiStyleName = fields["aiStyleName"] as? String ?: "",
            title = fieldString(fields, "title", ""), botCanJoinAttachmentMenu = fieldBoolean(fields, "botCanJoinAttachmentMenu", false),
            lastMessage = fieldString(fields, "lastMessage", ""), botHasTopicSidebar = fieldBoolean(fields, "botHasTopicSidebar", false),
            time = fieldString(fields, "time", ""), photoByYou = fields["photoByYou"] == true, botActiveUserCount = fieldInt(fields, "botActiveUserCount", 0),
            unreadCount = fieldInt(fields, "unreadCount", 0), botSupportsGuestQueries = fieldBoolean(fields, "botSupportsGuestQueries", false),
            unreadMentionCount = fieldInt(fields, "unreadMentionCount", 0), botInlinePlaceholder = fieldString(fields, "botInlinePlaceholder", ""),
            unreadReactionCount = fieldInt(fields, "unreadReactionCount", 0), botPrivacyPolicyUrl = fieldString(fields, "botPrivacyPolicyUrl", ""),
            unreadPollVoteCount = fieldInt(fields, "unreadPollVoteCount", 0), botHasManager = fieldBoolean(fields, "botHasManager", false),
            hasScheduledMessages = fieldBoolean(fields, "hasScheduledMessages", false), pendingRatingLevel = fieldInt(fields, "pendingRatingLevel", 0),
            hasProtectedContent = fieldBoolean(fields, "hasProtectedContent", false), botHasMediaPreviews = fieldBoolean(fields, "botHasMediaPreviews", false),
            videoChatHasDefaultParticipant = fields["videoChatHasDefaultParticipant"] == true, canGetStatistics = fields["canGetStatistics"] == true,
            viewAsTopics = fieldBoolean(fields, "viewAsTopics", false), botConnectsToBusiness = fieldBoolean(fields, "botConnectsToBusiness", false),
            isTranslatable = fieldBoolean(fields, "isTranslatable", false), botAllowsTopicCreation = fieldBoolean(fields, "botAllowsTopicCreation", false),
            hasWelcomeMessages = fieldBoolean(fields, "hasWelcomeMessages", false), botIsGuard = fieldBoolean(fields, "botIsGuard", false),
            defaultDisableNotification = fields["defaultDisableNotification"] == true, textCompositionAddEmojis = fields["textCompositionAddEmojis"] == true,
            blockListState = fieldInt(fields, "blockListState", 0), pinnedAlertsOff = fieldBoolean(fields, "pinnedAlertsOff", false),
            videoChatState = fieldInt(fields, "videoChatState", 0), botReadsAllGroupMessages = fieldBoolean(fields, "botReadsAllGroupMessages", false),
            pendingJoinRequestCount = fieldInt(fields, "pendingJoinRequestCount", 0), botCanJoinGroups = fieldBoolean(fields, "botCanJoinGroups", false),
            hasEmojiStatus = fieldBoolean(fields, "hasEmojiStatus", false), botNeedsLocation = fieldBoolean(fields, "botNeedsLocation", false),
            hasReplyKeyboard = fieldBoolean(fields, "hasReplyKeyboard", false), botCanManageBots = fieldBoolean(fields, "botCanManageBots", false),
            hasGiftColors = fieldBoolean(fields, "hasGiftColors", false), hasProfileAccentColor = fieldBoolean(fields, "hasProfileAccentColor", false),
            hasEmojiBackground = fieldBoolean(fields, "hasEmojiBackground", false), botHasTopics = fieldBoolean(fields, "botHasTopics", false),
            hasBusinessBotManageBar = fieldBoolean(fields, "hasBusinessBotManageBar", false), hasAnimatedChatPhoto = fields["hasAnimatedChatPhoto"] == true,
            actionBarState = fieldInt(fields, "actionBarState", 0), storyPosterHidden = fieldBoolean(fields, "storyPosterHidden", false),
            hasTextComposition = fieldBoolean(fields, "hasTextComposition", false), hasCustomStorySound = fieldBoolean(fields, "hasCustomStorySound", false),
            hasMessageSenderChoice = fields["hasMessageSenderChoice"] == true, botHasDescriptionAnimation = fields["botHasDescriptionAnimation"] == true,
            isReadOnlyGroup = fieldBoolean(fields, "isReadOnlyGroup", false), isTextOnlyGroup = fieldBoolean(fields, "isTextOnlyGroup", false),
            isReactionsOffGroup = fieldBoolean(fields, "isReactionsOffGroup", false), botHasDescriptionPhoto = fields["botHasDescriptionPhoto"] == true,
            isLinkPreviewsOffGroup = fieldBoolean(fields, "isLinkPreviewsOffGroup", false), botRevenueStatistics = fields["botRevenueStatistics"] == true,
            isPinningOffGroup = fieldBoolean(fields, "isPinningOffGroup", false), botHasWebAppColors = fields["botHasWebAppColors"] == true,
            isInvitesOffGroup = fields["isInvitesOffGroup"] == true, isOtherMessagesOffGroup = fields["isOtherMessagesOffGroup"] == true,
            isPollsOffGroup = fieldBoolean(fields, "isPollsOffGroup", false), botCanManageEmojiStatus = fieldBoolean(fields, "botCanManageEmojiStatus", false),
            isInfoLockedGroup = fieldBoolean(fields, "isInfoLockedGroup", false), botHasMenuButton = fieldBoolean(fields, "botHasMenuButton", false),
            botHasAffiliateProgram = fieldBoolean(fields, "botHasAffiliateProgram", false), botDescription = fieldString(fields, "botDescription", ""),
            isTopicsLockedGroup = fieldBoolean(fields, "isTopicsLockedGroup", false), availableReactionsState = fieldInt(fields, "availableReactionsState", 0),
            isTagEditableGroup = fieldBoolean(fields, "isTagEditableGroup", false), botCanVerifyAccounts = fieldBoolean(fields, "botCanVerifyAccounts", false),
            secretChatState = fieldInt(fields, "secretChatState", 0), secretChatOrigin = fieldInt(fields, "secretChatOrigin", 0),
            hasHiddenMembers = fieldBoolean(fields, "hasHiddenMembers", false), previewHidden = fieldBoolean(fields, "previewHidden", false),
            hasAggressiveAntiSpamEnabled = fields["hasAggressiveAntiSpamEnabled"] == true, botCanEdit = fields["botCanEdit"] == true,
            botChannelAdminRights = fields["botChannelAdminRights"] == true, aiTranslateLanguage = fields["aiTranslateLanguage"] as? String ?: "",
            usesUnofficialApp = fieldBoolean(fields, "usesUnofficialApp", false), botGroupAdminRights = fieldBoolean(fields, "botGroupAdminRights", false),
            groupInCommonCount = fieldInt(fields, "groupInCommonCount", 0), ratingAtMaximumLevel = fieldBoolean(fields, "ratingAtMaximumLevel", false),
            hasPinnedStories = fieldBoolean(fields, "hasPinnedStories", false), storiesMuted = fieldBoolean(fields, "storiesMuted", false),
            hasDisabledUsername = fields["hasDisabledUsername"] == true, incomingPaidMessageStarCount = fieldLong(fields, "incomingPaidMessageStarCount", 0L),
            hasPostedToProfileStories = fields["hasPostedToProfileStories"] == true, textCompositionFixText = fields["textCompositionFixText"] == true,
            unrestrictBoostCount = fieldInt(fields, "unrestrictBoostCount", 0), restrictedCount = fieldInt(fields, "restrictedCount", 0),
            bannedCount = fieldInt(fields, "bannedCount", 0), administratorCount = fieldInt(fields, "administratorCount", 0),
            verificationWarningState = fieldInt(fields, "verificationWarningState", 0), restrictionState = fieldInt(fields, "restrictionState", 0),
            paidMessageStarCount = fieldLong(fields, "paidMessageStarCount", 0L), canSendGift = fieldBoolean(fields, "canSendGift", false),
            hasAutomaticTranslation = fieldBoolean(fields, "hasAutomaticTranslation", false), businessBotPaused = fields["businessBotPaused"] == true,
            hasLinkedChat = fieldBoolean(fields, "hasLinkedChat", false), canHaveSponsoredMessages = fieldBoolean(fields, "canHaveSponsoredMessages", false),
            joinByRequest = fieldBoolean(fields, "joinByRequest", false), hasPaidMediaAllowed = fieldBoolean(fields, "hasPaidMediaAllowed", false),
            joinToSendMessages = fieldBoolean(fields, "joinToSendMessages", false), hasGuardBot = fieldBoolean(fields, "hasGuardBot", false),
            hasLocation = fieldBoolean(fields, "hasLocation", false), isInCommunity = fieldBoolean(fields, "isInCommunity", false),
            isDirectMessagesGroup = fieldBoolean(fields, "isDirectMessagesGroup", false), botShortDescription = fieldString(fields, "botShortDescription", ""),
            isBroadcastGroup = fieldBoolean(fields, "isBroadcastGroup", false), userRatingLevel = fieldInt(fields, "userRatingLevel", 0),
            hasDirectMessagesGroup = fieldBoolean(fields, "hasDirectMessagesGroup", false), botCommandCount = fieldInt(fields, "botCommandCount", 0),
            hasForumTabs = fieldBoolean(fields, "hasForumTabs", false), showsGiftButton = fieldBoolean(fields, "showsGiftButton", false),
            isAdministeredDirectMessagesGroup = fields["isAdministeredDirectMessagesGroup"] == true, myBoostCount = fieldInt(fields, "myBoostCount", 0),
            signMessages = fieldBoolean(fields, "signMessages", false), hasCustomEmojiStickerSet = fieldBoolean(fields, "hasCustomEmojiStickerSet", false),
            showMessageSender = fieldBoolean(fields, "showMessageSender", false), hasCustomSound = fieldBoolean(fields, "hasCustomSound", false),
            hasForumSidebar = fieldBoolean(fields, "hasForumSidebar", false), muteUntilEpochSeconds = fieldLong(fields, "muteUntilEpochSeconds", 0L),
            isSlowModeEnabled = fieldBoolean(fields, "isSlowModeEnabled", false), birthdateCode = fieldInt(fields, "birthdateCode", 0),
            boostLevel = fieldInt(fields, "boostLevel", 0), wasUpgradedFromBasicGroup = fieldBoolean(fields, "wasUpgradedFromBasicGroup", false),
            memberCount = fieldInt(fields, "memberCount", 0), canHideMembers = fieldBoolean(fields, "canHideMembers", false),
            supergroupCreatedDate = fieldInt(fields, "supergroupCreatedDate", 0), canSetLocation = fieldBoolean(fields, "canSetLocation", false),
            myRoleState = fieldInt(fields, "myRoleState", 0), canSetStickerSet = fieldBoolean(fields, "canSetStickerSet", false),
            basicGroupState = fieldInt(fields, "basicGroupState", 0), canToggleAggressiveAntiSpam = fieldBoolean(fields, "canToggleAggressiveAntiSpam", false),
            publicUsername = fieldString(fields, "publicUsername", ""), hasCollectibleUsername = fields["hasCollectibleUsername"] == true,
            userLanguageCode = fieldString(fields, "userLanguageCode", ""), canGetRevenueStatistics = fieldBoolean(fields, "canGetRevenueStatistics", false),
            isCloseFriend = fieldBoolean(fields, "isCloseFriend", false), canEnablePaidReaction = fieldBoolean(fields, "canEnablePaidReaction", false),
            restrictsNewChats = fieldBoolean(fields, "restrictsNewChats", false), setChatBackground = fieldBoolean(fields, "setChatBackground", false),
            isSupport = fieldBoolean(fields, "isSupport", false), canGetStarRevenueStatistics = fieldBoolean(fields, "canGetStarRevenueStatistics", false),
            isMutualContact = fieldBoolean(fields, "isMutualContact", false), hasPublicPhoto = fieldBoolean(fields, "hasPublicPhoto", false),
            isContact = fieldBoolean(fields, "isContact", false), hasPersonalChat = fieldBoolean(fields, "hasPersonalChat", false),
            isInaccessibleUser = fieldBoolean(fields, "isInaccessibleUser", false), hasSharedTheme = fieldBoolean(fields, "hasSharedTheme", false),
            addedToAttachmentMenu = fieldBoolean(fields, "addedToAttachmentMenu", false), hasPersonalPhoto = fieldBoolean(fields, "hasPersonalPhoto", false),
            isDeletedAccount = fieldBoolean(fields, "isDeletedAccount", false), botVerified = fieldBoolean(fields, "botVerified", false),
            isVerified = fields["isVerified"] == true, isBot = fields["isBot"] == true, businessBotCannotReply = fields["businessBotCannotReply"] == true,
            chatType = runCatching { ChatType.valueOf(fieldString(fields, "chatType", ChatType.DIRECT.name)) }.getOrNull() ?: return null,
            avatarLetters = fieldString(fields, "avatarLetters", ""), sponsoredMessagesEnabled = fieldBoolean(fields, "sponsoredMessagesEnabled", false),
            isPinned = fieldBoolean(fields, "isPinned", false), mainProfileTabState = fieldInt(fields, "mainProfileTabState", 0),
            avatarFileId = fieldInt(fields, "avatarFileId", 0), hasBusinessInfo = fieldBoolean(fields, "hasBusinessInfo", false),
            isMuted = fieldBoolean(fields, "isMuted", false), voiceNotesRestricted = fieldBoolean(fields, "voiceNotesRestricted", false),
            draftText = fieldString(fields, "draftText", ""), privateForwards = fieldBoolean(fields, "privateForwards", false),
            pinnedMessageIds = fieldLongList(fields, "pinnedMessageIds"), privateCalls = fieldBoolean(fields, "privateCalls", false),
            isArchived = fieldBoolean(fields, "isArchived", false), phonePrivacyException = fieldBoolean(fields, "phonePrivacyException", false),
            order = fieldLong(fields, "order", 0L), folderName = fieldString(fields, "folderName", ""), lastMessageId = fieldLong(fields, "lastMessageId", 0L),
            cannotBeCalled = fieldBoolean(fields, "cannotBeCalled", false), memberListUnavailable = fieldBoolean(fields, "memberListUnavailable", false),
            lastMessageDate = fieldLong(fields, "lastMessageDate", 0L), cannotBeReported = fieldBoolean(fields, "cannotBeReported", false),
            noVideoCalls = fieldBoolean(fields, "noVideoCalls", false), isMarkedUnread = fieldBoolean(fields, "isMarkedUnread", false),
            hasProfileAudio = fieldBoolean(fields, "hasProfileAudio", false), hasTonWalletCard = fieldBoolean(fields, "hasTonWalletCard", false),
            avatarPath = fieldString(fields, "avatarPath", "").ifBlank { null }, mentionAlertsOff = fieldBoolean(fields, "mentionAlertsOff", false),
            folderPositions = decodeFolderPositions(fieldStringList(fields, "folderPositions")), giftCount = fieldInt(fields, "giftCount", 0),
        ).withDecodedExtras(fields)
    }

    // Slice 466: decode extras that no longer fit decodeChat's
    // detekt LongMethod budget; add future fields here.
    private fun CachedChat.withDecodedExtras(fields: Map<String, Any?>): CachedChat =
        copy(
            hasSecondaryUsername = fields["hasSecondaryUsername"] == true, myMemberUntilDate = fieldInt(fields, "myMemberUntilDate", 0),
            hasBotVerificationIcon = fields["hasBotVerificationIcon"] == true,
            pendingRatingDate = fieldInt(fields, "pendingRatingDate", 0),
            hasUserNote = fields["hasUserNote"] == true, hasAvailableRevenue = fields["hasAvailableRevenue"] == true,
            hasGroupStickerSet = fields["hasGroupStickerSet"] == true, hasRevenueBalance = fields["hasRevenueBalance"] == true,
            hasRevenueTotal = fields["hasRevenueTotal"] == true, botCanSetVerificationDescription = fields["botCanSetVerificationDescription"] == true,
            canEnablePaidMessages = fields["canEnablePaidMessages"] == true,
            historyVisibleToNewMembers = fields["historyVisibleToNewMembers"] == true,
            hasBusinessStartPage = fields["hasBusinessStartPage"] == true,
            hasBusinessStartPageSticker = fields["hasBusinessStartPageSticker"] == true,
            hasPrimaryInviteLink = fields["hasPrimaryInviteLink"] == true, hasPaidInviteLink = fields["hasPaidInviteLink"] == true,
            inviteLinkExpirationDate = fieldInt(fields, "inviteLinkExpirationDate", 0),
            inviteLinkExpiredMemberCount = fieldInt(fields, "inviteLinkExpiredMemberCount", 0),
            revenueWithdrawalEnabled = fields["revenueWithdrawalEnabled"] == true,
            isHiddenInCommunity = fields["isHiddenInCommunity"] == true, communityHistoryHidden = fields["communityHistoryHidden"] == true,
            communityAddChatRequestCount = fieldInt(fields, "communityAddChatRequestCount", 0),
            hasBusinessOpeningHours = fields["hasBusinessOpeningHours"] == true, hasBusinessLocation = fields["hasBusinessLocation"] == true,
            hasBusinessGreetingMessage = fields["hasBusinessGreetingMessage"] == true, hasBusinessAwayMessage = fields["hasBusinessAwayMessage"] == true,
            acceptedGiftTypeMask = fieldInt(fields, "acceptedGiftTypeMask", 0), emojiStatusExpirationDate = fieldInt(fields, "emojiStatusExpirationDate", 0),
            welcomeMessageCount = fieldInt(fields, "welcomeMessageCount", 0), basicGroupCreatedByYou = fields["basicGroupCreatedByYou"] == true,
            ratingProgressPercent = fieldInt(fields, "ratingProgressPercent", 0), businessAwayOfflineOnly = fields["businessAwayOfflineOnly"] == true,
            botVerificationDescription = fieldString(fields, "botVerificationDescription", ""),
            businessStartPageTitle = fieldString(fields, "businessStartPageTitle", ""),
            businessStartPageMessage = fieldString(fields, "businessStartPageMessage", ""),
            businessGreetingRecipientsCode = fieldInt(fields, "businessGreetingRecipientsCode", 0).coerceIn(0, 32),
            businessGreetingNamedChats = fieldInt(fields, "businessGreetingNamedChats", 0).coerceIn(0, 1000),
            businessAwayScheduleCode = fieldInt(fields, "businessAwayScheduleCode", 0).coerceIn(0, 3),
            businessGreetingInactivityDays = fieldInt(fields, "businessGreetingInactivityDays", 0).coerceAtLeast(0),
            businessLocationDetailCode = fieldInt(fields, "businessLocationDetailCode", 0).coerceIn(0, 3),
            businessOpeningHoursIntervalCount = fieldInt(fields, "businessOpeningHoursIntervalCount", 0).coerceAtLeast(0),
            businessOpeningHoursDaysCovered = fieldInt(fields, "businessOpeningHoursDaysCovered", 0).coerceIn(0, 7),
            businessAwayRecipientsCode = fieldInt(fields, "businessAwayRecipientsCode", 0).coerceIn(0, 32),
            businessAwayNamedChats = fieldInt(fields, "businessAwayNamedChats", 0).coerceIn(0, 1000),
            businessAwayCustomWindowDays = fieldInt(fields, "businessAwayCustomWindowDays", 0).coerceIn(0, 1000),
            businessOpeningHoursWeeklyQuarterHours = fieldInt(fields, "businessOpeningHoursWeeklyQuarterHours", 0).coerceIn(0, 672),
            businessOpeningHoursTimeZoneId = fieldString(fields, "businessOpeningHoursTimeZoneId", ""),
        ).apply {
            val uid = fieldLong(fields, "messageSenderUserId", 0L)
            val cid = fieldLong(fields, "messageSenderChatId", 0L)
            val name = fieldString(fields, "messageSenderName", "")
            if (uid != 0L || cid != 0L || name.isNotEmpty()) {
                messageSenderInfo = ChatMessageSenderInfo(userId = uid, chatId = cid, displayName = name)
            }
        }

    fun decodePinnedChatId(line: String): Long? = JsonParser(line).scanPinnedChatId()

    fun encodeMessage(message: CachedMessage): String {
        val sb = StringBuilder(256)
        encodeMessageTo(message, sb)
        return sb.toString()
    }

    fun encodeMessageTo(
        message: CachedMessage,
        out: Appendable,
    ) {
        val w = JsonObjectWriter(out)
        w.longField("id", message.id)
        w.longField("chatId", message.chatId)
        w.stringField("senderName", message.senderName)
        w.longField("senderUserId", message.senderUserId)
        w.stringField("text", message.text)
        w.stringField("time", message.time)
        w.booleanField("isOutbound", message.isOutbound)
        w.stringField("status", message.status.name)
        w.stringField("mediaType", message.mediaType.name)
        w.stringField("mediaCaption", message.mediaCaption)
        w.intField("mediaFileId", message.mediaFileId)
        w.intField("durationSeconds", message.durationSeconds)
        w.doubleField("latitude", message.latitude)
        w.doubleField("longitude", message.longitude)
        w.stringField("stickerEmoji", message.stickerEmoji)
        w.booleanField("isPremiumSticker", message.isPremiumSticker)
        w.longField("replyToMessageId", message.replyToMessageId)
        w.stringField("replyToPreview", message.replyToPreview)
        w.booleanField("isEdited", message.isEdited)
        w.booleanField("isPinned", message.isPinned)
        w.reactionsField("reactions", message.reactions)
        w.booleanField("canGetAddedReactions", message.canGetAddedReactions)
        w.stringField("forwardedFrom", message.forwardedFrom)
        w.stringField("pollQuestion", message.pollQuestion)
        w.pollOptionsField("pollOptions", message.pollOptions)
        w.booleanField("pollIsAnonymous", message.pollIsAnonymous)
        w.booleanField("pollIsClosed", message.pollIsClosed)
        w.intField("pollTotalVoters", message.pollTotalVoters)
        w.booleanField("pollIsQuiz", message.pollIsQuiz)
        w.intField("pollCorrectOptionIndex", message.pollCorrectOptionIndex)
        w.stringField("pollExplanation", message.pollExplanation)
        w.booleanField("pollAllowsMultipleAnswers", message.pollAllowsMultipleAnswers)
        w.booleanField("pollMembersOnly", message.pollMembersOnly)
        w.stringField("pollVoteRestriction", message.pollVoteRestriction)
        w.stringField("pollCountryCodes", message.pollCountryCodes)
        w.booleanField("pollAllowsRevoting", message.pollAllowsRevoting)
        w.booleanField("pollCanGetVoters", message.pollCanGetVoters)
        w.booleanField("pollResultsHidden", message.pollResultsHidden)
        w.intField("pollCloseDate", message.pollCloseDate)
        w.booleanField("pollCanAddOption", message.pollCanAddOption)
        w.stringField("pollDescription", message.pollDescription)
        w.stringField("pollMediaKind", message.pollMediaKind)
        w.doubleField("locationAccuracyMeters", message.locationAccuracyMeters)
        w.intField("videoStartTimestampSeconds", message.videoStartTimestampSeconds)
        w.booleanField("voiceNoteListened", message.voiceNoteListened)
        w.booleanField("videoNoteViewed", message.videoNoteViewed)
        w.booleanField("videoSupportsStreaming", message.videoSupportsStreaming)
        w.booleanField("videoHasStickers", message.videoHasStickers)
        w.intField("liveHeadingDegrees", message.liveHeadingDegrees)
        w.intField("liveProximityRadiusMeters", message.liveProximityRadiusMeters)
        w.booleanField("invoiceNeedShippingAddress", message.invoiceNeedShippingAddress)
        w.longField("messageThreadId", message.messageThreadId)
        w.intField("selfDestructSeconds", message.selfDestructSeconds)
        w.stringField("transcript", message.transcript)
        w.longField("starCount", message.starCount)
        w.booleanField("isPaidMediaLocked", message.isPaidMediaLocked)
        w.stringField("mediaMimeType", message.mediaMimeType)
        w.stringField("stickerFormat", message.stickerFormat)
        w.booleanField("hasBotButtons", message.hasBotButtons)
        w.stringField("mediaFilePath", message.mediaFilePath ?: "")
        w.longField("effectId", message.effectId)
        w.stringField("effectEmoji", message.effectEmoji)
        w.booleanField("effectIsPremium", message.effectIsPremium)
        w.stringField("venueTitle", message.venueTitle)
        w.stringField("venueAddress", message.venueAddress)
        w.stringField("venueType", message.venueType)
        w.booleanField("hasSpoiler", message.hasSpoiler)
        w.booleanField("isViewOnce", message.isViewOnce)
        w.booleanField("isExpiredMedia", message.isExpiredMedia)
        w.intField("dateSeconds", message.dateSeconds)
        w.finish()
    }

    fun decodeMessage(line: String): CachedMessage? {
        val fields = JsonParser(line).parseObject() ?: return null
        val status =
            try {
                MessageStatus.valueOf(fieldString(fields, "status", MessageStatus.SENT.name))
            } catch (_: IllegalArgumentException) {
                return null
            }
        val mediaType =
            try {
                MediaType.valueOf(fieldString(fields, "mediaType", MediaType.NONE.name))
            } catch (_: IllegalArgumentException) {
                return null
            }
        return CachedMessage(
            id = fieldLong(fields, "id", 0L),
            chatId = fieldLong(fields, "chatId", 0L),
            senderName = fieldString(fields, "senderName", ""),
            senderUserId = fieldLong(fields, "senderUserId", 0L),
            text = fieldString(fields, "text", ""),
            time = fieldString(fields, "time", ""),
            isOutbound = fieldBoolean(fields, "isOutbound", false),
            status = status,
            mediaType = mediaType,
            mediaCaption = fieldString(fields, "mediaCaption", ""),
            mediaFileId = fieldInt(fields, "mediaFileId", 0),
            durationSeconds = fieldInt(fields, "durationSeconds", 0),
            latitude = fieldDouble(fields, "latitude", 0.0),
            longitude = fieldDouble(fields, "longitude", 0.0),
            stickerEmoji = fieldString(fields, "stickerEmoji", ""),
            isPremiumSticker = fieldBoolean(fields, "isPremiumSticker", false),
            replyToMessageId = fieldLong(fields, "replyToMessageId", 0L),
            replyToPreview = fieldString(fields, "replyToPreview", ""),
            isEdited = fieldBoolean(fields, "isEdited", false),
            isPinned = fieldBoolean(fields, "isPinned", false),
            reactions = fieldReactions(fields, "reactions"),
            canGetAddedReactions = fieldBoolean(fields, "canGetAddedReactions", false),
            forwardedFrom = fieldString(fields, "forwardedFrom", ""),
            pollQuestion = fieldString(fields, "pollQuestion", ""),
            pollOptions = fieldPollOptions(fields, "pollOptions"),
            pollIsAnonymous = fieldBoolean(fields, "pollIsAnonymous", true),
            pollIsClosed = fieldBoolean(fields, "pollIsClosed", false),
            pollTotalVoters = fieldInt(fields, "pollTotalVoters", 0),
            pollIsQuiz = fieldBoolean(fields, "pollIsQuiz", false),
            pollCorrectOptionIndex = fieldInt(fields, "pollCorrectOptionIndex", -1),
            pollExplanation = fieldString(fields, "pollExplanation", ""),
            pollAllowsMultipleAnswers = fieldBoolean(fields, "pollAllowsMultipleAnswers", false),
            pollMembersOnly = fieldBoolean(fields, "pollMembersOnly", false),
            pollVoteRestriction = fieldString(fields, "pollVoteRestriction", ""),
            pollCountryCodes = fieldString(fields, "pollCountryCodes", ""),
            pollAllowsRevoting = fieldBoolean(fields, "pollAllowsRevoting", false),
            pollCanGetVoters = fieldBoolean(fields, "pollCanGetVoters", false),
            pollResultsHidden = fieldBoolean(fields, "pollResultsHidden", false),
            pollCloseDate = fieldInt(fields, "pollCloseDate", 0),
            pollCanAddOption = fieldBoolean(fields, "pollCanAddOption", false),
            pollDescription = fieldString(fields, "pollDescription", ""),
            pollMediaKind = fieldString(fields, "pollMediaKind", ""), videoStartTimestampSeconds = fieldInt(fields, "videoStartTimestampSeconds", 0),
            locationAccuracyMeters = fieldDouble(fields, "locationAccuracyMeters", 0.0),
            messageThreadId = fieldLong(fields, "messageThreadId", 0L),
            selfDestructSeconds = fieldInt(fields, "selfDestructSeconds", 0),
            transcript = fieldString(fields, "transcript", ""), voiceNoteListened = fieldBoolean(fields, "voiceNoteListened", false),
            starCount = fieldLong(fields, "starCount", 0L), liveProximityRadiusMeters = fieldInt(fields, "liveProximityRadiusMeters", 0),
            invoiceNeedShippingAddress = fieldBoolean(fields, "invoiceNeedShippingAddress", false),
            isPaidMediaLocked = fieldBoolean(fields, "isPaidMediaLocked", false),
            mediaMimeType = fieldString(fields, "mediaMimeType", ""),
            stickerFormat = fieldString(fields, "stickerFormat", ""),
            hasBotButtons = fieldBoolean(fields, "hasBotButtons", false),
            mediaFilePath = fieldString(fields, "mediaFilePath", "").ifBlank { null },
            effectId = fieldLong(fields, "effectId", 0L),
            effectEmoji = fieldString(fields, "effectEmoji", ""),
            effectIsPremium = fieldBoolean(fields, "effectIsPremium", false),
            venueTitle = fieldString(fields, "venueTitle", ""),
            venueAddress = fieldString(fields, "venueAddress", ""),
            venueType = fieldString(fields, "venueType", ""),
            hasSpoiler = fieldBoolean(fields, "hasSpoiler", false), liveHeadingDegrees = fieldInt(fields, "liveHeadingDegrees", 0),
            isViewOnce = fieldBoolean(fields, "isViewOnce", false),
            isExpiredMedia = fieldBoolean(fields, "isExpiredMedia", false),
            dateSeconds = fieldInt(fields, "dateSeconds", 0), videoNoteViewed = fieldBoolean(fields, "videoNoteViewed", false),
            videoSupportsStreaming = fieldBoolean(fields, "videoSupportsStreaming", false), videoHasStickers = fieldBoolean(fields, "videoHasStickers", false),
        )
    }
}

/**
 * File-backed persistent chat cache.
 *
 * The root dir is injected so the store stays free of Android: on
 * the phone `TelegramManager` will pass
 * `StorageManager.getCacheDirectory(context)` (the SD cache dir when
 * SD storage is selected, internal otherwise — the same dir the
 * media cache already migrates to). Tests pass a temp dir.
 *
 * Threading: the store does plain blocking file I/O; callers run it
 * off the main thread (the `TelegramManager` wiring will use
 * `Dispatchers.IO`, like `clearMediaCache` does). All reads are
 * failure-tolerant: a missing or unreadable file reads as empty, a
 * corrupt line is skipped, and no read ever throws.
 */
open class ChatCacheStore(
    private val rootDir: File,
    private val canWriteSnapshot: () -> Boolean = { true },
) {
    private val chatsFile: File get() = File(rootDir, CHATS_FILE)
    private val messagesDir: File get() = File(rootDir, MESSAGES_DIR)
    private val metaFile: File get() = File(rootDir, META_FILE)

    /** Snapshot the whole chat list (replaces the previous snapshot atomically). */
    fun saveChats(chats: List<CachedChat>) {
        saveChats(chats.asSequence())
    }

    /** Stream-snapshot the whole chat list without allocating an intermediate line list. */
    open fun saveChats(chats: Sequence<CachedChat>) {
        if (!canWriteSnapshot()) throw IOException("Selected SD cache unavailable; snapshot left unchanged")
        val pinnedIds = HashSet<Long>()
        writeAtomically(chatsFile) { writer ->
            for (chat in chats) {
                if (chat.isPinned) pinnedIds.add(chat.id)
                ChatCacheCodec.encodeChatTo(chat, writer)
                writer.newLine()
            }
        }
        storePinnedIdsSnapshot(pinnedIds)
    }

    /** The cached chat list, in saved order; empty when nothing was ever saved. */
    fun loadChats(): List<CachedChat> {
        return try {
            val file = chatsFile
            if (!file.isFile) {
                cachedPinnedIds = null
                return emptyList()
            }
            val lastModified = file.lastModified()
            val length = file.length()
            val pinnedIds = HashSet<Long>()
            val chats =
                file.useLines(Charsets.UTF_8) { lines ->
                    lines.mapNotNull { line ->
                        if (line.isBlank()) {
                            null
                        } else {
                            ChatCacheCodec.decodeChat(line)?.also { chat ->
                                if (chat.isPinned) pinnedIds.add(chat.id)
                            }
                        }
                    }.toList()
                }
            if (file.lastModified() == lastModified && file.length() == length) {
                cachedPinnedIds = PinnedIdsSnapshot(lastModified, length, pinnedIds)
            }
            chats
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** Snapshot one chat's messages (replaces the previous snapshot atomically). */
    fun saveMessages(
        chatId: Long,
        messages: List<CachedMessage>,
    ) {
        saveMessages(chatId, messages.asSequence())
    }

    /** Stream-snapshot one chat's messages without allocating an intermediate line list. */
    fun saveMessages(
        chatId: Long,
        messages: Sequence<CachedMessage>,
    ) {
        if (!canWriteSnapshot()) throw IOException("Selected SD cache unavailable; snapshot left unchanged")
        writeAtomically(messagesFile(chatId)) { writer ->
            for (message in messages) {
                ChatCacheCodec.encodeMessageTo(message, writer)
                writer.newLine()
            }
        }
    }

    /** The cached messages for one chat, in saved order; empty when nothing was saved. */
    fun loadMessages(chatId: Long): List<CachedMessage> {
        val file = messagesFile(chatId)
        return try {
            if (!file.isFile) return emptyList()
            file.useLines(Charsets.UTF_8) { lines ->
                lines.mapNotNull { line ->
                    if (line.isBlank()) null else ChatCacheCodec.decodeMessage(line)
                }.toList()
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    /**
     * The last [limit] cached messages for one chat, in saved order.
     * Streams the JSONL file with a bounded ring buffer and decodes
     * only the retained tail lines so cold-start restore stays O(limit)
     * in memory regardless of total file length.
     */
    fun loadMessagesTail(
        chatId: Long,
        limit: Int,
    ): List<CachedMessage> {
        val file = messagesFile(chatId)
        return try {
            if (limit <= 0 || !file.isFile) {
                emptyList()
            } else {
                readTailLines(file, limit).mapNotNull { ChatCacheCodec.decodeMessage(it) }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** Forget one chat's cached messages. Returns true when a file was removed. */
    fun deleteChat(chatId: Long): Boolean =
        try {
            messagesFile(chatId).delete()
        } catch (_: Exception) {
            false
        }

    /** Mark a chat's messages as recently used (drives LRU eviction). */
    fun touchChat(chatId: Long) {
        try {
            messagesFile(chatId).setLastModified(System.currentTimeMillis())
        } catch (ignored: Exception) {
        }
    }

    /**
     * Total bytes this cache occupies on disk. Only the entries
     * the cache owns are counted: the primary slot's root is the
     * whole app cache dir (B12 slice 3), which also holds media
     * files and the later slots' cache subdirectories — counting
     * those would charge another account's chats (and media)
     * against this slot's cap and evict its messages for them.
     */
    fun totalBytes(): Long =
        try {
            var total = 0L
            listOf(chatsFile, metaFile).forEach { file ->
                if (file.isFile) total += file.length()
            }
            if (messagesDir.isDirectory) {
                messagesDir.walkTopDown().forEach { file ->
                    if (file.isFile) total += file.length()
                }
            }
            total
        } catch (_: Exception) {
            0L
        }

    private data class PinnedIdsSnapshot(
        val lastModified: Long,
        val length: Long,
        val pinnedIds: Set<Long>,
    )

    @Volatile
    private var cachedMaxBytes: Long = -1L

    @Volatile
    private var cachedPinnedIds: PinnedIdsSnapshot? = null

    /** The configured size cap, read from `meta.json` once and cached in memory (default when absent or corrupt). */
    fun getMaxBytes(): Long {
        val cached = cachedMaxBytes
        if (cached >= 0L) return cached
        val resolved =
            try {
                if (!metaFile.isFile) {
                    ChatCacheLimits.DEFAULT_MAX_BYTES
                } else {
                    val fields = JsonParser(metaFile.readText(Charsets.UTF_8)).parseObject()
                    if (fields == null) {
                        ChatCacheLimits.DEFAULT_MAX_BYTES
                    } else {
                        fieldLong(fields, "maxBytes", ChatCacheLimits.DEFAULT_MAX_BYTES).coerceAtLeast(0L)
                    }
                }
            } catch (_: Exception) {
                ChatCacheLimits.DEFAULT_MAX_BYTES
            }
        cachedMaxBytes = resolved
        return resolved
    }

    /**
     * Set the size cap and persist it. The store keeps the value as
     * given (floored at 0) — the [ChatCacheLimits] min/max band is a
     * Settings-UI policy, not a store rule, so tests and tooling can
     * use small caps. Returns the stored value. Does not itself
     * evict — call [enforceLimit] after changing the cap to shrink
     * to it.
     */
    fun setMaxBytes(bytes: Long): Long {
        val stored = bytes.coerceAtLeast(0L)
        cachedMaxBytes = stored
        val text = "{\"version\":1,\"maxBytes\":$stored}"
        try {
            writeAtomically(metaFile) { writer ->
                writer.write(text)
                writer.newLine()
            }
        } catch (ignored: Exception) {
        }
        return stored
    }

    /**
     * Shrink the cache to the configured cap. Deletes the
     * oldest-accessed unpinned chat's messages first; pinned chats'
     * messages and the chat list are never evicted. Returns the bytes
     * freed (0 when already under the cap).
     */
    open fun enforceLimit(): Long {
        val maxBytes = getMaxBytes()
        var total = totalBytes()
        if (total <= maxBytes) return 0L
        val pinnedIds = loadPinnedChatIds()
        val candidates =
            try {
                val dir = messagesDir
                if (!dir.isDirectory) return 0L
                (dir.listFiles() ?: emptyArray())
                    .filter { it.isFile && it.name.endsWith(MESSAGES_SUFFIX) }
                    .mapNotNull { file ->
                        val chatId = file.name.removeSuffix(MESSAGES_SUFFIX).toLongOrNull() ?: return@mapNotNull null
                        if (chatId in pinnedIds) null else file
                    }.sortedBy { it.lastModified() }
            } catch (_: Exception) {
                return 0L
            }
        var freed = 0L
        for (file in candidates) {
            if (total <= maxBytes) break
            val size =
                try {
                    file.length()
                } catch (_: Exception) {
                    0L
                }
            if (file.delete()) {
                freed += size
                total -= size
            }
        }
        return freed
    }

    /**
     * Remove every cached file (chat list, messages, meta). Only
     * the owned entries go: the primary slot's root is the whole
     * app cache dir, so deleting the root recursively would wipe
     * media and the other accounts' caches with it (B12 slice 3).
     */
    fun clear() {
        cachedMaxBytes = -1L
        cachedPinnedIds = null
        try {
            chatsFile.delete()
            metaFile.delete()
            messagesDir.deleteRecursively()
        } catch (ignored: Exception) {
        }
    }

    private fun messagesFile(chatId: Long): File = File(messagesDir, "$chatId$MESSAGES_SUFFIX")

    private fun readTailLines(
        file: File,
        limit: Int,
    ): ArrayDeque<String> {
        val tail = ArrayDeque<String>(limit.coerceAtMost(MAX_TAIL_INITIAL_CAPACITY))
        file.useLines(Charsets.UTF_8) { lines ->
            for (line in lines) {
                if (line.isBlank()) continue
                if (tail.size == limit) {
                    tail.removeFirst()
                }
                tail.addLast(line)
            }
        }
        return tail
    }

    private fun storePinnedIdsSnapshot(pinnedIds: Set<Long>) {
        val file = chatsFile
        if (file.isFile) {
            cachedPinnedIds = PinnedIdsSnapshot(file.lastModified(), file.length(), pinnedIds)
        }
    }

    private fun loadPinnedChatIds(): Set<Long> =
        try {
            val file = chatsFile
            if (!file.isFile) {
                cachedPinnedIds = null
                emptySet()
            } else {
                val lastModified = file.lastModified()
                val length = file.length()
                val cached = cachedPinnedIds
                if (cached != null && cached.lastModified == lastModified && cached.length == length) {
                    cached.pinnedIds
                } else {
                    val pinnedIds =
                        file.useLines(Charsets.UTF_8) { lines ->
                            lines.mapNotNull { line ->
                                if (line.isBlank()) null else ChatCacheCodec.decodePinnedChatId(line)
                            }.toSet()
                        }
                    if (file.lastModified() == lastModified && file.length() == length) {
                        cachedPinnedIds = PinnedIdsSnapshot(lastModified, length, pinnedIds)
                    }
                    pinnedIds
                }
            }
        } catch (_: Exception) {
            emptySet()
        }

    private fun writeAtomically(
        target: File,
        block: (BufferedWriter) -> Unit,
    ) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, "${target.name}.tmp")
        try {
            tmp.bufferedWriter(Charsets.UTF_8).use(block)
            if (!tmp.renameTo(target)) {
                // Never delete the last good snapshot to force a replacement.
                // A failed rename must be visible to the caller so it can retry.
                throw IOException("Unable to replace cache snapshot: ${target.name}")
            }
        } catch (t: Throwable) {
            tmp.delete()
            throw t
        }
    }

    companion object {
        internal const val CHATS_FILE = "chats.jsonl"
        internal const val MESSAGES_DIR = "messages"
        private const val MESSAGES_SUFFIX = ".jsonl"
        internal const val META_FILE = "meta.json"
        private const val MAX_TAIL_INITIAL_CAPACITY = 1024

        /**
         * True when [name] is a file or directory the chat cache owns
         * under its root. The media-cache cleaner skips these: the
         * chat cache is persistent by design (bug (b)) and must
         * survive Settings "Clear cache" / Keep-Media — TDLib re-syncs
         * it, but only the size cap (or a future explicit clear)
         * should drop it.
         */
        internal fun ownsEntry(name: String): Boolean =
            name == CHATS_FILE ||
                name == MESSAGES_DIR ||
                name == META_FILE ||
                // B12 slice 3: later accounts' cache subdirectories
                // (AccountSlotPolicy.chatCacheDirName) survive the
                // media-cache clear like the primary cache does.
                name == "chatcache-acct2" ||
                name == "chatcache-acct3"
    }
}
