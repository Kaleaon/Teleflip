package com.teleflip.app.mcp.control

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

class McpPendingCommandTest {
    @Test
    fun completedCommandReportsItsOutcome() {
        val pending = McpPendingCommand()
        assertTrue(pending.run { true })
        assertEquals(true, pending.awaitResult(1_000L))
    }

    @Test
    fun declinedCommandReportsFalseNotTimeout() {
        val pending = McpPendingCommand()
        assertTrue(pending.run { false })
        assertEquals(false, pending.awaitResult(1_000L))
    }

    @Test
    fun timedOutCommandIsCancelledAndNeverRunsLate() {
        val pending = McpPendingCommand()
        // Main thread never got to it within the timeout.
        assertNull(pending.awaitResult(50L))
        // When the UI finally frees up, the stale command must
        // not execute after being reported as not done.
        val ran = AtomicBoolean(false)
        assertFalse(
            pending.run {
                ran.set(true)
                true
            },
        )
        assertFalse(ran.get())
    }

    @Test
    fun runningCommandIsWaitedOutPastTheTimeout() {
        val pending = McpPendingCommand()
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val runner =
            Thread {
                pending.run {
                    started.countDown()
                    release.await(5, TimeUnit.SECONDS)
                    true
                }
            }
        runner.start()
        assertTrue(started.await(5, TimeUnit.SECONDS))
        val outcome = AtomicReference<Boolean?>()
        val waiter = Thread { outcome.set(pending.awaitResult(50L)) }
        waiter.start()
        // Timeout passes while the block is running: the waiter
        // must still be waiting for the real outcome, not have
        // reported a timeout for work in flight.
        Thread.sleep(200L)
        assertTrue(waiter.isAlive)
        release.countDown()
        waiter.join(5_000L)
        runner.join(5_000L)
        assertEquals(true, outcome.get())
    }

    @Test
    fun exceptionInBlockIsCapturedNotThrownOnMainThread() {
        // Regression: run() rethrew into the Handler.post lambda
        // on the UI thread, where an uncaught exception crashes
        // the whole app over one agent navigation command. The
        // failure must come back as data for the relay reply.
        val pending = McpPendingCommand()
        assertTrue(pending.run { error("navigate blew up") })
        assertEquals(false, pending.awaitResult(1_000L))
        assertEquals("navigate blew up", pending.failure)
    }
}
