package com.teleflip.app.mcp.control

import android.content.Context
import android.content.SharedPreferences
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.Mockito
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Socket
import java.security.SecureRandom
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class McpControlTest {
    private lateinit var fakePrefs: InMemorySharedPreferences
    private lateinit var mockContext: Context

    @Before
    fun setUp() {
        McpControl.resetForTesting()
        fakePrefs = InMemorySharedPreferences()
        mockContext = Mockito.mock(Context::class.java)
        Mockito.`when`(mockContext.applicationContext).thenReturn(mockContext)
        Mockito.`when`(mockContext.getSharedPreferences("mcp_control", Context.MODE_PRIVATE)).thenReturn(fakePrefs)
    }

    @After
    fun tearDown() {
        McpControl.resetForTesting()
    }

    @Test
    fun repeatedEnableDisableKeepsAtMostOneActiveSocketAndRelayThread() {
        val openSockets = AtomicInteger(0)
        val maxConcurrentSockets = AtomicInteger(0)
        val observedTimeouts = CopyOnWriteArrayList<Int>()
        val createdSockets = CopyOnWriteArrayList<BlockingFakeSocket>()

        McpControl.initialBackoffMs = 50L
        McpControl.socketConnector = { _, _, timeoutMs ->
            observedTimeouts.add(timeoutMs)
            val sock =
                BlockingFakeSocket(
                    onOpen = {
                        val active = openSockets.incrementAndGet()
                        maxConcurrentSockets.accumulateAndGet(active, Math::max)
                    },
                    onClose = {
                        openSockets.decrementAndGet()
                    },
                )
            createdSockets.add(sock)
            sock
        }

        repeat(6) {
            McpControl.enable(mockContext)
            val deadline = System.currentTimeMillis() + 2_000L
            while (createdSockets.size <= it && System.currentTimeMillis() < deadline) {
                Thread.sleep(10L)
            }
            assertTrue("Expected at most one active relay thread", activeRelayThreadCount() <= 1)
            McpControl.disable()
            waitUntil(2_000L) { openSockets.get() == 0 && activeRelayThreadCount() == 0 }
        }

        assertTrue("Expected fake socket connector to be invoked", observedTimeouts.isNotEmpty())
        assertTrue("All socket connects must use 15s timeout", observedTimeouts.all { it == 15_000 })
        assertEquals(0, openSockets.get())
        assertEquals(0, activeRelayThreadCount())
        assertTrue("Expected at most one concurrent open socket, saw ${maxConcurrentSockets.get()}", maxConcurrentSockets.get() <= 1)
        assertTrue("All created sockets must be closed", createdSockets.all { it.isClosed })
    }

    @Test
    fun disableInterruptsBackoffSleepPromptlyAndNeverClosesSocketOnCallerThread() {
        val callerThread = Thread.currentThread()
        val closeOnCallerThread = AtomicBoolean(false)
        val socketClosedLatch = CountDownLatch(1)
        val enteredBackoffLatch = CountDownLatch(1)
        val firstConnectLatch = CountDownLatch(1)
        val connectAttempt = AtomicInteger(0)

        McpControl.initialBackoffMs = 30_000L
        McpControl.socketConnector = { _, _, _ ->
            if (connectAttempt.incrementAndGet() == 1) {
                firstConnectLatch.countDown()
                BlockingFakeSocket(
                    onOpen = {},
                    onClose = {
                        if (Thread.currentThread() == callerThread) {
                            closeOnCallerThread.set(true)
                        }
                        socketClosedLatch.countDown()
                    },
                )
            } else {
                enteredBackoffLatch.countDown()
                throw IOException("simulated relay failure")
            }
        }

        // First test: disable() closes active socket off the caller thread.
        McpControl.enable(mockContext)
        assertTrue("Relay should connect first socket", firstConnectLatch.await(2, TimeUnit.SECONDS))
        // Wait briefly for socket attachment.
        Thread.sleep(50L)
        McpControl.disable()
        assertTrue("Socket should close asynchronously", socketClosedLatch.await(2, TimeUnit.SECONDS))
        assertFalse("Socket.close() must never run on caller thread", closeOnCallerThread.get())
        waitUntil(2_000L) { activeRelayThreadCount() == 0 }

        // Second test: disable() during a 30s backoff sleep interrupts thread promptly.
        McpControl.enable(mockContext)
        assertTrue("Relay should fail connect and enter backoff sleep", enteredBackoffLatch.await(2, TimeUnit.SECONDS))
        val relayThread = McpControl.activeRelayThreadForTesting()
        assertNotNull(relayThread)
        Thread.sleep(50L)
        val startNanos = System.nanoTime()
        McpControl.disable()
        relayThread!!.join(2_000L)
        val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos)
        assertFalse("Relay thread should terminate promptly after disable()", relayThread.isAlive)
        assertTrue("Expected prompt interrupt well below 30s backoff, took ${elapsedMs}ms", elapsedMs < 2_000L)
        assertNull(McpControl.activeRelayThreadForTesting())
    }

    @Test
    fun concurrentLogAndEventsPreserveEntriesWith200CapAndNoPerLogPrefsRewrite() {
        McpControl.logFlushDelayMs = 200L
        // Hydrate prefs first.
        McpControl.events(mockContext)

        val threadCount = 6
        val perThreadWithinCap = 25
        val executor = Executors.newFixedThreadPool(threadCount)
        val startLatch = CountDownLatch(1)
        val doneLatch = CountDownLatch(threadCount)
        val readSnapshots = CopyOnWriteArrayList<List<String>>()

        repeat(threadCount) { worker ->
            executor.execute {
                startLatch.await()
                repeat(perThreadWithinCap) { i ->
                    McpControl.log("w$worker-msg-$i")
                    if (i % 5 == 0) {
                        readSnapshots.add(McpControl.events(mockContext))
                    }
                }
                doneLatch.countDown()
            }
        }
        startLatch.countDown()
        assertTrue(doneLatch.await(5, TimeUnit.SECONDS))

        val totalWithinCap = threadCount * perThreadWithinCap
        val allEvents = McpControl.events(mockContext)
        assertEquals("No entries should be lost under concurrency", totalWithinCap, allEvents.size)
        for (worker in 0 until threadCount) {
            for (i in 0 until perThreadWithinCap) {
                assertTrue(
                    "Missing entry w$worker-msg-$i",
                    allEvents.any { it.endsWith(" w$worker-msg-$i") },
                )
            }
        }
        assertTrue(
            "Expected lazy coalesced SharedPreferences writes, not per-log writes (${fakePrefs.applyCount.get()} vs $totalWithinCap)",
            fakePrefs.applyCount.get() < 5,
        )

        // Now exceed the 200-entry cap and verify cap enforcement.
        repeat(150) { idx ->
            McpControl.log("overflow-$idx")
        }
        val capped = McpControl.events(mockContext)
        assertEquals(200, capped.size)
        assertTrue(capped.last().endsWith(" overflow-149"))

        // Wait for lazy flush to land on background thread.
        waitUntil(2_000L) {
            fakePrefs.getString("events", "")?.contains("overflow-149") == true
        }
        assertNotEquals(
            "SharedPreferences flush must happen off caller thread",
            Thread.currentThread().name,
            fakePrefs.lastApplyThreadName,
        )
        assertTrue(
            "Total prefs writes should remain tiny compared to 300 logs (${fakePrefs.applyCount.get()})",
            fakePrefs.applyCount.get() < 10,
        )
        executor.shutdownNow()
    }

    @Test
    fun eventEntriesAreCappedAndSingleLine() {
        // An oversized entry persisted by an older build must not
        // hydrate back at full size.
        fakePrefs.edit().putString("events", "x".repeat(5_000)).apply()
        val hydrated = McpControl.events(mockContext)
        assertEquals(1, hydrated.size)
        assertEquals(MAX_MCP_EVENT_ENTRY_CHARS, hydrated.single().length)
        assertTrue(hydrated.single().endsWith("..."))

        // Agent-controlled text (unknown method/tool names) can be
        // frame-sized and carry newlines: one log call stays one
        // capped entry, never extra forged entries.
        McpControl.log("command failed (${"m".repeat(5_000)}):\nforged entry")
        val events = McpControl.events(mockContext)
        assertEquals(2, events.size)
        assertEquals(MAX_MCP_EVENT_ENTRY_CHARS, events.last().length)
        assertTrue(events.none { it.contains('\n') || it.contains('\r') })
        assertTrue(events.last().endsWith("..."))

        // Ordinary entries pass through untouched.
        McpControl.log("agent connected")
        assertTrue(McpControl.events(mockContext).last().endsWith(" agent connected"))
    }

    @Test
    fun idleRelayStillGetsKeepalivePingOnReadTick() {
        // Regression: the ping check ran only after a frame arrived,
        // so on a quiet relay the blocking read never woke to send
        // it and the session died at the socket timeout instead.
        val captured = ByteArrayOutputStream()
        val connectCount = AtomicInteger(0)
        McpControl.initialBackoffMs = 50L
        McpControl.relayReadTickMs = 10
        McpControl.keepalivePingMs = 50L
        McpControl.deadAfterMs = 60_000L
        McpControl.socketConnector = { _, _, _ ->
            connectCount.incrementAndGet()
            object : Socket() {
                private val closedFlag = AtomicBoolean(false)

                override fun isClosed(): Boolean = closedFlag.get()

                // The fake input stream drives its own idle ticks;
                // never let the real Socket impl's timeout option
                // into the session (same as the immediate-close
                // fake below).
                override fun setSoTimeout(timeout: Int) = Unit

                override fun close() {
                    closedFlag.set(true)
                }

                override fun getInputStream(): InputStream =
                    object : InputStream() {
                        private var pos = 0
                        private var handshake: ByteArray? = null

                        private fun handshakeBytes(): ByteArray = handshake ?: handshakeResponse(captured).also { handshake = it }

                        override fun read(): Int {
                            val handshake = handshakeBytes()
                            if (pos < handshake.size) return handshake[pos++].toInt() and 0xFF
                            Thread.sleep(5L)
                            throw java.net.SocketTimeoutException("idle tick")
                        }

                        override fun read(
                            b: ByteArray,
                            off: Int,
                            len: Int,
                        ): Int {
                            // Recv semantics: hand back the handshake
                            // bytes that are there, then idle-timeout.
                            val handshake = handshakeBytes()
                            if (pos >= handshake.size) {
                                Thread.sleep(5L)
                                throw java.net.SocketTimeoutException("idle tick")
                            }
                            val count = minOf(len, handshake.size - pos)
                            System.arraycopy(handshake, pos, b, off, count)
                            pos += count
                            return count
                        }
                    }

                override fun getOutputStream(): OutputStream =
                    object : OutputStream() {
                        override fun write(b: Int) {
                            synchronized(captured) { captured.write(b) }
                        }

                        override fun write(
                            b: ByteArray,
                            off: Int,
                            len: Int,
                        ) {
                            synchronized(captured) { captured.write(b, off, len) }
                        }
                    }
            }
        }

        McpControl.enable(mockContext)
        // Wait for a clean decode, not just a ping: a snapshot
        // taken mid-frame/reconnect can decode garbage first
        // (CI #2407 flake, 1/5221 on slice 693; recurred on
        // CI #2409, 1/5223). Assert on the exact snapshot that
        // satisfied the wait -- re-decoding the still-growing
        // stream afterwards races whatever the relay thread
        // appends next (another ping, a reconnect handshake).
        var frames: List<String> = emptyList()
        var lastDecoded: List<String> = emptyList()
        // 30s, not 10s: CI #2411 expired the 10s wait with no
        // clean decode at all (1/5227) on a loaded runner. The
        // healthy path finishes in ~100ms, so the longer bound
        // only ever extends a starved run, never a passing one.
        waitUntil(30_000L) {
            val decoded = decodedTextFrames(captured)
            lastDecoded = decoded
            val clean =
                decoded.firstOrNull()?.contains("app_ready") == true &&
                    decoded.any { it.contains("\"ping\"") }
            if (clean) frames = decoded
            clean
        }
        McpControl.disable()
        // Diagnostics, not a bare []: connects > 1 means the
        // session died and reconnected, capturedBytes stuck at
        // the handshake request means it never got past the
        // upgrade, and lastDecoded shows what actually arrived.
        val capturedBytes = synchronized(captured) { captured.size() }
        // The relay loop logs why each session died; without the
        // event tail a reconnect loop is indistinguishable from
        // starvation (CI #2411-#2413).
        val diag =
            "connects=${connectCount.get()} capturedBytes=$capturedBytes lastDecoded=$lastDecoded " +
                "events=${McpControl.events(mockContext).takeLast(3)}"
        assertTrue("Expected app_ready first, got $frames ($diag)", frames.firstOrNull()?.contains("app_ready") == true)
        assertTrue(
            "Expected a keepalive ping on an idle relay, got $frames ($diag)",
            frames.any { it.contains("\"ping\"") },
        )
    }

    @Test
    fun relayThatClosesImmediatelyBacksOffInsteadOfRedialingAtInitialInterval() {
        // Regression: a clean close (EOF right after the handshake,
        // no exception) reset the backoff to the initial interval
        // every time, so a relay that accepts then drops the app
        // was redialed at that interval forever. Backoff must keep
        // doubling until a session actually stays up.
        val captured = ByteArrayOutputStream()
        val connectCount = AtomicInteger(0)
        McpControl.initialBackoffMs = 40L
        McpControl.stableSessionMs = 60_000L
        McpControl.socketConnector = { _, _, _ ->
            connectCount.incrementAndGet()
            object : Socket() {
                private val closedFlag = AtomicBoolean(false)

                override fun isClosed(): Boolean = closedFlag.get()

                override fun close() {
                    closedFlag.set(true)
                }

                override fun setSoTimeout(timeout: Int) = Unit

                override fun getInputStream(): InputStream =
                    object : InputStream() {
                        private var pos = 0
                        private var handshake: ByteArray? = null

                        private fun handshakeBytes(): ByteArray = handshake ?: handshakeResponse(captured).also { handshake = it }

                        override fun read(): Int {
                            val handshake = handshakeBytes()
                            return if (pos < handshake.size) handshake[pos++].toInt() and 0xFF else -1
                        }

                        override fun read(
                            b: ByteArray,
                            off: Int,
                            len: Int,
                        ): Int {
                            val handshake = handshakeBytes()
                            if (pos >= handshake.size) return -1
                            val count = minOf(len, handshake.size - pos)
                            System.arraycopy(handshake, pos, b, off, count)
                            pos += count
                            return count
                        }
                    }

                override fun getOutputStream(): OutputStream =
                    object : OutputStream() {
                        override fun write(b: Int) {
                            synchronized(captured) { captured.write(b) }
                        }

                        override fun write(
                            b: ByteArray,
                            off: Int,
                            len: Int,
                        ) {
                            synchronized(captured) { captured.write(b, off, len) }
                        }
                    }
            }
        }

        McpControl.enable(mockContext)
        waitUntil(3_000L) { connectCount.get() >= 1 }
        assertTrue("Expected a first relay connect", connectCount.get() >= 1)
        // Sleeps double 40/80/160/320/640: ~5 connects in this
        // window. The old reset-on-clean-close redialed every 40ms,
        // which would be well over a dozen.
        Thread.sleep(650L)
        McpControl.disable()
        assertTrue(
            "Immediate-close relay must back off, saw ${connectCount.get()} connects in 650ms",
            connectCount.get() <= 8,
        )
    }

    @Test
    fun commandFromRevokedSessionDoesNotNavigate() {
        // Regression: a navigation command already posted to the
        // main thread ran even after MCP controls were toggled
        // off, so revoking the connection block did not revoke
        // the queued command. The generation check inside the
        // posted runnable must refuse it -- after disable, and
        // after a re-enable mints a fresh room/token.
        val navigations = AtomicInteger(0)
        McpControl.registerHost(
            object : McpControl.Host {
                override fun screenName(): String = "CHAT_LIST"

                override fun navigate(action: String): Boolean {
                    navigations.incrementAndGet()
                    return true
                }
            },
        )
        McpControl.initialBackoffMs = 50L
        McpControl.socketConnector = { _, _, _ -> BlockingFakeSocket(onOpen = {}, onClose = {}) }

        McpControl.enable(mockContext)
        val sessionGen = McpControl.currentGenerationForTesting()
        assertEquals(true, McpControl.navigateIfCurrent(sessionGen, "open_chats"))
        assertEquals(1, navigations.get())

        McpControl.disable()
        assertNull(
            "Revoked session must not navigate",
            McpControl.navigateIfCurrent(sessionGen, "open_settings"),
        )
        assertEquals(1, navigations.get())

        McpControl.enable(mockContext)
        assertNull(
            "Stale session must not navigate under a fresh room",
            McpControl.navigateIfCurrent(sessionGen, "open_calls"),
        )
        assertEquals(1, navigations.get())
        McpControl.disable()
    }

    // A real relay answers the upgrade with Sec-WebSocket-Accept
    // derived from the key in the captured request; the client
    // now validates it, so the fakes must do the same. The LAST
    // key in the capture, not the first: captured accumulates
    // every reconnect's request, each with a fresh key, so
    // answering for the first key makes every reconnect fail
    // validation forever (CI #2412: 10 connects, 10 requests,
    // no frames ever sent).
    private fun handshakeResponse(captured: ByteArrayOutputStream): ByteArray {
        val request = synchronized(captured) { String(captured.toByteArray(), Charsets.UTF_8) }
        val key =
            request.lineSequence()
                .lastOrNull { it.startsWith("Sec-WebSocket-Key:") }
                ?.substringAfter(':')?.trim().orEmpty()
        return (
            "HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\n" +
                "Connection: Upgrade\r\nSec-WebSocket-Accept: ${mcpWebSocketAccept(key)}\r\n\r\n"
        ).toByteArray(Charsets.UTF_8)
    }

    // Byte search for the HTTP head terminator, not
    // String(wire).indexOf: decoding the masked binary frames
    // as UTF-8 replaces invalid sequences and shifts char
    // indices away from byte offsets, so a char index is not a
    // safe frame offset.
    private fun httpHeadEnd(
        wire: ByteArray,
        from: Int,
    ): Int {
        val terminator = byteArrayOf('\r'.code.toByte(), '\n'.code.toByte(), '\r'.code.toByte(), '\n'.code.toByte())
        for (i in from..wire.size - terminator.size) {
            if (terminator.indices.all { wire[i + it] == terminator[it] }) return i
        }
        return -1
    }

    private fun decodedTextFrames(captured: ByteArrayOutputStream): List<String> {
        val wire = synchronized(captured) { captured.toByteArray() }
        val frames = mutableListOf<String>()
        // The captured stream starts with the plain-HTTP upgrade
        // request; decoding it as WebSocket frames produced a
        // garbage first frame (and only resynced by luck), which
        // failed CI #2404. Skip request heads wherever they
        // appear: a reconnect writes another one mid-stream,
        // between the previous session's frames and its own.
        var pos = 0
        while (pos + 2 <= wire.size) {
            if (pos + 4 <= wire.size && String(wire, pos, 4, Charsets.UTF_8) == "GET ") {
                val headEnd = httpHeadEnd(wire, pos)
                if (headEnd < 0) return frames
                pos = headEnd + 4
                continue
            }
            val lenCode = wire[pos + 1].toInt() and 0x7F
            val (len, maskOffset) =
                when {
                    lenCode < 126 -> lenCode to pos + 2
                    lenCode == 126 && pos + 4 <= wire.size ->
                        (((wire[pos + 2].toInt() and 0xFF) shl 8) or (wire[pos + 3].toInt() and 0xFF)) to pos + 4
                    else -> return frames
                }
            val payloadOffset = maskOffset + 4
            if (payloadOffset + len > wire.size) return frames
            val payload = ByteArray(len)
            for (i in 0 until len) {
                payload[i] = (wire[payloadOffset + i].toInt() xor wire[maskOffset + (i and 3)].toInt()).toByte()
            }
            frames.add(String(payload, Charsets.UTF_8))
            pos = payloadOffset + len
        }
        return frames
    }

    @Test
    fun sendFrameProducesValidRfc6455MaskedFramesReusingSharedSecureRandom() {
        val nextBytesCalls = AtomicInteger(0)
        val fixedMask = byteArrayOf(0x12, 0x34, 0x56, 0x78)
        McpControl.secureRandom =
            object : SecureRandom() {
                override fun nextBytes(bytes: ByteArray) {
                    nextBytesCalls.incrementAndGet()
                    for (i in bytes.indices) {
                        bytes[i] = fixedMask[i % fixedMask.size]
                    }
                }
            }

        val payloads =
            listOf(
                ByteArray(0),
                "hello-teleflip".toByteArray(Charsets.UTF_8),
                ByteArray(200) { (it and 0xFF).toByte() },
                ByteArray(70_000) { ((it * 7) and 0xFF).toByte() },
            )

        for (payload in payloads) {
            val out = ByteArrayOutputStream()
            McpControl.sendFrame(out, 1, payload)
            val wire = out.toByteArray()

            assertEquals((0x80 or 1).toByte(), wire[0])
            val second = wire[1].toInt() and 0xFF
            assertTrue("Client frames must set MASK bit", (second and 0x80) != 0)
            val lenCode = second and 0x7F
            val (decodedLen, maskOffset) =
                when {
                    payload.size < 126 -> {
                        assertEquals(payload.size, lenCode)
                        payload.size to 2
                    }
                    payload.size <= 0xFFFF -> {
                        assertEquals(126, lenCode)
                        val len16 = ((wire[2].toInt() and 0xFF) shl 8) or (wire[3].toInt() and 0xFF)
                        len16 to 4
                    }
                    else -> {
                        assertEquals(127, lenCode)
                        var len64 = 0L
                        for (i in 0 until 8) {
                            len64 = (len64 shl 8) or (wire[2 + i].toLong() and 0xFFL)
                        }
                        len64.toInt() to 10
                    }
                }
            assertEquals(payload.size, decodedLen)
            val wireMask = wire.copyOfRange(maskOffset, maskOffset + 4)
            assertArrayEquals(fixedMask, wireMask)

            val payloadOffset = maskOffset + 4
            assertEquals(payloadOffset + payload.size, wire.size)
            val unmasked = ByteArray(payload.size)
            for (i in payload.indices) {
                unmasked[i] = (wire[payloadOffset + i].toInt() xor wireMask[i and 3].toInt()).toByte()
            }
            assertArrayEquals(payload, unmasked)
        }

        assertEquals("Shared SecureRandom instance should be reused for all frames", payloads.size, nextBytesCalls.get())
    }

    private fun activeRelayThreadCount(): Int = Thread.getAllStackTraces().keys.count { it.name == "mcp-control-relay" && it.isAlive }

    private fun waitUntil(
        timeoutMs: Long,
        condition: () -> Boolean,
    ) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition() && System.currentTimeMillis() < deadline) {
            Thread.sleep(15L)
        }
    }

    private class BlockingFakeSocket(
        onOpen: () -> Unit,
        private val onClose: () -> Unit,
    ) : Socket() {
        private val closed = AtomicBoolean(false)
        private val closeLatch = CountDownLatch(1)

        init {
            onOpen()
        }

        override fun isClosed(): Boolean = closed.get()

        override fun close() {
            if (closed.compareAndSet(false, true)) {
                closeLatch.countDown()
                onClose()
            }
        }

        override fun getInputStream(): InputStream =
            object : InputStream() {
                override fun read(): Int {
                    try {
                        closeLatch.await()
                    } catch (ignored: InterruptedException) {
                        Thread.currentThread().interrupt()
                    }
                    throw IOException("socket closed")
                }
            }

        override fun getOutputStream(): OutputStream =
            object : OutputStream() {
                override fun write(b: Int) {
                    if (closed.get()) throw IOException("socket closed")
                }
            }
    }

    private class InMemorySharedPreferences : SharedPreferences {
        private val values = LinkedHashMap<String, String>()
        val applyCount = AtomicInteger(0)

        @Volatile
        var lastApplyThreadName: String? = null

        @Synchronized
        override fun getAll(): MutableMap<String, *> = HashMap(values)

        @Synchronized
        override fun getString(
            key: String?,
            defValue: String?,
        ): String? = values[key] ?: defValue

        override fun getStringSet(
            key: String?,
            defValues: MutableSet<String>?,
        ): MutableSet<String>? = defValues

        override fun getInt(
            key: String?,
            defValue: Int,
        ): Int = defValue

        override fun getLong(
            key: String?,
            defValue: Long,
        ): Long = defValue

        override fun getFloat(
            key: String?,
            defValue: Float,
        ): Float = defValue

        override fun getBoolean(
            key: String?,
            defValue: Boolean,
        ): Boolean = defValue

        @Synchronized
        override fun contains(key: String?): Boolean = values.containsKey(key)

        override fun edit(): SharedPreferences.Editor =
            object : SharedPreferences.Editor {
                private val pending = LinkedHashMap<String, String?>()

                override fun putString(
                    key: String?,
                    value: String?,
                ): SharedPreferences.Editor {
                    if (key != null) pending[key] = value
                    return this
                }

                override fun putStringSet(
                    key: String?,
                    values: MutableSet<String>?,
                ): SharedPreferences.Editor = this

                override fun putInt(
                    key: String?,
                    value: Int,
                ): SharedPreferences.Editor = this

                override fun putLong(
                    key: String?,
                    value: Long,
                ): SharedPreferences.Editor = this

                override fun putFloat(
                    key: String?,
                    value: Float,
                ): SharedPreferences.Editor = this

                override fun putBoolean(
                    key: String?,
                    value: Boolean,
                ): SharedPreferences.Editor = this

                override fun remove(key: String?): SharedPreferences.Editor {
                    if (key != null) pending[key] = null
                    return this
                }

                override fun clear(): SharedPreferences.Editor {
                    pending.clear()
                    return this
                }

                override fun commit(): Boolean {
                    apply()
                    return true
                }

                override fun apply() {
                    applyCount.incrementAndGet()
                    lastApplyThreadName = Thread.currentThread().name
                    synchronized(this@InMemorySharedPreferences) {
                        for ((k, v) in pending) {
                            if (v == null) values.remove(k) else values[k] = v
                        }
                    }
                }
            }

        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
    }
}
