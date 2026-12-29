// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import java.io.File
import java.io.IOException
import java.net.IDN
import java.net.URLDecoder
import java.text.Normalizer

/**
 * Browser download decisions (standards gap WEB-01): the in-app
 * WebView had no download handling at all — tapping a file link did
 * nothing, and a half-fetched file on Joe's connection could never
 * resume.
 *
 * This file is the pure half: it derives a safe filename from the
 * download's Content-Disposition / URL / MIME type, and picks the
 * target file in the download folder. The byte-moving reuses
 * [com.teleflip.app.update.UpdateDownloader], which already speaks
 * HTTP Range resume with progress and Back-cancel — the browser
 * passes it a browser URL validator and the label "Download" so its
 * plain-language reasons read right for a file that is not an update.
 *
 * Resume rule: a target file is resumed only when its sidecar
 * (`<name>.download`, two lines — URL and advertised size) names
 * this exact download. A same-named file from another URL, or one
 * whose sidecar is missing, is never resumed into — the download
 * takes `<name> (1).ext` instead, so a resumed file can never be a
 * hybrid of two different files. A size the server never stated
 * (-1) is not a different size: a partial fetched without a
 * length, re-tapped when the server states one (or the other way
 * round), is the same download and resumes, and the sidecar
 * learns the stated size. A re-tap of the same link after a
 * finished download hits the matching sidecar and the downloader's
 * 416 path, and reports the file as already downloaded.
 *
 * Pure JVM: no `android.*` imports, so it runs in plain JUnit.
 */
object BrowserDownload {
    /** Longest filename handed to the filesystem (extension preserved). */
    const val MAX_FILENAME_LENGTH = 100

    /**
     * Longest filename in UTF-8 bytes. The filesystem limit is a
     * 255-byte path component, and the identity sidecar adds
     * `.download` beside the file, so the name itself stays
     * inside 240 however wide its characters are.
     */
    const val MAX_FILENAME_BYTES = 240

    /** Characters no filesystem here accepts in a filename. */
    private val FORBIDDEN_FILENAME_CODE_POINTS =
        setOf(0x2F, 0x5C, 0x3A, 0x2A, 0x3F, 0x22, 0x3C, 0x3E, 0x7C)

    /**
     * Saved characters that carry no mark after them: a
     * space or dot is an edge, and a joiner joins forward,
     * so a mark following any of them is stray.
     */
    private val NO_BASE_CODE_POINTS = setOf('.'.code, ' '.code, 0x200C, 0x200D)

    /**
     * Real extensions longer than the short suffix an
     * extension is otherwise judged by. A name already
     * carrying one — notes.markdown, data.geojson, an
     * event.icalendar — has its extension and gains no
     * second; an unknown long suffix (a word, a date)
     * is not in here and still gains the type's.
     */
    private val LONG_FILENAME_EXTENSIONS =
        setOf(
            "markdown",
            "asciidoc",
            "textile",
            "geojson",
            "topojson",
            "icalendar",
            "quicktime",
            "torrent",
            "sqlite3",
            "appimage",
            "properties",
            "webmanifest",
            "musicxml",
            "keynote",
            "numbers",
            "gnumeric",
            "unityweb",
            "notebook",
            "teacher",
            "appcache",
            "copyright",
            "ecelp4800",
            "ecelp7470",
            "ecelp9600",
            "multitrack",
            "csrattrs",
            "davmount",
            "emotionml",
            "json-patch",
            "lostxml",
            "lostsyncxml",
            "pkipath",
            "rdf-crypt",
            "pskcxml",
            "sarif-external-properties",
            "senmlc",
            "senml-etchc",
            "senml-etchj",
            "sensmlc",
            "sensmlx",
            "sensmle",
            "swidtag",
            "list3820",
            "apexlang",
            "artisan",
            "package",
            "tlclient",
            "cdbcmsg",
            "cryptomator",
            "fe_launch",
            "docjson",
            "carjson",
            "ecigprofile",
            "ecigtheme",
            "genozip",
            "sfd-hdstx",
            "ipns-record",
            "rcprofile",
            "lasjson",
            "portpkg",
            "preminet",
            "cryptonote",
            "wspolicy",
            "sv4cpio",
            "x_b",
            "x_t",
        )

    /**
     * Reserved device names: downloads land in the public
     * Downloads folder or on the SD card, where CON, PRN,
     * AUX, NUL and the COM/LPT ports — in any case, with
     * or without an extension after them — are not files
     * a PC can open, copy or delete. They save with a
     * leading underscore instead; a name merely starting
     * with those letters is ordinary spelling.
     */
    private val RESERVED_DEVICE_NAMES =
        setOf(
            "CON",
            "PRN",
            "AUX",
            "NUL",
            "CONIN$",
            "CONOUT$",
            "COM\u00B9",
            "COM\u00B2",
            "COM\u00B3",
            "LPT\u00B9",
            "LPT\u00B2",
            "LPT\u00B3",
        ) + (0..9).flatMap { listOf("COM$it", "LPT$it") }

    /**
     * Lookalikes of the forbidden characters and the dot —
     * fullwidth, small-form, ideographic and halfwidth forms,
     * the slash operators and remaining diagonals (big,
     * dotted and very heavy forms, the set minus, and the
     * double and triple solidus included), the vertical
     * colon and question presentation forms, the vertical
     * ideographic full stop, the one-dot leader, and the
     * operator and typographic forms (the asterisk operator
     * and low asterisk, the vertical line extension, the
     * Z notation type colon, tricolon and triple colon
     * operator, and the double question mark), and the
     * double prime quotation forms (the double and
     * quadruple primes, the modifier double prime, and
     * the reversed, plain and low double prime quotation
     * marks), and the vertical bar forms (the light,
     * medium and heavy vertical bars, divides and
     * parallel to, and the box-drawing light, heavy
     * and double verticals), and the remaining
     * vertical delimiters (the integral extension,
     * the triple vertical bar delimiter and binary
     * relation, the white vertical bar, and does not
     * divide and not parallel to), and the angle
     * brackets (the mathematical and CJK single and
     * mathematical double forms, the curved forms,
     * the vertical presentation forms, and the
     * deprecated pointing forms), and the remaining
     * prime forms (the triple prime, the reversed
     * double and triple primes, and the modifier
     * double apostrophe), and the modifier letter
     * forms (the arrowheads, the vertical and low
     * vertical lines, and the triangular, half
     * triangular, raised and plain colons), and
     * the remaining punctuation forms (the CJK
     * double angle brackets, the two-dot,
     * vertical four-dot and vertical six-dot
     * punctuation and the superscript triangular
     * colons, the two asterisks aligned vertically
     * and the asterism, the double acute accents,
     * and the reversed question mark), and the
     * diagonal and arc bracket forms (the
     * mathematical rising and falling diagonals,
     * the OCR double backslash, the squared rising
     * and falling diagonal slashes, the angle
     * brackets with a dot, and the arc and double
     * arc less-than and greater-than brackets),
     * and the remaining vertical bar operators
     * (the vertical line with a middle dot, the
     * vertical bar with a horizontal stroke, the
     * vertical lines with a circle above and
     * below, the triple vertical bar with a
     * horizontal stroke, the large triple and
     * n-ary white vertical bar operators, and
     * the wiggly vertical line) — by
     * the plain character each reads as.
     * Structural punctuation only: a
     * fullwidth letter, a small comma, script
     * punctuation, a broken bar, a double vertical
     * line, a dental click letter, a curly double
     * quote, a modifier prime, a turned comma, an
     * inverted question mark, an Ethiopic colon, a
     * circled less-than, greater-than or vertical
     * bar sign or an ornament is spelling and
     * stays as spelled.
     */
    private val STRUCTURAL_LOOKALIKE_CODE_POINTS =
        mapOf(
            0xFF02 to 0x22,
            0xFF0A to 0x2A,
            0xFF0E to 0x2E,
            0xFF0F to 0x2F,
            0xFF1A to 0x3A,
            0xFF1C to 0x3C,
            0xFF1E to 0x3E,
            0xFF1F to 0x3F,
            0xFF3C to 0x5C,
            0xFF5C to 0x7C,
            0xFE52 to 0x2E,
            0xFE55 to 0x3A,
            0xFE56 to 0x3F,
            0xFE61 to 0x2A,
            0xFE64 to 0x3C,
            0xFE65 to 0x3E,
            0xFE68 to 0x5C,
            0x3002 to 0x2E,
            0xFF61 to 0x2E,
            0x2044 to 0x2F,
            0x2215 to 0x2F,
            0x29F5 to 0x5C,
            0x29F8 to 0x2F,
            0x29F6 to 0x2F,
            0x29F7 to 0x5C,
            0x2571 to 0x2F,
            0x2572 to 0x5C,
            0xFE13 to 0x3A,
            0xFE30 to 0x3A,
            0x2024 to 0x2E,
            0x29F9 to 0x5C,
            0x2E4A to 0x2F,
            0x2216 to 0x5C,
            0x2AFD to 0x2F,
            0x2AFB to 0x2F,
            0x1F67C to 0x2F,
            0x1F67D to 0x5C,
            0xFE16 to 0x3F,
            0xFE12 to 0x2E,
            0x2217 to 0x2A,
            0x204E to 0x2A,
            0x23D0 to 0x7C,
            0x2982 to 0x3A,
            0x205D to 0x3A,
            0x2AF6 to 0x3A,
            0x2047 to 0x3F,
            0x2033 to 0x22,
            0x2057 to 0x22,
            0x02BA to 0x22,
            0x301D to 0x22,
            0x301E to 0x22,
            0x301F to 0x22,
            0x2758 to 0x7C,
            0x2759 to 0x7C,
            0x275A to 0x7C,
            0x2223 to 0x7C,
            0x2225 to 0x7C,
            0x2502 to 0x7C,
            0x2503 to 0x7C,
            0x2551 to 0x7C,
            0x23AE to 0x7C,
            0x2980 to 0x7C,
            0x2AF4 to 0x7C,
            0x2AFE to 0x7C,
            0x2224 to 0x7C,
            0x2226 to 0x7C,
            0x27E8 to 0x3C,
            0x27E9 to 0x3E,
            0x3008 to 0x3C,
            0x3009 to 0x3E,
            0x27EA to 0x3C,
            0x27EB to 0x3E,
            0x29FC to 0x3C,
            0x29FD to 0x3E,
            0xFE3F to 0x3C,
            0xFE40 to 0x3E,
            0xFE3D to 0x3C,
            0xFE3E to 0x3E,
            0x2329 to 0x3C,
            0x232A to 0x3E,
            0x2034 to 0x22,
            0x2036 to 0x22,
            0x2037 to 0x22,
            0x02EE to 0x22,
            0x02C2 to 0x3C,
            0x02C3 to 0x3E,
            0x02C8 to 0x7C,
            0x02CC to 0x7C,
            0x02D0 to 0x3A,
            0x02D1 to 0x3A,
            0x02F8 to 0x3A,
            0xA789 to 0x3A,
            0x300A to 0x3C,
            0x300B to 0x3E,
            0x205A to 0x3A,
            0x205E to 0x3A,
            0x2E3D to 0x3A,
            0x10781 to 0x3A,
            0x10782 to 0x3A,
            0x2051 to 0x2A,
            0x2042 to 0x2A,
            0x02DD to 0x22,
            0x02F6 to 0x22,
            0x2E2E to 0x3F,
            0x27CB to 0x2F,
            0x27CD to 0x5C,
            0x244A to 0x5C,
            0x29C4 to 0x2F,
            0x29C5 to 0x5C,
            0x2991 to 0x3C,
            0x2992 to 0x3E,
            0x2993 to 0x3C,
            0x2994 to 0x3E,
            0x2995 to 0x3C,
            0x2996 to 0x3E,
            0x237F to 0x7C,
            0x27CA to 0x7C,
            0x2AEF to 0x7C,
            0x2AF0 to 0x7C,
            0x2AF5 to 0x7C,
            0x2AFC to 0x7C,
            0x2AFF to 0x7C,
            0x2E3E to 0x7C,
        )

    /** A URL may be downloaded when the allow-list loads it in-page. */
    fun isDownloadable(url: String): Boolean = BrowserUrlPolicy.actionFor(url) == BrowserUrlPolicy.UrlAction.LOAD_IN_WEBVIEW

    /**
     * The filename for a download: the Content-Disposition filename
     * when the server offers one, else the URL's last path segment,
     * else `download` with the MIME type's extension — the
     * common download types and their alias spellings, and
     * a structured suffix (+json, +xml, +zip) for a type
     * nobody listed, while a listed type keeps its own
     * extension over its suffix, and a name already
     * carrying a long real extension (notes.markdown,
     * data.geojson) has its extension and gains no
     * second, while an unknown long suffix still gains
     * the type's. The header
     * is read by its grammar: only actual parameters count, so
     * filename-looking text inside another parameter's value is
     * content, parameter names match in any case, the RFC 5987
     * form's language tag is skipped and its bytes decoded in the
     * charset it names (a blank extended name, or one with
     * no character the sanitiser saves as itself —
     * only invisibles, or only characters no filename
     * here accepts — falls back to the plain one
     * beside it, and a plain name that names nothing
     * falls through to the URL; a repeated filename
     * parameter whose first value names nothing likewise
     * shadows no real name in the second, either form,
     * while a first real name wins), a name split across RFC 2231
     * continuation segments (`filename*0`, `filename*1`, …)
     * assembles in index order — an encoded first segment
     * names the charset and a character split across the
     * boundary decodes whole, while a gap in the segments
     * is not a name and the plain fallback beside it
     * counts, and a repeated segment whose first value
     * names nothing shadows no real fragment in the
     * second, while a first real fragment wins — a
     * backslash before punctuation is
     * an escape for that punctuation — an escaped semicolon or
     * space in a quoted or bare name is name content, while a
     * backslash before a letter is a lone backslash (a
     * Windows-style path) left for the sanitiser — a
     * single-quoted name (the sloppy spelling some
     * servers send) is read as quoted too — its spaces and
     * semicolons are name content, while an apostrophe inside an
     * unquoted or double-quoted name stays — and a `+` — in the
     * header or the URL path — is a plus, never a space; a stray
     * `%` that is not an escape is a literal percent and does not
     * block the escapes around it from decoding. A URL with no
     * path segment (a download
     * served from the site root, in any of the spellings
     * whose scheme slashes the loader repairs — missing,
     * single, or extra) is named by the MIME fallback,
     * never after its host, a tail segment that names
     * nothing (a trailing slash's empty segment, only path
     * parameters, nothing the sanitiser saves as
     * itself) does not shadow the
     * last segment that does name the file, path parameters after a
     * semicolon in the last segment (`;jsessionid=…`) are not
     * filename text — an encoded semicolon is, and stays — a
     * backslash in the address is the path separator the
     * loader reads it as, so only the segment after it names
     * the file (an encoded backslash is content, and flattens
     * in the sanitiser), and dot segments resolve as the
     * loader resolves them before loading — `/files/..` is
     * the site root and names nothing, the encoded dot
     * spellings, a tab the loader removes, and a dot
     * segment carrying path parameters
     * (`/report.pdf/..;jsessionid=…`, whose parameters are
     * not segment text) included, while a single dot
     * leaves its directory standing and
     * an empty segment is what a following double dot
     * leaves, and leading or trailing C0 controls and
     * spaces strip from the address as the loader strips
     * them before parsing, so a root download spelled
     * with them is still named by the MIME fallback and
     * one after a filename is not filename content,
     * while a no-break space is not stripped and a
     * control inside the filename stays content.
     * Illegal characters are replaced —
     * controls (DEL and the C1 range included) and the invisible
     * direction marks, embeddings, overrides, and isolates with
     * them, so a name cannot read as a different extension than
     * the file has, while real right-to-left letters and the
     * joiners their spelling uses stay — a noncharacter, an
     * unassigned code point, or a lone surrogate half has no
     * glyph at all and goes with the invisibles, while a
     * private-use character stays, and the blank
     * default-ignorable fillers (Hangul, Khmer, Mongolian)
     * go with them while a braille blank stays, and the
     * placeholder characters (object replacement, the
     * replacement character for undecodable bytes) carry
     * no name content and go with them while a visible
     * symbol stays — a space
     * separator that is not the ASCII space (no-break,
     * figure, ideographic) saves as the plain space it
     * reads as, so the two spellings are one file — the
     * lookalikes of the forbidden characters and the dot
     * (fullwidth, small-form, ideographic and halfwidth
     * forms, the slash operators and remaining diagonals,
     * big, dotted and very heavy forms, the set minus,
     * and the double and triple solidus included, the
     * vertical colon and question presentation forms, the
     * vertical ideographic full stop, the one-dot leader,
     * and the operator, typographic and double prime
     * quotation forms)
     * save as the plain characters they read as, so a name
     * cannot look like a path or gain a second extension
     * past a lookalike dot, while a fullwidth letter,
     * script punctuation, a broken bar, curly double
     * quotes and ornaments stay
     * as spelled — a
     * decomposed spelling
     * (e plus a combining accent) saves in the composed form
     * the same visible name has when spelled composed, so the
     * two spellings are one file for dedup and resume — a
     * compatibility character such as a ligature is not folded
     * — dots and spaces at
     * either edge trim away as one edge (a name of only dots
     * and spaces names nothing and falls back, and a name that
     * is only an extension — `.pdf` — has no stem for the
     * trimming to leave standing, so the fallback stem names
     * it with its own extension kept, while a leading dot
     * before a real stem keeps that stem), while interior
     * dots and spaces stay — a reserved device stem (CON,
     * PRN, AUX, NUL, a COM/LPT port, in any case, with or
     * without an extension after it) is not a file on the
     * public/SD storage downloads land on, so it saves
     * with a leading underscore while a longer stem that
     * merely starts with those letters stays — a combining
     * mark, variation selector or joiner with nothing to
     * mark or join (at the start, beside a space or dot,
     * after a replaced character, a selector after a
     * letter it cannot present) renders as nothing, so it
     * goes with the invisibles while a mark on its base,
     * Persian and emoji joining, and a selector on a
     * symbol, an ideograph, or an emoji punctuation base
     * stay — and the
     * finished name
     * is capped — extension inside the cap,
     * in characters and in UTF-8 bytes, never splitting a
     * surrogate pair, and a cut through a written sequence
     * backs off its incomplete tail (a joiner whose next
     * character was cut, half a flag, flag tags without
     * their cancel tag) instead of leaving the half the
     * sanitiser would never have saved — so a hostile
     * header can never smuggle a path or an over-long name
     * through.
     */
    fun filenameFor(
        url: String,
        contentDisposition: String?,
        mimeType: String?,
    ): String {
        val raw =
            contentDisposition?.let { ContentDispositionFilename.filenameFrom(it) }
                ?: filenameFromUrl(url)
                ?: "download"
        val sanitized = sanitizeFilename(raw).ifBlank { "download" }
        return DownloadFilenameCap.cap(ensureExtension(sanitized, mimeType))
    }

    /**
     * The file this download writes to: `filename` in `directory`
     * when it is free, the same file when its sidecar names this
     * exact download (resume — a size either side never stated
     * does not make it a different download, and the sidecar
     * learns a size stated now), or the first free `<name> (n).ext`
     * when the name is taken by another download — the number
     * splitting only a real extension, so a name whose suffix
     * is no extension numbers after the whole name, inside
     * the filename cap either way. The chosen target's
     * sidecar is written, so a later tap can resume it.
     */
    fun resolveTarget(
        directory: File,
        filename: String,
        url: String,
        contentLength: Long,
    ): File {
        var candidate = File(directory, filename)
        var attempt = 0
        while (true) {
            if (!candidate.exists()) {
                DownloadIdentity.writeIdentity(candidate, url, contentLength)
                return candidate
            }
            val identity = DownloadIdentity.readIdentity(candidate)
            // A size the server never stated (-1) is not a
            // different size: the same URL fetched once
            // without a length and once with one is the
            // same download either way round, so the
            // partial resumes instead of a numbered copy
            // starting from scratch. Two stated sizes that
            // differ are a changed file and still dedup,
            // and another URL never matches, stated or not.
            // The address is judged as the loader reads it:
            // tabs and newlines anywhere in it are removed
            // and C0 controls and spaces at its edges strip
            // before loading, so a download spelled with
            // them is the same download as the clean
            // spelling, whichever way round the two taps
            // arrive. Kept raw, the spelling missed its own
            // partial and started a numbered copy from
            // scratch — and a newline in it broke the
            // sidecar's two lines outright, so that partial
            // could never resume at all. A backslash in a
            // special-scheme address is likewise the path
            // separator the loader reads, and the scheme's
            // slashes repair however they are spelled, so
            // those spellings resume the same partial too.
            val sameDownload =
                identity != null &&
                    DownloadIdentity.canonicalUrl(identity.first) ==
                    DownloadIdentity.canonicalUrl(url) &&
                    (identity.second == contentLength || identity.second < 0 || contentLength < 0)
            if (sameDownload) {
                // The sidecar learns a size stated now; a
                // known size is never forgotten for an
                // unknown one.
                if (identity != null && identity.second < 0 && contentLength >= 0) {
                    DownloadIdentity.writeIdentity(candidate, url, contentLength)
                }
                return candidate
            }
            attempt++
            candidate = File(directory, numberedName(filename, attempt))
        }
    }

    /**
     * The extension a structured suffix names: the format
     * inside a type nobody listed, by the extension that
     * format is opened by — a gzip bundle as the .gz its
     * own type saves with, a zstd one as .zst, a sqlite
     * database as the .sqlite3 its own type saves with,
     * a Fast Infoset document as the .finf its own type
     * saves with, a WBXML one as .wbxml. A suffix nobody
     * registered names nothing.
     */
    private val structuredSuffixExtensions =
        mapOf(
            "json" to "json",
            "xml" to "xml",
            "zip" to "zip",
            "cbor" to "cbor",
            "yaml" to "yaml",
            "gzip" to "gz",
            "zstd" to "zst",
            "jwt" to "jwt",
            "sqlite" to "sqlite3",
            "ber" to "ber",
            "der" to "der",
            "fastinfoset" to "finf",
            "wbxml" to "wbxml",
        )

