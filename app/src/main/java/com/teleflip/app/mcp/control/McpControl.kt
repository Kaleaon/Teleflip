package com.teleflip.app.mcp.control

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.teleflip.app.BuildConfig
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * MCP controls for TeleFlip itself (Joe, Dec 18 2026): Settings ->
 * MCP controls, off by default. While on, the app dials OUT to the
 * internet relay (phone-only, reachable from anywhere, no PC or
 * home Wi-Fi) and answers status / events / in-app navigation
 * commands from whichever agent Joe pasted the connection block to.
 *
 * Scope is deliberately narrow: no message reading, no message
 * sending, no Telegram session or credential exposure, no control
 * outside TeleFlip. Room + token are minted fresh on every enable;
 * toggling off disconnects and revokes the pasted block.
 */
@Suppress("MagicNumber", "TooManyFunctions")
object McpControl {
    /** What the running UI lets an agent see and do. */
    interface Host {
        fun screenName(): String

        fun navigate(action: String): Boolean
    }

    private const val PREFS = "mcp_control"
    private const val KEY_EVENTS = "events"
    private const val MAX_EVENTS = 200
    private const val MAX_FRAME_BYTES = 256 * 1024
    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val HANDSHAKE_TIMEOUT_MS = 90_000
    private const val DEFAULT_READ_TICK_MS = 10_000
    private const val DEFAULT_KEEPALIVE_PING_MS = 30_000L
    private const val DEFAULT_DEAD_AFTER_MS = 90_000L
    private const val DEFAULT_INITIAL_BACKOFF_MS = 2_000L
    private const val DEFAULT_STABLE_SESSION_MS = 60_000L
    private const val DEFAULT_COMMAND_TIMEOUT_MS = 5_000L
    private const val MAX_BACKOFF_MS = 60_000L

    private val stateLock = Any()
    private val eventLogCache = McpEventLogCache(PREFS, KEY_EVENTS, MAX_EVENTS)

    private var generation: Long = 0L
    private var relayThread: Thread? = null
    private var socket: Socket? = null

    private val defaultSecureRandom = SecureRandom()
    internal var secureRandom: SecureRandom = defaultSecureRandom
    internal var socketConnector: (String, Int, Int) -> Socket = ::defaultConnectSocket
    internal var initialBackoffMs: Long = DEFAULT_INITIAL_BACKOFF_MS
    internal var relayReadTickMs: Int = DEFAULT_READ_TICK_MS
    internal var keepalivePingMs: Long = DEFAULT_KEEPALIVE_PING_MS
    internal var deadAfterMs: Long = DEFAULT_DEAD_AFTER_MS
    internal var stableSessionMs: Long = DEFAULT_STABLE_SESSION_MS
    internal var commandTimeoutMs: Long = DEFAULT_COMMAND_TIMEOUT_MS
    internal var logFlushDelayMs: Long
        get() = eventLogCache.flushDelayMs
        set(value) {
            eventLogCache.flushDelayMs = value
        }

    private val closeExecutor: ExecutorService =
        Executors.newSingleThreadExecutor { Thread(it, "mcp-control-close").apply { isDaemon = true } }

    @Volatile var enabled: Boolean = false
        private set

    @Volatile var connected: Boolean = false
        private set

    @Volatile var peerOnline: Boolean = false
        private set

    @Volatile private var room: String = ""

    @Volatile private var token: String = ""

    @Volatile private var host: Host? = null

    private val mainHandler = Handler(Looper.getMainLooper())

    fun registerHost(newHost: Host) {
        host = newHost
    }

    fun unregisterHost(oldHost: Host) {
        if (host === oldHost) host = null
    }

    fun connectionBlock(): String? = if (enabled && room.isNotEmpty()) McpControlBlock.format("TeleFlip", BuildConfig.VERSION_NAME, room, token) else null

    fun statusLine(): String =
        when {
            !enabled -> "Off - nothing is listening or dialing out."
            connected && peerOnline -> "On - relay connected, agent connected. Screen: ${screenName()}"
            connected -> "On - relay connected, waiting for an agent. Screen: ${screenName()}"
            else -> "On - connecting to relay... Screen: ${screenName()}"
        }

    fun enable(context: Context) {
        eventLogCache.ensureHydrated(context)
        val newRoom = randomId(18)
        val newToken = randomId(32)
        val previousThread: Thread?
        val previousSocket: Socket?
        val nextThread: Thread
        synchronized(stateLock) {
            generation += 1L
            val sessionGen = generation
            previousThread = relayThread
            previousSocket = socket
            socket = null
            room = newRoom
            token = newToken
            enabled = true
            connected = false
            peerOnline = false
            nextThread = Thread({ relayLoop(sessionGen, newRoom, newToken) }, "mcp-control-relay").apply { isDaemon = true }
            relayThread = nextThread
        }
        previousThread?.interrupt()
        closeSocketAsync(previousSocket)
        log("MCP controls enabled, fresh room/token minted")
        nextThread.start()
    }

