package com.teleflip.app.mcp

import java.net.IDN
import java.net.URI
import java.text.Normalizer

/**
 * MCP client configuration (Phase 3a, Route B — hand-rolled JSON-RPC).
 *
 * Pure Kotlin: no Android imports, so this file is covered by plain-JUnit
 * tests. The server URL is stored plain (a URL is not a secret); the bearer
 * token is encrypted at rest by [com.teleflip.app.storage.McpStorage] via
 * `ProxyStorage.encrypt` — never store it plain yourself.
 */
data class McpConfig(
    val serverUrl: String,
    val bearerToken: String,
    val enabled: Boolean,
) {
    companion object {
        private const val MAX_BEARER_TOKEN_CHARS = 8192

        /**
         * Normalise a user-typed server address to the base URL the client
         * posts to (with `/mcp` appended by [McpClient] when absent).
         *
         * - blank → null
         * - no scheme → `https://` is prepended (never silently `http://`)
         * - `http://` is allowed only for a local host (`localhost`,
         *   loopback, the `0.0.0.0/8` "this host" range a dev
         *   server log names, and the RFC 1918 private ranges
         *   `10.0.0.0/8`, `172.16.0.0/12`, `192.168.0.0/16` as
         *   literals, plus their IPv6 counterparts: `::`, `::1`,
         *   the unique-local `fc00::/7`, and IPv4-mapped
         *   literals wrapping a local IPv4 address) — the
         *   dev-server case
         * - userinfo (`user:pass@`) → null: it would be silently
         *   dropped when the URL is rebuilt, so credentials typed
         *   into the address must not vanish unnoticed (the bearer
         *   token has its own field)
         * - a port outside 1..65535, or a bare colon with no port
         *   after it → null (it could never connect as typed)
         * - a trailing-dot host (`localhost.`) is the same host in
         *   fully-qualified form: the dot is stripped so it judges
         *   and stores as the plain name
         * - the scheme's default port (`https` 443, `http` 80) is
         *   stripped for the same reason; any other port is a real
         *   choice and is kept
         * - a host label over 63 chars or a host over 253 → null
         *   (DNS can never resolve it)
         * - a host made only of numbers that is not a plain
         *   dotted quad (one big integer, a hex form, a
         *   leading-zero octet) → null: resolvers disagree on
         *   what address it names, so it could land on a
         *   different host than the one typed
         * - an `xn--` label that is not the canonical
         *   punycode encoding of a unicode name (`xn--a`
         *   decodes to a lone control character, `xn--abc-`
         *   to plain ASCII) → null: no resolver can ever
         *   resolve it. A real A-label is judged by decoding
         *   and re-encoding it, never by a round trip through
         *   the platform IDN conversion, which would also
         *   refuse `xn--fa-hia` — the punycode form is the
         *   only way to name a host carrying a
         *   transitional-deviation character
         * - a non-canonical embedded IPv4 tail in an IPv6
         *   literal (`[::ffff:0177.0.0.1]`) → null: the
         *   dotted tail is an IPv4 address and carries the
         *   same leading-zero ambiguity as the plain form,
         *   so it must be a plain dotted quad too
         * - an IPv6 zone suffix (`[fd00::1%25eth0]`) → null: the
         *   zone names an interface on the machine the address
         *   was copied from, and the client's URL connection
         *   cannot use it, so it would save and only fail at
         *   first connect
         * - a unicode (IDN) host is converted to its punycode
         *   A-label form and stored as that, except the
         *   transitional-deviation characters (ß, ς, ZWJ,
         *   ZWNJ), the characters the platform conversion
         *   silently drops (soft hyphen, Mongolian hyphen,
         *   zero-width space, word joiner, BOM, the
         *   variation selectors, the Mongolian free
         *   variation selectors, the combining grapheme
         *   joiner), and
         *   compatibility characters it maps onto plain
         *   ASCII (fullwidth letters, circled letters,
         *   superscripts, ligatures, fullwidth dots) →
         *   null: the conversion maps or drops those into
         *   a different name than the modern one, so
         *   converting would point the client at a host
         *   other than the one typed; a punycode label
         *   decoding to a compatibility character (an
         *   Arabic presentation form, halfwidth katakana)
         *   is judged on its decoded name the same way
         * - a label beginning or ending with a hyphen, or
         *   beginning with a combining mark → null: no
         *   registrar takes that name in any spelling, but
         *   the platform conversion happily punycodes the
         *   unicode form past the ASCII judgement, and the
         *   punycode spelling decodes canonically, so both
         *   are judged on the name they carry
         * - a label with hyphens in the third and fourth
         *   positions but no `xn--` prefix (`ab--cd`) →
         *   null: that pair is reserved for the A-label
         *   prefix, so the label is a fake A-label no
         *   registrar takes and strict resolvers refuse;
         *   the unicode and punycode spellings of a name
         *   carrying the pair are judged the same way
         * - a Hangul filler (U+115F, U+1160) in a label →
         *   null: those placeholders for a missing jamo are
         *   IDNA2008-disallowed, but the platform conversion
         *   punycodes them and the punycode spelling decodes
         *   canonically, so both spellings are judged
         * - a CONTEXTJ punctuation mark out of context →
         *   null: the middle dot (U+00B7) is a name
         *   character only between two l's, the katakana
         *   middle dot (U+30FB) only in a label carrying a
         *   Japanese-script character, and the Greek lower
         *   numeral sign (U+0375) only before a Greek
         *   letter, but the platform conversion punycodes
         *   all three context-free and their punycode
         *   spellings decode canonically, so both spellings
         *   are judged; the joiners (ZWJ U+200D only after
         *   a virama, ZWNJ U+200C only after a virama or
         *   between Arabic-script letters) are judged the
         *   same way on the decoded name
         * - a label decoding to a code point no IDNA
         *   profile takes in a name (a format/bidi
         *   control, a private-use or unassigned code
         *   point, a noncharacter, the combining grapheme
         *   joiner, a Khmer inherent vowel) → null: the
         *   typed spellings already refuse, but the
         *   punycode spellings decode canonically, so the
         *   decoded name is judged
         * - a label decoding to an uppercase or titlecase
         *   letter → null: a registered name is case-folded,
         *   and the typed uppercase spelling converts to the
         *   lowercase A-label, so the uppercase decoding is
         *   a second label beside the registered one that
         *   can never resolve
         * - a label mixing a strong left-to-right letter
         *   with a strong right-to-left one (a Latin letter
         *   beside a Hebrew or Arabic one, either order)
         *   → null: no registrar takes a mixed-direction
         *   name (RFC 5893); the typed spelling already
         *   refuses in the platform conversion, but the
         *   punycode spelling decodes canonically, so the
         *   decoded name is judged
         * - a path other than ``, `/` or `/mcp` → null (the client owns
         *   the path); a query or fragment → null
         * - trailing `/` is stripped; a trailing `/mcp` is kept
         */
        fun normalizeServerUrl(raw: String): String? {
            val uri = parseServerUri(raw) ?: return null
            val scheme = uri.scheme?.lowercase() ?: return null
            val host = uri.host?.lowercase()?.removeSuffix(".") ?: return null
            if (host.isBlank() || '%' in host || !isResolvableHostShape(host)) return null
            if (hasRejectedParts(uri)) return null
            if (scheme == "http" && !isLocalHost(host)) return null
            val normalizedPath = normalizePath(uri.path ?: "") ?: return null
            val port = portSuffix(scheme, uri.port)
            // An IPv6 literal needs its brackets in a URL; some
            // URI implementations hand the host back without them.
            val displayHost = if (':' in host && !host.startsWith("[")) "[$host]" else host
            return "$scheme://$displayHost$port$normalizedPath"
        }

        // Userinfo would be dropped on rebuild, an out-of-range
        // port could never connect, and the client owns the path
        // so a query/fragment has nowhere to go.
        private fun hasRejectedParts(uri: URI): Boolean =
            uri.rawUserInfo != null ||
                (uri.port != -1 && uri.port !in 1..65535) ||
                // A bare trailing colon promises a port that is
                // not there; URI parses it as no port, so without
                // this the colon would silently vanish on rebuild.
                uri.rawAuthority?.endsWith(":") == true ||
                uri.rawQuery != null ||
                uri.fragment != null

        // DNS limits: one label at most 63 chars, the whole
        // name at most 253. An overlong name saves fine today
        // and only fails at first connect. IP literals (the
        // colon form) are not DNS names and skip the check,
        // except their dotted tail: that tail is an IPv4
        // address, so it must be a plain dotted quad like
        // the unembedded form — a leading-zero octet
        // ([::ffff:0177.0.0.1]) names different addresses
        // to different resolvers.
        // A host made only of numbers must be a plain dotted
        // quad: the integer (2130706433), hex (0x7f000001),
        // and leading-zero (0177.0.0.1) spellings name
        // different addresses to different resolvers — some
        // read them as an address, some as a DNS name — so
        // the client could land on a host other than the one
        // typed, bearer token included.
        private fun isResolvableHostShape(host: String): Boolean {
            if (':' in host) {
                val bare = host.removeSurrounding("[", "]")
                if ('.' !in bare) return true
                return parseIpv4Octets(bare.substringAfterLast(':')) != null
            }
            val labels = host.split('.')
            if (host.length > 253 || labels.any { it.length !in 1..63 }) return false
            if (labels.any { it.startsWith("xn--") && !isValidPunycodeLabel(it) }) return false
            if (labels.any { hasReservedHyphens(it) }) return false
            return !labels.all { isNumericLabel(it) } || parseIpv4Octets(host) != null
        }

        private fun parseServerUri(raw: String): URI? {
            val trimmed = raw.trim()
            if (trimmed.isBlank()) return null
            val withScheme = if ("://" in trimmed) trimmed else "https://$trimmed"
            val ascii = withAsciiHost(withScheme) ?: return null
            val uri =
                try {
                    URI(ascii)
                } catch (ignored: Exception) {
                    return null
                }
            val scheme = uri.scheme?.lowercase() ?: return null
            if (scheme != "http" && scheme != "https") return null
            if (uri.host.isNullOrBlank()) return null
            return uri
        }

        private fun normalizePath(path: String): String? =
            when (path) {
                "", "/" -> ""
                "/mcp", "/mcp/" -> "/mcp"
                else -> null
            }

        /**
         * The bearer token as it may be sent in the
         * `Authorization` header, or null when it may not be
         * sent at all. A pasted token often carries surrounding
         * whitespace, so that is trimmed first. What remains
         * must be non-empty, bounded, and visible ASCII only
         * (0x21-0x7E, the shape real tokens take): internal
         * spaces, controls, or non-ASCII would make the
         * platform header writer throw out of a call that
         * promises never to throw, a CRLF would inject extra
         * header lines, and an unbounded value bloats every
         * request. The client drops an unusable token and
         * calls without it; the settings dialog refuses to
         * save one, so a bad paste is named at entry instead
         * of surfacing later as a silent auth failure.
         */
        fun usableBearerToken(raw: String): String? {
            val token = raw.trim()
            val usable =
                token.isNotEmpty() &&
                    token.length <= MAX_BEARER_TOKEN_CHARS &&
                    token.all { it.code in 0x21..0x7E }
            return if (usable) token else null
        }

        /** Configured means enabled AND holding a usable server URL. */
        fun isConfigured(config: McpConfig): Boolean = config.enabled && normalizeServerUrl(config.serverUrl) != null

        // Literal private IPv4 only: a prefix check would also
        // match public hostnames such as 10.evil.example or
        // 192.168.evil.example, sending the bearer token over
        // plaintext HTTP to whoever registers that name.
        private fun isLocalHost(host: String): Boolean {
            if (host == "localhost") return true
            // IPv6 literal, bracketed or not depending on the
            // URI implementation.
            val bare = host.removeSurrounding("[", "]")
            if (':' in bare) return isLocalIpv6(bare)
            val octets = parseIpv4Octets(host) ?: return false
            return isLocalIpv4(octets)
        }
    }
}