    /**
     * The extension for a MIME type, or "" when it is not a
     * known type. A type nobody listed still names the
     * format inside it through its structured suffix — a
     * vendor +json document is json, a vendor +xml one is
     * xml, a vendor +yaml document is yaml — while a listed
     * type keeps its own extension over its suffix: an epub
     * is not saved as a zip, nor an svg as an xml.
     */
    fun mimeExtension(mimeType: String?): String {
        val normalized =
            mimeType
                ?.trim()
                ?.lowercase()
                ?.substringBefore(';')
                ?.trim() ?: return ""
        mimeExtensions[normalized]?.let { return it }
        val suffix = normalized.substringAfterLast('+', "")
        return structuredSuffixExtensions[suffix] ?: ""
    }

    private fun filenameFromUrl(url: String): String? {
        // The loader reads a backslash in an http(s) address as
        // a path separator (https:\\example.com\report.pdf loads
        // the same file as the slash spelling), so the namer
        // reads it the same way instead of flattening the whole
        // tail into the filename. Done before decoding, so an
        // encoded backslash (%5C) stays filename content. A tab
        // or newline anywhere in the address is removed before
        // parsing, as the loader removes it, so one inside a
        // dot segment or a name is not filename content either,
        // and leading or trailing C0 controls and spaces strip
        // from the address as the loader strips them, so a root
        // download spelled with them still has no path segment
        // to name it after its host. Only those strip: a
        // no-break space at the edge is not the loader's to
        // remove, and a control inside a filename is content.
        val withoutQuery =
            url
                .replace(Regex("[\t\r\n]"), "")
                .trim { it <= ' ' }
                .replace('\\', '/')
                .substringBefore('?')
                .substringBefore('#')
        // Only a path segment names the file. A download served
        // from the site root (https://example.com?download=1) has
        // no path, and its authority — host, credentials, port —
        // is not a filename; the MIME fallback names that one.
        // A special scheme's slashes repair however they are
        // spelled — missing, single, or extra all introduce
        // the same authority (https:example.com,
        // https:/example.com and https:///example.com load
        // https://example.com/) — and so do a scheme-relative
        // address's extra slashes, so the authority starts
        // after every slash the spelling carries there, and
        // a root download in any of those spellings has no
        // path segment to name it after the host. A doubled
        // slash later, inside the path, stays path.
        val specialScheme = Regex("""(?i)^(https?|ftp|wss?):/*""").find(withoutQuery)
        val schemeEnd = withoutQuery.indexOf("://")
        val authorityStart =
            when {
                specialScheme != null -> specialScheme.range.last + 1
                schemeEnd >= 0 -> schemeEnd + 3
                withoutQuery.startsWith("//") ->
                    withoutQuery.takeWhile { it == '/' }.length
                else -> -1
            }
        val path =
            if (authorityStart >= 0) {
                val pathStart = withoutQuery.indexOf('/', authorityStart)
                if (pathStart < 0) return null
                withoutQuery.substring(pathStart)
            } else {
                withoutQuery
            }
        // A semicolon starts path parameters, not filename
        // text: servlet containers carry the session id there
        // (;jsessionid=…), and it must not ride into the saved
        // name. Stripped before decoding, so an encoded
        // semicolon (%3B) stays filename content. A tail
        // segment that names nothing — the empty segment a
        // trailing slash leaves, one of only path parameters,
        // one with nothing the sanitiser saves as itself
        // once decoded — does not
        // shadow the last segment that does name the file:
        // the same download spelled with and without the
        // trailing slash is the same name. An extension-only
        // tail (.zip) names something and is not skipped.
        // Dot segments resolve first, as the loader resolves
        // them before loading: /files/.. is the site root, so
        // that download names nothing here and the MIME
        // fallback names it, instead of the directory the
        // address leaves. The encoded spellings are dot
        // segments too (.%2e, %2e., %2e%2e, %2e alone), a
        // single dot leaves its directory standing, and an
        // empty segment is a segment a following double dot
        // leaves (/a//.. is /a/), so empty segments stay on
        // the stack for the resolution even though the tail
        // judgement below skips them as naming nothing.
        // Path parameters are not segment text either, so a
        // dot segment carrying them — the session-rewritten
        // parent link, /report.pdf/..;jsessionid=… — is
        // still a dot segment and resolves the same way,
        // while an encoded semicolon is segment content and
        // the segment it sits in is no dot segment.
        val resolved =
            path.split('/').fold(mutableListOf<String>()) { stack, part ->
                when (part.substringBefore(';').lowercase()) {
                    "..", ".%2e", "%2e.", "%2e%2e" ->
                        if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex)
                    ".", "%2e" -> Unit
                    else -> stack.add(part)
                }
                stack
            }
        return resolved
            .asReversed()
            .firstNotNullOfOrNull { part ->
                val raw = part.substringBefore(';').trim()
                if (raw.isBlank()) {
                    null
                } else {
                    ContentDispositionFilename
                        .decodeQuietly(raw)
                        ?.takeIf { it.isNotBlank() && !DownloadNameCharacters.namesNothing(it) }
                }
            }
    }

    private fun sanitizeFilename(raw: String): String {
        // Invisible format characters — direction marks,
        // embeddings, overrides and isolates, and just as much
        // the zero-width space, byte-order mark, soft hyphen,
        // word joiner and invisible operators. A right-to-left
        // override makes a name read as a different extension
        // than the file has, and the rest make two names that
        // look identical land as two files, so none of them
        // survives; the line/paragraph separators go with
        // them. The joiner and non-joiner are excepted, because
        // Persian spelling and emoji sequences are written
        // with them, and variation selectors are not format
        // characters, so emoji presentation keeps them.
        // Judged by code point, not character: the invisible
        // family past the basic plane (tag characters, the
        // musical format controls) arrives as surrogate pairs
        // a character-wise map cannot judge, and the combining
        // grapheme joiner is a mark, not a format character,
        // so it is named. A subdivision flag is written with
        // tag characters after the black flag, so a tag
        // sequence in that one place is spelling and stays.
        // A noncharacter or other unassigned code point has no
        // glyph anywhere, and a lone surrogate half is not a
        // character at all, so neither survives either; a
        // private-use character is spelling its sender chose
        // and stays. The blank fillers Unicode calls
        // default-ignorable — the Hangul choseong/jungseong
        // fillers and the Hangul fillers proper, the Khmer
        // inherent vowels, the Mongolian vowel separator —
        // render as nothing but are letters and marks, not
        // format characters, so they are named; a braille
        // blank is braille spelling with a width of its own
        // and stays. A space separator that is not the ASCII
        // space — no-break, figure, narrow no-break, medium
        // mathematical, ideographic — reads as a space, so a
        // name spelled with one and the same name spelled
        // with a plain space are one file, not two that dedup
        // and resume cannot match; it saves as the plain
        // space, and the edge trim below then treats it as
        // one at either end. The placeholder characters —
        // the object replacement character, standing for an
        // embedded object that is not in the name, and the
        // replacement character, marking bytes that failed
        // to decode — carry no name content and render as
        // a generic placeholder box, but they are symbols,
        // not format characters, so they are named; a
        // visible symbol such as a white square is spelling
        // its sender chose and stays. The judgement itself
        // lives in DownloadNameCharacters, with the stray
        // mark/joiner judgement beside it.
        // One visible name, one saved name: a decomposed
        // spelling (e plus a combining accent, as some servers
        // send it) composes to the form the same name has when
        // spelled composed, or the two spellings land as two
        // files that dedup and resume cannot match. NFC only —
        // a ligature or fullwidth letter is the name as
        // spelled, not folded to its compatibility form.
        val normalized = Normalizer.normalize(raw, Normalizer.Form.NFC)
        val mappedBuilder = StringBuilder()
        var index = 0
        // What a mark or joiner here would attach to: the
        // last code point saved as itself, and whether it
        // can carry a mark at all. A space, a dot, or a
        // character replaced above leaves nothing to mark,
        // so a mark after one is stray, however many stray
        // marks follow each other.
        var previous = -1
        var hasBase = false
        while (index < normalized.length) {
            val codePoint = Character.codePointAt(normalized, index)
            val flagEnd =
                if (codePoint == 0x1F3F4) tagSequenceEnd(normalized, index) else -1
            if (flagEnd > index) {
                mappedBuilder.append(normalized, index, flagEnd)
                index = flagEnd
                previous = 0x1F3F4
                hasBase = true
            } else {
                // A lookalike slash, colon or quote — fullwidth,
                // small-form, a slash operator or another
                // diagonal, big, dotted and very heavy forms
                // included, a vertical colon or question
                // presentation form — reads as the plain
                // character no filename here accepts, and a
                // lookalike full stop (fullwidth, small-form,
                // ideographic, halfwidth, the vertical
                // ideographic form, the one-dot leader) reads
                // as the dot before an extension; judged as
                // the plain character, the forbidden ones go
                // the way their plain spelling goes and the
                // dot is the dot the extension check reads,
                // instead of a name that looks like a path or
                // gains a second extension past the one it
                // visibly has. A fullwidth letter, a small
                // comma, script punctuation, a broken bar and
                // ornaments are spelling and stay.
                val judged = STRUCTURAL_LOOKALIKE_CODE_POINTS.getOrDefault(codePoint, codePoint)
                val forbidden =
                    judged in FORBIDDEN_FILENAME_CODE_POINTS ||
                        DownloadNameCharacters.isInvisible(judged)
                val nextIndex = index + Character.charCount(codePoint)
                val next =
                    if (nextIndex < normalized.length) {
                        val nextCodePoint = Character.codePointAt(normalized, nextIndex)
                        STRUCTURAL_LOOKALIKE_CODE_POINTS.getOrDefault(nextCodePoint, nextCodePoint)
                    } else {
                        -1
                    }
                val stray =
                    !forbidden &&
                        DownloadNameCharacters.isStrayMarkOrJoiner(judged, previous, hasBase, next)
                if (forbidden || stray) {
                    mappedBuilder.append('_')
                    previous = -1
                    hasBase = false
                } else if (Character.getType(judged) == Character.SPACE_SEPARATOR.toInt()) {
                    mappedBuilder.append(' ')
                    previous = ' '.code
                    hasBase = false
                } else {
                    mappedBuilder.appendCodePoint(judged)
                    previous = judged
                    hasBase = judged !in NO_BASE_CODE_POINTS
                }
                index = nextIndex
            }
        }
        val mapped = mappedBuilder.toString()
        // A name that is only an extension (".pdf") has no
        // stem: trimming the leading dot would leave the
        // extension standing as the stem and a second one
        // appended after it ("pdf.pdf", or "pdf.zip" under a
        // different MIME type). The fallback stem names it,
        // keeping the extension it arrived with. The suffix
        // is judged as ensureExtension judges one — short and
        // alphanumeric, or a long real extension — so a leading
        // dot before a real stem (".hidden.pdf") is untouched.
        val longExtensions = LONG_FILENAME_EXTENSIONS.joinToString("|")
        val extensionOnly =
            Regex(
                """\s*\.+($longExtensions|[A-Za-z0-9]{1,6})[\s.]*""",
                RegexOption.IGNORE_CASE,
            ).matchEntire(mapped)
        if (extensionOnly != null) return "download." + extensionOnly.groupValues[1]
        // Dots and spaces trim as one edge: trimming each
        // in turn left ". report.pdf" leading with a space
        // and "report.pdf ." trailing with one, and a name
        // of only dots and spaces was not blank at all.
        val trimmed = mapped.trim { it == '.' || it.isWhitespace() }
        return unreserveDeviceName(trimmed)
    }

    /**
     * A reserved device stem (CON, aux, COM1, lpt9.log) is
     * not a file on the public/SD storage downloads land
     * on, whatever extension follows it, so it saves with
     * a leading underscore; the rest of the name is
     * untouched, and a longer stem that merely starts
     * with those letters (console, com10) stays.
     */
    private fun unreserveDeviceName(name: String): String {
        val stem = name.substringBefore('.').trimEnd(' ').uppercase()
        return if (stem in RESERVED_DEVICE_NAMES) "_$name" else name
    }

    /**
     * End index of a subdivision flag starting at [start] (the
     * black flag), or -1 when what follows is not a tag
     * sequence: one or more tag characters closed by the
     * cancel tag. Only that whole sequence is spelling; a
     * stray tag character anywhere else is invisible.
     */
    private fun tagSequenceEnd(
        text: String,
        start: Int,
    ): Int {
        var index = start + Character.charCount(0x1F3F4)
        var tags = 0
        while (index < text.length) {
            val codePoint = Character.codePointAt(text, index)
            if (codePoint !in 0xE0020..0xE007E) break
            tags++
            index += Character.charCount(codePoint)
        }
        val cancelled =
            index < text.length && Character.codePointAt(text, index) == 0xE007F
        return if (tags > 0 && cancelled) {
            index + Character.charCount(0xE007F)
        } else {
            -1
        }
    }

    private fun ensureExtension(
        base: String,
        mimeType: String?,
    ): String {
        if (DownloadFilenameCap.realExtension(base, LONG_FILENAME_EXTENSIONS) != null) return base
        val extension = mimeExtension(mimeType)
        return if (extension.isEmpty()) base else "$base.$extension"
    }

    private fun numberedName(
        filename: String,
        attempt: Int,
    ): String {
        // The number splits only a real extension: a suffix
        // the extension check judged not one — a long
        // unknown word, a hyphenated tail — is stem, so the
        // number goes after the whole name instead of
        // landing in its middle while the suffix is
        // preserved past the cap and the stem gives way to
        // the fallback.
        val extension = DownloadFilenameCap.realExtension(filename, LONG_FILENAME_EXTENSIONS) ?: ""
        val stem = filename.removeSuffix(extension)
        val suffix = " ($attempt)"
        // The number counts inside the cap: a name already at
        // the limit gives up stem characters, never its number
        // or extension, so dedup names stay distinct and legal.
        val kept =
            DownloadFilenameCap
                .truncateToFit(
                    stem,
                    MAX_FILENAME_LENGTH - suffix.length - extension.length,
                    MAX_FILENAME_BYTES -
                        suffix.toByteArray(Charsets.UTF_8).size -
                        extension.toByteArray(Charsets.UTF_8).size,
                ).trimEnd('.', ' ')
        return kept.ifBlank { "download" } + suffix + extension
    }
}

/**
 * MIME type to file extension, for [BrowserDownload.mimeExtension]. The
 * common download types — books, documents, pictures,
 * music, video, archives — and the sloppy alias spellings
 * servers send for them (image/jpg, audio/x-wav,
 * application/x-zip-compressed), so a name the server
 * sent without an extension, or a download served from
 * the site root where the MIME type names it, still
 * saves with the extension other apps open it by.
 *
 * Split out of [BrowserDownload] so that object stays
 * under the detekt LargeClass threshold.
 */
