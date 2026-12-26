package com.teleflip.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class IdleTimeoutExecutorsTest {
    @Test
    fun newSingleThreadExecutorConfiguresCoreThreadTimeoutAndDaemonName() {
        val executor = IdleTimeoutExecutors.newSingleThreadExecutor("test-worker")
        try {
            assertTrue(executor.allowsCoreThreadTimeOut())
            assertEquals(1, executor.corePoolSize)
            assertEquals(1, executor.maximumPoolSize)
            assertEquals(IdleTimeoutExecutors.DEFAULT_KEEP_ALIVE_SECONDS, executor.getKeepAliveTime(TimeUnit.SECONDS))

            val observedThread = AtomicReference<Thread>()
            executor.submit { observedThread.set(Thread.currentThread()) }.get(2, TimeUnit.SECONDS)

            val thread = observedThread.get()
            assertEquals("test-worker", thread.name)
            assertTrue(thread.isDaemon)
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun newSingleThreadScheduledExecutorConfiguresCoreThreadTimeoutAndDaemonName() {
        val executor = IdleTimeoutExecutors.newSingleThreadScheduledExecutor("test-scheduled-worker")
        try {
            assertTrue(executor.allowsCoreThreadTimeOut())
            assertEquals(1, executor.corePoolSize)
            assertEquals(IdleTimeoutExecutors.DEFAULT_KEEP_ALIVE_SECONDS, executor.getKeepAliveTime(TimeUnit.SECONDS))

            val observedThread = AtomicReference<Thread>()
            executor.schedule({ observedThread.set(Thread.currentThread()) }, 0L, TimeUnit.MILLISECONDS)
                .get(2, TimeUnit.SECONDS)

            val thread = observedThread.get()
            assertEquals("test-scheduled-worker", thread.name)
            assertTrue(thread.isDaemon)
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun rejectsNonPositiveKeepAliveTime() {
        for (invalid in listOf(0L, -1L)) {
            try {
                IdleTimeoutExecutors.newSingleThreadExecutor("invalid", invalid)
                fail("Expected IllegalArgumentException for keepAliveSeconds=$invalid")
            } catch (expected: IllegalArgumentException) {
                // Expected.
            }
            try {
                IdleTimeoutExecutors.newSingleThreadScheduledExecutor("invalid", invalid)
                fail("Expected IllegalArgumentException for keepAliveSeconds=$invalid")
            } catch (expected: IllegalArgumentException) {
                // Expected.
            }
        }
    }

    @Test
    fun newSingleThreadExecutorPreservesSerialFifoOrder() {
        val executor = IdleTimeoutExecutors.newSingleThreadExecutor("fifo-worker")
        try {
            val gate = CountDownLatch(1)
            val done = CountDownLatch(20)
            val order = Collections.synchronizedList(mutableListOf<Int>())
            val inFlight = AtomicInteger(0)
            val maxConcurrent = AtomicInteger(0)

            executor.execute {
                assertTrue(gate.await(2, TimeUnit.SECONDS))
            }
            for (i in 0 until 20) {
                executor.execute {
                    val active = inFlight.incrementAndGet()
                    maxConcurrent.accumulateAndGet(active, Math::max)
                    order.add(i)
                    inFlight.decrementAndGet()
                    done.countDown()
                }
            }
            gate.countDown()

            assertTrue("All FIFO tasks should complete", done.await(5, TimeUnit.SECONDS))
            assertEquals((0 until 20).toList(), order)
            assertEquals(1, maxConcurrent.get())
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun newSingleThreadScheduledExecutorPreservesSerialFifoOrder() {
        val executor = IdleTimeoutExecutors.newSingleThreadScheduledExecutor("fifo-scheduled-worker")
        try {
            val gate = CountDownLatch(1)
            val done = CountDownLatch(20)
            val order = Collections.synchronizedList(mutableListOf<Int>())
            val inFlight = AtomicInteger(0)
            val maxConcurrent = AtomicInteger(0)

            executor.execute {
                assertTrue(gate.await(2, TimeUnit.SECONDS))
            }
            for (i in 0 until 20) {
                executor.schedule(
                    {
                        val active = inFlight.incrementAndGet()
                        maxConcurrent.accumulateAndGet(active, Math::max)
                        order.add(i)
                        inFlight.decrementAndGet()
                        done.countDown()
                    },
                    0L,
                    TimeUnit.MILLISECONDS,
                )
            }
            gate.countDown()

            assertTrue("All scheduled FIFO tasks should complete", done.await(5, TimeUnit.SECONDS))
            assertEquals((0 until 20).toList(), order)
            assertEquals(1, maxConcurrent.get())
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun newSingleThreadExecutorReclaimsIdleThreadAndRespawnsOnNewWork() {
        val executor = IdleTimeoutExecutors.newSingleThreadExecutor("idle-worker", 50L, TimeUnit.MILLISECONDS)
        try {
            val firstThread = AtomicReference<Thread>()
            executor.submit { firstThread.set(Thread.currentThread()) }.get(2, TimeUnit.SECONDS)

            waitUntil(2_000L) { !firstThread.get().isAlive && executor.poolSize == 0 }
            assertFalse("Idle core worker thread must exit after keep-alive timeout", firstThread.get().isAlive)
            assertEquals(0, executor.poolSize)

            val secondThread = AtomicReference<Thread>()
            executor.submit { secondThread.set(Thread.currentThread()) }.get(2, TimeUnit.SECONDS)

            assertNotSame("New work after expiry should spawn a fresh worker thread", firstThread.get(), secondThread.get())
            assertEquals("idle-worker", secondThread.get().name)
            assertTrue(secondThread.get().isDaemon)
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun newSingleThreadScheduledExecutorReclaimsIdleThreadAndRespawnsOnNewWork() {
        val executor = IdleTimeoutExecutors.newSingleThreadScheduledExecutor("idle-scheduled-worker", 50L, TimeUnit.MILLISECONDS)
        try {
            val firstThread = AtomicReference<Thread>()
            // Delay exceeds keep-alive to confirm pending scheduled work still executes before idle reclamation.
            executor.schedule({ firstThread.set(Thread.currentThread()) }, 100L, TimeUnit.MILLISECONDS)
                .get(2, TimeUnit.SECONDS)

            waitUntil(2_000L) { !firstThread.get().isAlive && executor.poolSize == 0 }
            assertFalse("Idle scheduled worker thread must exit after keep-alive timeout", firstThread.get().isAlive)
            assertEquals(0, executor.poolSize)

            val secondThread = AtomicReference<Thread>()
            executor.schedule({ secondThread.set(Thread.currentThread()) }, 0L, TimeUnit.MILLISECONDS)
                .get(2, TimeUnit.SECONDS)

            assertNotSame("New scheduled work after expiry should spawn a fresh worker thread", firstThread.get(), secondThread.get())
            assertEquals("idle-scheduled-worker", secondThread.get().name)
            assertTrue(secondThread.get().isDaemon)
        } finally {
            executor.shutdownNow()
        }
    }

    private fun waitUntil(
        timeoutMs: Long,
        condition: () -> Boolean,
    ) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition() && System.currentTimeMillis() < deadline) {
            Thread.sleep(10L)
        }
    }
}
