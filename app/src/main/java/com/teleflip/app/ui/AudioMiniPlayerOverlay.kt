package com.teleflip.app.ui

import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.R
import com.teleflip.app.Screen
import com.teleflip.app.media.VoiceOutputRoute
import com.teleflip.app.media.formatElapsedTotal
import com.teleflip.app.model.MediaType
import java.util.Locale

/**
 * Activity-scoped metadata for an active (playing or paused) voice or audio message,
 * retained across [ScreenBindingHost] unbinds so the persistent top mini-player bar
 * and conversation re-entry adapter sync always have live state.
 */
data class ActiveAudioPlaybackState(
    val chatId: Long,
    val chatTitle: String,
    val senderLabel: String,
    val messageId: Long,
    val filePath: String,
    val mediaType: MediaType,
    val elapsedMs: Int = 0,
    val durationMs: Int = 0,
    val isPaused: Boolean = false,
    val speed: Float = 1.0f,
    val outputRoute: VoiceOutputRoute = VoiceOutputRoute.SPEAKER,
)

/** Pure formatting helpers for the persistent top audio mini-player bar. */
object AudioMiniPlayerFormatter {
    fun iconText(isPaused: Boolean): String = if (isPaused) "⏸" else "▶"

    fun titleText(state: ActiveAudioPlaybackState): String {
        val label = state.senderLabel.ifBlank { state.chatTitle }
        val suffix = if (state.mediaType == MediaType.AUDIO) "Audio" else "Voice note"
        return if (label.isNotBlank()) "$label · $suffix" else suffix
    }

    fun speedBadge(speed: Float): String? {
        if (speed <= 1.0f) return null
        return when {
            speed % 1.0f == 0.0f -> "${speed.toInt()}x"
            speed == 1.25f -> "1.25x"
            else -> String.format(Locale.US, "%.1fx", speed)
        }
    }

    fun timeAndSpeedText(state: ActiveAudioPlaybackState): String {
        val timeText =
            if (state.durationMs > 0) {
                formatElapsedTotal(state.elapsedMs, state.durationMs)
            } else {
                formatElapsedTotal(state.elapsedMs, 0).substringBefore(" / ")
            }
        val badge = speedBadge(state.speed)
        return if (badge != null) "$timeText · $badge" else timeText
    }

    fun routeBadgeText(route: VoiceOutputRoute): String {
        return if (route == VoiceOutputRoute.EARPIECE) "Earpiece" else "Speaker"
    }

    fun contentDescription(state: ActiveAudioPlaybackState): String {
        val status = if (state.isPaused) "Paused" else "Playing"
        val title = titleText(state).replace(" · ", ", ")
        val time =
            if (state.durationMs > 0) {
                formatElapsedTotal(state.elapsedMs, state.durationMs).replace(" / ", " of ")
            } else {
                formatElapsedTotal(state.elapsedMs, 0).substringBefore(" / ")
            }
        val badge = speedBadge(state.speed)
        val base =
            if (badge != null) {
                "$status $title, $time, $badge speed"
            } else {
                "$status $title, $time"
            }
        return if (state.outputRoute == VoiceOutputRoute.EARPIECE) {
            "$base, Earpiece"
        } else {
            base
        }
    }
}

/** Callbacks the audio mini-player bar uses to drive playback, focus, and navigation. */
interface AudioMiniPlayerActions {
    fun activePlaybackState(): ActiveAudioPlaybackState?

    fun togglePlayback()

    fun stopPlayback()

    fun goToChat(state: ActiveAudioPlaybackState)
}

/** Live screen and overlay hooks for [AudioMiniPlayerOverlay]. */
class AudioMiniPlayerHost(
    val isHostScreenForOverlay: () -> Boolean,
    val currentScreen: () -> Screen,
    val activeChatId: () -> Long?,
    val rvMessages: () -> RecyclerView?,
    val messageAdapter: () -> MessageAdapter?,
    val isActiveCallOverlayFocused: () -> Boolean,
    val focusCurrentScreenTopTarget: () -> Unit,
    val syncCurrentScreenSoftkeys: () -> Unit,
    val onVisibilityChanged: () -> Unit,
)

/**
 * Coordinates the 32dp persistent top audio mini-player bar (`view_audio_mini_player.xml`)
 * across host screens, including visibility, live progress binding, softkeys, and TalkBack
 * `contentDescription` updates.
 */