private val mimeExtensions =
    mapOf(
        "application/pdf" to "pdf",
        "image/jpeg" to "jpg",
        "image/jpg" to "jpg",
        "image/png" to "png",
        "image/gif" to "gif",
        "image/webp" to "webp",
        "image/svg+xml" to "svg",
        "image/avif" to "avif",
        "image/bmp" to "bmp",
        "image/tiff" to "tiff",
        "image/x-icon" to "ico",
        "image/vnd.microsoft.icon" to "ico",
        "image/heic" to "heic",
        "image/heif" to "heif",
        "audio/mpeg" to "mp3",
        "audio/ogg" to "ogg",
        "audio/wav" to "wav",
        "audio/x-wav" to "wav",
        "audio/wave" to "wav",
        "audio/flac" to "flac",
        "audio/mp4" to "m4a",
        "audio/x-m4a" to "m4a",
        "audio/aac" to "aac",
        "audio/opus" to "opus",
        "audio/midi" to "mid",
        "audio/amr" to "amr",
        "video/mp4" to "mp4",
        "video/webm" to "webm",
        "video/quicktime" to "mov",
        "video/x-matroska" to "mkv",
        "video/x-msvideo" to "avi",
        "video/mpeg" to "mpg",
        "video/3gpp" to "3gp",
        "video/ogg" to "ogv",
        "application/zip" to "zip",
        "application/x-zip-compressed" to "zip",
        "application/vnd.android.package-archive" to "apk",
        "application/vnd.appimage" to "appimage",
        "application/epub+zip" to "epub",
        "application/x-mobipocket-ebook" to "mobi",
        "application/msword" to "doc",
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document" to "docx",
        "application/vnd.ms-excel" to "xls",
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" to "xlsx",
        "application/vnd.ms-powerpoint" to "ppt",
        "application/vnd.openxmlformats-officedocument.presentationml.presentation" to "pptx",
        "application/vnd.oasis.opendocument.text" to "odt",
        "application/vnd.oasis.opendocument.spreadsheet" to "ods",
        "application/vnd.oasis.opendocument.presentation" to "odp",
        "application/rtf" to "rtf",
        "application/x-tar" to "tar",
        "application/gzip" to "gz",
        "application/x-gzip" to "gz",
        "application/x-bzip2" to "bz2",
        "application/x-xz" to "xz",
        "application/x-7z-compressed" to "7z",
        "application/vnd.rar" to "rar",
        "application/x-rar-compressed" to "rar",
        "application/x-iso9660-image" to "iso",
        "application/x-bittorrent" to "torrent",
        "application/java-archive" to "jar",
        "application/wasm" to "wasm",
        "application/vnd.sqlite3" to "sqlite3",
        "application/geo+json" to "geojson",
        "application/json" to "json",
        "application/cbor" to "cbor",
        "application/yaml" to "yaml",
        "text/yaml" to "yaml",
        "application/x-yaml" to "yaml",
        "application/zstd" to "zst",
        "application/x-zstd" to "zst",
        "application/jwt" to "jwt",
        "application/xml" to "xml",
        "application/javascript" to "js",
        "font/woff" to "woff",
        "font/woff2" to "woff2",
        "font/ttf" to "ttf",
        "font/otf" to "otf",
        "text/plain" to "txt",
        "text/html" to "html",
        "text/csv" to "csv",
        "text/markdown" to "md",
        "text/xml" to "xml",
        "text/css" to "css",
        "text/javascript" to "js",
        "text/calendar" to "ics",
        "text/vcard" to "vcf",
        // Types whose own extension is not the format
        // their structured suffix names: judged by the
        // suffix alone an XHTML page, a comic book, a
        // FictionBook, a DASH manifest, a GPX track, a
        // KML place, a glTF model or a web app manifest
        // saved as plain xml, zip or json, and the app
        // that opens it by extension never saw it. The
        // plain companions servers send for the same
        // files name theirs too.
        "application/xhtml+xml" to "xhtml",
        "application/vnd.comicbook+zip" to "cbz",
        "application/vnd.comicbook-rar" to "cbr",
        "application/x-cbz" to "cbz",
        "application/x-cbr" to "cbr",
        "application/x-fictionbook+xml" to "fb2",
        "application/dash+xml" to "mpd",
        "application/gpx+xml" to "gpx",
        "application/vnd.google-earth.kml+xml" to "kml",
        "application/vnd.google-earth.kmz" to "kmz",
        "model/gltf+json" to "gltf",
        "model/gltf-binary" to "glb",
        "application/manifest+json" to "webmanifest",
        "application/x-web-app-manifest+json" to "webmanifest",
        "application/x-dtbncx+xml" to "ncx",
        "application/oebps-package+xml" to "opf",
        "application/xspf+xml" to "xspf",
        "application/mathml+xml" to "mml",
        "application/xslt+xml" to "xsl",
        "application/opensearchdescription+xml" to "osd",
        "application/vnd.mozilla.xul+xml" to "xul",
        "application/vnd.apple.pkpass" to "pkpass",
        "application/vnd.apple.mpegurl" to "m3u8",
        "application/x-mpegurl" to "m3u",
        "text/vtt" to "vtt",
        "application/x-subrip" to "srt",
        // The rest of the installer family beside the
        // Android package and the AppImage above: a
        // Debian or Red Hat package, a Mac disk image
        // or installer package, a Windows installer,
        // cabinet or program, an iOS app or a disc
        // image named without an extension saved
        // extensionless — the Apple installer package
        // as plain xml by its suffix — and nothing
        // opens it by extension. The archive
        // companions beside tar and the compressors
        // above name theirs too.
        "application/vnd.debian.binary-package" to "deb",
        "application/x-debian-package" to "deb",
        "application/x-redhat-package-manager" to "rpm",
        "application/x-rpm" to "rpm",
        "application/x-apple-diskimage" to "dmg",
        "application/vnd.apple.installer+xml" to "pkg",
        "application/x-msi" to "msi",
        "application/vnd.ms-cab-compressed" to "cab",
        "application/vnd.microsoft.portable-executable" to "exe",
        "application/x-itunes-ipa" to "ipa",
        "application/x-cd-image" to "iso",
        "application/x-cpio" to "cpio",
        "application/x-shar" to "shar",
        "application/x-lzip" to "lz",
        "application/x-lzma" to "lzma",
        "application/x-bzip" to "bz",
        "application/x-stuffit" to "sit",
        "application/x-lha" to "lha",
        "application/x-lzh-compressed" to "lzh",
        "application/x-ace-compressed" to "ace",
        "application/x-zoo" to "zoo",
        // The media companions beside the common
        // picture, sound and movie types above: a
        // JPEG XL, Photoshop or GIMP picture, an
        // AIFF, AU, CAF or Windows Media sound, or
        // a Flash, Windows Media, M4V, transport-
        // stream, 3GPP2 or ASF movie named without
        // an extension saved extensionless, and
        // nothing opens it by extension. The
        // portable pixmap family and the X bitmaps
        // name theirs too.
        "image/jxl" to "jxl",
        "image/vnd.adobe.photoshop" to "psd",
        "image/x-photoshop" to "psd",
        "image/x-xcf" to "xcf",
        "image/x-portable-pixmap" to "ppm",
        "image/x-portable-graymap" to "pgm",
        "image/x-portable-bitmap" to "pbm",
        "image/x-portable-anymap" to "pnm",
        "image/x-xbitmap" to "xbm",
        "image/x-xpixmap" to "xpm",
        "audio/aiff" to "aiff",
        "audio/x-aiff" to "aiff",
        "audio/basic" to "au",
        "audio/x-caf" to "caf",
        "audio/x-ms-wma" to "wma",
        "video/x-flv" to "flv",
        "video/x-ms-wmv" to "wmv",
        "video/x-m4v" to "m4v",
        "video/mp2t" to "ts",
        "video/3gpp2" to "3g2",
        "video/x-ms-asf" to "asf",
        // The document companions beside the common
        // office files and the epub/mobi books above:
        // an OpenDocument drawing, formula or
        // template, a macro-enabled, template or
        // slideshow Office file, a Visio drawing, an
        // Access database, a Publisher or OneNote
        // file, or a Kindle book named without an
        // extension saved extensionless, and nothing
        // opens it by extension. The macro-enabled
        // spellings are keyed lowercase because the
        // lookup lowercases the type it is handed.
        "application/vnd.oasis.opendocument.graphics" to "odg",
        "application/vnd.oasis.opendocument.formula" to "odf",
        "application/vnd.oasis.opendocument.text-template" to "ott",
        "application/vnd.oasis.opendocument.spreadsheet-template" to "ots",
        "application/vnd.oasis.opendocument.presentation-template" to "otp",
        "application/vnd.oasis.opendocument.graphics-template" to "otg",
        "application/vnd.openxmlformats-officedocument.wordprocessingml.template" to "dotx",
        "application/vnd.ms-word.document.macroenabled.12" to "docm",
        "application/vnd.ms-word.template.macroenabled.12" to "dotm",
        "application/vnd.openxmlformats-officedocument.spreadsheetml.template" to "xltx",
        "application/vnd.ms-excel.sheet.macroenabled.12" to "xlsm",
        "application/vnd.ms-excel.template.macroenabled.12" to "xltm",
        "application/vnd.ms-excel.sheet.binary.macroenabled.12" to "xlsb",
        "application/vnd.openxmlformats-officedocument.presentationml.template" to "potx",
        "application/vnd.openxmlformats-officedocument.presentationml.slideshow" to "ppsx",
        "application/vnd.ms-powerpoint.presentation.macroenabled.12" to "pptm",
        "application/vnd.ms-powerpoint.slideshow.macroenabled.12" to "ppsm",
        "application/vnd.visio" to "vsd",
        "application/vnd.ms-visio.drawing" to "vsdx",
        "application/vnd.ms-access" to "mdb",
        "application/x-msaccess" to "mdb",
        "application/x-mspublisher" to "pub",
        "application/onenote" to "one",
        "application/vnd.amazon.ebook" to "azw",
        "application/vnd.amazon.mobi8-ebook" to "azw3",
        // The code and data companions beside plain
        // text, HTML, CSS, JavaScript, Markdown and
        // CSV above: a Python, Java, C, C++, shell,
        // PHP, Ruby, Go, Rust, TypeScript or Perl
        // source, a SQL or TOML file, a TeX document,
        // a tab-separated table, an ini file or a log
        // named without an extension saved
        // extensionless, and nothing opens it by
        // extension.
        "text/x-python" to "py",
        "application/x-python" to "py",
        "text/x-java-source" to "java",
        "text/x-c" to "c",
        "text/x-csrc" to "c",
        "text/x-c++src" to "cpp",
        "application/x-sh" to "sh",
        "text/x-shellscript" to "sh",
        "application/x-shellscript" to "sh",
        "application/x-httpd-php" to "php",
        "text/x-php" to "php",
        "text/x-ruby" to "rb",
        "application/x-ruby" to "rb",
        "text/x-go" to "go",
        "text/x-rustsrc" to "rs",
        "application/typescript" to "ts",
        "text/typescript" to "ts",
        "text/x-perl" to "pl",
        "application/sql" to "sql",
        "text/x-sql" to "sql",
        "application/toml" to "toml",
        "application/x-tex" to "tex",
        "text/x-tex" to "tex",
        "text/tab-separated-values" to "tsv",
        "application/x-ini" to "ini",
        "text/x-log" to "log",
        // The font and model companions beside the
        // woff/woff2/ttf/otf fonts and the glTF models
        // above: a font collection or embedded font, an
        // STL, OBJ, Collada, USDZ, X3D or 3MF model, a
        // Blender or SketchUp scene, or a DWG, DXF,
        // STEP or IGES drawing named without an
        // extension saved extensionless — the USDZ and
        // Collada as plain zip and xml by their
        // suffixes — and nothing opens it by extension.
        "font/collection" to "ttc",
        "application/vnd.ms-fontobject" to "eot",
        "application/font-woff" to "woff",
        "application/x-font-woff" to "woff",
        "application/x-font-ttf" to "ttf",
        "application/x-font-otf" to "otf",
        "model/stl" to "stl",
        "application/sla" to "stl",
        "model/obj" to "obj",
        "model/vnd.collada+xml" to "dae",
        "model/vnd.usdz+zip" to "usdz",
        "model/x3d+xml" to "x3d",
        "model/x3d+binary" to "x3db",
        "model/x3d+vrml" to "x3dv",
        "application/vnd.ms-3mfdocument" to "3mf",
        "application/x-blender" to "blend",
        "application/vnd.sketchup.skp" to "skp",
        "model/u3d" to "u3d",
        "image/vnd.dwg" to "dwg",
        "application/acad" to "dwg",
        "image/x-dwg" to "dwg",
        "image/vnd.dxf" to "dxf",
        "application/dxf" to "dxf",
        "model/step" to "step",
        "application/step" to "stp",
        "model/iges" to "igs",
        "application/iges" to "igs",
        "application/x-3ds" to "3ds",
        "image/x-3ds" to "3ds",
        // No certificate, key or signature type named
        // its extension: a CA or user certificate, a
        // PEM file, a PKCS#8, PKCS#12 or PKCS#7 bundle,
        // a certificate request or revocation list, or
        // a PGP key, signature or encrypted file named
        // without an extension saved extensionless, and
        // nothing opens it by extension.
        "application/x-x509-ca-cert" to "crt",
        "application/x-x509-user-cert" to "crt",
        "application/pkix-cert" to "cer",
        "application/x-pem-file" to "pem",
        "application/pkcs8" to "p8",
        "application/pkcs8-encrypted" to "p8e",
        "application/x-pkcs12" to "p12",
        "application/pkcs12" to "p12",
        "application/x-pkcs7-certificates" to "p7b",
        "application/x-pkcs7-certreqresp" to "p7r",
        "application/pkcs7-mime" to "p7m",
        "application/pkcs7-signature" to "p7s",
        "application/x-pkcs7-signature" to "p7s",
        "application/pkcs10" to "p10",
        "application/pkix-crl" to "crl",
        "application/x-pkix-crl" to "crl",
        "application/pgp-keys" to "asc",
        "application/pgp-signature" to "sig",
        "application/pgp-encrypted" to "pgp",
        "application/vnd.ms-pki.seccat" to "cat",
        "image/x-canon-cr2" to "cr2",
        "image/x-canon-crw" to "crw",
        "image/x-nikon-nef" to "nef",
        "image/x-sony-arw" to "arw",
        "image/x-adobe-dng" to "dng",
        "image/x-fuji-raf" to "raf",
        "image/x-olympus-orf" to "orf",
        "image/x-panasonic-rw2" to "rw2",
        "image/x-pentax-pef" to "pef",
        "image/x-sigma-x3f" to "x3f",
        "image/x-tga" to "tga",
        "image/x-targa" to "tga",
        "image/vnd.radiance" to "hdr",
        "image/x-exr" to "exr",
        "image/jp2" to "jp2",
        "image/jpx" to "jpx",
        "image/vnd.ms-photo" to "jxr",
        "image/vnd.djvu" to "djvu",
        "image/x-djvu" to "djvu",
        // The message, calendar and contact companions
        // beside the calendar and vCard types above: a
        // saved email, a mailbox, an Outlook message, a
        // TNEF bundle or a web archive, a vCard or
        // vCalendar in its other spellings, an xCal, jCal,
        // xCard or jCard, or an LDIF directory entry named
        // without an extension saved extensionless — the
        // xCal and jCal as plain xml and json by their
        // suffixes — and nothing opens it by extension.
        "message/rfc822" to "eml",
        "application/mbox" to "mbox",
        "application/vnd.ms-outlook" to "msg",
        "application/vnd.ms-tnef" to "tnef",
        "application/ms-tnef" to "tnef",
        "application/x-mimearchive" to "mhtml",
        "text/x-vcard" to "vcf",
        "text/x-vcalendar" to "vcs",
        "application/calendar+xml" to "xcs",
        "application/calendar+json" to "jcal",
        "application/vcard+xml" to "xcard",
        "application/vcard+json" to "jcard",
        "application/ics" to "ics",
        "text/x-icalendar" to "ics",
        "application/x-ldif" to "ldif",
        "text/x-ldif" to "ldif",
        // The scientific and map-data companions beside
        // the GeoJSON, GPX and KML types above: a
        // GeoPackage, an HDF or HDF5 dataset, a netCDF
        // or FITS file, a protein, molecule or crystal
        // file, a MusicXML score or a playlist named
        // without an extension saved extensionless —
        // the score as plain xml by its suffix — and
        // nothing opens it by extension.
        "application/geopackage+sqlite3" to "gpkg",
        "application/vnd.geo+json" to "geojson",
        "application/x-hdf" to "hdf",
        "application/x-hdf5" to "h5",
        "application/x-netcdf" to "nc",
        "application/fits" to "fits",
        "image/fits" to "fits",
        "chemical/x-pdb" to "pdb",
        "chemical/x-xyz" to "xyz",
        "chemical/x-mdl-molfile" to "mol",
        "chemical/x-cml" to "cml",
        "chemical/x-cif" to "cif",
        "application/vnd.recordare.musicxml+xml" to "musicxml",
        "application/vnd.recordare.musicxml" to "mxl",
        "audio/x-scpls" to "pls",
        "application/pls+xml" to "pls",
        // The print and design companions beside the
        // Photoshop and GIMP pictures above: a PostScript
        // page, a Scribus layout, an Xfig or KIllustrator
        // drawing, a CorelDRAW picture, pattern, template
        // or Photo-Paint file, or a legacy raster named
        // without an extension saved extensionless, and
        // nothing opens it by extension.
        "application/postscript" to "ps",
        "application/vnd.scribus" to "sla",
        "application/x-xfig" to "fig",
        "application/x-killustrator" to "kil",
        "image/x-coreldraw" to "cdr",
        "image/x-coreldrawpattern" to "pat",
        "image/x-coreldrawtemplate" to "cdt",
        "image/x-corelphotopaint" to "cpt",
        "image/x-cmu-raster" to "ras",
        "image/x-rgb" to "rgb",
        "image/x-xwindowdump" to "xwd",
        "image/x-jng" to "jng",
        "image/x-jg" to "art",
        // The rest of the office family beside the
        // common documents above: an OpenDocument
        // database, chart, image, master or web document
        // or its template, an Apple Pages, Numbers or
        // Keynote file, an XPS page, a WordPerfect,
        // AbiWord or Gnumeric file, a compiled help,
        // project or theme file, or a macro-enabled
        // add-in, slide or template named without an
        // extension saved extensionless, and nothing
        // opens it by extension. The macro-enabled
        // spellings are keyed lowercase because the
        // lookup lowercases the type it is handed, and
        // the long keynote, numbers and gnumeric
        // extensions join the long real extensions
        // above so a name carrying one gains no second.
        "application/vnd.oasis.opendocument.base" to "odb",
        "application/vnd.oasis.opendocument.chart" to "odc",
        "application/vnd.oasis.opendocument.chart-template" to "otc",
        "application/vnd.oasis.opendocument.image" to "odi",
        "application/vnd.oasis.opendocument.image-template" to "oti",
        "application/vnd.oasis.opendocument.text-master" to "odm",
        "application/vnd.oasis.opendocument.text-master-template" to "otm",
        "application/vnd.oasis.opendocument.text-web" to "oth",
        "application/vnd.apple.pages" to "pages",
        "application/vnd.apple.numbers" to "numbers",
        "application/vnd.apple.keynote" to "keynote",
        "application/vnd.ms-xpsdocument" to "xps",
        "application/oxps" to "oxps",
        "application/vnd.wordperfect" to "wpd",
        "application/x-abiword" to "abw",
        "application/x-gnumeric" to "gnumeric",
        "application/vnd.ms-htmlhelp" to "chm",
        "application/vnd.ms-project" to "mpp",
        "application/vnd.ms-officetheme" to "thmx",
        "application/vnd.openxmlformats-officedocument.presentationml.slide" to "sldx",
        "application/vnd.ms-excel.addin.macroenabled.12" to "xlam",
        "application/vnd.ms-powerpoint.addin.macroenabled.12" to "ppam",
        "application/vnd.ms-powerpoint.slide.macroenabled.12" to "sldm",
        "application/vnd.ms-powerpoint.template.macroenabled.12" to "potm",
        // The rest of the picture family beside the
        // common images above: an animated PNG, an AVIF
        // or HEIF sequence, a KTX texture, a PCX, WMF,
        // EMF or CGM drawing, a DPX frame, a wireless
        // bitmap, a Valve texture, an Epson raw beside
        // the other camera raws, or a JPEG XR or JPM
        // page named without an extension saved
        // extensionless, and nothing opens it by
        // extension.
        "image/apng" to "apng",
        "image/avci" to "avci",
        "image/avcs" to "avcs",
        "image/heic-sequence" to "heics",
        "image/heif-sequence" to "heifs",
        "image/ktx" to "ktx",
        "image/ktx2" to "ktx2",
        "image/vnd.zbrush.pcx" to "pcx",
        "image/wmf" to "wmf",
        "image/emf" to "emf",
        "image/cgm" to "cgm",
        "image/dpx" to "dpx",
        "image/vnd.wap.wbmp" to "wbmp",
        "image/vnd.valve.source.texture" to "vtf",
        "image/x-epson-erf" to "erf",
        "image/jxr" to "jxr",
        "image/jpm" to "jpm",
        "image/vnd.ms-modi" to "mdi",
        // The rest of the sound and movie family beside
        // the common audio and video above: an AC3, DTS
        // or MLP surround track, a wideband AMR or GSM
        // voice file, a RealAudio or Windows Media
        // playlist, a SID tune, a DV or Motion JPEG 2000
        // clip, an ISO segment, a Bink or Smacker game
        // movie, an MNG animation, or a Flash movie
        // named without an extension saved
        // extensionless, and nothing opens it by
        // extension.
        "audio/ac3" to "ac3",
        "audio/amr-wb" to "awb",
        "audio/vnd.dts" to "dts",
        "audio/vnd.dts.hd" to "dtshd",
        "audio/vnd.dolby.mlp" to "mlp",
        "audio/x-pn-realaudio" to "ra",
        "audio/x-gsm" to "gsm",
        "audio/x-ms-wax" to "wax",
        "audio/mpegurl" to "m3u",
        "audio/prs.sid" to "sid",
        "audio/sp-midi" to "mid",
        "video/dv" to "dv",
        "video/iso.segment" to "m4s",
        "video/mj2" to "mj2",
        "video/vnd.radgamettools.bink" to "bik",
        "video/vnd.radgamettools.smacker" to "smk",
        "video/x-mng" to "mng",
        "video/x-ms-wm" to "wm",
        "video/x-ms-wmx" to "wmx",
        "video/x-ms-wvx" to "wvx",
        "application/x-shockwave-flash" to "swf",
        // The rest of the code family beside the common
        // source files above: a C#, Kotlin, Swift,
        // Scala, Haskell, Lua, Erlang, Elixir, Clojure,
        // Groovy or Dart source, a diff, an awk or
        // assembly file, or a BibTeX, Texinfo, DVI or
        // LaTeX document named without an extension
        // saved extensionless, and nothing opens it by
        // extension.
        "text/x-csharp" to "cs",
        "text/x-kotlin" to "kt",
        "text/x-swift" to "swift",
        "text/x-scala" to "scala",
        "text/x-haskell" to "hs",
        "text/x-literate-haskell" to "lhs",
        "text/x-lua" to "lua",
        "application/x-lua" to "lua",
        "text/x-diff" to "diff",
        "application/x-awk" to "awk",
        "text/x-awk" to "awk",
        "text/x-asm" to "asm",
        "text/x-erlang" to "erl",
        "text/x-elixir" to "ex",
        "text/x-clojure" to "clj",
        "text/x-groovy" to "groovy",
        "text/x-dart" to "dart",
        "text/x-bibtex" to "bib",
        "application/x-texinfo" to "texi",
        "application/x-dvi" to "dvi",
        "application/x-latex" to "latex",
        // The feed and linked-data family: judged by
        // the structured suffix alone an Atom or RSS
        // feed, an RDF graph, a JSON-LD document, a
        // SPARQL result, a SARIF report, a citation
        // style, a Metalink or a GML map saved as
        // plain xml or json, and the Turtle,
        // N-Triples, N-Quads, TriG, Notation3, SPARQL
        // query, SPDX, chess, genealogy, Graphviz or
        // Go game file beside them saved
        // extensionless — nothing opens any of them
        // by extension.
        "application/atom+xml" to "atom",
        "application/rss+xml" to "rss",
        "application/x-rss+xml" to "rss",
        "application/rdf+xml" to "rdf",
        "application/ld+json" to "jsonld",
        "application/n-triples" to "nt",
        "application/n-quads" to "nq",
        "application/trig" to "trig",
        "text/turtle" to "ttl",
        "text/n3" to "n3",
        "application/sparql-query" to "rq",
        "application/sparql-results+xml" to "srx",
        "application/sarif+json" to "sarif",
        "text/spdx" to "spdx",
        "application/vnd.citationstyles.style+xml" to "csl",
        "application/vnd.chess-pgn" to "pgn",
        "text/vnd.familysearch.gedcom" to "ged",
        "application/vnd.familysearch.gedcom+zip" to "gdz",
        "application/metalink4+xml" to "meta4",
        "application/vnd.openstreetmap.data+xml" to "osm",
        "application/gml+xml" to "gml",
        "text/vnd.graphviz" to "gv",
        "application/x-go-sgf" to "sgf",
        // The legacy office companions beside the
        // current documents above: a Lotus 1-2-3,
        // Approach, Freelance, Notes, Organizer,
        // ScreenCam or Word Pro file, a StarDivision
        // calc, chart, draw, impress, math or writer
        // file, or a Sun XML document or template named
        // without an extension saved extensionless, and
        // nothing opens it by extension.
        "application/vnd.lotus-1-2-3" to "123",
        "application/vnd.lotus-approach" to "apr",
        "application/vnd.lotus-freelance" to "prz",
        "application/vnd.lotus-notes" to "nsf",
        "application/vnd.lotus-organizer" to "or3",
        "application/vnd.lotus-screencam" to "scm",
        "application/vnd.lotus-wordpro" to "lwp",
        "application/vnd.stardivision.calc" to "sdc",
        "application/vnd.stardivision.chart" to "sds",
        "application/vnd.stardivision.draw" to "sda",
        "application/vnd.stardivision.impress" to "sdd",
        "application/vnd.stardivision.math" to "smf",
        "application/vnd.stardivision.writer" to "sdw",
        "application/vnd.stardivision.writer-global" to "sgl",
        "application/vnd.sun.xml.calc" to "sxc",
        "application/vnd.sun.xml.calc.template" to "stc",
        "application/vnd.sun.xml.draw" to "sxd",
        "application/vnd.sun.xml.draw.template" to "std",
        "application/vnd.sun.xml.impress" to "sxi",
        "application/vnd.sun.xml.impress.template" to "sti",
        "application/vnd.sun.xml.math" to "sxm",
        "application/vnd.sun.xml.writer" to "sxw",
        "application/vnd.sun.xml.writer.global" to "sxg",
        "application/vnd.sun.xml.writer.template" to "stw",
        // The KDE, Collabio and Fujitsu office
        // companions beside the legacy documents
        // above: a KWord, KSpread, KPresenter, Karbon,
        // KChart, KFormula, Kivio or Kontour file, a
        // Collabio document, spreadsheet or
        // presentation, a Fujitsu Oasys file, or a
        // Fuji Xerox DocuWorks file named without an
        // extension saved extensionless, and nothing
        // opens it by extension.
        "application/vnd.kde.kword" to "kwd",
        "application/vnd.kde.kspread" to "ksp",
        "application/vnd.kde.kpresenter" to "kpr",
        "application/vnd.kde.karbon" to "karbon",
        "application/vnd.kde.kchart" to "chrt",
        "application/vnd.kde.kformula" to "kfo",
        "application/vnd.kde.kivio" to "flw",
        "application/vnd.kde.kontour" to "kon",
        "application/vnd.collabio.xodocuments.document" to "xodt",
        "application/vnd.collabio.xodocuments.document-template" to "xott",
        "application/vnd.collabio.xodocuments.spreadsheet" to "xods",
        "application/vnd.collabio.xodocuments.spreadsheet-template" to "xots",
        "application/vnd.collabio.xodocuments.presentation" to "xodp",
        "application/vnd.collabio.xodocuments.presentation-template" to "xotp",
        "application/vnd.fujitsu.oasys" to "oas",
        "application/vnd.fujitsu.oasys2" to "oa2",
        "application/vnd.fujitsu.oasys3" to "oa3",
        "application/vnd.fujitsu.oasysgp" to "fg5",
        "application/vnd.fujitsu.oasysprs" to "bh2",
        "application/vnd.fujixerox.ddd" to "ddd",
        "application/vnd.fujixerox.docuworks" to "xdw",
        "application/vnd.fujixerox.docuworks.binder" to "xbd",
        "application/vnd.fujixerox.docuworks.container" to "xct",
        // The legacy Microsoft, Adobe and desktop-
        // publishing companions beside the current
        // documents above: a Works document, Windows
        // Media playlist or skin, Access database,
        // Adobe form or package, Director movie,
        // FrameMaker, QuarkXPress, Vectorworks or Xara
        // file named without an extension saved
        // extensionless (the Adobe XML form as plain
        // xml by its suffix), and nothing opens it by
        // extension.
        "application/vnd.ms-works" to "wps",
        "application/vnd.ms-wpl" to "wpl",
        "application/vnd.ms-artgalry" to "cil",
        "application/vnd.ms-ims" to "ims",
        "application/vnd.ms-lrm" to "lrm",
        "application/x-ms-wmd" to "wmd",
        "application/x-ms-wmz" to "wmz",
        "application/msaccess" to "mdb",
        "application/vnd.adobe.formscentral.fcdt" to "fcdt",
        "application/vnd.adobe.fxp" to "fxp",
        "application/vnd.adobe.xdp+xml" to "xdp",
        "application/futuresplash" to "spl",
        "application/hta" to "hta",
        "application/mac-binhex40" to "hqx",
        "application/mac-compactpro" to "cpt",
        "application/x-director" to "dcr",
        "application/vnd.framemaker" to "fm",
        "application/vnd.mif" to "mif",
        "application/x-freemind" to "mm",
        "application/vnd.quark.quarkxpress" to "qxd",
        "application/vnd.vectorworks" to "vwx",
        "application/vnd.xara" to "xar",
        // The game and learning companions: a Doom WAD,
        // Nintendo ROM, Unity web build, Valve material
        // or compiled map, StepMania package or
        // stepchart, Clonk group, OpenBlox game,
        // DeSmuME movie, Anki deck, GeoGebra file,
        // Kahootz or Kidspiration file, SMART Notebook
        // or Teacher file, Cinderella construction, or
        // Wolfram Mathematica notebook or player file
        // named without an extension saved
        // extensionless, and nothing opens it by
        // extension.
        "application/x-doom" to "wad",
        "application/vnd.nintendo.nitro.rom" to "nds",
        "application/vnd.nintendo.snes.rom" to "sfc",
        "application/vnd.unity" to "unityweb",
        "application/vnd.valve.source.material" to "vmt",
        "model/vnd.valve.source.compiled-map" to "bsp",
        "application/vnd.stepmania.package" to "smzip",
        "application/vnd.stepmania.stepchart" to "sm",
        "application/vnd.clonk.c4group" to "c4g",
        "application/vnd.openblox.game-binary" to "obg",
        "application/vnd.openblox.game+xml" to "obgx",
        "application/vnd.desmume.movie" to "dsm",
        "application/vnd.anki" to "apkg",
        "application/vnd.geogebra.file" to "ggb",
        "application/vnd.geogebra.slides" to "ggs",
        "application/vnd.geogebra.tool" to "ggt",
        "application/vnd.kahootz" to "ktz",
        "application/vnd.kidspiration" to "kia",
        "application/vnd.smart.notebook" to "notebook",
        "application/vnd.smart.teacher" to "teacher",
        "application/vnd.cinderella" to "cdy",
        "application/vnd.wolfram.mathematica" to "nb",
        "application/vnd.wolfram.player" to "nbp",
        // The package, data and developer companions:
        // an Arrow data file or stream, a packet
        // capture, a Firefox or Symbian package, a
        // Java Web Start, class, serialized or Python
        // bytecode file, an object file, an Android
        // OTA or OpenOffice extension package, a
        // widget, a C shell, Tcl, LilyPond,
        // CoffeeScript, Gentoo or Scilab file named
        // without an extension saved extensionless,
        // and nothing opens it by extension.
        "application/vnd.apache.arrow.file" to "arrow",
        "application/vnd.apache.arrow.stream" to "arrows",
        "application/vnd.tcpdump.pcap" to "pcap",
        "application/x-xpinstall" to "xpi",
        "application/vnd.symbian.install" to "sis",
        "application/x-java-jnlp-file" to "jnlp",
        "application/java-vm" to "class",
        "application/java-serialized-object" to "ser",
        "application/x-python-code" to "pyc",
        "application/x-object" to "o",
        "application/vnd.android.ota" to "ota",
        "application/vnd.openofficeorg.extension" to "oxt",
        "application/widget" to "wgt",
        "application/x-csh" to "csh",
        "text/x-csh" to "csh",
        "application/x-tcl" to "tcl",
        "text/x-tcl" to "tcl",
        "text/x-lilypond" to "ly",
        "application/vnd.coffeescript" to "coffee",
        "application/vnd.gentoo.ebuild" to "ebuild",
        "application/vnd.gentoo.eclass" to "eclass",
        "application/vnd.gentoo.xpak" to "xpak",
        "application/x-scilab" to "sci",
        "application/x-scilab-xcos" to "xcos",
        // The chemical companions beside the protein,
        // molecule and crystal files above: an
        // Alchemy, CACHE, Cactvs, ChemDraw or Chem3D
        // file, a CMDF, Compass, CrossFire, CSML, CTX
        // or CXF file, an EMBL sequence, a Galactic
        // spectrum, a GAMESS or Gaussian input,
        // checkpoint, cube or log file, a GCG or
        // GenBank sequence, a HIN file, or an IsoStar
        // file named without an extension saved
        // extensionless, and nothing opens it by
        // extension.
        "chemical/x-alchemy" to "alc",
        "chemical/x-cache" to "cac",
        "chemical/x-cache-csf" to "csf",
        "chemical/x-cactvs-binary" to "cbin",
        "chemical/x-cdx" to "cdx",
        "chemical/x-chem3d" to "c3d",
        "chemical/x-chemdraw" to "chm",
        "chemical/x-cmdf" to "cmdf",
        "chemical/x-compass" to "cpa",
        "chemical/x-crossfire" to "bsd",
        "chemical/x-csml" to "csml",
        "chemical/x-ctx" to "ctx",
        "chemical/x-cxf" to "cxf",
        "chemical/x-embl-dl-nucleotide" to "emb",
        "chemical/x-galactic-spc" to "spc",
        "chemical/x-gamess-input" to "inp",
        "chemical/x-gaussian-checkpoint" to "fch",
        "chemical/x-gaussian-cube" to "cub",
        "chemical/x-gaussian-input" to "gau",
        "chemical/x-gaussian-log" to "gal",
        "chemical/x-gcg8-sequence" to "gcg",
        "chemical/x-genbank" to "gen",
        "chemical/x-hin" to "hin",
        "chemical/x-isostar" to "istr",
        // The remaining chemical companions: a JCAMP
        // spectrum, Kinemage, MacMolecule or
        // MacroModel file, an MDL RD, RXN, SD or TGF
        // file, an mmCIF, MOPAC graph, input, output
        // or vibration file, an NCBI ASN.1 file, a
        // Rosdal, Swiss-Prot, VAMAS, VMD or Xtel file
        // named without an extension saved
        // extensionless, and nothing opens it by
        // extension.
        "chemical/x-jcamp-dx" to "jdx",
        "chemical/x-kinemage" to "kin",
        "chemical/x-macmolecule" to "mcm",
        "chemical/x-macromodel-input" to "mmod",
        "chemical/x-mdl-rdfile" to "rd",
        "chemical/x-mdl-rxnfile" to "rxn",
        "chemical/x-mdl-sdfile" to "sd",
        "chemical/x-mdl-tgf" to "tgf",
        "chemical/x-mmcif" to "mcif",
        "chemical/x-mopac-graph" to "gpt",
        "chemical/x-mopac-input" to "mop",
        "chemical/x-mopac-out" to "moo",
        "chemical/x-mopac-vib" to "mvb",
        "chemical/x-ncbi-asn1" to "asn",
        "chemical/x-ncbi-asn1-ascii" to "prt",
        "chemical/x-ncbi-asn1-binary" to "val",
        "chemical/x-ncbi-asn1-spec" to "asn",
        "chemical/x-rosdal" to "ros",
        "chemical/x-swissprot" to "sw",
        "chemical/x-vamas-iso14976" to "vms",
        "chemical/x-vmd" to "vmd",
        "chemical/x-xtel" to "xtel",
        // The remaining model companions beside the
        // glTF, STL, OBJ, Collada, USDZ, X3D and STEP
        // models above: a JT, mesh, material or PRC
        // file, a STEP XML, zip or XML-zip file, a
        // Bary, CLD, DWF, GDL, GTW, MoML, MTS or
        // OpenGEX file, a Pytha, SAP VDS, USDA or
        // VTU file, a VRML world, or an X3D
        // fast-infoset or VRML file named without an
        // extension saved extensionless (the STEP
        // and MoML XML and zip spellings as plain
        // xml or zip by suffix), and nothing opens
        // it by extension.
        "model/jt" to "jt",
        "model/mesh" to "msh",
        "model/mtl" to "mtl",
        "model/prc" to "prc",
        "model/step+xml" to "stpx",
        "model/step+zip" to "stpz",
        "model/step-xml+zip" to "stpxz",
        "model/vnd.bary" to "bary",
        "model/vnd.cld" to "cld",
        "model/vnd.dwf" to "dwf",
        "model/vnd.gdl" to "gdl",
        "model/vnd.gtw" to "gtw",
        "model/vnd.moml+xml" to "moml",
        "model/vnd.mts" to "mts",
        "model/vnd.opengex" to "ogex",
        "model/vnd.pytha.pyox" to "pyox",
        "model/vnd.sap.vds" to "vds",
        "model/vnd.usda" to "usda",
        "model/vnd.vtu" to "vtu",
        "model/vrml" to "wrl",
        "model/x3d+fastinfoset" to "x3db",
        "model/x3d-vrml" to "x3dv",
        // More image companions beside the common
        // pictures above: an ACES, DICOM RLE, HEIF
        // JPEG 2000 or HSJ2 picture, an IEF, JPEG
        // 2000 codestream, JPEG-LS, JPEG XT or
        // HTJ2K picture, a JPEG XR or JPEG XS
        // picture, a BTIF, PTI or TIFF-FX picture,
        // or an AirZip, DECE, FastBidSheet or
        // FlashPix picture named without an
        // extension saved extensionless, and
        // nothing opens it by extension.
        "image/aces" to "exr",
        "image/dicom-rle" to "drle",
        "image/hej2k" to "hej2",
        "image/hsj2" to "hsj2",
        "image/ief" to "ief",
        "image/j2c" to "j2c",
        "image/jls" to "jls",
        "image/jph" to "jph",
        "image/jphc" to "jhc",
        "image/jxra" to "jxra",
        "image/jxrs" to "jxrs",
        "image/jxs" to "jxs",
        "image/jxsc" to "jxsc",
        "image/jxsi" to "jxsi",
        "image/jxss" to "jxss",
        "image/prs.btif" to "btif",
        "image/prs.pti" to "pti",
        "image/tiff-fx" to "tfx",
        "image/vnd.airzip.accelerator.azv" to "azv",
        "image/vnd.dece.graphic" to "uvi",
        "image/vnd.fastbidsheet" to "fbs",
        "image/vnd.fpx" to "fpx",
        // The last image companions, the global
        // message types and the multipart types:
        // an FST, Fujixerox EDMICS, PGB, PCO B16,
        // sealed PNG/GIF/JPEG, Tencent TAP or XIFF
        // picture, a global message, delivery
        // status, disposition notification or header
        // file, or a Bint med-plus or voice-message
        // file named without an extension saved
        // extensionless, and nothing opens it by
        // extension.
        "image/vnd.fst" to "fst",
        "image/vnd.fujixerox.edmics-mmr" to "mmr",
        "image/vnd.fujixerox.edmics-rlc" to "rlc",
        "image/vnd.globalgraphics.pgb" to "pgb",
        "image/vnd.pco.b16" to "b16",
        "image/vnd.sealed.png" to "spng",
        "image/vnd.sealedmedia.softseal.gif" to "sgif",
        "image/vnd.sealedmedia.softseal.jpg" to "sjpg",
        "image/vnd.tencent.tap" to "tap",
        "image/vnd.xiff" to "xif",
        "message/global" to "u8msg",
        "message/global-delivery-status" to "u8dsn",
        "message/global-disposition-notification" to "u8mdn",
        "message/global-headers" to "u8hdr",
        "multipart/vnd.bint.med-plus" to "bmed",
        "multipart/voice-message" to "vpm",
        // The text companions beside plain text,
        // HTML, CSS, Markdown and CSV above: an app
        // cache manifest, CQL query, CSV schema, DNS
        // zone, GFF3 feature, JCR node definition,
        // Mizar, provenance, reStructuredText, lines
        // tag, SGML, SHACL, ShEx or TeXmacs file, a
        // URI list, ABC notation, ASCII art, curl,
        // Debian copyright, DMClientScript, theme
        // descriptor, FLT, Fly or Flexstor file
        // named without an extension saved
        // extensionless, and nothing opens it by
        // extension. The long appcache and
        // copyright extensions join the long real
        // extensions above, so a name carrying one
        // gains no second.
        "text/cache-manifest" to "appcache",
        "text/cql" to "cql",
        "text/csv-schema" to "csvs",
        "text/dns" to "soa",
        "text/gff3" to "gff3",
        "text/jcr-cnd" to "cnd",
        "text/mizar" to "miz",
        "text/provenance-notation" to "provn",
        "text/prs.fallenstein.rst" to "rst",
        "text/prs.lines.tag" to "tag",
        "text/sgml" to "sgml",
        "text/shaclc" to "shaclc",
        "text/shex" to "shex",
        "text/texmacs" to "tm",
        "text/uri-list" to "uris",
        "text/vnd.abc" to "abc",
        "text/vnd.ascii-art" to "ascii",
        "text/vnd.curl" to "curl",
        "text/vnd.debian.copyright" to "copyright",
        "text/vnd.dmclientscript" to "dms",
        "text/vnd.esmertec.theme-descriptor" to "jtd",
        "text/vnd.ficlab.flt" to "flt",
        "text/vnd.fly" to "fly",
        "text/vnd.fmi.flexstor" to "flx",
        // The remaining text types: a troff, Hans,
        // HGL, 3DML, Spot, media-package,
        // commcenter, WarpScript, SOSI or Java ME
        // descriptor file, a Qt Linguist, WAP SI,
        // SL, WML or WMLScript file, a WGSL
        // shader, or a Boo, C/C++ header, component,
        // D, Java, moc, Pascal, GCD, setext, SFV or
        // shell file named without an extension
        // saved extensionless, and nothing opens it
        // by extension.
        "text/troff" to "t",
        "text/vnd.a" to "a",
        "text/vnd.exchangeable" to "vfk",
        "text/vnd.hans" to "hans",
        "text/vnd.hgl" to "hgl",
        "text/vnd.in3d.3dml" to "3dml",
        "text/vnd.in3d.spot" to "spot",
        "text/vnd.ms-mediapackage" to "mpf",
        "text/vnd.net2phone.commcenter.command" to "ccc",
        "text/vnd.senx.warpscript" to "mc2",
        "text/vnd.sosi" to "sos",
        "text/vnd.sun.j2me.app-descriptor" to "jad",
        "text/vnd.trolltech.linguist" to "ts",
        "text/vnd.wap.si" to "si",
        "text/vnd.wap.sl" to "sl",
        "text/vnd.wap.wml" to "wml",
        "text/vnd.wap.wmlscript" to "wmls",
        "text/wgsl" to "wgsl",
        "text/x-boo" to "boo",
        "text/x-c++hdr" to "hpp",
        "text/x-chdr" to "h",
        "text/x-component" to "htc",
        "text/x-dsrc" to "d",
        "text/x-java" to "java",
        "text/x-moc" to "moc",
        "text/x-pascal" to "pas",
        "text/x-pcs-gcd" to "gcd",
        "text/x-setext" to "etx",
        "text/x-sfv" to "sfv",
        "text/x-sh" to "sh",
        // The remaining audio types: a 32k ADPCM,
        // Annodex, ASC, ATRAC, Csound, DLS, EVRC,
        // iLBC, L16, MHAS, mobile XMF, SMV, SOFA or
        // USAC file, or an Audiokoz, DECE, Digital
        // Winds, Everad, Lucent, PlayReady, Nortel,
        // Nuera, PreSonus, RIP, sealed MPEG or SD2
        // file named without an extension saved
        // extensionless, and nothing opens it by
        // extension.
        "audio/32kadpcm" to "726",
        "audio/annodex" to "axa",
        "audio/asc" to "acn",
        "audio/atrac-advanced-lossless" to "aal",
        "audio/atrac-x" to "atx",
        "audio/atrac3" to "at3",
        "audio/csound" to "csd",
        "audio/dls" to "dls",
        "audio/evrc" to "evc",
        "audio/evrc-qcp" to "qcp",
        "audio/evrcb" to "evb",
        "audio/evrcnw" to "enw",
        "audio/evrcwb" to "evw",
        "audio/ilbc" to "lbc",
        "audio/l16" to "l16",
        "audio/mhas" to "mhas",
        "audio/mobile-xmf" to "mxmf",
        "audio/smv" to "smv",
        "audio/sofa" to "sofa",
        "audio/usac" to "loas",
        "audio/vnd.audiokoz" to "koz",
        "audio/vnd.dece.audio" to "uva",
        "audio/vnd.digital-winds" to "eol",
        "audio/vnd.everad.plj" to "plj",
        "audio/vnd.lucent.voice" to "lvp",
        "audio/vnd.ms-playready.media.pya" to "pya",
        "audio/vnd.nortel.vbk" to "vbk",
        "audio/vnd.nuera.ecelp4800" to "ecelp4800",
        "audio/vnd.nuera.ecelp7470" to "ecelp7470",
        "audio/vnd.nuera.ecelp9600" to "ecelp9600",
        "audio/vnd.presonus.multitrack" to "multitrack",
        "audio/vnd.rip" to "rip",
        "audio/vnd.sealedmedia.softseal.mpeg" to "smp3",
        "audio/x-sd2" to "sd2",
        // The remaining video types: an Annodex, FLI
        // or GL clip, a DECE, DVB, FVT, MPEG URL,
        // PlayReady, Nokia, sealed, Vivo or YouTube
        // file, or an LA-ASF or SGI movie named
        // without an extension saved extensionless,
        // and nothing opens it by extension.
        "video/annodex" to "axv",
        "video/fli" to "fli",
        "video/gl" to "gl",
        "video/vnd.dece.hd" to "uvh",
        "video/vnd.dece.mobile" to "uvm",
        "video/vnd.dece.mp4" to "uvu",
        "video/vnd.dece.pd" to "uvp",
        "video/vnd.dece.sd" to "uvs",
        "video/vnd.dece.video" to "uvv",
        "video/vnd.dvb.file" to "dvb",
        "video/vnd.fvt" to "fvt",
        "video/vnd.mpegurl" to "mxu",
        "video/vnd.ms-playready.media.pyv" to "pyv",
        "video/vnd.nokia.interleaved-multimedia" to "nim",
        "video/vnd.sealed.mpeg1" to "smpg",
        "video/vnd.sealed.mpeg4" to "s14",
        "video/vnd.sealed.swf" to "sswf",
        "video/vnd.sealedmedia.softseal.mov" to "smov",
        "video/vnd.vivo" to "viv",
        "video/vnd.youtube.yt" to "yt",
        "video/x-la-asf" to "lsf",
        "video/x-sgi-movie" to "movie",
        // The first application types: an A2L, AML,
        // Andrew inset, Annodex, ATF, ATFX, Atom
        // category, deleted-entry, service or
        // service-document file, an ATSC DWD, HELD
        // or RSAT file, an ATXML or auth-policy
        // file, an AutomationML or BACnet package,
        // a BBN or CCCEX file, or a CCMP, CCXML or
        // CDFX file named without an extension
        // saved extensionless, and nothing opens
        // it by extension.
        "application/a2l" to "a2l",
        "application/aml" to "aml",
        "application/andrew-inset" to "ez",
        "application/annodex" to "anx",
        "application/atf" to "atf",
        "application/atfx" to "atfx",
        "application/atomcat+xml" to "atomcat",
        "application/atomdeleted+xml" to "atomdeleted",
        "application/atomserv+xml" to "atomsrv",
        "application/atomsvc+xml" to "atomsvc",
        "application/atsc-dwd+xml" to "dwd",
        "application/atsc-held+xml" to "held",
        "application/atsc-rsat+xml" to "rsat",
        "application/atxml" to "atxml",
        "application/auth-policy+xml" to "apxml",
        "application/automationml-amlx+zip" to "amlx",
        "application/bacnet-xdd+zip" to "xdd",
        "application/bbolin" to "lin",
        "application/cccex" to "c3ex",
        "application/ccmp+xml" to "ccmp",
        "application/ccxml+xml" to "ccxml",
        "application/cdfx+xml" to "cdfx",
        // The next application types: a CDMI
        // capability, container, domain, object or
        // queue file, a CEA, CellML, CLR, clue, CMS,
        // CPL, CSR-attributes, CU-SeeMe or CWL file,
        // a DASH delta, DAV mount, DCD, DICOM, DII,
        // DIT or DSKPP file named without an
        // extension saved extensionless, and nothing
        // opens it by extension.
        "application/cdmi-capability" to "cdmia",
        "application/cdmi-container" to "cdmic",
        "application/cdmi-domain" to "cdmid",
        "application/cdmi-object" to "cdmio",
        "application/cdmi-queue" to "cdmiq",
        "application/cea" to "cea",
        "application/cellml+xml" to "cellml",
        "application/clr" to "1clr",
        "application/clue_info+xml" to "clue",
        "application/cms" to "cmsc",
        "application/cpl+xml" to "cpl",
        "application/csrattrs" to "csrattrs",
        "application/cu-seeme" to "cu",
        "application/cwl" to "cwl",
        "application/cwl+json" to "cwl.json",
        "application/dashdelta" to "mpdd",
        "application/davmount+xml" to "davmount",
        "application/dcd" to "dcd",
        "application/dicom" to "dcm",
        "application/dii" to "dii",
        "application/dit" to "dit",
        "application/dskpp+xml" to "xmls",
        // The next application types: a DSP, DSSC,
        // DVCS, EFI, EMMA, EmotionML, EXI, EXPRESS,
        // Fast Infoset, FDF, FDT, font, glTF buffer,
        // HyperStudio, InkML, IPFIX, ITS, JRD, JSON
        // Patch, LGR or link-format file named
        // without an extension saved extensionless,
        // and nothing opens it by extension. The
        // long EmotionML and hyphenated JSON Patch
        // extensions join the long real extensions
        // so a name already carrying one gains no
        // second.
        "application/dsptype" to "tsp",
        "application/dssc+der" to "dssc",
        "application/dssc+xml" to "xdssc",
        "application/dvcs" to "dvc",
        "application/efi" to "efi",
        "application/emma+xml" to "emma",
        "application/emotionml+xml" to "emotionml",
        "application/exi" to "exi",
        "application/express" to "exp",
        "application/fastinfoset" to "finf",
        "application/fdf" to "fdf",
        "application/fdt+xml" to "fdt",
        "application/font-tdpfr" to "pfr",
        "application/gltf-buffer" to "glbin",
        "application/hyperstudio" to "stk",
        "application/inkml+xml" to "ink",
        "application/ipfix" to "ipfix",
        "application/its+xml" to "its",
        "application/jrd+json" to "jrd",
        "application/json-patch+json" to "json-patch",
        "application/lgr+xml" to "lgr",
        "application/link-format" to "wlnk",
        // The next application types: a LoST, LoST
        // sync, LPF, LXF, M3G, MADS, MARC, MARCXML,
        // Mathematica, METS, MF4, MMT AEI, MMT USD,
        // MODS, MP21, MXF, OCSP request or response,
        // ODA, ODX, Ogg or P21 file named without an
        // extension saved extensionless (or as plain
        // xml/zip by suffix), and nothing opens it by
        // extension. The long LoST extensions join
        // the long real extensions so a name already
        // carrying one gains no second.
        "application/lost+xml" to "lostxml",
        "application/lostsync+xml" to "lostsyncxml",
        "application/lpf+zip" to "lpf",
        "application/lxf" to "lxf",
        "application/m3g" to "m3g",
        "application/mads+xml" to "mads",
        "application/marc" to "mrc",
        "application/marcxml+xml" to "mrcx",
        "application/mathematica" to "ma",
        "application/mets+xml" to "mets",
        "application/mf4" to "mf4",
        "application/mmt-aei+xml" to "maei",
        "application/mmt-usd+xml" to "musd",
        "application/mods+xml" to "mods",
        "application/mp21" to "m21",
        "application/mxf" to "mxf",
        "application/ocsp-request" to "orq",
        "application/ocsp-response" to "ors",
        "application/oda" to "oda",
        "application/odx" to "odx",
        "application/ogg" to "ogx",
        "application/p21" to "p21",
        // The next application types: a P2P overlay,
        // PDX, PEM certificate chain, PICS rules,
        // PKIX attribute certificate, PKIX path or
        // PKIX CMP file, a provenance, CWW, HPUB,
        // NPREND, RDF-XML crypt or XSF file, or a
        // PSKC, reginfo, RELAX NG compact, resource
        // lists, resource-lists diff, RFC, RLS
        // services, route APD or route S-TSID file
        // named without an extension saved
        // extensionless (or as plain xml/zip by
        // suffix), and nothing opens it by
        // extension. The long PKIX path, RDF-XML
        // crypt and PSKC extensions join the long
        // real extensions so a name already carrying
        // one gains no second.
        "application/p2p-overlay+xml" to "relo",
        "application/pdx" to "pdx",
        "application/pem-certificate-chain" to "pem",
        "application/pics-rules" to "prf",
        "application/pkix-attr-cert" to "ac",
        "application/pkix-pkipath" to "pkipath",
        "application/pkixcmp" to "pki",
        "application/provenance+xml" to "provx",
        "application/prs.cww" to "cw",
        "application/prs.hpub+zip" to "hpub",
        "application/prs.nprend" to "rnd",
        "application/prs.rdf-xml-crypt" to "rdf-crypt",
        "application/prs.xsf+xml" to "xsf",
        "application/pskc+xml" to "pskcxml",
        "application/reginfo+xml" to "rif",
        "application/relax-ng-compact-syntax" to "rnc",
        "application/resource-lists+xml" to "rl",
        "application/resource-lists-diff+xml" to "rld",
        "application/rfc+xml" to "rfcxml",
        "application/rls-services+xml" to "rs",
        "application/route-apd+xml" to "rapd",
        "application/route-s-tsid+xml" to "sls",
        // The next application types name theirs too:
        // a route USD, RPKI ghostbusters, manifest
        // or ROA file, a SARIF external-properties
        // or SCIM file, an SCVP certificate or
        // policy request or response, an SDP file,
        // a SenML, SenML-etch or SensML file in any
        // encoding, or an SGML open catalog named
        // without an extension saved extensionless
        // (or as plain xml/json by suffix), and
        // nothing opens it by extension. The long
        // SARIF and SenML extensions join the long
        // real extensions so a name already carrying
        // one gains no second.
        "application/route-usd+xml" to "rusd",
        "application/rpki-ghostbusters" to "gbr",
        "application/rpki-manifest" to "mft",
        "application/rpki-roa" to "roa",
        "application/sarif-external-properties+json" to
            "sarif-external-properties",
        "application/scim+json" to "scim",
        "application/scvp-cv-request" to "scq",
        "application/scvp-cv-response" to "scs",
        "application/scvp-vp-request" to "spq",
        "application/scvp-vp-response" to "spp",
        "application/sdp" to "sdp",
        "application/senml+cbor" to "senmlc",
        "application/senml+json" to "senml",
        "application/senml+xml" to "senmlx",
        "application/senml-etch+cbor" to "senml-etchc",
        "application/senml-etch+json" to "senml-etchj",
        "application/senml-exi" to "senmle",
        "application/sensml+cbor" to "sensmlc",
        "application/sensml+json" to "sensml",
        "application/sensml+xml" to "sensmlx",
        "application/sensml-exi" to "sensmle",
        "application/sgml-open-catalog" to "soc",
        // The next application types name theirs too:
        // an SHF, Sieve filter, simple filter or SMIL
        // file, an SPDX JSON, speech grammar or
        // grammar XML, SRU, SSML or STIX file, a SWID
        // tag in either encoding, a TAMP update,
        // confirmation, community update, error,
        // sequence adjustment or their confirmations,
        // or a Thing Description named without an
        // extension saved extensionless (or as plain
        // xml/json by suffix), and nothing opens it
        // by extension. The long SWID tag extension
        // joins the long real extensions so a name
        // already carrying one gains no second.
        "application/shf+xml" to "shf",
        "application/sieve" to "siv",
        "application/simple-filter+xml" to "cl",
        "application/smil+xml" to "smil",
        "application/spdx+json" to "spdx.json",
        "application/srgs" to "gram",
        "application/srgs+xml" to "grxml",
        "application/sru+xml" to "sru",
        "application/ssml+xml" to "ssml",
        "application/stix+json" to "stix",
        "application/swid+cbor" to "coswid",
        "application/swid+xml" to "swidtag",
        "application/tamp-apex-update" to "tau",
        "application/tamp-apex-update-confirm" to "auc",
        "application/tamp-community-update" to "tcu",
        "application/tamp-community-update-confirm" to "cuc",
        "application/tamp-error" to "ter",
        "application/tamp-sequence-adjust" to "tsa",
        "application/tamp-sequence-adjust-confirm" to "sac",
        "application/tamp-update" to "tur",
        "application/tamp-update-confirm" to "tuc",
        "application/td+json" to "jsontd",
        // The next application types name theirs too:
        // a TEI, Thraud, timestamp query, reply or
        // timestamped-data file, a Thing Model or
        // TTML file, a URC group sheet, resource
        // sheet, target description or UI socket
        // description, a 1000minds decision model,
        // 1ob, 3GPP picture-bandwidth, 3GPP2 SMS or
        // TCAP, 3lightssoftware image-scale or 3M
        // Post-it Notes file, or an Accpac Simply
        // ASO or IMP file named without an extension
        // saved extensionless (or as plain xml/json
        // by suffix), and nothing opens it by
        // extension. The Post-it spelling is keyed
        // lowercase because the lookup lowercases
        // the type it is handed.
        "application/tei+xml" to "tei",
        "application/thraud+xml" to "tfi",
        "application/timestamp-query" to "tsq",
        "application/timestamp-reply" to "tsr",
        "application/timestamped-data" to "tsd",
        "application/tm+json" to "tm.jsonld",
        "application/ttml+xml" to "ttml",
        "application/urc-grpsheet+xml" to "gsheet",
        "application/urc-ressheet+xml" to "rsheet",
        "application/urc-targetdesc+xml" to "td",
        "application/urc-uisocketdesc+xml" to "uis",
        "application/vnd.1000minds.decision-model+xml" to "1km",
        "application/vnd.1ob" to "ob",
        "application/vnd.3gpp.pic-bw-large" to "plb",
        "application/vnd.3gpp.pic-bw-small" to "psb",
        "application/vnd.3gpp.pic-bw-var" to "pvb",
        "application/vnd.3gpp2.sms" to "sms",
        "application/vnd.3gpp2.tcap" to "tcap",
        "application/vnd.3lightssoftware.imagescal" to "imgcal",
        "application/vnd.3m.post-it-notes" to "pwn",
        "application/vnd.accpac.simply.aso" to "aso",
        "application/vnd.accpac.simply.imp" to "imp",
        // The next application companions: an
        // AcuCOBOL or ACUCOBOL, Adobe Flash movie,
        // AFP MODCA, overlay or page-segment, age,
        // Ahead space, AirZip AZF or AZS, American
        // Dynamics ACC, Amiga AMI, Anser certificate
        // or funds initiation, ApexLang, Arista SWI,
        // Artisan, Astraea IOTA, Audiograph,
        // Autopackage, or Balsamiq BMML or BMPR file
        // named without an extension saved
        // extensionless (or as plain xml/json by
        // suffix), and nothing opens it by
        // extension. The long MODCA, ApexLang,
        // Artisan and Autopackage extensions join
        // the long real extensions above, so a name
        // already carrying one gains no second.
        "application/vnd.acucobol" to "acu",
        "application/vnd.acucorp" to "atc",
        "application/vnd.adobe.flash.movie" to "swf",
        "application/vnd.afpc.modca" to "list3820",
        "application/vnd.afpc.modca-overlay" to "ovl",
        "application/vnd.afpc.modca-pagesegment" to "psg",
        "application/vnd.age" to "age",
        "application/vnd.ahead.space" to "ahead",
        "application/vnd.airzip.filesecure.azf" to "azf",
        "application/vnd.airzip.filesecure.azs" to "azs",
        "application/vnd.americandynamics.acc" to "acc",
        "application/vnd.amiga.ami" to "ami",
        "application/vnd.anser-web-certificate-issue-initiation" to "cii",
        "application/vnd.anser-web-funds-transfer-initiation" to "fti",
        "application/vnd.apexlang" to "apexlang",
        "application/vnd.aristanetworks.swi" to "swi",
        "application/vnd.artisan+json" to "artisan",
        "application/vnd.astraea-software.iota" to "iota",
        "application/vnd.audiograph" to "aep",
        "application/vnd.autopackage" to "package",
        "application/vnd.balsamiq.bmml+xml" to "bmml",
        "application/vnd.balsamiq.bmpr" to "bmpr",
        // The next application companions: a Banana
        // accounting, BeLightSoft LHZD or LHZL,
        // Blueice multipass, Bluetooth EP or LE
        // out-of-band, BMI, BusinessObjects, Cendio
        // ThinLinc client config, ChemDraw, Chipnuts
        // karaoke, Claymore, Cloanto RP9, ClueTrust
        // CartoMobile config or package, Commerce
        // Battelle, CommonSpace, Contact CMSG, CoreOS
        // Ignition, CosmoCaller, or Crick Clicker or
        // Clicker keyboard file named without an
        // extension saved extensionless (or as plain
        // xml/json/zip by suffix), and nothing opens
        // it by extension. The long ThinLinc and
        // Contact extensions join the long real
        // extensions above, so a name already
        // carrying one gains no second.
        "application/vnd.banana-accounting" to "ac2",
        "application/vnd.belightsoft.lhzd+zip" to "lhzd",
        "application/vnd.belightsoft.lhzl+zip" to "lhzl",
        "application/vnd.blueice.multipass" to "mpm",
        "application/vnd.bluetooth.ep.oob" to "ep",
        "application/vnd.bluetooth.le.oob" to "le",
        "application/vnd.bmi" to "bmi",
        "application/vnd.businessobjects" to "rep",
        "application/vnd.cendio.thinlinc.clientconf" to "tlclient",
        "application/vnd.chemdraw+xml" to "cdxml",
        "application/vnd.chipnuts.karaoke-mmd" to "mmd",
        "application/vnd.claymore" to "cla",
        "application/vnd.cloanto.rp9" to "rp9",
        "application/vnd.cluetrust.cartomobile-config" to "c11amc",
        "application/vnd.cluetrust.cartomobile-config-pkg" to "c11amz",
        "application/vnd.commerce-battelle" to "icf",
        "application/vnd.commonspace" to "csp",
        "application/vnd.contact.cmsg" to "cdbcmsg",
        "application/vnd.coreos.ignition+json" to "ign",
        "application/vnd.cosmocaller" to "cmc",
        "application/vnd.crick.clicker" to "clkx",
        "application/vnd.crick.clicker.keyboard" to "clkk",
        // The next application companions: a Crick
        // Clicker palette, template or wordbank,
        // CriticalTools WBS, crypto-shade, Cryptomator
        // encrypted or vault, CTC POSML, CUPS PPD,
        // Dart, Data-Vision RDZ, Datalog, DBF, DECE
        // data, TTML, unspecified or zip, Denovo FCS
        // layout link, DNA, document, Doremir
        // ScoreCloud, or DPGraph file named without an
        // extension saved extensionless (or as plain
        // xml/json/zip by suffix), and nothing opens
        // it by extension. The long Cryptomator,
        // Denovo and document extensions join the long
        // real extensions above, so a name already
        // carrying one gains no second.
        "application/vnd.crick.clicker.palette" to "clkp",
        "application/vnd.crick.clicker.template" to "clkt",
        "application/vnd.crick.clicker.wordbank" to "clkw",
        "application/vnd.criticaltools.wbs+xml" to "wbs",
        "application/vnd.crypto-shade-file" to "ssvc",
        "application/vnd.cryptomator.encrypted" to "c9r",
        "application/vnd.cryptomator.vault" to "cryptomator",
        "application/vnd.ctc-posml" to "pml",
        "application/vnd.cups-ppd" to "ppd",
        "application/vnd.dart" to "dart",
        "application/vnd.data-vision.rdz" to "rdz",
        "application/vnd.datalog" to "dl",
        "application/vnd.dbf" to "dbf",
        "application/vnd.dece.data" to "uvf",
        "application/vnd.dece.ttml+xml" to "uvt",
        "application/vnd.dece.unspecified" to "uvx",
        "application/vnd.dece.zip" to "uvz",
        "application/vnd.denovo.fcselayout-link" to "fe_launch",
        "application/vnd.dna" to "dna",
        "application/vnd.document+json" to "docjson",
        "application/vnd.doremir.scorecloud-binary-document" to "scld",
        "application/vnd.dpgraph" to "dpg",
        // The next application companions: a
        // DreamFactory, DTG local flash, DVB AIT or
        // service, Dynageo, Dzr, Ecowin chart, ELN,
        // Enliven, Epson ESF, MSF, QuickAnime, SALT or
        // SSF, Ericsson QuickCall, eSpass, eSzigno3,
        // ETSI ASiC-E, ASiC-S or timestamp token,
        // Kasparian CAR, or Evolv ECig profile file
        // named without an extension saved extensionless
        // (or as plain xml/json/zip by suffix), and
        // nothing opens it by extension. The long
        // Kasparian and Evolv extensions join the long
        // real extensions above, so a name already
        // carrying one gains no second.
        "application/vnd.dreamfactory" to "dfac",
        "application/vnd.dtg.local.flash" to "fla",
        "application/vnd.dvb.ait" to "ait",
        "application/vnd.dvb.service" to "svc",
        "application/vnd.dynageo" to "geo",
        "application/vnd.dzr" to "dzr",
        "application/vnd.ecowin.chart" to "mag",
        "application/vnd.eln+zip" to "eln",
        "application/vnd.enliven" to "nml",
        "application/vnd.epson.esf" to "esf",
        "application/vnd.epson.msf" to "msf",
        "application/vnd.epson.quickanime" to "qam",
        "application/vnd.epson.salt" to "slt",
        "application/vnd.epson.ssf" to "ssf",
        "application/vnd.ericsson.quickcall" to "qcall",
        "application/vnd.espass-espass+zip" to "espass",
        "application/vnd.eszigno3+xml" to "es3",
        "application/vnd.etsi.asic-e+zip" to "asice",
        "application/vnd.etsi.asic-s+zip" to "asics",
        "application/vnd.etsi.timestamp-token" to "tst",
        "application/vnd.eu.kasparian.car+json" to "carjson",
        "application/vnd.evolv.ecig.profile" to "ecigprofile",
        // The next application companions: an Evolv ECig
        // settings or theme, Exstream empower or package,
        // EZPix album or package, FastCopy disk image,
        // FDSN miniSEED or SEED, Ficlab FLB, Filmit ZFC,
        // FloGraphIt, Fluxtime clip, FontForge SFD, FSC
        // weblaunch, Fuzzysheet, Genomatix Tuxedo,
        // Genozip, Gentics GRD, Gentoo GPKG, Geometry
        // Explorer, or Geonext file named without an
        // extension saved extensionless (or as plain
        // json/zip by suffix), and nothing opens it by
        // extension. The long Evolv theme and Genozip
        // extensions join the long real extensions above,
        // so a name already carrying one gains no second.
        "application/vnd.evolv.ecig.settings" to "ecig",
        "application/vnd.evolv.ecig.theme" to "ecigtheme",
        "application/vnd.exstream-empower+zip" to "mpw",
        "application/vnd.exstream-package" to "pub",
        "application/vnd.ezpix-album" to "ez2",
        "application/vnd.ezpix-package" to "ez3",
        "application/vnd.fastcopy-disk-image" to "dim",
        "application/vnd.fdsn.mseed" to "msd",
        "application/vnd.fdsn.seed" to "seed",
        "application/vnd.ficlab.flb+zip" to "flb",
        "application/vnd.filmit.zfc" to "zfc",
        "application/vnd.flographit" to "gph",
        "application/vnd.fluxtime.clip" to "ftc",
        "application/vnd.font-fontforge-sfd" to "sfd",
        "application/vnd.fsc.weblaunch" to "fsc",
        "application/vnd.fuzzysheet" to "fzs",
        "application/vnd.genomatix.tuxedo" to "txd",
        "application/vnd.genozip" to "genozip",
        "application/vnd.gentics.grd+json" to "grd",
        "application/vnd.gentoo.gpkg" to "gpkg.tar",
        "application/vnd.geometry-explorer" to "gex",
        "application/vnd.geonext" to "gxt",
        // The next application companions: a Geoplan,
        // Geospace, Grafeq, Groove account, help, identity
        // message, injector, tool message, tool template
        // or vCard, HAL, HBCI, HDT, HHE lesson player, HP
        // HPGL, HPID, HPS, JLYT or PCL, HSL, Hydrostatix
        // SOF data, or IBM electronic media file named
        // without an extension saved extensionless (or as
        // plain xml by suffix), and nothing opens it by
        // extension. The long Hydrostatix extension joins
        // the long real extensions above, so a name
        // already carrying one gains no second. The HP
        // types are keyed lowercase, as the lookup reads.
        "application/vnd.geoplan" to "g2w",
        "application/vnd.geospace" to "g3w",
        "application/vnd.grafeq" to "gqf",
        "application/vnd.groove-account" to "gac",
        "application/vnd.groove-help" to "ghf",
        "application/vnd.groove-identity-message" to "gim",
        "application/vnd.groove-injector" to "grv",
        "application/vnd.groove-tool-message" to "gtm",
        "application/vnd.groove-tool-template" to "tpl",
        "application/vnd.groove-vcard" to "vcg",
        "application/vnd.hal+xml" to "hal",
        "application/vnd.hbci" to "hbci",
        "application/vnd.hdt" to "hdt",
        "application/vnd.hhe.lesson-player" to "les",
        "application/vnd.hp-hpgl" to "hpgl",
        "application/vnd.hp-hpid" to "hpi",
        "application/vnd.hp-hps" to "hps",
        "application/vnd.hp-jlyt" to "jlt",
        "application/vnd.hp-pcl" to "pcl",
        "application/vnd.hsl" to "hsl",
        "application/vnd.hydrostatix.sof-data" to "sfd-hdstx",
        "application/vnd.ibm.electronic-media" to "emm",
        // The next application companions: a HandHeld
        // Entertainment, IBM MiniPay, rights management
        // or secure container, ICC profile, IEEE 1905,
        // igloader, ImageMeter folder or image,
        // Immervision IVP or IVU, IMS Common Cartridge,
        // Insors IGM, Intercon FormNet, Intergeo, Intuit
        // QBO or QFX, IPFS IPNS record, IPLD CAR, IP
        // Unplugged RC profile, iRepository package, or
        // IS-XPR file named without an extension saved
        // extensionless (or as plain xml/zip by suffix),
        // and nothing opens it by extension. The long
        // IPNS-record and RC-profile extensions join the
        // long real extensions above, so a name already
        // carrying one gains no second. The HandHeld type
        // is keyed lowercase, as the lookup reads.
        "application/vnd.handheld-entertainment+xml" to "zmm",
        "application/vnd.ibm.minipay" to "mpy",
        "application/vnd.ibm.rights-management" to "irm",
        "application/vnd.ibm.secure-container" to "sc",
        "application/vnd.iccprofile" to "icc",
        "application/vnd.ieee.1905" to "1905.1",
        "application/vnd.igloader" to "igl",
        "application/vnd.imagemeter.folder+zip" to "imf",
        "application/vnd.imagemeter.image+zip" to "imi",
        "application/vnd.immervision-ivp" to "ivp",
        "application/vnd.immervision-ivu" to "ivu",
        "application/vnd.ims.imsccv1p1" to "imscc",
        "application/vnd.insors.igm" to "igm",
        "application/vnd.intercon.formnet" to "xpw",
        "application/vnd.intergeo" to "i2g",
        "application/vnd.intu.qbo" to "qbo",
        "application/vnd.intu.qfx" to "qfx",
        "application/vnd.ipfs.ipns-record" to "ipns-record",
        "application/vnd.ipld.car" to "car",
        "application/vnd.ipunplugged.rcprofile" to "rcprofile",
        "application/vnd.irepository.package+xml" to "irp",
        "application/vnd.is-xpr" to "xpr",
        // The next application companions: an ISAC FCS,
        // JAM, Java ME MIDlet RMS, JISP, Joost Joda
        // archive, Kenamea app, Kinar, Koan, Kodak
        // descriptor, LAS, LAS JSON or XML, Llamagraphics
        // Life Balance desktop or exchange, Logipipe
        // circuit, Loom, MacPorts port package, Mapbox
        // vector tile, Marlin DRM MDCF, Maxar 3TZ archive,
        // MaxMind database, or MCD file named without an
        // extension saved extensionless (or as plain
        // json/xml/zip by suffix), and nothing opens it
        // by extension. The long LAS JSON and MacPorts
        // extensions join the long real extensions above,
        // so a name already carrying one gains no second.
        "application/vnd.isac.fcs" to "fcs",
        "application/vnd.jam" to "jam",
        "application/vnd.jcp.javame.midlet-rms" to "rms",
        "application/vnd.jisp" to "jisp",
        "application/vnd.joost.joda-archive" to "joda",
        "application/vnd.kenameaapp" to "htke",
        "application/vnd.kinar" to "kne",
        "application/vnd.koan" to "skp",
        "application/vnd.kodak-descriptor" to "sse",
        "application/vnd.las" to "las",
        "application/vnd.las.las+json" to "lasjson",
        "application/vnd.las.las+xml" to "lasxml",
        "application/vnd.llamagraphics.life-balance.desktop" to "lbd",
        "application/vnd.llamagraphics.life-balance.exchange+xml" to "lbe",
        "application/vnd.logipipe.circuit+zip" to "lcs",
        "application/vnd.loom" to "loom",
        "application/vnd.macports.portpkg" to "portpkg",
        "application/vnd.mapbox-vector-tile" to "mvt",
        "application/vnd.marlin.drm.mdcf" to "mdc",
        "application/vnd.maxar.archive.3tz+zip" to "3tz",
        "application/vnd.maxmind.maxmind-db" to "mmdb",
        "application/vnd.mcd" to "mcd",
        // The next application companions: an MDL, MDL
        // MBSDF, MedCalc data, MediaStation CD key,
        // MedicalHolodeck RecordXR, MFER, MFMP,
        // Micrografx Flo or IGX, Mobius DAF, DIS, MBK,
        // MQY, MSL, PLC or TXF, MODL, Mophun application
        // or certificate, MS-ASF, MSA disk image, or MSEQ
        // file named without an extension saved
        // extensionless, and nothing opens it by
        // extension.
        "application/vnd.mdl" to "mdl",
        "application/vnd.mdl-mbsdf" to "mbsdf",
        "application/vnd.medcalcdata" to "mc1",
        "application/vnd.mediastation.cdkey" to "cdkey",
        "application/vnd.medicalholodeck.recordxr" to "rxt",
        "application/vnd.mfer" to "mwf",
        "application/vnd.mfmp" to "mfm",
        "application/vnd.micrografx.flo" to "flo",
        "application/vnd.micrografx.igx" to "igx",
        "application/vnd.mobius.daf" to "daf",
        "application/vnd.mobius.dis" to "dis",
        "application/vnd.mobius.mbk" to "mbk",
        "application/vnd.mobius.mqy" to "mqy",
        "application/vnd.mobius.msl" to "msl",
        "application/vnd.mobius.plc" to "plc",
        "application/vnd.mobius.txf" to "txf",
        "application/vnd.modl" to "modl",
        "application/vnd.mophun.application" to "mpn",
        "application/vnd.mophun.certificate" to "mpc",
        "application/vnd.ms-asf" to "asf",
        "application/vnd.msa-disk-image" to "msa",
        "application/vnd.mseq" to "mseq",
        // The next application companions: a MultiAd
        // Creator or Creator CIF, Musician, muvee style,
        // MyNFC taglet, Nebumind line, Nervana,
        // Neurolanguage NLU, NIMN, NITF, NobleNet
        // directory, sealer or web, Nokia N-Gage data or
        // radio preset or presets, Novadigm EDM, EDX or
        // EXT, OLPC Sugar, OMA DD2, or OnePager file
        // named without an extension saved extensionless
        // (the OMA DD2 as plain xml by its suffix), and
        // nothing opens it by extension. The Novadigm
        // types are keyed lowercase for the lowercasing
        // lookup.
        "application/vnd.multiad.creator" to "crtr",
        "application/vnd.multiad.creator.cif" to "cif",
        "application/vnd.musician" to "mus",
        "application/vnd.muvee.style" to "msty",
        "application/vnd.mynfc" to "taglet",
        "application/vnd.nebumind.line" to "nebul",
        "application/vnd.nervana" to "entity",
        "application/vnd.neurolanguage.nlu" to "nlu",
        "application/vnd.nimn" to "nimn",
        "application/vnd.nitf" to "nitf",
        "application/vnd.noblenet-directory" to "nnd",
        "application/vnd.noblenet-sealer" to "nns",
        "application/vnd.noblenet-web" to "nnw",
        "application/vnd.nokia.n-gage.data" to "ngdat",
        "application/vnd.nokia.radio-preset" to "rpst",
        "application/vnd.nokia.radio-presets" to "rpss",
        "application/vnd.novadigm.edm" to "edm",
        "application/vnd.novadigm.edx" to "edx",
        "application/vnd.novadigm.ext" to "ext",
        "application/vnd.olpc-sugar" to "xo",
        "application/vnd.oma.dd2+xml" to "dd2",
        "application/vnd.onepager" to "tam",
        // The next application companions: a OnePager
        // tamp, tamx, tat, tatp or tatx, OpenEye OEB, OSA
        // NetDeploy, OSGeo MapGuide package, OSGi
        // deployment package or subsystem, OXLI countgraph,
        // Palm, Panoply, PatentDive, Pawaafile, PG format
        // or osasli, PiAccess application licence, Picsel,
        // PMI widget, PocketLearn, or PowerBuilder file
        // named without an extension saved extensionless,
        // and nothing opens it by extension.
        "application/vnd.onepagertamp" to "tamp",
        "application/vnd.onepagertamx" to "tamx",
        "application/vnd.onepagertat" to "tat",
        "application/vnd.onepagertatp" to "tatp",
        "application/vnd.onepagertatx" to "tatx",
        "application/vnd.openeye.oeb" to "oeb",
        "application/vnd.osa.netdeploy" to "ndc",
        "application/vnd.osgeo.mapguide.package" to "mgp",
        "application/vnd.osgi.dp" to "dp",
        "application/vnd.osgi.subsystem" to "esa",
        "application/vnd.oxli.countgraph" to "oxlicg",
        "application/vnd.palm" to "pdb",
        "application/vnd.panoply" to "plp",
        "application/vnd.patentdive" to "dive",
        "application/vnd.pawaafile" to "paw",
        "application/vnd.pg.format" to "str",
        "application/vnd.pg.osasli" to "ei6",
        "application/vnd.piaccess.application-licence" to "pil",
        "application/vnd.picsel" to "efif",
        "application/vnd.pmi.widget" to "wg",
        "application/vnd.pocketlearn" to "plf",
        "application/vnd.powerbuilder6" to "pbd",
        // The next application companions: a Preminet,
        // PreviewSystems Box, Proteus magazine, PSFS,
        // Publishare delta tree, PVI PTID1, Qualcomm BREW
        // app resource, Quobject Quox document, Rainstor
        // data, RealVNC BED, Resilient Logic, RIG
        // CryptoNote, RIM COD, Route 66 Link66,
        // SailingTracker track, SAR, or Sealed 3DF, CSF,
        // DOC, EML, MHT or PPT file named without an
        // extension saved extensionless, and nothing opens
        // it by extension. The long Preminet and CryptoNote
        // extensions join the long real extensions so a name
        // already carrying one gains no second.
        "application/vnd.preminet" to "preminet",
        "application/vnd.previewsystems.box" to "box",
        "application/vnd.proteus.magazine" to "mgz",
        "application/vnd.psfs" to "psfs",
        "application/vnd.publishare-delta-tree" to "qps",
        "application/vnd.pvi.ptid1" to "ptid",
        "application/vnd.qualcomm.brew-app-res" to "bar",
        "application/vnd.quobject-quoxdocument" to "quox",
        "application/vnd.rainstor.data" to "tree",
        "application/vnd.realvnc.bed" to "bed",
        "application/vnd.resilient.logic" to "rlm",
        "application/vnd.rig.cryptonote" to "cryptonote",
        "application/vnd.rim.cod" to "cod",
        "application/vnd.route66.link66+xml" to "link66",
        "application/vnd.sailingtracker.track" to "st",
        "application/vnd.sar" to "sar",
        "application/vnd.sealed.3df" to "s3df",
        "application/vnd.sealed.csf" to "scsf",
        "application/vnd.sealed.doc" to "sdoc",
        "application/vnd.sealed.eml" to "seml",
        "application/vnd.sealed.mht" to "smht",
        "application/vnd.sealed.ppt" to "sppt",
        // The next application companions: a Sealed TIFF
        // or XLS, SealedMedia SoftSeal HTML or PDF,
        // SeeMail, Sema, Semd, Semf, Shade save file, Shana
        // Informed form data, form template, interchange or
        // package, SHP, SHX, Sigrok session, SimTech
        // MindMapper, SMAF, Smintio portals archive, SNESDev
        // page table, or Software602 filler form or zipped
        // form file named without an extension saved
        // extensionless (the Software602 form as plain xml
        // by its suffix), and nothing opens it by extension.
        // The SimTech type is keyed lowercase for the
        // lowercasing lookup.
        "application/vnd.sealed.tiff" to "stif",
        "application/vnd.sealed.xls" to "sxls",
        "application/vnd.sealedmedia.softseal.html" to "stml",
        "application/vnd.sealedmedia.softseal.pdf" to "spdf",
        "application/vnd.seemail" to "see",
        "application/vnd.sema" to "sema",
        "application/vnd.semd" to "semd",
        "application/vnd.semf" to "semf",
        "application/vnd.shade-save-file" to "ssv",
        "application/vnd.shana.informed.formdata" to "ifm",
        "application/vnd.shana.informed.formtemplate" to "itp",
        "application/vnd.shana.informed.interchange" to "iif",
        "application/vnd.shana.informed.package" to "ipk",
        "application/vnd.shp" to "shp",
        "application/vnd.shx" to "shx",
        "application/vnd.sigrok.session" to "sr",
        "application/vnd.simtech-mindmapper" to "twd",
        "application/vnd.smaf" to "mmf",
        "application/vnd.smintio.portals.archive" to "sipa",
        "application/vnd.snesdev-page-table" to "ptrom",
        "application/vnd.software602.filler.form+xml" to "fo",
        "application/vnd.software602.filler.form-xml-zip" to "zfo",
        // The next application companions: a Solent SDKM,
        // Spotfire DXP or SFS, Sun WADL, SUS calendar,
        // Sybyl MOL2, Sycle, Syft, SyncML, SyncML DM
        // WBXML, DM XML or DM DDF, Tao intent module
        // archive, QVD, think-cell PPTTC, TML, T-Mobile
        // LiveTV, Trid TPT, Triscape MXS, TrueApp, UFDL,
        // or UIQ theme file named without an extension
        // saved extensionless (the XML and JSON types as
        // plain xml or json by their suffix), and nothing
        // opens it by extension.
        "application/vnd.solent.sdkm+xml" to "sdkm",
        "application/vnd.spotfire.dxp" to "dxp",
        "application/vnd.spotfire.sfs" to "sfs",
        "application/vnd.sun.wadl+xml" to "wadl",
        "application/vnd.sus-calendar" to "sus",
        "application/vnd.sybyl.mol2" to "ml2",
        "application/vnd.sycle+xml" to "scl",
        "application/vnd.syft+json" to "syft.json",
        "application/vnd.syncml+xml" to "xsm",
        "application/vnd.syncml.dm+wbxml" to "bdm",
        "application/vnd.syncml.dm+xml" to "xdm",
        "application/vnd.syncml.dmddf+xml" to "ddf",
        "application/vnd.tao.intent-module-archive" to "tao",
        "application/vnd.theqvd" to "qvd",
        "application/vnd.think-cell.ppttc+json" to "ppttc",
        "application/vnd.tml" to "vfr",
        "application/vnd.tmobile-livetv" to "tmo",
        "application/vnd.trid.tpt" to "tpt",
        "application/vnd.triscape.mxs" to "mxs",
        "application/vnd.trueapp" to "tra",
        "application/vnd.ufdl" to "ufdl",
        "application/vnd.uiq.theme" to "utz",
        // The next application companions: an Umajin,
        // UOML, URI map, VCX, VD study, Veritone AION,
        // Veryant Thin, VES encrypted, Vidsoft
        // vidconference, Visionary, VSF, WAP SIC, SLC,
        // WBXML, WMLC or WMLScriptC, Wasmflow WAFL,
        // WebTurbo, WFA P2P or WSC, WMC, or Wolfram
        // Mathematica package file named without an
        // extension saved extensionless (the XML and
        // JSON types as plain xml or json by their
        // suffix), and nothing opens it by extension.
        "application/vnd.umajin" to "umj",
        "application/vnd.uoml+xml" to "uoml",
        "application/vnd.uri-map" to "urim",
        "application/vnd.vcx" to "vcx",
        "application/vnd.vd-study" to "mxi",
        "application/vnd.veritone.aion+json" to "aion",
        "application/vnd.veryant.thin" to "istc",
        "application/vnd.ves.encrypted" to "ves",
        "application/vnd.vidsoft.vidconference" to "vsc",
        "application/vnd.visionary" to "vis",
        "application/vnd.vsf" to "vsf",
        "application/vnd.wap.sic" to "sic",
        "application/vnd.wap.slc" to "slc",
        "application/vnd.wap.wbxml" to "wbxml",
        "application/vnd.wap.wmlc" to "wmlc",
        "application/vnd.wap.wmlscriptc" to "wmlsc",
        "application/vnd.wasmflow.wafl" to "wafl",
        "application/vnd.webturbo" to "wtb",
        "application/vnd.wfa.p2p" to "p2p",
        "application/vnd.wfa.wsc" to "wsc",
        "application/vnd.wmc" to "wmc",
        "application/vnd.wolfram.mathematica.package" to "m",
        // The next application companions: a WQD, WT STF,
        // WV CSP, XFDL, XMPie CPKG, DPKG, PPKG or XLIM,
        // Yamaha HV dictionary, script or voice,
        // OpenScoreFormat, SMAF audio or phrase, Yaoweme,
        // Yellowriver custom menu, ZUL, Zzazz deck,
        // VoiceXML, voucher CMS, watcher info, or WSDL
        // file named without an extension saved
        // extensionless (the XML and JSON types as plain
        // xml or json by their suffix), and nothing opens
        // it by extension.
        "application/vnd.wqd" to "wqd",
        "application/vnd.wt.stf" to "stf",
        "application/vnd.wv.csp+wbxml" to "wv",
        "application/vnd.xfdl" to "xfdl",
        "application/vnd.xmpie.cpkg" to "cpkg",
        "application/vnd.xmpie.dpkg" to "dpkg",
        "application/vnd.xmpie.ppkg" to "ppkg",
        "application/vnd.xmpie.xlim" to "xlim",
        "application/vnd.yamaha.hv-dic" to "hvd",
        "application/vnd.yamaha.hv-script" to "hvs",
        "application/vnd.yamaha.hv-voice" to "hvp",
        "application/vnd.yamaha.openscoreformat" to "osf",
        "application/vnd.yamaha.smaf-audio" to "saf",
        "application/vnd.yamaha.smaf-phrase" to "spf",
        "application/vnd.yaoweme" to "yme",
        "application/vnd.yellowriver-custom-menu" to "cmp",
        "application/vnd.zul" to "zir",
        "application/vnd.zzazz.deck+xml" to "zaz",
        "application/voicexml+xml" to "vxml",
        "application/voucher-cms+json" to "vcj",
        "application/watcherinfo+xml" to "wif",
        "application/wsdl+xml" to "wsdl",
        // The next application companions: a WS-Policy,
        // Lotus 1-2-3, bcpio, CDF, CDLink, COMSOL, font,
        // PCF font, GanttProject, graphing calculator,
        // GNU tar or compressed GNU tar, HWP, ICA, Info,
        // Internet signup, iPhone, Jmol, LyX, LZH, LZX,
        // or FrameMaker file named without an extension
        // saved extensionless (the XML type as plain xml
        // by its suffix), and nothing opens it by
        // extension.
        "application/wspolicy+xml" to "wspolicy",
        "application/x-123" to "wk",
        "application/x-bcpio" to "bcpio",
        "application/x-cdf" to "cdf",
        "application/x-cdlink" to "vcd",
        "application/x-comsol" to "mph",
        "application/x-font" to "pfa",
        "application/x-font-pcf" to "pcf",
        "application/x-ganttproject" to "gan",
        "application/x-graphing-calculator" to "gcf",
        "application/x-gtar" to "gtar",
        "application/x-gtar-compressed" to "tgz",
        "application/x-hwp" to "hwp",
        "application/x-ica" to "ica",
        "application/x-info" to "info",
        "application/x-internet-signup" to "ins",
        "application/x-iphone" to "iii",
        "application/x-jmol" to "jmz",
        "application/x-lyx" to "lyx",
        "application/x-lzh" to "lzh",
        "application/x-lzx" to "lzx",
        "application/x-maker" to "frm",
        // The next application companions: an MS-DOS
        // program, Netscape proxy autoconfig, NWC, Oz
        // application, QGIS, QuickTime player, RDP,
        // Silverlight, SV4 cpio or CRC, TeX GF or PK,
        // trash, troff man/me/ms, ustar, WAIS source,
        // Wingz, or XCAP att/caps/diff file named without
        // an extension saved extensionless (the XML types
        // as plain xml by their suffix), and nothing opens
        // it by extension.
        "application/x-msdos-program" to "com",
        "application/x-ns-proxy-autoconfig" to "pac",
        "application/x-nwc" to "nwc",
        "application/x-oz-application" to "oza",
        "application/x-qgis" to "qgs",
        "application/x-quicktimeplayer" to "qtl",
        "application/x-rdp" to "rdp",
        "application/x-silverlight" to "scr",
        "application/x-sv4cpio" to "sv4cpio",
        "application/x-sv4crc" to "sv4crc",
        "application/x-tex-gf" to "gf",
        "application/x-tex-pk" to "pk",
        "application/x-trash" to "bak",
        "application/x-troff-man" to "man",
        "application/x-troff-me" to "me",
        "application/x-troff-ms" to "ms",
        "application/x-ustar" to "ustar",
        "application/x-wais-source" to "src",
        "application/x-wingz" to "wz",
        "application/xcap-att+xml" to "xav",
        "application/xcap-caps+xml" to "xca",
        "application/xcap-diff+xml" to "xdf",
        // The last listed companions: an XCAP el, error or
        // ns, XFDF, XLIFF, XML DTD or external parsed
        // entity, XOP, XV, YANG or YIN file, a Molconn-Z
        // file, or a Parasolid transmit binary or text
        // file named without an extension saved
        // extensionless (the XML types as plain xml by
        // their suffix), and nothing opens it by
        // extension. The underscored Parasolid extensions
        // join the long real extensions above, so a name
        // already carrying one gains no second.
        "application/xcap-el+xml" to "xel",
        "application/xcap-error+xml" to "xer",
        "application/xcap-ns+xml" to "xns",
        "application/xfdf" to "xfdf",
        "application/xliff+xml" to "xlf",
        "application/xml-dtd" to "dtd",
        "application/xml-external-parsed-entity" to "ent",
        "application/xop+xml" to "xop",
        "application/xv+xml" to "mxml",
        "application/yang" to "yang",
        "application/yin+xml" to "yin",
        "chemical/x-molconn-z" to "b",
        "model/vnd.parasolid.transmit.binary" to "x_b",
        "model/vnd.parasolid.transmit.text" to "x_t",
    )

