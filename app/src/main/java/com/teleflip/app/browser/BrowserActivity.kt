package com.teleflip.app.browser

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.os.Bundle
import android.os.Message
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.ClientCertRequest
import android.webkit.ConsoleMessage
import android.webkit.GeolocationPermissions
import android.webkit.HttpAuthHandler
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.SafeBrowsingResponse
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.doAfterTextChanged
import com.teleflip.app.MainActivity
import com.teleflip.app.R
import com.teleflip.app.input.InputMode
import com.teleflip.app.input.KeypadInputEngine
import com.teleflip.app.input.KeypadShortcutPolicy
import com.teleflip.app.model.MiniAppPolicy
import com.teleflip.app.storage.BrowserStorage
import com.teleflip.app.storage.StorageManager
import com.teleflip.app.telegram.DownloadProgressFormatter
import com.teleflip.app.ui.DialogFocusFlow
import com.teleflip.app.ui.DialogHost
import com.teleflip.app.ui.EdgeToEdge
import com.teleflip.app.ui.FocusSearchGuard
import com.teleflip.app.ui.FontSizeApplier
import com.teleflip.app.ui.LabeledInputView
import com.teleflip.app.ui.MenuOption
import com.teleflip.app.ui.OptionsMenuDialog
import com.teleflip.app.ui.SoftkeyManager
import com.teleflip.app.ui.StatusMessageDispatcher
import com.teleflip.app.ui.SymbolsDialog
import com.teleflip.app.ui.ThemeApplier
import com.teleflip.app.update.UpdateDownloadProgress
import com.teleflip.app.update.UpdateDownloadResult
import java.io.File

/**
 * Keypad-driven in-app browser (Phase 1 skeleton).
 *
 * Two focus zones, one at a time: the address bar (a [LabeledInputView] wired
 * to the existing [KeypadInputEngine] for T9 entry) and the [WebView].
 * Inside the WebView, D-pad navigation runs in two modes (see
 * [DpadWebViewController]): scroll mode (D-pad scrolls the viewport) and
 * link-jump mode (D-pad steps through the page's links via the injected
 * [BrowserFocusIndexer]). `*` toggles the mode only while the WebView has
 * focus — while the address bar has focus, `*` is the engine's symbols
 * picker, as everywhere else in the app.
 *
 * Phase 1 loads a hardcoded test page (or the URL in [EXTRA_URL]); Phase 2a
 * wires chat-message links in through that extra. Phase 2b adds bookmarks
 * and history (see [com.teleflip.app.storage.BrowserStorage]) from the LSK
 * menu. Downloads (WEB-01) run through the WebView's DownloadListener:
 * a keypad confirm, then the resumable downloader into the public
 * Downloads folder (or the SD card's, per the storage switch), with
 * progress in the title bar and Back to cancel — a cancelled or
 * interrupted download resumes from its partial file on the next tap.
 */
private val BrowserActivity.miniAppSession get() = intent?.getBooleanExtra(BrowserActivity.EXTRA_MINI_APP, false) == true // B11

private fun createAddressBarEngine(
    context: Context,
    addressBar: LabeledInputView,
    onSoftkeysChanged: () -> Unit,
): KeypadInputEngine {
    var engine: KeypadInputEngine? = null
    engine =
        KeypadInputEngine(
            addressBar.editText,
            addressBar.modeView,
            timeoutMs = KeypadInputEngine.readTimeoutMs(context),
            onSymbolRequested = {
                SymbolsDialog(context) { symbol ->
                    engine?.insertSymbol(symbol)
                }.show()
            },
        )
    engine.setMode(InputMode.LOWER)
    addressBar.addOnFocusChangeListener { _, _ -> onSoftkeysChanged() }
    var wasEmpty = addressBar.text.isEmpty()
    addressBar.editText.doAfterTextChanged { editable ->
        val isEmpty = editable.isNullOrEmpty()
        if (isEmpty != wasEmpty) {
            wasEmpty = isEmpty
            onSoftkeysChanged()
        }
    }
    return engine
}

private fun bindAddressBarSoftkeys(
    softkeyManager: SoftkeyManager,
    addressBar: LabeledInputView,
    inputEngine: KeypadInputEngine?,
    onMenu: () -> Unit,
    onGo: () -> Unit,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
) {
    val hasText = addressBar.text.isNotEmpty()
    softkeyManager.update(
        left = if (hasText) "Clear" else "Menu",
        center = "Go",
        right = "Back",
        onLeft = {
            if (hasText) {
                inputEngine?.commitCurrentChar()
                addressBar.text = ""
                onRefresh()
            } else {
                onMenu()
            }
        },
        onCenter = onGo,
        onRight = onBack,
    )
}

/**
 * Hands a tel:/mailto:/sms:/tg: link to the OS (WEB-02). Never throws:
 * no app for the scheme is a plain-language status message, not a crash.
 * Top-level, like the address-bar helpers above: BrowserActivity sits
 * at detekt's LargeClass threshold.
 */
internal fun openExternally(
    context: Context,
    url: String,
) {
    if (!NativeAppHandoffCoordinator.openExternally(context, url)) {
        StatusMessageDispatcher.showStatus(context, "No app can open this link", isError = true)
    }
}

/**
 * Hands a Telegram deep link (t.me, telegram.me, or supported tg://) directly
 * to [MainActivity] across the `:browser` process boundary. Never throws:
 * launch failures surface as a plain-language status message.
 * Top-level, like [openExternally]: BrowserActivity sits at detekt's
 * LargeClass threshold.
 */
internal fun openInTeleFlip(
    context: Context,
    url: String,
) {
    try {
        val intent =
            Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                setClass(context, MainActivity::class.java)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
        context.startActivity(intent)
    } catch (_: Exception) {
        StatusMessageDispatcher.showStatus(context, "Could not open link in TeleFlip", isError = true)
    }
}

class BrowserActivity : AppCompatActivity(), DialogHost {
    internal lateinit var webViewContainer: FrameLayout
    internal lateinit var webView: BrowserWebView
    internal lateinit var addressBar: LabeledInputView
    internal lateinit var tvTitle: TextView
    internal lateinit var tvProgress: TextView
    internal lateinit var softkeyManager: SoftkeyManager
    override val dialogFocusFlow: DialogFocusFlow by lazy { createBrowserDialogFocusFlow(this) }

    private var inputEngine: KeypadInputEngine? = null
    internal val controller = DpadWebViewController()
    private lateinit var linkStepper: BrowserLinkStepper
    private lateinit var zoomController: BrowserZoomController
    private lateinit var findController: BrowserFindController
    private lateinit var lightModeController: BrowserLightModeController
    internal lateinit var modeControllers: BrowserModeControllers
    private lateinit var renderRecovery: BrowserRenderRecoveryController
    internal lateinit var miniAppBridge: MiniAppBridgeController
    internal lateinit var scrollController: BrowserScrollController
    internal var domObserverBridge: BrowserDomObserverBridge? = null
    internal var readerMode = false
    internal var activityResumed = false
    internal val currentTitle: String get() = if (::modeControllers.isInitialized) modeControllers.currentTitle else ""

