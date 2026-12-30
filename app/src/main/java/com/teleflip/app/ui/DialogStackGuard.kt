// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import java.util.Collections
import java.util.WeakHashMap

/*
 * Stack guard for Settings dialogs (slice 1014).
 *
 * Pure Kotlin: no Android imports, so this file is plain-JUnit
 * testable off-Gradle. Slice 1013 gated the update dialog after
 * Joe's photo showed it stacked down the Schok screen; his follow-up
 * ("check in settings") found the same shape across Settings: an
 * async load with no loading modal (Connected Websites, Two-Step,
 * privacy pickers, account TTL, star subscriptions) lets repeat
 * D-pad OK taps queue a dialog per tap, and async "return to list"
 * callbacks stack their dialog over whatever the user opened while
 * waiting. BaseDialog registers every showing dialog here; async
 * show paths ask [canShowFromAsyncCallback] first and drop their
 * show when a dialog is already up. Synchronous nested dialogs
 * (symbols over a form, confirm over a menu) never ask, so they
 * still stack legitimately.
 */
class DialogStackGuard {
    private val showing: MutableSet<Any> =
        Collections.newSetFromMap(WeakHashMap<Any, Boolean>())

    /** Records a dialog as showing; safe to repeat for one dialog. */
    fun register(dialog: Any) {
        showing.add(dialog)
    }

    /** Drops a dialog on dismiss; safe to repeat. */
    fun unregister(dialog: Any) {
        showing.remove(dialog)
    }

    /** True while at least one dialog is showing. */
    fun isAnyShowing(): Boolean = showing.isNotEmpty()

    /**
     * True while at least one registered dialog is still showing,
     * dropping entries [isStillShowing] reports gone. Slice 1015:
     * dialogs leave by more paths than dismiss() — cancel() (back
     * press, outside touch) and activity teardown never ran the
     * dismiss unregister, so one cancelled dialog wedged the guard
     * shut and every later async show dropped (CI #3226, 70 unit
     * tests). Pruning on read makes the registry self-healing
     * whichever exit path a dialog took.
     */
    fun isAnyShowing(isStillShowing: (Any) -> Boolean): Boolean {
        showing.removeAll { !isStillShowing(it) }
        return showing.isNotEmpty()
    }

    /**
     * True only when no dialog is up: an async callback may show
     * its dialog then, and must do nothing otherwise (the user is
     * already looking at a dialog; stacking is the bug).
     */
    fun canShowFromAsyncCallback(): Boolean = showing.isEmpty()
}