/**
 * Character judgements for the filename sanitiser: which
 * characters are invisible in a name, and which marks and
 * joiners are stray in the position they arrive in. Split
 * out of [BrowserDownload] so that object stays under the
 * detekt TooManyFunctions threshold for objects.
 */
internal object DownloadNameCharacters {
    /**
     * Invisible characters that are not format characters,
     * so the category judgement alone misses them: the
     * line/paragraph separators, the combining grapheme
     * joiner, the blank default-ignorable fillers, and
     * the placeholder characters.
     */
    private val NAMED_INVISIBLE =
        setOf(
            0x2028,
            0x2029,
            0x034F,
            0x115F,
            0x1160,
            0x17B4,
            0x17B5,
            0x180E,
            0x3164,
            0xFFA0,
            0xFFFC,
            0xFFFD,
        )

    /** Types with no glyph anywhere: unassigned, lone surrogates. */
    private val GLYPHLESS_TYPES =
        setOf(Character.UNASSIGNED.toInt(), Character.SURROGATE.toInt())

    /** The joiner and non-joiner: spelling between characters that join. */
    private val JOINERS = setOf(0x200C, 0x200D)

    /** Combining mark types: a mark is spelling only on a base. */
    private val MARK_TYPES =
        setOf(
            Character.NON_SPACING_MARK.toInt(),
            Character.COMBINING_SPACING_MARK.toInt(),
            Character.ENCLOSING_MARK.toInt(),
        )