    /**
     * Address whose load failed and is showing the error page, or
     * null on a live page. Center retries this address; a fresh
     * load clears it.
     */
    internal var errorUrl: String? = null

    private val downloadController = BrowserDownloadController()
    private val fileChooserLauncher: ActivityResultLauncher<Intent> =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            fileChooserController.onActivityResult(result.resultCode, result.data)
        }
    private val fileChooserController = BrowserFileChooserController(this, ::announce, fileChooserLauncher::launch)
    private var systemFontScale: Float = 1.0f

    // Font-size setting (parity B6): chrome follows the chosen size; pages keep zoom.
    override fun attachBaseContext(newBase: Context) {
        systemFontScale = newBase.resources.configuration.fontScale
        super.attachBaseContext(FontSizeApplier.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Stored theme BEFORE super.onCreate() (1.1.0 scope, Joe-reported 1.0.7 bug (f)).
        val themePaletteId = intent?.getStringExtra(EXTRA_THEME_PALETTE_ID)
        if (!themePaletteId.isNullOrBlank()) {
            ThemeApplier.applyTheme(this, themePaletteId)
        } else {
            ThemeApplier.applyTheme(this)
        }
        super.onCreate(savedInstanceState)
        BrowserProcessTerminator.onActivityCreated()
        intent?.getStringExtra(EXTRA_FONT_SIZE_OPTION_ID)?.takeIf { it.isNotBlank() }?.let { optionId ->
            FontSizeApplier.applyToResources(resources, systemFontScale, optionId)
        }
        if (!isWebViewAvailable()) {
            StatusMessageDispatcher.showStatus(
                this,
                getString(R.string.browser_unavailable),
                isError = true,
            )
            finish()
            return
        }
        setContentView(R.layout.activity_browser)
        EdgeToEdge.apply(this)

        tvTitle = findViewById(R.id.tv_browser_title)
        tvProgress = findViewById(R.id.tv_browser_progress)
        addressBar = findViewById(R.id.browser_address_bar)
        webViewContainer = findViewById(R.id.browser_webview_container)

        val softkeyBar = findViewById<View>(R.id.softkey_bar)
        softkeyManager =
            SoftkeyManager(
                softkeyBar,
                findViewById(R.id.tv_softkey_left),
                findViewById(R.id.tv_softkey_center),
                findViewById(R.id.tv_softkey_right),
            )

        renderRecovery = BrowserRenderRecoveryController(this)
        if (miniAppSession) hideAddressBarForMiniApp(addressBar)
        setupWebView()
        inputEngine = createAddressBarEngine(this, addressBar, ::updateSoftkeys)

        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    handleBack()
                }
            },
        )

        val startUrl = intent.getStringExtra(EXTRA_URL)
        if (!modeControllers.restoreSavedState(savedInstanceState, miniAppSession, ::loadPage)) {
            if (!startUrl.isNullOrBlank()) loadPage(startUrl) else loadTestPage()
        }
        webView.requestFocus()
        updateSoftkeys()
    }

    override fun onPause() {
        activityResumed = false
        if (::webView.isInitialized) {
            if (webView.settings.javaScriptEnabled) pauseBrowserDomObserver(webView)
            BrowserWebViewLifecycle.onPause(webView)
        }
        if (::modeControllers.isInitialized) modeControllers.flushCookiesOnPause()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        activityResumed = true
        if (::webView.isInitialized) {
            BrowserWebViewLifecycle.onResume(webView)
            if (canObserveDom()) resumeBrowserDomObserver(webView)
            if (::modeControllers.isInitialized) {
                modeControllers.refreshNetworkAvailability()
                modeControllers.memoryTrim.onResume()
            }
        }
        inputEngine?.timeoutMs = KeypadInputEngine.readTimeoutMs(this)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (::modeControllers.isInitialized) modeControllers.saveState(outState, miniAppSession, errorUrl)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (::webView.isInitialized) {
            BrowserWebViewLifecycle.onTrimMemory(webView, level)
            if (::modeControllers.isInitialized) modeControllers.memoryTrim.onTrimMemory(level)
        }
    }

    override fun onDestroy() {
        val appContext = applicationContext
        // Stop the download thread promptly and drop UI callbacks; the
        // partial file is kept so the next tap of the same link resumes it.
        if (::modeControllers.isInitialized) modeControllers.invalidateLinkCollect()
        val downloadStillRunning = downloadController.detachAndCancel { BrowserProcessTerminator.onDownloadIdleAfterDestroy(appContext) }
        if (::webView.isInitialized) {
            detachWebViewControllers(true)
            BrowserWebViewLifecycle.destroy(webViewContainer, webView)
        }
        super.onDestroy()
        BrowserProcessTerminator.onActivityDestroyed(appContext, hasActiveDownload = downloadStillRunning)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val addressBarFocused = ::addressBar.isInitialized && addressBar.editText.hasFocus()
        val nativeTextInputActive = ::webView.isInitialized && webView.isNativeTextInputActive
        val isFullscreen = ::modeControllers.isInitialized && modeControllers.isFullscreen
        if (::softkeyManager.isInitialized &&
            BrowserLightModeInputRouting.handleSoftkeyEvent(
                softkeyManager,
                event,
                controller.mode,
                nativeTextInputActive,
                addressBarFocused,
                isFullscreen,
            )
        ) {
            return true
        }
        if (addressBarFocused) {
            return dispatchAddressBarKey(event, inputEngine, ::goFromAddressBar, ::focusWebView) ||
                FocusSearchGuard.dispatch(event.keyCode) { super.dispatchKeyEvent(event) }
        }
        val shortcutsEnabled = KeypadShortcutPolicy.isEnabled(this)
        if (
            dispatchPageKey(
                event = event,
                mode = controller.mode,
                nativeTextInputActive = nativeTextInputActive,
                hasModeControllers = ::modeControllers.isInitialized,
                modeControllers = { modeControllers },
                shortcutsEnabled = shortcutsEnabled,
                handleBrowserKey = ::handleBrowserKey,
            )
        ) {
            return true
        }
        return FocusSearchGuard.dispatch(event.keyCode) { super.dispatchKeyEvent(event) }
    }

    internal fun setupWebView() {
        // Callers tearing down an existing WebView detach bridges and
        // controllers before destroying the old view, so setupWebView()
        // only constructs and wires the fresh WebView instance.
        webView = BrowserWebView(this)
        scrollController = BrowserScrollController(webView, miniAppSession, ::focusAddressBar)
        miniAppBridge = createMiniAppBridge(this, webView, miniAppSession, ::updateSoftkeys)
        domObserverBridge =
            createDomObserverBridge(
                this,
                controller,
                webView,
                { lightModeController.isLightMode() || readerMode },
                ::updateSoftkeys,
            ) { count, preservedIndex ->
                if (::linkStepper.isInitialized) linkStepper.onObserverReindexed(count, preservedIndex)
            }
        val forms = BrowserFormController(this, webView, ::focusWebView)
        val linkAnnouncer = BrowserLinkAnnouncer(this, ::announce)
        linkStepper =
            BrowserLinkStepper(
                controller,
                webView,
                ::announceLinkPosition,
                forms,
                onReindexed = { updateSoftkeys() },
                announcer = linkAnnouncer,
            )
        zoomController = BrowserZoomController(webView, this, ::announce)
        findController = BrowserFindController(webView, this, ::announce, ::updateSoftkeys)
        lightModeController =
            BrowserLightModeController(webView, this, ::announce, forceJavaScript = miniAppSession) {
                if (::modeControllers.isInitialized) modeControllers.invalidateLinkCollect()
                if (webView.settings.javaScriptEnabled) pauseBrowserDomObserver(webView)
                scrollController.onModeReset()
                readerMode = false
                controller.forceScrollMode()
                webView.clearNativeTextInput()
                updateSoftkeys()
            }
        webView.layoutParams =
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        webViewContainer.addView(webView)

        webView.settings.apply {
            domStorageEnabled = true
            allowFileAccess = false
            allowFileAccessFromFileURLs = false
            allowUniversalAccessFromFileURLs = false
        }
        // Persisted text zoom: restored once per WebView.
        modeControllers =
            BrowserModeControllers(webView, this, ::announce, !miniAppSession, webViewContainer, ::updateSoftkeys, tvTitle, tvProgress, ::showErrorPage)
        // A rebuilt WebView starts a new
        // generation: link counts started
        // before the rebuild are stale.
        modeControllers.invalidateLinkCollect()
        zoomController.restoreZoom()
        webView.isFocusable = true
        webView.isFocusableInTouchMode = true

        webView.webViewClient =
            object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    view: WebView,
                    request: WebResourceRequest,
                ): Boolean {
                    // WEB-02: http/https load in-page; Telegram links go to MainActivity; tel:/mailto:/sms: go to the OS.
                    val url = request.url.toString()
                    return when (BrowserUrlPolicy.actionFor(url)) {
                        BrowserUrlPolicy.UrlAction.LOAD_IN_WEBVIEW -> {
                            if (!NativeAppHandoffCoordinator.tryOpenInNativeApp(this@BrowserActivity, url)) {
                                view.loadUrl(url)
                            }
                            true
                        }
                        BrowserUrlPolicy.UrlAction.OPEN_IN_TELEFLIP -> {
                            openInTeleFlip(this@BrowserActivity, url)
                            true
                        }
                        BrowserUrlPolicy.UrlAction.OPEN_EXTERNALLY -> {
                            openExternally(this@BrowserActivity, url)
                            true
                        }
                        BrowserUrlPolicy.UrlAction.OPEN_INTENT_URI -> {
                            BrowserIntentUriHandler.handleIntentUri(this@BrowserActivity, url) { fallbackUrl ->
                                view.loadUrl(fallbackUrl)
                            }
                            true
                        }
                        BrowserUrlPolicy.UrlAction.BLOCK -> {
                            StatusMessageDispatcher.showStatus(
                                this@BrowserActivity,
                                "Unsupported link type",
                                isError = true,
                            )
                            true
                        }
                    }
                }

                override fun shouldInterceptRequest(
                    view: WebView,
                    request: WebResourceRequest,
                ): WebResourceResponse? = modeControllers.adBlockResponse(request.url?.host, request.isForMainFrame)

                override fun onReceivedError(
                    view: WebView,
                    request: WebResourceRequest,
                    error: WebResourceError,
                ) {
                    // WEB-01: only the main frame gets the error page —
                    // a failed image or script must never blank the page.
                    if (!request.isForMainFrame) return
                    showErrorPage(
                        request.url.toString(),
                        getString(R.string.browser_error_load_title),
                        renderRecovery.errorDetailFor(error.errorCode),
                    )
                }

                override fun onReceivedHttpError(
                    view: WebView,
                    request: WebResourceRequest,
                    errorResponse: WebResourceResponse,
                ) {
                    if (!request.isForMainFrame) return
                    showErrorPage(
                        request.url.toString(),
                        getString(R.string.browser_error_http_title),
                        getString(R.string.browser_error_http_detail, errorResponse.statusCode),
                    )
                }

                override fun onReceivedSslError(
                    view: WebView,
                    handler: SslErrorHandler,
                    error: SslError,
                ) {
                    // Never proceed past a certificate failure: cancel
                    // the load and say so in plain language instead.
                    handler.cancel()
                    showErrorPage(
                        error.url,
                        getString(R.string.browser_error_ssl_title),
                        getString(R.string.browser_error_ssl_detail),
                    )
                }

                override fun onReceivedHttpAuthRequest(
                    view: WebView,
                    handler: HttpAuthHandler,
                    host: String?,
                    realm: String?,
                ) = modeControllers.onReceivedHttpAuthRequest(handler, host, realm)

                @RequiresApi(Build.VERSION_CODES.O_MR1)
                override fun onSafeBrowsingHit(
                    view: WebView,
                    request: WebResourceRequest,
                    threatType: Int,
                    callback: SafeBrowsingResponse,
                ) = modeControllers.onSafeBrowsingHit(request.url.toString(), threatType, callback)

                override fun onFormResubmission(
                    view: WebView,
                    dontResend: Message,
                    resend: Message,
                ) = modeControllers.onFormResubmission(view.url, dontResend, resend)

                override fun onTooManyRedirects(
                    view: WebView,
                    cancelMsg: Message,
                    continueMsg: Message,
                ) = modeControllers.onTooManyRedirects(view.url, cancelMsg, continueMsg)

                override fun onReceivedClientCertRequest(
                    view: WebView,
                    request: ClientCertRequest,
                ) = modeControllers.onReceivedClientCertRequest(request)

                override fun onPageStarted(
                    view: WebView,
                    url: String,
                    favicon: Bitmap?,
                ) {
                    scrollController.onPageStarted()
                    modeControllers.onPageStarted(url)
                }

                override fun onPageFinished(
                    view: WebView,
                    url: String,
                ) {
                    // Error page finishes under the failed URL: not history.
                    if (url == errorUrl) return
                    errorUrl = null
                    renderRecovery.onPageFinished()
                    scrollController.onPageFinished()
                    modeControllers.invalidateLinkCollect()
                    lightModeController.onPageFinished(
                        controller,
                        ::updateSoftkeys,
                        modeControllers.beginLinkCollect,
                        { token, lightModeOn ->
                            modeControllers.shouldApplyPageCount(token, lightModeOn, isFinishing || isDestroyed)
                        },
                        ::canObserveDom,
                    )
                    if (modeControllers.onPageFinished(miniAppSession, url)) recordHistory(url)
                }

                override fun doUpdateVisitedHistory(
                    view: WebView,
                    url: String?,
                    isReload: Boolean,
                ) {
                    // A same-document route change never finishes a
                    // load, so history is written here instead; the
                    // error page writes nothing, and the address bar
                    // is left alone so typing is never clobbered.
                    if (errorUrl == null && url != null && modeControllers.onUpdateVisitedHistory(miniAppSession, url, isReload)) {
                        recordHistory(url)
                    }
                }

                // Returning false here crashes the whole app;
                // recovery always handles it instead.
                override fun onRenderProcessGone(
                    view: WebView,
                    detail: RenderProcessGoneDetail,
                ): Boolean = renderRecovery.onRenderProcessGone(view, detail.didCrash())
            }
        webView.webChromeClient =
            object : WebChromeClient() {
                override fun onProgressChanged(
                    view: WebView,
                    newProgress: Int,
                ) {
                    modeControllers.onProgressChanged(newProgress)
                }

                override fun onGeolocationPermissionsShowPrompt(
                    origin: String,
                    callback: GeolocationPermissions.Callback,
                ) = modeControllers.onGeolocationPrompt(origin, callback)

                override fun onGeolocationPermissionsHidePrompt() = modeControllers.onGeolocationPromptHidden()

                override fun onPermissionRequest(request: PermissionRequest) = modeControllers.onMediaPermissionRequest(request)

                override fun onPermissionRequestCanceled(request: PermissionRequest) = modeControllers.onMediaPermissionCanceled(request)

                override fun onShowFileChooser(
                    view: WebView,
                    callback: ValueCallback<Array<Uri>>,
                    params: FileChooserParams,
                ): Boolean = fileChooserController.onShowFileChooser(callback, params)

                override fun onJsAlert(
                    view: WebView,
                    url: String,
                    message: String,
                    result: JsResult,
                ): Boolean = modeControllers.onJsAlert(url, message, result)

                override fun onJsConfirm(
                    view: WebView,
                    url: String,
                    message: String,
                    result: JsResult,
                ): Boolean = modeControllers.onJsConfirm(url, message, result)

                override fun onJsPrompt(
                    view: WebView,
                    url: String,
                    message: String,
                    defaultValue: String,
                    result: JsPromptResult,
                ): Boolean = modeControllers.onJsPrompt(url, message, defaultValue, result)

                override fun onJsBeforeUnload(
                    view: WebView,
                    url: String,
                    message: String,
                    result: JsResult,
                ): Boolean = modeControllers.onJsBeforeUnload(url, message, result)

                override fun onCreateWindow(
                    view: WebView,
                    isDialog: Boolean,
                    isUserGesture: Boolean,
                    resultMsg: Message,
                ): Boolean = modeControllers.onCreateWindow(resultMsg)

                override fun onCloseWindow(view: WebView) = modeControllers.onCloseWindow()

                override fun onRequestFocus(view: WebView) = modeControllers.onRequestFocus(addressBar.editText.hasFocus(), ::focusWebView)

                override fun onShowCustomView(
                    view: View,
                    callback: CustomViewCallback,
                ) = modeControllers.onShowCustomView(view, callback)

                override fun onHideCustomView() = modeControllers.onHideCustomView()

                override fun onReceivedIcon(
                    view: WebView,
                    icon: Bitmap?,
                ) = modeControllers.onReceivedIcon(view.url, icon)

                override fun onConsoleMessage(consoleMessage: ConsoleMessage): Boolean = modeControllers.onConsoleMessage(consoleMessage)

                override fun onReceivedTitle(
                    view: WebView,
                    title: String?,
                ) {
                    val received = modeControllers.onReceivedTitle(view.url, title)
                    val url = view.url?.takeIf { modeControllers.shouldRecordHistory(miniAppSession, it) }?.let(BrowserUrl::normalize) ?: return
                    BrowserStorage.refreshHistoryTitle(this@BrowserActivity, url, received)
                }
            }
        webView.setDownloadListener { url, userAgent, contentDisposition, mimeType, contentLength ->
            onBrowserDownloadStart(url, userAgent, contentDisposition, mimeType, contentLength)
        }
    }

    internal fun loadTestPage() {
        val html =
            resources.openRawResource(R.raw.browser_test_page).bufferedReader().use { it.readText() }
        webView.loadDataWithBaseURL(TEST_PAGE_BASE_URL, html, "text/html", "utf-8", null)
    }

    internal fun loadPage(url: String) {
        modeControllers.invalidateLinkCollect()
        readerMode = false
        errorUrl = null
        webView.clearNativeTextInput()
        if (::findController.isInitialized) findController.onPageLoad()
        webView.loadUrl(BrowserUrl.normalize(url) ?: url)
    }

    /** Keypad error page for a failed load; see BrowserRenderRecoveryController. */
    internal fun showErrorPage(
        url: String,
        title: String,
        detail: String,
    ) = renderRecovery.showErrorPage(url, title, detail)

    /** Center softkey on the error page: reload the failed address. */
    private fun retryErrorPage() {
        errorUrl?.let { loadPage(it) }
    }

    /**
     * A file link was tapped (WEB-01). Non-downloadable URLs are
     * refused, and a second download while one is running is refused
     * too — one download at a time keeps the progress bar and the
     * Back-to-cancel rule unambiguous on a keypad. Otherwise Joe
     * confirms the filename (with its size when the server states
     * one) before anything is fetched.
     */
    private fun onBrowserDownloadStart(
        url: String,
        userAgent: String,
        contentDisposition: String?,
        mimeType: String?,
        contentLength: Long,
    ) {
        if (!BrowserDownload.isDownloadable(url)) {
            StatusMessageDispatcher.showStatus(
                this,
                "Unsupported link type",
                isError = true,
            )
            return
        }
        if (downloadController.isDownloading) {
            StatusMessageDispatcher.showStatus(
                this,
                getString(R.string.browser_download_busy),
                isError = true,
            )
            return
        }
        val filename = BrowserDownload.filenameFor(url, contentDisposition, mimeType)
        val sizeLabel =
            if (contentLength > 0) " (${StorageManager.formatStorageSize(contentLength)})" else ""
        val options =
            listOf(
                MenuOption(1, getString(R.string.browser_download)) {
                    startBrowserDownload(url, userAgent, filename, contentLength)
                },
                MenuOption(2, "Cancel") {},
            )
        OptionsMenuDialog(
            this,
            getString(R.string.browser_download_confirm, filename + sizeLabel),
            options,
        ).show()
    }

    /**
     * Runs the download off the UI thread (Joe-reported 1.0.7 bug
     * (c) froze the app on a main-thread download — never again):
     * the resumable downloader streams with Range resume into the
     * public Downloads folder (or the SD card's, per the storage
     * switch), progress lands in the title bar, and Back cancels
     * via [downloadCancelled]. The partial file is kept on cancel,
     * failure and short streams alike, so the next tap resumes it.
     */
    internal fun resolveDownloadDirectory(): File = resolveBrowserDownloadDirectory(this)

    internal fun resolveLinkRoutingMode(): LinkRoutingMode = ExternalLinkLauncher.resolveLinkRoutingMode(this)

    private fun startBrowserDownload(
        url: String,
        userAgent: String,
        filename: String,
        contentLength: Long,
    ) {
        val selectedSd =
            intent?.getBooleanExtra(EXTRA_SD_DOWNLOADS_SELECTED, false) == true ||
                StorageManager.getRequestedStorageType(this) == com.teleflip.app.storage.StorageLocationType.SD_CARD
        if (!selectedSd && !BrowserDownloadPermission.ensure(this)) return
        downloadController.attach(browserDownloadCallbacks(this, modeControllers))
        downloadController.start(this, url, userAgent, filename, contentLength, selectedSd)
    }

    /**
     * The current page as a bookmarkable/history URL, or null for a blank
     * URL, the blank page, or the test page — none is ever bookmarked
     * or recorded.
     */
    private fun currentPageUrl(): String? {
        val normalized = webView.url?.let { BrowserUrl.normalize(it) } ?: return null
        if (normalized == TEST_PAGE_BASE_URL || normalized == "about:blank") return null
        return normalized
    }

    private fun recordHistory(url: String) {
        val normalized = BrowserUrl.normalize(url) ?: return
        if (normalized.startsWith(TEST_PAGE_BASE_URL)) return
        BrowserStorage.addHistory(this, BrowserEntry(normalized, currentTitle))
    }

    private fun goFromAddressBar() {
        inputEngine?.commitCurrentChar()
        val url = BrowserUrl.normalize(addressBar.text, BrowserStorage.getSearchEngine(this))
        if (url == null) {
            StatusMessageDispatcher.showStatus(
                this,
                getString(R.string.browser_enter_address),
                isError = true,
            )
            return
        }
        loadPage(url)
        focusWebView()
    }

    internal fun focusWebView() {
        webView.requestFocus()
        if (canObserveDom()) resumeBrowserDomObserver(webView)
        updateSoftkeys()
    }

    private fun focusAddressBar() {
        if (miniAppSession) return
        modeControllers.invalidateLinkCollect()
        if (webView.settings.javaScriptEnabled) pauseBrowserDomObserver(webView)
        addressBar.editText.requestFocus()
        updateSoftkeys()
    }

    private fun canObserveDom(): Boolean =
        ::webView.isInitialized &&
            ::lightModeController.isInitialized &&
            shouldObserveBrowserDom(
                javaScriptEnabled = webView.settings.javaScriptEnabled,
                lightModeOn = lightModeController.isLightMode(),
                readerModeOn = readerMode,
                mode = controller.mode,
                activityResumed = activityResumed,
                addressBarHasFocus = ::addressBar.isInitialized && addressBar.editText.hasFocus(),
            )

    private fun handleBrowserKey(
        keyCode: Int,
        isInitialDown: Boolean,
    ): Boolean =
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
            -> if (controller.mode == BrowserMode.NATIVE_FOCUS) false else handleDpadKey(keyCode, isInitialDown)
            KeyEvent.KEYCODE_STAR ->
                if (KeypadShortcutPolicy.isEnabled(this)) {
                    toggleLinkMode()
                    true
                } else {
                    false
                }
            KeyEvent.KEYCODE_1, KeyEvent.KEYCODE_2, KeyEvent.KEYCODE_3,
            KeyEvent.KEYCODE_4, KeyEvent.KEYCODE_5, KeyEvent.KEYCODE_6,
            KeyEvent.KEYCODE_7, KeyEvent.KEYCODE_8, KeyEvent.KEYCODE_9,
            KeyEvent.KEYCODE_0, KeyEvent.KEYCODE_POUND,
            -> if (KeypadShortcutPolicy.isEnabled(this)) handleNumberKey(keyCode) else false
            else -> false
        }

    private fun handleDpadKey(
        keyCode: Int,
        isInitialDown: Boolean,
    ): Boolean {
        if (controller.mode == BrowserMode.LINK_JUMP) {
            dpadToSpatialDirection(keyCode)?.let(linkStepper::stepSpatialLink)
        } else {
            scrollController.handleDpadScroll(keyCode, focusAddressBarAtTop = isInitialDown)
        }
        return true
    }

    private fun handleNumberKey(keyCode: Int): Boolean {
        // 0 and # jump to the page edges in every mode; links are numbered from 1.
        if (keyCode == KeyEvent.KEYCODE_0 || keyCode == KeyEvent.KEYCODE_POUND) return modeControllers.jumpToPageEdge(keyCode == KeyEvent.KEYCODE_0)
        if (controller.mode == BrowserMode.LINK_JUMP) {
            linkStepper.jumpToLink(keyCode - KeyEvent.KEYCODE_1 + 1)
            return true
        }
        when (keyCode) {
            KeyEvent.KEYCODE_1 -> zoomController.zoomOut()
            KeyEvent.KEYCODE_3 -> zoomController.zoomIn()
            KeyEvent.KEYCODE_5 -> toggleReaderMode()
            KeyEvent.KEYCODE_7 -> lightModeController.toggle()
            KeyEvent.KEYCODE_4 -> findController.previous()
            KeyEvent.KEYCODE_6 -> findController.next()
            KeyEvent.KEYCODE_9 -> findController.clear()
            KeyEvent.KEYCODE_2 -> scrollController.scrollPage(up = true)
            KeyEvent.KEYCODE_8 -> scrollController.scrollPage(up = false)
        }
        return true
    }

    private fun toggleLinkMode() {
        if (lightModeController.handleLightModeLinkToggle(controller)) return updateSoftkeys()
        if (controller.mode != BrowserMode.SCROLL) {
            modeControllers.invalidateLinkCollect()
            controller.toggleMode()
            webView.clearNativeTextInput()
            if (webView.settings.javaScriptEnabled) pauseBrowserDomObserver(webView)
            BrowserFocusIndexer.highlight(webView, CLEAR_HIGHLIGHT_INDEX)
            announce(getString(R.string.browser_scroll_mode))
            updateSoftkeys()
            return
        }
        val token = modeControllers.beginLinkCollect()
        BrowserFocusIndexer.install(webView)
        BrowserFocusIndexer.collect(webView) { count ->
            if (isFinishing || isDestroyed || !modeControllers.isLinkCollectCurrent(token)) return@collect
            if ((::addressBar.isInitialized && addressBar.editText.hasFocus()) || controller.mode != BrowserMode.SCROLL) {
                return@collect
            }
            controller.onPageLoaded(count)
            val after = controller.toggleMode()
            if (after == BrowserMode.SCROLL) {
                StatusMessageDispatcher.showStatus(this, getString(R.string.browser_no_links))
                return@collect
            }
            if (canObserveDom()) startBrowserDomObserver(webView)
            linkStepper.highlightInitialLink()
            updateSoftkeys()
        }
    }

    internal fun toggleReaderMode() {
        if (!lightModeController.readerModeAllowed(readerMode)) return
        modeControllers.invalidateLinkCollect()
        if (readerMode) {
            readerMode = false
            webView.reload()
            announce(getString(R.string.browser_reader_off))
        } else {
            readerMode = true
            controller.forceScrollMode()
            if (webView.settings.javaScriptEnabled) pauseBrowserDomObserver(webView)
            BrowserFocusIndexer.enableReaderMode(webView)
            controller.onPageLoaded(0)
            announce(getString(R.string.browser_reader_on))
        }
        updateSoftkeys()
    }

    private fun announceLinkPosition(index: Int) {
        announce(getString(R.string.browser_link_position, index + 1, controller.linkCount))
    }

    private fun announce(message: String) {
        StatusMessageDispatcher.showStatus(this, message)
    }

    private fun handleBack() {
        when {
            // Fullscreen video: Back shrinks it before
            // anything else, never navigates the page away.
            modeControllers.exitFullscreenForBack() -> Unit
            // A download is running: first Back cancels it (the
            // partial is kept, so the next tap resumes); a second
            // Back while the cancel is winding down leaves the page
            // as usual — the controller drops its UI callbacks on destroy.
            downloadController.cancel() -> {
                StatusMessageDispatcher.showStatus(this, getString(R.string.browser_download_cancelling))
            }
            ::addressBar.isInitialized && addressBar.editText.hasFocus() -> focusWebView()
            ::webView.isInitialized && BrowserLightModeInputRouting.exitNativeTextInput(webView, ::updateSoftkeys) -> Unit
            ::miniAppBridge.isInitialized && miniAppBridge.handleBack() -> Unit
            // A page is still loading: first Back stops the
            // load and keeps what arrived; a second goes back.
            ::modeControllers.isInitialized && modeControllers.stopLoadingForBack() -> Unit
            ::webView.isInitialized && webView.canGoBack() -> webView.goBack()
            else -> closeBrowserForBack(miniAppSession, ::miniAppBridge.isInitialized, { miniAppBridge.requestUserClose() }, ::finish)
        }
    }

    internal fun updateSoftkeys() {
        if (!::softkeyManager.isInitialized) return
        // Fullscreen video: Restart / Play-or-Pause / Back match MediaViewerDialog.
        if (::modeControllers.isInitialized && modeControllers.isFullscreen) {
            modeControllers.bindFullscreenSoftkeys(softkeyManager, ::handleBack)
            return
        }
        if (::addressBar.isInitialized && addressBar.editText.hasFocus()) {
            bindAddressBarSoftkeys(
                softkeyManager,
                addressBar,
                inputEngine,
                ::showBrowserMenu,
                ::goFromAddressBar,
                ::handleBack,
                ::updateSoftkeys,
            )
            return
        }
        val mainButton = if (::miniAppBridge.isInitialized) miniAppBridge.mainButtonSoftkey() else null
        val (center, onCenter) =
            when {
                errorUrl != null -> "Retry" to { retryErrorPage() }
                controller.mode != BrowserMode.SCROLL ->
                    "Open" to { lightModeController.activateLink(controller.mode, linkStepper::clickCurrentLink) }
                ::findController.isInitialized && findController.isActive -> "Next" to { findController.next() }
                mainButton != null -> mainButton
                else -> "" to null
            }
        softkeyManager.update(
            left = "Menu",
            center = center,
            right = "Back",
            onLeft = { showBrowserMenu() },
            onCenter = onCenter,
            onRight = { handleBack() },
        )
    }

    private fun showBrowserMenu() {
        inputEngine?.commitCurrentChar()
        BrowserMenuCoordinator(
            activity = this,
            miniAppSession = miniAppSession,
            miniAppBridge = if (::miniAppBridge.isInitialized) miniAppBridge else null,
            modeControllers = modeControllers,
            lightModeController = lightModeController,
            findController = findController,
            zoomController = zoomController,
            callbacks =
                BrowserMenuCallbacks(
                    currentPageUrl = ::currentPageUrl,
                    currentTitle = { currentTitle },
                    onReload = { if (errorUrl != null) retryErrorPage() else webView.reload() },
                    onShowBookmarks = ::showBookmarks,
                    onShowHistory = ::showHistory,
                    onClose = {
                        if (miniAppSession && ::miniAppBridge.isInitialized) miniAppBridge.requestUserClose() else finish()
                    },
                    onEditAddress = { focusAddressBarForEdit(addressBar, webView) },
                    onToggleReaderMode = ::toggleReaderMode,
                    onToggleLinkMode = ::toggleLinkMode,
                ),
        ).showRootMenu()
    }

    private fun showBookmarks() {
        val entries = BrowserStorage.getBookmarks(this)
        if (entries.isEmpty()) {
            StatusMessageDispatcher.showStatus(this, getString(R.string.browser_bookmarks_empty))
            return
        }
        val options =
            entries
                .mapIndexed { index, entry ->
                    MenuOption(index + 1, entry.title.ifBlank { entry.url }) { loadPage(entry.url) }
                }.toMutableList()
        options.add(
            MenuOption(options.size + 1, "✖ Remove a bookmark") {
                showRemoveBookmarkPicker()
            },
        )
        OptionsMenuDialog(this, getString(R.string.browser_bookmarks_title), options).show()
    }

    private fun showRemoveBookmarkPicker() {
        val entries = BrowserStorage.getBookmarks(this)
        if (entries.isEmpty()) {
            StatusMessageDispatcher.showStatus(this, getString(R.string.browser_bookmarks_empty))
            return
        }
        val options =
            entries.mapIndexed { index, entry ->
                MenuOption(index + 1, entry.title.ifBlank { entry.url }) {
                    BrowserStorage.removeBookmark(this, entry.url)
                    StatusMessageDispatcher.showStatus(this, getString(R.string.browser_bookmark_removed))
                    showBookmarks()
                }
            }
        OptionsMenuDialog(this, getString(R.string.browser_remove_bookmark_title), options).show()
    }

    private fun showHistory() {
        val entries = BrowserStorage.getHistory(this)
        if (entries.isEmpty()) {
            StatusMessageDispatcher.showStatus(this, getString(R.string.browser_history_empty))
            return
        }
        val options =
            entries
                .mapIndexed { index, entry ->
                    MenuOption(index + 1, entry.title.ifBlank { entry.url }) { loadPage(entry.url) }
                }.toMutableList()
        options.add(
            MenuOption(options.size + 1, "🗑 Clear history") {
                confirmClearHistory()
            },
        )
        OptionsMenuDialog(this, getString(R.string.browser_history_title), options).show()
    }

    private fun confirmClearHistory() {
        val options =
            listOf(
                MenuOption(1, "Cancel") {},
                MenuOption(2, "Confirm") {
                    BrowserStorage.clearHistory(this)
                    StatusMessageDispatcher.showStatus(this, getString(R.string.browser_history_cleared))
                },
            )
        OptionsMenuDialog(this, getString(R.string.browser_clear_history_confirm), options).show()
    }

    internal val detachWebViewControllers: (Boolean) -> Unit = { closingActivity ->
        if (::miniAppBridge.isInitialized) miniAppBridge.detach(closingActivity = closingActivity)
        domObserverBridge?.detach()
        domObserverBridge = null
        fileChooserController.destroy()
        if (::modeControllers.isInitialized) modeControllers.destroy()
    }

    companion object {
        const val EXTRA_URL = "com.teleflip.app.browser.EXTRA_URL"
        const val EXTRA_MINI_APP = "com.teleflip.app.browser.EXTRA_MINI_APP"
        const val EXTRA_MINI_APP_CHAT_ID = "com.teleflip.app.browser.EXTRA_MINI_APP_CHAT_ID"
        const val EXTRA_MINI_APP_BOT_USER_ID = "com.teleflip.app.browser.EXTRA_MINI_APP_BOT_USER_ID"
        const val EXTRA_MINI_APP_LAUNCH_ID = "com.teleflip.app.browser.EXTRA_MINI_APP_LAUNCH_ID"
        const val EXTRA_MINI_APP_BUTTON_TEXT = "com.teleflip.app.browser.EXTRA_MINI_APP_BUTTON_TEXT"
        const val EXTRA_MINI_APP_SOURCE = "com.teleflip.app.browser.EXTRA_MINI_APP_SOURCE"
        const val EXTRA_THEME_PALETTE_ID = "com.teleflip.app.browser.EXTRA_THEME_PALETTE_ID"
        const val EXTRA_FONT_SIZE_OPTION_ID = "com.teleflip.app.browser.EXTRA_FONT_SIZE_OPTION_ID"
        const val EXTRA_SD_DOWNLOADS_SELECTED = "sd_downloads_selected"
        const val EXTRA_LINK_ROUTING_MODE = "com.teleflip.app.browser.EXTRA_LINK_ROUTING_MODE"

        /**
         * Device capability check: is there a System WebView package to host?
         * Needs no Context — the call itself is the check — but callers pass
         * the result in (see LinkRouter) so the decision stays testable.
         */
        fun isWebViewAvailable(): Boolean =
            try {
                WebView.getCurrentWebViewPackage() != null
            } catch (e: RuntimeException) {
                false
            }

        internal const val TEST_PAGE_BASE_URL = "https://example.test/"
        private const val CLEAR_HIGHLIGHT_INDEX = -1
    }
}