// The URL with a unicode (IDN) host converted to its
// punycode A-label form, or null when the host cannot
// be converted safely. URI parses a unicode host as
// host=null, so without this the same server typed in
// punycode worked and typed in unicode was refused.
// java.net.IDN is IDNA2003-transitional: ß maps to "ss",
// final sigma ς to σ, and ZWJ/ZWNJ are dropped, where
// the modern UTS46 non-transitional name is a different
// punycode label. Its ignored characters (soft hyphen,
// Mongolian hyphen, zero-width space, word joiner, BOM,
// the variation selectors U+FE00..U+FE0F, the Mongolian
// free variation selectors U+180B..U+180D, and the
// combining grapheme joiner U+034F) are dropped wherever
// they sit, so a host typed with one collapses onto the
// plain name — "localhost" carrying a variation selector
// would even earn plaintext http. Its nameprep also
// applies compatibility mapping: fullwidth letters, a
// circled letter, a superscript, a ligature, or a
// fullwidth dot collapse onto plain ASCII, so the
// stored host is again a different name than the one
// typed (a fullwidth "localhost" would even earn
// plaintext http). A host whose compatibility form
// (NFKC) differs from its canonical form (NFC) carries
// such a character; the ideographic full stop maps to
// a label dot without either form showing it, so it is
// named beside them. The Hangul fillers U+115F..U+1160
// are named there too: IDNA2008-disallowed, yet IDN
// punycodes them into a name no registrar takes.
// Canonical equivalence is not
// compatibility: a decomposed accent still converts.
// Converting any of those would point the client
// (bearer token included) at a host other than the
// one typed, so they refuse instead and the punycode
// form remains the way to name that server.
// Only the host is touched: userinfo, port, and path
// pass through for the caller's own judgement, and an
// IP literal or plain ASCII host is returned as-is.
private fun withAsciiHost(url: String): String? {
    val authorityStart = url.indexOf("://") + 3
    val authorityEnd = url.indexOfAny(charArrayOf('/', '?', '#'), authorityStart)
    val end = if (authorityEnd >= 0) authorityEnd else url.length
    val authority = url.substring(authorityStart, end)
    val hostStart = authority.lastIndexOf('@') + 1
    val hostPort = authority.substring(hostStart)
    if (hostPort.startsWith("[")) return url
    val host = hostPort.substringBefore(':')
    if (host.all { it.code < 0x80 }) return url
    // A label may not begin or end with a hyphen, nor
    // begin with a combining mark: no registrar takes
    // that name, but IDN converts it to a punycode label
    // URI accepts, where the ASCII spelling is refused
    // by URI parsing. Judge the typed labels here; the
    // punycode spelling is judged on its decoded name.
    val labels = host.split('.')
    if (labels.any { isRefusedTypedLabel(it) }) return null
    if (host.any { it in "ßς\u00AD\u034F\u115F\u1160\u1806\u180B\u180C\u180D\u200B\u200C\u200D\u2060\uFEFF\u3002" }) return null
    if (host.any { it in '\uFE00'..'\uFE0F' }) return null
    if (Normalizer.normalize(host, Normalizer.Form.NFKC) !=
        Normalizer.normalize(host, Normalizer.Form.NFC)
    ) {
        return null
    }
    val ascii =
        try {
            IDN.toASCII(host)
        } catch (ignored: IllegalArgumentException) {
            return null
        }
    if (ascii.isEmpty() || ascii.any { it.code >= 0x80 }) return null
    val prefix = url.substring(0, authorityStart + hostStart)
    val suffix = url.substring(authorityStart + hostStart + host.length)
    return prefix + ascii + suffix
}