    /**
     * Types a joiner joins forward to: letters, digits,
     * and the symbols emoji are written with.
     */
    private val JOINING_TYPES =
        setOf(
            Character.UPPERCASE_LETTER.toInt(),
            Character.LOWERCASE_LETTER.toInt(),
            Character.TITLECASE_LETTER.toInt(),
            Character.MODIFIER_LETTER.toInt(),
            Character.OTHER_LETTER.toInt(),
            Character.LETTER_NUMBER.toInt(),
            Character.DECIMAL_DIGIT_NUMBER.toInt(),
            Character.OTHER_SYMBOL.toInt(),
            Character.MODIFIER_SYMBOL.toInt(),
        )

    /**
     * Types a joiner joins back to: the joining types, and
     * a mark on a base before it — a virama, as in
     * Devanagari consonant + virama + joiner + consonant.
     */
    private val PREVIOUS_JOINING_TYPES = JOINING_TYPES + MARK_TYPES

    /** Types a variation selector presents: symbols and digits. */
    private val SELECTOR_BASE_TYPES =
        setOf(
            Character.OTHER_SYMBOL.toInt(),
            Character.MODIFIER_SYMBOL.toInt(),
            Character.DECIMAL_DIGIT_NUMBER.toInt(),
        )

    /**
     * Emoji bases that are not symbols or digits: the number
     * sign keycap, double exclamation,
     * exclamation question, information, wavy dash and part
     * alternation mark. A presentation selector after one of
     * these is spelling, as after a symbol.
     */
    private val SELECTOR_BASE_CODE_POINTS =
        setOf('#'.code, 0x203C, 0x2049, 0x2139, 0x3030, 0x303D)