    fun disable() {
        val previousThread: Thread?
        val previousSocket: Socket?
        synchronized(stateLock) {
            generation += 1L
            enabled = false
            connected = false
            peerOnline = false
            room = ""
            token = ""
            previousThread = relayThread
            relayThread = null
            previousSocket = socket
            socket = null
        }
        previousThread?.interrupt()
        closeSocketAsync(previousSocket)
        log("MCP controls disabled, block revoked")
    }

    fun events(context: Context): List<String> = eventLogCache.snapshot(context)

    fun clearEvents(context: Context) = eventLogCache.clear(context)

    fun log(message: String) = eventLogCache.append(message)

    private fun screenName(): String = host?.screenName() ?: "unknown"

    private fun randomId(bytes: Int): String {
        val raw = ByteArray(bytes)
        secureRandom.nextBytes(raw)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw)
    }

    private fun isCurrentGeneration(sessionGen: Long): Boolean = synchronized(stateLock) { enabled && generation == sessionGen }

    private fun defaultConnectSocket(
        host: String,
        port: Int,
        connectTimeoutMs: Int,
    ): Socket {
        val ssl = SSLSocketFactory.getDefault().createSocket() as SSLSocket
        try {
            // Hostname verification + SNI: a raw SSLSocket does
            // not check the certificate against the host itself.
            ssl.sslParameters = mcpRelaySslParameters(host)
            ssl.connect(InetSocketAddress(host, port), connectTimeoutMs)
            return ssl
        } catch (e: Exception) {
            closeQuietly(ssl)
            throw e
        }
    }

    private fun closeSocketAsync(toClose: Socket?) {
        if (toClose != null) closeExecutor.execute { closeQuietly(toClose) }
    }

    private fun closeQuietly(toClose: Socket?) {
        if (toClose == null) return
        try {
            toClose.close()
        } catch (ignored: Exception) {
            // Already gone; disabling must never crash the app.
        }
    }

    internal fun activeRelayThreadForTesting(): Thread? = synchronized(stateLock) { relayThread }

    internal fun currentGenerationForTesting(): Long = synchronized(stateLock) { generation }

    internal fun resetForTesting() {
        val previousThread: Thread?
        val previousSocket: Socket?
        synchronized(stateLock) {
            generation += 1L
            enabled = false
            connected = false
            peerOnline = false
            room = ""
            token = ""
            previousThread = relayThread
            relayThread = null
            previousSocket = socket
            socket = null
        }
        previousThread?.interrupt()
        closeQuietly(previousSocket)
        try {
            previousThread?.join(2_000L)
        } catch (ignored: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        eventLogCache.resetForTesting()
        host = null
        socketConnector = ::defaultConnectSocket
        secureRandom = defaultSecureRandom
        initialBackoffMs = DEFAULT_INITIAL_BACKOFF_MS
        relayReadTickMs = DEFAULT_READ_TICK_MS
        keepalivePingMs = DEFAULT_KEEPALIVE_PING_MS
        deadAfterMs = DEFAULT_DEAD_AFTER_MS
        stableSessionMs = DEFAULT_STABLE_SESSION_MS
        commandTimeoutMs = DEFAULT_COMMAND_TIMEOUT_MS
    }

    // ---- Relay connection (hand-rolled WebSocket client over TLS) ----

    private fun relayLoop(
        sessionGen: Long,
        currentRoom: String,
        currentToken: String,
    ) {
        var backoffMs = initialBackoffMs
        try {
            while (isCurrentGeneration(sessionGen)) {
                val sessionStartedAt = System.currentTimeMillis()
                try {
                    runRelaySession(sessionGen, currentRoom, currentToken)
                } catch (e: Exception) {
                    if (isCurrentGeneration(sessionGen)) log("relay connection lost: ${e.javaClass.simpleName}")
                }
                // Only a session that stayed up earns a backoff
                // reset; immediate closes keep doubling it.
                if (System.currentTimeMillis() - sessionStartedAt >= stableSessionMs) backoffMs = initialBackoffMs
                if (!isCurrentGeneration(sessionGen)) break
                try {
                    Thread.sleep(backoffMs)
                } catch (ignored: InterruptedException) {
                    Thread.currentThread().interrupt()
                    break
                }
                backoffMs = (backoffMs * 2).coerceAtMost(MAX_BACKOFF_MS)
            }
        } finally {
            synchronized(stateLock) {
                if (generation == sessionGen) {
                    connected = false
                    peerOnline = false
                    relayThread = null
                }
            }
        }
    }

    private fun runRelaySession(
        sessionGen: Long,
        currentRoom: String,
        currentToken: String,
    ) {
        if (!isCurrentGeneration(sessionGen)) return
        val ssl = socketConnector(McpControlBlock.RELAY_HOST, 443, CONNECT_TIMEOUT_MS)
        if (!attachSocketIfCurrent(sessionGen, ssl)) {
            closeQuietly(ssl)
            return
        }
        try {
            ssl.soTimeout = HANDSHAKE_TIMEOUT_MS
            val input = BufferedInputStream(ssl.getInputStream())
            val output = ssl.getOutputStream()
            handshake(ssl, input, output, currentRoom, currentToken)
            // Short read tick: an idle relay must wake the frame
            // loop so the keepalive ping can actually fire.
            ssl.soTimeout = relayReadTickMs
            if (!markConnectedIfCurrent(sessionGen)) return
            log("relay connected (room ${currentRoom.take(4)}...)")
            sendAppReady(output)
            processRelayFrames(sessionGen, input, output)
        } finally {
            detachSocketAndDisconnect(sessionGen, ssl)
            closeQuietly(ssl)
        }
    }

    private fun attachSocketIfCurrent(
        sessionGen: Long,
        ssl: Socket,
    ): Boolean = synchronized(stateLock) { (enabled && generation == sessionGen).also { if (it) socket = ssl } }

    private fun markConnectedIfCurrent(sessionGen: Long): Boolean {
        return synchronized(stateLock) { (enabled && generation == sessionGen).also { if (it) connected = true } }
    }

    private fun detachSocketAndDisconnect(
        sessionGen: Long,
        ssl: Socket,
    ) {
        synchronized(stateLock) {
            if (socket == ssl) socket = null
            if (generation == sessionGen) {
                connected = false
                peerOnline = false
            }
        }
    }

    private fun sendAppReady(output: OutputStream) {
        val ready = JSONObject().put("type", "app_ready").put("app", "teleflip").put("version", BuildConfig.VERSION_NAME)
        sendText(output, ready.toString())
    }

    private fun processRelayFrames(
        sessionGen: Long,
        input: BufferedInputStream,
        output: OutputStream,
    ) {
        var lastPing = System.currentTimeMillis()
        var lastFrameAt = lastPing
        // A fragmented message gets the dead window as its
        // total age budget: fragments or pings trickling in
        // just inside that window must not hold one unfinished
        // message (and the session) open indefinitely.
        val reassembler = McpFrameReassembler(MAX_FRAME_BYTES, deadAfterMs)
        while (isCurrentGeneration(sessionGen)) {
            val frame =
                try {
                    readFrame(input, deadAfterMs)
                } catch (ignored: SocketTimeoutException) {
                    // Idle tick: ping if due; give up on a relay
                    // silent past the dead window and reconnect.
                    // A pending fragmented message past its age
                    // budget fails here too, even if pings kept
                    // the relay looking alive.
                    reassembler.checkPendingAge(System.currentTimeMillis())
                    if (System.currentTimeMillis() - lastFrameAt > deadAfterMs) error("relay silent too long")
                    lastPing = pingIfDue(output, lastPing)
                    continue
                } ?: break
            if (!isCurrentGeneration(sessionGen)) break
            lastFrameAt = System.currentTimeMillis()
            reassembler.checkPendingAge(lastFrameAt)
            when (frame.opcode) {
                OP_PING -> sendFrame(output, OP_PONG, frame.payload)
                OP_CLOSE -> {
                    // Closing handshake (RFC 6455 7.1.2): echo a
                    // valid close back before ending the session
                    // so the relay sees a clean close instead of
                    // a dropped TCP connection. An invalid payload
                    // throws and is never echoed; a failed echo is
                    // ignored because the peer is already closing.
                    validateMcpClosePayload(frame.payload)
                    try {
                        sendFrame(output, OP_CLOSE, frame.payload)
                    } catch (ignored: Exception) {
                        // Peer already gone; session ends either way.
                    }
                    return
                }
                else ->
                    reassembler.accept(frame.fin, frame.opcode, frame.payload, lastFrameAt)?.let { complete ->
                        // Strict UTF-8 (RFC 6455 8.1): invalid bytes
                        // fail the session instead of decoding with
                        // replacement characters into the JSON parser.
                        handleText(output, sessionGen, decodeMcpTextMessage(complete))
                    }
            }
            lastPing = pingIfDue(output, lastPing)
        }
    }

    private fun pingIfDue(
        output: OutputStream,
        lastPing: Long,
    ): Long {
        val now = System.currentTimeMillis()
        if (now - lastPing <= keepalivePingMs) return lastPing
        sendText(output, JSONObject().put("type", "ping").toString())
        return now
    }

    private fun handshake(
        ssl: Socket,
        input: BufferedInputStream,
        output: OutputStream,
        currentRoom: String,
        currentToken: String,
    ) {
        val keyRaw = ByteArray(16)
        secureRandom.nextBytes(keyRaw)
        val key = Base64.getEncoder().encodeToString(keyRaw)
        val request =
            "GET /relay/$currentRoom?role=app HTTP/1.1\r\nHost: ${McpControlBlock.RELAY_HOST}\r\n" +
                "Upgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Key: $key\r\n" +
                "Sec-WebSocket-Version: 13\r\nAuthorization: Bearer $currentToken\r\n\r\n"
        output.write(request.toByteArray(Charsets.UTF_8))
        output.flush()
        // Absolute deadline, not per-byte: the socket timeout
        // resets on every byte, so a trickling relay could hold
        // the handshake (and the whole session) open for days.
        val deadline = McpReadDeadline(System.currentTimeMillis(), HANDSHAKE_TIMEOUT_MS.toLong(), "relay handshake")
        val head = StringBuilder()
        while (!head.endsWith("\r\n\r\n")) {
            ssl.soTimeout = deadline.remainingMs(System.currentTimeMillis()).toInt()
            val next = input.read()
            if (next == -1) error("relay closed during handshake")
            head.append(next.toChar())
            if (head.length > 8192) error("relay handshake too large")
        }
        validateMcpHandshake(head.toString(), key)
    }

    private class Frame(
        val fin: Boolean,
        val opcode: Int,
        val payload: ByteArray,
    )

    private fun readFrame(
        input: BufferedInputStream,
        frameBudgetMs: Long,
    ): Frame? {
        // Timeout before the first byte is the idle tick; after
        // it, a stalled frame fails the session into reconnect.
        // The whole frame also gets an absolute deadline: bytes
        // trickling in just inside each read tick would otherwise
        // stretch one frame forever, and the dead-relay check
        // only runs when a read actually times out.
        val first = input.read()
        if (first == -1) return null
        val deadline = McpReadDeadline(System.currentTimeMillis(), frameBudgetMs, "relay frame")
        return try {
            readFrameRest(input, first, deadline)
        } catch (ignored: SocketTimeoutException) {
            error("relay stalled mid-frame")
        }
    }

    private fun readFrameRest(
        input: BufferedInputStream,
        first: Int,
        deadline: McpReadDeadline,
    ): Frame? {
        val second = input.read()
        deadline.check(System.currentTimeMillis())
        if (second == -1) return null
        val fin = first and 0x80 != 0
        val opcode = first and 0x0F
        val masked = second and 0x80 != 0
        val lengthForm = second and 0x7F
        var length = lengthForm.toLong()
        if (length == 126L) {
            length = (readByte(input, deadline).toLong() shl 8) or readByte(input, deadline).toLong()
        } else if (length == 127L) {
            length = 0
            repeat(8) { length = (length shl 8) or readByte(input, deadline).toLong() }
        }
        // Negative 64-bit lengths hit the same cap.
        if (length < 0 || length > MAX_FRAME_BYTES) error("frame too large")
        // RSV/masked/control-frame/opcode rules; a masked
        // server frame is rejected here, never unmasked.
        validateMcpServerFrame(first, masked, length, lengthForm)
        val payload = ByteArray(length.toInt())
        var read = 0
        while (read < payload.size) {
            val chunk = input.read(payload, read, payload.size - read)
            if (chunk == -1) return null
            deadline.check(System.currentTimeMillis())
            read += chunk
        }
        return Frame(fin, opcode, payload)
    }

    private fun readByte(
        input: BufferedInputStream,
        deadline: McpReadDeadline,
    ): Int {
        val value = input.read()
        deadline.check(System.currentTimeMillis())
        if (value == -1) error("relay stream ended")
        return value
    }

    @Synchronized
    private fun sendText(
        output: OutputStream,
        text: String,
    ) {
        sendFrame(output, OP_TEXT, text.toByteArray(Charsets.UTF_8))
    }

    @Synchronized
    internal fun sendFrame(
        output: OutputStream,
        opcode: Int,
        payload: ByteArray,
    ) {
        val mask = ByteArray(4)
        secureRandom.nextBytes(mask)
        val headerSize =
            when {
                payload.size < 126 -> 6
                payload.size <= 0xFFFF -> 8
                else -> 14
            }
        val header = ByteArray(headerSize)
        header[0] = (0x80 or (opcode and 0x0F)).toByte()
        val maskOffset =
            when {
                payload.size < 126 -> {
                    header[1] = (0x80 or payload.size).toByte()
                    2
                }
                payload.size <= 0xFFFF -> {
                    header[1] = (0x80 or 126).toByte()
                    header[2] = (payload.size ushr 8).toByte()
                    header[3] = payload.size.toByte()
                    4
                }
                else -> {
                    header[1] = (0x80 or 127).toByte()
                    val len = payload.size.toLong()
                    for (i in 0 until 8) {
                        header[2 + i] = (len ushr (56 - i * 8)).toByte()
                    }
                    10
                }
            }
        System.arraycopy(mask, 0, header, maskOffset, 4)
        val masked = ByteArray(payload.size)
        for (i in payload.indices) {
            masked[i] = (payload[i].toInt() xor mask[i and 3].toInt()).toByte()
        }
        output.write(header)
        output.write(masked)
        output.flush()
    }

    // ---- JSON-RPC surface: status / events / navigation only ----

    private fun handleText(
        output: OutputStream,
        sessionGen: Long,
        text: String,
    ) {
        // Depth pre-scan: org.json recursion on a deeply nested frame overflows the stack
        // (an Error the parse guard below cannot catch) and kills the relay thread.
        if (mcpJsonNestingTooDeep(text)) {
            log("ignored over-nested JSON frame")
            return
        }
        val frame =
            try {
                // JSONObject ignores trailing content, keeps the last
                // duplicate, and accepts non-JSON syntax: reject all
                // before parsing, so an oversized number token is
                // never materialized as a huge BigInteger/BigDecimal.
                if (mcpFrameShapeRejected(text)) throw IllegalArgumentException("frame shape")
                JSONObject(text)
            } catch (_: Exception) {
                // Not a JSON object: answer id-null, never drop silently (mcpUnparseableFrameError).
                val parseError = mcpUnparseableFrameError(text)
                log("rejected frame with ${parseError.second}")
                sendText(output, mcpErrorReply(JSONObject.NULL, parseError.first, parseError.second))
                return
            }
        // Control frames are judged by raw shape, never
        // optString/optBoolean coercion, and a JSON-RPC-shaped
        // frame is never control -- its stray "type" is the
        // request guard's unknown member, answered under its
        // id, or the response guard's ignore (see
        // mcpRelayControl/mcpIsJsonRpcShaped).
        val control = mcpRelayControl(frame.opt("type"), frame.opt("online"), mcpIsJsonRpcShaped(frame.keys().asSequence().toList()))
        if (control != McpRelayControl.NONE) return handleRelayControl(output, sessionGen, control)
        // A response (result/error, no method) is never
        // answered: a reply to one could ping-pong
        // (see mcpIsResponseFrame).
        if (mcpIsResponseFrame(frame.has("method"), frame.has("result"), frame.has("error"))) {
            return log("ignored JSON-RPC response frame")
        }
        // No id: a JSON-RPC notification. Never answered or
        // dispatched (a command sent as one must not
        // navigate), but logged (see mcpNotificationLog).
        if (!frame.has("id")) return log(mcpNotificationFrameLog(frame))
        val rawId = frame.get("id")
        // Only a well-formed request may dispatch: a legal id
        // (string/number/null), a "2.0" version when present, a
        // string method, object params when present, and no
        // top-level member outside jsonrpc/id/method/params.
        // Anything else is answered as an
        // invalid request (id null when the id itself is bad,
        // per spec) and never runs a command -- optString /
        // optJSONObject would otherwise coerce or silently
        // substitute empty params (see mcpJsonRpcRequestError).
        val id = if (rawId == JSONObject.NULL) rawId else mcpEchoableJsonRpcId(rawId)
        val requestError = mcpFrameRequestError(frame, id)
        if (requestError != null) {
            log("ignored frame with ${requestError.second}")
            val replyId = mcpJsonRpcReplyId(id, JSONObject.NULL)
            sendText(output, mcpErrorReply(replyId, requestError.first, requestError.second))
            return
        }
        val method = frame.optString("method")
        val params = frame.optJSONObject("params") ?: JSONObject()
        val result =
            try {
                dispatch(sessionGen, method, params)
            } catch (e: Exception) {
                log("command failed (${mcpBoundedEcho(method)}): ${mcpBoundedEcho(e.message.orEmpty(), 256)}")
                val error = JSONObject().put("code", mcpDispatchErrorCode(e)).put("message", mcpBoundedEcho(e.message ?: "failed", 256))
                sendText(output, JSONObject().put("jsonrpc", "2.0").put("id", id).put("error", error).toString())
                return
            }
        sendText(output, JSONObject().put("jsonrpc", "2.0").put("id", id).put("result", result).toString())
    }

    private fun handleRelayControl(
        output: OutputStream,
        sessionGen: Long,
        control: McpRelayControl,
    ) {
        when (control) {
            McpRelayControl.PEER_ON, McpRelayControl.PEER_OFF, McpRelayControl.PEER_MALFORMED -> {
                if (!isCurrentGeneration(sessionGen)) return
                if (control == McpRelayControl.PEER_MALFORMED) return log("ignored malformed relay_peer frame")
                peerOnline = control == McpRelayControl.PEER_ON
                log(if (peerOnline) "agent connected" else "agent disconnected")
            }
            McpRelayControl.PING -> sendText(output, JSONObject().put("type", "pong").toString())
            McpRelayControl.PONG, McpRelayControl.NONE -> Unit
        }
    }

    private fun dispatch(
        sessionGen: Long,
        method: String,
        params: JSONObject,
    ): Any {
        // "_meta" rides on any method's params and no branch
        // read it, and unknown param keys were silently
        // ignored: either is invalid params, never a silent
        // success (see mcpRequireMetaParams/mcpAllowedKeys).
        requireDispatchShape(method, params)
        return when (method) {
            "initialize" -> initializeJson(params)
            // MCP liveness: ping answers an empty result, never
            // "unknown method" (distinct from relay type-ping).
            "ping" -> JSONObject()
            "status" -> statusJson()
            "events" -> mcpEventsJson(params, eventLogCache.snapshot(), MAX_EVENTS)
            "command" -> commandJson(sessionGen, params.opt("action"))
            "tools/list" -> toolsListJson(params)
            "tools/call" -> toolCallJson(sessionGen, params)
            else -> throw McpDispatchException(-32601, "unknown method: ${mcpBoundedEcho(method)}")
        }
    }

    // Raw shapes, judged before answering: a malformed
    // handshake is invalid params (-32602), never a success
    // reply (see mcpRequireInitializeParams).
    private fun initializeJson(params: JSONObject): JSONObject =
        JSONObject().put("protocolVersion", "2025-03-26").put("capabilities", JSONObject().put("tools", JSONObject()))
            .put("serverInfo", JSONObject().put("name", "teleflip-mcp-control").put("version", BuildConfig.VERSION_NAME))
            .also {
                mcpRequireInitializeParams(
                    params.opt("protocolVersion"),
                    params.has("capabilities"),
                    params.optJSONObject("capabilities") != null,
                    params.has("clientInfo"),
                    params.optJSONObject("clientInfo") != null,
                    params.optJSONObject("clientInfo")?.opt("name"),
                    params.optJSONObject("clientInfo")?.opt("version"),
                )
                requireCapabilitiesShape(params)
                requireClientInfoShape(params)
            }

    private fun statusJson(): JSONObject =
        JSONObject().put("app", "TeleFlip").put("version", BuildConfig.VERSION_NAME).put("screen", screenName())
            .put("mcpEnabled", enabled).put("relayConnected", connected).put("agentConnected", peerOnline)

    // Null when the issuing session is no longer current:
    // revocation (toggle off / fresh room) must cover commands
    // already posted to the main thread, not just future ones.
    internal fun navigateIfCurrent(
        sessionGen: Long,
        action: String,
    ): Boolean? = if (!isCurrentGeneration(sessionGen)) null else host?.navigate(action) ?: false

    private fun commandJson(
        sessionGen: Long,
        rawAction: Any?,
    ): JSONObject {
        // Raw, not optString: a non-string action is invalid
        // params (-32602), never coerced text (see
        // mcpRequireInnerParams).
        mcpRequireInnerParams("command", null, false, false, rawAction)
        val action = rawAction as String
        if (!McpControlBlock.isAllowedAction(action)) throw McpDispatchException(-32602, "action not allowed: ${mcpBoundedEcho(action)}")
        log("agent command: $action")
        // A busy main thread must cancel the command, not just
        // report it undone and then run it late anyway.
        val pending = McpPendingCommand()
        val revoked = AtomicBoolean(false)
        mainHandler.post { pending.run { navigateIfCurrent(sessionGen, action).also { if (it == null) revoked.set(true) } ?: false } }
        val outcome = pending.awaitResult(commandTimeoutMs)
        val done = outcome ?: false
        val failure = pending.failure
        val verdict =
            when {
                outcome == null -> "timed out, cancelled"
                revoked.get() -> "revoked"
                failure != null -> "failed: $failure"
                done -> "done"
                else -> "not done"
            }
        log("command $action -> $verdict (screen ${screenName()})")
        return JSONObject().put("action", action).put("done", done).put("timedOut", outcome == null).put("revoked", revoked.get())
            .put("screen", screenName()).apply { failure?.let { put("error", mcpBoundedEcho(it, 256)) } }
    }

    private fun toolsListJson(params: JSONObject): JSONObject {
        // One page, no nextCursor ever issued: a present cursor
        // is invalid params, never a silent first page again
        // (see mcpRequireToolsListParams).
        mcpRequireToolsListParams(params.opt("cursor"))

        val command = mcpToolListEntry("teleflip_command", "Navigation; {action: ${McpControlBlock.ACTIONS.joinToString("|")}}")
        val tools =
            JSONArray().put(mcpToolListEntry("teleflip_status", "TeleFlip version, current screen, relay state"))
                .put(mcpToolListEntry("teleflip_events", "Recent MCP-control diagnostic events; {limit?: positive int}")).put(command)
        return JSONObject().put("tools", tools)
    }

    private fun toolCallJson(
        sessionGen: Long,
        params: JSONObject,
    ): JSONObject {
        // Raw name/arguments, not optString/optJSONObject: a
        // non-string name, non-object arguments, or an
        // argument key the tool does not take is invalid
        // params (-32602), never coerced, emptied, or ignored
        // into a well-formed call (see mcpRequireInnerParams).
        val args = params.optJSONObject("arguments")
        mcpRequireInnerParams("tools/call", params.opt("name"), params.has("arguments"), args != null, args?.opt("action"), mcpJsonKeys(args))
        val name = params.opt("name") as String
        val inner =
            when (name) {
                "teleflip_status" -> statusJson()
                "teleflip_events" -> dispatch(sessionGen, "events", args ?: JSONObject())
                "teleflip_command" -> commandJson(sessionGen, args?.opt("action"))
                else -> throw McpDispatchException(-32602, "unknown tool: ${mcpBoundedEcho(name)}")
            }
        return JSONObject().put("content", JSONArray().put(JSONObject().put("type", "text").put("text", inner.toString())))
    }

    private const val OP_TEXT = 1
    private const val OP_CLOSE = 8
    private const val OP_PING = 9
    private const val OP_PONG = 10
}

