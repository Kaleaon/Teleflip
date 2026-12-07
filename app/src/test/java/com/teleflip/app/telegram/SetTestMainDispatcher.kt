package com.teleflip.app.telegram

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.setMain

/**
 * Installs [dispatcher] as Dispatchers.Main, retrying the install when a
 * leftover coroutine from an earlier test class is concurrently reading
 * Dispatchers.Main.
 *
 * `Dispatchers.setMain` throws IllegalStateException when another thread is
 * inside Dispatchers.Main's getValue() at the same moment (coroutines-test
 * guards the swap with NonConcurrentlyModifiable). A TelegramManager created
 * by an earlier test class keeps its app scope alive after the test ends,
 * and its delay/timeout coroutines can hop to Main at any moment —
 * including during the next class's setUp (CI run 716:
 * TelegramManagerSpeechTest setUp failed exactly this way). The window is
 * a single concurrent read, so a short retry closes it; the failure is
 * rethrown if every attempt loses the race, so a genuinely stuck Main
 * still fails loudly instead of silently passing.
 *
 * Test-side only: production never calls setMain, and the Main hop itself
 * is correct — do not "fix" the hop.
 */
@OptIn(ExperimentalCoroutinesApi::class)
fun setTestMainDispatcher(
    dispatcher: TestDispatcher,
    attempts: Int = 10,
    retryDelayMs: Long = 5L,
) {
    var lastFailure: IllegalStateException? = null
    repeat(attempts) {
        try {
            Dispatchers.setMain(dispatcher)
            return
        } catch (e: IllegalStateException) {
            lastFailure = e
            Thread.sleep(retryDelayMs)
        }
    }
    throw lastFailure ?: IllegalStateException("Dispatchers.setMain failed after $attempts attempts")
}
