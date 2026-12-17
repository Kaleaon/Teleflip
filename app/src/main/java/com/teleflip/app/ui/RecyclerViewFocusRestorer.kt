// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.view.View
import androidx.recyclerview.widget.RecyclerView

/**
 * Manages [RecyclerView] attachment state and single-slot focus restoration
 * after list updates. Ensures at most one posted focus runnable and one
 * [RecyclerView.OnChildAttachStateChangeListener] are active at any time,
 * and cleans up pending callbacks on detach or re-attachment.
 *
 * All entry points must be called on the Android main thread.
 */
class RecyclerViewFocusRestorer {
    var attachedRecyclerView: RecyclerView? = null
        private set

    private var pendingRunnable: Runnable? = null
    private var pendingAttachListener: RecyclerView.OnChildAttachStateChangeListener? = null
    private var generation: Int = 0

    fun onAttachedToRecyclerView(recyclerView: RecyclerView) {
        clearPending()
        attachedRecyclerView = recyclerView
    }

    fun onDetachedFromRecyclerView(recyclerView: RecyclerView) {
        if (attachedRecyclerView == recyclerView) {
            clearPending()
            attachedRecyclerView = null
        }
    }

    /**
     * Scroll [targetPos] into view and focus it after a list swap —
     * unless the focused row already sits there. Re-scrolling and
     * re-requesting focus on every emission fought D-pad scrolling
     * during sync (Joe, Dec 12 2026: text would not scroll).
     */
    fun restoreFocusTo(
        rv: RecyclerView,
        targetPos: Int,
    ) {
        if (attachedRecyclerView != rv) {
            return
        }
        clearPending()
        val token = generation
        val runnable =
            Runnable {
                if (attachedRecyclerView != rv || generation != token) {
                    return@Runnable
                }
                pendingRunnable = null
                val focusedChild = rv.focusedChild
                if (focusedChild != null &&
                    rv.getChildAdapterPosition(focusedChild) == targetPos
                ) {
                    return@Runnable
                }
                rv.scrollToPosition(targetPos)
                val vh = rv.findViewHolderForAdapterPosition(targetPos)
                if (vh != null) {
                    vh.itemView.requestFocus()
                } else {
                    registerAttachListener(rv, targetPos, token)
                }
            }
        pendingRunnable = runnable
        rv.post(runnable)
    }

    private fun registerAttachListener(
        rv: RecyclerView,
        targetPos: Int,
        token: Int,
    ) {
        pendingAttachListener?.let { existing ->
            rv.removeOnChildAttachStateChangeListener(existing)
            pendingAttachListener = null
        }
        val listener =
            object : RecyclerView.OnChildAttachStateChangeListener {
                override fun onChildViewAttachedToWindow(view: View) {
                    if (attachedRecyclerView != rv || generation != token) {
                        rv.removeOnChildAttachStateChangeListener(this)
                        if (pendingAttachListener == this) {
                            pendingAttachListener = null
                        }
                        return
                    }
                    if (rv.getChildAdapterPosition(view) == targetPos) {
                        rv.removeOnChildAttachStateChangeListener(this)
                        if (pendingAttachListener == this) {
                            pendingAttachListener = null
                        }
                        view.requestFocus()
                    }
                }

                override fun onChildViewDetachedFromWindow(view: View) {
                    // no-op
                }
            }
        pendingAttachListener = listener
        rv.addOnChildAttachStateChangeListener(listener)
    }

    private fun clearPending() {
        generation++
        val rv = attachedRecyclerView
        pendingRunnable?.let { runnable ->
            rv?.removeCallbacks(runnable)
            pendingRunnable = null
        }
        pendingAttachListener?.let { listener ->
            rv?.removeOnChildAttachStateChangeListener(listener)
            pendingAttachListener = null
        }
    }
}