// Hyphens in the third and fourth positions are
// reserved for the xn-- A-label prefix; a label
// carrying them without that prefix is a fake
// A-label. A real xn-- label is exempt here and
// judged on the name it decodes to instead; the
// unicode spelling converts to a punycode label
// whose decoded name carries the pair, so that
// judgement refuses it in every spelling.
private fun hasReservedHyphens(label: String): Boolean = label.drop(2).startsWith("--") && !label.startsWith("xn--")

// A combining mark (non-spacing, spacing-combining, or
// enclosing): it needs a base character before it, so a
// label beginning with one is not a registrable name.
private fun isCombiningMark(codePoint: Int): Boolean =
    when (Character.getType(codePoint).toByte()) {
        Character.NON_SPACING_MARK,
        Character.COMBINING_SPACING_MARK,
        Character.ENCLOSING_MARK,
        -> true
        else -> false
    }

// A typed unicode label no registrar takes: a hyphen
// at either edge, a combining mark with no base
// character before it, or a CONTEXTJ punctuation mark
// out of context. Judged on the typed label here; the
// punycode spelling is judged on its decoded name.
private fun isRefusedTypedLabel(label: String): Boolean =
    label.startsWith("-") ||
        label.endsWith("-") ||
        (label.isNotEmpty() && isCombiningMark(label.codePointAt(0))) ||
        !hasValidContextJ(labelCodePoints(label))

