package com.teleflip.app.ui

import android.content.Context
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentDialog
import androidx.activity.OnBackPressedCallback
import androidx.lifecycle.Lifecycle
import com.teleflip.app.R
import com.teleflip.app.input.KeypadInputEngine

sealed class DialogSoftkeyProfile {
    data class Destructive(
        val onCenter: () -> Unit,
        val onCancel: () -> Unit,
    ) : DialogSoftkeyProfile()

    data class EditableForm(
        val isInputFocused: Boolean,
        val onClear: (() -> Unit)? = null,
        val onSubmit: (() -> Unit)? = null,
        val onSelect: (() -> Unit)? = null,
        val onCancel: () -> Unit,
    ) : DialogSoftkeyProfile()

    data class Navigation(
        val leftLabel: String = "",
        val centerLabel: String = "Select",
        val onLeft: (() -> Unit)? = null,
        val onCenter: (() -> Unit)? = null,
        val onBack: () -> Unit,
    ) : DialogSoftkeyProfile()
}

abstract class BaseDialog(
    context: Context,
    themeResId: Int = 0,
) : ComponentDialog(context, themeResId) {
    var softkeyManager: SoftkeyManager? = null
        protected set

    private var isDialogCancelable = true
    private val keypadEngines = LinkedHashMap<EditText, KeypadInputEngine>()
    private var dpadScrollController: DialogDpadScrollController? = null
    private var dpadScrollEntryView: (() -> View?)? = null
    private var dpadScrollOnAtTop: (() -> Boolean)? = null
    private var dpadScrollOnAtBottom: (() -> Boolean)? = null

    init {
        onBackPressedDispatcher.addCallback(
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    commitAllKeypadEngines()
                    handleBackPress()
                }
            },
        )
    }

    protected fun registerDpadScroll(
        scrollView: ScrollView,
        requestInitialFocus: Boolean = true,
        entryFocusView: (() -> View?)? = null,
        onAtTop: (() -> Boolean)? = null,
        onAtBottom: (() -> Boolean)? = null,
    ) {
        val controller = DialogDpadScrollController(scrollView)
        dpadScrollController = controller
        dpadScrollEntryView = entryFocusView
        dpadScrollOnAtTop = onAtTop
        dpadScrollOnAtBottom = onAtBottom
        if (requestInitialFocus) {
            controller.focus()
        }
    }

    protected fun resetDpadScroll() {
        dpadScrollController?.resetScroll()
    }

    protected fun registerKeypadInput(
        editText: EditText,
        engine: KeypadInputEngine,
    ) {
        keypadEngines[editText] = engine
    }

    protected fun commitAllKeypadEngines() {
        keypadEngines.values.forEach { it.commitCurrentChar() }
    }

    protected open fun resolveKeypadEngine(event: KeyEvent): KeypadInputEngine? {
        val focusedEdit = (currentFocus ?: window?.decorView?.findFocus()) as? EditText ?: return null
        return keypadEngines[focusedEdit]
    }

    protected fun isKeypadInputKey(keyCode: Int): Boolean =
        (keyCode in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9) ||
            keyCode == KeyEvent.KEYCODE_STAR ||
            keyCode == KeyEvent.KEYCODE_POUND ||
            keyCode == KeyEvent.KEYCODE_DEL

    override fun show() {
        context.findDialogHost()?.dialogFocusFlow?.captureFocusForDialog()
        stackGuard.register(this)
        super.show()
    }

    protected open fun getErrorTextView(): TextView? = null

    fun showDialogError(
        message: String,
        targetView: View? = null,
    ) {
        val errorTv = getErrorTextView()
        if (errorTv != null) {
            if (errorTv.accessibilityLiveRegion == View.ACCESSIBILITY_LIVE_REGION_NONE) {
                errorTv.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_ASSERTIVE
            }
            if (errorTv.visibility == View.VISIBLE && errorTv.text?.toString() == message) {
                errorTv.text = ""
            }
            errorTv.text = message
            errorTv.visibility = View.VISIBLE
        } else {
            val root = window?.decorView ?: context.findActivity()?.window?.decorView
            if (root != null) {
                StatusMessageDispatcher.showStatus(root, message, isError = true)
            }
        }
        targetView?.requestFocus()
    }

    fun clearDialogError() {
        val errorTv = getErrorTextView()
        if (errorTv != null) {
            errorTv.text = ""
            errorTv.visibility = View.GONE
        }
    }

    override fun onStart() {
        super.onStart()
        context.findDialogHost()?.dialogFocusFlow?.onDialogShown()
    }

    override fun onStop() {
        stackGuard.unregister(this)
        commitAllKeypadEngines()
        if (lifecycle.currentState != Lifecycle.State.INITIALIZED) {
            super.onStop()
        }
        context.findDialogHost()?.dialogFocusFlow?.onDialogDismissed()
    }

    override fun dismiss() {
        stackGuard.unregister(this)
        commitAllKeypadEngines()
        super.dismiss()
    }

    override fun cancel() {
        // Slice 1015: cancel() (back press, outside touch) bypasses
        // the dismiss() override, so unregister here too or the
        // stack guard stays wedged shut after the first cancel.
        stackGuard.unregister(this)
        super.cancel()
    }

    companion object {
        // Slices 1014-1016: every showing dialog registers here so
        // keyed async shows can replace their own earlier copy
        // instead of stacking duplicates (see DialogStackGuard).
        private val stackGuard = DialogStackGuard()

        /** Live dialog registered under [key], stale entries pruned. */
        internal fun dialogForKey(key: String): BaseDialog? {
            val live = stackGuard.dialogForKey(key) { (it as? BaseDialog)?.isShowing == true }
            return live as? BaseDialog
        }

        internal fun registerKey(
            key: String,
            dialog: BaseDialog,
        ) {
            stackGuard.register(key, dialog)
        }

        internal fun unregisterDialog(dialog: BaseDialog) {
            stackGuard.unregister(dialog)
        }
    }

    override fun setCancelable(flag: Boolean) {
        isDialogCancelable = flag
        super.setCancelable(flag)
    }

    protected open fun handleBackPress() {
        if (isDialogCancelable) {
            cancel()
        }
    }

    override fun setContentView(layoutResID: Int) {
        super.setContentView(layoutResID)
        initSoftkeyManager()
    }

    override fun setContentView(view: View) {
        super.setContentView(view)
        initSoftkeyManager()
    }

    override fun setContentView(
        view: View,
        params: ViewGroup.LayoutParams?,
    ) {
        super.setContentView(view, params)
        initSoftkeyManager()
    }

    protected fun initSoftkeyManager() {
        val bar = findViewById<View>(R.id.softkey_bar)
        val tvLeft = findViewById<TextView>(R.id.tv_softkey_left)
        val tvCenter = findViewById<TextView>(R.id.tv_softkey_center)
        val tvRight = findViewById<TextView>(R.id.tv_softkey_right)
        if (tvLeft != null && tvCenter != null && tvRight != null) {
            softkeyManager = SoftkeyManager(bar, tvLeft, tvCenter, tvRight)
        }
    }

    fun setupSoftkeys(
        left: String = "",
        center: String = "",
        right: String = "",
        onLeft: (() -> Unit)? = null,
        onCenter: (() -> Unit)? = null,
        onRight: (() -> Unit)? = null,
    ) {
        if (softkeyManager == null) {
            initSoftkeyManager()
        }
        softkeyManager?.update(left, center, right, onLeft, onCenter, onRight)
    }

    fun applySoftkeyProfile(profile: DialogSoftkeyProfile) {
        if (softkeyManager == null) {
            initSoftkeyManager()
        }
        when (profile) {
            is DialogSoftkeyProfile.Destructive ->
                softkeyManager?.update(
                    left = "",
                    center = "Select",
                    right = "Cancel",
                    onLeft = null,
                    onCenter = profile.onCenter,
                    onRight = profile.onCancel,
                    enforceLabelLength = true,
                )
            is DialogSoftkeyProfile.EditableForm ->
                if (profile.isInputFocused) {
                    softkeyManager?.update(
                        left = "Clear",
                        center = "Save",
                        right = "Cancel",
                        onLeft = profile.onClear,
                        onCenter = profile.onSubmit,
                        onRight = profile.onCancel,
                        enforceLabelLength = true,
                    )
                } else {
                    softkeyManager?.update(
                        left = "",
                        center = "Select",
                        right = "Cancel",
                        onLeft = null,
                        onCenter = profile.onSelect,
                        onRight = profile.onCancel,
                        enforceLabelLength = true,
                    )
                }
            is DialogSoftkeyProfile.Navigation ->
                softkeyManager?.update(
                    left = profile.leftLabel,
                    center = profile.centerLabel,
                    right = "Back",
                    onLeft = profile.onLeft,
                    onCenter = profile.onCenter,
                    onRight = profile.onBack,
                    enforceLabelLength = true,
                )
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean =
        when {
            softkeyManager?.handleKeyEvent(event.keyCode, event) == true -> true
            event.keyCode == KeyEvent.KEYCODE_BACK &&
                (event.action == KeyEvent.ACTION_DOWN || event.action == KeyEvent.ACTION_UP) -> {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    commitAllKeypadEngines()
                    onBackPressedDispatcher.onBackPressed()
                }
                true
            }
            resolveKeypadEngine(event)?.handleKeyEvent(event.keyCode, event) == true -> true
            event.action == KeyEvent.ACTION_DOWN && handleDpadScrollKey(event.keyCode) -> true
            else -> FocusSearchGuard.dispatch(event.keyCode) { super.dispatchKeyEvent(event) }
        }

    override fun onKeyDown(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean =
        when {
            softkeyManager?.handleKeyEvent(keyCode, event) == true -> true
            keyCode == KeyEvent.KEYCODE_BACK -> {
                if (event.repeatCount == 0) {
                    commitAllKeypadEngines()
                    onBackPressedDispatcher.onBackPressed()
                }
                true
            }
            handleDpadScrollKey(keyCode) -> true
            else -> super.onKeyDown(keyCode, event)
        }

    private fun handleDpadScrollKey(keyCode: Int): Boolean =
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> handleDpadScrollUp()
            KeyEvent.KEYCODE_DPAD_DOWN -> handleDpadScrollDown()
            else -> false
        }

    private fun handleDpadScrollUp(): Boolean {
        val controller = dpadScrollController ?: return false
        return if (controller.isFocused()) {
            controller.handleDpadUpWhenFocused(dpadScrollOnAtTop)
        } else {
            val entryView = dpadScrollEntryView?.invoke()
            if (entryView != null && focusedDialogView() == entryView && controller.canScroll()) {
                controller.focus()
                true
            } else {
                false
            }
        }
    }

    private fun handleDpadScrollDown(): Boolean {
        val controller = dpadScrollController ?: return false
        return if (!controller.isFocused()) {
            false
        } else {
            controller.handleDpadDownWhenFocused {
                dpadScrollOnAtBottom?.invoke()
                    ?: run {
                        dpadScrollEntryView?.invoke()?.requestFocus()
                        true
                    }
            }
        }
    }

    private fun focusedDialogView(): View? = currentFocus ?: window?.decorView?.findFocus()

    protected fun isSoftLeftKey(keyCode: Int): Boolean = SoftkeyUtils.isSoftLeftKey(keyCode)

    protected fun isSoftRightKey(keyCode: Int): Boolean = SoftkeyUtils.isSoftRightKey(keyCode)

    protected fun isBackOrRightSoftKey(keyCode: Int): Boolean = SoftkeyUtils.isBackOrSoftRightKey(keyCode)

    protected fun isCenterKey(keyCode: Int): Boolean = SoftkeyUtils.isCenterKey(keyCode)
}

