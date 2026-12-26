package com.teleflip.app.telegram

import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class TelegramFeatureRequestsTest {
    private var request: TdApi.Function<*>? = null
    private var response: TdApi.Object = TdApi.Ok()
    private val api =
        TelegramFeatures { sent, done ->
            request = sent
            done(response)
        }

    @Test fun serverErrorIsFailure() {
        response = TdApi.Error(403, "CHAT_WRITE_FORBIDDEN")
        api.leave(12) {
            assertTrue(it.isFailure)
            assertEquals("CHAT_WRITE_FORBIDDEN", it.exceptionOrNull()?.message)
        }
    }

    @Test fun unexpectedResponseIsFailure() {
        api.message(12, 44) { assertTrue(it.isFailure) }
    }

    @Test fun deleteDeduplicatesAndPreservesRevoke() {
        api.delete(12, longArrayOf(3, 3, 4), true) { assertTrue(it.isSuccess) }
        val sent = request as TdApi.DeleteMessages
        assertEquals(12L, sent.chatId)
        assertArrayEquals(longArrayOf(3, 4), sent.messageIds)
        assertTrue(sent.revoke)
    }

    @Test fun emptyDeleteNeverReachesServer() {
        api.delete(1, longArrayOf(), false) { assertTrue(it.isFailure) }
        assertNull(request)
    }

    @Test fun pastScheduleNeverReachesServer() {
        api.reschedule(1, 2, TdApi.MessageSchedulingStateSendAtDate(1, 0)) { assertTrue(it.isFailure) }
        assertNull(request)
    }

    @Test fun sendNowUsesNullSchedule() {
        api.reschedule(1, 2, null) { assertTrue(it.isSuccess) }
        assertNull((request as TdApi.EditMessageSchedulingState).schedulingState)
    }

    @Test fun formatUsesUtf16AndPreservesReply() {
        response = TdApi.Message()
        api.sendFormatted(12, "Hi 👋", TdApi.TextEntityTypeBold(), 99) { assertTrue(it.isSuccess) }
        val sent = request as TdApi.SendMessage
        val content = sent.inputMessageContent as TdApi.InputMessageText
        assertEquals(5, content.text.entities.single().length)
        assertEquals(99L, (sent.replyTo as TdApi.InputMessageReplyToMessage).messageId)
    }

    @Test fun blankFormatNeverReachesServer() {
        api.sendFormatted(1, " ", TdApi.TextEntityTypeBold(), 0) { assertTrue(it.isFailure) }
        assertNull(request)
    }

    @Test fun contactRequiresActualPhone() {
        api.sendContact(1, TdApi.Contact("", "Name", "", "", 9)) { assertTrue(it.isFailure) }
        assertNull(request)
    }

    @Test fun invalidTranslationCodeNeverReachesServer() {
        api.translate(1, 2, "English") { assertTrue(it.isFailure) }
        assertNull(request)
    }

    @Test fun privacyRetainsExceptionsAheadOfNewBase() {
        val exception = TdApi.UserPrivacySettingRuleRestrictUsers(longArrayOf(9))
        val rules = TdApi.UserPrivacySettingRules(arrayOf(exception, TdApi.UserPrivacySettingRuleAllowAll()))
        api.setPrivacy(TdApi.UserPrivacySettingShowStatus(), rules, TelegramFeatures.Audience.CONTACTS) { assertTrue(it.isSuccess) }
        val sent = request as TdApi.SetUserPrivacySettingRules
        assertSame(exception, sent.rules.rules[0])
        assertTrue(sent.rules.rules[1] is TdApi.UserPrivacySettingRuleAllowContacts)
        assertTrue(sent.rules.rules[2] is TdApi.UserPrivacySettingRuleRestrictAll)
    }

    @Test fun threadReplyUsesServerDiscussionChatAndTopic() {
        response = TdApi.Message()
        val info =
            TdApi.MessageThreadInfo().apply {
                chatId = 70
                messageThreadId = 80
            }
        api.replyToThread(info, 90, "Reply") { assertTrue(it.isSuccess) }
        val sent = request as TdApi.SendMessage
        assertEquals(70L, sent.chatId)
        assertEquals(80L, (sent.topicId as TdApi.MessageTopicThread).messageThreadId)
        assertEquals(90L, (sent.replyTo as TdApi.InputMessageReplyToMessage).messageId)
    }

    @Test fun forwardOrdersIdsAndKeepsAttribution() {
        response = TdApi.Messages()
        api.forward(1, 2, longArrayOf(9, 3, 9)) { assertTrue(it.isSuccess) }
        val sent = request as TdApi.ForwardMessages
        assertArrayEquals(longArrayOf(3, 9), sent.messageIds)
        assertFalse(sent.sendCopy)
        assertFalse(sent.removeCaption)
    }

    @Test fun emptyForwardNeverReachesServer() {
        api.forward(1, 2, longArrayOf()) { assertTrue(it.isFailure) }
        assertNull(request)
    }

    @Test fun albumRequiresMultipleExistingPhotos() {
        api.sendAlbum(1, listOf("/missing"), "caption", 0) { assertTrue(it.isFailure) }
        assertNull(request)
    }

    @Test fun albumHasOneCaptionAndPreservesReply() {
        val photo = File.createTempFile("teleflip", ".jpg").apply { writeBytes(byteArrayOf(1, 2)) }
        try {
            response = TdApi.Messages()
            api.sendAlbum(1, listOf(photo.path, photo.path), "caption", 55) { assertTrue(it.isSuccess) }
            val sent = request as TdApi.SendMessageAlbum
            assertEquals("caption", (sent.inputMessageContents[0] as TdApi.InputMessagePhoto).caption.text)
            assertEquals("", (sent.inputMessageContents[1] as TdApi.InputMessagePhoto).caption.text)
            assertEquals(55L, (sent.replyTo as TdApi.InputMessageReplyToMessage).messageId)
            assertFalse(sent.options.disableNotification)
            assertNull(sent.options.schedulingState)
        } finally {
            photo.delete()
        }
    }

    @Test fun albumSilentSetsDisableNotification() {
        val photo = File.createTempFile("teleflip", ".jpg").apply { writeBytes(byteArrayOf(1, 2)) }
        try {
            response = TdApi.Messages()
            api.sendAlbum(1, listOf(photo.path, photo.path), "quiet", 0, disableNotification = true) { assertTrue(it.isSuccess) }
            val sent = request as TdApi.SendMessageAlbum
            assertTrue(sent.options.disableNotification)
            assertNull(sent.options.schedulingState)
        } finally {
            photo.delete()
        }
    }

    @Test fun albumScheduledPreservesFutureTimestamp() {
        val photo = File.createTempFile("teleflip", ".jpg").apply { writeBytes(byteArrayOf(1, 2)) }
        val futureSec = (System.currentTimeMillis() / 1000).toInt() + 600
        try {
            response = TdApi.Messages()
            api.sendAlbum(
                1,
                listOf(photo.path, photo.path),
                "later",
                0,
                schedulingState = TdApi.MessageSchedulingStateSendAtDate(futureSec, 0),
            ) { assertTrue(it.isSuccess) }
            val sent = request as TdApi.SendMessageAlbum
            assertFalse(sent.options.disableNotification)
            val scheduled = sent.options.schedulingState as TdApi.MessageSchedulingStateSendAtDate
            assertEquals(futureSec, scheduled.sendDate)
        } finally {
            photo.delete()
        }
    }

    @Test fun albumSendWhenOnlinePreservesSchedulingState() {
        val photo = File.createTempFile("teleflip", ".jpg").apply { writeBytes(byteArrayOf(1, 2)) }
        try {
            response = TdApi.Messages()
            api.sendAlbum(
                1,
                listOf(photo.path, photo.path),
                "online",
                0,
                schedulingState = TdApi.MessageSchedulingStateSendWhenOnline(),
            ) { assertTrue(it.isSuccess) }
            val sent = request as TdApi.SendMessageAlbum
            assertTrue(sent.options.schedulingState is TdApi.MessageSchedulingStateSendWhenOnline)
        } finally {
            photo.delete()
        }
    }

    @Test fun albumPastScheduleTimestampClearsSchedulingState() {
        val photo = File.createTempFile("teleflip", ".jpg").apply { writeBytes(byteArrayOf(1, 2)) }
        try {
            response = TdApi.Messages()
            api.sendAlbum(
                1,
                listOf(photo.path, photo.path),
                "stale",
                0,
                schedulingState = TdApi.MessageSchedulingStateSendAtDate(1, 0),
            ) { assertTrue(it.isSuccess) }
            val sent = request as TdApi.SendMessageAlbum
            assertNull(sent.options.schedulingState)
        } finally {
            photo.delete()
        }
    }

    @Test fun mixedAlbumBuildsPhotoAndVideoWithSpoilerAndCaptionAbove() {
        val photo = File.createTempFile("teleflip_p", ".jpg").apply { writeBytes(byteArrayOf(1, 2)) }
        val video = File.createTempFile("teleflip_v", ".mp4").apply { writeBytes(byteArrayOf(3, 4)) }
        try {
            response = TdApi.Messages()
            api.sendAlbum(
                chatId = 99L,
                items =
                    listOf(
                        AlbumMediaItem(path = photo.path, isVideo = false),
                        AlbumMediaItem(path = video.path, isVideo = true),
                    ),
                caption = "Trip highlights",
                replyId = 12L,
                disableNotification = true,
                hasSpoiler = true,
                showCaptionAboveMedia = true,
            ) { assertTrue(it.isSuccess) }
            val sent = request as TdApi.SendMessageAlbum
            assertEquals(99L, sent.chatId)
            assertTrue(sent.options.disableNotification)
            assertEquals(2, sent.inputMessageContents.size)

            val first = sent.inputMessageContents[0] as TdApi.InputMessagePhoto
            assertEquals("Trip highlights", first.caption.text)
            assertTrue(first.hasSpoiler)
            assertTrue(first.showCaptionAboveMedia)

            val second = sent.inputMessageContents[1] as TdApi.InputMessageVideo
            assertEquals("", second.caption.text)
            assertTrue(second.hasSpoiler)
            assertFalse(second.showCaptionAboveMedia)
            assertEquals(video.path, (second.video.video as TdApi.InputFileLocal).path)
        } finally {
            photo.delete()
            video.delete()
        }
    }

    @Test fun mixedAlbumWithVideoFirstAppliesCaptionAboveToVideo() {
        val video = File.createTempFile("teleflip_v", ".mp4").apply { writeBytes(byteArrayOf(3, 4)) }
        val photo = File.createTempFile("teleflip_p", ".jpg").apply { writeBytes(byteArrayOf(1, 2)) }
        try {
            response = TdApi.Messages()
            api.sendAlbum(
                chatId = 99L,
                items =
                    listOf(
                        AlbumMediaItem(path = video.path, isVideo = true),
                        AlbumMediaItem(path = photo.path, isVideo = false),
                    ),
                caption = "Video first",
                replyId = 0L,
                hasSpoiler = false,
                showCaptionAboveMedia = true,
            ) { assertTrue(it.isSuccess) }
            val sent = request as TdApi.SendMessageAlbum
            val first = sent.inputMessageContents[0] as TdApi.InputMessageVideo
            val second = sent.inputMessageContents[1] as TdApi.InputMessagePhoto
            assertTrue(first.showCaptionAboveMedia)
            assertFalse(first.hasSpoiler)
            assertFalse(second.showCaptionAboveMedia)
            assertFalse(second.hasSpoiler)
        } finally {
            video.delete()
            photo.delete()
        }
    }

    @Test fun passwordChangePreservesRecoveryEmail() {
        response = TdApi.PasswordState()
        api.setPassword("old", "new", "hint") { assertTrue(it.isSuccess) }
        val sent = request as TdApi.SetPassword
        assertFalse(sent.setRecoveryEmailAddress)
        assertEquals("old", sent.oldPassword)
    }

    @Test fun callbackPreservesPayloadAndMessage() {
        response = TdApi.CallbackQueryAnswer()
        api.callback(1, 2, byteArrayOf(3, 4)) { assertTrue(it.isSuccess) }
        val sent = request as TdApi.GetCallbackQueryAnswer
        assertEquals(2L, sent.messageId)
        assertArrayEquals(byteArrayOf(3, 4), (sent.payload as TdApi.CallbackQueryPayloadData).data)
    }

    @Test fun starSubscriptionsQueryPassesExpiringFlagAndOffset() {
        response = TdApi.StarSubscriptions(TdApi.StarAmount(250, 0), emptyArray(), 0, "next_1")
        api.starSubscriptions(onlyExpiring = true, offset = "cursor_0") { result ->
            assertTrue(result.isSuccess)
            assertEquals("next_1", result.getOrNull()?.nextOffset)
        }
        val sent = request as TdApi.GetStarSubscriptions
        assertTrue(sent.onlyExpiring)
        assertEquals("cursor_0", sent.offset)
    }

    @Test fun editStarSubscriptionSendsCancelAndRejectsBlankId() {
        api.editStarSubscription("  ", true) { assertTrue(it.isFailure) }
        assertNull(request)

        response = TdApi.Ok()
        api.editStarSubscription("sub_42", true) { assertTrue(it.isSuccess) }
        val sent = request as TdApi.EditStarSubscription
        assertEquals("sub_42", sent.subscriptionId)
        assertTrue(sent.isCanceled)
    }

    @Test fun reuseStarSubscriptionSendsIdAndRejectsBlankId() {
        api.reuseStarSubscription("") { assertTrue(it.isFailure) }
        assertNull(request)

        response = TdApi.Ok()
        api.reuseStarSubscription("sub_99") { assertTrue(it.isSuccess) }
        val sent = request as TdApi.ReuseStarSubscription
        assertEquals("sub_99", sent.subscriptionId)
    }

    @Test fun checkPremiumGiftCodeSendsTrimmedCodeAndRejectsBlank() {
        api.checkPremiumGiftCode("   ") { assertTrue(it.isFailure) }
        assertNull(request)

        response =
            TdApi.PremiumGiftCodeInfo(
                null,
                1_700_000_000,
                true,
                0L,
                3,
                0,
                0L,
                0,
            )
        api.checkPremiumGiftCode("  GIFT_ABC123  ") { result ->
            assertTrue(result.isSuccess)
            assertEquals(3, result.getOrNull()?.monthCount)
        }
        val sent = request as TdApi.CheckPremiumGiftCode
        assertEquals("GIFT_ABC123", sent.code)
    }

    @Test fun applyPremiumGiftCodeSendsTrimmedCodeAndRejectsBlank() {
        api.applyPremiumGiftCode("") { assertTrue(it.isFailure) }
        assertNull(request)

        response = TdApi.Ok()
        api.applyPremiumGiftCode("  GIFT_ABC123  ") { assertTrue(it.isSuccess) }
        val sent = request as TdApi.ApplyPremiumGiftCode
        assertEquals("GIFT_ABC123", sent.code)
    }

    @Test fun messageViewersSendsRequestAndMapsViewers() {
        response =
            TdApi.MessageViewers(
                arrayOf(
                    TdApi.MessageViewer(101L, 1_700_000_100),
                    TdApi.MessageViewer(202L, 1_700_000_200),
                ),
            )
        api.messageViewers(55L, 77L) { result ->
            assertTrue(result.isSuccess)
            val viewers = result.getOrThrow()
            assertEquals(2, viewers.size)
            assertEquals(101L, viewers[0].userId)
            assertEquals(1_700_000_100, viewers[0].viewDate)
            assertEquals(202L, viewers[1].userId)
        }
        val sent = request as TdApi.GetMessageViewers
        assertEquals(55L, sent.chatId)
        assertEquals(77L, sent.messageId)
    }

    @Test fun messageViewersPropagatesErrorAndUnexpectedResponse() {
        response = TdApi.Error(400, "MESSAGE_TOO_OLD")
        api.messageViewers(55L, 77L) { result ->
            assertTrue(result.isFailure)
            assertEquals("MESSAGE_TOO_OLD", result.exceptionOrNull()?.message)
        }

        response = TdApi.Ok()
        api.messageViewers(55L, 77L) { result ->
            assertTrue(result.isFailure)
        }
    }

    @Test fun messageReadDateSendsRequestAndReturnsReadState() {
        response = TdApi.MessageReadDateRead(1_700_000_500)
        api.messageReadDate(88L, 99L) { result ->
            assertTrue(result.isSuccess)
            val state = result.getOrThrow() as TdApi.MessageReadDateRead
            assertEquals(1_700_000_500, state.readDate)
        }
        val sent = request as TdApi.GetMessageReadDate
        assertEquals(88L, sent.chatId)
        assertEquals(99L, sent.messageId)
    }

    @Test fun messageReadDatePropagatesErrorAndUnexpectedResponse() {
        response = TdApi.Error(403, "CHAT_ACTION_FORBIDDEN")
        api.messageReadDate(88L, 99L) { result ->
            assertTrue(result.isFailure)
            assertEquals("CHAT_ACTION_FORBIDDEN", result.exceptionOrNull()?.message)
        }

        response = TdApi.Ok()
        api.messageReadDate(88L, 99L) { result ->
            assertTrue(result.isFailure)
        }
    }
}