// The code points of one typed label, surrogate pairs
// joined, so the CONTEXTJ judgement sees the same
// characters the punycode spelling decodes to.
private fun labelCodePoints(label: String): List<Int> {
    val codePoints = mutableListOf<Int>()
    var index = 0
    while (index < label.length) {
        val codePoint = label.codePointAt(index)
        codePoints.add(codePoint)
        index += Character.charCount(codePoint)
    }
    return codePoints
}

// CONTEXTJ punctuation (RFC 5892 Appendix A): the
// middle dot U+00B7 is a name character only between
// two l's (Catalan l\u00B7l), the katakana middle dot
// U+30FB only in a label carrying a Hiragana, Katakana,
// or Han character, the Greek lower numeral sign
// U+0375 only before a Greek-script character, and
// the Hebrew geresh U+05F3 and gershayim U+05F4 only
// after a Hebrew-script character; a label also may
// not mix Arabic-Indic digits U+0660..U+0669 with
// Extended Arabic-Indic digits U+06F0..U+06F9. The
// joiners are CONTEXTJ too: ZWJ U+200D only after a
// virama, ZWNJ U+200C only after a virama or between
// Arabic-script letters. The platform conversion
// punycodes the middle dots, the numeral sign, and
// the mixed digits context-free, and the geresh and
// joiner punycode spellings decode canonically even
// where the typed spellings are refused, so the typed
// label is judged here and the punycode spelling on
// its decoded name. A label mixing a strong
// left-to-right letter with a strong right-to-left
// one (RFC 5893) is judged here too, for the same
// reason: the typed spelling throws in the platform
// conversion's BiDi rules, the punycode spelling
// decodes canonically and saved. A right-to-left
// label mixing European digits with Arabic-Indic
// digits (RFC 5893) is judged here for the same
// reason; either digit kind alone is a name. A label
// carrying a right-to-left letter or an Arabic-Indic
// digit is a BiDi label (RFC 5893): its first
// character must be a strong letter, left-to-right
// or right-to-left, and a left-to-right label may
// not carry Arabic-Indic digits, so a digit-first
// right-to-left label and an Arabic-Indic digit
// beside a Latin letter are judged here too; a
// digit-first label with no right-to-left character
// is no BiDi label and stays a name. A label carrying
// a strong letter may not end on a weak or neutral
// character either (RFC 5893): its last character
// must be a strong letter, a digit, or a combining
// mark, so a Hebrew label ending on a snowman and a
// Latin label ending on one are judged here too,
// while a symbol label with no strong letter at all
// stays a name. A lone surrogate carries no
// direction; the conversion refuses it later either
// way.
private fun hasValidContextJ(codePoints: List<Int>): Boolean {
    val directions =
        codePoints
            .filter { it !in 0xD800..0xDFFF }
            .map { Character.getDirectionality(it) }
    if (!hasValidBidiLabel(directions)) return false
    val japaneseScripts =
        setOf(
            Character.UnicodeScript.HIRAGANA,
            Character.UnicodeScript.KATAKANA,
            Character.UnicodeScript.HAN,
        )
    val hasJapanese = codePoints.any { scriptOf(it) in japaneseScripts }
    if (mixesArabicDigits(codePoints)) return false
    return codePoints.indices.all { isValidContextJAt(codePoints, it, hasJapanese) }
}

// The weak and neutral directions a label carrying a
// strong letter may not end on (RFC 5893): European
// number separator and terminator, common number
// separator, and other neutrals.
private val WEAK_ENDING_DIRECTIONS =
    setOf(
        Character.DIRECTIONALITY_EUROPEAN_NUMBER_SEPARATOR,
        Character.DIRECTIONALITY_EUROPEAN_NUMBER_TERMINATOR,
        Character.DIRECTIONALITY_COMMON_NUMBER_SEPARATOR,
        Character.DIRECTIONALITY_OTHER_NEUTRALS,
    )