private fun dispatchAddressBarKey(
    event: KeyEvent,
    inputEngine: KeypadInputEngine?,
    onGo: () -> Unit,
    onFocusWebView: () -> Unit,
): Boolean {
    val keyCode = event.keyCode
    if (inputEngine?.handleKeyEvent(keyCode, event) == true) return true
    val isDownOrUp = event.action == KeyEvent.ACTION_DOWN || event.action == KeyEvent.ACTION_UP
    if (isAddressBarShortcutKey(keyCode) && isDownOrUp) {
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            handleAddressBarShortcut(keyCode, onGo, onFocusWebView)
        }
        return true
    }
    return false
}

private fun closeBrowserForBack(
    miniAppSession: Boolean,
    hasMiniAppBridge: Boolean,
    requestUserClose: () -> Unit,
    finish: () -> Unit,
) {
    if (miniAppSession && hasMiniAppBridge) requestUserClose() else finish()
}

private fun isAddressBarShortcutKey(keyCode: Int): Boolean =
    keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
        keyCode == KeyEvent.KEYCODE_ENTER ||
        keyCode == KeyEvent.KEYCODE_DPAD_DOWN

private fun handleAddressBarShortcut(
    keyCode: Int,
    onGo: () -> Unit,
    onFocusWebView: () -> Unit,
) {
    when (keyCode) {
        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> onGo()
        KeyEvent.KEYCODE_DPAD_DOWN -> onFocusWebView()
    }
}

