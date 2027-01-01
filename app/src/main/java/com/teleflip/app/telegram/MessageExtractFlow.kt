package com.teleflip.app.telegram

import com.teleflip.app.calls.CallLabels
import com.teleflip.app.model.ChecklistTask
import com.teleflip.app.model.ContactCardLabel
import com.teleflip.app.model.DiceGamePolicy
import com.teleflip.app.model.GiveawayBoostPolicy
import com.teleflip.app.model.InvoicePaymentPolicy
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageContentLabel
import com.teleflip.app.model.MessageFormatting
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.PollCountryCodesLabel
import com.teleflip.app.model.ServiceMessageLabel
import com.teleflip.app.model.StarGiftPolicy
import com.teleflip.app.model.UiText
import com.teleflip.app.model.VenuePolicy
import org.drinkless.tdlib.TdApi

/**
 * Pure message-content extraction: sticker/transcript/formatting/
 * mime/caption/star/spoiler fields, location and invoice field
 * application, media-type mapping, and the message-text labels
 * (incl. invoice, giveaway and gift rows), extracted verbatim
 * from TelegramManager (CODE-01 slice 106). No state and no
 * seams: every helper is a pure function of its TDLib content.
 * TelegramManager keeps delegating stubs with the original
 * signatures and visibility.
 */
