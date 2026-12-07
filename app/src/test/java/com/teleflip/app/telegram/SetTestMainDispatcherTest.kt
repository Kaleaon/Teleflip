package com.teleflip.app.telegram

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Regression tests for [setTestMainDispatcher] (CI run 716: a leftover
 * coroutine from an earlier test class reading Dispatchers.Main made the
 * plain setMain call in TelegramManagerSpeechTest.setUp throw
 * IllegalStateException).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SetTestMainDispatcherTest {
    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun installsDispatcherAsMain() {
        val dispatcher = UnconfinedTestDispatcher()
        setTestMainDispatcher(dispatcher)
        assertMainHopRunsOn(dispatcher)
    }

    @Test
    fun installsUnderConcurrentMainReads() {
        // A reader thread hammering Dispatchers.Main reproduces the CI-716
        // race window (a read in flight while setMain swaps the
        // dispatcher); the helper must install anyway instead of throwing
        // IllegalStateException. A collision on any given attempt is
        // timing-dependent, so this test asserts the install succeeds
        // under contention, not that a collision occurred.
        val stop = AtomicBoolean(false)
        val reader =
            Thread {
                while (!stop.get()) {
                    Dispatchers.Main
                }
            }
        reader.start()
        try {
            val dispatcher = UnconfinedTestDispatcher()
            setTestMainDispatcher(dispatcher, attempts = 50, retryDelayMs = 2L)
            assertMainHopRunsOn(dispatcher)
        } finally {
            stop.set(true)
            reader.join()
        }
    }

    /**
     * Dispatchers.Main returns coroutines-test's wrapping TestMainDispatcher,
     * not the installed instance itself, so identity cannot prove the
     * install — a Main hop served by the installed test dispatcher can.
     */
    private fun assertMainHopRunsOn(dispatcher: TestDispatcher) {
        var ran = false
        TestScope(dispatcher).launch(Dispatchers.Main) { ran = true }
        dispatcher.scheduler.advanceUntilIdle()
        assertTrue(ran)
    }
}