// The strong directions a BiDi label may begin on
// (RFC 5893): left-to-right, right-to-left, and
// right-to-left Arabic.
private val STRONG_DIRECTIONS =
    setOf(
        Character.DIRECTIONALITY_LEFT_TO_RIGHT,
        Character.DIRECTIONALITY_RIGHT_TO_LEFT,
        Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC,
    )

// The BiDi label rules named above, judged on the
// label's character directions alone.
private fun hasValidBidiLabel(directions: List<Byte>): Boolean {
    val hasLeftToRight =
        directions.any { it == Character.DIRECTIONALITY_LEFT_TO_RIGHT }
    val hasRightToLeft =
        directions.any {
            it == Character.DIRECTIONALITY_RIGHT_TO_LEFT ||
                it == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC
        }
    if (hasLeftToRight && hasRightToLeft) return false
    val hasArabicNumber =
        directions.any { it == Character.DIRECTIONALITY_ARABIC_NUMBER }
    if (hasRightToLeft &&
        directions.any { it == Character.DIRECTIONALITY_EUROPEAN_NUMBER } &&
        hasArabicNumber
    ) {
        return false
    }
    if (endsOnWeakDirection(directions, hasLeftToRight || hasRightToLeft)) return false
    if (!hasRightToLeft && !hasArabicNumber) return true
    val first = directions.firstOrNull()
    if (first !in STRONG_DIRECTIONS) return false
    return first != Character.DIRECTIONALITY_LEFT_TO_RIGHT || !hasArabicNumber
}

// A label carrying a strong letter ends on a weak or
// neutral direction; a symbol label with no strong
// letter at all keeps its ending.
private fun endsOnWeakDirection(
    directions: List<Byte>,
    hasStrong: Boolean,
): Boolean = hasStrong && directions.lastOrNull() in WEAK_ENDING_DIRECTIONS

// One code point's CONTEXTJ context, judged at its
// position in the label; anything not named above is
// a name character wherever it sits.
private fun isValidContextJAt(
    codePoints: List<Int>,
    index: Int,
    hasJapanese: Boolean,
): Boolean =
    when (codePoints[index]) {
        0x00B7 ->
            codePoints.getOrNull(index - 1)?.let { it == 'l'.code || it == 'L'.code } == true &&
                codePoints.getOrNull(index + 1)?.let { it == 'l'.code || it == 'L'.code } == true
        0x30FB -> hasJapanese
        0x0375 ->
            codePoints.getOrNull(index + 1)?.let {
                scriptOf(it) == Character.UnicodeScript.GREEK
            } == true
        0x05F3, 0x05F4 ->
            codePoints.getOrNull(index - 1)?.let {
                scriptOf(it) == Character.UnicodeScript.HEBREW
            } == true
        0x200C, 0x200D -> hasValidJoinerContext(codePoints, index)
        else -> true
    }

// Arabic-Indic digits U+0660..U+0669 and Extended
// Arabic-Indic digits U+06F0..U+06F9 are two spellings
// of the same digits; a label carrying both is not a
// registrable name (RFC 5892 Appendix A.8/A.9).
private fun mixesArabicDigits(codePoints: List<Int>): Boolean =
    codePoints.any { it in 0x0660..0x0669 } &&
        codePoints.any { it in 0x06F0..0x06F9 }

// A joiner in context (RFC 5892 Appendix A.1/A.2):
// ZWJ U+200D only directly after a virama (canonical
// combining class 9), ZWNJ U+200C after a virama or
// between two Arabic-script letters, where it keeps
// the letters from joining (the Persian use). The
// typed spellings already refuse — the platform
// conversion drops both joiners — so this judgement
// is what catches their punycode spellings, while an
// in-context name stays nameable in punycode.
private fun hasValidJoinerContext(
    codePoints: List<Int>,
    index: Int,
): Boolean {
    val before = codePoints.getOrNull(index - 1) ?: return false
    if (before in VIRAMA_CODE_POINTS) return true
    if (codePoints[index] != 0x200C) return false
    val after = codePoints.getOrNull(index + 1) ?: return false
    return scriptOf(before) == Character.UnicodeScript.ARABIC &&
        scriptOf(after) == Character.UnicodeScript.ARABIC
}

// Every code point with canonical combining class 9
// (the viramas and their kin), which is the context
// RFC 5892 names for the joiners. The platform
// exposes no combining-class lookup this pure file
// can call, so the set is named outright.
private val VIRAMA_CODE_POINTS =
    setOf(
        0x094D, 0x09CD, 0x0A4D, 0x0ACD, 0x0B4D, 0x0BCD, 0x0C4D, 0x0CCD,
        0x0D3B, 0x0D3C, 0x0D4D, 0x0DCA, 0x0E3A, 0x0EBA, 0x0F84, 0x1039,
        0x103A, 0x1714, 0x1715, 0x1734, 0x17D2, 0x1A60, 0x1B44, 0x1BAA,
        0x1BAB, 0x1BF2, 0x1BF3, 0x2D7F, 0xA806, 0xA82C, 0xA8C4, 0xA953,
        0xA9C0, 0xAAF6, 0xABED, 0x10A3F, 0x11046, 0x11070, 0x1107F, 0x110B9,
        0x11133, 0x11134, 0x111C0, 0x11235, 0x112EA, 0x1134D, 0x11442, 0x114C2,
        0x115BF, 0x1163F, 0x116B6, 0x1172B, 0x11839, 0x1193D, 0x1193E, 0x119E0,
        0x11A34, 0x11A47, 0x11A99, 0x11C3F, 0x11D44, 0x11D45, 0x11D97, 0x11F41,
        0x11F42,
    )