class MessageExtractFlow(
    private val resolveText: (UiText) -> String = { uiText ->
        when (uiText) {
            is UiText.Dynamic -> uiText.value
            else -> error("UiText resolver not configured for $uiText")
        }
    },
) {
    private val remainingContent = RemainingContentFlow()

    fun extractStickerInfo(content: TdApi.MessageContent?): Triple<String, Boolean, Long> {
        if (content == null) return Triple("", false, 0L)
        if (content.constructor == TdApi.MessageSticker.CONSTRUCTOR) {
            val sticker = (content as TdApi.MessageSticker).sticker
            if (sticker != null) {
                val emoji = sticker.emoji ?: ""
                // Slice 684: TDLib has no StickerFullTypePremium;
                // a premium sticker is a regular sticker carrying
                // a premiumAnimation file (same signal the inline
                // mapping uses). The old class-name check could
                // never match, so isPremiumSticker was always
                // false and the premium effect never fired.
                val isPremium =
                    (sticker.fullType as? TdApi.StickerFullTypeRegular)?.premiumAnimation != null
                return Triple(emoji, isPremium, sticker.setId)
            }
        }
        return Triple("", false, 0L)
    }

    fun extractVoiceTranscript(content: TdApi.MessageContent?): String {
        if (content is TdApi.MessageVoiceNote) {
            val result = content.voiceNote?.speechRecognitionResult ?: return ""
            return when (result.constructor) {
                TdApi.SpeechRecognitionResultText.CONSTRUCTOR -> {
                    (result as TdApi.SpeechRecognitionResultText).text ?: ""
                }
                TdApi.SpeechRecognitionResultPending.CONSTRUCTOR -> {
                    (result as TdApi.SpeechRecognitionResultPending).partialText ?: ""
                }
                else -> ""
            }
        }
        return ""
    }

    fun extractFormatting(content: TdApi.MessageContent?): List<MessageFormatting> {
        val formatted =
            when (content) {
                is TdApi.MessageText -> content.text
                is TdApi.MessagePhoto -> content.caption
                is TdApi.MessageVideo -> content.caption
                is TdApi.MessageAnimation -> content.caption
                is TdApi.MessageDocument -> content.caption
                is TdApi.MessageAudio -> content.caption
                is TdApi.MessageVoiceNote -> content.caption
                is TdApi.MessagePaidMedia -> content.caption
                else -> null
            }
        return formatted?.entities.orEmpty().mapNotNull { entity ->
            val kind =
                when (entity.type) {
                    is TdApi.TextEntityTypeBold -> "bold"
                    is TdApi.TextEntityTypeItalic -> "italic"
                    is TdApi.TextEntityTypeUnderline -> "underline"
                    is TdApi.TextEntityTypeStrikethrough -> "strike"
                    is TdApi.TextEntityTypeCode, is TdApi.TextEntityTypePre, is TdApi.TextEntityTypePreCode -> "code"
                    is TdApi.TextEntityTypeSpoiler -> "spoiler"
                    is TdApi.TextEntityTypeUrl, is TdApi.TextEntityTypeTextUrl -> "url"
                    is TdApi.TextEntityTypeMention, is TdApi.TextEntityTypeMentionName -> "mention"
                    is TdApi.TextEntityTypeBlockQuote, is TdApi.TextEntityTypeExpandableBlockQuote -> "blockquote"
                    is TdApi.TextEntityTypeHashtag -> "hashtag"
                    is TdApi.TextEntityTypeCashtag -> "cashtag"
                    is TdApi.TextEntityTypeBotCommand -> "botcommand"
                    is TdApi.TextEntityTypeEmailAddress -> "email"
                    is TdApi.TextEntityTypePhoneNumber -> "phone"
                    is TdApi.TextEntityTypeBankCardNumber -> "bankcard"
                    is TdApi.TextEntityTypeTonAddress -> "ton"
                    is TdApi.TextEntityTypeMediaTimestamp -> "timestamp"
                    is TdApi.TextEntityTypeDateTime -> "datetime"
                    is TdApi.TextEntityTypeCustomEmoji -> "customemoji"
                    else -> return@mapNotNull null
                }
            val start = entity.offset.toLong()
            val end = start + entity.length
            if (start < 0 || entity.length <= 0 || end > formatted!!.text.length) return@mapNotNull null
            val url = (entity.type as? TdApi.TextEntityTypeTextUrl)?.url ?: if (kind == "url") formatted!!.text.substring(entity.offset, end.toInt()) else ""
            val userId = (entity.type as? TdApi.TextEntityTypeMentionName)?.userId ?: 0L
            MessageFormatting(entity.offset, entity.length, kind, url, userId)
        }
    }

    fun extractMediaMimeType(content: TdApi.MessageContent?): String =
        when (content) {
            is TdApi.MessageDocument -> content.document.mimeType.orEmpty()
            is TdApi.MessageAudio -> content.audio.mimeType.orEmpty()
            is TdApi.MessageVideo -> content.video.mimeType.orEmpty()
            is TdApi.MessageAnimation -> content.animation.mimeType.orEmpty()
            is TdApi.MessagePaidMedia ->
                when (val paid = content.media.orEmpty().firstOrNull { it is TdApi.PaidMediaPhoto || it is TdApi.PaidMediaVideo }) {
                    is TdApi.PaidMediaVideo -> paid.video?.mimeType.orEmpty().ifBlank { "video/mp4" }
                    else -> ""
                }
            else -> ""
        }

    fun extractPaidMediaCount(content: TdApi.MessageContent?): Int = if (content is TdApi.MessagePaidMedia) content.media?.size ?: 0 else 0

    fun extractStarCount(content: TdApi.MessageContent?): Long {
        if (content == null) return 0L
        return if (content.constructor == TdApi.MessagePaidMedia.CONSTRUCTOR) {
            (content as TdApi.MessagePaidMedia).starCount
        } else {
            0L
        }
    }

    fun extractIsPaidMediaLocked(content: TdApi.MessageContent?): Boolean {
        if (content == null) return false
        if (content.constructor == TdApi.MessagePaidMedia.CONSTRUCTOR) {
            val paidMedia = content as TdApi.MessagePaidMedia
            if (paidMedia.media.isEmpty()) return true
            return paidMedia.media.any { it.constructor == TdApi.PaidMediaPreview.CONSTRUCTOR }
        }
        return false
    }

    fun extractHasSpoiler(content: TdApi.MessageContent?): Boolean =
        when (content) {
            is TdApi.MessagePhoto -> content.hasSpoiler
            is TdApi.MessageVideo -> content.hasSpoiler
            is TdApi.MessageAnimation -> content.hasSpoiler
            else -> false
        }

    fun extractMediaCaption(content: TdApi.MessageContent?): String {
        val formattedText =
            when (content) {
                is TdApi.MessagePhoto -> content.caption
                is TdApi.MessageDocument -> content.caption
                is TdApi.MessageVideo -> content.caption
                is TdApi.MessageAnimation -> content.caption
                is TdApi.MessageAudio -> content.caption
                is TdApi.MessagePaidMedia -> content.caption
                else -> null
            }
        return formattedText?.text.orEmpty()
    }

    private val mediaTypeByConstructor =
        mapOf(
            TdApi.MessageContact.CONSTRUCTOR to MediaType.CONTACT,
            TdApi.MessageVoiceNote.CONSTRUCTOR to MediaType.VOICE,
            TdApi.MessageAudio.CONSTRUCTOR to MediaType.AUDIO,
            TdApi.MessageLocation.CONSTRUCTOR to MediaType.LOCATION,
            TdApi.MessageLiveLocation.CONSTRUCTOR to MediaType.LOCATION,
            TdApi.MessageVenue.CONSTRUCTOR to MediaType.LOCATION,
            TdApi.MessagePhoto.CONSTRUCTOR to MediaType.PHOTO,
            TdApi.MessageDocument.CONSTRUCTOR to MediaType.DOCUMENT,
            TdApi.MessageSticker.CONSTRUCTOR to MediaType.STICKER,
            TdApi.MessageVideo.CONSTRUCTOR to MediaType.VIDEO,
            TdApi.MessageVideoNote.CONSTRUCTOR to MediaType.VIDEO,
            TdApi.MessageAnimation.CONSTRUCTOR to MediaType.ANIMATION,
            TdApi.MessagePoll.CONSTRUCTOR to MediaType.POLL,
            TdApi.MessagePaidMedia.CONSTRUCTOR to MediaType.PAID_MEDIA,
            TdApi.MessageInvoice.CONSTRUCTOR to MediaType.INVOICE,
            TdApi.MessagePaymentSuccessful.CONSTRUCTOR to MediaType.PAYMENT_RECEIPT,
            TdApi.MessagePaymentSuccessfulBot.CONSTRUCTOR to MediaType.PAYMENT_RECEIPT,
            TdApi.MessagePremiumGiftCode.CONSTRUCTOR to MediaType.PREMIUM_GIFT_CODE,
            TdApi.MessageGift.CONSTRUCTOR to MediaType.STAR_GIFT,
            TdApi.MessageUpgradedGift.CONSTRUCTOR to MediaType.STAR_GIFT,
            TdApi.MessageChecklist.CONSTRUCTOR to MediaType.CHECKLIST,
        )

    // Refresh coordinates/live state on a content update; other
    // content types keep the row's existing location fields.
    fun applyLocationFields(
        model: MessageModel,
        content: TdApi.MessageContent?,
    ): MessageModel =
        when (content) {
            is TdApi.MessageLocation ->
                model.withSecondaryMetadata {
                    it.copy(
                        latitude = extractLatitude(content),
                        longitude = extractLongitude(content),
                        locationAccuracyMeters = extractLocationAccuracy(content),
                    )
                }
            is TdApi.MessageVenue ->
                model.withSecondaryMetadata {
                    it.copy(
                        latitude = extractLatitude(content),
                        longitude = extractLongitude(content),
                        locationAccuracyMeters = extractLocationAccuracy(content),
                        venueTitle = content.venue?.title ?: model.venueTitle,
                        venueAddress = content.venue?.address ?: model.venueAddress,
                        venueType = content.venue?.type ?: model.venueType,
                    )
                }
            is TdApi.MessageLiveLocation ->
                model.withSecondaryMetadata {
                    it.copy(
                        latitude = extractLatitude(content),
                        longitude = extractLongitude(content),
                        locationAccuracyMeters = extractLocationAccuracy(content),
                        livePeriodSeconds = content.location?.livePeriod ?: model.livePeriodSeconds,
                        liveExpiresInSeconds = content.expiresIn,
                        liveHeadingDegrees = content.location?.heading ?: model.liveHeadingDegrees,
                        liveProximityRadiusMeters = content.location?.proximityAlertRadius ?: model.liveProximityRadiusMeters,
                    )
                }
            else -> model
        }

    // Static pin and live share carry coordinates in different
    // TDLib types (MessageLocation vs MessageLiveLocation.location).
    fun extractLatitude(content: TdApi.MessageContent?): Double =
        when (content) {
            is TdApi.MessageLocation -> content.location?.latitude ?: 0.0
            is TdApi.MessageVenue -> content.venue?.location?.latitude ?: 0.0
            is TdApi.MessageLiveLocation -> content.location?.location?.latitude ?: 0.0
            else -> 0.0
        }

    fun extractLongitude(content: TdApi.MessageContent?): Double =
        when (content) {
            is TdApi.MessageLocation -> content.location?.longitude ?: 0.0
            is TdApi.MessageVenue -> content.venue?.location?.longitude ?: 0.0
            is TdApi.MessageLiveLocation -> content.location?.location?.longitude ?: 0.0
            else -> 0.0
        }

    // Pin precision (Location.horizontalAccuracy, slice 583);
    // 0 when TDLib does not know it. Display only.
    fun extractLocationAccuracy(content: TdApi.MessageContent?): Double =
        when (content) {
            is TdApi.MessageLocation -> content.location?.horizontalAccuracy ?: 0.0
            is TdApi.MessageVenue -> content.venue?.location?.horizontalAccuracy ?: 0.0
            is TdApi.MessageLiveLocation -> content.location?.location?.horizontalAccuracy ?: 0.0
            else -> 0.0
        }

    fun applyInvoiceFields(
        model: MessageModel,
        content: TdApi.MessageContent?,
    ): MessageModel =
        when (content) {
            is TdApi.MessageInvoice ->
                model.withSecondaryMetadata {
                    it.copy(
                        invoiceTitle = content.productInfo?.title.orEmpty(),
                        invoiceDescription = content.productInfo?.description?.text.orEmpty(),
                        invoiceCurrency = content.currency.orEmpty(),
                        invoiceTotalAmount = content.totalAmount,
                        invoiceIsTest = content.isTest,
                        invoiceNeedShippingAddress = content.needShippingAddress,
                        invoiceReceiptMessageId = content.receiptMessageId,
                    )
                }
            is TdApi.MessagePaymentSuccessful ->
                model.withSecondaryMetadata {
                    it.copy(
                        invoiceTitle = content.invoiceName.orEmpty(),
                        invoiceCurrency = content.currency.orEmpty(),
                        invoiceTotalAmount = content.totalAmount,
                        paymentReceiptInvoiceChatId = content.invoiceChatId,
                        paymentReceiptInvoiceMessageId = content.invoiceMessageId,
                        paymentReceiptIsRecurring = content.isRecurring,
                        paymentReceiptIsFirstRecurring = content.isFirstRecurring,
                    )
                }
            is TdApi.MessagePaymentSuccessfulBot ->
                model.withSecondaryMetadata {
                    it.copy(
                        invoiceCurrency = content.currency.orEmpty(),
                        invoiceTotalAmount = content.totalAmount,
                        paymentReceiptIsRecurring = content.isRecurring,
                        paymentReceiptIsFirstRecurring = content.isFirstRecurring,
                    )
                }
            else -> model
        }

    fun applyChecklistFields(
        model: MessageModel,
        content: TdApi.MessageContent?,
    ): MessageModel {
        val list = (content as? TdApi.MessageChecklist)?.list ?: return model
        val tasks =
            list.tasks.orEmpty().map { task ->
                ChecklistTask(
                    id = task.id,
                    text = task.text?.text.orEmpty(),
                    isDone = task.completedBy != null,
                    completionDateSeconds = if (task.completedBy != null) task.completionDate else 0,
                )
            }
        return model.withSecondaryMetadata {
            it.copy(
                checklistTitle = list.title?.text.orEmpty(),
                checklistTasks = tasks,
                checklistOthersCanAddTasks = list.othersCanAddTasks,
                checklistCanAddTasks = list.canAddTasks,
                checklistOthersCanMarkTasksAsDone = list.othersCanMarkTasksAsDone,
                checklistCanMarkTasksAsDone = list.canMarkTasksAsDone,
            )
        }
    }

    fun isExpiredMediaContent(content: TdApi.MessageContent?): Boolean =
        when (content) {
            is TdApi.MessageExpiredPhoto,
            is TdApi.MessageExpiredVideo,
            is TdApi.MessageExpiredVoiceNote,
            is TdApi.MessageExpiredVideoNote,
            -> true
            else -> false
        }

    fun isNonEditContentUpdate(content: TdApi.MessageContent): Boolean =
        when (content) {
            is TdApi.MessageLiveLocation,
            is TdApi.MessageInvoice,
            is TdApi.MessagePaymentSuccessful,
            is TdApi.MessagePaymentSuccessfulBot,
            is TdApi.MessageExpiredPhoto,
            is TdApi.MessageExpiredVideo,
            is TdApi.MessageExpiredVoiceNote,
            is TdApi.MessageExpiredVideoNote,
            is TdApi.MessageChecklist,
            -> true
            else -> false
        }

    fun extractMediaType(content: TdApi.MessageContent?): MediaType {
        if (content == null) return MediaType.NONE
        return mediaTypeByConstructor[content.constructor] ?: MediaType.NONE
    }

    private fun invoiceOrReceiptText(content: TdApi.MessageContent): String? =
        when (content.constructor) {
            TdApi.MessageInvoice.CONSTRUCTOR -> {
                val invoice = content as TdApi.MessageInvoice
                InvoicePaymentPolicy.formatInvoiceText(
                    InvoicePaymentPolicy.InvoiceDisplay(
                        title = invoice.productInfo?.title.orEmpty(),
                        description = invoice.productInfo?.description?.text.orEmpty(),
                        currency = invoice.currency.orEmpty(),
                        totalAmount = invoice.totalAmount,
                        isTest = invoice.isTest,
                        isPaid = invoice.receiptMessageId != 0L,
                        needShippingAddress = invoice.needShippingAddress,
                    ),
                )
            }
            TdApi.MessagePaymentSuccessful.CONSTRUCTOR -> {
                val payment = content as TdApi.MessagePaymentSuccessful
                InvoicePaymentPolicy.formatReceiptText(
                    InvoicePaymentPolicy.ReceiptDisplay(
                        invoiceName = payment.invoiceName.orEmpty(),
                        currency = payment.currency.orEmpty(),
                        totalAmount = payment.totalAmount,
                        isRecurring = payment.isRecurring,
                        isFirstRecurring = payment.isFirstRecurring,
                    ),
                )
            }
            TdApi.MessagePaymentSuccessfulBot.CONSTRUCTOR -> {
                val payment = content as TdApi.MessagePaymentSuccessfulBot
                InvoicePaymentPolicy.formatReceiptText(
                    InvoicePaymentPolicy.ReceiptDisplay(
                        invoiceName = "",
                        currency = payment.currency.orEmpty(),
                        totalAmount = payment.totalAmount,
                        isRecurring = payment.isRecurring,
                        isFirstRecurring = payment.isFirstRecurring,
                    ),
                )
            }
            else -> null
        }

    /** Giveaway announcement row; parameters flattened. */
    private fun giveawayAnnouncementText(giveaway: TdApi.MessageGiveaway): String {
        val params = giveaway.parameters
        return GiveawayBoostPolicy.giveawayLabel(
            GiveawayBoostPolicy.Giveaway(
                winnerCount = giveaway.winnerCount,
                monthCount =
                    (giveaway.prize as? TdApi.GiveawayPrizePremium)
                        ?.monthCount ?: 0,
                starCount =
                    (giveaway.prize as? TdApi.GiveawayPrizeStars)
                        ?.starCount ?: 0,
                winnersSelectionDate = params?.winnersSelectionDate ?: 0,
                prizeDescription = params?.prizeDescription.orEmpty(),
                onlyNewMembers = params?.onlyNewMembers ?: false,
                hasPublicWinners = params?.hasPublicWinners ?: false,
                additionalChatCount = params?.additionalChatIds?.size ?: 0,
                countryCodes =
                    PollCountryCodesLabel.encode(params?.countryCodes),
            ),
        )
    }

    /**
     * C13: giveaway, gift-code, gifted-Premium/Stars and
     * chat-boost message rows; null for other content.
     */
    private fun giveawayBoostText(content: TdApi.MessageContent): String? =
        when (content.constructor) {
            TdApi.MessageGiveaway.CONSTRUCTOR ->
                giveawayAnnouncementText(content as TdApi.MessageGiveaway)
            TdApi.MessageGiveawayWinners.CONSTRUCTOR -> {
                val winners = content as TdApi.MessageGiveawayWinners
                GiveawayBoostPolicy.winnersLabel(
                    GiveawayBoostPolicy.Winners(
                        winnerCount = winners.winnerCount,
                        monthCount =
                            (
                                winners.prize as?
                                    TdApi.GiveawayPrizePremium
                            )
                                ?.monthCount ?: 0,
                        starCount =
                            (
                                winners.prize as?
                                    TdApi.GiveawayPrizeStars
                            )
                                ?.starCount ?: 0,
                        unclaimedPrizeCount = winners.unclaimedPrizeCount,
                        wasRefunded = winners.wasRefunded,
                        prizeDescription = winners.prizeDescription.orEmpty(),
                        onlyNewMembers = winners.onlyNewMembers,
                        actualWinnersSelectionDate =
                            winners.actualWinnersSelectionDate,
                        additionalChatCount = winners.additionalChatCount,
                    ),
                )
            }
            TdApi.MessageGiveawayCompleted.CONSTRUCTOR -> {
                val done = content as TdApi.MessageGiveawayCompleted
                GiveawayBoostPolicy.completedLabel(
                    done.winnerCount,
                    done.isStarGiveaway,
                    done.unclaimedPrizeCount,
                )
            }
            TdApi.MessageGiveawayCreated.CONSTRUCTOR -> {
                val created = content as TdApi.MessageGiveawayCreated
                if (created.starCount > 0) {
                    "🎁 [Stars giveaway created: ${created.starCount} Stars]"
                } else {
                    "🎁 [Giveaway created]"
                }
            }
            TdApi.MessageGiveawayPrizeStars.CONSTRUCTOR -> {
                val prize = content as TdApi.MessageGiveawayPrizeStars
                GiveawayBoostPolicy.starsLabel(
                    prize.starCount,
                    wonInGiveaway = true,
                    isUnclaimed = prize.isUnclaimed,
                )
            }
            else -> null
        }

    private fun giftBoostText(content: TdApi.MessageContent): String? =
        when (content.constructor) {
            TdApi.MessagePremiumGiftCode.CONSTRUCTOR -> {
                val gift = content as TdApi.MessagePremiumGiftCode
                GiveawayBoostPolicy.giftCodeLabel(
                    gift.monthCount,
                    gift.dayCount,
                    gift.isFromGiveaway,
                    gift.isUnclaimed,
                )
            }
            TdApi.MessageGiftedPremium.CONSTRUCTOR -> {
                val gift = content as TdApi.MessageGiftedPremium
                GiveawayBoostPolicy.giftedPremiumLabel(
                    gift.monthCount,
                    gift.dayCount,
                )
            }
            TdApi.MessageGiftedStars.CONSTRUCTOR ->
                GiveawayBoostPolicy.starsLabel(
                    (content as TdApi.MessageGiftedStars).starCount,
                    wonInGiveaway = false,
                )
            TdApi.MessageGift.CONSTRUCTOR -> {
                val gift = content as TdApi.MessageGift
                StarGiftPolicy.messageGiftLabel(
                    StarGiftPolicy.GiftMessageSummary(
                        emoji = gift.gift?.sticker?.emoji.orEmpty(),
                        starCount = gift.gift?.starCount ?: 0L,
                        noteText = gift.text?.text.orEmpty(),
                        isUpgraded = gift.wasUpgraded,
                        uniqueNumber = gift.uniqueGiftNumber,
                        isSaved = gift.isSaved,
                        wasConverted = gift.wasConverted,
                        wasRefunded = gift.wasRefunded,
                        isPrivate = gift.isPrivate,
                        canBeUpgraded = gift.canBeUpgraded,
                    ),
                )
            }
            TdApi.MessageUpgradedGift.CONSTRUCTOR -> {
                val upgraded = content as TdApi.MessageUpgradedGift
                StarGiftPolicy.upgradedGiftLabel(
                    StarGiftPolicy.UpgradedGiftMessageSummary(
                        title = upgraded.gift?.title.orEmpty(),
                        name = upgraded.gift?.name.orEmpty(),
                        emoji = upgraded.gift?.model?.sticker?.emoji.orEmpty(),
                        uniqueNumber = upgraded.gift?.number ?: 0,
                        noteText = upgraded.text?.text.orEmpty(),
                        isSaved = upgraded.isSaved,
                        isPrivate = upgraded.isPrivate,
                        wasTransferred = upgraded.wasTransferred,
                    ),
                )
            }
            TdApi.MessageChatBoost.CONSTRUCTOR ->
                GiveawayBoostPolicy.boostLabel(
                    (content as TdApi.MessageChatBoost).boostCount,
                )
            else -> null
        }

    fun extractMessageTextForMessage(msg: TdApi.Message?): String {
        if (msg == null) return ""
        // Ephemeral content replaces the regular content.
        val content = msg.ephemeralContent?.content ?: msg.content
        val call = content as? TdApi.MessageCall
        if (call != null) {
            return CallLabels.inlineCallMessageText(
                isOutgoing = msg.isOutgoing,
                isVideo = call.isVideo,
                discardReason = call.discardReason,
                durationSec = call.duration,
            )
        }
        return extractMessageText(content)
    }

    fun extractMessageText(content: TdApi.MessageContent?): String {
        if (content == null) return ""
        giveawayBoostText(content)?.let { return it }
        giftBoostText(content)?.let { return it }
        invoiceOrReceiptText(content)?.let { return it }
        serviceMessageText(content)?.let { return resolveText(it) }
        contentMessageText(content)?.let { return resolveText(it) }
        remainingContent.text(content)?.let { return resolveText(it) }
        return when (content.constructor) {
            TdApi.MessageText.CONSTRUCTOR -> (content as TdApi.MessageText).text.text
            TdApi.MessagePhoto.CONSTRUCTOR -> "📷 [Photo] " + (content as TdApi.MessagePhoto).caption.text
            TdApi.MessageContact.CONSTRUCTOR -> {
                val c = (content as TdApi.MessageContact).contact
                resolveText(
                    ContactCardLabel.format(
                        firstName = c.firstName.orEmpty(),
                        lastName = c.lastName.orEmpty(),
                        phoneNumber = c.phoneNumber.orEmpty(),
                        hasVcard = !c.vcard.isNullOrBlank(),
                    ),
                )
            }
            TdApi.MessageVoiceNote.CONSTRUCTOR -> "🎤 [Voice Note]"
            TdApi.MessageLocation.CONSTRUCTOR -> "📍 [Location]"
            TdApi.MessageVenue.CONSTRUCTOR -> {
                val venue = (content as TdApi.MessageVenue).venue
                VenuePolicy.label(venue?.title ?: "", venue?.address ?: "", venue?.type ?: "")
            }
            TdApi.MessageLiveLocation.CONSTRUCTOR ->
                if ((content as TdApi.MessageLiveLocation).expiresIn > 0) {
                    "📍 [Live location]"
                } else {
                    "📍 [Live location ended]"
                }
            TdApi.MessageAudio.CONSTRUCTOR -> "🎵 [Audio]"
            TdApi.MessageVideo.CONSTRUCTOR -> "📹 [Video] " + (content as TdApi.MessageVideo).caption.text
            TdApi.MessageVideoNote.CONSTRUCTOR -> "📹 [Video]"
            TdApi.MessageAnimation.CONSTRUCTOR -> "🎞️ [GIF] " + (content as TdApi.MessageAnimation).caption.text
            TdApi.MessagePoll.CONSTRUCTOR -> "📊 [Poll]"
            TdApi.MessageDocument.CONSTRUCTOR -> "📄 " + (content as TdApi.MessageDocument).document.fileName
            TdApi.MessageSticker.CONSTRUCTOR -> {
                val emoji = (content as TdApi.MessageSticker).sticker?.emoji ?: ""
                if (emoji.isNotBlank()) "🎨 [Sticker $emoji]" else "🎨 [Sticker]"
            }
            TdApi.MessagePaidMedia.CONSTRUCTOR -> {
                val paid = content as TdApi.MessagePaidMedia
                val isLocked = extractIsPaidMediaLocked(content)
                val lockTag = if (isLocked) "🔒 Locked" else "🔓 Unlocked"
                val count = extractPaidMediaCount(content)
                val countTag = if (count > 1) " • $count items" else ""
                val cap = paid.caption.text
                val base = "⭐ ${paid.starCount} Stars$countTag • $lockTag"
                if (cap.isNotBlank()) "$base • $cap" else base
            }
            TdApi.MessageCall.CONSTRUCTOR -> {
                val call = content as TdApi.MessageCall
                CallLabels.inlineCallMessageText(
                    isOutgoing = false,
                    isVideo = call.isVideo,
                    discardReason = call.discardReason,
                    durationSec = call.duration,
                )
            }
            TdApi.MessagePinMessage.CONSTRUCTOR -> "📌 [Pinned a message]"
            TdApi.MessageChatAddMembers.CONSTRUCTOR -> "👥 [Added member(s)]"
            TdApi.MessageChatJoinByLink.CONSTRUCTOR -> "👥 [Joined via invite link]"
            TdApi.MessageChatJoinByRequest.CONSTRUCTOR -> "👥 [Joined the chat]"
            TdApi.MessageChatDeleteMember.CONSTRUCTOR -> "👤 [Left the chat]"
            TdApi.MessageChatChangeTitle.CONSTRUCTOR -> "✏️ [Changed title to \"${(content as TdApi.MessageChatChangeTitle).title}\"]"
            TdApi.MessageChatChangePhoto.CONSTRUCTOR -> "🖼️ [Changed chat photo]"
            TdApi.MessageChatDeletePhoto.CONSTRUCTOR -> "🖼️ [Removed chat photo]"
            TdApi.MessageScreenshotTaken.CONSTRUCTOR -> "📸 [Took a screenshot]"
            TdApi.MessageAnimatedEmoji.CONSTRUCTOR -> (content as TdApi.MessageAnimatedEmoji).emoji.ifBlank { "✨ [Emoji]" }
            TdApi.MessageDice.CONSTRUCTOR -> {
                val dice = content as TdApi.MessageDice
                DiceGamePolicy.resultLabel(dice.emoji, dice.value)
            }
            TdApi.MessageForumTopicCreated.CONSTRUCTOR -> "🧵 [Topic created: ${(content as TdApi.MessageForumTopicCreated).name}]"
            TdApi.MessageForumTopicEdited.CONSTRUCTOR -> "🧵 [Topic edited]"
            TdApi.MessageForumTopicIsClosedToggled.CONSTRUCTOR -> "🧵 [Topic status updated]"
            TdApi.MessageBasicGroupChatCreate.CONSTRUCTOR -> "👥 [Group created]"
            TdApi.MessageSupergroupChatCreate.CONSTRUCTOR -> "👥 [Chat created]"
            TdApi.MessageCustomServiceAction.CONSTRUCTOR -> (content as TdApi.MessageCustomServiceAction).text.ifBlank { "ℹ️ [Service message]" }
            TdApi.MessageStory.CONSTRUCTOR -> StoryActionsHelper.sharedStoryLabel((content as TdApi.MessageStory).viaMention)
            else -> "[Message]"
        }
    }
}