// The events answer. The raw "limit" param is judged before
// answering: a present-but-wrong limit is invalid params,
// never a silent whole log (see mcpEventsLimit).
// teleflip_events arguments arrive here too, via dispatch.
// Top-level so McpControl's LargeClass budget is spent on the
// relay, not answer plumbing.
private fun mcpEventsJson(
    params: JSONObject,
    events: List<String>,
    maxEvents: Int,
): JSONObject = JSONObject().put("events", JSONArray(events.takeLast(mcpEventsLimit(params.opt("limit"), maxEvents))))

// One tools/list entry. Top-level so McpControl's LargeClass
// budget is spent on the relay, not list plumbing (the local
// folded form also failed CI ktlint's parameter wrapping).
private fun mcpToolListEntry(
    name: String,
    description: String,
): JSONObject =
    JSONObject().put("name", name).put("description", description)
        .put("inputSchema", mcpToolInputSchema(name))

// The argument schema a tool actually takes. Every entry
// used to advertise a bare {"type":"object"}, so an agent
// could not see that teleflip_command needs an action from
// the allowed set, that teleflip_events takes a positive
// integer limit, or that teleflip_status takes nothing --
// and unknown argument keys were then silently ignored
// server-side. The schema now names the properties (action
// as an enum of the allowed actions, required) and closes
// the object, matching the unknown-key guard dispatch and
// tools/call enforce (see mcpAllowedKeys).
private fun mcpToolInputSchema(name: String): JSONObject {
    val properties =
        when (name) {
            "teleflip_events" -> JSONObject().put("limit", JSONObject().put("type", "integer").put("minimum", 1))
            "teleflip_command" -> JSONObject().put("action", JSONObject().put("type", "string").put("enum", JSONArray(McpControlBlock.ACTIONS)))
            else -> JSONObject()
        }
    return JSONObject().put("type", "object").put("properties", properties).put("additionalProperties", false)
        .apply { if (name == "teleflip_command") put("required", JSONArray(listOf("action"))) }
}

