package com.teleflip.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.R
import com.teleflip.app.accessibility.AccessibilitySemantics
import com.teleflip.app.model.ActiveGroupCall
import com.teleflip.app.model.CallAudioRouteType
import com.teleflip.app.model.CallState
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.GroupCallConnectionState
import com.teleflip.app.model.GroupCallParticipantModel
import com.teleflip.app.model.UiText
import com.teleflip.app.telegram.TelegramManager
import java.util.Locale

interface GroupVoiceChatHost {
    fun navigateToGroupVoiceChat(render: () -> Unit)

    fun cancelVoiceOperations(targetChat: ChatModel?)

    fun clearScreenBinding()

    fun mainContainer(): FrameLayout

    fun markGroupVoiceChatScreen()

    fun isGroupVoiceChatScreen(): Boolean

    fun activeChat(): ChatModel?

    fun openConversation(chat: ChatModel)

    fun showChatList()
}

class GroupVoiceChatScreen(
    private val activity: AppCompatActivity,
    private val telegramManager: TelegramManager,
    private val notify: (String, Boolean) -> Unit,
    private val softkeyManager: () -> SoftkeyManager,
    private val permissionRequestCode: Int,
    private val host: GroupVoiceChatHost,
) {
    private var participantAdapter: GroupCallParticipantAdapter? = null
    private var focusedParticipantKey: String? = null
    private var audioRouteDialog: OptionsMenuDialog? = null
    private var pendingMicPermission: ((Boolean) -> Unit)? = null
    private var bluetoothPermissionRequested = false

    fun handlePermissionResult(micGranted: Boolean): Boolean {
        val pending = pendingMicPermission ?: return false
        pendingMicPermission = null
        pending(micGranted)
        return true
    }

    fun joinGroupVoiceChat(
        chat: ChatModel,
        groupCallId: Int,
    ) {
        if (groupCallId == 0) return
        val existing = telegramManager.activeGroupCall.value
        if (existing != null && existing.isOngoing && existing.groupCallId == groupCallId) {
            showGroupVoiceChatScreen(existing)
            return
        }
        confirmMutualExclusionThen {
            requestMicrophoneWithListenOnlyFallback { micGranted ->
                if (!micGranted) {
                    notify(activity.getString(R.string.voice_chat_listen_only_toast), false)
                } else {
                    notify(activity.getString(R.string.voice_chat_joining), false)
                }
                host.cancelVoiceOperations(host.activeChat())
                telegramManager.groupCalls.joinGroupCall(
                    chatId = chat.id,
                    chatTitle = chat.title,
                    groupCallId = groupCallId,
                    listenOnly = !micGranted,
                ) { success, error ->
                    if (!success && !error.isNullOrBlank()) {
                        notify(error, true)
                    }
                }
            }
        }
    }

    fun startGroupVoiceChat(chat: ChatModel) {
        confirmMutualExclusionThen {
            notify(activity.getString(R.string.voice_chat_starting), false)
            telegramManager.groupCalls.createVideoChat(chat.id) { success, groupCallId, error ->
                if (success && groupCallId != 0) {
                    joinGroupVoiceChat(chat, groupCallId)
                } else if (!error.isNullOrBlank()) {
                    notify(error, true)
                }
            }
        }
    }

    fun showGroupVoiceChatScreen(call: ActiveGroupCall) {
        host.navigateToGroupVoiceChat {
            renderGroupVoiceChatScreen(call)
        }
    }

    fun renderGroupVoiceChatScreen(call: ActiveGroupCall) {
        host.cancelVoiceOperations(null)
        host.clearScreenBinding()
        host.markGroupVoiceChatScreen()
        focusedParticipantKey = null

        activity.findViewById<View>(R.id.layout_active_call_overlay)?.visibility = View.GONE
        activity.findViewById<View>(R.id.layout_audio_mini_player)?.visibility = View.GONE

        val view =
            LayoutInflater.from(activity).inflate(R.layout.view_group_voice_chat, host.mainContainer(), true)
        val rv = view.findViewById<RecyclerView>(R.id.rv_group_call_participants)
        val btnMute = view.findViewById<Button>(R.id.btn_group_call_mute)
        val btnAudio = view.findViewById<Button>(R.id.btn_group_call_audio)
        val btnLeave = view.findViewById<Button>(R.id.btn_group_call_leave)

        val adapter =
            GroupCallParticipantAdapter(
                onParticipantFocused = { participant ->
                    focusedParticipantKey = participant.key
                    telegramManager.activeGroupCall.value?.let { updateSoftkeys(it) }
                },
                onParticipantClicked = { participant ->
                    focusedParticipantKey = participant.key
                    onParticipantActivated(participant)
                },
            )
        participantAdapter = adapter
        rv.layoutManager = LinearLayoutManager(activity)
        rv.itemAnimator = null
        rv.adapter = adapter

        btnMute.setOnClickListener { handleMuteOrRaiseHand() }
        btnAudio.setOnClickListener { handleAudioRouteAction() }
        btnLeave.setOnClickListener { telegramManager.groupCalls.leaveGroupCall() }

        listOf(btnMute, btnAudio, btnLeave).forEach { button ->
            button.setOnFocusChangeListener { _, focused ->
                if (focused) {
                    focusedParticipantKey = null
                    telegramManager.activeGroupCall.value?.let { updateSoftkeys(it) }
                }
            }
        }

        updateGroupVoiceChatUI(call)
        btnMute.requestFocus()
    }

    fun updateGroupVoiceChatUI(call: ActiveGroupCall) {
        activity.findViewById<View>(R.id.layout_active_call_overlay)?.visibility = View.GONE
        activity.findViewById<View>(R.id.layout_audio_mini_player)?.visibility = View.GONE

        val tvTitle = activity.findViewById<TextView>(R.id.tv_group_call_title) ?: return
        val tvSubtitle = activity.findViewById<TextView>(R.id.tv_group_call_subtitle)
        val tvMicStatus = activity.findViewById<TextView>(R.id.tv_group_call_mic_status)
        val tvRouteStatus = activity.findViewById<TextView>(R.id.tv_group_call_route_status)
        val tvEmpty = activity.findViewById<TextView>(R.id.tv_group_call_empty_participants)
        val btnMute = activity.findViewById<Button>(R.id.btn_group_call_mute)
        val btnAudio = activity.findViewById<Button>(R.id.btn_group_call_audio)

        tvTitle.text = call.callTitle.ifBlank { call.chatTitle }
        tvSubtitle?.text = formatSubtitle(call)
        tvMicStatus?.setText(
            when {
                call.isListenOnly -> R.string.group_voice_chat_mic_listen_only
                call.isMuted -> R.string.group_voice_chat_mic_muted
                else -> R.string.group_voice_chat_mic_on
            },
        )
        updateMuteButton(call, btnMute)
        updateAudioRouteUi(call, tvRouteStatus, btnAudio)

        participantAdapter?.submitList(call.participants)
        tvEmpty?.visibility = if (call.participants.isEmpty()) View.VISIBLE else View.GONE
        updateSoftkeys(call)
    }

    fun minimizeGroupCall() {
        if (!host.isGroupVoiceChatScreen()) return
        audioRouteDialog?.dismiss()
        audioRouteDialog = null
        val chat = host.activeChat()
        if (chat != null) {
            host.openConversation(chat)
        } else {
            host.showChatList()
        }
    }

    fun returnToGroupCall() {
        val call = telegramManager.activeGroupCall.value
        if (call != null && call.isOngoing) {
            showGroupVoiceChatScreen(call)
        }
    }

    fun cleanup() {
        audioRouteDialog?.dismiss()
        audioRouteDialog = null
        participantAdapter = null
        focusedParticipantKey = null
    }

    fun formatDuration(seconds: Int): String {
        val mins = seconds / SECONDS_PER_MINUTE
        val secs = seconds % SECONDS_PER_MINUTE
        return String.format(Locale.US, "%02d:%02d", mins, secs)
    }

    fun handleMuteOrRaiseHand() {
        val call = telegramManager.activeGroupCall.value ?: return
        if (!call.canUnmuteSelf) {
            val wasRaised = call.isHandRaised
            telegramManager.groupCalls.toggleSelfHandRaised { success, error ->
                if (success) {
                    val res =
                        if (wasRaised) {
                            R.string.group_voice_chat_hand_lowered_toast
                        } else {
                            R.string.group_voice_chat_hand_raised_toast
                        }
                    notify(activity.getString(res), false)
                } else if (!error.isNullOrBlank()) {
                    notify(error, true)
                }
            }
            return
        }
        telegramManager.groupCalls.toggleSelfMute { success, error ->
            if (!success && !error.isNullOrBlank()) {
                notify(error, true)
            }
        }
    }

    private fun handleAudioRouteAction() {
        val call = telegramManager.activeGroupCall.value ?: return
        if (hasAudioRoutePicker(call)) {
            showAudioRoutePicker(call)
        } else {
            telegramManager.groupCalls.toggleSpeaker()
        }
    }

    private fun onParticipantActivated(participant: GroupCallParticipantModel) {
        val call = telegramManager.activeGroupCall.value ?: return
        if (!call.canBeManaged || participant.isCurrentUser) return
        val shouldUnmute = participant.isMutedForAllUsers && participant.canBeUnmutedForAllUsers
        val shouldMute = !participant.isMutedForAllUsers && participant.canBeMutedForAllUsers
        if (shouldUnmute || shouldMute) {
            telegramManager.groupCalls.toggleParticipantMuted(call.groupCallId, participant, isMuted = !shouldUnmute) { success, err ->
                if (!success && !err.isNullOrBlank()) notify(err, true)
            }
        }
    }

    private fun showHostControlsMenu(call: ActiveGroupCall) {
        val options = mutableListOf<MenuOption>()
        buildFocusedParticipantHostOption(call)?.let { options.add(it) }
        if (call.scheduledStartDate > 0) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.group_voice_chat_host_start_now)) {
                    telegramManager.groupCalls.startScheduledVideoChat(call.groupCallId) { ok, err ->
                        if (!ok && !err.isNullOrBlank()) notify(err, true)
                    }
                },
            )
        }
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.group_voice_chat_host_end_for_all)) {
                telegramManager.groupCalls.endGroupCall { ok, err ->
                    if (!ok && !err.isNullOrBlank()) notify(err, true)
                }
            },
        )
        OptionsMenuDialog(
            context = activity,
            title = activity.getString(R.string.group_voice_chat_host_controls_title),
            options = options,
        ).show()
    }

    private fun buildFocusedParticipantHostOption(call: ActiveGroupCall): MenuOption? {
        val focused = call.participants.firstOrNull { it.key == focusedParticipantKey && !it.isCurrentUser } ?: return null
        val shouldUnmute = focused.isMutedForAllUsers && focused.canBeUnmutedForAllUsers
        val shouldMute = !focused.isMutedForAllUsers && focused.canBeMutedForAllUsers
        if (!shouldUnmute && !shouldMute) return null
        val labelRes =
            if (shouldUnmute) R.string.group_voice_chat_host_allow_participant else R.string.group_voice_chat_host_mute_participant
        return MenuOption(1, UiText.resource(labelRes, focused.displayName)) {
            telegramManager.groupCalls.toggleParticipantMuted(call.groupCallId, focused, isMuted = !shouldUnmute) { ok, err ->
                if (!ok && !err.isNullOrBlank()) notify(err, true)
            }
        }
    }

    private fun updateMuteButton(
        call: ActiveGroupCall,
        btnMute: Button?,
    ) {
        if (btnMute == null) return
        val labelRes =
            when {
                !call.canUnmuteSelf && call.isHandRaised -> R.string.group_voice_chat_btn_lower_hand
                !call.canUnmuteSelf -> R.string.group_voice_chat_btn_raise_hand
                call.isMuted -> R.string.group_voice_chat_btn_unmute
                else -> R.string.group_voice_chat_btn_mute
            }
        btnMute.setText(labelRes)
        AccessibilitySemantics.applyToggle(
            view = btnMute,
            checked = if (call.canUnmuteSelf) call.isMuted else call.isHandRaised,
            role = AccessibilitySemantics.ToggleRole.SWITCH,
            label = activity.getString(labelRes),
            stateDescription = activity.getString(labelRes),
        )
    }

    private fun updateAudioRouteUi(
        call: ActiveGroupCall,
        tvRouteStatus: TextView?,
        btnAudio: Button?,
    ) {
        tvRouteStatus?.text = call.audioRoute.indicatorLabel()
        val hasPicker = hasAudioRoutePicker(call)
        val btnRes =
            when {
                hasPicker -> R.string.group_voice_chat_route_audio
                call.isSpeakerOn -> R.string.group_voice_chat_route_earpiece
                else -> R.string.group_voice_chat_route_speaker
            }
        btnAudio?.setText(btnRes)
        val dialog = audioRouteDialog
        if (dialog != null && dialog.isShowing) {
            if (!call.isOngoing) {
                dialog.dismiss()
                audioRouteDialog = null
            } else {
                dialog.updateOptions(buildAudioRouteOptions(call))
            }
        }
    }

    private fun updateSoftkeys(call: ActiveGroupCall) {
        val focusedButton = activity.currentFocus as? Button
        val focusedParticipant = call.participants.firstOrNull { it.key == focusedParticipantKey && !it.isCurrentUser }
        val leftLabel =
            if (call.canBeManaged) {
                activity.getString(R.string.group_voice_chat_softkey_host_controls)
            } else {
                activity.getString(R.string.group_voice_chat_softkey_minimize)
            }
        val rightLabel = activity.getString(R.string.group_voice_chat_softkey_minimize)
        val (centerLabel, centerAction) = resolveCenterSoftkey(call, focusedButton, focusedParticipant)
        softkeyManager().update(
            left = leftLabel,
            center = centerLabel,
            right = rightLabel,
            onLeft = {
                if (call.canBeManaged) showHostControlsMenu(call) else minimizeGroupCall()
            },
            onCenter = centerAction,
            onRight = { minimizeGroupCall() },
        )
    }

    private fun resolveCenterSoftkey(
        call: ActiveGroupCall,
        focusedButton: Button?,
        focusedParticipant: GroupCallParticipantModel?,
    ): Pair<String, () -> Unit> {
        if (focusedButton != null) {
            return focusedButton.text.toString() to { focusedButton.performClick() }
        }
        if (call.canBeManaged && focusedParticipant != null) {
            val allowSpeak = focusedParticipant.isMutedForAllUsers && focusedParticipant.canBeUnmutedForAllUsers
            val labelRes =
                if (allowSpeak) {
                    R.string.group_voice_chat_softkey_allow_speak
                } else {
                    R.string.group_voice_chat_softkey_mute_user
                }
            return activity.getString(labelRes) to { onParticipantActivated(focusedParticipant) }
        }
        val fallbackRes =
            when {
                !call.canUnmuteSelf && call.isHandRaised -> R.string.group_voice_chat_btn_lower_hand
                !call.canUnmuteSelf -> R.string.group_voice_chat_btn_raise_hand
                call.isMuted -> R.string.group_voice_chat_btn_unmute
                else -> R.string.group_voice_chat_btn_mute
            }
        return activity.getString(fallbackRes) to { handleMuteOrRaiseHand() }
    }

    private fun formatSubtitle(call: ActiveGroupCall): String =
        when (call.state) {
            GroupCallConnectionState.JOINING -> activity.getString(R.string.group_voice_chat_status_joining)
            GroupCallConnectionState.RECONNECTING -> activity.getString(R.string.group_voice_chat_status_reconnecting)
            GroupCallConnectionState.LEAVING -> activity.getString(R.string.group_voice_chat_status_leaving)
            else -> {
                val count = call.participantCount.coerceAtLeast(call.participants.size)
                val duration = formatDuration(call.durationSec)
                if (count == 1) {
                    activity.getString(R.string.group_voice_chat_status_live_one, duration)
                } else {
                    activity.getString(R.string.group_voice_chat_status_live, count, duration)
                }
            }
        }

    private fun hasAudioRoutePicker(call: ActiveGroupCall): Boolean =
        call.availableAudioRoutes.size > 2 ||
            call.availableAudioRoutes.any {
                it.type == CallAudioRouteType.BLUETOOTH || it.type == CallAudioRouteType.WIRED_HEADSET
            }

    private fun buildAudioRouteOptions(call: ActiveGroupCall): List<MenuOption> =
        call.availableAudioRoutes.mapIndexed { index, route ->
            val isActive = route.id == call.audioRoute.id
            MenuOption(
                id = index + 1,
                title = route.optionLabel(isActive),
                action = {
                    audioRouteDialog = null
                    telegramManager.groupCalls.selectAudioRoute(route)
                    restoreAudioButtonFocus()
                },
            )
        }

    private fun showAudioRoutePicker(call: ActiveGroupCall) {
        audioRouteDialog?.dismiss()
        val dialog =
            OptionsMenuDialog(
                context = activity,
                title = activity.getString(R.string.group_voice_chat_audio_output_title),
                options = buildAudioRouteOptions(call),
                onCancel = {
                    audioRouteDialog = null
                    restoreAudioButtonFocus()
                },
            )
        audioRouteDialog = dialog
        dialog.show()
    }

    private fun restoreAudioButtonFocus() {
        if (host.isGroupVoiceChatScreen()) {
            activity.findViewById<Button>(R.id.btn_group_call_audio)?.post {
                activity.findViewById<Button>(R.id.btn_group_call_audio)?.requestFocus()
            }
        }
    }

    private fun requestMicrophoneWithListenOnlyFallback(onResolved: (Boolean) -> Unit) {
        val hasMic =
            ContextCompat.checkSelfPermission(activity, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        val needsBluetooth =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                ContextCompat.checkSelfPermission(activity, Manifest.permission.BLUETOOTH_CONNECT) !=
                PackageManager.PERMISSION_GRANTED
        if (!hasMic) {
            pendingMicPermission = onResolved
            val perms =
                if (needsBluetooth) {
                    bluetoothPermissionRequested = true
                    arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.BLUETOOTH_CONNECT)
                } else {
                    arrayOf(Manifest.permission.RECORD_AUDIO)
                }
            ActivityCompat.requestPermissions(activity, perms, permissionRequestCode)
        } else {
            if (needsBluetooth && !bluetoothPermissionRequested) {
                bluetoothPermissionRequested = true
                ActivityCompat.requestPermissions(
                    activity,
                    arrayOf(Manifest.permission.BLUETOOTH_CONNECT),
                    permissionRequestCode,
                )
            }
            onResolved(true)
        }
    }

    private fun confirmMutualExclusionThen(proceed: () -> Unit) {
        val ongoingOneToOne =
            telegramManager.activeCall.value?.takeIf {
                it.state != CallState.DISCARDED && it.state != CallState.ERROR
            }
        if (ongoingOneToOne == null) {
            proceed()
            return
        }
        val options =
            listOf(
                MenuOption(1, UiText.resource(R.string.voice_chat_active_call_end_and_join)) {
                    telegramManager.discardCall(ongoingOneToOne.callId, ongoingOneToOne.durationSec)
                    proceed()
                },
                MenuOption(2, UiText.resource(R.string.voice_chat_active_call_cancel)) {},
            )
        OptionsMenuDialog(
            context = activity,
            title = activity.getString(R.string.voice_chat_active_call_prompt_title),
            options = options,
        ).show()
    }

    companion object {
        private const val SECONDS_PER_MINUTE = 60
    }
}