// User-visible contents that used to fall through to
// "[Message]" (parity §3.4 continuation): checklists and
// their task updates, bot games, group
// calls, proximity alerts, stake dice, shared-user/chat bot
// replies, and unsupported content. Wording lives in
// MessageContentLabel; this dispatch only supplies fields.
private fun contentMessageText(content: TdApi.MessageContent): UiText? =
    when (content.constructor) {
        TdApi.MessageChecklist.CONSTRUCTOR -> {
            val list = (content as TdApi.MessageChecklist).list
            MessageContentLabel.checklistLabel(
                list?.title?.text.orEmpty(),
                list?.tasks.orEmpty().map { task ->
                    MessageContentLabel.Task(
                        task.text?.text.orEmpty(),
                        task.completedBy != null,
                    )
                },
            )
        }
        TdApi.MessageChecklistTasksAdded.CONSTRUCTOR ->
            MessageContentLabel.checklistTasksAddedLabel(
                (content as TdApi.MessageChecklistTasksAdded).tasks.orEmpty().map { it.text?.text.orEmpty() },
            )
        TdApi.MessageChecklistTasksDone.CONSTRUCTOR -> {
            val done = content as TdApi.MessageChecklistTasksDone
            MessageContentLabel.checklistTasksDoneLabel(
                done.markedAsDoneTaskIds?.size ?: 0,
                done.markedAsNotDoneTaskIds?.size ?: 0,
            )
        }
        TdApi.MessageGame.CONSTRUCTOR -> {
            val game = (content as TdApi.MessageGame).game
            MessageContentLabel.gameLabel(
                game?.title.orEmpty(),
                game?.description.orEmpty(),
                game?.text?.text.orEmpty(),
                game?.shortName.orEmpty(),
                game?.photo != null,
                game?.animation != null,
            )
        }
        TdApi.MessageGroupCall.CONSTRUCTOR -> {
            val call = content as TdApi.MessageGroupCall
            MessageContentLabel.groupCallLabel(
                call.isActive,
                call.wasMissed,
                call.isVideo,
                call.duration,
                call.otherParticipantIds?.size ?: 0,
            )
        }
        else -> otherContentMessageText(content)
    }