private fun dispatchPageKey(
    event: KeyEvent,
    mode: BrowserMode,
    nativeTextInputActive: Boolean,
    hasModeControllers: Boolean,
    modeControllers: () -> BrowserModeControllers,
    shortcutsEnabled: Boolean,
    handleBrowserKey: (Int, Boolean) -> Boolean,
): Boolean {
    val isDownOrUp = event.action == KeyEvent.ACTION_DOWN || event.action == KeyEvent.ACTION_UP
    val isFullscreen = hasModeControllers && modeControllers().isFullscreen
    if (!isDownOrUp || !isBrowserOwnedKey(event.keyCode, mode, nativeTextInputActive, isFullscreen, shortcutsEnabled)) return false
    if (hasModeControllers) {
        val isInitialDown = event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0
        val shouldDispatch = shouldDispatchBrowserKey(event, event.keyCode, mode)
        modeControllers().dispatchBrowserKey(event.keyCode, event.action == KeyEvent.ACTION_DOWN, event.repeatCount, shouldDispatch) {
            handleBrowserKey(event.keyCode, isInitialDown)
        }
    }
    return true
}

internal fun isBrowserOwnedKey(
    keyCode: Int,
    mode: BrowserMode,
    nativeTextInputActive: Boolean = false,
    isFullscreen: Boolean = false,
    shortcutsEnabled: Boolean = true,
): Boolean =
    when (keyCode) {
        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
        KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
        -> isFullscreen || mode != BrowserMode.NATIVE_FOCUS
        KeyEvent.KEYCODE_STAR -> shortcutsEnabled && !nativeTextInputActive
        KeyEvent.KEYCODE_1, KeyEvent.KEYCODE_2,
        KeyEvent.KEYCODE_3, KeyEvent.KEYCODE_4, KeyEvent.KEYCODE_5,
        KeyEvent.KEYCODE_6, KeyEvent.KEYCODE_7, KeyEvent.KEYCODE_8,
        KeyEvent.KEYCODE_9, KeyEvent.KEYCODE_0, KeyEvent.KEYCODE_POUND,
        -> shortcutsEnabled && (isFullscreen || !(mode == BrowserMode.NATIVE_FOCUS && nativeTextInputActive))
        else -> false
    }

