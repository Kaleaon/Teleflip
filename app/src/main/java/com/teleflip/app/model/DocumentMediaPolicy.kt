// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

/*
 * Document media routing (Joe, Dec 17 2026: WebM, video clips
 * and GIFs must load/play/download inside the app). A clip sent
 * as a file arrives as a TDLib document, not a video message;
 * only image/gif documents opened in-app, everything else was
 * handed to an external ACTION_VIEW the Schok may not have.
 * This policy classifies a document by mime type first, then
 * file extension, so video/gif/image documents route to the
 * in-app viewer and the rest keep the external hand-off.
 * APK documents get their own kind (Joe, Dec 18 2026: opening
 * one said "No app can open this attachment" because the
 * hand-off carried TDLib's generic mime type, which no app
 * claims); they route to the system package installer with
 * the package-archive mime type instead.
 * Pure: no Android classes, plain-JUnit testable.
 */
object DocumentMediaPolicy {
    enum class Kind {
        VIDEO,
        GIF,
        IMAGE,
        APK,
        OTHER,
    }

    /** Mime type the system package installer claims. */
    const val APK_MIME_TYPE = "application/vnd.android.package-archive"

    private val videoExtensions =
        setOf("webm", "mp4", "m4v", "mov", "mkv", "3gp", "avi", "mpg", "mpeg", "ts")
    private val imageExtensions =
        setOf("jpg", "jpeg", "png", "webp", "bmp", "heic", "heif", "avif")

    /**
     * Classify from whatever is known before download: the
     * TDLib mime type, and a file name/path whose extension is
     * the fallback when the mime type is blank or generic.
     */
    fun classify(
        mimeType: String,
        fileNameOrPath: String?,
    ): Kind {
        val mime = mimeType.trim().lowercase()
        when {
            mime == "image/gif" -> return Kind.GIF
            mime.startsWith("video/") -> return Kind.VIDEO
            mime.startsWith("image/") -> return Kind.IMAGE
            mime == APK_MIME_TYPE -> return Kind.APK
        }
        return when (extensionOf(fileNameOrPath)) {
            "gif" -> Kind.GIF
            "apk" -> Kind.APK
            in videoExtensions -> Kind.VIDEO
            in imageExtensions -> Kind.IMAGE
            else -> Kind.OTHER
        }
    }

    /** True when the in-app viewer can show this document. */
    fun opensInApp(kind: Kind): Boolean =
        when (kind) {
            Kind.VIDEO, Kind.GIF, Kind.IMAGE -> true
            Kind.APK, Kind.OTHER -> false
        }

    /** GIF documents loop like animation messages do. */
    fun loops(kind: Kind): Boolean = kind == Kind.GIF

    /** Inline row label for a document message. */
    fun rowLabel(kind: Kind): String =
        when (kind) {
            Kind.VIDEO -> "📹 [Video file] ▶ Press OK to Play"
            Kind.GIF -> "🎞️ [GIF file] ▶ Press OK to Play"
            Kind.IMAGE -> "📷 [Photo file] • OK to View"
            Kind.APK -> "📦 [APK file] • OK to Install"
            Kind.OTHER -> "📄 [File]"
        }

    /** Center-softkey wording for a focused document. */
    fun centerLabel(kind: Kind): String =
        when (kind) {
            Kind.VIDEO, Kind.GIF -> "Play"
            Kind.IMAGE -> "View"
            Kind.APK -> "Install"
            Kind.OTHER -> "Open"
        }

    private fun extensionOf(fileNameOrPath: String?): String {
        val name = fileNameOrPath?.trim().orEmpty()
        if (name.isEmpty()) return ""
        val base = name.substringAfterLast('/').substringAfterLast('\\')
        val dot = base.lastIndexOf('.')
        if (dot <= 0 || dot == base.lastIndex) return ""
        return base.substring(dot + 1).lowercase()
    }
}
