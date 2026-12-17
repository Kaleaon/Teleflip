// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.webkit.WebView

/**
 * Same-origin HTML5 `<video>` bridge for fullscreen playback controls.
 *
 * Resolves the active `<video>` element from `document.fullscreenElement`
 * (or `webkitFullscreenElement`) or its descendant video node, applies the
 * requested playback action, and parses the structured JSON state returned
 * by `WebView.evaluateJavascript` without `org.json` dependencies so pure
 * JVM unit tests run without Robolectric.
 *
 * Cross-origin `<iframe>` embeds cannot be scripted from the host document
 * and return [BridgeResult.NoVideo] cleanly without throwing or trapping focus.
 */
object BrowserFullscreenMediaBridge {
    /** Outcome of evaluating a media bridge script against the active document. */
    sealed class BridgeResult {
        data class Ok(val state: BrowserFullscreenVideo.PlaybackState) : BridgeResult()

        data object NoVideo : BridgeResult()

        data object Error : BridgeResult()
    }

    private const val RESOLVE_VIDEO_JS =
        "var fs=document.fullscreenElement||document.webkitFullscreenElement;" +
            "var v=null;" +
            "if(fs){" +
            "if(fs.tagName&&fs.tagName.toLowerCase()==='video'){v=fs;}" +
            "else if(fs.querySelector){v=fs.querySelector('video');}" +
            "}else{" +
            "var vs=document.querySelectorAll('video');" +
            "for(var i=0;i<vs.length;i++){if(!vs[i].paused&&!vs[i].ended){v=vs[i];break;}}" +
            "if(!v&&vs.length===1){v=vs[0];}" +
            "}" +
            "if(!v){return JSON.stringify({ok:false,reason:'no_video'});}"

    private const val SERIALIZE_STATE_JS =
        "return JSON.stringify({" +
            "ok:true," +
            "paused:!!v.paused," +
            "muted:!!v.muted," +
            "playbackRate:Number(v.playbackRate)||1," +
            "currentTime:(typeof v.currentTime==='number'&&isFinite(v.currentTime))?v.currentTime:0," +
            "duration:(typeof v.duration==='number'&&isFinite(v.duration))?v.duration:0" +
            "});"

    /** Builds a self-invoking JS snippet that reads the active fullscreen video's state. */
    fun buildQueryStateScript(): String = wrapScript("")

    /** Builds a self-invoking JS snippet that applies [action] to the active fullscreen video. */
    fun buildActionScript(action: BrowserFullscreenVideo.PlaybackAction): String {
        val body =
            when (action) {
                BrowserFullscreenVideo.PlaybackAction.TOGGLE_PLAY_PAUSE ->
                    "if(v.paused||v.ended){var p=v.play();if(p&&typeof p.catch==='function'){p.catch(function(){});}}else{v.pause();}"
                BrowserFullscreenVideo.PlaybackAction.SEEK_BACKWARD ->
                    seekSnippet(-BrowserFullscreenVideo.SEEK_STEP_SECONDS)
                BrowserFullscreenVideo.PlaybackAction.SEEK_FORWARD ->
                    seekSnippet(BrowserFullscreenVideo.SEEK_STEP_SECONDS)
                BrowserFullscreenVideo.PlaybackAction.TOGGLE_MUTE ->
                    "v.muted=!v.muted;"
                BrowserFullscreenVideo.PlaybackAction.CYCLE_SPEED ->
                    "var s=[1,1.25,1.5,2];var r=Number(v.playbackRate)||1;var idx=-1;" +
                        "for(var j=0;j<s.length;j++){if(Math.abs(s[j]-r)<0.01){idx=j;break;}}" +
                        "v.playbackRate=s[(idx+1)%s.length];"
                BrowserFullscreenVideo.PlaybackAction.RESTART ->
                    "v.currentTime=0;var p=v.play();if(p&&typeof p.catch==='function'){p.catch(function(){});}"
                BrowserFullscreenVideo.PlaybackAction.VOLUME_UP,
                BrowserFullscreenVideo.PlaybackAction.VOLUME_DOWN,
                -> ""
            }
        return wrapScript(body)
    }