private fun shouldDispatchBrowserKey(
    event: KeyEvent,
    keyCode: Int,
    mode: BrowserMode,
): Boolean = event.action == KeyEvent.ACTION_DOWN && (event.repeatCount == 0 || allowsBrowserKeyRepeat(keyCode, mode))

private fun allowsBrowserKeyRepeat(
    keyCode: Int,
    mode: BrowserMode,
): Boolean =
    when (keyCode) {
        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
        KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
        -> mode != BrowserMode.NATIVE_FOCUS
        KeyEvent.KEYCODE_2, KeyEvent.KEYCODE_8 -> mode != BrowserMode.LINK_JUMP
        else -> false
    }

private fun dpadToSpatialDirection(keyCode: Int): SpatialDirection? =
    when (keyCode) {
        KeyEvent.KEYCODE_DPAD_UP -> SpatialDirection.UP
        KeyEvent.KEYCODE_DPAD_DOWN -> SpatialDirection.DOWN
        KeyEvent.KEYCODE_DPAD_LEFT -> SpatialDirection.LEFT
        KeyEvent.KEYCODE_DPAD_RIGHT -> SpatialDirection.RIGHT
        else -> null
    }

private fun hideAddressBarForMiniApp(addressBar: LabeledInputView) {
    addressBar.visibility = View.GONE
    addressBar.isFocusable = false
    addressBar.editText.isFocusable = false
}

