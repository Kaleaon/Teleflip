package com.teleflip.app.telegram

import android.util.Log
import com.teleflip.app.model.VenuePolicy
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi

/**
 * Location sending (one-shot location, named venue, live-location
 * share start/move/stop), extracted verbatim from TelegramManager
 * (CODE-01 slice 87). TelegramManager keeps delegating stubs; the
 * TDLib client lookup, send-options builder, message dispatcher,
 * and operation-error reporter arrive as seams so behaviour is
 * unchanged.
 */
class LocationSendFlow(
    private val tdClient: () -> Client?,
    private val createSendOptions: (
        Boolean,
        TdApi.MessageSchedulingState?,
        Long,
    ) -> TdApi.MessageSendOptions,
    private val dispatchMessage: (TdApi.SendMessage) -> Unit,
    private val reportOperationError: (String) -> Unit,
) {
    private val tag = "TelegramManager"

    fun sendLocation(
        chatId: Long,
        latitude: Double,
        longitude: Double,
        accuracy: Float,
        disableNotification: Boolean = false,
        schedulingState: TdApi.MessageSchedulingState? = null,
        paidMessageStarCount: Long = 0L,
    ) {
        // Live TDLib Send Location
        try {
            val locContent =
                TdApi.InputMessageLocation().apply {
                    this.location = TdApi.Location(latitude, longitude, accuracy.toDouble())
                }
            val sendReq =
                TdApi.SendMessage().apply {
                    this.chatId = chatId
                    this.inputMessageContent = locContent
                    this.options = createSendOptions(disableNotification, schedulingState, paidMessageStarCount)
                }
            dispatchMessage(sendReq)
        } catch (e: Exception) {
            Log.e(tag, "Failed to send location via TDLib: ${e.message}")
            reportOperationError(e.message ?: "Could not send message")
        }
    }

    /**
     * C9: send a named venue at the given position. The name and
     * address are hand-entered (no places database on the phone),
     * so provider/id/type stay empty; [VenuePolicy] refuses a
     * blank name or a missing position before anything is sent.
     */
    fun sendVenue(
        chatId: Long,
        latitude: Double,
        longitude: Double,
        accuracy: Float,
        title: String,
        address: String,
        paidMessageStarCount: Long = 0L,
    ) {
        val error = VenuePolicy.sendError(title, latitude, longitude)
        if (error != null) {
            reportOperationError(error)
            return
        }
        try {
            val venue =
                TdApi.Venue(
                    TdApi.Location(latitude, longitude, accuracy.toDouble()),
                    VenuePolicy.cleanTitle(title),
                    VenuePolicy.cleanAddress(address),
                    "",
                    "",
                    "",
                )
            val sendReq =
                TdApi.SendMessage().apply {
                    this.chatId = chatId
                    this.inputMessageContent = TdApi.InputMessageVenue(venue)
                    this.options = createSendOptions(false, null, paidMessageStarCount)
                }
            dispatchMessage(sendReq)
        } catch (e: Exception) {
            Log.e(tag, "Failed to send venue via TDLib: ${e.message}")
            reportOperationError(e.message ?: "Could not send venue")
        }
    }

    /**
     * B3 step 2: start sharing live location for [livePeriodSeconds].
     * TDLib then reports the share through
     * UpdateActiveLiveLocationMessages; the position only moves when
     * [updateLiveLocation] edits it, which the UI drives once a minute
     * (LiveLocationSharePolicy.REFRESH_INTERVAL_SECONDS).
     */
    fun sendLiveLocation(
        chatId: Long,
        latitude: Double,
        longitude: Double,
        accuracy: Float,
        livePeriodSeconds: Int,
        paidMessageStarCount: Long = 0L,
    ) {
        try {
            val content =
                TdApi.InputMessageLiveLocation(
                    TdApi.LiveLocation(
                        TdApi.Location(latitude, longitude, accuracy.toDouble()),
                        livePeriodSeconds,
                        0,
                        0,
                    ),
                )
            val sendReq =
                TdApi.SendMessage().apply {
                    this.chatId = chatId
                    this.inputMessageContent = content
                    this.options = createSendOptions(false, null, paidMessageStarCount)
                }
            dispatchMessage(sendReq)
        } catch (e: Exception) {
            Log.e(tag, "Failed to send live location via TDLib: ${e.message}")
            reportOperationError(e.message ?: "Could not share live location")
        }
    }

    /**
     * Move a running live share to a fresh position. The edit carries
     * the seconds REMAINING, not the original period — passing the
     * full period again would push the expiry out on every refresh
     * and the share would never end.
     */
    fun updateLiveLocation(
        chatId: Long,
        messageId: Long,
        latitude: Double,
        longitude: Double,
        accuracy: Float,
        remainingSeconds: Int,
    ) {
        if (remainingSeconds <= 0) return
        editLiveLocation(
            chatId,
            messageId,
            TdApi.LiveLocation(
                TdApi.Location(latitude, longitude, accuracy.toDouble()),
                remainingSeconds,
                0,
                0,
            ),
        )
    }

    /** End a running live share now (null location stops it in TDLib). */
    fun stopLiveLocation(
        chatId: Long,
        messageId: Long,
    ) {
        editLiveLocation(chatId, messageId, null)
    }

    private fun editLiveLocation(
        chatId: Long,
        messageId: Long,
        location: TdApi.LiveLocation?,
    ) {
        val client = tdClient()
        if (client == null) {
            reportOperationError("Cannot update live location: TDLib is not initialized")
            return
        }
        try {
            client.send(TdApi.EditMessageLiveLocation(chatId, messageId, null, location)) { result ->
                if (result is TdApi.Error) {
                    Log.e(tag, "Live location edit failed: ${result.message}")
                }
            }
        } catch (e: Exception) {
            Log.e(tag, "Failed to edit live location via TDLib: ${e.message}")
        }
    }
}