// A lone surrogate is not a character in any script;
// naming it UNKNOWN keeps the judgement total on a
// typed label carrying one (the conversion refuses it
// later either way).
private fun scriptOf(codePoint: Int): Character.UnicodeScript =
    if (codePoint in 0xD800..0xDFFF) {
        Character.UnicodeScript.UNKNOWN
    } else {
        Character.UnicodeScript.of(codePoint)
    }

// One host label as a number: plain decimal digits, or
// the 0x hex form some resolvers also read as an address
// part. The host is already lowercased by the caller.
private fun isNumericLabel(label: String): Boolean {
    if (label.all { it in '0'..'9' }) return true
    if (!label.startsWith("0x") || label.length <= 2) return false
    return label.drop(2).all { it in '0'..'9' || it in 'a'..'f' }
}

// The ":port" suffix to store, or "" when there is no
// port to name: none typed, or the scheme's own default
// (https 443, http 80), which names the same server.
private fun portSuffix(
    scheme: String,
    port: Int,
): String {
    val defaultPort = if (scheme == "https") 443 else 80
    return if (port == -1 || port == defaultPort) "" else ":$port"
}

// Loopback, the 0.0.0.0/8 "this host on this network"
// range (the address a dev server log prints; as a
// literal it can only reach this device or fail, never
// a remote host), plus all three RFC 1918 private
// ranges; 172.16.0.0/12 is only 172.16-172.31 in the
// second octet, the rest of 172/8 is public.
private fun isLocalIpv4(octets: List<Int>): Boolean =
    octets[0] == 0 ||
        octets[0] == 127 ||
        octets[0] == 10 ||
        (octets[0] == 172 && octets[1] in 16..31) ||
        (octets[0] == 192 && octets[1] == 168)

// IPv6 counterparts of the IPv4 judgement: ::
// unspecified (the 0.0.0.0 counterpart) and ::1
// loopback, fc00::/7 unique-local (the private range;
// link-local fe80::/10 stays out, like 169.254.0.0/16),
// and an IPv4-mapped literal (::ffff:a.b.c.d, either
// tail form) judged by the address inside it. Judged
// on the parsed groups, so compressed, expanded, and
// leading-zero spellings of one address agree.
private fun isLocalIpv6(host: String): Boolean {
    val groups = parseIpv6Groups(host) ?: return false
    if (groups.all { it == 0 }) return true
    if (groups.dropLast(1).all { it == 0 } && groups.last() == 1) return true
    if (groups[0] in 0xFC00..0xFDFF) return true
    val mapped = groups.take(5).all { it == 0 } && groups[5] == 0xFFFF
    if (!mapped) return false
    val octets =
        listOf(
            groups[6] shr 8,
            groups[6] and 0xFF,
            groups[7] shr 8,
            groups[7] and 0xFF,
        )
    return isLocalIpv4(octets)
}

// The eight 16-bit groups of an IPv6 literal, or null
// when it is not one. A zone suffix (%eth0) is rejected
// by normalizeServerUrl before this runs; setting it
// aside here keeps the judgement address-only if a
// zoned host ever reaches it another way. An embedded
// IPv4 tail counts as the last two groups.
private fun parseIpv6Groups(host: String): List<Int>? {
    var body = host.substringBefore('%')
    var tail = emptyList<Int>()
    if ('.' in body) {
        val lastColon = body.lastIndexOf(':')
        if (lastColon < 0) return null
        val octets = parseIpv4Octets(body.substring(lastColon + 1)) ?: return null
        tail =
            listOf(
                (octets[0] shl 8) or octets[1],
                (octets[2] shl 8) or octets[3],
            )
        body = body.substring(0, lastColon)
        if (body.endsWith(":")) body += ":"
    }
    return joinIpv6Halves(body, tail)
}

private fun joinIpv6Halves(
    body: String,
    tail: List<Int>,
): List<Int>? {
    val halves = body.split("::")
    if (halves.size > 2) return null
    val left = parseIpv6Part(halves[0]) ?: return null
    if (halves.size == 1) {
        return (left + tail).takeIf { it.size == 8 }
    }
    val right = parseIpv6Part(halves[1]) ?: return null
    val explicit = left.size + right.size + tail.size
    if (explicit > 7) return null
    return left + List(8 - explicit) { 0 } + right + tail
}

private fun parseIpv6Part(part: String): List<Int>? {
    if (part.isEmpty()) return emptyList()
    return part.split(':').map { group ->
        if (group.length !in 1..4) return null
        if (!group.all { it in '0'..'9' || it in 'a'..'f' }) return null
        group.toInt(16)
    }
}

private fun parseIpv4Octets(host: String): List<Int>? {
    val parts = host.split('.')
    if (parts.size != 4) return null
    val octets =
        parts.map { part ->
            // No leading zeros: some resolvers read them
            // as octal, so 010.0.0.1 is not 10.0.0.1.
            if (part.isEmpty() || part.length > 3) return null
            if (part.length > 1 && part[0] == '0') return null
            if (!part.all { it.isDigit() }) return null
            part.toInt().takeIf { it <= 255 } ?: return null
        }
    return octets
}

