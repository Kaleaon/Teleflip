package com.teleflip.app.ui

import android.widget.FrameLayout

/**
 * Single-slot owner of the currently active [ScreenViewBinding].
 *
 * Replacing the active binding commits pending keypad input, runs any
 * pre-exit hook (such as conversation draft saving), unbinds the outgoing
 * binding, clears softkey closures, clears [mainContainer], and attaches
 * the next binding's root view.
 */
class ScreenBindingHost(
    private val mainContainer: () -> FrameLayout?,
    private val onBeforeUnbind: (ScreenViewBinding) -> Unit = {},
    private val onClearSoftkeys: () -> Unit = {},
) {
    var activeScreenBinding: ScreenViewBinding? = null
        private set

    fun commitActiveInputEngines() {
        activeScreenBinding?.commitInputEngines()
    }

    fun swapScreenBinding(nextBinding: ScreenViewBinding?) {
        val previous = activeScreenBinding
        if (previous != null) {
            previous.commitInputEngines()
            onBeforeUnbind(previous)
            previous.unbind()
        }
        onClearSoftkeys()
        val container = mainContainer()
        container?.removeAllViews()
        activeScreenBinding = nextBinding
        if (nextBinding != null && container != null && nextBinding.rootView.parent == null) {
            container.addView(nextBinding.rootView)
        }
    }

    inline fun <reified T : ScreenViewBinding> current(): T? = activeScreenBinding as? T
}
