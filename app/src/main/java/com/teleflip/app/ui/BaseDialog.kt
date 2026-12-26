package com.teleflip.app.ui

import android.app.Dialog
import android.content.Context
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ScrollView
import android.widget.TextView
import com.teleflip.app.R
import com.teleflip.app.input.KeypadInputEngine

abstract class BaseDialog(
    context: Context,
    themeResId: Int = 0,
) : Dialog(context, themeResId) {
    var softkeyManager: SoftkeyManager? = null
        protected set

    private val keypadEngines = LinkedHashMap<EditText, KeypadInputEngine>()
    private var dpadScrollController: DialogDpadScrollController? = null
    private var dpadScrollEntryView: (() -> View?)? = null
    private var dpadScrollOnAtTop: (() -> Boolean)? = null
    private var dpadScrollOnAtBottom: (() -> Boolean)? = null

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
        commitAllKeypadEngines()
        super.onStop()
        context.findDialogHost()?.dialogFocusFlow?.onDialogDismissed()
    }

    override fun dismiss() {
        commitAllKeypadEngines()
        super.dismiss()
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        commitAllKeypadEngines()
        super.onBackPressed()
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

    override fun dispatchKeyEvent(event: KeyEvent): Boolean =
        when {
            softkeyManager?.handleKeyEvent(event.keyCode, event) == true -> true
            event.keyCode == KeyEvent.KEYCODE_BACK &&
                (event.action == KeyEvent.ACTION_DOWN || event.action == KeyEvent.ACTION_UP) -> {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    commitAllKeypadEngines()
                    onBackPressed()
                }
                true
            }
            resolveKeypadEngine(event)?.handleKeyEvent(event.keyCode, event) == true -> true
            event.action == KeyEvent.ACTION_DOWN && handleDpadScrollKey(event.keyCode) -> true
            else -> super.dispatchKeyEvent(event)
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
                    onBackPressed()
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
