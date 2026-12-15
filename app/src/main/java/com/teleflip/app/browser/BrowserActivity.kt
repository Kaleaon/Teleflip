package com.teleflip.app.browser

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.net.http.SslError
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.doAfterTextChanged
import com.teleflip.app.R
import com.teleflip.app.input.InputMode
import com.teleflip.app.input.KeypadInputEngine
import com.teleflip.app.storage.BrowserStorage
import com.teleflip.app.storage.StorageManager
import com.teleflip.app.telegram.DownloadProgressFormatter
import com.teleflip.app.ui.EdgeToEdge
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

class BrowserActivity : AppCompatActivity() {
    private lateinit var webViewContainer: FrameLayout
    private lateinit var webView: WebView
    private lateinit var addressBar: LabeledInputView
    private lateinit var tvTitle: TextView
    private lateinit var tvProgress: TextView
    private lateinit var softkeyManager: SoftkeyManager

    private var inputEngine: KeypadInputEngine? = null
    private val controller = DpadWebViewController()
    private lateinit var linkStepper: BrowserLinkStepper
    private lateinit var zoomController: BrowserZoomController
    private lateinit var findController: BrowserFindController
    private lateinit var lightModeController: BrowserLightModeController
    private lateinit var modeControllers: BrowserModeControllers
    private var readerMode = false
    private var currentTitle = ""
    private var linkCollectToken = 0

    /**
     * Address whose load failed and is showing the error page, or
     * null on a live page. Center retries this address; a fresh
     * load clears it.
     */
    private var errorUrl: String? = null

    /**
     * Last address whose renderer died, and how many times in a
     * row without a page finishing in between. Drives the
     * one-automatic-reload loop guard in
     * [BrowserRenderProcessRecovery]; a finished page clears both.
     */
    private var renderFailureUrl: String? = null
    private var renderFailureCount = 0

    private val downloadController = BrowserDownloadController()
    private var systemFontScale: Float = 1.0f

