package com.teleflip.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.teleflip.app.R
import com.teleflip.app.accessibility.AccessibilitySemantics
import com.teleflip.app.calls.CallLabels
import com.teleflip.app.model.ActiveCall
import com.teleflip.app.model.CallAudioRouteType
import com.teleflip.app.model.CallState
import com.teleflip.app.model.ChatModel
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.Job
import java.util.Locale

/** Navigation/container seams back into `MainActivity`. */
interface InCallNavHost {
    fun navigateToInCall(render: () -> Unit)

    fun cancelVoiceOperations(targetChat: ChatModel?)

    fun clearScreenBinding()

    fun mainContainer(): FrameLayout

    fun markInCallScreen()

    fun isInCallScreen(): Boolean

    fun activeChat(): ChatModel?

    fun openConversation(chat: ChatModel)

    fun showChatList()
}

/** Call-state seams back into `MainActivity`. */
interface InCallStateHost {
    fun callDurationSec(): Int

    fun setCallDurationSec(seconds: Int)

    fun isTelegramManagerInitialized(): Boolean
}

/** The two host halves, grouped to keep the constructor lean. */
class InCallHosts(
    val nav: InCallNavHost,
    val state: InCallStateHost,
)

/**
 * In-call screen core: render, live status UI, the microphone
 * permission gate, call actions (initiate/accept/mute/speaker),
 * and minimize/return. The active-call overlay and the
 * host-screen softkey sync stay in `MainActivity`.
 *
 * CODE-01 slice 23 (standards gap list §5): extracted verbatim
 * from `MainActivity`; toasts go through [notify], navigation /
 * voice-operation / container access through [hosts]. Behaviour
 * unchanged; the pending mic-permission action and the call
 * timer job live here now. `callDurationSec` stays in
 * `MainActivity` (a test reaches it by reflection) behind the
 * host get/set seam.
 */
