package com.teleflip.app.mcp.control

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * One agent navigation command posted to the main thread, with
 * an honest timeout. The relay thread waits only so long for
 * the UI; if the main thread is busy past the timeout the
 * command must be cancelled, not merely reported as not done.
 * Without the cancel, the posted runnable still ran whenever
 * the UI freed up, so the agent was told "done: false" and
 * then the screen moved anyway, possibly long after the agent
 * (or Joe) had moved on to something else.
 *
 * Exactly one side wins the claim: either [run] starts the
 * block before the timeout (and [awaitResult] then reports its
 * real outcome, however long the block itself takes), or
 * [awaitResult] cancels first and [run] becomes a no-op.
 */
internal class McpPendingCommand {
    private val state = AtomicInteger(PENDING)
    private val finished = CountDownLatch(1)

    @Volatile
    private var result: Boolean = false

    /**
     * Why the block failed, when it threw instead of returning.
     * Read only after [awaitResult] returns non-null.
     */
    @Volatile
    var failure: String? = null
        private set

    /**
     * Main-thread side. Returns false when already cancelled.
     * A throwing block is captured into [failure], never
     * rethrown: this runs inside a Handler.post on the UI
     * thread, where an uncaught exception crashes the whole
     * app over one agent navigation command.
     */
    fun run(block: () -> Boolean): Boolean {
        if (!state.compareAndSet(PENDING, RUNNING)) return false
        try {
            result = block()
        } catch (e: Exception) {
            failure = e.message ?: e.javaClass.simpleName
            result = false
        } finally {
            state.set(FINISHED)
            finished.countDown()
        }
        return true
    }

    /**
     * Relay-thread side. Returns the block's outcome, or null
     * when the timeout won and the command was cancelled before
     * it started (it will never run). A command already running
     * is waited out: reporting a timeout for work in flight
     * would be the same lie this class exists to prevent.
     */
    fun awaitResult(timeoutMs: Long): Boolean? {
        val completed =
            try {
                finished.await(timeoutMs, TimeUnit.MILLISECONDS)
            } catch (ignored: InterruptedException) {
                Thread.currentThread().interrupt()
                false
            }
        if (completed) return result
        if (state.compareAndSet(PENDING, CANCELLED)) return null
        // Already running (or just finished): wait for the real
        // outcome instead of reporting a false timeout.
        var interrupted = false
        while (true) {
            try {
                finished.await()
                break
            } catch (ignored: InterruptedException) {
                interrupted = true
            }
        }
        if (interrupted) Thread.currentThread().interrupt()
        return result
    }

    private companion object {
        const val PENDING = 0
        const val RUNNING = 1
        const val FINISHED = 2
        const val CANCELLED = 3
    }
}