/**
 * Shows this dialog as the single instance for [key]: a live dialog
 * already registered under the same key is dismissed first, so
 * repeat taps / async callbacks can never pile copies of the same
 * dialog, and a refresh re-show replaces its stale predecessor.
 * A different key stacks legitimately over its parent (slice 1016;
 * slice 1014's drop-while-any-dialog-showing broke those flows).
 * Returns whether it showed.
 */
fun BaseDialog.showSingleInstance(key: String): Boolean {
    val existing = BaseDialog.dialogForKey(key)
    if (existing === this) {
        if (!isShowing) {
            showOrUnregister()
        }
        return true
    }
    existing?.dismiss()
    BaseDialog.registerKey(key, this)
    showOrUnregister()
    return true
}

/**
 * Shows this dialog only when no live dialog is registered under
 * [key]; returns whether it showed. For text inputs, whose
 * dismiss() reports a cancel: a duplicate async input is dropped
 * instead of replacing the one the user may already be typing in.
 */
fun BaseDialog.showIfKeyNotShowing(key: String): Boolean {
    if (BaseDialog.dialogForKey(key) != null) return false
    BaseDialog.registerKey(key, this)
    showOrUnregister()
    return true
}

private fun BaseDialog.showOrUnregister() {
    try {
        show()
    } catch (t: Throwable) {
        BaseDialog.unregisterDialog(this)
        throw t
    }
}
