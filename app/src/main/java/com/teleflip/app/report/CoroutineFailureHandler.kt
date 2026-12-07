// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.report

import android.util.Log
import kotlinx.coroutines.CoroutineExceptionHandler

/**
 * Crash-report port (P-05, spec §5.6): the [CoroutineExceptionHandler]
 * Linkpoint installs on its scopes, mirrored for TeleFlip — a coroutine
 * failure is logged and captured as an ERROR report
 * ("Coroutine failure: <SimpleName>", spec §3) instead of falling
 * through to the default uncaught handler as a crash. It captures
 * with context; it does not change crash semantics for a root
 * coroutine failure.
 *
 * Attach to every app-owned scope: `TelegramManager`'s scope first,
 * then `FallbackMediaResolver`, `AdbReporter`'s worker scope, and the
 * dialog scopes. `lifecycleScope` is framework-owned and cannot take
 * a handler — its failures already reach the JVM default handler
 * (P-01) as CRASH reports. `async` children keep their own
 * semantics: their failures surface on `await`, not here.
 *
 * Never throws: the capture path is guarded, so a failure in the
 * handler itself cannot become a second crash. The after-capture
 * flush is a no-op after [AdbReporter.resetForTest], so a capture in
 * a test never fires a real network send (spec §2.2).
 */
object CoroutineFailureHandler {
    /**
     * Builds the handler for one scope. [component] names the scope's
     * owner in the captured report.
     */
    fun handler(component: String): CoroutineExceptionHandler =
        CoroutineExceptionHandler { _, throwable ->
            try {
                val name = throwable::class.simpleName ?: "Throwable"
                AdbReporter.reportError(component, "Coroutine failure: $name", throwable)
            } catch (_: Exception) {
                Log.e(AdbReporter.TAG, "Failed to capture coroutine failure")
            }
        }
}