internal fun readMiniAppLaunchSession(intent: Intent?): MiniAppPolicy.LaunchSession =
    MiniAppPolicy.LaunchSession(
        url = intent?.getStringExtra(BrowserActivity.EXTRA_URL).orEmpty(),
        chatId = intent?.getLongExtra(BrowserActivity.EXTRA_MINI_APP_CHAT_ID, 0L) ?: 0L,
        botUserId = intent?.getLongExtra(BrowserActivity.EXTRA_MINI_APP_BOT_USER_ID, 0L) ?: 0L,
        launchId = intent?.getLongExtra(BrowserActivity.EXTRA_MINI_APP_LAUNCH_ID, 0L) ?: 0L,
        buttonText = intent?.getStringExtra(BrowserActivity.EXTRA_MINI_APP_BUTTON_TEXT).orEmpty(),
        source = MiniAppPolicy.LaunchSource.fromNameOrDefault(intent?.getStringExtra(BrowserActivity.EXTRA_MINI_APP_SOURCE)),
    )

private fun createMiniAppBridge(
    activity: BrowserActivity,
    webView: BrowserWebView,
    miniAppSession: Boolean,
    onSoftkeysChanged: () -> Unit,
): MiniAppBridgeController {
    val ipcSession =
        if (miniAppSession) {
            MiniAppIpcSession(readMiniAppLaunchSession(activity.intent), MiniAppBridgeClient(activity.applicationContext))
        } else {
            null
        }
    return MiniAppBridgeController(
        activity = activity,
        webView = webView,
        miniAppSession = miniAppSession,
        onSoftkeysChanged = onSoftkeysChanged,
        ipcSession = ipcSession,
    )
}