// Capabilities' inner members get the same present-but-wrong
// treatment as clientInfo's, judged after capabilities itself
// (see mcpRequireCapabilities). Top-level so McpControl's
// LargeClass budget is spent on the relay, not shape plumbing.
private fun requireCapabilitiesShape(params: JSONObject) {
    val capabilities = params.optJSONObject("capabilities")
    mcpRequireCapabilities(
        capabilities?.optJSONObject("roots")?.opt("listChanged"),
        mcpCapabilityMember("experimental", capabilities?.has("experimental") == true, capabilities?.optJSONObject("experimental") != null),
        mcpCapabilityMember("sampling", capabilities?.has("sampling") == true, capabilities?.optJSONObject("sampling") != null),
        mcpCapabilityMember("elicitation", capabilities?.has("elicitation") == true, capabilities?.optJSONObject("elicitation") != null),
        mcpCapabilityMember("roots", capabilities?.has("roots") == true, capabilities?.optJSONObject("roots") != null),
    )
}

// clientInfo's remaining Implementation members (title,
// websiteUrl, icons) get the same present-but-wrong treatment
// as its name/version, judged after clientInfo itself (see
// mcpRequireClientInfo). Each icon arrives as its present
// members only, sizes unfolded to a list when it came as an
// array; a non-object icon is a null entry. Top-level so
// McpControl's LargeClass budget is spent on the relay, not
// shape plumbing.
private fun requireClientInfoShape(params: JSONObject) {
    val clientInfo = params.optJSONObject("clientInfo")
    val icons = clientInfo?.optJSONArray("icons")
    mcpRequireClientInfo(
        clientInfo?.opt("title"),
        clientInfo?.opt("websiteUrl"),
        if (clientInfo?.has("icons") == true) icons != null else null,
        icons?.let { array -> (0 until array.length()).map { mcpIconShape(array.optJSONObject(it)) } }
            ?: emptyList(),
    )
}