    /**
     * Whether [codePoint] has no visible form in a name:
     * a control, a format character other than the joiner
     * and non-joiner Persian and emoji spelling uses, a
     * glyphless type, or a named invisible.
     */
    fun isInvisible(codePoint: Int): Boolean {
        // The fourth Mongolian free variation selector is
        // judged with the first three in isStrayMarkOrJoiner,
        // not by category: older Unicode tables do not know
        // it yet and would call it unassigned either way.
        if (codePoint == 0x180F) return false
        val type = Character.getType(codePoint)
        return codePoint in NAMED_INVISIBLE ||
            type in GLYPHLESS_TYPES ||
            Character.isISOControl(codePoint) ||
            (type == Character.FORMAT.toInt() && codePoint !in JOINERS)
    }

    /**
     * Whether [codePoint] is a mark or joiner with nothing
     * to mark or join. A combining mark at the start of a
     * name, or after a space, a dot, or a character the
     * sanitiser replaced, renders on a dotted circle or as
     * nothing, so the name carrying it looks identical to
     * the same name without it. A variation selector is
     * spelling only on a symbol, a digit, an ideograph, or
     * one of the punctuation and letter bases emoji are
     * written with (double exclamation, information), a
     * Mongolian free variation selector — the fourth
     * included — only on a
     * Mongolian letter, and a joiner or non-joiner only
     * between characters that join — letters, digits,
     * emoji, a virama before it — so Persian text, emoji
     * sequences, and a mark on its real base stay, while
     * each stray goes the way the invisibles go.
     */
    fun isStrayMarkOrJoiner(
        codePoint: Int,
        previous: Int,
        hasBase: Boolean,
        next: Int,
    ): Boolean =
        when {
            codePoint in JOINERS -> joinerIsStray(previous, hasBase, next)
            codePoint in 0x180B..0x180D || codePoint == 0x180F ->
                !(hasBase && previous in 0x1800..0x18AA && Character.isLetter(previous))
            codePoint in 0xFE00..0xFE0F || codePoint in 0xE0100..0xE01EF ->
                selectorIsStray(previous, hasBase)
            Character.getType(codePoint) in MARK_TYPES -> !hasBase
            else -> false
        }

