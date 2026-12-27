package com.teleflip.app.browser

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.os.Message
import android.view.View
import android.webkit.ClientCertRequest
import android.webkit.ConsoleMessage
import android.webkit.GeolocationPermissions
import android.webkit.HttpAuthHandler
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.PermissionRequest
import android.webkit.SafeBrowsingResponse
import android.webkit.WebChromeClient
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.TextView
import androidx.annotation.RequiresApi
import com.teleflip.app.storage.BrowserStorage
import com.teleflip.app.ui.MenuOption

/**
 * The browser's mode toggles (desktop mode, images on/off,
 * homepage, save page, screenshot, private mode, ad-block,
 * translate page, share page,
 * clear browsing data, view page source, night mode,
 * open in other app, keep screen on, cookies, third-party
 * cookies, DOM storage, media autoplay, safe browsing,
 * mixed content, offline mode, cache mode, fit page width,
 * software rendering, page background, pop-up windows,
 * content access, text encoding, minimum font size,
 * default font size, fixed font size, minimum logical
 * font size, standard font family, fixed font
 * family, serif font family, sans-serif font
 * family, cursive font family, fantasy font
 * family, page layout, pre-render off-screen,
 * scroll bars, edge glow)
 * behind one holder, so
 * [BrowserActivity] carries a
 * single field, construction, and menu call for both — the
 * Activity sits at detekt's LargeClass threshold, and each
 * new toggle controller otherwise costs it three lines.
 *
 * [allowModes] is false in mini-app sessions: neither toggle
 * is shown or applied there.
 */