// Punycode (RFC 3492) parameters for A-label judging.
private const val PUNYCODE_BASE = 36
private const val PUNYCODE_TMIN = 1
private const val PUNYCODE_TMAX = 26
private const val PUNYCODE_SKEW = 38
private const val PUNYCODE_DAMP = 700
private const val PUNYCODE_INITIAL_BIAS = 72
private const val PUNYCODE_INITIAL_N = 128
private const val MAX_CODE_POINT = 0x10FFFF

// An xn-- label is valid only as the canonical punycode
// encoding of a name that actually carries a non-ASCII
// character: xn--a decodes to a lone control character
// and xn--abc- to plain ASCII, and neither can ever
// resolve. Judged by decoding and re-encoding by hand
// rather than round-tripping java.net.IDN, whose
// transitional mapping would also refuse xn--fa-hia
// (faß) — the punycode form is the only way to name a
// transitional-deviation host, so it must stay valid.
private fun isValidPunycodeLabel(label: String): Boolean {
    val decoded = decodePunycode(label.drop(4)) ?: return false
    if (decoded.none { it >= PUNYCODE_INITIAL_N }) return false
    // C1 controls and the no-break space are not name
    // characters in any IDNA profile, and neither are
    // the Hangul fillers U+115F..U+1160 (IDNA2008-
    // disallowed placeholders for a missing jamo); the
    // unicode spelling is refused before conversion, so
    // only judging the decoded name catches this one.
    if (decoded.any { it in 0x80..0xA0 || it in 0x115F..0x1160 }) return false
    // Nor is a name a registrar would refuse in unicode:
    // a hyphen at either edge, or a combining mark with
    // no base character before it. The encoding is
    // canonical, so only judging the decoded name
    // catches the punycode spelling.
    if (decoded.first() == '-'.code || decoded.last() == '-'.code) return false
    if (decoded.size >= 4 && decoded[2] == '-'.code && decoded[3] == '-'.code) return false
    if (isCombiningMark(decoded.first())) return false
    if (decoded.any { isDisallowedNameCodePoint(it) }) return false
    if (!hasValidContextJ(decoded)) return false
    if (hasNonCanonicalForm(decoded)) return false
    return encodePunycode(decoded) == label.drop(4)
}

// A decoded name that is not itself the canonical
// spelling: a compatibility character (fullwidth
// letters, a circled letter, a superscript, a
// ligature, an Arabic presentation form, halfwidth
// katakana), or a name outside NFC — decomposed
// accents or Hangul jamo, or a canonical singleton
// such as the Kelvin, Ohm, or Angstrom sign. The
// typed compatibility spelling is refused before
// conversion because nameprep maps it onto a
// different name, and no registrar takes the
// unmapped name either; a non-NFC name likewise
// encodes a second punycode label beside the NFC
// label that is actually registered, so it can
// never resolve. Judge the decoded name both ways:
// against its canonical form (NFC), and its
// compatibility form (NFKC) against that, with the
// ideographic full stop named beside them as in the
// typed judgement, since neither form shows it as
// the label dot it maps to.
private fun hasNonCanonicalForm(codePoints: List<Int>): Boolean {
    if (0x3002 in codePoints) return true
    val name = StringBuilder()
    codePoints.forEach { name.appendCodePoint(it) }
    val canonical = Normalizer.normalize(name, Normalizer.Form.NFC)
    return canonical != name.toString() ||
        Normalizer.normalize(name, Normalizer.Form.NFKC) != canonical
}

// A code point no IDNA profile takes in a name: a
// format control (bidi overrides and isolates, the
// directional marks, tag characters, and the
// IDNA2003-ignored soft hyphen, zero-width space,
// word joiner, and BOM among them), a private-use or
// unassigned code point (noncharacters included), or
// a lone surrogate. The typed spellings already
// refuse — the platform conversion throws on most and
// drops the ignored ones, which the typed judgement
// names — but their punycode spellings decode
// canonically, so only judging the decoded name
// catches those. The combining grapheme joiner
// U+034F and the Khmer inherent vowels
// U+17B4..U+17B5 are named beside the categories:
// marks by category, but ignored by IDNA2003 and
// disallowed by IDNA2008 all the same, and the
// platform conversion punycodes the Khmer pair
// outright. The CONTEXTJ joiners are exempt here and
// judged on their context instead; variation
// selectors are left alone, as their punycode
// spellings were left working when the typed
// spellings were refused for collapsing onto the
// plain name. An uppercase or titlecase letter is
// judged here too: a registered name is case-folded
// and the typed uppercase spelling converts to the
// lowercase A-label (mÜnchen to xn--mnchen-3ya), so
// a label decoding to mÜnchen is a second label
// beside the registered one. The basic letters in
// the label are already lowercased with the host,
// so only decoded non-ASCII letters can carry case;
// a letter whose lowercase differs from itself —
// titlecase digraphs and İ included — is that
// second label.
private fun isDisallowedNameCodePoint(codePoint: Int): Boolean {
    if (codePoint == 0x200C || codePoint == 0x200D) return false
    if (Character.toLowerCase(codePoint) != codePoint) return true
    if (codePoint == 0x034F || codePoint in 0x17B4..0x17B5) return true
    return when (Character.getType(codePoint).toByte()) {
        Character.FORMAT,
        Character.PRIVATE_USE,
        Character.UNASSIGNED,
        Character.SURROGATE,
        -> true
        else -> false
    }
}