    // Font-size setting (parity B6): same wrap as MainActivity so
    // browser chrome follows the chosen size; pages keep their zoom.
    override fun attachBaseContext(newBase: Context) {
        systemFontScale = newBase.resources.configuration.fontScale
        super.attachBaseContext(FontSizeApplier.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Stored theme BEFORE super.onCreate(), or the window keeps
        // the manifest theme (1.1.0 scope, Joe-reported 1.0.7 bug (f)).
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

        setupWebView()
        setupAddressBar()

        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    handleBack()
                }
            },
        )

        val startUrl = intent.getStringExtra(EXTRA_URL)
        if (!startUrl.isNullOrBlank()) {
            loadPage(startUrl)
        } else {
            loadTestPage()
        }
        webView.requestFocus()
        updateSoftkeys()
    }

    override fun onPause() {
        if (::webView.isInitialized) {
            BrowserWebViewLifecycle.onPause(webView)
        }
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        if (::webView.isInitialized) {
            BrowserWebViewLifecycle.onResume(webView)
        }
        inputEngine?.timeoutMs = KeypadInputEngine.readTimeoutMs(this)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (::webView.isInitialized) {
            BrowserWebViewLifecycle.onTrimMemory(webView, level)
        }
    }

    override fun onDestroy() {
        val appContext = applicationContext
        // Stop the download thread promptly and drop UI callbacks; the
        // partial file is kept so the next tap of the same link resumes it.
        linkCollectToken++
        val downloadStillRunning =
            downloadController.detachAndCancel {
                BrowserProcessTerminator.onDownloadIdleAfterDestroy(appContext)
            }
        if (::webView.isInitialized) {
            BrowserWebViewLifecycle.destroy(webViewContainer, webView)
        }
        super.onDestroy()
        BrowserProcessTerminator.onActivityDestroyed(appContext, hasActiveDownload = downloadStillRunning)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val keyCode = event.keyCode
        if (::softkeyManager.isInitialized && softkeyManager.handleKeyEvent(keyCode, event)) return true

        val isDownOrUp = event.action == KeyEvent.ACTION_DOWN || event.action == KeyEvent.ACTION_UP
        val isInitialDown = event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0

        if (::addressBar.isInitialized && addressBar.editText.hasFocus()) {
            if (inputEngine?.handleKeyEvent(keyCode, event) == true) return true
            if (isAddressBarShortcutKey(keyCode) && isDownOrUp) {
                if (isInitialDown) handleAddressBarShortcut(keyCode, ::goFromAddressBar, ::focusWebView)
                return true
            }
            return super.dispatchKeyEvent(event)
        }

        if (isBrowserOwnedKey(keyCode, controller.mode) && isDownOrUp) {
            if (isInitialDown) handleBrowserKey(keyCode)
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    private fun setupWebView() {
        webView = WebView(this)
        linkStepper = BrowserLinkStepper(controller, webView, ::announceLinkPosition, BrowserFormController(this, webView, ::focusWebView))
        zoomController = BrowserZoomController(webView, this, ::announce)
        findController = BrowserFindController(webView, this, ::announce, ::updateSoftkeys)
        lightModeController =
            BrowserLightModeController(webView, this, ::announce, forceJavaScript = miniAppSession) {
                linkCollectToken++
                readerMode = false
                controller.forceScrollMode()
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
        modeControllers = BrowserModeControllers(webView, this, ::announce, allowModes = !miniAppSession)
        zoomController.restoreZoom()
        webView.isFocusable = true
        webView.isFocusableInTouchMode = true

        webView.webViewClient =
            object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    view: WebView,
                    request: WebResourceRequest,
                ): Boolean {
                    // WEB-02: only http/https load in-page; tel:/mailto:/sms:/tg: go to the OS.
                    val url = request.url.toString()
                    return when (BrowserUrlPolicy.actionFor(url)) {
                        BrowserUrlPolicy.UrlAction.LOAD_IN_WEBVIEW -> {
                            view.loadUrl(url)
                            true
                        }
                        BrowserUrlPolicy.UrlAction.OPEN_EXTERNALLY -> {
                            openExternally(url)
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
                ): WebResourceResponse? = modeControllers.adBlockResponse(request.url.toString(), view.url, request.isForMainFrame)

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
                        errorDetailFor(error.errorCode),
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

                override fun onPageFinished(
                    view: WebView,
                    url: String,
                ) {
                    // Error page finishes under the failed URL: not history.
                    if (url == errorUrl) return
                    errorUrl = null
                    // A finished page clears the renderer-death
                    // loop guard: the next death is a new incident.
                    renderFailureUrl = null
                    renderFailureCount = 0
                    linkCollectToken++
                    lightModeController.onPageFinished(controller, ::updateSoftkeys)
                    if (modeControllers.onPageFinished(miniAppSession, url)) recordHistory(url)
                }

                override fun onRenderProcessGone(
                    view: WebView,
                    detail: RenderProcessGoneDetail,
                ): Boolean {
                    // Returning false here crashes the whole app;
                    // recovery always handles it instead.
                    handleRenderProcessGone(view, detail.didCrash())
                    return true
                }
            }
        webView.webChromeClient =
            object : WebChromeClient() {
                override fun onProgressChanged(
                    view: WebView,
                    newProgress: Int,
                ) {
                    tvProgress.text = if (newProgress < 100) "$newProgress%" else ""
                }

                override fun onReceivedTitle(
                    view: WebView,
                    title: String?,
                ) {
                    currentTitle = title ?: ""
                    tvTitle.text = currentTitle
                    val url = view.url?.takeIf { modeControllers.shouldRecordHistory(miniAppSession, it) }?.let(BrowserUrl::normalize) ?: return
                    BrowserStorage.refreshHistoryTitle(this@BrowserActivity, url, currentTitle)
                }
            }
        webView.setDownloadListener { url, userAgent, contentDisposition, mimeType, contentLength ->
            onBrowserDownloadStart(url, userAgent, contentDisposition, mimeType, contentLength)
        }
    }

    private fun setupAddressBar() {
        inputEngine = createAddressBarEngine(this, addressBar, ::updateSoftkeys)
    }

    private fun loadTestPage() {
        val html =
            resources.openRawResource(R.raw.browser_test_page).bufferedReader().use { it.readText() }
        webView.loadDataWithBaseURL(TEST_PAGE_BASE_URL, html, "text/html", "utf-8", null)
    }

    private fun loadPage(url: String) {
        linkCollectToken++
        readerMode = false
        currentTitle = ""
        errorUrl = null
        if (::findController.isInitialized) findController.onPageLoad()
        webView.loadUrl(BrowserUrl.normalize(url) ?: url)
    }

    /**
     * Replaces the failed load with the keypad-friendly error page
     * (WEB-01) and arms the Retry softkey: Center reloads the
     * address that failed, Back leaves for the previous page, and
     * the failed load is never written to history.
     */
    private fun showErrorPage(
        url: String,
        title: String,
        detail: String,
    ) {
        errorUrl = url
        tvTitle.text = title
        val html = BrowserErrorPage.htmlFor(url, title, detail, getString(R.string.browser_error_retry_hint))
        webView.loadDataWithBaseURL(url, html, "text/html", "utf-8", null)
        updateSoftkeys()
    }

    /**
     * The renderer process died — crashed, or killed by the system
     * to reclaim memory on this low-memory phone. Unhandled, the
     * platform crashes the whole app; handled, the dead WebView
     * (never usable again) is destroyed, a fresh one is built with
     * all its controllers, and [BrowserRenderProcessRecovery]
     * decides what it shows: the page reloaded once, the keypad
     * error page if the same page kills the renderer again before
     * finishing, or the start page when nothing is restorable.
     * The focus zone Joe was in is kept.
     */
    private fun handleRenderProcessGone(
        deadView: WebView,
        didCrash: Boolean,
    ) {
        if (isFinishing || isDestroyed || deadView !== webView) return
        val decision =
            BrowserRenderProcessRecovery.decide(
                currentUrl = deadView.url?.takeIf { it != TEST_PAGE_BASE_URL },
                errorUrl = errorUrl,
                fallbackUrl = intent?.getStringExtra(EXTRA_URL),
                lastFailedUrl = renderFailureUrl,
                consecutiveFailures = renderFailureCount,
            )
        renderFailureUrl = decision.url
        renderFailureCount = decision.failureCount
        val addressBarHadFocus = ::addressBar.isInitialized && addressBar.editText.hasFocus()
        linkCollectToken++
        readerMode = false
        controller.forceScrollMode()
        currentTitle = ""
        tvProgress.text = ""
        BrowserWebViewLifecycle.destroyAfterRenderProcessGone(webViewContainer, deadView)
        setupWebView()
        when (decision.action) {
            BrowserRenderProcessRecovery.Action.RELOAD -> {
                StatusMessageDispatcher.showStatus(
                    this,
                    getString(
                        if (didCrash) {
                            R.string.browser_render_gone_reloading
                        } else {
                            R.string.browser_render_gone_killed_reloading
                        },
                    ),
                )
                loadPage(decision.url.orEmpty())
            }
            BrowserRenderProcessRecovery.Action.SHOW_ERROR ->
                showErrorPage(
                    decision.url.orEmpty(),
                    getString(R.string.browser_render_gone_title),
                    getString(R.string.browser_render_gone_detail),
                )
            BrowserRenderProcessRecovery.Action.START_PAGE -> {
                errorUrl = null
                loadTestPage()
            }
        }
        if (!addressBarHadFocus) webView.requestFocus()
        updateSoftkeys()
    }

    /**
     * Plain-language detail for a load failure (WEB-01): the
     * WebView's error codes are net::ERR_* jargon, so the page
     * names the likeliest cause instead — an unfindable address, a
     * dead connection, or a generic failure.
     */
    private fun errorDetailFor(errorCode: Int): String =
        when (errorCode) {
            WebViewClient.ERROR_HOST_LOOKUP -> getString(R.string.browser_error_host_detail)
            WebViewClient.ERROR_CONNECT, WebViewClient.ERROR_TIMEOUT, WebViewClient.ERROR_IO -> getString(R.string.browser_error_connection_detail)
            else -> getString(R.string.browser_error_load_detail)
        }

    /** Center softkey on the error page: reload the failed address. */
    private fun retryErrorPage() {
        errorUrl?.let { loadPage(it) }
    }

    /**
     * Hands a tel:/mailto:/sms:/tg: link to the OS (WEB-02). Never throws:
     * no app for the scheme is a plain-language status message, not a crash.
     */
    private fun openExternally(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: ActivityNotFoundException) {
            StatusMessageDispatcher.showStatus(this, "No app can open this link", isError = true)
        } catch (_: Exception) {
            StatusMessageDispatcher.showStatus(this, "No app can open this link", isError = true)
        }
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
    internal fun resolveDownloadDirectory(): File {
        val extraPath = intent?.getStringExtra(EXTRA_DOWNLOAD_DIR_PATH)?.takeIf { it.isNotBlank() }
        if (extraPath != null) {
            val dir = File(extraPath)
            if (dir.exists() || dir.mkdirs()) return dir
        }
        return StorageManager.getDownloadDirectory(this)
    }

    private fun startBrowserDownload(
        url: String,
        userAgent: String,
        filename: String,
        contentLength: Long,
    ) {
        if (!BrowserDownloadPermission.ensure(this)) return
        val target = BrowserDownload.resolveTarget(resolveDownloadDirectory(), filename, url, contentLength)
        downloadController.attach(
            object : BrowserDownloadController.Callbacks {
                override fun onProgress(
                    fileName: String,
                    progress: UpdateDownloadProgress,
                ) {
                    if (isDestroyed || isFinishing) return
                    val label = DownloadProgressFormatter.formatDownloadLabel(progress.downloadedBytes, progress.totalBytes)
                    tvProgress.text = getString(R.string.browser_download_progress, fileName, label)
                }

                override fun onComplete(
                    fileName: String,
                    result: UpdateDownloadResult,
                ) {
                    tvProgress.text = ""
                    if (isDestroyed || isFinishing) return
                    showDownloadResult(fileName, result)
                }
            },
        )
        downloadController.start(url, userAgent, target)
    }

    private fun showDownloadResult(
        fileName: String,
        result: UpdateDownloadResult,
    ) {
        when (result) {
            is UpdateDownloadResult.Success ->
                StatusMessageDispatcher.showStatus(this, getString(R.string.browser_download_done, fileName))
            UpdateDownloadResult.Cancelled ->
                StatusMessageDispatcher.showStatus(this, getString(R.string.browser_download_cancelled))
            is UpdateDownloadResult.Incomplete ->
                StatusMessageDispatcher.showStatus(this, getString(R.string.browser_download_incomplete), isError = true)
            is UpdateDownloadResult.Failed ->
                StatusMessageDispatcher.showStatus(this, result.reason, isError = true)
        }
    }

    /**
     * The current page as a bookmarkable/history URL, or null for a blank
     * URL or the test page — neither is ever bookmarked or recorded.
     */
    private fun currentPageUrl(): String? {
        val normalized = webView.url?.let { BrowserUrl.normalize(it) } ?: return null
        if (normalized == TEST_PAGE_BASE_URL) return null
        return normalized
    }

    private fun recordHistory(url: String) {
        val normalized = BrowserUrl.normalize(url) ?: return
        if (normalized == TEST_PAGE_BASE_URL) return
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

    private fun focusWebView() {
        webView.requestFocus()
        updateSoftkeys()
    }

    private fun focusAddressBar() {
        linkCollectToken++
        addressBar.editText.requestFocus()
        updateSoftkeys()
    }

    private fun handleBrowserKey(keyCode: Int): Boolean =
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
            -> if (controller.mode == BrowserMode.NATIVE_FOCUS) false else handleDpadKey(keyCode)
            KeyEvent.KEYCODE_STAR -> {
                toggleLinkMode()
                true
            }
            KeyEvent.KEYCODE_1, KeyEvent.KEYCODE_2, KeyEvent.KEYCODE_3,
            KeyEvent.KEYCODE_4, KeyEvent.KEYCODE_5, KeyEvent.KEYCODE_6,
            KeyEvent.KEYCODE_7, KeyEvent.KEYCODE_8, KeyEvent.KEYCODE_9,
            -> handleNumberKey(keyCode)
            else -> false
        }

    private fun handleDpadKey(keyCode: Int): Boolean {
        val linkJump = controller.mode == BrowserMode.LINK_JUMP
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> {
                if (linkJump) {
                    linkStepper.stepSpatialLink(SpatialDirection.UP)
                } else if (webView.scrollY <= 0) {
                    focusAddressBar()
                } else {
                    webView.scrollBy(0, -pageStep())
                }
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (linkJump) linkStepper.stepSpatialLink(SpatialDirection.DOWN) else webView.scrollBy(0, pageStep())
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                if (linkJump) linkStepper.stepSpatialLink(SpatialDirection.LEFT) else webView.scrollBy(-pageStep(), 0)
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (linkJump) linkStepper.stepSpatialLink(SpatialDirection.RIGHT) else webView.scrollBy(pageStep(), 0)
            }
        }
        return true
    }

    private fun handleNumberKey(keyCode: Int): Boolean {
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
            KeyEvent.KEYCODE_2 -> webView.scrollBy(0, -pageStep())
            KeyEvent.KEYCODE_8 -> webView.scrollBy(0, pageStep())
        }
        return true
    }

    private fun pageStep(): Int = webView.height.coerceAtLeast(1)

    private fun toggleLinkMode() {
        if (lightModeController.handleLightModeLinkToggle(controller)) return updateSoftkeys()
        if (controller.mode != BrowserMode.SCROLL) {
            linkCollectToken++
            controller.toggleMode()
            BrowserFocusIndexer.highlight(webView, CLEAR_HIGHLIGHT_INDEX)
            announce(getString(R.string.browser_scroll_mode))
            updateSoftkeys()
            return
        }
        val token = ++linkCollectToken
        BrowserFocusIndexer.install(webView)
        BrowserFocusIndexer.collect(webView) { count ->
            if (isFinishing || isDestroyed || token != linkCollectToken) return@collect
            if ((::addressBar.isInitialized && addressBar.editText.hasFocus()) || controller.mode != BrowserMode.SCROLL) {
                return@collect
            }
            controller.onPageLoaded(count)
            val after = controller.toggleMode()
            if (after == BrowserMode.SCROLL) {
                StatusMessageDispatcher.showStatus(this, getString(R.string.browser_no_links))
                return@collect
            }
            BrowserFocusIndexer.highlight(webView, controller.currentIndex)
            announceLinkPosition(controller.currentIndex)
            announce(getString(R.string.browser_link_mode))
            updateSoftkeys()
        }
    }

    private fun toggleReaderMode() {
        if (!lightModeController.readerModeAllowed(readerMode)) return
        linkCollectToken++
        if (readerMode) {
            readerMode = false
            webView.reload()
            announce(getString(R.string.browser_reader_off))
        } else {
            readerMode = true
            controller.forceScrollMode()
            BrowserFocusIndexer.enableReaderMode(webView)
            BrowserFocusIndexer.collect(webView) { count ->
                controller.onPageLoaded(count)
                updateSoftkeys()
            }
            announce(getString(R.string.browser_reader_on))
        }
        updateSoftkeys()
    }

    private fun announceLinkPosition(index: Int) {
        announce(getString(R.string.browser_link_position, index + 1, controller.linkCount))
    }

    private fun announce(message: String) {
        (currentFocus ?: webView).announceForAccessibility(message)
    }

    private fun handleBack() {
        when {
            // A download is running: first Back cancels it (the
            // partial is kept, so the next tap resumes); a second
            // Back while the cancel is winding down leaves the page
            // as usual — the controller drops its UI callbacks on destroy.
            downloadController.cancel() -> {
                StatusMessageDispatcher.showStatus(this, getString(R.string.browser_download_cancelling))
            }
            ::addressBar.isInitialized && addressBar.editText.hasFocus() -> focusWebView()
            ::webView.isInitialized && webView.canGoBack() -> webView.goBack()
            else -> finish()
        }
    }

    private fun updateSoftkeys() {
        if (!::softkeyManager.isInitialized) return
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
        val (center, onCenter) =
            when {
                errorUrl != null -> "Retry" to { retryErrorPage() }
                controller.mode != BrowserMode.SCROLL ->
                    "Open" to { lightModeController.activateLink(controller.mode, linkStepper::clickCurrentLink) }
                ::findController.isInitialized && findController.isActive -> "Next" to { findController.next() }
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
        val options = mutableListOf<MenuOption>()
        options.add(
            MenuOption(options.size + 1, "◀ Back") {
                if (webView.canGoBack()) webView.goBack()
            },
        )
        options.add(
            MenuOption(options.size + 1, "▶ Forward") {
                if (webView.canGoForward()) webView.goForward()
            },
        )
        options.add(
            MenuOption(options.size + 1, "↻ Reload") {
                // On the error page Reload retries the failed
                // address — reloading the error HTML would just
                // show the same page again.
                if (errorUrl != null) retryErrorPage() else webView.reload()
            },
        )
        options.add(
            MenuOption(options.size + 1, "📖 Reader mode") {
                toggleReaderMode()
            },
        )
        options.add(
            MenuOption(options.size + 1, "🔗 Toggle link mode") {
                toggleLinkMode()
            },
        )
        lightModeController.addMenuEntry(options)
        findController.addMenuEntry(options)
        zoomController.addMenuEntries(options)
        options.add(
            MenuOption(options.size + 1, "✏️ Edit address") {
                addressBar.text = webView.url ?: ""
                addressBar.editText.setSelection(addressBar.text.length)
                addressBar.editText.requestFocus()
            },
        )
        val pageUrl = currentPageUrl()
        if (pageUrl != null) {
            val bookmarked = BrowserStorage.isBookmarked(this, pageUrl)
            options.add(
                MenuOption(options.size + 1, if (bookmarked) "🔖 Remove bookmark" else "🔖 Add bookmark") {
                    if (bookmarked) {
                        BrowserStorage.removeBookmark(this, pageUrl)
                        StatusMessageDispatcher.showStatus(this, getString(R.string.browser_bookmark_removed))
                    } else {
                        BrowserStorage.addBookmark(this, BrowserEntry(pageUrl, currentTitle))
                        StatusMessageDispatcher.showStatus(this, getString(R.string.browser_bookmark_added))
                    }
                },
            )
        }
        options.add(MenuOption(options.size + 1, "🔎 Search: ${BrowserStorage.getSearchEngine(this).label}") { BrowserSearchEnginePicker.show(this) })
        modeControllers.addMenuEntries(options)
        options.add(
            MenuOption(options.size + 1, "📑 Bookmarks") {
                showBookmarks()
            },
        )
        options.add(
            MenuOption(options.size + 1, "🕘 History") {
                showHistory()
            },
        )
        options.add(
            MenuOption(options.size + 1, "✖ Close") {
                finish()
            },
        )
        OptionsMenuDialog(this, getString(R.string.browser_menu_title), options).show()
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

    companion object {
        const val EXTRA_URL = "com.teleflip.app.browser.EXTRA_URL"
        const val EXTRA_MINI_APP = "com.teleflip.app.browser.EXTRA_MINI_APP"
        const val EXTRA_THEME_PALETTE_ID = "com.teleflip.app.browser.EXTRA_THEME_PALETTE_ID"
        const val EXTRA_FONT_SIZE_OPTION_ID = "com.teleflip.app.browser.EXTRA_FONT_SIZE_OPTION_ID"
        const val EXTRA_DOWNLOAD_DIR_PATH = "com.teleflip.app.browser.EXTRA_DOWNLOAD_DIR_PATH"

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

        private const val TEST_PAGE_BASE_URL = "https://example.test/"
        private const val CLEAR_HIGHLIGHT_INDEX = -1
    }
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

private fun isBrowserOwnedKey(
    keyCode: Int,
    mode: BrowserMode,
): Boolean =
    when (keyCode) {
        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
        KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
        -> mode != BrowserMode.NATIVE_FOCUS
        KeyEvent.KEYCODE_STAR, KeyEvent.KEYCODE_1, KeyEvent.KEYCODE_2,
        KeyEvent.KEYCODE_3, KeyEvent.KEYCODE_4, KeyEvent.KEYCODE_5,
        KeyEvent.KEYCODE_6, KeyEvent.KEYCODE_7, KeyEvent.KEYCODE_8,
        KeyEvent.KEYCODE_9,
        -> true
        else -> false
    }