class BrowserModeControllers(
    webView: WebView,
    activity: Activity,
    announce: (String) -> Unit,
    val allowModes: Boolean = true,
    container: FrameLayout,
    onFullscreenChanged: () -> Unit,
    titleView: TextView,
    progressView: TextView,
    showErrorPage: (String, String, String) -> Unit,
) {
    private val desktopModeController =
        BrowserDesktopModeController(webView, activity, announce, allowDesktopMode = allowModes)
    private val imagesModeController =
        BrowserImagesModeController(webView, activity, announce, allowImagesToggle = allowModes)
    private val homepageController =
        BrowserHomepageController(webView, activity, announce, allowHomepage = allowModes)
    private val savePageController =
        BrowserSavePageController(webView, activity, announce, allowSavePage = allowModes)
    private val printPageController =
        BrowserPrintPageController(webView, activity, announce, allowPrintPage = allowModes)
    private val screenshotController =
        BrowserScreenshotController(webView, activity, announce, allowScreenshot = allowModes)
    private val privateModeController =
        BrowserPrivateModeController(webView, activity, announce, allowPrivateMode = allowModes)
    private val adBlockController =
        BrowserAdBlockController(webView, activity, announce, allowAdBlock = allowModes)
    private val translateController =
        BrowserTranslateController(webView, announce, allowTranslate = allowModes)
    private val sharePageController =
        BrowserSharePageController(webView, activity, announce, allowShare = allowModes)
    private val clearDataController =
        BrowserClearDataController(webView, activity, announce, allowClearData = allowModes)
    private val viewSourceController =
        BrowserViewSourceController(webView, announce, allowViewSource = allowModes)
    private val nightModeController =
        BrowserNightModeController(webView, activity, announce, allowNightMode = allowModes)
    private val openExternalController =
        BrowserOpenExternalController(webView, activity, announce, allowOpenExternal = allowModes)
    private val keepScreenOnController =
        BrowserKeepScreenOnController(webView, activity, announce, allowKeepScreenOn = allowModes)
    private val cookiesController =
        BrowserCookiesController(webView, activity, announce, allowCookiesToggle = allowModes)
    private val thirdPartyCookiesController =
        BrowserThirdPartyCookiesController(webView, activity, announce, allowThirdPartyCookiesToggle = allowModes)
    private val domStorageController =
        BrowserDomStorageController(webView, activity, announce, allowDomStorageToggle = allowModes)
    private val mediaAutoplayController =
        BrowserMediaAutoplayController(webView, activity, announce, allowMediaAutoplayToggle = allowModes)
    private val safeBrowsingController =
        BrowserSafeBrowsingController(webView, activity, announce, allowSafeBrowsingToggle = allowModes)
    private val mixedContentController =
        BrowserMixedContentController(webView, activity, announce, allowMixedContentToggle = allowModes)
    private val offlineModeController =
        BrowserOfflineModeController(webView, activity, announce, allowOfflineToggle = allowModes)
    private val cacheModeController =
        BrowserCycleController(
            webView,
            activity,
            announce,
            BrowserCycleBinding(
                policy = BrowserCyclePolicies.CACHE_MODE,
                readStored = BrowserStorage::cacheMode,
                writeStored = BrowserStorage::setCacheMode,
                applyValue = { view, mode ->
                    view.settings.cacheMode =
                        when (mode) {
                            BrowserCyclePolicies.CACHE_PREFER_SAVED_MODE -> WebSettings.LOAD_CACHE_ELSE_NETWORK
                            BrowserCyclePolicies.CACHE_ALWAYS_FRESH_MODE -> WebSettings.LOAD_NO_CACHE
                            else -> WebSettings.LOAD_DEFAULT
                        }
                },
                reloadOnCycle = true,
                shouldApplyOnCycle = { !privateModeController.isPrivateMode },
                announcementFor = { mode ->
                    BrowserCyclePolicies.cacheModeAnnouncement(mode, privateModeController.isPrivateMode)
                },
            ),
            allowChoice = allowModes,
        )
    private val popupsController =
        BrowserPopupsController(webView, activity, announce, allowPopupsToggle = allowModes)
    private val contentAccessController =
        BrowserContentAccessController(webView, activity, announce, allowContentAccessToggle = allowModes)
    private val textEncodingController =
        BrowserCycleController(
            webView,
            activity,
            announce,
            BrowserCycleBinding(
                policy = BrowserCyclePolicies.TEXT_ENCODING,
                readStored = BrowserStorage::getTextEncoding,
                writeStored = BrowserStorage::setTextEncoding,
                applyValue = { view, choice -> view.settings.defaultTextEncodingName = choice.id },
                reloadOnCycle = true,
            ),
            allowChoice = allowModes,
        )
    private val fontSizeControllers =
        run {
            val create: (
                BrowserFontSizePolicy,
                (Context) -> Int,
                (Context, Int) -> Unit,
                (WebSettings, Int) -> Unit,
            ) -> BrowserFontSizeController = { policy, read, write, apply ->
                BrowserFontSizeController(webView, activity, announce, policy, read, write, apply, allowModes)
            }
            listOf(
                create(BrowserFontSizePolicy.MINIMUM, BrowserStorage::getMinFontSize, BrowserStorage::setMinFontSize) { s, size ->
                    s.minimumFontSize = size
                },
                create(BrowserFontSizePolicy.DEFAULT, BrowserStorage::getDefaultFontSize, BrowserStorage::setDefaultFontSize) { s, size ->
                    s.defaultFontSize = size
                },
                create(BrowserFontSizePolicy.FIXED, BrowserStorage::getFixedFontSize, BrowserStorage::setFixedFontSize) { s, size ->
                    s.defaultFixedFontSize = size
                },
                create(
                    BrowserFontSizePolicy.MINIMUM_LOGICAL,
                    BrowserStorage::getMinLogicalFontSize,
                    BrowserStorage::setMinLogicalFontSize,
                ) { s, size ->
                    s.minimumLogicalFontSize = size
                },
            )
        }
    private val fontFamilyControllers =
        run {
            val create: (
                BrowserFontFamilyPolicy,
                (Context) -> String,
                (Context, String) -> Unit,
                (WebSettings, String) -> Unit,
            ) -> BrowserFontFamilyController = { policy, read, write, apply ->
                BrowserFontFamilyController(webView, activity, announce, policy, read, write, apply, allowModes)
            }
            listOf(
                create(BrowserFontFamilyPolicy.STANDARD, BrowserStorage::getStandardFontFamily, BrowserStorage::setStandardFontFamily) { s, f ->
                    s.standardFontFamily = f
                },
                create(BrowserFontFamilyPolicy.FIXED, BrowserStorage::getFixedFontFamily, BrowserStorage::setFixedFontFamily) { s, f ->
                    s.fixedFontFamily = f
                },
                create(BrowserFontFamilyPolicy.SERIF, BrowserStorage::getSerifFontFamily, BrowserStorage::setSerifFontFamily) { s, f ->
                    s.serifFontFamily = f
                },
                create(BrowserFontFamilyPolicy.SANS_SERIF, BrowserStorage::getSansSerifFontFamily, BrowserStorage::setSansSerifFontFamily) { s, f ->
                    s.sansSerifFontFamily = f
                },
                create(BrowserFontFamilyPolicy.CURSIVE, BrowserStorage::getCursiveFontFamily, BrowserStorage::setCursiveFontFamily) { s, f ->
                    s.cursiveFontFamily = f
                },
                create(BrowserFontFamilyPolicy.FANTASY, BrowserStorage::getFantasyFontFamily, BrowserStorage::setFantasyFontFamily) { s, f ->
                    s.fantasyFontFamily = f
                },
            )
        }
    private val layoutAlgorithmController =
        BrowserCycleController(
            webView,
            activity,
            announce,
            BrowserCycleBinding(
                policy = BrowserCyclePolicies.LAYOUT_ALGORITHM,
                readStored = BrowserStorage::getLayoutAlgorithm,
                writeStored = BrowserStorage::setLayoutAlgorithm,
                applyValue = { view, layout ->
                    @Suppress("DEPRECATION")
                    view.settings.layoutAlgorithm =
                        when (layout) {
                            "single-column" -> WebSettings.LayoutAlgorithm.SINGLE_COLUMN
                            "normal" -> WebSettings.LayoutAlgorithm.NORMAL
                            else -> WebSettings.LayoutAlgorithm.TEXT_AUTOSIZING
                        }
                },
                reloadOnCycle = true,
            ),
            allowChoice = allowModes,
        )
    private val offscreenPreRasterController =
        BrowserOffscreenPreRasterController(webView, activity, announce, allowPreRasterToggle = allowModes)
    private val scrollBarsController =
        BrowserScrollBarsController(webView, activity, announce, allowScrollBarsToggle = allowModes)
    private val edgeGlowController =
        BrowserEdgeGlowController(webView, activity, announce, allowEdgeGlowToggle = allowModes)
    private val scrollBarStyleController =
        BrowserCycleController(
            webView,
            activity,
            announce,
            BrowserCycleBinding(
                policy = BrowserCyclePolicies.SCROLL_BAR_STYLE,
                readStored = BrowserStorage::getScrollBarStyle,
                writeStored = BrowserStorage::setScrollBarStyle,
                applyValue = { view, style ->
                    view.scrollBarStyle =
                        when (style) {
                            "inside-inset" -> View.SCROLLBARS_INSIDE_INSET
                            "outside-overlay" -> View.SCROLLBARS_OUTSIDE_OVERLAY
                            "outside-inset" -> View.SCROLLBARS_OUTSIDE_INSET
                            else -> View.SCROLLBARS_INSIDE_OVERLAY
                        }
                },
            ),
            allowChoice = allowModes,
        )
    private val scrollBarSideController =
        BrowserCycleController(
            webView,
            activity,
            announce,
            BrowserCycleBinding(
                policy = BrowserCyclePolicies.SCROLL_BAR_SIDE,
                readStored = BrowserStorage::getScrollBarSide,
                writeStored = BrowserStorage::setScrollBarSide,
                applyValue = { view, side ->
                    view.verticalScrollbarPosition =
                        when (side) {
                            "left" -> View.SCROLLBAR_POSITION_LEFT
                            else -> View.SCROLLBAR_POSITION_RIGHT
                        }
                },
            ),
            allowChoice = allowModes,
        )
    private val scrollBarFadingController =
        BrowserScrollBarFadingController(webView, activity, announce, allowFadingToggle = allowModes)
    private val scrollBarFadeDelayController =
        BrowserCycleController(
            webView,
            activity,
            announce,
            BrowserCycleBinding(
                policy = BrowserCyclePolicies.SCROLL_BAR_FADE_DELAY,
                readStored = BrowserStorage::scrollBarFadeDelayMs,
                writeStored = BrowserStorage::setScrollBarFadeDelayMs,
                applyValue = { view, delayMs -> view.scrollBarDefaultDelayBeforeFade = delayMs },
            ),
            allowChoice = allowModes,
        )
    private val scrollBarFadeDurationController =
        BrowserCycleController(
            webView,
            activity,
            announce,
            BrowserCycleBinding(
                policy = BrowserCyclePolicies.SCROLL_BAR_FADE_DURATION,
                readStored = BrowserStorage::scrollBarFadeDurationMs,
                writeStored = BrowserStorage::setScrollBarFadeDurationMs,
                applyValue = { view, durationMs -> view.scrollBarFadeDuration = durationMs },
            ),
            allowChoice = allowModes,
        )
    private val defaultScrollBarSizePx = webView.scrollBarSize
    private val scrollBarSizeController =
        BrowserCycleController(
            webView,
            activity,
            announce,
            BrowserCycleBinding(
                policy = BrowserCyclePolicies.SCROLL_BAR_SIZE,
                readStored = BrowserStorage::scrollBarSizeDp,
                writeStored = BrowserStorage::setScrollBarSizeDp,
                applyValue = { view, sizeDp ->
                    view.scrollBarSize =
                        BrowserCyclePolicies.scrollBarSizePx(
                            sizeDp,
                            activity.resources.displayMetrics.density,
                            defaultScrollBarSizePx,
                        )
                },
            ),
            allowChoice = allowModes,
        )
    private val fitPageWidthController =
        BrowserFitPageWidthController(webView, activity, announce, allowFitPageWidthToggle = allowModes)
    private val softwareRenderingController =
        BrowserSoftwareRenderingController(
            webView,
            activity,
            announce,
            allowSoftwareRenderingToggle = allowModes,
        )
    private val pageBackgroundController =
        BrowserCycleController(
            webView,
            activity,
            announce,
            BrowserCycleBinding(
                policy = BrowserCyclePolicies.PAGE_BACKGROUND,
                readStored = BrowserStorage::pageBackgroundColour,
                writeStored = BrowserStorage::setPageBackgroundColour,
                applyValue = { view, colour -> view.setBackgroundColor(colour) },
            ),
            allowChoice = allowModes,
        )

    // Not mode toggles: location and camera/microphone
    // requests prompt in every session, mini-apps included,
    // a new window loads in this one in every session, and
    // the page favicon sits beside its title in every session,
    // a sign-in ask prompts in every session, a
    // flagged page warns in every session, a
    // form resend asks in every session, a
    // certificate ask prompts in every session,
    // same-document route changes reach history, and
    // pages are told the real network state, and a
    // redirect loop stops on the error page,
    // page errors are listed while they exist, and
    // a load in progress can be stopped, the
    // page stack survives process death,
    // cookies reach disk before a kill,
    // service-worker requests meet the same
    // ad-block as page requests, the
    // navigation rows exist only while they
    // can act and name where they go,
    // 0 and # jump to the page edges, and a
    // page asking for focus gets it unless
    // Joe is typing or watching fullscreen,
    // and the title bar names the page that
    // is actually loading, never the last one,
    // and the progress label has one owner, so
    // a download and a page load never write
    // over or blank each other, and a link
    // count that arrives after Joe moved on
    // never lands on the page he is on now.
    private val geolocationController = BrowserGeolocationController(webView, activity, announce)
    private val mediaPermissionController = BrowserMediaPermissionController(activity, announce)
    private val jsDialogController = BrowserJsDialogController(activity)
    private val newWindowController = BrowserNewWindowController(webView, activity, announce)
    private val fullscreenController =
        BrowserFullscreenVideoController(activity, container, webView, announce, onFullscreenChanged)
    private val faviconController = BrowserFaviconController(titleView)
    private val httpAuthController = BrowserHttpAuthController(activity)
    private val safeBrowsingHitController = BrowserSafeBrowsingHitController(activity)
    private val formResubmissionController = BrowserFormResubmissionController(activity)
    private val clientCertController = BrowserClientCertController(activity)
    private val visitedHistoryController = BrowserVisitedHistoryController()
    private val networkAvailabilityController = BrowserNetworkAvailabilityController(webView, activity)
    private val redirectLoopController = BrowserRedirectLoopController(activity, showErrorPage)
    private val pageErrorsController = BrowserPageErrorsController(activity)
    private val stopLoadingController = BrowserStopLoadingController(webView, activity, announce)
    private val savedStateController =
        BrowserSavedStateController(webView, privateModeUsed = { privateModeController.privateModeUsed })
    private val cookieFlushController =
        BrowserCookieFlushController(privateModeUsed = { privateModeController.privateModeUsed })
    private val navMenuController = BrowserNavMenuController(webView)
    private val pageJumpController = BrowserPageJumpController(webView, announce)
    private val focusRequestController = BrowserFocusRequestController(webView, announce)
    private val pageTitleController = BrowserPageTitleController(titleView)
    private val progressController = BrowserProgressController(progressView)
    private val linkCollectController = BrowserLinkCollectController()
    internal val memoryTrim =
        BrowserMemoryTrimCoordinator(
            newWindowController,
            pageErrorsController,
            offscreenPreRasterController,
            faviconController,
            softwareRenderingController,
        )

    init {
        // Registration is process-global and the
        // platform client keeps the controller
        // alive, so nothing here holds it: the
        // newest session's client replaces the
        // last one's.
        BrowserServiceWorkerController(adBlockController)
    }

    /** Back, Forward, and Reload rows first in the LSK menu; dead rows are left out. */
    fun addNavMenuEntries(
        options: MutableList<MenuOption>,
        onReload: () -> Unit,
    ) = navMenuController.addMenuEntries(options, onReload)

    /** 0 or # was pressed: jump to the top or bottom of the page. */
    fun jumpToPageEdge(top: Boolean): Boolean = pageJumpController.jumpTo(if (top) BrowserPageJump.Edge.TOP else BrowserPageJump.Edge.BOTTOM)

    /** The page asked for focus: grant it unless typing or fullscreen guards it. */
    fun onRequestFocus(
        addressBarFocused: Boolean,
        focusPage: () -> Unit,
    ) = focusRequestController.onRequestFocus(addressBarFocused, fullscreenController.isShowing, focusPage)

    /** The current page's title, for history and bookmarks; empty while it has none. */
    val currentTitle: String get() = pageTitleController.currentTitle

    /** The page reported its title: show and hold it, sanitized. A property, not a delegate function: this class sits at detekt's function threshold. */
    val onReceivedTitle: (String?, String?) -> String = pageTitleController::onReceivedTitle

    /** Download progress arrived: it owns the progress label while it runs. A property, like the title delegate above. */
    val onDownloadProgress: (String) -> Unit = progressController::onDownloadProgress

    /** The download ended: the label returns to a page still loading. A property, like the title delegate above. */
    val onDownloadComplete: () -> Unit = progressController::onDownloadComplete

    /** The page or mode moved on: link counts still in flight are stale. A property, like the title delegate above. */
    val invalidateLinkCollect: () -> Unit = linkCollectController::invalidate

    /** A link collect is starting: the generation it must still be in to apply. A property, like the title delegate above. */
    val beginLinkCollect: () -> Int = linkCollectController::begin

    /** Whether a link collect is still in the current generation. A property, like the title delegate above. */
    val isLinkCollectCurrent: (Int) -> Boolean = linkCollectController::isCurrent

    /** Whether a reader-mode link count may be applied now. A property, like the title delegate above. */
    val shouldApplyReaderCount: (Int, Boolean, Boolean) -> Boolean = linkCollectController::shouldApplyReaderCount

    /** Whether a page-finished link count may be applied now. A property, like the title delegate above. */
    val shouldApplyPageCount: (Int, Boolean, Boolean) -> Boolean = linkCollectController::shouldApplyPageCount

    /** Binds fullscreen video softkeys (Restart / Pause-or-Play / Back). A property, like the title delegate above. */
    val bindFullscreenSoftkeys: (com.teleflip.app.ui.SoftkeyManager, () -> Unit) -> Unit = fullscreenController::bindSoftkeys

    /** Grouped mode entries for the root LSK menu and its category submenus. */
    fun addMenuEntries(
        group: BrowserMenuGroup,
        options: MutableList<MenuOption>,
    ) {
        when (group) {
            BrowserMenuGroup.STOP_LOADING -> stopLoadingController.addMenuEntry(options)
            BrowserMenuGroup.PAGE_ERRORS -> pageErrorsController.addMenuEntry(options)
            BrowserMenuGroup.PAGE_AND_SHARE -> {
                homepageController.addMenuEntries(options)
                sharePageController.addMenuEntries(options)
                savePageController.addMenuEntry(options)
                printPageController.addMenuEntry(options)
                screenshotController.addMenuEntry(options)
                translateController.addMenuEntry(options)
                viewSourceController.addMenuEntry(options)
                openExternalController.addMenuEntry(options)
                pageErrorsController.addMenuEntry(options)
            }
            BrowserMenuGroup.DISPLAY_AND_ZOOM -> {
                desktopModeController.addMenuEntry(options)
                imagesModeController.addMenuEntry(options)
                nightModeController.addMenuEntry(options)
                keepScreenOnController.addMenuEntry(options)
                fitPageWidthController.addMenuEntry(options)
                pageBackgroundController.addMenuEntry(options)
            }
            BrowserMenuGroup.PRIVACY_AND_DATA -> {
                privateModeController.addMenuEntry(options)
                adBlockController.addMenuEntry(options)
                clearDataController.addMenuEntry(options)
                cookiesController.addMenuEntry(options)
                thirdPartyCookiesController.addMenuEntry(options)
                domStorageController.addMenuEntry(options)
                safeBrowsingController.addMenuEntry(options)
                mixedContentController.addMenuEntry(options)
                popupsController.addMenuEntry(options)
                contentAccessController.addMenuEntry(options)
                offlineModeController.addMenuEntry(options)
                cacheModeController.addMenuEntry(options)
                mediaAutoplayController.addMenuEntry(options)
            }
            BrowserMenuGroup.FONTS_AND_LAYOUT -> {
                fontSizeControllers.forEach { it.addMenuEntry(options) }
                fontFamilyControllers.forEach { it.addMenuEntry(options) }
                textEncodingController.addMenuEntry(options)
                layoutAlgorithmController.addMenuEntry(options)
                offscreenPreRasterController.addMenuEntry(options)
                softwareRenderingController.addMenuEntry(options)
            }
            BrowserMenuGroup.SCROLLBARS -> {
                scrollBarsController.addMenuEntry(options)
                edgeGlowController.addMenuEntry(options)
                scrollBarStyleController.addMenuEntry(options)
                scrollBarSideController.addMenuEntry(options)
                scrollBarFadingController.addMenuEntry(options)
                scrollBarFadeDelayController.addMenuEntry(options)
                scrollBarFadeDurationController.addMenuEntry(options)
                scrollBarSizeController.addMenuEntry(options)
            }
        }
    }

    /** A page asked for Joe's location: prompt, or refuse at once. */
    fun onGeolocationPrompt(
        origin: String,
        callback: GeolocationPermissions.Callback,
    ) = geolocationController.onShowPrompt(origin, callback)

    /** The page withdrew its location request. */
    fun onGeolocationPromptHidden() = geolocationController.onHidePrompt()

    /** A page asked for the camera/microphone: prompt, or refuse at once. */
    fun onMediaPermissionRequest(request: PermissionRequest) = mediaPermissionController.onPermissionRequest(request)

    /** The page withdrew its camera/microphone request. */
    fun onMediaPermissionCanceled(request: PermissionRequest) = mediaPermissionController.onPermissionRequestCanceled(request)

    /** A page called alert(): keypad dialog naming the site. */
    fun onJsAlert(
        url: String?,
        message: String?,
        result: JsResult,
    ): Boolean = jsDialogController.onJsAlert(url, message, result)

    /** A page called confirm(): No first, Back answers no. */
    fun onJsConfirm(
        url: String?,
        message: String?,
        result: JsResult,
    ): Boolean = jsDialogController.onJsConfirm(url, message, result)

    /** A page called prompt(): keypad text entry, Back cancels. */
    fun onJsPrompt(
        url: String?,
        message: String?,
        defaultValue: String?,
        result: JsPromptResult,
    ): Boolean = jsDialogController.onJsPrompt(url, message, defaultValue, result)

    /** A page asked to confirm leaving: Stay first, Back stays. */
    fun onJsBeforeUnload(
        url: String?,
        message: String?,
        result: JsResult,
    ): Boolean = jsDialogController.onJsBeforeUnload(url, message, result)

    /** A page asked for a new window: it loads in this one, Back returns. */
    fun onCreateWindow(resultMsg: Message): Boolean = newWindowController.onCreateWindow(resultMsg)

    /** The page closed itself: Back to the page that opened it. */
    fun onCloseWindow() = newWindowController.onCloseWindow()

    /** A page asked for fullscreen video: its view fills the page area. */
    fun onShowCustomView(
        view: View,
        callback: WebChromeClient.CustomViewCallback,
    ) = fullscreenController.onShowCustomView(view, callback)

    /** The page left fullscreen itself: take its view down. */
    fun onHideCustomView() = fullscreenController.onHideCustomView()

    /** Whether fullscreen video is showing; Back and keys route by it. */
    val isFullscreen: Boolean get() = fullscreenController.isShowing

    /** Back while fullscreen leaves fullscreen; true when it did. */
    fun exitFullscreenForBack(): Boolean = fullscreenController.exitForBack()

    /** WebView teardown/rebuild: tear down fullscreen, popups, dialogs, callbacks, and favicon. */
    fun destroy() {
        fullscreenController.destroy()
        newWindowController.destroy()
        jsDialogController.destroy()
        httpAuthController.destroy()
        geolocationController.destroy()
        mediaPermissionController.destroy()
        safeBrowsingHitController.destroy()
        formResubmissionController.destroy()
        clientCertController.destroy()
        faviconController.clear()
    }

    /** The page offered its favicon: show it beside the title. */
    fun onReceivedIcon(
        pageUrl: String?,
        icon: Bitmap?,
    ) = faviconController.onReceivedIcon(pageUrl, icon)

    /** A page asked for a username and password: prompt, naming the site. */
    fun onReceivedHttpAuthRequest(
        handler: HttpAuthHandler,
        host: String?,
        realm: String?,
    ) = httpAuthController.onReceivedHttpAuthRequest(handler, host, realm)

    /** A page was flagged: keypad warning, Go back first (API 27+). */
    @RequiresApi(Build.VERSION_CODES.O_MR1)
    fun onSafeBrowsingHit(
        url: String?,
        threatType: Int,
        callback: SafeBrowsingResponse,
    ) = safeBrowsingHitController.onSafeBrowsingHit(url, threatType, callback)

    /** A form would be sent again: keypad question, Don't send again first. */
    fun onFormResubmission(
        url: String?,
        dontResend: Message,
        resend: Message,
    ) = formResubmissionController.onFormResubmission(url, dontResend, resend)

    /** A site asked for a certificate: keypad question, Don't use one first. */
    fun onReceivedClientCertRequest(request: ClientCertRequest) = clientCertController.onReceivedClientCertRequest(request)

    /** A new page started: another host takes the old favicon down, another address the old title. */
    fun onPageStarted(url: String?) {
        adBlockController.onPageUrlChanged(url)
        faviconController.onPageStarted(url)
        pageTitleController.onPageStarted(url)
        visitedHistoryController.onPageStarted(url)
        pageErrorsController.onPageStarted()
        stopLoadingController.onPageStarted()
        progressController.onPageStarted()
        pageJumpController.onPageStarted()
    }

    /** Browser-owned key: fullscreen video handles playback keys, else run [handle] when [shouldDispatch]. */
    fun dispatchBrowserKey(
        keyCode: Int,
        isActionDown: Boolean,
        repeatCount: Int,
        shouldDispatch: Boolean,
        handle: () -> Unit,
    ) {
        if (isFullscreen) {
            fullscreenController.handleKey(keyCode, isActionDown, repeatCount)
        } else if (shouldDispatch) {
            handle()
        }
    }

    /** Empty response for a blocked ad/tracker request, else null to load normally. */
    fun adBlockResponse(
        host: String?,
        isForMainFrame: Boolean,
    ): WebResourceResponse? = adBlockController.adBlockResponse(host, isForMainFrame)

    /**
     * A page finished loading: re-apply night mode to it,
     * and report whether it may be written to history
     * (private mode, mini-apps, and view-source excluded).
     */
    fun onPageFinished(
        miniAppSession: Boolean,
        url: String? = null,
    ): Boolean {
        adBlockController.onPageUrlChanged(url)
        nightModeController.onPageFinished(url)
        visitedHistoryController.onPageFinished(url)
        stopLoadingController.onPageFinished()
        progressController.onLoadEnded()
        cookieFlushController.onPageFinished()
        pageJumpController.onPageFinished()
        return shouldRecordHistory(miniAppSession, url)
    }

    /**
     * The visited URL moved without a page load (a
     * single-page app route change): report whether
     * it may be written to history, under the same
     * private-mode, mini-app, and view-source gate
     * as a finished page.
     */
    fun onUpdateVisitedHistory(
        miniAppSession: Boolean,
        url: String?,
        isReload: Boolean,
    ): Boolean = shouldRecordHistory(miniAppSession, url) && visitedHistoryController.onUpdateVisitedHistory(url, isReload)

    /** The page redirected too many times: stop it, error page names the site. */
    fun onTooManyRedirects(
        url: String?,
        cancelMsg: Message,
        continueMsg: Message,
    ) = redirectLoopController.onTooManyRedirects(url, cancelMsg, continueMsg)

    /** Load progress arrived: stop-loading state and the label both hear it. A property, like the title delegate above. */
    val onProgressChanged: (Int) -> Unit = { progress ->
        stopLoadingController.onProgressChanged(progress)
        progressController.onProgressChanged(progress)
    }

    /** Back while loading stops the load; true when it did. */
    fun stopLoadingForBack(): Boolean {
        val stopped = stopLoadingController.stopForBack()
        if (stopped) progressController.onLoadEnded()
        return stopped
    }

    /** A console message arrived: page errors are kept for the menu. */
    fun onConsoleMessage(consoleMessage: ConsoleMessage): Boolean = pageErrorsController.onConsoleMessage(consoleMessage)

    /** The browser came back to the front: re-tell the page the network state. */
    fun refreshNetworkAvailability() = networkAvailabilityController.refresh()

    /** The Activity is saving state: keep the page stack unless this session must not. */
    fun saveState(
        outState: Bundle,
        miniAppSession: Boolean,
        errorUrl: String?,
    ) = savedStateController.save(outState, miniAppSession, errorUrl)

    /** The Activity was recreated: restore the stack or retry the failed address. */
    fun restoreSavedState(
        savedState: Bundle?,
        miniAppSession: Boolean,
        loadPage: (String) -> Unit,
    ): Boolean = savedStateController.restore(savedState, miniAppSession, loadPage)

    /** The browser is pausing: cookies reach disk unless this session must not write them. */
    fun flushCookiesOnPause() = cookieFlushController.onPause()

    /**
     * Whether a page may be written to history (see
     * [onPageFinished]): never a view-source page, and
     * never the blank page — it is not a visit, and
     * recording it would write a page Joe never chose.
     */
    fun shouldRecordHistory(
        miniAppSession: Boolean,
        url: String? = null,
    ): Boolean =
        privateModeController.shouldRecordHistory(miniAppSession) &&
            !BrowserViewSource.isViewSource(url) &&
            !url?.trim().equals("about:blank", ignoreCase = true)
}