private fun focusAddressBarForEdit(
    addressBar: LabeledInputView,
    webView: WebView,
) {
    if (webView.settings.javaScriptEnabled) pauseBrowserDomObserver(webView)
    addressBar.text = webView.url ?: ""
    addressBar.editText.setSelection(addressBar.text.length)
    addressBar.editText.requestFocus()
}

private fun createDomObserverBridge(
    activity: BrowserActivity,
    controller: DpadWebViewController,
    webView: WebView,
    isObserverIgnored: () -> Boolean,
    onSoftkeysChanged: () -> Unit,
    onObserverReindexed: (Int, Int) -> Unit,
): BrowserDomObserverBridge =
    BrowserDomObserverBridge(webView) { count, preservedIndex ->
        if (applyReactiveDomCount(activity, controller, webView, isObserverIgnored(), count, preservedIndex, onSoftkeysChanged)) {
            onObserverReindexed(count, preservedIndex)
        }
    }.also { it.attach() }

internal fun applyReactiveDomCount(
    activity: BrowserActivity,
    controller: DpadWebViewController,
    webView: WebView,
    observerIgnored: Boolean,
    count: Int,
    preservedIndex: Int = -1,
    onSoftkeysChanged: () -> Unit,
): Boolean {
    if (activity.isFinishing || activity.isDestroyed) return false
    if (observerIgnored || controller.mode != BrowserMode.LINK_JUMP) return false
    val updatedIndex = controller.onDomReindexed(count, preservedIndex)
    if (controller.mode == BrowserMode.LINK_JUMP && updatedIndex >= 0) {
        if (preservedIndex < 0 || updatedIndex != preservedIndex) {
            BrowserFocusIndexer.highlight(webView, updatedIndex, scrollIntoView = false)
        }
    } else if (count == 0) {
        if (webView.settings.javaScriptEnabled) pauseBrowserDomObserver(webView)
        BrowserFocusIndexer.highlight(webView, -1, scrollIntoView = false)
        onSoftkeysChanged()
    }
    return true
}