    /**
     * The dot and its lookalikes (fullwidth, small-form,
     * ideographic, halfwidth, the vertical ideographic
     * form, the one-dot leader): the characters the
     * sanitiser saves as the plain dot.
     */
    private val DOT_CODE_POINTS =
        setOf(0x2E, 0xFF0E, 0xFE52, 0x3002, 0xFF61, 0x2024, 0xFE12)

    /**
     * The characters no filename here accepts, and the
     * lookalikes the sanitiser judges as them: each one
     * saves as an underscore, never as itself.
     */
    private val FORBIDDEN_CODE_POINTS =
        setOf(
            0x2F,
            0x5C,
            0x3A,
            0x2A,
            0x3F,
            0x22,
            0x3C,
            0x3E,
            0x7C,
            0xFF02,
            0xFF0A,
            0xFF0F,
            0xFF1A,
            0xFF1C,
            0xFF1E,
            0xFF1F,
            0xFF3C,
            0xFF5C,
            0xFE55,
            0xFE56,
            0xFE61,
            0xFE64,
            0xFE65,
            0xFE68,
            0x2044,
            0x2215,
            0x2216,
            0x2AFD,
            0x2AFB,
            0x29F5,
            0x29F8,
            0x29F6,
            0x29F7,
            0x2571,
            0x2572,
            0xFE13,
            0xFE30,
            0x29F9,
            0x2E4A,
            0x1F67C,
            0x1F67D,
            0xFE16,
            0x2217,
            0x204E,
            0x23D0,
            0x2982,
            0x205D,
            0x2AF6,
            0x2047,
            0x2033,
            0x2057,
            0x02BA,
            0x301D,
            0x301E,
            0x301F,
            0x2758,
            0x2759,
            0x275A,
            0x2223,
            0x2225,
            0x2502,
            0x2503,
            0x2551,
            0x23AE,
            0x2980,
            0x2AF4,
            0x2AFE,
            0x2224,
            0x2226,
            0x27E8,
            0x27E9,
            0x3008,
            0x3009,
            0x27EA,
            0x27EB,
            0x29FC,
            0x29FD,
            0xFE3F,
            0xFE40,
            0xFE3D,
            0xFE3E,
            0x2329,
            0x232A,
            0x2034,
            0x2036,
            0x2037,
            0x02EE,
            0x02C2,
            0x02C3,
            0x02C8,
            0x02CC,
            0x02D0,
            0x02D1,
            0x02F8,
            0xA789,
            0x300A,
            0x300B,
            0x205A,
            0x205E,
            0x2E3D,
            0x10781,
            0x10782,
            0x2051,
            0x2042,
            0x02DD,
            0x02F6,
            0x2E2E,
            0x27CB,
            0x27CD,
            0x244A,
            0x29C4,
            0x29C5,
            0x2991,
            0x2992,
            0x2993,
            0x2994,
            0x2995,
            0x2996,
            0x237F,
            0x27CA,
            0x2AEF,
            0x2AF0,
            0x2AF5,
            0x2AFC,
            0x2AFF,
            0x2E3E,
        )

    /**
     * Whether [name] has no character in it the sanitiser
     * saves as itself: only dots and spaces — the plain
     * dot or a lookalike of it, and space separators,
     * which save as the plain space — invisibles, the
     * joiners and selectors and stray marks included,
     * which are spelling only on a base this name does
     * not have, and the characters no filename here
     * accepts, lookalikes included. The sanitiser trims
     * the dots and spaces at either edge and replaces
     * each invisible or forbidden character with an
     * underscore, so such a name names no file and must
     * not shadow a real one beside it; anything else in
     * it, an extension's letters or an underscore the
     * sender spelled included, is a name. Judged by code
     * point, like the sanitiser.
     */
    fun namesNothing(name: String): Boolean {
        var index = 0
        while (index < name.length) {
            val codePoint = Character.codePointAt(name, index)
            val type = Character.getType(codePoint)
            val namesNothing =
                codePoint in DOT_CODE_POINTS ||
                    codePoint in FORBIDDEN_CODE_POINTS ||
                    type == Character.SPACE_SEPARATOR.toInt() ||
                    type in MARK_TYPES ||
                    codePoint in JOINERS ||
                    codePoint in 0x180B..0x180D ||
                    codePoint == 0x180F ||
                    codePoint in 0xFE00..0xFE0F ||
                    codePoint in 0xE0100..0xE01EF ||
                    isInvisible(codePoint)
            if (!namesNothing) return false
            index += Character.charCount(codePoint)
        }
        return true
    }

    /** A joiner joins only between characters that join. */
    private fun joinerIsStray(
        previous: Int,
        hasBase: Boolean,
        next: Int,
    ): Boolean =
        !(
            hasBase &&
                Character.getType(previous) in PREVIOUS_JOINING_TYPES &&
                Character.getType(next) in JOINING_TYPES
        )

    /** A variation selector presents only a symbol, digit, or ideograph. */
    private fun selectorIsStray(
        previous: Int,
        hasBase: Boolean,
    ): Boolean {
        val takesSelector =
            Character.getType(previous) in SELECTOR_BASE_TYPES ||
                previous in SELECTOR_BASE_CODE_POINTS ||
                (previous >= 0 && Character.isIdeographic(previous))
        return !(hasBase && takesSelector)
    }
}

/**
 * The filename cap, judged on the finished name. Split out of
 * [BrowserDownload] so that object stays under the detekt
 * TooManyFunctions threshold for objects.
 */
internal object DownloadFilenameCap {
    /**
     * The extension [name] already carries, dot included, or
     * null when its last dot starts no extension. A short
     * alphanumeric suffix is an extension, and so is a long
     * real one (notes.markdown has its extension and gains
     * no second); an unknown long suffix — a word, a date —
     * or a hyphenated tail is not, and the name still gains
     * the type's. One judgement for both readers: the
     * extension check and the numbered dedup name split.
     */
    fun realExtension(
        name: String,
        longExtensions: Set<String>,
    ): String? {
        val dot = name.lastIndexOf('.')
        val suffix = if (dot > 0) name.substring(dot + 1) else ""
        val real =
            suffix.isNotEmpty() &&
                (
                    (suffix.all { it.isLetterOrDigit() } && suffix.length <= 6) ||
                        suffix.lowercase() in longExtensions
                )
        return if (real) name.substring(dot) else null
    }

    /**
     * [name] inside the filename cap, extension preserved. The
     * cap is judged on the finished name, so an extension the
     * MIME type supplied counts inside it, and on UTF-8 bytes
     * as well as characters, so a name of wide characters fits
     * the filesystem's byte limit too.
     */
    fun cap(name: String): String {
        if (name.length <= BrowserDownload.MAX_FILENAME_LENGTH &&
            name.toByteArray(Charsets.UTF_8).size <= BrowserDownload.MAX_FILENAME_BYTES
        ) {
            return name
        }
        val dot = name.lastIndexOf('.')
        // The longest real extension (.webmanifest) counts
        // inside the cap whole, dot included.
        val extension = if (dot > 0 && name.length - dot <= 12) name.substring(dot) else ""
        val stem =
            truncateToFit(
                name.removeSuffix(extension),
                BrowserDownload.MAX_FILENAME_LENGTH - extension.length,
                BrowserDownload.MAX_FILENAME_BYTES - extension.toByteArray(Charsets.UTF_8).size,
            ).trimEnd('.', ' ')
        return stem.ifBlank { "download" } + extension
    }

    /**
     * The longest prefix of [text] inside both budgets, whole
     * code points only. A cut through a written sequence backs
     * off its incomplete tail — a joiner whose next character
     * was cut, half a flag, flag tags without their cancel tag
     * — rather than leaving the half the sanitiser would never
     * have saved; a prefix that is the whole text is untouched.
     */
    fun truncateToFit(
        text: String,
        maxChars: Int,
        maxBytes: Int,
    ): String {
        val result = StringBuilder()
        var bytes = 0
        var index = 0
        while (index < text.length) {
            val codePoint = Character.codePointAt(text, index)
            val chars = Character.charCount(codePoint)
            val width = utf8Width(codePoint)
            if (result.length + chars > maxChars || bytes + width > maxBytes) break
            result.appendCodePoint(codePoint)
            bytes += width
            index += chars
        }
        return if (index < text.length) dropIncompleteTail(result.toString()) else result.toString()
    }

    /**
     * [prefix] without the incomplete sequence a cut left at
     * its end: a trailing joiner or non-joiner joins nothing
     * once what followed it is gone and renders as nothing, a
     * lone regional indicator is half a flag, and tag
     * characters without their cancel tag are invisible — the
     * black flag they spelled from stays. A dot or space at
     * the cut trims first, so it cannot shelter the tail
     * behind it; a mark, selector or skin tone on a base the
     * prefix kept is complete and stays.
     */
    private fun dropIncompleteTail(prefix: String): String {
        var kept = prefix
        while (kept.isNotEmpty()) {
            val last = Character.codePointBefore(kept, kept.length)
            val incomplete =
                last == '.'.code ||
                    last == ' '.code ||
                    last == 0x200C ||
                    last == 0x200D ||
                    last in 0xE0020..0xE007E ||
                    (last in 0x1F1E6..0x1F1FF && trailingRegionalIndicators(kept) % 2 == 1)
            if (!incomplete) break
            kept = kept.substring(0, kept.length - Character.charCount(last))
        }
        return kept
    }

    /** How many regional indicators [text] ends with: flags are pairs. */
    private fun trailingRegionalIndicators(text: String): Int {
        var count = 0
        var index = text.length
        while (index > 0) {
            val codePoint = Character.codePointBefore(text, index)
            if (codePoint !in 0x1F1E6..0x1F1FF) break
            count++
            index -= Character.charCount(codePoint)
        }
        return count
    }

    private fun utf8Width(codePoint: Int): Int =
        when {
            codePoint < 0x80 -> 1
            codePoint < 0x800 -> 2
            codePoint < 0x10000 -> 3
            else -> 4
        }
}

/**
 * The Content-Disposition filename, read by the header's grammar.
 * Split out of [BrowserDownload] so that object stays under the
 * detekt TooManyFunctions threshold for objects.
 */
internal object ContentDispositionFilename {
    fun filenameFrom(header: String): String? {
        // Read the header as parameters, not as text to search:
        // filename-looking text inside another parameter's value
        // (quoted or not) is that value's content, and a longer
        // name ending in filename (xfilename) is a different
        // parameter. Names are case-insensitive.
        var extended: String? = null
        var plain: String? = null
        val continuation = mutableMapOf<Int, Pair<String, Boolean>>()
        val continuationName = Regex("""filename\*(\d+)(\*)?""")
        for (segment in splitHeaderParameters(header)) {
            val equals = segment.indexOf('=')
            if (equals < 0) continue
            val name = segment.substring(0, equals).trim().lowercase()
            val value = segment.substring(equals + 1).trim()
            val segmentMatch = continuationName.matchEntire(name)
            when {
                name == "filename*" -> {
                    // A repeated parameter whose first value
                    // names nothing shadows nothing: the real
                    // name in the second one counts, while a
                    // first real name still wins.
                    if (!namesSomething(extendedFilename(extended) to false)) {
                        extended = parameterValue(value, bareWhole = true)
                    }
                }
                name == "filename" -> {
                    if (!namesSomething(plain to false)) {
                        plain = parameterValue(value, bareWhole = false)
                    }
                }
                segmentMatch != null -> {
                    val index = segmentMatch.groupValues[1].toIntOrNull()
                    val encoded = segmentMatch.groupValues[2] == "*"
                    val existing = index?.let { continuation[it] }
                    // A repeated segment whose first value
                    // names nothing shadows nothing: the
                    // real fragment in the second one
                    // counts, while a first real fragment
                    // still wins.
                    if (index != null &&
                        !namesSomething(existing)
                    ) {
                        continuation[index] =
                            parameterValue(value, bareWhole = encoded) to encoded
                    }
                }
            }
        }
        // RFC 5987 first, then the RFC 2231 continuation,
        // which is the whole name where a plain parameter
        // beside it is only the truncated fallback, then
        // the plain name. A blank name shadows nothing,
        // and neither does one with nothing the sanitiser
        // saves as itself in it: it trims or replaces away,
        // so the real name beside it (or in the URL)
        // counts instead of the download landing as
        // "download" or an underscore.
        return extendedFilename(extended)?.takeIf { namesSomething(it to false) }
            ?: continuationFilename(continuation)?.takeIf { namesSomething(it to false) }
            ?: plain?.takeIf { namesSomething(it to false) }
    }

    /** A header name that survives the sanitiser as a name;
     * no name at all names nothing. An encoded continuation
     * segment is judged decoded, charset prefix and all. */
    private fun namesSomething(segment: Pair<String?, Boolean>?): Boolean {
        val judged =
            if (segment?.second == true) {
                extendedFilename(segment.first)
            } else {
                segment?.first
            }
        return judged != null &&
            judged.isNotBlank() &&
            !DownloadNameCharacters.namesNothing(judged)
    }

    /**
     * The RFC 5987 name decoded: `filename*=UTF-8'en'%encoded`
     * — charset, language tag, then the encoded part after
     * the second single quote, decoded in the charset it
     * names.
     */
    private fun extendedFilename(extended: String?): String? =
        extended?.let { raw ->
            val parts = raw.split('\'', limit = 3)
            if (parts.size == 3) {
                decodeQuietly(parts[2], parts[0].trim().ifBlank { "UTF-8" })
            } else {
                decodeQuietly(raw)
            }
        }

    /**
     * A name split across RFC 2231 continuation segments,
     * assembled in index order, or null when the segments
     * do not run unbroken from zero — a gap (or no first
     * segment) is not a name, and the plain fallback beside
     * it counts instead. An encoded first segment names
     * the charset (`UTF-8''…`); encoded segments join as
     * encoded text before one decode, so a character split
     * across a boundary decodes whole, and a plain segment
     * after them is name text in that charset.
     */
    private fun continuationFilename(segments: Map<Int, Pair<String, Boolean>>): String? {
        if (segments.isEmpty()) return null
        val ordered = mutableListOf<Pair<String, Boolean>>()
        while (true) {
            ordered.add(segments[ordered.size] ?: break)
        }
        if (ordered.size != segments.size) return null
        val first = ordered.first()
        if (!first.second && ordered.none { it.second }) {
            return ordered.joinToString("") { it.first }
        }
        val parts = if (first.second) first.first.split('\'', limit = 3) else emptyList()
        val charset =
            if (parts.size == 3) parts[0].trim().ifBlank { "UTF-8" } else "UTF-8"
        val combined = StringBuilder()
        combined.append(if (parts.size == 3) parts[2] else percentEncoded(first, charset))
        for (segment in ordered.drop(1)) {
            combined.append(
                if (segment.second) segment.first else percentEncoded(segment, charset),
            )
        }
        return decodeQuietly(combined.toString(), charset)
    }

    /** A plain continuation segment as percent-encoded bytes. */
    private fun percentEncoded(
        segment: Pair<String, Boolean>,
        charset: String,
    ): String {
        if (segment.second) return segment.first
        val bytes =
            try {
                segment.first.toByteArray(charset(charset))
            } catch (_: java.nio.charset.UnsupportedCharsetException) {
                segment.first.toByteArray(Charsets.UTF_8)
            } catch (_: java.nio.charset.IllegalCharsetNameException) {
                segment.first.toByteArray(Charsets.UTF_8)
            }
        return bytes.joinToString("") { "%%%02X".format(it.toInt() and 0xFF) }
    }

    /** Header segments split on semicolons outside quoted values. */
    private fun splitHeaderParameters(header: String): List<String> {
        val segments = mutableListOf<String>()
        val current = StringBuilder()
        var inQuotes = false
        var inSingleQuotes = false
        var index = 0
        while (index < header.length) {
            val ch = header[index]
            val next = header.getOrNull(index + 1)
            if (isEscapePair(ch, next)) {
                // An escaped punctuation mark is content: it
                // neither closes a quoted value nor, in a bare
                // value, ends the parameter.
                current.append(ch).append(next)
                index += 2
                continue
            }
            when {
                ch == '"' && !inSingleQuotes -> {
                    inQuotes = !inQuotes
                    current.append(ch)
                }
                isSingleQuoteToggle(ch, inQuotes, inSingleQuotes, current) -> {
                    inSingleQuotes = !inSingleQuotes
                    current.append(ch)
                }
                ch == ';' && !inQuotes && !inSingleQuotes -> {
                    segments.add(current.toString())
                    current.clear()
                }
                else -> current.append(ch)
            }
            index++
        }
        segments.add(current.toString())
        return segments
    }

    /**
     * Whether [ch] escapes [next]: a backslash before
     * punctuation (or a space) is an escape for that character,
     * quoted or bare, while one before a letter or digit is a
     * lone backslash — a Windows-style path separator — and
     * escapes nothing.
     */
    private fun isEscapePair(
        ch: Char,
        next: Char?,
    ): Boolean = ch == '\\' && next != null && !next.isLetterOrDigit()

    /**
     * Whether [ch] opens or closes a single-quoted value: a
     * single quote opening a parameter value is quoting (the
     * sloppy spelling some servers send), while one anywhere
     * else — an apostrophe in an unquoted name, the RFC 5987
     * form's own quotes — is content and toggles nothing.
     */
    private fun isSingleQuoteToggle(
        ch: Char,
        inQuotes: Boolean,
        inSingleQuotes: Boolean,
        current: StringBuilder,
    ): Boolean {
        if (ch != '\'' || inQuotes) return false
        return inSingleQuotes || current.trimEnd().endsWith('=')
    }

