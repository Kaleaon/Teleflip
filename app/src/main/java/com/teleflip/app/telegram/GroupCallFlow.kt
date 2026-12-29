package com.teleflip.app.telegram

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.teleflip.app.calls.CallAudioSession
import com.teleflip.app.calls.CallAudioState
import com.teleflip.app.calls.GroupCallTransport
import com.teleflip.app.calls.TransportState
import com.teleflip.app.model.ActiveGroupCall
import com.teleflip.app.model.AdminRightsPolicy
import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.CallAudioRoute
import com.teleflip.app.model.CallAudioRouteType
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.GroupCallConnectionState
import com.teleflip.app.model.GroupCallParticipantModel
import com.teleflip.app.model.GroupCallPolicy
import com.teleflip.app.model.GroupCallSummary
import com.teleflip.app.model.MemoryTrimPolicy
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi

/**
 * Audio-only Group Voice Chat subsystem: TDLib group call lifecycle
 * (`GetGroupCall`, `JoinVideoChat`, `CreateVideoChat`, `StartScheduledVideoChat`,
 * `LoadGroupCallParticipants`, `ToggleGroupCallParticipantIsMuted`,
 * `ToggleGroupCallParticipantIsHandRaised`, `LeaveGroupCall`, `EndGroupCall`),
 * live `UpdateGroupCall` / `UpdateGroupCallParticipant` handling, NTgCalls audio
 * transport, `CallAudioSession` route management, and mutual exclusion with 1:1 calls.
 */