private fun mcpIconShape(icon: JSONObject?): Map<String, Any?>? {
    if (icon == null) return null
    val shape = mutableMapOf<String, Any?>()
    for (member in listOf("src", "mimeType", "theme")) {
        if (icon.has(member)) shape[member] = icon.opt(member)
    }
    if (icon.has("sizes")) {
        val sizes = icon.optJSONArray("sizes")
        shape["sizes"] =
            sizes?.let { array -> (0 until array.length()).map { array.opt(it) } }
                ?: icon.opt("sizes")
    }
    return shape
}

// "_meta" and its progressToken get the same present-but-wrong
// treatment, judged for every method before dispatch (see
// mcpRequireMetaParams), and a param key the method does not
// take is invalid params rather than silently ignored (see
// mcpAllowedKeys). Top-level so McpControl's LargeClass
// budget is spent on the relay, not shape plumbing.
private fun requireDispatchShape(
    method: String,
    params: JSONObject,
) {
    val meta = params.optJSONObject("_meta")
    mcpRequireMetaParams(params.has("_meta"), meta != null, meta?.opt("progressToken"))
    mcpAllowedKeys(method)?.let { allowed ->
        mcpUnknownKeysError(mcpJsonKeys(params), allowed)?.let {
            throw IllegalArgumentException(it.second)
        }
    }
}