class AudioMiniPlayerOverlay(
    private val activity: AppCompatActivity,
    private val softkeyManager: () -> SoftkeyManager,
    private val actions: AudioMiniPlayerActions,
    private val host: AudioMiniPlayerHost,
) {
    fun setup() {
        val bar = activity.findViewById<View>(R.id.layout_audio_mini_player) ?: return
        bar.setOnClickListener {
            actions.togglePlayback()
        }
        bar.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) {
                val playback = actions.activePlaybackState()
                if (isEligible(playback)) {
                    applySoftkeys(playback!!)
                }
            } else if (host.isHostScreenForOverlay() && !host.isActiveCallOverlayFocused()) {
                host.syncCurrentScreenSoftkeys()
            }
        }
    }

    fun isEligible(playback: ActiveAudioPlaybackState? = actions.activePlaybackState()): Boolean {
        if (playback == null || !host.isHostScreenForOverlay()) return false
        if (host.currentScreen() == Screen.CONVERSATION && host.activeChatId() == playback.chatId) {
            return !isPlayingRowVisibleInConversation(playback.messageId)
        }
        return true
    }

    fun isVisible(): Boolean = activity.findViewById<View>(R.id.layout_audio_mini_player)?.visibility == View.VISIBLE

    fun isFocused(): Boolean = activity.findViewById<View>(R.id.layout_audio_mini_player)?.hasFocus() == true

    fun focusIfVisible(): Boolean {
        val bar = activity.findViewById<View>(R.id.layout_audio_mini_player) ?: return false
        return bar.visibility == View.VISIBLE &&
            (bar.requestFocus() || bar.requestFocusFromTouch())
    }

    fun applySoftkeys(playback: ActiveAudioPlaybackState) {
        softkeyManager().update(
            left = "Go to Chat",
            center = if (playback.isPaused) "Resume" else "Pause",
            right = "Stop",
            onLeft = { actions.goToChat(playback) },
            onCenter = { actions.togglePlayback() },
            onRight = { actions.stopPlayback() },
        )
    }

    fun update() {
        val bar = activity.findViewById<View>(R.id.layout_audio_mini_player) ?: return
        val playback = actions.activePlaybackState()
        val wasVisible = bar.visibility == View.VISIBLE

        if (isEligible(playback)) {
            val state = playback!!
            bar.visibility = View.VISIBLE
            bar.findViewById<TextView>(R.id.tv_audio_mini_icon)?.text =
                AudioMiniPlayerFormatter.iconText(state.isPaused)
            bar.findViewById<TextView>(R.id.tv_audio_mini_title)?.text =
                AudioMiniPlayerFormatter.titleText(state)
            bar.findViewById<TextView>(R.id.tv_audio_mini_time)?.text =
                AudioMiniPlayerFormatter.timeAndSpeedText(state)
            bar.findViewById<TextView>(R.id.tv_audio_mini_route)?.let { routeView ->
                val routeRes =
                    if (state.outputRoute == VoiceOutputRoute.EARPIECE) {
                        R.string.voice_route_earpiece
                    } else {
                        R.string.voice_route_speaker
                    }
                routeView.text = activity.getString(routeRes)
                routeView.visibility = View.VISIBLE
            }
            bar.contentDescription = AudioMiniPlayerFormatter.contentDescription(state)
            if (bar.hasFocus()) {
                applySoftkeys(state)
            }
        } else {
            val hadFocus = bar.hasFocus()
            bar.visibility = View.GONE
            if (hadFocus && host.isHostScreenForOverlay()) {
                host.focusCurrentScreenTopTarget()
                host.syncCurrentScreenSoftkeys()
            }
        }

        val nowVisible = bar.visibility == View.VISIBLE
        if (wasVisible != nowVisible) {
            host.onVisibilityChanged()
        }
    }

    private fun isPlayingRowVisibleInConversation(messageId: Long): Boolean {
        val rv = host.rvMessages() ?: return false
        val adapter = host.messageAdapter() ?: return false
        val pos = adapter.getPositionForMessageId(messageId)
        if (pos < 0) return false
        val lm = rv.layoutManager as? LinearLayoutManager ?: return false
        val first = lm.findFirstVisibleItemPosition()
        val last = lm.findLastVisibleItemPosition()
        if (first == RecyclerView.NO_POSITION || last == RecyclerView.NO_POSITION) return false
        return pos in first..last
    }
}