private fun punycodeDigitValue(char: Char): Int? =
    when (char) {
        in 'a'..'z' -> char - 'a'
        in '0'..'9' -> char - '0' + 26
        else -> null
    }

private fun punycodeDigitChar(value: Int): Char = if (value < 26) 'a' + value else '0' + (value - 26)

private fun punycodeThreshold(
    k: Int,
    bias: Int,
): Int =
    when {
        k <= bias -> PUNYCODE_TMIN
        k >= bias + PUNYCODE_TMAX -> PUNYCODE_TMAX
        else -> k - bias
    }

private fun punycodeAdapt(
    deltaIn: Int,
    numPoints: Int,
    firstTime: Boolean,
): Int {
    var delta = if (firstTime) deltaIn / PUNYCODE_DAMP else deltaIn / 2
    delta += delta / numPoints
    var k = 0
    while (delta > (PUNYCODE_BASE - PUNYCODE_TMIN) * PUNYCODE_TMAX / 2) {
        delta /= PUNYCODE_BASE - PUNYCODE_TMIN
        k += PUNYCODE_BASE
    }
    return k + (PUNYCODE_BASE - PUNYCODE_TMIN + 1) * delta / (delta + PUNYCODE_SKEW)
}

// The code points a punycode body (the label after
// xn--) encodes, or null when it does not decode:
// a truncated or non-digit tail, an overflowing
// delta, or a code point past the unicode range or
// inside the surrogate halves.
private fun decodePunycode(body: String): List<Int>? {
    if (body.isEmpty()) return null
    val delimiter = body.lastIndexOf('-')
    val output = mutableListOf<Int>()
    if (delimiter > 0) {
        body.substring(0, delimiter).forEach { output.add(it.code) }
    }
    var index = if (delimiter >= 0) delimiter + 1 else 0
    var n = PUNYCODE_INITIAL_N
    var i = 0
    var bias = PUNYCODE_INITIAL_BIAS
    while (index < body.length) {
        val oldI = i
        val read = readPunycodeDelta(body, index, i, bias) ?: return null
        i = read.first
        index = read.second
        bias = punycodeAdapt(i - oldI, output.size + 1, oldI == 0)
        n += i / (output.size + 1)
        if (n > MAX_CODE_POINT || n in 0xD800..0xDFFF) return null
        i %= output.size + 1
        output.add(i, n)
        i++
    }
    return output
}

// The canonical punycode body for a decoded name; an
// A-label is valid only when this reproduces the body
// as typed, so a non-canonical spelling (a leading
// delimiter, an ASCII character smuggled through the
// encoded tail) is refused with the undecodable ones.
private fun encodePunycode(codePoints: List<Int>): String {
    val output = StringBuilder()
    codePoints.filter { it < PUNYCODE_INITIAL_N }.forEach { output.append(it.toChar()) }
    val basicCount = output.length
    if (basicCount > 0 && basicCount < codePoints.size) output.append('-')
    var handled = basicCount
    var n = PUNYCODE_INITIAL_N
    var delta = 0
    var bias = PUNYCODE_INITIAL_BIAS
    while (handled < codePoints.size) {
        val next = codePoints.filter { it >= n }.min()
        delta += (next - n) * (handled + 1)
        n = next
        for (codePoint in codePoints) {
            if (codePoint < n) delta++
            if (codePoint == n) {
                appendPunycodeDelta(output, delta, bias)
                bias = punycodeAdapt(delta, handled + 1, handled == basicCount)
                delta = 0
                handled++
            }
        }
        delta++
        n++
    }
    return output.toString()
}

// One generalized variable-length integer from the
// encoded tail: the accumulated index and the position
// after it, or null on a truncated tail, a non-digit,
// or an overflowing delta.
private fun readPunycodeDelta(
    body: String,
    startIndex: Int,
    startI: Int,
    bias: Int,
): Pair<Int, Int>? {
    var index = startIndex
    var i = startI
    var weight = 1
    var k = PUNYCODE_BASE
    while (true) {
        if (index >= body.length) return null
        val digit = punycodeDigitValue(body[index++]) ?: return null
        if (digit > (Int.MAX_VALUE - i) / weight) return null
        i += digit * weight
        val threshold = punycodeThreshold(k, bias)
        if (digit < threshold) return i to index
        if (weight > Int.MAX_VALUE / (PUNYCODE_BASE - threshold)) return null
        weight *= PUNYCODE_BASE - threshold
        k += PUNYCODE_BASE
    }
}

// The generalized variable-length integer form of one
// delta, appended to the encoded body being built.
private fun appendPunycodeDelta(
    output: StringBuilder,
    delta: Int,
    bias: Int,
) {
    var q = delta
    var k = PUNYCODE_BASE
    while (true) {
        val threshold = punycodeThreshold(k, bias)
        if (q < threshold) break
        output.append(punycodeDigitChar(threshold + (q - threshold) % (PUNYCODE_BASE - threshold)))
        q = (q - threshold) / (PUNYCODE_BASE - threshold)
        k += PUNYCODE_BASE
    }
    output.append(punycodeDigitChar(q))
}
