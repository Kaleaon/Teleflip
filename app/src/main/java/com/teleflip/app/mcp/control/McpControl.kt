package com.teleflip.app.mcp.control

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.util.Base64
import com.teleflip.app.BuildConfig
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.OutputStream
import java.net.Socket
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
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

    @Volatile
    var enabled: Boolean = false
        private set

    @Volatile
    var connected: Boolean = false
        private set

    @Volatile
    var peerOnline: Boolean = false
        private set

    @Volatile
    private var room: String = ""

    @Volatile
    private var token: String = ""

    @Volatile
    private var host: Host? = null

    @Volatile
    private var socket: Socket? = null

    private var prefs: SharedPreferences? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    fun registerHost(newHost: Host) {
        host = newHost
    }

    fun unregisterHost(oldHost: Host) {
        if (host === oldHost) host = null
    }

    fun connectionBlock(): String? =
        if (enabled && room.isNotEmpty()) {
            McpControlBlock.format("TeleFlip", BuildConfig.VERSION_NAME, room, token)
        } else {
            null
        }

    fun statusLine(): String =
        when {
            !enabled -> "Off - nothing is listening or dialing out."
            connected && peerOnline -> "On - relay connected, agent connected. Screen: ${screenName()}"
            connected -> "On - relay connected, waiting for an agent. Screen: ${screenName()}"
            else -> "On - connecting to relay... Screen: ${screenName()}"
        }

    fun enable(context: Context) {
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        room = randomId(18)
        token = randomId(32)
        enabled = true
        log("MCP controls enabled, fresh room/token minted")
        Thread({ relayLoop() }, "mcp-control-relay").apply { isDaemon = true }.start()
    }

    fun disable() {
        enabled = false
        connected = false
        peerOnline = false
        room = ""
        token = ""
        log("MCP controls disabled, block revoked")
        closeSocket()
    }

    fun events(context: Context): List<String> {
        val store = prefs ?: context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = store
        return store.getString(KEY_EVENTS, "")?.lines()?.filter { it.isNotEmpty() } ?: emptyList()
    }

    fun clearEvents(context: Context) {
        val store = prefs ?: context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = store
        store.edit().remove(KEY_EVENTS).apply()
        log("event log cleared")
    }

    fun log(message: String) {
        val store = prefs ?: return
        val stamp = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        val kept = (eventsFrom(store) + "$stamp $message").takeLast(MAX_EVENTS)
        store.edit().putString(KEY_EVENTS, kept.joinToString("\n")).apply()
    }

    private fun eventsFrom(store: SharedPreferences): List<String> = store.getString(KEY_EVENTS, "")?.lines()?.filter { it.isNotEmpty() } ?: emptyList()

    private fun screenName(): String = host?.screenName() ?: "unknown"

    private fun randomId(bytes: Int): String {
        val raw = ByteArray(bytes)
        SecureRandom().nextBytes(raw)
        return Base64.encodeToString(raw, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    private fun closeSocket() {
        try {
            socket?.close()
        } catch (_: Exception) {
            // Already gone; disabling must never crash the app.
        }
        socket = null
    }

    // ---- Relay connection (hand-rolled WebSocket client over TLS) ----

    private fun relayLoop() {
        var backoffMs = 2_000L
        while (enabled) {
            try {
                runRelaySession()
                backoffMs = 2_000L
            } catch (e: Exception) {
                if (enabled) log("relay connection lost: ${e.javaClass.simpleName}")
            }
            connected = false
            peerOnline = false
            closeSocket()
            if (!enabled) break
            try {
                Thread.sleep(backoffMs)
            } catch (_: InterruptedException) {
                break
            }
            backoffMs = (backoffMs * 2).coerceAtMost(60_000L)
        }
    }

    private fun runRelaySession() {
        val currentRoom = room
        val currentToken = token
        val ssl = SSLSocketFactory.getDefault().createSocket(McpControlBlock.RELAY_HOST, 443)
        socket = ssl
        ssl.soTimeout = 90_000
        val input = BufferedInputStream(ssl.getInputStream())
        val output = ssl.getOutputStream()
        handshake(input, output, currentRoom, currentToken)
        connected = true
        log("relay connected (room ${currentRoom.take(4)}...)")
        sendText(
            output,
            JSONObject()
                .put("type", "app_ready")
                .put("app", "teleflip")
                .put("version", BuildConfig.VERSION_NAME)
                .toString(),
        )
        var lastPing = System.currentTimeMillis()
        while (enabled) {
            val frame = readFrame(input) ?: break
            when (frame.opcode) {
                OP_TEXT -> handleText(output, String(frame.payload, Charsets.UTF_8))
                OP_PING -> sendFrame(output, OP_PONG, frame.payload)
                OP_CLOSE -> return
                else -> Unit
            }
            if (System.currentTimeMillis() - lastPing > 30_000) {
                sendText(output, JSONObject().put("type", "ping").toString())
                lastPing = System.currentTimeMillis()
            }
        }
    }

    private fun handshake(
        input: BufferedInputStream,
        output: OutputStream,
        currentRoom: String,
        currentToken: String,
    ) {
        val keyRaw = ByteArray(16)
        SecureRandom().nextBytes(keyRaw)
        val key = Base64.encodeToString(keyRaw, Base64.NO_WRAP)
        val request =
            "GET /relay/$currentRoom?role=app HTTP/1.1\r\n" +
                "Host: ${McpControlBlock.RELAY_HOST}\r\n" +
                "Upgrade: websocket\r\n" +
                "Connection: Upgrade\r\n" +
                "Sec-WebSocket-Key: $key\r\n" +
                "Sec-WebSocket-Version: 13\r\n" +
                "Authorization: Bearer $currentToken\r\n" +
                "\r\n"
        output.write(request.toByteArray(Charsets.UTF_8))
        output.flush()
        val head = StringBuilder()
        while (!head.endsWith("\r\n\r\n")) {
            val next = input.read()
            if (next == -1) error("relay closed during handshake")
            head.append(next.toChar())
            if (head.length > 8192) error("relay handshake too large")
        }
        if (!head.contains(" 101")) error("relay refused upgrade: ${head.lineSequence().firstOrNull()}")
    }

    private class Frame(
        val opcode: Int,
        val payload: ByteArray,
    )

    private fun readFrame(input: BufferedInputStream): Frame? {
        val first = input.read()
        if (first == -1) return null
        val second = input.read()
        if (second == -1) return null
        val opcode = first and 0x0F
        val masked = second and 0x80 != 0
        var length = (second and 0x7F).toLong()
        if (length == 126L) {
            length = (readByte(input).toLong() shl 8) or readByte(input).toLong()
        } else if (length == 127L) {
            length = 0
            repeat(8) { length = (length shl 8) or readByte(input).toLong() }
        }
        if (length > MAX_FRAME_BYTES) error("frame too large")
        val mask = if (masked) ByteArray(4) { readByte(input).toByte() } else null
        val payload = ByteArray(length.toInt())
        var read = 0
        while (read < payload.size) {
            val chunk = input.read(payload, read, payload.size - read)
            if (chunk == -1) return null
            read += chunk
        }
        if (mask != null) {
            for (i in payload.indices) payload[i] = (payload[i].toInt() xor mask[i % 4].toInt()).toByte()
        }
        return Frame(opcode, payload)
    }

    private fun readByte(input: BufferedInputStream): Int {
        val value = input.read()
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

    private fun sendFrame(
        output: OutputStream,
        opcode: Int,
        payload: ByteArray,
    ) {
        val mask = ByteArray(4)
        SecureRandom().nextBytes(mask)
        val header = mutableListOf<Byte>()
        header.add((0x80 or opcode).toByte())
        when {
            payload.size < 126 -> header.add((0x80 or payload.size).toByte())
            payload.size <= 0xFFFF -> {
                header.add((0x80 or 126).toByte())
                header.add((payload.size shr 8).toByte())
                header.add(payload.size.toByte())
            }
            else -> {
                header.add((0x80 or 127).toByte())
                repeat(8) { header.add((payload.size.toLong() shr (56 - it * 8)).toByte()) }
            }
        }
        header.addAll(mask.toList())
        val masked = ByteArray(payload.size) { (payload[it].toInt() xor mask[it % 4].toInt()).toByte() }
        output.write(header.toByteArray())
        output.write(masked)
        output.flush()
    }

    // ---- JSON-RPC surface: status / events / navigation only ----

    private fun handleText(
        output: OutputStream,
        text: String,
    ) {
        val frame =
            try {
                JSONObject(text)
            } catch (_: Exception) {
                log("ignored non-JSON frame")
                return
            }
        when (frame.optString("type")) {
            "relay_peer" -> {
                peerOnline = frame.optBoolean("online")
                log(if (peerOnline) "agent connected" else "agent disconnected")
                return
            }
            "ping" -> {
                sendText(output, JSONObject().put("type", "pong").toString())
                return
            }
            "pong" -> return
        }
        if (!frame.has("id")) return
        val id = frame.get("id")
        val method = frame.optString("method")
        val params = frame.optJSONObject("params") ?: JSONObject()
        val result =
            try {
                dispatch(method, params)
            } catch (e: Exception) {
                log("command failed ($method): ${e.message}")
                sendText(
                    output,
                    JSONObject()
                        .put("jsonrpc", "2.0")
                        .put("id", id)
                        .put("error", JSONObject().put("code", -32603).put("message", e.message ?: "failed"))
                        .toString(),
                )
                return
            }
        sendText(
            output,
            JSONObject().put("jsonrpc", "2.0").put("id", id).put("result", result).toString(),
        )
    }

    private fun dispatch(
        method: String,
        params: JSONObject,
    ): Any =
        when (method) {
            "initialize" ->
                JSONObject()
                    .put("protocolVersion", "2025-03-26")
                    .put("capabilities", JSONObject().put("tools", JSONObject()))
                    .put(
                        "serverInfo",
                        JSONObject().put("name", "teleflip-mcp-control").put("version", BuildConfig.VERSION_NAME),
                    )
            "status" -> statusJson()
            "events" -> JSONObject().put("events", JSONArray(prefs?.let { eventsFrom(it) } ?: emptyList<String>()))
            "command" -> commandJson(params.optString("action"))
            "tools/list" -> toolsListJson()
            "tools/call" -> toolCallJson(params)
            else -> error("unknown method: $method")
        }

    private fun statusJson(): JSONObject =
        JSONObject()
            .put("app", "TeleFlip")
            .put("version", BuildConfig.VERSION_NAME)
            .put("screen", screenName())
            .put("mcpEnabled", enabled)
            .put("relayConnected", connected)
            .put("agentConnected", peerOnline)

    private fun commandJson(action: String): JSONObject {
        if (!McpControlBlock.isAllowedAction(action)) error("action not allowed: $action")
        log("agent command: $action")
        var done = false
        val latch = java.util.concurrent.CountDownLatch(1)
        mainHandler.post {
            done = host?.navigate(action) ?: false
            latch.countDown()
        }
        latch.await(5, java.util.concurrent.TimeUnit.SECONDS)
        log("command $action -> ${if (done) "done" else "no host"} (screen ${screenName()})")
        return JSONObject().put("action", action).put("done", done).put("screen", screenName())
    }

    private fun toolsListJson(): JSONObject {
        fun tool(
            name: String,
            description: String,
        ): JSONObject =
            JSONObject()
                .put("name", name)
                .put("description", description)
                .put("inputSchema", JSONObject().put("type", "object"))
        return JSONObject().put(
            "tools",
            JSONArray()
                .put(tool("teleflip_status", "TeleFlip version, current screen, relay state"))
                .put(tool("teleflip_events", "Recent MCP-control diagnostic events"))
                .put(
                    tool(
                        "teleflip_command",
                        "In-app navigation only; arguments {action: ${McpControlBlock.ACTIONS.joinToString("|")}}",
                    ),
                ),
        )
    }

    private fun toolCallJson(params: JSONObject): JSONObject {
        val args = params.optJSONObject("arguments") ?: JSONObject()
        val inner =
            when (params.optString("name")) {
                "teleflip_status" -> statusJson()
                "teleflip_events" -> dispatch("events", args)
                "teleflip_command" -> commandJson(args.optString("action"))
                else -> error("unknown tool: ${params.optString("name")}")
            }
        return JSONObject().put(
            "content",
            JSONArray().put(JSONObject().put("type", "text").put("text", inner.toString())),
        )
    }

    private const val OP_TEXT = 1
    private const val OP_CLOSE = 8
    private const val OP_PING = 9
    private const val OP_PONG = 10
}