@Suppress("LongParameterList")
class GroupCallFlow(
    private val context: Context,
    private val scope: CoroutineScope,
    private val tag: String,
    private val activeGroupCall: MutableStateFlow<ActiveGroupCall?>,
    private val groupCallSummaries: MutableStateFlow<Map<Int, GroupCallSummary>>,
    private val userCache: BoundedCache<Long, TdApi.User>,
    private val chatMap: MutableMap<Long, ChatModel>,
    private val tdClient: () -> Client?,
    private val currentUserId: () -> Long,
    private val hasOngoingOneToOneCall: () -> Boolean,
    private val reportOperationError: (String) -> Unit,
    private val transportFactory: (Context) -> GroupCallTransport,
    private val audioFactory: (Context) -> CallAudioSession,
    private val callTaskDispatcher: CoroutineDispatcher? = null,
) {
    private val session =
        GroupCallTransportSession(
            context = context,
            scope = scope,
            transportFactory = transportFactory,
            audioFactory = audioFactory,
            callTaskDispatcher = callTaskDispatcher,
        )
    private var callClock: Job? = null
    private var connectedAt: Long? = null

    @Volatile private var joinRequestPending = false

    val hasOngoingGroupCall: Boolean
        get() = joinRequestPending || activeGroupCall.value?.isOngoing == true

    fun fetchGroupCall(
        groupCallId: Int,
        onResult: ((GroupCallSummary?) -> Unit)? = null,
    ) {
        val client = tdClient()
        if (client == null || groupCallId == 0) {
            onResult?.invoke(null)
            return
        }
        client.send(TdApi.GetGroupCall(groupCallId)) { result ->
            scope.launch(Dispatchers.Main) {
                if (result is TdApi.GroupCall) {
                    val summary = applyGroupCallMetadata(result)
                    onResult?.invoke(summary)
                } else {
                    onResult?.invoke(null)
                }
            }
        }
    }

    fun checkCanManageVideoChats(
        chatId: Long,
        onResult: (Boolean) -> Unit,
    ) {
        val client = tdClient()
        val meId = currentUserId()
        if (client == null || meId == 0L) {
            onResult(false)
            return
        }
        val isChannel = chatMap[chatId]?.chatType == com.teleflip.app.model.ChatType.CHANNEL
        client.send(TdApi.GetChatMember(chatId, TdApi.MessageSenderUser(meId))) { result ->
            scope.launch(Dispatchers.Main) {
                val allowed =
                    if (result is TdApi.ChatMember) {
                        GroupMemberStatusMapper
                            .callerAdminRightsOf(result.status, isChannel)
                            ?.isGranted(AdminRightsPolicy.AdminRightKey.MANAGE_VIDEO_CHATS) == true
                    } else {
                        false
                    }
                onResult(allowed)
            }
        }
    }

    fun createVideoChat(
        chatId: Long,
        title: String = "",
        startDate: Int = 0,
        onResult: ((Boolean, Int, String?) -> Unit)? = null,
    ) {
        val client = tdClient()
        if (client == null) {
            onResult?.invoke(false, 0, "TDLib client is not available")
            return
        }
        if (startDate == 0 && (hasOngoingOneToOneCall() || hasOngoingGroupCall)) {
            onResult?.invoke(false, 0, "Another call is already active")
            return
        }
        client.send(TdApi.CreateVideoChat(chatId, title, startDate, false)) { result ->
            scope.launch(Dispatchers.Main) {
                when (result) {
                    is TdApi.GroupCallId -> onResult?.invoke(true, result.id, null)
                    is TdApi.Error -> onResult?.invoke(false, 0, result.message)
                    else -> onResult?.invoke(false, 0, "Unable to create voice chat")
                }
            }
        }
    }

    fun startScheduledVideoChat(
        groupCallId: Int,
        onResult: ((Boolean, String?) -> Unit)? = null,
    ) {
        val client = tdClient()
        if (client == null || groupCallId == 0) {
            onResult?.invoke(false, "TDLib client is not available")
            return
        }
        client.send(TdApi.StartScheduledVideoChat(groupCallId)) { result ->
            scope.launch(Dispatchers.Main) {
                if (result is TdApi.Ok) {
                    onResult?.invoke(true, null)
                } else {
                    val message = (result as? TdApi.Error)?.message ?: "Unable to start scheduled voice chat"
                    onResult?.invoke(false, message)
                }
            }
        }
    }

    fun joinGroupCall(
        chatId: Long,
        chatTitle: String,
        groupCallId: Int,
        listenOnly: Boolean = false,
        onResult: ((Boolean, String?) -> Unit)? = null,
    ) {
        val client = tdClient()
        val rejection = validateJoinPreconditions(client, groupCallId)
        if (rejection != null) {
            onResult?.invoke(false, rejection)
            return
        }
        val effectiveListenOnly = listenOnly || !hasRecordAudioPermission()
        joinRequestPending = true
        client!!.send(TdApi.GetGroupCall(groupCallId)) { result ->
            scope.launch(Dispatchers.Main) {
                if (result is TdApi.GroupCall) {
                    if (result.isRtmpStream) {
                        joinRequestPending = false
                        onResult?.invoke(false, "RTMP livestreams are not supported")
                        return@launch
                    }
                    applyGroupCallMetadata(result)
                    proceedJoinGroupCall(
                        client = client,
                        chatId = chatId,
                        chatTitle = chatTitle,
                        groupCall = result,
                        listenOnly = effectiveListenOnly,
                        onResult = onResult,
                    )
                } else {
                    joinRequestPending = false
                    val message = (result as? TdApi.Error)?.message ?: "Unable to load voice chat"
                    onResult?.invoke(false, message)
                }
            }
        }
    }

    private fun validateJoinPreconditions(
        client: Client?,
        groupCallId: Int,
    ): String? =
        when {
            client == null -> "TDLib client is not available"
            groupCallId == 0 -> "No active voice chat in this group"
            hasOngoingOneToOneCall() -> "End your active voice call before joining a group voice chat"
            hasOngoingGroupCall && activeGroupCall.value?.groupCallId != groupCallId -> "Already in another group voice chat"
            else -> null
        }

    private fun proceedJoinGroupCall(
        client: Client,
        chatId: Long,
        chatTitle: String,
        groupCall: TdApi.GroupCall,
        listenOnly: Boolean,
        onResult: ((Boolean, String?) -> Unit)?,
    ) {
        try {
            prepareCallAudio()
        } catch (error: Throwable) {
            joinRequestPending = false
            stopPreparedCallAudio()
            onResult?.invoke(false, error.message ?: "Unable to start call audio")
            return
        }
        val initiallyMuted = listenOnly || groupCall.muteNewParticipants
        val audioState = session.lastAudioState
        activeGroupCall.value =
            ActiveGroupCall(
                groupCallId = groupCall.id,
                chatId = chatId,
                chatTitle = chatTitle,
                callTitle = groupCall.title.orEmpty(),
                state = GroupCallConnectionState.JOINING,
                participantCount = groupCall.participantCount,
                durationSec = 0,
                isMuted = initiallyMuted,
                canUnmuteSelf = !listenOnly && !groupCall.muteNewParticipants,
                isHandRaised = false,
                isListenOnly = listenOnly,
                canBeManaged = groupCall.canBeManaged,
                muteNewParticipants = groupCall.muteNewParticipants,
                scheduledStartDate = groupCall.scheduledStartDate,
                isSpeakerOn = audioState.activeRoute.type == CallAudioRouteType.SPEAKER,
                audioRoute = audioState.activeRoute,
                availableAudioRoutes = audioState.availableRoutes,
            )
        scope.launch(session.dispatcher()) {
            try {
                val activeTransport = session.getOrCreateTransport() ?: error("Group call transport canceled")
                val offer =
                    activeTransport.prepareJoin(
                        groupCallId = groupCall.id,
                        listenOnly = listenOnly,
                        initiallyMuted = initiallyMuted,
                        onState = { state -> onTransportState(groupCall.id, state) },
                    )
                val params = TdApi.GroupCallJoinParameters(offer.audioSourceId, offer.payload, initiallyMuted, false)
                client.send(TdApi.JoinVideoChat(groupCall.id, null, params, "")) { joinResult ->
                    scope.launch(Dispatchers.Main) {
                        handleJoinVideoChatResult(client, groupCall.id, joinResult, onResult)
                    }
                }
            } catch (error: Throwable) {
                scope.launch(Dispatchers.Main) {
                    joinRequestPending = false
                    failGroupCall(groupCall.id, error.message ?: "Unable to join voice chat")
                    onResult?.invoke(false, error.message ?: "Unable to join voice chat")
                }
            }
        }
    }

    private fun handleJoinVideoChatResult(
        client: Client,
        groupCallId: Int,
        joinResult: TdApi.Object?,
        onResult: ((Boolean, String?) -> Unit)?,
    ) {
        joinRequestPending = false
        if (joinResult is TdApi.Text) {
            scope.launch(session.dispatcher()) {
                try {
                    session.currentTransport()?.connect(groupCallId, joinResult.text)
                } catch (error: Throwable) {
                    scope.launch(Dispatchers.Main) {
                        failGroupCall(groupCallId, error.message ?: "Unable to connect voice chat audio")
                    }
                }
            }
            loadParticipants(groupCallId)
            onResult?.invoke(true, null)
        } else {
            val message = (joinResult as? TdApi.Error)?.message ?: "Failed to join voice chat"
            failGroupCall(groupCallId, message)
            onResult?.invoke(false, message)
        }
    }

    fun loadParticipants(
        groupCallId: Int,
        limit: Int = GroupCallPolicy.MAX_PARTICIPANTS,
    ) {
        val bounded = limit.coerceIn(1, GroupCallPolicy.MAX_PARTICIPANTS)
        tdClient()?.send(TdApi.LoadGroupCallParticipants(groupCallId, bounded)) { }
    }

    fun toggleSelfMute(onResult: ((Boolean, String?) -> Unit)? = null) {
        val current = activeGroupCall.value
        val client = tdClient()
        if (current == null || client == null) {
            onResult?.invoke(false, "No active voice chat")
            return
        }
        val targetMuted = !current.isMuted
        if (!targetMuted && (current.isListenOnly || !hasRecordAudioPermission())) {
            onResult?.invoke(false, "Microphone permission is required to speak")
            return
        }
        if (!targetMuted && !current.canUnmuteSelf) {
            toggleSelfHandRaised(onResult)
            return
        }
        val selfSender = resolveSelfSender(current)
        if (selfSender == null) {
            onResult?.invoke(false, "Unable to identify current participant")
            return
        }
        client.send(TdApi.ToggleGroupCallParticipantIsMuted(current.groupCallId, selfSender, targetMuted)) { result ->
            scope.launch(Dispatchers.Main) {
                if (result is TdApi.Ok) {
                    applyLocalMute(current.groupCallId, targetMuted)
                    onResult?.invoke(true, null)
                } else {
                    val message = (result as? TdApi.Error)?.message ?: "Unable to update microphone state"
                    onResult?.invoke(false, message)
                }
            }
        }
    }

    fun toggleSelfHandRaised(onResult: ((Boolean, String?) -> Unit)? = null) {
        val current = activeGroupCall.value
        val client = tdClient()
        val selfSender = current?.let { resolveSelfSender(it) }
        if (current == null || client == null || selfSender == null) {
            onResult?.invoke(false, "No active voice chat")
            return
        }
        val targetRaised = !current.isHandRaised
        client.send(TdApi.ToggleGroupCallParticipantIsHandRaised(current.groupCallId, selfSender, targetRaised)) { result ->
            scope.launch(Dispatchers.Main) {
                if (result is TdApi.Ok) {
                    activeGroupCall.update { curr ->
                        if (curr?.groupCallId == current.groupCallId) curr.copy(isHandRaised = targetRaised) else curr
                    }
                    onResult?.invoke(true, null)
                } else {
                    val message = (result as? TdApi.Error)?.message ?: "Unable to update raised hand"
                    onResult?.invoke(false, message)
                }
            }
        }
    }

    fun toggleParticipantMuted(
        groupCallId: Int,
        participant: GroupCallParticipantModel,
        isMuted: Boolean,
        onResult: ((Boolean, String?) -> Unit)? = null,
    ) {
        val client = tdClient()
        val sender = participant.toTdSender()
        if (client == null || sender == null) {
            onResult?.invoke(false, "Unable to update participant")
            return
        }
        client.send(TdApi.ToggleGroupCallParticipantIsMuted(groupCallId, sender, isMuted)) { result ->
            scope.launch(Dispatchers.Main) {
                if (result is TdApi.Ok) {
                    onResult?.invoke(true, null)
                } else {
                    val message = (result as? TdApi.Error)?.message ?: "Unable to update participant mute state"
                    onResult?.invoke(false, message)
                }
            }
        }
    }

    fun leaveGroupCall(onResult: ((Boolean, String?) -> Unit)? = null) {
        val current = activeGroupCall.value
        if (current == null) {
            onResult?.invoke(true, null)
            return
        }
        joinRequestPending = false
        val id = current.groupCallId
        activeGroupCall.value = current.copy(state = GroupCallConnectionState.LEAVING)
        releaseGroupCallAudio(id)
        tdClient()?.send(TdApi.LeaveGroupCall(id)) { result ->
            scope.launch(Dispatchers.Main) {
                activeGroupCall.value = null
                if (result is TdApi.Error) {
                    onResult?.invoke(false, result.message)
                } else {
                    onResult?.invoke(true, null)
                }
            }
        } ?: run {
            activeGroupCall.value = null
            onResult?.invoke(true, null)
        }
    }

    fun endGroupCall(onResult: ((Boolean, String?) -> Unit)? = null) {
        val current = activeGroupCall.value
        if (current == null) {
            onResult?.invoke(true, null)
            return
        }
        joinRequestPending = false
        val id = current.groupCallId
        activeGroupCall.value = current.copy(state = GroupCallConnectionState.LEAVING)
        releaseGroupCallAudio(id)
        tdClient()?.send(TdApi.EndGroupCall(id)) { result ->
            scope.launch(Dispatchers.Main) {
                activeGroupCall.value = null
                if (result is TdApi.Error) {
                    onResult?.invoke(false, result.message)
                } else {
                    onResult?.invoke(true, null)
                }
            }
        } ?: run {
            activeGroupCall.value = null
            onResult?.invoke(true, null)
        }
    }

    fun selectAudioRoute(route: CallAudioRoute) {
        session.selectRoute(route) { state -> applyAudioStateUpdate(state) }
    }

    fun toggleSpeaker() {
        val current = activeGroupCall.value ?: return
        val target = if (current.isSpeakerOn) CallAudioRoute.EARPIECE else CallAudioRoute.SPEAKER
        selectAudioRoute(target)
    }

    fun refreshAudioRoutes() {
        session.refreshRoutes()
    }

    fun handleGroupCallUpdate(groupCall: TdApi.GroupCall) {
        scope.launch(Dispatchers.Main) {
            applyGroupCallMetadata(groupCall)
            val current = activeGroupCall.value ?: return@launch
            if (current.groupCallId != groupCall.id) return@launch
            if (!groupCall.isActive && groupCall.scheduledStartDate == 0 && current.state != GroupCallConnectionState.JOINING) {
                releaseGroupCallAudio(groupCall.id)
                activeGroupCall.value = null
            } else {
                activeGroupCall.update { curr ->
                    curr?.takeIf { it.groupCallId == groupCall.id }?.copy(
                        callTitle = groupCall.title.orEmpty(),
                        participantCount = groupCall.participantCount,
                        canBeManaged = groupCall.canBeManaged,
                        muteNewParticipants = groupCall.muteNewParticipants,
                        scheduledStartDate = groupCall.scheduledStartDate,
                    )
                }
            }
        }
    }

    fun handleGroupCallParticipantUpdate(
        groupCallId: Int,
        participant: TdApi.GroupCallParticipant,
    ) {
        scope.launch(Dispatchers.Main) {
            val current = activeGroupCall.value ?: return@launch
            if (current.groupCallId != groupCallId) return@launch
            val model = mapParticipant(participant)
            if (model.key.isEmpty()) return@launch
            val removed = participant.order.isNullOrEmpty()
            val updatedList = GroupCallPolicy.upsertParticipant(current.participants, model, removed)
            activeGroupCall.update { curr ->
                if (curr == null || curr.groupCallId != groupCallId) {
                    curr
                } else if (participant.isCurrentUser && !removed) {
                    val serverMuted = participant.isMutedForAllUsers || curr.isListenOnly
                    if (serverMuted != curr.isMuted) {
                        applyLocalMuteTransportOnly(groupCallId, serverMuted)
                    }
                    curr.copy(
                        participants = updatedList,
                        isMuted = serverMuted,
                        canUnmuteSelf = participant.canUnmuteSelf && !curr.isListenOnly,
                        isHandRaised = participant.isHandRaised,
                    )
                } else {
                    curr.copy(participants = updatedList)
                }
            }
        }
    }

    fun onCallAudioServiceStopped() {
        if (session.audioPrepared) {
            activeGroupCall.value?.let { failGroupCall(it.groupCallId, "Call audio service stopped") }
        }
    }

    fun clearSession() {
        joinRequestPending = false
        val activeId = activeGroupCall.value?.groupCallId
        releaseGroupCallAudio(activeId)
        activeGroupCall.value = null
        groupCallSummaries.value = emptyMap()
    }

    fun onTrimMemory(level: Int) {
        if (!hasOngoingGroupCall && MemoryTrimPolicy.shouldClearHeavyCaches(level)) {
            session.teardownTransport(null)
            if (groupCallSummaries.value.size > MAX_CACHED_SUMMARIES) {
                groupCallSummaries.value = emptyMap()
            }
        }
    }

    private fun applyGroupCallMetadata(groupCall: TdApi.GroupCall): GroupCallSummary = GroupCallMapper.applyMetadata(groupCall, groupCallSummaries)

    private fun mapParticipant(participant: TdApi.GroupCallParticipant): GroupCallParticipantModel {
        return GroupCallMapper.mapParticipant(participant, userCache, chatMap)
    }

    private fun resolveSelfSender(current: ActiveGroupCall): TdApi.MessageSender? {
        val fromList = current.participants.firstOrNull { it.isCurrentUser }?.toTdSender()
        val meId = currentUserId()
        return fromList ?: if (meId != 0L) TdApi.MessageSenderUser(meId) else null
    }

    private fun applyLocalMute(
        groupCallId: Int,
        muted: Boolean,
    ) {
        applyLocalMuteTransportOnly(groupCallId, muted)
        activeGroupCall.update { curr ->
            if (curr?.groupCallId == groupCallId) curr.copy(isMuted = muted) else curr
        }
    }

    private fun applyLocalMuteTransportOnly(
        groupCallId: Int,
        muted: Boolean,
    ) {
        scope.launch(session.dispatcher()) {
            runCatching { session.currentTransport()?.setMuted(groupCallId, muted) }
        }
    }

    private fun onTransportState(
        groupCallId: Int,
        state: TransportState,
    ) {
        scope.launch(Dispatchers.Main) {
            val current = activeGroupCall.value ?: return@launch
            if (current.groupCallId != groupCallId || !current.isOngoing) return@launch
            when (state) {
                TransportState.CONNECTED -> {
                    activeGroupCall.value = current.copy(state = GroupCallConnectionState.CONNECTED)
                    startDurationClock(groupCallId)
                }
                TransportState.CONNECTING -> {
                    activeGroupCall.value = current.copy(state = GroupCallConnectionState.RECONNECTING)
                }
                else -> failGroupCall(groupCallId, "Voice chat audio connection ended")
            }
        }
    }

    private fun startDurationClock(groupCallId: Int) {
        if (connectedAt == null) connectedAt = SystemClock.elapsedRealtime()
        if (callClock?.isActive == true) return
        callClock =
            scope.launch {
                while (activeGroupCall.value?.groupCallId == groupCallId) {
                    val startMs = connectedAt ?: SystemClock.elapsedRealtime()
                    val elapsedSec = ((SystemClock.elapsedRealtime() - startMs) / MILLIS_PER_SECOND).toInt()
                    activeGroupCall.update { curr ->
                        if (curr?.groupCallId == groupCallId) curr.copy(durationSec = elapsedSec) else curr
                    }
                    delay(MILLIS_PER_SECOND)
                }
            }
    }

    private fun failGroupCall(
        groupCallId: Int,
        message: String,
    ) {
        val current = activeGroupCall.value
        if (current?.groupCallId == groupCallId) {
            activeGroupCall.value = current.copy(state = GroupCallConnectionState.ERROR)
        }
        releaseGroupCallAudio(groupCallId)
        reportOperationError(message)
        tdClient()?.send(TdApi.LeaveGroupCall(groupCallId)) { }
        activeGroupCall.value = null
    }

    private fun hasRecordAudioPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    private fun prepareCallAudio() {
        session.prepareAudio(
            onFocusLost = {
                activeGroupCall.value?.let {
                    scope.launch(Dispatchers.Main) { leaveGroupCall() }
                }
            },
            onState = { state -> applyAudioStateUpdate(state) },
        )
    }

    private fun applyAudioStateUpdate(state: CallAudioState) {
        activeGroupCall.update { curr ->
            curr?.copy(
                audioRoute = state.activeRoute,
                availableAudioRoutes = state.availableRoutes,
                isSpeakerOn = state.activeRoute.type == CallAudioRouteType.SPEAKER,
            )
        }
    }

    private fun stopPreparedCallAudio() {
        session.stopAudio()
    }

    private fun releaseGroupCallAudio(groupCallId: Int?) {
        callClock?.cancel()
        callClock = null
        connectedAt = null
        session.teardownTransport(groupCallId)
        stopPreparedCallAudio()
    }

    companion object {
        private const val MAX_CACHED_SUMMARIES = 50
        private const val MILLIS_PER_SECOND = 1000L
    }
}