// Split from contentMessageText so neither dispatch adds a
// detekt complexity smell (same pattern as slice 236).
private fun otherContentMessageText(content: TdApi.MessageContent): UiText? =
    when (content.constructor) {
        TdApi.MessageProximityAlertTriggered.CONSTRUCTOR ->
            MessageContentLabel.proximityAlertLabel(
                (content as TdApi.MessageProximityAlertTriggered).distance,
            )
        TdApi.MessageStakeDice.CONSTRUCTOR ->
            MessageContentLabel.stakeDiceLabel((content as TdApi.MessageStakeDice).value)
        TdApi.MessageChatShared.CONSTRUCTOR -> {
            val chat = (content as TdApi.MessageChatShared).chat
            MessageContentLabel.sharedChatLabel(chat?.title.orEmpty(), chat?.username.orEmpty())
        }
        TdApi.MessageUsersShared.CONSTRUCTOR ->
            MessageContentLabel.sharedUsersLabel(
                (content as TdApi.MessageUsersShared).users.orEmpty().map { user ->
                    listOf(user.firstName.orEmpty(), user.lastName.orEmpty())
                        .filter { it.isNotBlank() }
                        .joinToString(" ")
                        .ifBlank { user.username.orEmpty().let { if (it.isBlank()) "" else "@$it" } }
                },
            )
        TdApi.MessageUnsupported.CONSTRUCTOR -> UiText.of("⚠️ [Unsupported message]")
        else -> null
    }