    /** Parses the raw string returned by `WebView.evaluateJavascript`. */
    fun parseResult(rawJsResult: String?): BridgeResult {
        val json = unwrapJsJsonString(rawJsResult) ?: return BridgeResult.Error
        return when {
            extractBooleanField(json, "ok") == true ->
                BridgeResult.Ok(
                    BrowserFullscreenVideo.PlaybackState(
                        paused = extractBooleanField(json, "paused") ?: false,
                        muted = extractBooleanField(json, "muted") ?: false,
                        playbackRate = extractDoubleField(json, "playbackRate") ?: 1.0,
                        currentTime = extractDoubleField(json, "currentTime") ?: 0.0,
                        duration = extractDoubleField(json, "duration") ?: 0.0,
                    ),
                )
            extractStringField(json, "reason") == "no_video" -> BridgeResult.NoVideo
            else -> BridgeResult.Error
        }
    }

    /** Evaluates [action] on [webView] and delivers the parsed [BridgeResult]. */
    fun execute(
        webView: WebView,
        action: BrowserFullscreenVideo.PlaybackAction,
        onResult: (BridgeResult) -> Unit,
    ) {
        webView.evaluateJavascript(buildActionScript(action)) { raw ->
            onResult(parseResult(raw))
        }
    }

    /** Queries the current fullscreen video's state on [webView]. */
    fun queryState(
        webView: WebView,
        onResult: (BridgeResult) -> Unit,
    ) {
        webView.evaluateJavascript(buildQueryStateScript()) { raw ->
            onResult(parseResult(raw))
        }
    }

    private fun wrapScript(actionBody: String): String =
        "(function(){try{$RESOLVE_VIDEO_JS$actionBody$SERIALIZE_STATE_JS}" +
            "catch(e){return JSON.stringify({ok:false,reason:'error'});}})()"

    private fun seekSnippet(deltaSeconds: Int): String =
        "var dur=(typeof v.duration==='number'&&isFinite(v.duration)&&v.duration>0)?v.duration:Infinity;" +
            "var cur=(typeof v.currentTime==='number'&&isFinite(v.currentTime))?v.currentTime:0;" +
            "v.currentTime=Math.max(0,Math.min(dur,cur+($deltaSeconds)));"
}

private fun unwrapJsJsonString(raw: String?): String? {
    val trimmed = raw?.trim() ?: return null
    if (trimmed.isEmpty() || trimmed == "null" || trimmed == "undefined") return null
    val unwrapped =
        if (trimmed.length >= 2 && trimmed.first() == '"' && trimmed.last() == '"') {
            unescapeJsonString(trimmed.substring(1, trimmed.length - 1)).trim()
        } else {
            trimmed
        }
    return if (unwrapped.startsWith("{") && unwrapped.endsWith("}")) unwrapped else null
}

private fun unescapeJsonString(encoded: String): String {
    val sb = StringBuilder(encoded.length)
    var i = 0
    while (i < encoded.length) {
        val ch = encoded[i]
        if (ch == '\\' && i + 1 < encoded.length) {
            i++
            when (val next = encoded[i]) {
                '"', '\\', '/' -> sb.append(next)
                'n' -> sb.append('\n')
                'r' -> sb.append('\r')
                't' -> sb.append('\t')
                else -> sb.append(next)
            }
        } else {
            sb.append(ch)
        }
        i++
    }
    return sb.toString()
}

private fun extractBooleanField(
    json: String,
    key: String,
): Boolean? {
    val match = Regex("\"$key\"\\s*:\\s*(true|false)").find(json) ?: return null
    return match.groupValues[1] == "true"
}

private fun extractDoubleField(
    json: String,
    key: String,
): Double? {
    val match = Regex("\"$key\"\\s*:\\s*(-?\\d+(?:\\.\\d+)?(?:[eE][+-]?\\d+)?)").find(json) ?: return null
    return match.groupValues[1].toDoubleOrNull()
}

private fun extractStringField(
    json: String,
    key: String,
): String? {
    val match = Regex("\"$key\"\\s*:\\s*\"([^\"]*)\"").find(json) ?: return null
    return match.groupValues[1]
}
