package com.teleflip.app.calls

import android.content.Context
import io.github.pytgcalls.ConnectionKind
import io.github.pytgcalls.ConnectionState
import io.github.pytgcalls.NTgCalls
import io.github.pytgcalls.media.AudioDescription
import io.github.pytgcalls.media.MediaDescription
import io.github.pytgcalls.media.MediaSource
import io.github.pytgcalls.media.StreamMode
import org.json.JSONObject
import org.webrtc.ContextUtils

data class GroupCallJoinOffer(
    val audioSourceId: Int,
    val payload: String,
)

interface GroupCallTransport {
    fun prepareJoin(
        groupCallId: Int,
        listenOnly: Boolean,
        initiallyMuted: Boolean,
        onState: (TransportState) -> Unit,
    ): GroupCallJoinOffer

    fun connect(
        groupCallId: Int,
        joinResponsePayload: String,
    )

    fun setMuted(
        groupCallId: Int,
        muted: Boolean,
    )

    fun stop(groupCallId: Int)

    fun release()
}

class NtgGroupCallTransport(context: Context) : GroupCallTransport {
    @Volatile private var engine: NTgCalls? = null

    @Volatile private var activeGroupCallId: Int? = null

    @Volatile private var listenOnlySession: Boolean = false

    @Volatile private var stateCallback: ((TransportState) -> Unit)? = null

    init {
        ContextUtils.initialize(context.applicationContext)
        val created = NTgCalls()
        engine = created
        created.onConnectionChange { id, info ->
            if (id == activeGroupCallId?.toLong() && info.kind == ConnectionKind.NORMAL) {
                stateCallback?.invoke(
                    when (info.state) {
                        ConnectionState.CONNECTED -> TransportState.CONNECTED
                        ConnectionState.CONNECTING -> TransportState.CONNECTING
                        ConnectionState.CLOSED -> TransportState.CLOSED
                        else -> TransportState.FAILED
                    },
                )
            }
        }
    }

    override fun prepareJoin(
        groupCallId: Int,
        listenOnly: Boolean,
        initiallyMuted: Boolean,
        onState: (TransportState) -> Unit,
    ): GroupCallJoinOffer {
        check(activeGroupCallId == null) { "Another group call is using audio" }
        val currentEngine = checkNotNull(engine) { "Group call transport has been released" }
        activeGroupCallId = groupCallId
        listenOnlySession = listenOnly
        stateCallback = onState
        return try {
            val payload = currentEngine.createCall(groupCallId.toLong())
            val devices = NTgCalls.getMediaDevices()
            val speaker = devices.speaker.firstOrNull() ?: error("No audio output is available")
            val playback = AudioDescription(MediaSource.DEVICE, SAMPLE_RATE_HZ, CHANNELS_MONO, speaker.metadata, false)
            if (!listenOnly) {
                val microphone = devices.microphone.firstOrNull()
                if (microphone != null) {
                    val capture = AudioDescription(MediaSource.DEVICE, SAMPLE_RATE_HZ, CHANNELS_MONO, microphone.metadata, false)
                    currentEngine.setStreamSources(
                        groupCallId.toLong(),
                        StreamMode.CAPTURE,
                        MediaDescription(capture, null, null, null),
                    )
                }
            }
            if (initiallyMuted || listenOnly) {
                currentEngine.mute(groupCallId.toLong())
            }
            currentEngine.setStreamSources(
                groupCallId.toLong(),
                StreamMode.PLAYBACK,
                MediaDescription(playback, null, null, null),
            )
            GroupCallJoinOffer(
                audioSourceId = extractSsrc(payload),
                payload = payload,
            )
        } catch (error: Throwable) {
            runCatching { stop(groupCallId) }.exceptionOrNull()?.let(error::addSuppressed)
            throw error
        }
    }

    override fun connect(
        groupCallId: Int,
        joinResponsePayload: String,
    ) {
        if (activeGroupCallId != groupCallId) return
        val currentEngine = checkNotNull(engine) { "Group call transport has been released" }
        currentEngine.connect(groupCallId.toLong(), joinResponsePayload, false)
    }

    override fun setMuted(
        groupCallId: Int,
        muted: Boolean,
    ) {
        if (activeGroupCallId != groupCallId) return
        val currentEngine = engine ?: return
        if (muted || listenOnlySession) {
            currentEngine.mute(groupCallId.toLong())
        } else {
            currentEngine.unmute(groupCallId.toLong())
        }
    }

    override fun stop(groupCallId: Int) {
        if (activeGroupCallId != groupCallId) return
        activeGroupCallId = null
        listenOnlySession = false
        stateCallback = null
        engine?.stop(groupCallId.toLong())
    }

    override fun release() {
        val currentId = activeGroupCallId
        activeGroupCallId = null
        listenOnlySession = false
        stateCallback = null
        val currentEngine = engine
        engine = null
        if (currentId != null) {
            runCatching { currentEngine?.stop(currentId.toLong()) }
        }
    }

    companion object {
        private const val SAMPLE_RATE_HZ = 48000
        private const val CHANNELS_MONO = 1

        internal fun extractSsrc(payload: String): Int = runCatching { JSONObject(payload).optInt("ssrc", 0) }.getOrDefault(0)
    }
}