private fun resolveBrowserDownloadDirectory(activity: BrowserActivity): File {
    val requested = StorageManager.getRequestedStorageType(activity)
    val selected =
        if (activity.intent?.getBooleanExtra(BrowserActivity.EXTRA_SD_DOWNLOADS_SELECTED, false) == true) {
            com.teleflip.app.storage.StorageLocationType.SD_CARD
        } else {
            requested
        }
    // An arbitrary or stale absolute File extra can point into phone app-private storage.
    return StorageManager.getDownloadDirectoryForType(activity, selected)
}

private fun browserDownloadCallbacks(
    activity: BrowserActivity,
    modeControllers: BrowserModeControllers,
): BrowserDownloadController.Callbacks =
    object : BrowserDownloadController.Callbacks {
        override fun onProgress(
            fileName: String,
            progress: UpdateDownloadProgress,
        ) {
            if (activity.isDestroyed || activity.isFinishing) return
            val label = DownloadProgressFormatter.formatDownloadLabel(progress.downloadedBytes, progress.totalBytes)
            modeControllers.onDownloadProgress(activity.getString(R.string.browser_download_progress, fileName, label))
        }

        override fun onComplete(
            fileName: String,
            result: UpdateDownloadResult,
            stagedOnSd: Boolean,
        ) {
            modeControllers.onDownloadComplete()
            if (activity.isDestroyed || activity.isFinishing) return
            if (stagedOnSd && result is UpdateDownloadResult.Cancelled) {
                StatusMessageDispatcher.showStatus(activity, "SD download cancelled. Tap again to restart.")
            } else if (stagedOnSd && result is UpdateDownloadResult.Incomplete) {
                StatusMessageDispatcher.showStatus(activity, "SD download incomplete. Tap again to restart.", isError = true)
            } else {
                showBrowserDownloadResult(activity, fileName, result)
            }
        }
    }

private fun showBrowserDownloadResult(
    context: Context,
    fileName: String,
    result: UpdateDownloadResult,
) {
    when (result) {
        is UpdateDownloadResult.Success ->
            StatusMessageDispatcher.showStatus(context, context.getString(R.string.browser_download_done, fileName))
        UpdateDownloadResult.Cancelled ->
            StatusMessageDispatcher.showStatus(context, context.getString(R.string.browser_download_cancelled))
        is UpdateDownloadResult.Incomplete ->
            StatusMessageDispatcher.showStatus(context, context.getString(R.string.browser_download_incomplete), isError = true)
        is UpdateDownloadResult.Failed ->
            StatusMessageDispatcher.showStatus(context, result.reason, isError = true)
    }
}