// A params/arguments object's keys as a list, for the
// unknown-key guard (see mcpUnknownKeysError).
private fun mcpJsonKeys(obj: JSONObject?): List<String> = obj?.keys()?.asSequence()?.toList().orEmpty()

// One JSON-RPC error reply. Top-level so McpControl's
// LargeClass budget is spent on the relay, not plumbing.
private fun mcpErrorReply(
    id: Any,
    code: Int,
    message: String,
): String =
    JSONObject().put("jsonrpc", "2.0").put("id", id)
        .put("error", JSONObject().put("code", code).put("message", message)).toString()

// The log line for a no-id notification frame, shape judged
// before the method is named (see mcpNotificationLog).
// Top-level so McpControl's LargeClass budget is spent on the
// relay, not shape plumbing.
private fun mcpNotificationFrameLog(frame: JSONObject): String =
    mcpNotificationLog(
        frame.opt("method"),
        frame.opt("jsonrpc"),
        frame.has("params"),
        frame.optJSONObject("params") != null,
        mcpJsonKeys(frame),
    )

// The request-shape verdict for one frame (see
// mcpJsonRpcRequestError). Top-level so McpControl's
// LargeClass budget is spent on the relay, not shape plumbing.
private fun mcpFrameRequestError(
    frame: JSONObject,
    id: Any?,
): Pair<Int, String>? =
    mcpJsonRpcRequestError(
        frame.opt("jsonrpc"),
        id != null,
        frame.opt("method"),
        frame.has("params"),
        frame.optJSONObject("params") != null,
        mcpJsonKeys(frame),
    )
