package com.teleflip.app.ui

import android.os.Handler
import android.os.Looper
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.model.ListDiffPolicy
import java.util.Collections
import java.util.concurrent.Executors

/**
 * ListAdapter replacement with a bounded diff (see [ListDiffPolicy]
 * for the Dec 9 2026 DiffUtil OOM crash this answers). Same shape
 * the adapters used from ListAdapter — [currentList], [submitList]
 * with a commit callback — but:
 *
 * - large updates (old + new over the policy ceiling) or an empty
 *   side swap the whole list via notifyDataSetChanged instead of
 *   running Myers diff against a 48 MiB heap;
 * - move detection is always off (the quadratic second pass);
 * - bounded diffs still compute off the main thread on one shared
 *   background thread, and a superseded submission is dropped
 *   without running its commit callback, matching AsyncListDiffer.
 *
 * All entry points are main-thread, like the adapters calling them.
 */
class BoundedListDiffer<T : Any>(
    private val adapter: RecyclerView.Adapter<*>,
    private val itemCallback: DiffUtil.ItemCallback<T>,
) {
    var currentList: List<T> = emptyList()
        private set

    private var generation = 0
    private val mainHandler = Handler(Looper.getMainLooper())

    fun submitList(
        newItems: List<T>?,
        commitCallback: Runnable?,
    ) {
        generation++
        val generationAtSubmit = generation
        val oldList = currentList
        // Equal resubmission (common during sync, when a flush
        // lands with no visible change): skip the copy + diff
        // entirely. The generation bump above already superseded
        // any pending diff.
        if (newItems != null && newItems == oldList) {
            commitCallback?.run()
            return
        }
        val newList: List<T> =
            if (newItems.isNullOrEmpty()) {
                emptyList()
            } else {
                Collections.unmodifiableList(ArrayList(newItems))
            }

        if (ListDiffPolicy.strategy(oldList.size, newList.size) == ListDiffPolicy.Strategy.FULL_REPLACE) {
            // Deep list, small change (one appended/edited row in a
            // 12k-message conversation): dispatch the changed range
            // instead of notifyDataSetChanged, which rebinds every
            // visible row and relayouts on every emission.
            val plan =
                ListDiffPolicy.rangePlan(oldList, newList) { oldItem, newItem ->
                    itemCallback.areItemsTheSame(oldItem, newItem) &&
                        itemCallback.areContentsTheSame(oldItem, newItem)
                }
            currentList = newList
            if (plan == null) {
                adapter.notifyDataSetChanged()
            } else if (plan.oldMiddle == 0 && plan.newMiddle > 0) {
                adapter.notifyItemRangeInserted(plan.prefix, plan.newMiddle)
            } else if (plan.newMiddle == 0 && plan.oldMiddle > 0) {
                adapter.notifyItemRangeRemoved(plan.prefix, plan.oldMiddle)
            } else if (plan.oldMiddle == plan.newMiddle) {
                if (plan.oldMiddle > 0) {
                    adapter.notifyItemRangeChanged(plan.prefix, plan.oldMiddle)
                }
            } else {
                adapter.notifyItemRangeRemoved(plan.prefix, plan.oldMiddle)
                adapter.notifyItemRangeInserted(plan.prefix, plan.newMiddle)
            }
            commitCallback?.run()
            return
        }

        DIFF_EXECUTOR.execute {
            val result =
                DiffUtil.calculateDiff(
                    object : DiffUtil.Callback() {
                        override fun getOldListSize(): Int = oldList.size

                        override fun getNewListSize(): Int = newList.size

                        override fun areItemsTheSame(
                            oldItemPosition: Int,
                            newItemPosition: Int,
                        ): Boolean = itemCallback.areItemsTheSame(oldList[oldItemPosition], newList[newItemPosition])

                        override fun areContentsTheSame(
                            oldItemPosition: Int,
                            newItemPosition: Int,
                        ): Boolean = itemCallback.areContentsTheSame(oldList[oldItemPosition], newList[newItemPosition])

                        override fun getChangePayload(
                            oldItemPosition: Int,
                            newItemPosition: Int,
                        ): Any? = itemCallback.getChangePayload(oldList[oldItemPosition], newList[newItemPosition])
                    },
                    false,
                )
            mainHandler.post {
                if (generationAtSubmit != generation) return@post
                currentList = newList
                result.dispatchUpdatesTo(adapter)
                commitCallback?.run()
            }
        }
    }

    private companion object {
        /** One thread for every adapter: diffs are small and bounded now. */
        val DIFF_EXECUTOR = Executors.newSingleThreadExecutor()
    }
}
