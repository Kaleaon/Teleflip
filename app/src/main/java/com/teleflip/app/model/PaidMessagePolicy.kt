package com.teleflip.app.model

/**
 * Pure formatting and confirmation-gating rules for outgoing Telegram Star
 * paid messages. Kept free of Android and TDLib dependencies so JVM unit
 * tests run directly.
 */
object PaidMessagePolicy {
    fun starUnit(stars: Long): String = if (stars == 1L) "Star" else "Stars"

    fun bannerText(starCount: Long): String = "⭐ Paid chat: $starCount ${starUnit(starCount)} per message"

    fun sendButtonLabel(
        starCount: Long,
        isEditing: Boolean = false,
    ): String =
        if (starCount > 0L && !isEditing) {
            "Send ⭐ $starCount"
        } else {
            "Send"
        }

    fun totalStarCost(
        starCountPerMessage: Long,
        messageCount: Int = 1,
    ): Long = starCountPerMessage.coerceAtLeast(0L) * messageCount.coerceAtLeast(1)

    fun shouldRequireConfirmation(
        starCount: Long,
        isEditing: Boolean = false,
    ): Boolean = starCount > 0L && !isEditing

    fun confirmTitle(isPriceUpdate: Boolean = false): String =
        if (isPriceUpdate) {
            "Updated Star Price"
        } else {
            "Confirm Paid Message"
        }

    fun confirmMessage(
        recipientName: String,
        starCountPerMessage: Long,
        messageCount: Int = 1,
        isPriceUpdate: Boolean = false,
    ): String {
        val count = messageCount.coerceAtLeast(1)
        val total = totalStarCost(starCountPerMessage, count)
        val eachUnit = starUnit(starCountPerMessage)
        val totalUnit = starUnit(total)
        return when {
            isPriceUpdate && count > 1 ->
                "$recipientName now requires $starCountPerMessage Telegram $eachUnit per message.\n\n" +
                    "Send $count items for $total Telegram $totalUnit?"
            isPriceUpdate ->
                "$recipientName now requires $starCountPerMessage Telegram $eachUnit per message.\n\n" +
                    "Send for $starCountPerMessage Telegram $eachUnit?"
            count > 1 ->
                "Send $count items to $recipientName for $total Telegram $totalUnit " +
                    "($starCountPerMessage $eachUnit each)?"
            else ->
                "Send this message to $recipientName for $starCountPerMessage Telegram $eachUnit?"
        }
    }

    fun confirmButtonLabel(totalStars: Long): String = "Pay $totalStars ${starUnit(totalStars)}"
}