    /**
     * A parameter's value with its escapes read: a backslash
     * before punctuation is that punctuation (an escaped
     * semicolon or space is name content), while a lone
     * backslash before a letter, as in a Windows-style path,
     * is left for the sanitiser, not swallowed as an escape.
     * A quoted string — double-quoted by the grammar, or
     * single-quoted in the sloppy spelling some servers send,
     * for the plain form only, since the RFC 5987 form's own
     * single quotes are its syntax — ends at its closing
     * quote; a bare value is whole for the RFC 5987 form,
     * whose encoded part may carry a sloppy unencoded space,
     * and up to the first unescaped space for the plain form,
     * where a space ends the token.
     */
    private fun parameterValue(
        value: String,
        bareWhole: Boolean,
    ): String {
        val quote = value.firstOrNull()
        val quoted = quote == '"' || (quote == '\'' && !bareWhole)
        val name = StringBuilder()
        var index = if (quoted) 1 else 0
        while (index < value.length) {
            val ch = value[index]
            val next = value.getOrNull(index + 1)
            when {
                isEscapePair(ch, next) -> {
                    name.append(next)
                    index += 2
                }
                quoted && ch == quote -> return name.toString()
                !quoted && !bareWhole && ch.isWhitespace() -> return name.toString()
                else -> {
                    name.append(ch)
                    index++
                }
            }
        }
        return name.toString()
    }

    fun decodeQuietly(
        value: String,
        charset: String = "UTF-8",
    ): String? =
        try {
            // Percent-decoding only: a plus in a path segment or an
            // RFC 5987 value is a plus, never the space URLDecoder
            // makes of it in form data. A percent that is not an
            // escape is a literal percent, escaped first so it
            // cannot make URLDecoder refuse the whole name and
            // leave every valid escape around it encoded.
            val literalPercents = value.replace(Regex("%(?![0-9A-Fa-f]{2})"), "%25")
            URLDecoder.decode(literalPercents.replace("+", "%2B"), charset)
        } catch (_: IllegalArgumentException) {
            value
        } catch (_: java.io.UnsupportedEncodingException) {
            decodeQuietly(value)
        }
}

/**
 * The download-identity sidecar (`<name>.download`, two lines — URL
 * and advertised size) that records which download a partial file
 * belongs to. Split out of [BrowserDownload] so that object stays
 * under the detekt TooManyFunctions threshold; the resume rule lives
 * in [BrowserDownload.resolveTarget].
 */
internal object DownloadIdentity {
    /** Sidecar suffix recording which download a partial file belongs to. */
    const val IDENTITY_SUFFIX = ".download"

    /**
     * The address as the loader reads it: tabs and newlines
     * anywhere in it are removed and C0 controls and spaces
     * at its edges strip before loading, so the spelling
     * carrying them and the clean spelling are one
     * download. Only those strip: a no-break space at the
     * edge is not the loader's to remove, and a control
     * inside the address is content. In a special-scheme
     * address (http, https, ftp, ws, wss) a backslash is
     * the path separator the loader reads and the
     * scheme's slashes repair however they are spelled —
     * missing, single, or extra all introduce the same
     * authority — and a scheme-relative address's extra
     * slashes likewise, so those spellings are one
     * download too. A backslash in the query is content,
     * an encoded backslash is content, and a
     * backslash in a non-special scheme is content. The
     * scheme and host are read without case and the
     * scheme's default port drops however it is spelled
     * — leading zeros and an empty port included — so
     * those spellings are one download too, while the
     * path, query, and userinfo keep their case, a
     * non-default port is content, and a scheme-relative
     * address keeps its port, its scheme not being known
     * here. Dot segments resolve before loading and an
     * address with no path loads the root path, so those
     * spellings are one download too, while a dot segment
     * carrying path parameters and an empty segment are
     * content the loader keeps. The fragment is never
     * sent to the server — it names a place inside the
     * file — so an address carrying one and the bare
     * address are one download too, while the query is
     * sent and stays, an empty query and an encoded hash
     * included. A percent triplet names one byte whatever
     * case its hex digits carry, so those spellings are
     * one download too, while a percent naming no byte
     * and an encoded character beside its decoded
     * spelling are content. An empty username with no
     * password, or an empty one, names nobody and drops
     * with its at-sign, and an empty password drops its
     * colon, so those spellings are one download too,
     * while a real password under an empty username and
     * an encoded at-sign are content. A host written in
     * its own script is converted to punycode before
     * connecting, and a percent-spelled host is decoded
     * before that, so those spellings and the plain
     * spelling are one download too, while a host the
     * platform converter reads differently from the
     * loader stays in its decoded spelling. An IPv4
     * address spelled short, in hex, in octal, or as one
     * number is read as the same four-part address, so
     * those spellings are one download too, while a
     * spelling past its range stays as spelled. A
     * bracketed IPv6 address spelled in full, with
     * leading zeros, or with a dotted IPv4 tail is read
     * in its compressed spelling, so those spellings
     * are one download too, while a spelling the loader
     * refuses stays as spelled. A character the loader
     * cannot send as spelled — a space or a letter in
     * its own script in the path, query, or userinfo —
     * is percent-encoded before fetching, each part
     * encoding the characters the loader encodes
     * there, so the spelled and encoded addresses are
     * one download too, while a character the loader
     * sends as spelled in that part stays content.
     */
    fun canonicalUrl(url: String): String {
        val stripped = url.replace(Regex("[\t\r\n]"), "").trim { it <= ' ' }
        val specialScheme = Regex("""(?i)^(https?|ftp|wss?):""").find(stripped)
        val scheme = specialScheme?.value?.dropLast(1)?.lowercase()
        val (prefix, rest) =
            when {
                specialScheme != null ->
                    "$scheme://" to
                        stripped.substring(specialScheme.range.last + 1)
                stripped.length >= 2 && stripped[0] in "/\\" && stripped[1] in "/\\" ->
                    "//" to stripped
                else -> return stripped
            }
        val unfragmented = rest.substringBefore('#')
        val tailStart = unfragmented.indexOf('?')
        val head =
            if (tailStart < 0) unfragmented else unfragmented.substring(0, tailStart)
        val tail = if (tailStart < 0) "" else unfragmented.substring(tailStart)
        val authorityAndPath = head.replace('\\', '/').trimStart('/')
        if (authorityAndPath.isEmpty()) return stripped
        val pathStart = authorityAndPath.indexOf('/')
        val authority =
            if (pathStart < 0) authorityAndPath else authorityAndPath.substring(0, pathStart)
        val path = if (pathStart < 0) "" else authorityAndPath.substring(pathStart)
        val encodedTail =
            if (tail.isEmpty()) tail else "?" + encodeAsLoader(tail.substring(1), QUERY_ENCODE)
        return prefix +
            canonicalPercentEncoding(
                canonicalAuthority(authority, scheme) +
                    encodeAsLoader(canonicalPath(path), PATH_ENCODE) + encodedTail,
            )
    }

    /**
     * Percent triplets in one case: %2f and %2F name the
     * same byte to the server, in the authority, path,
     * and query alike. A percent not followed by two hex
     * digits names no byte and stays as spelled.
     */
    private fun canonicalPercentEncoding(value: String): String = Regex("%[0-9A-Fa-f]{2}").replace(value) { it.value.uppercase() }

    /**
     * A path as the loader reads it: an empty path is
     * the root path, a single-dot segment (however its
     * dot is encoded) leaves its directory standing, and
     * a double-dot segment leaves the segment before it,
     * never climbing past the root. A dot segment at the
     * end leaves a trailing slash. Empty segments stay,
     * so a doubled slash inside the path is content, and
     * a dot segment carrying path parameters is content
     * too — only the exact segment resolves.
     */
    private fun canonicalPath(path: String): String {
        if (path.isEmpty()) return "/"
        val segments = path.substring(1).split('/')
        val stack = mutableListOf<String>()
        for ((index, segment) in segments.withIndex()) {
            when (segment.lowercase()) {
                ".", "%2e" -> if (index == segments.lastIndex) stack.add("")
                "..", ".%2e", "%2e.", "%2e%2e" -> {
                    if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex)
                    if (index == segments.lastIndex) stack.add("")
                }
                else -> stack.add(segment)
            }
        }
        return "/" + stack.joinToString("/")
    }

    /**
     * An authority as the loader reads it: the userinfo
     * keeps its case, the host does not, and the port
     * drops when it is empty or the scheme's default and
     * otherwise loses its leading zeros. Empty userinfo
     * names nobody: an empty username with no password,
     * or an empty one, drops with its at-sign, and an
     * empty password drops its colon, while a real
     * password under an empty username stays. A host in
     * its own script reads as its punycode spelling.
     */
    private fun canonicalAuthority(
        authority: String,
        scheme: String?,
    ): String {
        val userInfoEnd = authority.lastIndexOf('@')
        val userInfo =
            if (userInfoEnd < 0) {
                ""
            } else {
                val stated = authority.substring(0, userInfoEnd)
                val passwordStart = stated.indexOf(':')
                val username =
                    if (passwordStart < 0) stated else stated.substring(0, passwordStart)
                val password =
                    if (passwordStart < 0) null else stated.substring(passwordStart + 1)
                when {
                    username.isEmpty() && password.isNullOrEmpty() -> ""
                    password.isNullOrEmpty() ->
                        encodeAsLoader(username, USERINFO_ENCODE) + "@"
                    else ->
                        encodeAsLoader(username, USERINFO_ENCODE) + ":" +
                            encodeAsLoader(password, USERINFO_ENCODE) + "@"
                }
            }
        val hostAndPort = authority.substring(userInfoEnd + 1)
        val portStart =
            if (hostAndPort.startsWith("[")) {
                val bracketEnd = hostAndPort.indexOf(']')
                if (
                    bracketEnd < 0 ||
                    bracketEnd + 1 >= hostAndPort.length ||
                    hostAndPort[bracketEnd + 1] != ':'
                ) {
                    -1
                } else {
                    bracketEnd + 1
                }
            } else {
                hostAndPort.lastIndexOf(':')
            }
        val host = if (portStart < 0) hostAndPort else hostAndPort.substring(0, portStart)
        val port = if (portStart < 0) null else hostAndPort.substring(portStart + 1)
        return userInfo + canonicalHost(host) + canonicalPort(port, scheme)
    }

    /**
     * A host as the loader reads it: without case, a
     * percent spelling decoded — an encoded letter, an
     * encoded dot between labels, an encoded script
     * spelling alike — and a host written in its own
     * script in the punycode spelling the loader converts
     * it to before connecting, the ideographic full stop
     * counting as a label separator. The platform
     * converter reads a few characters differently from
     * the loader — the sharp s it folds to a double s the
     * loader keeps distinct, the final sigma, and the
     * zero-width joiners — so a host carrying one stays
     * in its decoded spelling rather than merging two
     * hosts, as does a bracketed address, a spelling
     * that decodes to a character no host may carry or
     * names no byte, and a host the converter refuses.
     * An IPv4 address reads in its four-part decimal
     * spelling however it was spelled — short, hex,
     * octal, one number, a trailing dot — while a
     * spelling the loader refuses stays as spelled. A
     * bracketed IPv6 address reads in the compressed
     * spelling the loader connects to — full, leading
     * zeros, uppercase, and a dotted IPv4 tail alike —
     * while a zone id or another spelling it refuses
     * stays as spelled.
     */
    private fun canonicalHost(host: String): String {
        val lowered = host.lowercase()
        if (host.startsWith("[")) return canonicalIpv6(lowered) ?: lowered
        val decoded =
            if ('%' in host) {
                try {
                    // A plus in a host is a plus, not the
                    // space a form encoding reads it as.
                    URLDecoder.decode(host.replace("+", "%2B"), "UTF-8")
                } catch (_: IllegalArgumentException) {
                    return lowered
                }
            } else {
                host
            }
        val forbidden =
            decoded.isEmpty() ||
                decoded.any { it <= ' ' || it == '\u007F' || it in "#%/:<>?@[\\]^|\uFFFD" }
        if (forbidden) return lowered
        val unconvertible =
            decoded.all { it <= '\u007F' } || decoded.any { it in "ßς\u200C\u200D" }
        val spelled =
            if (unconvertible) {
                decoded.lowercase()
            } else {
                try {
                    IDN.toASCII(decoded).lowercase()
                } catch (_: IllegalArgumentException) {
                    return lowered
                }
            }
        return canonicalIpv4(spelled) ?: spelled
    }

    /**
     * A port as the loader reads it, colon included: an
     * empty port and the scheme's default port drop, a
     * stated port loses its leading zeros, and a port
     * that is not a number stays as spelled.
     */
    private fun canonicalPort(
        port: String?,
        scheme: String?,
    ): String {
        val defaultPort =
            when (scheme) {
                "http", "ws" -> "80"
                "https", "wss" -> "443"
                "ftp" -> "21"
                else -> null
            }
        return when {
            port == null || port.isEmpty() -> ""
            !port.all { it.isDigit() } -> ":$port"
            port.trimStart('0').ifEmpty { "0" } == defaultPort -> ""
            else -> ":${port.trimStart('0').ifEmpty { "0" }}"
        }
    }

    /** The sidecar that records which download a file belongs to. */
    fun identityFileFor(targetFile: File): File = File(targetFile.parentFile, targetFile.name + IDENTITY_SUFFIX)

    /**
     * The (URL, advertised size) a file's sidecar records, or null
     * when there is no sidecar or it is unreadable. Size -1 means the
     * server never stated a length.
     */
    fun readIdentity(targetFile: File): Pair<String, Long>? {
        val identity = identityFileFor(targetFile)
        if (!identity.exists()) return null
        val lines =
            try {
                identity.readLines()
            } catch (_: IOException) {
                return null
            }
        if (lines.size < 2) return null
        val size = lines[1].toLongOrNull() ?: return null
        return lines[0] to size
    }

    fun writeIdentity(
        targetFile: File,
        url: String,
        contentLength: Long,
    ) {
        try {
            targetFile.parentFile?.mkdirs()
            // Stored as the loader reads it, so the sidecar
            // holds the one spelling both taps judge by —
            // and a newline in the raw spelling cannot
            // break its two lines.
            identityFileFor(targetFile)
                .writeText("${canonicalUrl(url)}\n$contentLength")
        } catch (_: IOException) {
            // Best-effort: without the sidecar the download still
            // runs, it just cannot resume on the next tap.
        }
    }
}

/** Characters the loader percent-encodes in a path, beyond controls and non-ASCII. */
private const val PATH_ENCODE = " \"#<>?`^{}"

/** Characters the loader percent-encodes in a query, beyond controls and non-ASCII. */
private const val QUERY_ENCODE = " \"#<>'"

/** Characters the loader percent-encodes in userinfo, beyond controls and non-ASCII. */
private const val USERINFO_ENCODE = " \"#<>?`^{|}/:;=@[\\]"

/**
 * A part of the address as the loader sends it: a
 * control, a character past ASCII, or one of [extra]
 * is percent-encoded in UTF-8, so the spelled and
 * encoded addresses are one download. Everything
 * else — an existing percent triplet included —
 * stays as spelled.
 */
private fun encodeAsLoader(
    value: String,
    extra: String,
): String {
    val encoded = StringBuilder(value.length)
    var index = 0
    while (index < value.length) {
        val character = value[index]
        if (character > '\u007E' || character <= ' ' || character in extra) {
            val end =
                if (character.isHighSurrogate() &&
                    index + 1 < value.length &&
                    value[index + 1].isLowSurrogate()
                ) {
                    index + 2
                } else {
                    index + 1
                }
            for (byte in value.substring(index, end).toByteArray(Charsets.UTF_8)) {
                encoded.append('%')
                encoded.append("%02X".format(byte.toInt() and 0xFF))
            }
            index = end
        } else {
            encoded.append(character)
            index++
        }
    }
    return encoded.toString()
}

/**
 * An IPv4 address in its four-part decimal spelling,
 * or null when the host is not one the loader reads
 * as an address: one to four parts, each decimal,
 * hex behind 0x, or octal behind a leading zero —
 * a bare prefix naming zero — every part but the
 * last at most 255 and the last filling the bytes
 * the missing parts leave, a single trailing dot
 * allowed. A name that merely ends in a number, a
 * part past its range, an octal part carrying an 8,
 * and an empty part are not addresses here, however
 * close they look.
 */
private fun canonicalIpv4(host: String): String? {
    val stated = host.split('.')
    val parts =
        if (stated.size > 1 && stated.last().isEmpty()) {
            stated.dropLast(1)
        } else {
            stated
        }
    if (parts.size !in 1..4 || parts.any { it.isEmpty() }) return null
    val values = parts.map { ipv4PartValue(it) ?: return null }
    if (values.dropLast(1).any { it > 255 }) return null
    val lastLimit = 1L shl (8 * (5 - values.size))
    if (values.last() >= lastLimit) return null
    var address = values.last()
    for ((index, value) in values.dropLast(1).withIndex()) {
        address += value shl (8 * (3 - index))
    }
    return (3 downTo 0).joinToString(".") {
        ((address shr (8 * it)) and 255).toString()
    }
}

/**
 * One IPv4 part as the loader numbers it, or null
 * when it is not a number in its radix — decimal,
 * hex behind 0x, octal behind a leading zero, a
 * bare prefix naming zero — or past the whole
 * address range.
 */
private fun ipv4PartValue(part: String): Long? {
    val (digits, radix) =
        when {
            part.startsWith("0x") -> part.substring(2) to 16
            part.length > 1 && part.startsWith("0") ->
                part.substring(1) to 8
            else -> part to 10
        }
    if (digits.isEmpty()) return 0
    var value = 0L
    for (digit in digits) {
        val digitValue = digit.digitToIntOrNull(radix) ?: return null
        value = value * radix + digitValue
        if (value > 4294967295L) return null
    }
    return value
}

/**
 * A bracketed IPv6 address in the compressed spelling
 * the loader connects to, or null when it is not one
 * the loader reads: eight hex pieces, a single ::
 * standing for the zero pieces it leaves out, and a
 * dotted IPv4 tail — four strict decimal parts, no
 * leading zeros — counting for the last two pieces.
 * A zone id, a piece past four hex digits, too many
 * pieces, a doubled compression, and a short tail
 * are not addresses here, however close they look.
 * The longest run of at least two zero pieces
 * compresses, the first such run when runs tie, and
 * a lone zero piece stays spelled.
 */
private fun canonicalIpv6(host: String): String? {
    if (!host.endsWith("]")) return null
    val pieces = ipv6Pieces(host.substring(1, host.length - 1)) ?: return null
    return ipv6Spelling(pieces)
}

/** Eight IPv6 pieces in the loader's compressed spelling. */
private fun ipv6Spelling(pieces: List<Int>): String {
    var compress = -1
    var compressLength = 1
    var runStart = -1
    for ((index, piece) in pieces.withIndex()) {
        if (piece == 0) {
            if (runStart < 0) runStart = index
            if (index - runStart + 1 > compressLength) {
                compress = runStart
                compressLength = index - runStart + 1
            }
        } else {
            runStart = -1
        }
    }
    val spelled = StringBuilder("[")
    var ignoring = false
    for ((index, piece) in pieces.withIndex()) {
        if (ignoring && piece == 0) continue
        ignoring = false
        if (index == compress) {
            spelled.append(if (index == 0) "::" else ":")
            ignoring = true
            continue
        }
        spelled.append(piece.toString(16))
        if (index != pieces.lastIndex) spelled.append(":")
    }
    return spelled.append("]").toString()
}

/**
 * The eight pieces of an IPv6 address as spelled
 * inside its brackets, or null when the spelling is
 * not one the loader reads.
 */
private fun ipv6Pieces(inner: String): List<Int>? {
    val compress = inner.indexOf("::")
    if (compress != inner.lastIndexOf("::")) return null
    if (compress < 0) {
        val values = ipv6PieceValues(inner.split(':'), true) ?: return null
        return values.takeIf { it.size == 8 }
    }
    val left = inner.substring(0, compress)
    val right = inner.substring(compress + 2)
    val leftValues =
        if (left.isEmpty()) {
            emptyList()
        } else {
            ipv6PieceValues(left.split(':'), false) ?: return null
        }
    val rightValues =
        if (right.isEmpty()) {
            emptyList()
        } else {
            ipv6PieceValues(right.split(':'), true) ?: return null
        }
    if (leftValues.size + rightValues.size > 7) return null
    return leftValues +
        List(8 - leftValues.size - rightValues.size) { 0 } +
        rightValues
}

/**
 * Hex pieces as spelled, a dotted IPv4 tail at the
 * very end counting for two, or null when a piece
 * is empty, past four hex digits, or not hex.
 */
private fun ipv6PieceValues(
    parts: List<String>,
    ipv4TailAllowed: Boolean,
): List<Int>? {
    val values = mutableListOf<Int>()
    for ((index, part) in parts.withIndex()) {
        if ('.' in part) {
            if (!ipv4TailAllowed || index != parts.lastIndex) return null
            values.addAll(ipv4TailPieces(part) ?: return null)
        } else {
            if (part.length !in 1..4) return null
            values.add(part.toIntOrNull(16) ?: return null)
        }
    }
    return values
}

/**
 * A dotted IPv4 tail as its two pieces, or null
 * when it is not four strict decimal parts — no
 * leading zeros, none past 255.
 */
private fun ipv4TailPieces(part: String): List<Int>? {
    val bytes = part.split('.')
    if (bytes.size != 4) return null
    val values =
        bytes.map {
            if (it.length !in 1..3 || (it.length > 1 && it.startsWith("0"))) {
                return null
            }
            it.toIntOrNull()?.takeIf { value -> value <= 255 } ?: return null
        }
    return listOf(values[0] * 256 + values[1], values[2] * 256 + values[3])
}
