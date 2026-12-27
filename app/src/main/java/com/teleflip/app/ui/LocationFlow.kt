package com.teleflip.app.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.teleflip.app.R
import com.teleflip.app.location.LocationHelper
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.LiveLocationSharePolicy
import com.teleflip.app.model.UiText
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Location flows: the send-location menu (pin, venue, live-share
 * durations, stop-share), venue name/address entry, GPS fetch +
 * send, and the once-a-minute live-share refresh loop. Extracted
 * verbatim from `MainActivity` (CODE-01 slice 24); the refresh
 * job and last-sent stamp live here, `MainActivity` cancels via
 * [cancelLiveLocationRefresh] in `onDestroy` and re-arms via
 * [ensureLiveLocationRefreshLoop] in `onResume`. The helper and
 * scope arrive as lambdas because both are only ready after
 * `onCreate` wiring.
 */
class LocationFlow(
    private val activity: AppCompatActivity,
    private val telegramManager: TelegramManager,
    private val notify: (String, Boolean) -> Unit,
    private val locationHelper: () -> LocationHelper,
    private val scope: () -> CoroutineScope,
    private val locationPermissionRequestCode: Int,
    private val paidMessageSendCoordinator: (() -> PaidMessageSendCoordinator)? = null,
) {
    // B3 step 2: refresh loop for Joe's own live shares. Runs only
    // while TDLib reports an active share; cancelled in onDestroy.
    private var liveLocationRefreshJob: Job? = null
    private var liveLocationLastSentAtMillis: Long = 0L

    fun cancelLiveLocationRefresh() {
        liveLocationRefreshJob?.cancel()
        liveLocationRefreshJob = null
    }

    fun sendLocationFlow(chat: ChatModel) {
        if (ContextCompat.checkSelfPermission(activity, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(
                activity,
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                locationPermissionRequestCode,
            )
            return
        }

        // B3 step 2: one menu for the pin, the live durations, and
        // stopping a share already running in this chat. D-pad list,
        // no touch needed; Back cancels.
        val options = mutableListOf<MenuOption>()
        var nextId = 1
        telegramManager.activeLiveShares.value
            .filter { it.chatId == chat.id }
            .forEach { share ->
                options.add(
                    MenuOption(nextId++, UiText.resource(R.string.menu_location_flow_stop_sharing_live_location)) {
                        telegramManager.stopLiveLocation(share.chatId, share.messageId)
                        notify("Live location sharing stopped", false)
                    },
                )
            }
        options.add(
            MenuOption(nextId++, UiText.resource(R.string.menu_location_flow_send_current_location)) {
                fetchAndSendLocation(chat, livePeriodSeconds = 0)
            },
        )
        options.add(
            MenuOption(nextId++, UiText.resource(R.string.menu_location_flow_send_a_venue_here)) {
                sendVenueFlow(chat)
            },
        )
        LiveLocationSharePolicy.DURATIONS_SECONDS.forEach { duration ->
            options.add(
                MenuOption(nextId++, LiveLocationSharePolicy.menuLabel(duration)) {
                    fetchAndSendLocation(chat, livePeriodSeconds = duration)
                },
            )
        }
        OptionsMenuDialog(activity, "Send location", options).show()
    }

    /**
     * C9: name the place, optionally give its address, then send
     * it as a venue pinned at the phone's current position. Both
     * entries are T9 KeypadTextDialogs; Back at either step sends
     * nothing.
     */
    private fun sendVenueFlow(chat: ChatModel) {
        KeypadTextDialog(activity, "Place name") { title ->
            if (title.isBlank()) {
                notify("Give the place a name first", true)
            } else {
                KeypadTextDialog(
                    activity,
                    "Address (empty is OK)",
                ) { address ->
                    notify("Acquiring GPS position from hardware...", false)
                    locationHelper().fetchCurrentLocation(
                        onSuccess = { locInfo ->
                            confirmPaidSend(chat) { paidStarCount ->
                                telegramManager.sendVenue(
                                    chat.id,
                                    locInfo.latitude,
                                    locInfo.longitude,
                                    locInfo.accuracyMeters,
                                    title,
                                    address,
                                    paidMessageStarCount = paidStarCount,
                                )
                                notify("Sending venue…", false)
                            }
                        },
                        onError = { errMsg ->
                            notify(errMsg, true)
                        },
                    )
                }.show()
            }
        }.show()
    }

    private fun fetchAndSendLocation(
        chat: ChatModel,
        livePeriodSeconds: Int,
    ) {
        notify("Acquiring GPS position from hardware...", false)
        locationHelper().fetchCurrentLocation(
            onSuccess = { locInfo ->
                confirmPaidSend(chat) { paidStarCount ->
                    if (livePeriodSeconds > 0) {
                        telegramManager.sendLiveLocation(
                            chat.id,
                            locInfo.latitude,
                            locInfo.longitude,
                            locInfo.accuracyMeters,
                            livePeriodSeconds,
                            paidMessageStarCount = paidStarCount,
                        )
                        liveLocationLastSentAtMillis = System.currentTimeMillis()
                        ensureLiveLocationRefreshLoop()
                        notify("Sharing live location…", false)
                    } else {
                        telegramManager.sendLocation(
                            chat.id,
                            locInfo.latitude,
                            locInfo.longitude,
                            locInfo.accuracyMeters,
                            paidMessageStarCount = paidStarCount,
                        )
                        notify("Sending GPS location…", false)
                    }
                }
            },
            onError = { errMsg ->
                notify(errMsg, true)
            },
        )
    }

    private fun confirmPaidSend(
        chat: ChatModel,
        onConfirm: (Long) -> Unit,
    ) {
        val coordinator = paidMessageSendCoordinator?.invoke()
        if (coordinator != null) {
            coordinator.confirmAndSend(chat = chat, messageCount = 1, onConfirm = onConfirm)
        } else {
            onConfirm(0L)
        }
    }

    /**
     * Once-a-minute position refresh for active live shares (battery:
     * fetchCurrentLocation reuses a fresh last-known fix before waking
     * GPS). The loop ends when TDLib reports no active shares, and
     * never edits past a share's expiry.
     */
    fun ensureLiveLocationRefreshLoop() {
        if (liveLocationRefreshJob?.isActive == true) return
        liveLocationRefreshJob =
            scope().launch {
                while (isActive) {
                    delay(LiveLocationSharePolicy.REFRESH_INTERVAL_SECONDS * 1000L)
                    val shares = telegramManager.activeLiveShares.value
                    if (shares.isEmpty()) break
                    val now = System.currentTimeMillis()
                    val due =
                        shares.filter {
                            LiveLocationSharePolicy.shouldRefresh(
                                liveLocationLastSentAtMillis,
                                it.expiresAtMillis,
                                now,
                            )
                        }
                    if (due.isEmpty()) continue
                    locationHelper().fetchCurrentLocation(
                        onSuccess = { locInfo ->
                            val sentAt = System.currentTimeMillis()
                            due.forEach { share ->
                                val remaining = ((share.expiresAtMillis - sentAt) / 1000L).toInt()
                                telegramManager.updateLiveLocation(
                                    share.chatId,
                                    share.messageId,
                                    locInfo.latitude,
                                    locInfo.longitude,
                                    locInfo.accuracyMeters,
                                    remaining,
                                )
                            }
                            liveLocationLastSentAtMillis = sentAt
                        },
                        onError = { /* keep sharing the last pin; retry next minute */ },
                    )
                }
                liveLocationRefreshJob = null
            }
    }
}