// Service contents that used to fall through to "[Message]"
// (parity §3.4); parameterized wording lives in
// ServiceMessageLabel, plain labels are a constructor map so
// this dispatch stays under the detekt complexity threshold.
private fun serviceMessageText(content: TdApi.MessageContent): UiText? =
    when (content.constructor) {
        TdApi.MessageChatSetMessageAutoDeleteTime.CONSTRUCTOR ->
            ServiceMessageLabel.autoDeleteLabel(
                (content as TdApi.MessageChatSetMessageAutoDeleteTime).messageAutoDeleteTime,
            )
        TdApi.MessageVideoChatEnded.CONSTRUCTOR ->
            ServiceMessageLabel.videoChatEndedLabel(
                (content as TdApi.MessageVideoChatEnded).duration,
            )
        TdApi.MessageForumTopicIsHiddenToggled.CONSTRUCTOR ->
            ServiceMessageLabel.forumTopicHiddenLabel(
                (content as TdApi.MessageForumTopicIsHiddenToggled).isHidden,
            )
        TdApi.MessageChatHasProtectedContentToggled.CONSTRUCTOR ->
            ServiceMessageLabel.protectedContentLabel(
                (content as TdApi.MessageChatHasProtectedContentToggled).newHasProtectedContent,
            )
        TdApi.MessageGameScore.CONSTRUCTOR ->
            ServiceMessageLabel.gameScoreLabel(
                (content as TdApi.MessageGameScore).score,
            )
        else -> plainServiceLabels[content.constructor]?.let { UiText.of(it) }
    }

