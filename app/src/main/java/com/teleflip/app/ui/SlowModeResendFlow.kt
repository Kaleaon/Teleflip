package com.teleflip.app.ui

import android.view.View
import android.widget.TextView
import androidx.lifecycle.LifecycleCoroutineScope
import com.teleflip.app.Screen
import com.teleflip.app.accessibility.AccessibilityAnnouncer
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageStatus
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Slow-mode countdown banner plus failed-message resend for the
 * open conversation. Extracted verbatim from `MainActivity`
 * (CODE-01 slice 46); delegating stubs there keep every call site
 * unchanged, and live state arrives as providers so constructing
 * this holder forces nothing early. The banner views themselves
 * stay in `MainActivity` (assigned on conversation render and read
 * by the overlay/softkey sync); only the ticker job and the resend
 * debounce timestamp live here.
 */
class SlowModeResendFlow(
    private val telegramManager: () -> TelegramManager,
    private val scope: () -> LifecycleCoroutineScope,
    private val currentScreen: () -> Screen,
    private val activeChat: () -> ChatModel?,
    private val layoutSlowModeBanner: () -> View?,
    private val tvSlowModeBannerText: () -> TextView?,
    private val notify: (String, Boolean) -> Unit,
    private val onSlowModeRemainingChanged: ((Int) -> Unit)? = null,
) {
    private var slowModeTickerJob: Job? = null
    private var lastResendTimestamp = 0L

    fun startSlowModeTicker(chatId: Long) {
        slowModeTickerJob?.cancel()
        slowModeTickerJob =
            scope().launch {
                var wasVisible = false
                var keepRunning = true
                while (isActive && keepRunning) {
                    if (currentScreen() != Screen.CONVERSATION || activeChat()?.id != chatId) {
                        if (onSlowModeRemainingChanged != null) {
                            onSlowModeRemainingChanged.invoke(0)
                        } else {
                            layoutSlowModeBanner()?.visibility = View.GONE
                        }
                        keepRunning = false
                    } else {
                        val remainingSec = telegramManager().getSlowModeRemainingSeconds(chatId)
                        if (remainingSec > 0) {
                            val minutes = remainingSec / 60
                            val secs = remainingSec % 60
                            val formattedTime = String.format(java.util.Locale.US, "%02d:%02d", minutes, secs)
                            val bannerText = "Slow mode active: wait $formattedTime to send next message"

                            if (onSlowModeRemainingChanged != null) {
                                onSlowModeRemainingChanged.invoke(remainingSec)
                                if (!wasVisible) {
                                    AccessibilityAnnouncer.announce(layoutSlowModeBanner(), bannerText)
                                }
                            } else {
                                tvSlowModeBannerText()?.text = bannerText
                                if (layoutSlowModeBanner()?.visibility != View.VISIBLE) {
                                    layoutSlowModeBanner()?.visibility = View.VISIBLE
                                    tvSlowModeBannerText()?.contentDescription = bannerText
                                    AccessibilityAnnouncer.announce(layoutSlowModeBanner(), bannerText)
                                }
                            }
                            wasVisible = true
                            delay(1000L)
                        } else {
                            if (onSlowModeRemainingChanged != null) {
                                onSlowModeRemainingChanged.invoke(0)
                            } else if (wasVisible || layoutSlowModeBanner()?.visibility == View.VISIBLE) {
                                layoutSlowModeBanner()?.visibility = View.GONE
                            }
                            keepRunning = false
                        }
                    }
                }
            }
    }

    fun handleResendMessage(msg: MessageModel) {
        val now = System.currentTimeMillis()
        if (now - lastResendTimestamp < 1000L) {
            return
        }
        lastResendTimestamp = now

        val isOffline =
            telegramManager().connectionState.value == "Offline" ||
                telegramManager().connectionState.value == "Waiting for network"

        if (isOffline) {
            telegramManager().updateMessageStatus(msg.chatId, msg.id, MessageStatus.FAILED)
            notify("Offline: Unable to resend message", true)
            return
        }

        notify("Retrying message delivery...", false)
        telegramManager().resendMessage(msg.chatId, msg.id)
    }
}
