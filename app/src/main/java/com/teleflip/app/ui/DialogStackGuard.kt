// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import java.lang.ref.WeakReference
import java.util.Collections
import java.util.WeakHashMap

/*
 * Stack guard for async-shown dialogs (slices 1014-1016).
 *
 * Pure Kotlin: no Android imports, so this file is plain-JUnit
 * testable off-Gradle. Slice 1013 gated the update dialog after
 * Joe's photo showed it stacked down the Schok screen; his follow-up
 * ("check in settings") found the same shape across Settings: an
 * async load with no loading modal lets repeat D-pad OK taps queue
 * a dialog per tap.
 *
 * Slice 1014 admitted an async show only while NO dialog was
 * showing. CI #3226/#3227 proved that too broad (70 unit tests):
 * legitimate flows show their result dialog over a parent that is
 * still up (toggle menus that stay open, confirm prompts awaiting
 * an async result, refresh re-shows of the same menu), and every
 * one of those shows was silently dropped.
 *
 * Slice 1016 keys the guard instead: each guarded show carries a
 * stable key for its dialog's identity. A second show under the
 * same key replaces (or, for text inputs, is dropped in favour of)
 * the one already up, so repeat taps can never pile copies of the
 * same dialog; a different key stacks legitimately over its parent.
 * BaseDialog registers every showing dialog here; keyed shows ask
 * [dialogForKey] first.
 */
class DialogStackGuard {
    private val showing: MutableSet<Any> =
        Collections.newSetFromMap(WeakHashMap<Any, Boolean>())
    private val byKey: MutableMap<String, WeakReference<Any>> = HashMap()

    /** Records a dialog as showing; safe to repeat for one dialog. */
    fun register(dialog: Any) {
        showing.add(dialog)
    }

    /** Records [dialog] as the showing instance for [key]. */
    fun register(
        key: String,
        dialog: Any,
    ) {
        showing.add(dialog)
        byKey[key] = WeakReference(dialog)
    }

    /** Drops a dialog on dismiss; safe to repeat. */
    fun unregister(dialog: Any) {
        showing.remove(dialog)
        byKey.entries.removeAll { entry ->
            val referent = entry.value.get()
            referent == null || referent === dialog
        }
    }

    /** True while at least one dialog is showing. */
    fun isAnyShowing(): Boolean = showing.isNotEmpty()

    /**
     * True while at least one registered dialog is still showing,
     * dropping entries [isStillShowing] reports gone. Dialogs leave
     * by more paths than dismiss() — cancel() (back press, outside
     * touch) and activity teardown — so pruning on read makes the
     * registry self-healing whichever exit path a dialog took.
     */
    fun isAnyShowing(isStillShowing: (Any) -> Boolean): Boolean {
        prune(isStillShowing)
        return showing.isNotEmpty()
    }

    /**
     * The live dialog registered under [key], or null when none is
     * up. Stale entries (cancelled, torn down with their activity)
     * are pruned on read via [isStillShowing].
     */
    fun dialogForKey(
        key: String,
        isStillShowing: (Any) -> Boolean,
    ): Any? {
        prune(isStillShowing)
        val referent = byKey[key]?.get()
        if (referent == null) {
            byKey.remove(key)
        }
        return referent
    }

    internal fun keyedEntryCount(): Int = byKey.size

    private fun prune(isStillShowing: (Any) -> Boolean) {
        showing.removeAll { !isStillShowing(it) }
        byKey.entries.removeAll { entry ->
            val referent = entry.value.get()
            referent == null || !isStillShowing(referent)
        }
    }
}