private val plainServiceLabels =
    mapOf(
        TdApi.MessageChatSetTheme.CONSTRUCTOR to "🎨 [Chat theme changed]",
        TdApi.MessageChatSetBackground.CONSTRUCTOR to "🖼️ [Chat background changed]",
        TdApi.MessageChatUpgradeTo.CONSTRUCTOR to "👥 [Group upgraded to supergroup]",
        TdApi.MessageChatUpgradeFrom.CONSTRUCTOR to "👥 [Group upgraded to supergroup]",
        TdApi.MessageContactRegistered.CONSTRUCTOR to "👤 [Contact joined Telegram]",
        TdApi.MessageExpiredPhoto.CONSTRUCTOR to "📷 [Photo expired]",
        TdApi.MessageExpiredVideo.CONSTRUCTOR to "📹 [Video expired]",
        TdApi.MessageExpiredVideoNote.CONSTRUCTOR to "📹 [Video message expired]",
        TdApi.MessageExpiredVoiceNote.CONSTRUCTOR to "🎤 [Voice message expired]",
        TdApi.MessageVideoChatStarted.CONSTRUCTOR to "📹 [Video chat started]",
        TdApi.MessageVideoChatScheduled.CONSTRUCTOR to "📹 [Video chat scheduled]",
        TdApi.MessageInviteVideoChatParticipants.CONSTRUCTOR to "📹 [Invited to video chat]",
        TdApi.MessageBotWriteAccessAllowed.CONSTRUCTOR to "🤖 [Bot allowed to message you]",
        TdApi.MessageWebAppDataSent.CONSTRUCTOR to "🌐 [Data sent to web app]",
        TdApi.MessageWebAppDataReceived.CONSTRUCTOR to "🌐 [Data received from web app]",
        TdApi.MessagePassportDataSent.CONSTRUCTOR to "🪪 [Passport data sent]",
        TdApi.MessagePassportDataReceived.CONSTRUCTOR to "🪪 [Passport data received]",
        TdApi.MessageSuggestProfilePhoto.CONSTRUCTOR to "🖼️ [Suggested a profile photo]",
        TdApi.MessageSuggestBirthdate.CONSTRUCTOR to "🎂 [Suggested a birthdate]",
        TdApi.MessageChatOwnerChanged.CONSTRUCTOR to "👑 [Chat owner changed]",
        TdApi.MessageChatOwnerLeft.CONSTRUCTOR to "👑 [Chat owner left]",
    )
