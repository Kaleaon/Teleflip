package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BooleanMetadataLabelTest {
    private data class ExpectedLabel(
        val entry: BooleanMetadataLabel,
        val expectedDisplay: String,
        val expectedSpoken: String = expectedDisplay,
    )

    private val expectedLabels =
        listOf(
            ExpectedLabel(BooleanMetadataLabel.ADMINISTERED_DIRECT_MESSAGES, "admin direct messages"),
            ExpectedLabel(BooleanMetadataLabel.AGGRESSIVE_ANTI_SPAM, "aggressive anti-spam", "aggressive anti-spam enabled"),
            ExpectedLabel(BooleanMetadataLabel.ANIMATED_CHAT_PHOTO, "animated chat photo"),
            ExpectedLabel(BooleanMetadataLabel.ANTI_SPAM_TOGGLE, "can toggle anti-spam", "you can toggle aggressive anti-spam"),
            ExpectedLabel(BooleanMetadataLabel.ATTACHMENT_MENU, "attachment menu", "added to attachment menu"),
            ExpectedLabel(BooleanMetadataLabel.AUTOMATIC_TRANSLATION, "auto-translated", "messages here are automatically translated"),
            ExpectedLabel(BooleanMetadataLabel.BOT, "bot"),
            ExpectedLabel(BooleanMetadataLabel.BOT_AFFILIATE_PROGRAM, "bot has affiliate program"),
            ExpectedLabel(BooleanMetadataLabel.BOT_BUSINESS_CONNECT, "bot can connect to business"),
            ExpectedLabel(BooleanMetadataLabel.BOT_CAN_VERIFY, "bot can verify accounts"),
            ExpectedLabel(BooleanMetadataLabel.BOT_CHANNEL_ADMIN_RIGHTS, "bot requests channel admin rights"),
            ExpectedLabel(BooleanMetadataLabel.BOT_DESCRIPTION_ANIMATION, "bot has description animation"),
            ExpectedLabel(BooleanMetadataLabel.BOT_DESCRIPTION_PHOTO, "bot has description photo"),
            ExpectedLabel(BooleanMetadataLabel.BOT_EDITABLE, "bot you can edit"),
            ExpectedLabel(BooleanMetadataLabel.BOT_EMOJI_STATUS, "bot can manage emoji status"),
            ExpectedLabel(BooleanMetadataLabel.BOT_GROUP_ADMIN_RIGHTS, "bot requests group admin rights"),
            ExpectedLabel(BooleanMetadataLabel.BOT_GROUP_JOIN, "bot can join groups"),
            ExpectedLabel(BooleanMetadataLabel.BOT_GROUP_READ, "bot reads all group messages"),
            ExpectedLabel(BooleanMetadataLabel.BOT_GUARD, "guard bot"),
            ExpectedLabel(BooleanMetadataLabel.BOT_GUEST_QUERIES, "guest queries"),
            ExpectedLabel(BooleanMetadataLabel.BOT_LOCATION, "bot may ask for location"),
            ExpectedLabel(BooleanMetadataLabel.BOT_MANAGER, "bot has manager bot"),
            ExpectedLabel(BooleanMetadataLabel.BOT_MANAGE_BOTS, "bot can manage bots"),
            ExpectedLabel(BooleanMetadataLabel.BOT_MEDIA_PREVIEWS, "bot has media previews"),
            ExpectedLabel(BooleanMetadataLabel.BOT_MENU_BUTTON, "bot has menu button"),
            ExpectedLabel(BooleanMetadataLabel.BOT_MENU_CAPABLE, "can join attachment menu"),
            ExpectedLabel(BooleanMetadataLabel.BOT_REVENUE_STATISTICS, "bot revenue statistics available"),
            ExpectedLabel(BooleanMetadataLabel.BOT_TOPICS, "bot has topics"),
            ExpectedLabel(BooleanMetadataLabel.BOT_TOPIC_CREATION, "bot allows topic creation"),
            ExpectedLabel(BooleanMetadataLabel.BOT_TOPIC_SIDEBAR, "has topic sidebar"),
            ExpectedLabel(BooleanMetadataLabel.BOT_VERIFICATION, "bot-verified", "verified by a bot"),
            ExpectedLabel(BooleanMetadataLabel.BOT_VERIFY_DESCRIPTION, "bot can set verification description"),
            ExpectedLabel(BooleanMetadataLabel.BROADCAST_GROUP, "broadcast group"),
            ExpectedLabel(BooleanMetadataLabel.CANNOT_BE_CALLED, "cannot be called", "they cannot be called"),
            ExpectedLabel(BooleanMetadataLabel.CANNOT_BE_REPORTED, "cannot be reported"),
            ExpectedLabel(BooleanMetadataLabel.CHANNEL_POST, "channel post"),
            ExpectedLabel(BooleanMetadataLabel.CLOSE_FRIEND, "close friend"),
            ExpectedLabel(BooleanMetadataLabel.COMMUNITY, "in community"),
            ExpectedLabel(BooleanMetadataLabel.COMMUNITY_HISTORY, "community history hidden"),
            ExpectedLabel(BooleanMetadataLabel.CONTACT_PHOTO_SET_BY_YOU, "photo set by you"),
            ExpectedLabel(BooleanMetadataLabel.CUSTOM_EMOJI_STICKER_SET, "custom emoji set", "has a custom emoji sticker set"),
            ExpectedLabel(BooleanMetadataLabel.DEFAULT_SILENT, "silent by default", "notifications off by default"),
            ExpectedLabel(BooleanMetadataLabel.DELETED_ACCOUNT, "deleted account"),
            ExpectedLabel(BooleanMetadataLabel.DIRECT_MESSAGES_GROUP, "direct messages group"),
            ExpectedLabel(BooleanMetadataLabel.EMOJI_BACKGROUND, "emoji background", "has emoji background"),
            ExpectedLabel(BooleanMetadataLabel.EMOJI_STATUS, "emoji status", "has emoji status"),
            ExpectedLabel(BooleanMetadataLabel.EPHEMERAL, "only visible to you"),
            ExpectedLabel(BooleanMetadataLabel.GIFT_ACCEPTED, "gifts accepted"),
            ExpectedLabel(BooleanMetadataLabel.GIFT_BUTTON, "gift button"),
            ExpectedLabel(BooleanMetadataLabel.GIFT_COLORS, "gift colors", "has gift colors"),
            ExpectedLabel(BooleanMetadataLabel.GROUP_STICKER_SET, "group sticker set", "has a group sticker set"),
            ExpectedLabel(BooleanMetadataLabel.GUARD_BOT, "guard bot"),
            ExpectedLabel(BooleanMetadataLabel.GUEST_BOT, "via guest bot", "sent by a guest bot"),
            ExpectedLabel(BooleanMetadataLabel.HAS_DIRECT_MESSAGES, "has direct messages"),
            ExpectedLabel(BooleanMetadataLabel.HAS_FORUM_SIDEBAR, "forum sidebar", "forum sidebar shown"),
            ExpectedLabel(BooleanMetadataLabel.HAS_FORUM_TABS, "forum tabs"),
            ExpectedLabel(BooleanMetadataLabel.HIDDEN_IN_COMMUNITY, "hidden in community"),
            ExpectedLabel(BooleanMetadataLabel.HIDDEN_MEMBERS, "members hidden", "member list hidden"),
            ExpectedLabel(BooleanMetadataLabel.HIDE_MEMBERS, "can hide members", "you can hide the member list"),
            ExpectedLabel(BooleanMetadataLabel.HISTORY_VISIBILITY, "history visible to new members"),
            ExpectedLabel(BooleanMetadataLabel.INFO_LOCKED, "info locked", "you cannot change this group's name, photo or description"),
            ExpectedLabel(BooleanMetadataLabel.INVITES_OFF, "no invites", "you cannot invite users to this group"),
            ExpectedLabel(BooleanMetadataLabel.JOIN_BY_REQUEST, "join by request", "joining needs admin approval"),
            ExpectedLabel(BooleanMetadataLabel.JOIN_TO_SEND, "join to send", "you must join before sending messages"),
            ExpectedLabel(BooleanMetadataLabel.LINKED_CHAT, "linked discussion", "has a linked discussion chat"),
            ExpectedLabel(BooleanMetadataLabel.LINK_PREVIEWS_OFF, "no link previews", "link previews are turned off in this group"),
            ExpectedLabel(BooleanMetadataLabel.LOCATION_GROUP, "location group"),
            ExpectedLabel(BooleanMetadataLabel.MEMBER_LIST_UNAVAILABLE, "member list unavailable"),
            ExpectedLabel(BooleanMetadataLabel.MESSAGE_SENDER, "send as", "send-as identity set"),
            ExpectedLabel(BooleanMetadataLabel.MUTUAL_CONTACT, "mutual contact"),
            ExpectedLabel(BooleanMetadataLabel.NO_VIDEO_CALLS, "no video calls"),
            ExpectedLabel(BooleanMetadataLabel.OFFLINE_MESSAGE, "auto-sent", "auto-sent while the sender was offline"),
            ExpectedLabel(
                BooleanMetadataLabel.OTHER_MESSAGES_OFF,
                "no stickers/GIFs",
                "you cannot send animations, games, stickers or dice or use inline bots in this group",
            ),
            ExpectedLabel(BooleanMetadataLabel.PAID_MEDIA_ALLOWED, "paid media allowed"),
            ExpectedLabel(BooleanMetadataLabel.PAID_MESSAGE_ENABLE, "can enable paid messages", "you can enable paid messages"),
            ExpectedLabel(BooleanMetadataLabel.PAID_REACTION_ENABLE, "can enable paid reactions", "you can enable paid reactions"),
            ExpectedLabel(BooleanMetadataLabel.PARTNER_SET_BACKGROUND, "set chat background", "they set the chat background"),
            ExpectedLabel(BooleanMetadataLabel.PERSONAL_CHAT, "has personal chat", "has a personal chat"),
            ExpectedLabel(BooleanMetadataLabel.PERSONAL_PHOTO, "personal photo"),
            ExpectedLabel(BooleanMetadataLabel.PHONE_PRIVACY_EXCEPTION, "phone privacy exception needed", "a phone number privacy exception is needed"),
            ExpectedLabel(BooleanMetadataLabel.PINNED_STORIES, "pinned stories", "has pinned stories"),
            ExpectedLabel(BooleanMetadataLabel.PINNING_OFF, "no pinning", "you cannot pin messages in this group"),
            ExpectedLabel(BooleanMetadataLabel.POLLS_OFF, "no polls", "you cannot send polls in this group"),
            ExpectedLabel(BooleanMetadataLabel.PRIVATE_CALLS, "private calls", "their calls are private"),
            ExpectedLabel(BooleanMetadataLabel.PRIVATE_FORWARDS, "private forwards", "forwards from them are private"),
            ExpectedLabel(BooleanMetadataLabel.PROFILE_ACCENT_COLOR, "profile accent color", "has profile accent color"),
            ExpectedLabel(BooleanMetadataLabel.PROFILE_AUDIO, "profile audio"),
            ExpectedLabel(BooleanMetadataLabel.PROFILE_STORIES, "profile stories", "has profile stories"),
            ExpectedLabel(BooleanMetadataLabel.PUBLIC_PHOTO, "public photo"),
            ExpectedLabel(BooleanMetadataLabel.REACTIONS_OFF, "no reactions", "reactions are turned off in this group"),
            ExpectedLabel(BooleanMetadataLabel.READ_ONLY_GROUP, "read-only", "read-only group, cannot send messages"),
            ExpectedLabel(BooleanMetadataLabel.REPLY_KEYBOARD, "reply keyboard", "has reply keyboard"),
            ExpectedLabel(BooleanMetadataLabel.RESTRICTED_VOICE_NOTES, "voice notes restricted", "voice and video notes restricted"),
            ExpectedLabel(BooleanMetadataLabel.RESTRICTS_NEW_CHATS, "restricts new chats"),
            ExpectedLabel(BooleanMetadataLabel.REVENUE_AVAILABLE, "revenue available", "revenue is available to withdraw for this chat"),
            ExpectedLabel(BooleanMetadataLabel.REVENUE_BALANCE, "revenue balance", "this chat has a revenue balance"),
            ExpectedLabel(BooleanMetadataLabel.REVENUE_STATISTICS, "can view revenue statistics", "you can view revenue statistics"),
            ExpectedLabel(BooleanMetadataLabel.REVENUE_TOTAL, "revenue earned", "this chat has earned revenue"),
            ExpectedLabel(BooleanMetadataLabel.REVENUE_WITHDRAWAL, "revenue withdrawal enabled", "revenue withdrawal is enabled for this chat"),
            ExpectedLabel(BooleanMetadataLabel.SCHEDULED_MESSAGES, "scheduled", "has scheduled messages"),
            ExpectedLabel(BooleanMetadataLabel.SET_LOCATION, "can set location", "you can set the group location"),
            ExpectedLabel(BooleanMetadataLabel.SHARED_THEME, "has shared theme", "has a shared theme"),
            ExpectedLabel(BooleanMetadataLabel.SHOW_MESSAGE_SENDER, "sender names", "sender names shown"),
            ExpectedLabel(BooleanMetadataLabel.SIGNED_POSTS, "signed posts"),
            ExpectedLabel(BooleanMetadataLabel.SLOW_MODE, "slow mode", "slow mode on"),
            ExpectedLabel(BooleanMetadataLabel.SPONSORED_MESSAGES, "may show sponsored posts"),
            ExpectedLabel(BooleanMetadataLabel.SPONSORED_MESSAGES_ENABLED, "sponsored messages on", "sponsored messages enabled"),
            ExpectedLabel(BooleanMetadataLabel.STAR_REVENUE_STATISTICS, "can view Star revenue statistics", "you can view Star revenue statistics"),
            ExpectedLabel(BooleanMetadataLabel.STATISTICS_ACCESS, "can view statistics", "you can view statistics"),
            ExpectedLabel(BooleanMetadataLabel.STICKER_SET, "can set sticker set", "you can set the group sticker set"),
            ExpectedLabel(BooleanMetadataLabel.SUPPORT_ACCOUNT, "support account"),
            ExpectedLabel(BooleanMetadataLabel.TAG_EDITABLE, "can edit tag", "you can edit your member tag"),
            ExpectedLabel(BooleanMetadataLabel.TEXT_ONLY_GROUP, "text-only", "text-only group, cannot send media"),
            ExpectedLabel(BooleanMetadataLabel.TON_WALLET_CARD, "TON wallet card"),
            ExpectedLabel(BooleanMetadataLabel.TOPICS_LOCKED, "no new topics", "you cannot create new topics in this group"),
            ExpectedLabel(BooleanMetadataLabel.TRANSLATABLE_CHAT, "translatable"),
            ExpectedLabel(BooleanMetadataLabel.UNOFFICIAL_APP, "unofficial app", "uses an unofficial app"),
            ExpectedLabel(BooleanMetadataLabel.UNREAD_MENTION, "@ mention", "mentions you, unread"),
            ExpectedLabel(BooleanMetadataLabel.UNREAD_POLL_VOTES, "new poll votes", "new poll votes, unread"),
            ExpectedLabel(BooleanMetadataLabel.UPGRADED_GROUP, "upgraded group"),
            ExpectedLabel(BooleanMetadataLabel.USER_ACCESS, "no access", "user not accessible"),
            ExpectedLabel(BooleanMetadataLabel.USER_NOTE, "you have a note", "you have a note on this contact"),
            ExpectedLabel(BooleanMetadataLabel.VERIFIED, "verified"),
            ExpectedLabel(BooleanMetadataLabel.VIEW_AS_TOPICS, "topics", "viewed as topics"),
        )

    @Test
    fun testAllEntriesAreCovered() {
        assertEquals(124, BooleanMetadataLabel.entries.size)
        assertEquals(
            BooleanMetadataLabel.entries.toSet(),
            expectedLabels.map { it.entry }.toSet(),
        )
        assertEquals(BooleanMetadataLabel.entries.size, expectedLabels.size)
    }

    @Test
    fun testMetaSuffixAndContentDescriptionForAllEntries() {
        for (spec in expectedLabels) {
            assertEquals("metaSuffix(true) for ${spec.entry}", " · ${spec.expectedDisplay}", spec.entry.metaSuffix(true).resolveForTest())
            assertNull("metaSuffix(false) for ${spec.entry}", spec.entry.metaSuffix(false))
            assertEquals("contentDescription(true) for ${spec.entry}", spec.expectedSpoken, spec.entry.contentDescription(true).resolveForTest())
            assertNull("contentDescription(false) for ${spec.entry}", spec.entry.contentDescription(false))
        }
    }
}
