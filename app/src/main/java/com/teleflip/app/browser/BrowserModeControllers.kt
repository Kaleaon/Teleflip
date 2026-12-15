package com.teleflip.app.browser

import android.content.Context
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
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
    context: Context,
    announce: (String) -> Unit,
    allowModes: Boolean = true,
) {
    private val desktopModeController =
        BrowserDesktopModeController(webView, context, announce, allowDesktopMode = allowModes)
    private val imagesModeController =
        BrowserImagesModeController(webView, context, announce, allowImagesToggle = allowModes)
    private val homepageController =
        BrowserHomepageController(webView, context, announce, allowHomepage = allowModes)
    private val savePageController =
        BrowserSavePageController(webView, context, announce, allowSavePage = allowModes)
    private val screenshotController =
        BrowserScreenshotController(webView, context, announce, allowScreenshot = allowModes)
    private val privateModeController =
        BrowserPrivateModeController(webView, context, announce, allowPrivateMode = allowModes)
    private val adBlockController =
        BrowserAdBlockController(webView, context, announce, allowAdBlock = allowModes)
    private val translateController =
        BrowserTranslateController(webView, announce, allowTranslate = allowModes)
    private val sharePageController =
        BrowserSharePageController(webView, context, announce, allowShare = allowModes)
    private val clearDataController =
        BrowserClearDataController(webView, context, announce, allowClearData = allowModes)
    private val viewSourceController =
        BrowserViewSourceController(webView, announce, allowViewSource = allowModes)
    private val nightModeController =
        BrowserNightModeController(webView, context, announce, allowNightMode = allowModes)
    private val openExternalController =
        BrowserOpenExternalController(webView, context, announce, allowOpenExternal = allowModes)
    private val keepScreenOnController =
        BrowserKeepScreenOnController(webView, context, announce, allowKeepScreenOn = allowModes)
    private val cookiesController =
        BrowserCookiesController(webView, context, announce, allowCookiesToggle = allowModes)
    private val thirdPartyCookiesController =
        BrowserThirdPartyCookiesController(webView, context, announce, allowThirdPartyCookiesToggle = allowModes)
    private val domStorageController =
        BrowserDomStorageController(webView, context, announce, allowDomStorageToggle = allowModes)
    private val mediaAutoplayController =
        BrowserMediaAutoplayController(webView, context, announce, allowMediaAutoplayToggle = allowModes)
    private val safeBrowsingController =
        BrowserSafeBrowsingController(webView, context, announce, allowSafeBrowsingToggle = allowModes)
    private val mixedContentController =
        BrowserMixedContentController(webView, context, announce, allowMixedContentToggle = allowModes)
    private val offlineModeController =
        BrowserOfflineModeController(webView, context, announce, allowOfflineToggle = allowModes)
    private val cacheModeController =
        BrowserCacheModeController(
            webView,
            context,
            announce,
            isPrivateModeOn = { privateModeController.isPrivateMode },
            allowCacheChoice = allowModes,
        )
    private val popupsController =
        BrowserPopupsController(webView, context, announce, allowPopupsToggle = allowModes)
    private val contentAccessController =
        BrowserContentAccessController(webView, context, announce, allowContentAccessToggle = allowModes)
    private val textEncodingController =
        BrowserTextEncodingController(webView, context, announce, allowEncodingChoice = allowModes)
    private val minFontSizeController =
        BrowserMinFontSizeController(webView, context, announce, allowMinFontChoice = allowModes)
    private val defaultFontSizeController =
        BrowserDefaultFontSizeController(webView, context, announce, allowFontSizeChoice = allowModes)
    private val fixedFontSizeController =
        BrowserFixedFontSizeController(webView, context, announce, allowFixedSizeChoice = allowModes)
    private val minLogicalFontSizeController =
        BrowserMinLogicalFontSizeController(webView, context, announce, allowMinLogicalChoice = allowModes)
    private val standardFontFamilyController =
        BrowserStandardFontFamilyController(webView, context, announce, allowFamilyChoice = allowModes)
    private val fixedFontFamilyController =
        BrowserFixedFontFamilyController(webView, context, announce, allowFamilyChoice = allowModes)
    private val serifFontFamilyController =
        BrowserSerifFontFamilyController(webView, context, announce, allowFamilyChoice = allowModes)
    private val sansSerifFontFamilyController =
        BrowserSansSerifFontFamilyController(webView, context, announce, allowFamilyChoice = allowModes)
    private val cursiveFontFamilyController =
        BrowserCursiveFontFamilyController(webView, context, announce, allowFamilyChoice = allowModes)
    private val fantasyFontFamilyController =
        BrowserFantasyFontFamilyController(webView, context, announce, allowFamilyChoice = allowModes)
    private val layoutAlgorithmController =
        BrowserLayoutAlgorithmController(webView, context, announce, allowLayoutChoice = allowModes)
    private val offscreenPreRasterController =
        BrowserOffscreenPreRasterController(webView, context, announce, allowPreRasterToggle = allowModes)
    private val scrollBarsController =
        BrowserScrollBarsController(webView, context, announce, allowScrollBarsToggle = allowModes)
    private val edgeGlowController =
        BrowserEdgeGlowController(webView, context, announce, allowEdgeGlowToggle = allowModes)
    private val scrollBarStyleController =
        BrowserScrollBarStyleController(webView, context, announce, allowStyleChoice = allowModes)
    private val scrollBarSideController =
        BrowserScrollBarSideController(webView, context, announce, allowSideChoice = allowModes)
    private val scrollBarFadingController =
        BrowserScrollBarFadingController(webView, context, announce, allowFadingToggle = allowModes)
    private val scrollBarFadeDelayController =
        BrowserScrollBarFadeDelayController(webView, context, announce, allowDelayChoice = allowModes)
    private val scrollBarFadeDurationController =
        BrowserScrollBarFadeDurationController(webView, context, announce, allowDurationChoice = allowModes)
    private val scrollBarSizeController =
        BrowserScrollBarSizeController(webView, context, announce, allowSizeChoice = allowModes)
    private val fitPageWidthController =
        BrowserFitPageWidthController(webView, context, announce, allowFitPageWidthToggle = allowModes)
    private val softwareRenderingController =
        BrowserSoftwareRenderingController(
            webView,
            context,
            announce,
            allowSoftwareRenderingToggle = allowModes,
        )
    private val pageBackgroundController =
        BrowserPageBackgroundController(
            webView,
            context,
            announce,
            allowBackgroundChoice = allowModes,
        )

    // Not mode toggles: location and camera/microphone
    // requests prompt in every session, mini-apps included.
    private val geolocationController = BrowserGeolocationController(webView, context, announce)
    private val mediaPermissionController = BrowserMediaPermissionController(context, announce)

    /** All mode entries for the LSK menu, in toggle order. */
    fun addMenuEntries(options: MutableList<MenuOption>) {
        desktopModeController.addMenuEntry(options)
        imagesModeController.addMenuEntry(options)
        homepageController.addMenuEntries(options)
        savePageController.addMenuEntry(options)
        screenshotController.addMenuEntry(options)
        privateModeController.addMenuEntry(options)
        adBlockController.addMenuEntry(options)
        translateController.addMenuEntry(options)
        sharePageController.addMenuEntries(options)
        clearDataController.addMenuEntry(options)
        viewSourceController.addMenuEntry(options)
        nightModeController.addMenuEntry(options)
        openExternalController.addMenuEntry(options)
        keepScreenOnController.addMenuEntry(options)
        cookiesController.addMenuEntry(options)
        thirdPartyCookiesController.addMenuEntry(options)
        domStorageController.addMenuEntry(options)
        mediaAutoplayController.addMenuEntry(options)
        safeBrowsingController.addMenuEntry(options)
        mixedContentController.addMenuEntry(options)
        offlineModeController.addMenuEntry(options)
        cacheModeController.addMenuEntry(options)
        popupsController.addMenuEntry(options)
        contentAccessController.addMenuEntry(options)
        textEncodingController.addMenuEntry(options)
        minFontSizeController.addMenuEntry(options)
        defaultFontSizeController.addMenuEntry(options)
        fixedFontSizeController.addMenuEntry(options)
        minLogicalFontSizeController.addMenuEntry(options)
        standardFontFamilyController.addMenuEntry(options)
        fixedFontFamilyController.addMenuEntry(options)
        serifFontFamilyController.addMenuEntry(options)
        sansSerifFontFamilyController.addMenuEntry(options)
        cursiveFontFamilyController.addMenuEntry(options)
        fantasyFontFamilyController.addMenuEntry(options)
        layoutAlgorithmController.addMenuEntry(options)
        offscreenPreRasterController.addMenuEntry(options)
        scrollBarsController.addMenuEntry(options)
        edgeGlowController.addMenuEntry(options)
        scrollBarStyleController.addMenuEntry(options)
        scrollBarSideController.addMenuEntry(options)
        scrollBarFadingController.addMenuEntry(options)
        scrollBarFadeDelayController.addMenuEntry(options)
        scrollBarFadeDurationController.addMenuEntry(options)
        scrollBarSizeController.addMenuEntry(options)
        fitPageWidthController.addMenuEntry(options)
        softwareRenderingController.addMenuEntry(options)
        pageBackgroundController.addMenuEntry(options)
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

    /** Empty response for a blocked ad/tracker request, else null to load normally. */
    fun adBlockResponse(
        url: String,
        pageUrl: String?,
        isForMainFrame: Boolean,
    ): WebResourceResponse? = adBlockController.adBlockResponse(url, pageUrl, isForMainFrame)

    /**
     * A page finished loading: re-apply night mode to it,
     * and report whether it may be written to history
     * (private mode, mini-apps, and view-source excluded).
     */
    fun onPageFinished(
        miniAppSession: Boolean,
        url: String? = null,
    ): Boolean {
        nightModeController.onPageFinished(url)
        return shouldRecordHistory(miniAppSession, url)
    }

    /** Whether a page may be written to history (see [onPageFinished]). */
    fun shouldRecordHistory(
        miniAppSession: Boolean,
        url: String? = null,
    ): Boolean = privateModeController.shouldRecordHistory(miniAppSession) && !BrowserViewSource.isViewSource(url)
}