class InCallScreen(
    private val activity: AppCompatActivity,
    private val telegramManager: TelegramManager,
    private val notify: (String, Boolean) -> Unit,
    private val softkeyManager: () -> SoftkeyManager,
    private val callAudioPermissionRequestCode: Int,
    private val hosts: InCallHosts,
) {
    private var callTimerJob: Job? = null
    private var pendingCallPermission: (() -> Unit)? = null
    private var bluetoothPermissionRequested = false
    private var audioRouteDialog: OptionsMenuDialog? = null

    /** Take (and clear) the action waiting on the mic permission. */
    fun takePendingCallPermission(): (() -> Unit)? {
        val action = pendingCallPermission
        pendingCallPermission = null
        return action
    }

    // =========================================================================
    // SCREEN 4: IN-CALL SCREEN (FLIP PHONE OPTIMIZED)
    // =========================================================================
    fun showInCallScreen(call: ActiveCall) {
        hosts.nav.navigateToInCall {
            renderInCallScreen(call)
        }
    }

    fun renderInCallScreen(call: ActiveCall) {
        hosts.nav.cancelVoiceOperations(null)
        hosts.nav.clearScreenBinding()
        hosts.nav.markInCallScreen()

        activity.findViewById<View>(R.id.layout_active_call_overlay)?.visibility = View.GONE
        activity.findViewById<View>(R.id.layout_audio_mini_player)?.visibility = View.GONE

        val view = LayoutInflater.from(activity).inflate(R.layout.view_in_call, hosts.nav.mainContainer(), true)

        val ivAvatar = view.findViewById<ImageView>(R.id.iv_call_avatar)
        val tvAvatar = view.findViewById<TextView>(R.id.tv_call_avatar)
        val tvName = view.findViewById<TextView>(R.id.tv_call_name)
        val btnAccept = view.findViewById<Button>(R.id.btn_call_accept)
        val btnMute = view.findViewById<Button>(R.id.btn_call_mute)
        val btnSpeaker = view.findViewById<Button>(R.id.btn_call_speaker)
        val btnEnd = view.findViewById<Button>(R.id.btn_call_end)

        tvName.text = call.userName
        val avatarLetters = if (call.userName.isNotBlank()) call.userName.take(2).uppercase() else "TG"
        val chat = telegramManager.chats.value.find { it.id == call.userId }
        ivAvatar.loadCircularAvatarOrFallback(chat?.avatarPath, chat?.avatarLetters ?: avatarLetters, tvAvatar)

        btnAccept.setOnClickListener {
            acceptAudioCall(call.callId)
        }
        btnMute.setOnClickListener {
            toggleInCallMute()
        }
        btnSpeaker.setOnClickListener {
            toggleInCallSpeaker()
        }
        btnEnd.setOnClickListener {
            telegramManager.discardCall(call.callId, hosts.state.callDurationSec())
        }

        listOf(btnAccept, btnMute, btnSpeaker, btnEnd).forEach { button ->
            button.setOnFocusChangeListener { _, focused ->
                if (focused) telegramManager.activeCall.value?.let { updateInCallUI(it) }
            }
        }
        updateInCallUI(call)
        if (!call.isOutgoing && call.state == CallState.PENDING) btnAccept.requestFocus() else btnMute.requestFocus()
    }

    fun updateInCallUI(call: ActiveCall) {
        hosts.state.setCallDurationSec(call.durationSec)
        activity.findViewById<TextView>(R.id.tv_call_encryption_badge)?.text =
            if (call.verificationEmojis.isEmpty()) {
                "🔒 End-to-End Encrypted Telegram Call"
            } else {
                "🔒 ${call.verificationEmojis.joinToString(" ")}\nCompare these emoji with your contact"
            }
        activity.findViewById<View>(R.id.layout_active_call_overlay)?.visibility = View.GONE
        activity.findViewById<View>(R.id.layout_audio_mini_player)?.visibility = View.GONE
        val tvStatus = activity.findViewById<TextView>(R.id.tv_call_status) ?: return
        val tvMuteInd = activity.findViewById<TextView>(R.id.tv_call_mute_indicator)
        val tvSpeakerInd = activity.findViewById<TextView>(R.id.tv_call_speaker_indicator)
        val btnAccept = activity.findViewById<Button>(R.id.btn_call_accept)
        val btnMute = activity.findViewById<Button>(R.id.btn_call_mute)
        val btnSpeaker = activity.findViewById<Button>(R.id.btn_call_speaker)
        val btnEnd = activity.findViewById<Button>(R.id.btn_call_end)

        val wasAcceptVisible = btnAccept?.visibility == View.VISIBLE
        val isIncomingPending = !call.isOutgoing && call.state == CallState.PENDING
        btnAccept?.visibility = if (isIncomingPending) View.VISIBLE else View.GONE

        syncCallButtonFocus(
            isIncomingPending = isIncomingPending,
            wasAcceptVisible = wasAcceptVisible,
            btnAccept = btnAccept,
            btnMute = btnMute,
            btnSpeaker = btnSpeaker,
            btnEnd = btnEnd,
        )

        tvMuteInd?.text = if (call.isMuted) "🎤 Mic: Muted" else "🎤 Mic: On"
        btnMute?.text = if (call.isMuted) "Unmute Mic" else "Mute Mic"
        AccessibilitySemantics.applyToggle(
            view = btnMute,
            checked = call.isMuted,
            role = AccessibilitySemantics.ToggleRole.SWITCH,
            label = "Mute Microphone",
            stateDescription = if (call.isMuted) "Muted" else "Unmuted",
        )
        updateAudioRouteUi(call, tvSpeakerInd, btnSpeaker)

        when (call.state) {
            CallState.PENDING -> {
                tvStatus.text = CallLabels.pendingStatus(call.isOutgoing, call.isVideo)
                stopCallTimer()
            }
            CallState.EXCHANGING_KEYS -> {
                tvStatus.setText(R.string.ui_incallscreen_exchanging_encryption_keys)
            }
            CallState.CONNECTING -> {
                tvStatus.setText(R.string.ui_incallscreen_connecting_audio)
            }
            CallState.READY -> {
                tvStatus.text =
                    CallLabels.inCallStatus(call.isVideo, formatCallDuration(call.durationSec))
            }
            CallState.HANGING_UP -> {
                tvStatus.setText(R.string.ui_incallscreen_hanging_up)
                stopCallTimer()
            }
            CallState.DISCARDED -> {
                tvStatus.text = tvStatus.context.getString(R.string.ui_incallscreen_call_ended, formatCallDuration(hosts.state.callDurationSec()))
                stopCallTimer()
            }
            CallState.ERROR -> {
                tvStatus.setText(R.string.ui_incallscreen_call_failed)
                stopCallTimer()
            }
        }

        val focusedButton = activity.currentFocus as? Button
        val centerLabel =
            focusedButton?.text?.toString() ?: if (isIncomingPending) {
                "Speaker"
            } else if (call.isMuted) {
                "Unmute"
            } else {
                "Mute"
            }
        if (!isIncomingPending && btnAccept?.hasFocus() == true) btnMute?.requestFocus()
        if (isIncomingPending) {
            softkeyManager().update(
                left = "Accept",
                center = centerLabel,
                right = "Decline",
                onLeft = { acceptAudioCall(call.callId) },
                onCenter = { if (focusedButton != null) focusedButton.performClick() else toggleInCallSpeaker() },
                onRight = { telegramManager.discardCall(call.callId, 0) },
            )
        } else {
            softkeyManager().update(
                left = "Minimize",
                center = centerLabel,
                right = "End Call",
                onLeft = { minimizeCall() },
                onCenter = { if (focusedButton != null) focusedButton.performClick() else toggleInCallMute() },
                onRight = { telegramManager.discardCall(call.callId, call.durationSec) },
            )
        }
    }

    private fun syncCallButtonFocus(
        isIncomingPending: Boolean,
        wasAcceptVisible: Boolean,
        btnAccept: Button?,
        btnMute: Button?,
        btnSpeaker: Button?,
        btnEnd: Button?,
    ) {
        val currentFocused = { activity.currentFocus ?: activity.window?.decorView?.findFocus() }
        if (isIncomingPending) {
            val callButtons = listOfNotNull(btnAccept, btnMute, btnSpeaker, btnEnd)
            val hasVisibleCallButtonFocus = {
                val focused = currentFocused()
                focused != null && focused in callButtons && focused.visibility == View.VISIBLE
            }
            if (!wasAcceptVisible || !hasVisibleCallButtonFocus()) {
                btnAccept?.post {
                    if (btnAccept.visibility == View.VISIBLE && !hasVisibleCallButtonFocus()) {
                        btnAccept.requestFocus()
                    }
                }
            }
        } else {
            val focused = currentFocused()
            val isCallButtonFocused = focused == btnMute || focused == btnSpeaker || focused == btnEnd
            if (wasAcceptVisible || !isCallButtonFocused) {
                btnMute?.post { btnMute.requestFocus() }
            }
        }
    }

    private fun updateAudioRouteUi(
        call: ActiveCall,
        tvSpeakerInd: TextView?,
        btnSpeaker: Button?,
    ) {
        tvSpeakerInd?.text = call.audioRoute.indicatorLabel()
        val hasPicker = hasAudioRoutePicker(call)
        btnSpeaker?.text =
            when {
                hasPicker -> "Audio"
                call.isSpeakerOn -> "Earpiece"
                else -> "Speaker"
            }
        if (hasPicker) {
            AccessibilitySemantics.applyButtonRole(
                view = btnSpeaker,
                label = "Audio Output",
            )
        } else {
            AccessibilitySemantics.applyToggle(
                view = btnSpeaker,
                checked = call.isSpeakerOn,
                role = AccessibilitySemantics.ToggleRole.SWITCH,
                label = "Speakerphone",
                stateDescription = if (call.isSpeakerOn) "On" else "Off",
            )
        }
        val dialog = audioRouteDialog
        if (dialog != null && dialog.isShowing) {
            if (call.state == CallState.DISCARDED || call.state == CallState.ERROR || call.state == CallState.HANGING_UP) {
                dialog.dismiss()
                audioRouteDialog = null
            } else {
                dialog.updateOptions(buildAudioRouteOptions(call))
            }
        }
    }

    private fun hasAudioRoutePicker(call: ActiveCall): Boolean =
        call.availableAudioRoutes.size > 2 ||
            call.availableAudioRoutes.any {
                it.type == CallAudioRouteType.BLUETOOTH || it.type == CallAudioRouteType.WIRED_HEADSET
            }

    private fun buildAudioRouteOptions(call: ActiveCall): List<MenuOption> =
        call.availableAudioRoutes.mapIndexed { index, route ->
            val isActive = route.id == call.audioRoute.id
            MenuOption(
                id = index + 1,
                title = route.optionLabel(isActive),
                action = {
                    audioRouteDialog = null
                    telegramManager.selectCallAudioRoute(route)
                    restoreSpeakerButtonFocus()
                },
            )
        }

    private fun showAudioRoutePicker(call: ActiveCall) {
        audioRouteDialog?.dismiss()
        val dialog =
            OptionsMenuDialog(
                context = activity,
                title = "Audio Output",
                options = buildAudioRouteOptions(call),
                onCancel = {
                    audioRouteDialog = null
                    restoreSpeakerButtonFocus()
                },
            )
        audioRouteDialog = dialog
        dialog.show()
    }

    private fun restoreSpeakerButtonFocus() {
        if (hosts.nav.isInCallScreen()) {
            activity.findViewById<Button>(R.id.btn_call_speaker)?.post {
                activity.findViewById<Button>(R.id.btn_call_speaker)?.requestFocus()
            }
        }
    }

    fun withCallMicrophone(action: () -> Unit) {
        val hasMic = ContextCompat.checkSelfPermission(activity, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val needsBluetooth =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                ContextCompat.checkSelfPermission(activity, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
        if (!hasMic) {
            pendingCallPermission = action
            val perms =
                if (needsBluetooth) {
                    bluetoothPermissionRequested = true
                    arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.BLUETOOTH_CONNECT)
                } else {
                    arrayOf(Manifest.permission.RECORD_AUDIO)
                }
            ActivityCompat.requestPermissions(activity, perms, callAudioPermissionRequestCode)
        } else {
            if (needsBluetooth && !bluetoothPermissionRequested) {
                bluetoothPermissionRequested = true
                ActivityCompat.requestPermissions(
                    activity,
                    arrayOf(Manifest.permission.BLUETOOTH_CONNECT),
                    callAudioPermissionRequestCode,
                )
            }
            action()
        }
    }

    fun initiateAudioCall(
        userId: Long,
        onResult: ((Boolean, String?) -> Unit)? = null,
    ) {
        withCallMicrophone {
            hosts.nav.cancelVoiceOperations(hosts.nav.activeChat())
            telegramManager.initiateTelegramCall(userId) { success, message ->
                if (!success) notify(message ?: "Unable to start call", true)
                onResult?.invoke(success, message)
            }
        }
    }

    fun acceptAudioCall(callId: Int) {
        withCallMicrophone {
            hosts.nav.cancelVoiceOperations(hosts.nav.activeChat())
            telegramManager.acceptCall(callId) { success, message ->
                if (!success) notify(message ?: "Unable to accept call", true)
            }
        }
    }

    fun toggleInCallMute() {
        val current = telegramManager.activeCall.value ?: return
        telegramManager.updateCallAudioState(isMuted = !current.isMuted)
    }

    fun toggleInCallSpeaker() {
        val current = telegramManager.activeCall.value ?: return
        if (hasAudioRoutePicker(current)) {
            showAudioRoutePicker(current)
        } else {
            telegramManager.updateCallAudioState(isSpeakerOn = !current.isSpeakerOn)
        }
    }

    fun cleanupInCallAudio() {
        audioRouteDialog?.dismiss()
        audioRouteDialog = null
        if (hosts.state.isTelegramManagerInitialized()) {
            telegramManager.stopDialTone()
        }
        stopCallTimer()
        hosts.state.setCallDurationSec(0)
    }

    fun stopCallTimer() {
        callTimerJob?.cancel()
        callTimerJob = null
    }

    fun formatCallDuration(seconds: Int): String {
        val mins = seconds / 60
        val secs = seconds % 60
        return String.format(Locale.US, "%02d:%02d", mins, secs)
    }

    fun minimizeCall() {
        if (hosts.nav.isInCallScreen()) {
            val chat = hosts.nav.activeChat()
            if (chat != null) {
                hosts.nav.openConversation(chat)
            } else {
                hosts.nav.showChatList()
            }
        }
    }

    fun returnToCall() {
        val call = telegramManager.activeCall.value
        if (call != null && call.state != CallState.DISCARDED && call.state != CallState.ERROR) {
            showInCallScreen(call)
        }
    }
}
