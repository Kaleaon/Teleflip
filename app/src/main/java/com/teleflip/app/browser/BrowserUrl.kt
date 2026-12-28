package com.teleflip.app.browser

import java.net.IDN
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.text.Normalizer

/**
 * Normalises raw address-bar text into a URL the WebView can load.
 *
 * - `example.com` -> `https://example.com`
 * - `https://example.com` / `http://example.com` -> unchanged
 * - `//example.com` -> `https://example.com`; extra or backslashed
 *   leading slashes are the same marker, and a scheme-relative
 *   loopback host (`//localhost:8000`) earns http as typed bare
 * - a scheme typed without its proper slashes (`https:example.com`,
 *   `https:/example.com`, `https:///example.com`, backslash forms)
 *   is repaired to `https://example.com` — on a keypad the slashes
 *   are the easy part to fumble, and the scheme already says intent.
 *   The other special schemes with an authority (`ftp`, `ws`,
 *   `wss`) repair the same way, as the loader repairs them;
 *   `file` does not — its grammar differs (an empty host, no
 *   port) and the browser policy blocks it outright. The
 *   authority after the scheme need not start with a letter:
 *   empty credentials (`https:@example.com`), a percent-encoded
 *   host, an underscore name or a symbol label repair exactly
 *   as after the proper slashes, rather than wrapping in https
 *   and loading the scheme token as a host
 * - `localhost:8000`, `[::1]:8000`, `myserver:8080` -> a URL, not a
 *   search: a host with a port is an address even without a dot in
 *   it (underscores included — router and NAS names carry them —
 *   and letters in any script, `münchen:8080` included), and
 *   loopback spellings get http (a local dev server rarely
 *   speaks https); port 0 is a port, and a port's leading
 *   zeros are spelling however many were typed — the value
 *   is judged, never the digit count
 * - bare search text (spaces, or no dot) -> a search URL
 * - scheme and host are lowercased (they are case-insensitive, and
 *   history/bookmark identity compares the normalised form, so
 *   `HTTPS://EXAMPLE.COM` must not duplicate `https://example.com`);
 *   userinfo, path, query and fragment keep their case
 * - tabs/newlines from a pasted, line-wrapped address are joined
 *   back up — the loader removes every one before parsing, even
 *   beside a real space in the path, query, fragment or
 *   credentials, where that space is content (`%20`) and the
 *   tab is nothing, never a second space; between search words
 *   they act as the space they are
 * - leading/trailing C0 controls are stripped with the spaces,
 *   as the loader strips them before parsing, so a pasted
 *   address carrying them is that address (and controls alone
 *   are blank); inside the address a control is content or a
 *   refusal, never stripped, and DEL is not stripped either.
 *   A Unicode space (no-break, em, ideographic) at either end
 *   is not stripped either — the loader refuses it leading,
 *   so that spelling searches, and trailing it is content
 *   (percent-encoded in the path, a refused host character
 *   on the host), never the clean address
 * - a trailing root dot on the host (`example.com.`) and the
 *   scheme's own default port (`:443` on https/wss, `:80` on
 *   http/ws, `:21` on ftp) are dropped, an empty port colon
 *   and leading-zero ports are canonicalised — same page, one
 *   stored form, so history and
 *   bookmarks do not duplicate it; the other scheme's port is a
 *   different origin and stays
 * - a backslash where the path slash belongs is a path separator
 *   (http/https), not part of the host, and `.`/`..` path segments
 *   (percent-encoded dots included) resolve the way the loader
 *   resolves them; empty segments and query/fragment content stay
 * - percent-encoding has one stored form: an encoded unreserved
 *   character (`%7e`) is the character itself (`~`) and hex digits
 *   are uppercase (`%2f` -> `%2F`, still encoded — a reserved
 *   character is data, not syntax); a stray `%` stays as typed.
 *   Non-ASCII typed in the path, query, fragment or userinfo is
 *   stored as the UTF-8 percent-encoding the loader sends
 *   (`café` is `caf%C3%A9`), so the typed and encoded spellings
 *   of one page do not duplicate in history or bookmarks
 * - a numeric IPv4 host in the loader's other spellings (octal
 *   `0177.0.0.1`, hex `0x7f.0.0.1`, short `127.1`) is stored as
 *   the dotted quad it resolves to, and a loopback spelling
 *   typed bare earns http like `127.0.0.1` does
 * - an IPv6 literal is stored in its one compressed form
 *   (`[0:0:0:0:0:0:0:1]` is `[::1]`, an IPv4-mapped tail is hex
 *   groups), and a loopback spelling typed bare earns http
 * - a `*.localhost` name (loopback by definition), a `0.0.0.0/8`
 *   this-host address and `[::]` typed bare or scheme-relative
 *   earn http like `localhost` does — https to this device just
 *   fails, and an explicit https scheme still stays https
 * - a unicode host is stored as the punycode A-label the loader
 *   resolves it under (`münchen.de` is `xn--mnchen-3ya.de`), and
 *   the ideographic/fullwidth label separators (`。`, `．`, `｡`)
 *   are dots; a compatibility character the loader maps before
 *   resolving (fullwidth, circled, ligature and kin) is stored
 *   as the mapped name it resolves (`ｅｘａｍｐｌｅ.com` is
 *   `example.com`, a mapped localhost or loopback earning http
 *   as its ASCII spelling does), while a host carrying a
 *   transitional-deviation character (ß, ς, ZWJ, ZWNJ), a
 *   character the platform conversion drops, a compatibility
 *   spelling of an A-label itself, or one it refuses outright
 *   is left as typed for the loader's modern handling, rather
 *   than stored as a different name than the one typed
 * - a percent-encoded host (`%65xample.com`, `%6d%C3%BCnchen.de`)
 *   is the decoded name the loader resolves, stored as that name
 *   (its A-label included, an encoded loopback earning http);
 *   an encoded forbidden character, a stray `%`, or bytes that
 *   are not UTF-8 are an authority the loader cannot parse and
 *   search, while an encoded character outside the forbidden
 *   set — punctuation it keeps typed (`example.com%22` is
 *   `example.com"`), a symbol or emoji label — is part of the
 *   name it resolves and is stored as that typed name (its
 *   A-label included), never as the encoding
 * - credentials typed bare or scheme-relative (`user@localhost`,
 *   `user:pass@myserver:8080`) are judged by the host after the
 *   last `@` in the authority, exactly as that host typed alone
 *   is — a loopback host earns http, a named host with a port
 *   loads, a dotless named host without one stays a search; an
 *   `@` in the path is content, not credentials
 * - credentials have one stored form: empty credentials
 *   (`https://@example.com`, `https://:@example.com`) are no
 *   credentials and the `@` goes, an empty password drops its
 *   colon (`user:@` is `user@`), and a stray `@`, a second
 *   colon, or any other character in the userinfo
 *   percent-encode set (`"`, `<`, `>`, `` ` ``, `^`, `{`, `|`,
 *   `}`, `;`, `=`, `[`, `]`, controls) inside the credentials
 *   is content the loader percent-encodes (`a@b@host` is
 *   `a%40b@host`, `user:pa:ss@host` is `user:pa%3Ass@host`,
 *   `a"b@host` is `a%22b@host`); an empty user with a password
 *   (`:pass@host`) is real and stays, and sub-delimiters
 *   (`!$&'()*+,`) stay typed as the loader leaves them
 * - path, query and fragment each have their own percent-encode
 *   set, and a typed character in it is content the loader
 *   encodes (`example.com/a"b` is `example.com/a%22b`): the
 *   path set adds backtick, caret and braces, the query set on
 *   http/https adds the apostrophe instead, the fragment set
 *   keeps the backtick; controls and DEL encode in all three,
 *   and characters outside a component's set (pipe everywhere,
 *   brackets/semicolon/equals/apostrophe in a path) stay typed
 * - a `://` in the path or query (`example.com/?next=https://…`)
 *   is content, not a scheme: only a valid scheme in scheme
 *   position counts as one, so a bare host carrying a URL of
 *   its own still gains its scheme (and an encoded loopback
 *   host still earns http) instead of loading scheme-less
 * - a space after the authority (`example.com/a b`,
 *   `example.com/?q=hello world`) is content the loader
 *   percent-encodes (`%20`), not a search phrase, and so is
 *   one in the credentials under an explicit scheme
 *   (`https://user name@example.com/`); a space in or before
 *   the host itself is a search, however address-like the
 *   rest looks
 * - an authority the loader cannot parse — no host in it
 *   (`https://?q=1`, `https://user@:8080/`, `/example.com`),
 *   a port that is not a port (`example.com:99999`,
 *   `example.com:abc`), a forbidden host character typed or
 *   percent-encoded (`example<.com`, `example.com%3a8080`),
 *   a host character its name conversion refuses outright
 *   (a space separator, a private-use character, a C1 or
 *   bidi control — typed or percent-encoded alike), a
 *   a label that breaks the bidi rule (left-to-right and
 *   right-to-left letters mixed in one label, a
 *   right-to-left label starting or ending with a neutral
 *   or a digit, European and Arabic-Indic digits mixed —
 *   typed, compatibility-mapped or percent-encoded alike),
 *   a label carrying a zero-width joiner or non-joiner
 *   outside its joining context (a joiner not after a
 *   virama, a non-joiner not between letters that join),
 *   a host ending in a number that is not a valid numeric
 *   IPv4 address (`example.123`, `999.1.1.1` — the loader
 *   judges such a host as an address, never as a name; a
 *   compatibility spelling of the number, `example.１２３`,
 *   is judged as the number it maps to, as is a character
 *   that maps onto a forbidden one or onto label dots the
 *   typed host did not carry), or
 *   a bracketed host that is not a valid IPv6 literal
 *   (`[example.com]`) — is a search, dotted host and
 *   explicit scheme notwithstanding, exactly as the dotless
 *   spelling already was; a colon in the path or query is
 *   content, an empty port colon is no port, and a
 *   hyphen-edge or empty label is a host the loader parses
 * - an empty query or fragment is no query or fragment: a bare
 *   trailing `?`, `#` or `?#` drops (`example.com/page?#` is
 *   `example.com/page`), each marker on its own, so the same
 *   page does not duplicate in history or bookmarks; a second
 *   marker is content (`??`, `##`, `#?`) and stays
 * - a character the loader drops from a name outright
 *   (soft hyphen, zero-width space, word joiner, BOM,
 *   combining grapheme joiner, a variation selector) is
 *   not part of the stored name (`example­.com` is
 *   `example.com`, a dropped-spelling localhost earns
 *   http) and cannot hide a numeric ending it refuses
 *   (`example.123­` searches); a host of nothing but
 *   dropped characters is no host. The Mongolian hyphen
 *   is kept by the loader and stays part of the name
 * - a token in scheme position that is not a scheme
 *   (`htt­ps://example.com` with a dropped character
 *   hiding in it, `1https://`, `https_://`) is an address
 *   the loader refuses outright and searches, rather than
 *   wrapping in https and loading the token as a host with
 *   the real host as its path; a dotted host with an empty
 *   port (`127.0.0.1:/page`) and a separator in the path
 *   or query are not scheme position and load as before
 * - `about:blank` is the blank page, in that one stored
 *   form: it is the one opaque address the browser policy
 *   loads in the WebView, so typed in the address bar it
 *   loads blank instead of searching for the text (case,
 *   surrounding trim, and a pasted tab/newline the loader
 *   removes are the same page), and a finished blank page
 *   normalises to itself, never to a search history could
 *   record. Any other `about:` spelling is not that page
 *   and searches
 * - blank input -> null (caller shows an error, loads nothing)
 */
object BrowserUrl {
    private val hostPort = Regex("""^([\p{L}\p{M}\p{N}_-]+):([0-9]+)([/?#\\].*)?$""")
    private val ipv6Literal = Regex("""^\[([0-9A-Fa-f:.]+)](?::([0-9]+))?([/?#\\].*)?$""")
    private val localhost =
        Regex("""^localhost\.?(?::([0-9]+))?([/?#\\].*)?$""", RegexOption.IGNORE_CASE)
    private val schemeSlashes =
        Regex("""^(https?|ftp|wss?):[/\\]*(.*)$""", RegexOption.IGNORE_CASE)

    // The blank page, judged before the search judgement
    // can claim it: tabs/newlines are wrapping the loader
    // removes before parsing, so they may sit between any
    // of its letters without making it a different text,
    // and case is not part of the address.
    private val blankPage =
        Regex(
            """a[\t\r\n]*b[\t\r\n]*o[\t\r\n]*u[\t\r\n]*t[\t\r\n]*:[\t\r\n]*""" +
                """b[\t\r\n]*l[\t\r\n]*a[\t\r\n]*n[\t\r\n]*k""",
            RegexOption.IGNORE_CASE,
        )

    fun normalize(
        raw: String,
        engine: BrowserSearchEngine = BrowserSearchEngine.DEFAULT,
    ): String? {
        val trimmed = raw.trim { it <= ' ' }
        if (trimmed.isEmpty()) return null
        if (blankPage.matches(trimmed)) return "about:blank"
        val joined = joinPastedWrapping(trimmed)
        if (joined.contains(' ') && !hasContentSpacesOnly(joined)) {
            return search(joined, engine)
        }
        val text = decodeBareHost(joined)
        val schemeToken = schemeSeparatorToken.find(text)?.groupValues?.get(1)
        if (schemeToken != null && !schemePrefix.matches(schemeToken)) {
            return search(text, engine)
        }
        if (hasUnloadableAuthority(text)) return search(text, engine)
        repairSchemeSlashes(text)?.let { return canonicalSchemeAndHost(it) }
        if (hasSchemePrefix(text)) return canonicalSchemeAndHost(text)
        schemeRelative(text, engine)?.let { return it }
        bareHostScheme(text)?.let { return canonicalSchemeAndHost("$it://$text") }
        if (text.none { it in LABEL_SEPARATORS }) return search(text, engine)
        val scheme = if (isThisDeviceHost(text)) "http" else "https"
        return canonicalSchemeAndHost("$scheme://$text")
    }

    /**
     * `https:example.com` with the slashes missing, single, tripled
     * or backslashed, rebuilt with the proper pair. Only the
     * special schemes with an authority (http/https, and ftp/ws/wss
     * as the loader repairs them) and only when something
     * follows: a bare `https:` has nothing to load and stays a
     * search. What follows need not start with a letter — empty
     * credentials, a percent-encoded host, an underscore name
     * and a symbol label are authorities as after the proper
     * slashes — because an authority with no host in it
     * (`https:?q=1`, `https:@/`) has already searched above.
     */
    private fun repairSchemeSlashes(text: String): String? {
        val match = schemeSlashes.matchEntire(text) ?: return null
        val rest = match.groupValues[2]
        if (rest.isEmpty()) return null
        return "${match.groupValues[1]}://$rest"
    }

    /**
     * A scheme-relative address (`//example.com`), or null when the
     * text is not one. Extra or backslashed leading slashes are the
     * same marker, not an empty host. It carries no scheme of its
     * own, so a loopback host earns http exactly as typed bare and
     * a public host gains https; a dotless word stays a search.
     */
    private fun schemeRelative(
        text: String,
        engine: BrowserSearchEngine,
    ): String? {
        if (text.length <= 2 || text[0] !in "/\\" || text[1] !in "/\\") return null
        val inner = text.dropWhile { it == '/' || it == '\\' }
        val bare = bareHostScheme(inner)
        if (inner.none { it in LABEL_SEPARATORS } && bare == null) return search(text, engine)
        val scheme = bare ?: if (isThisDeviceHost(inner)) "http" else "https"
        return canonicalSchemeAndHost("$scheme://$inner")
    }

    /**
     * A pasted address can arrive line-wrapped: tabs/newlines inside
     * it are wrapping, not content, so they join back up — the
     * loader removes every one before parsing, even when the
     * address also carries a real space as content in its path,
     * query, fragment or credentials. Between search words the
     * same characters are just whitespace, so when joining would
     * merge a search into one word they become spaces.
     */
    private fun joinPastedWrapping(text: String): String {
        if (text.none { it == '\t' || it == '\n' || it == '\r' }) return text
        val joined = text.filterNot { it == '\t' || it == '\n' || it == '\r' }
        val addressLike =
            joined.contains("://") ||
                joined.startsWith("//") ||
                joined.any { it in LABEL_SEPARATORS } ||
                bareHostScheme(joined) != null
        return if (addressLike && (' ' !in joined || hasContentSpacesOnly(joined))) {
            joined
        } else {
            text.replace(Regex("[\\t\\r\\n]+"), " ")
        }
    }

    /** Lowercase the scheme and host of a `scheme://` URL, nothing else. */
    private fun canonicalSchemeAndHost(url: String): String {
        val schemeEnd = url.indexOf("://")
        if (schemeEnd < 0) return url
        val scheme = url.substring(0, schemeEnd).lowercase()
        val rest = url.substring(schemeEnd + 3)
        val authorityEnd =
            rest.indexOfFirst { it == '/' || it == '\\' || it == '?' || it == '#' }
                .let { if (it < 0) rest.length else it }
        val authority = rest.substring(0, authorityEnd)
        val suffix = rest.substring(authorityEnd)
        val userinfoEnd = authority.lastIndexOf('@')
        val userinfo =
            if (userinfoEnd >= 0) {
                canonicalUserinfo(authority.substring(0, userinfoEnd))
            } else {
                ""
            }
        // Slice the host from the typed authority, not by the
        // canonical userinfo's length: encoding can change it.
        val hostPort = authority.substring(userinfoEnd + 1)
        val hostEnd =
            if (hostPort.startsWith("[")) {
                hostPort.indexOf(']').let { if (it < 0) hostPort.length else it + 1 }
            } else {
                hostPort.indexOf(':').let { if (it < 0) hostPort.length else it }
            }
        val typedHost = hostPort.substring(0, hostEnd).lowercase().withoutTrailingSeparator()
        val host = canonicalHost(typedHost)
        val port = canonicalPort(scheme, hostPort.substring(hostEnd))
        return "$scheme://$userinfo$host$port${canonicalPath(suffix)}"
    }

    /**
     * The port part of an authority (`""` or `:digits`), canonical:
     * an empty colon vanishes, leading zeros go, and the scheme's
     * own default port is dropped. Anything not plain digits is
     * left as typed — judging it is the loader's job, not identity's.
     */
    private fun canonicalPort(
        scheme: String,
        portPart: String,
    ): String {
        if (portPart.isEmpty()) return ""
        val digits = portPart.drop(1)
        if (digits.isEmpty()) return ""
        val value = digits.toIntOrNull() ?: return portPart
        val isDefault =
            when (scheme) {
                "https", "wss" -> value == 443
                "http", "ws" -> value == 80
                "ftp" -> value == 21
                else -> false
            }
        return if (isDefault) "" else ":$value"
    }

    private fun search(
        text: String,
        engine: BrowserSearchEngine,
    ): String = engine.searchBase + URLEncoder.encode(text, Charsets.UTF_8.name())

    /**
     * The scheme for a dotless address typed bare, or null when the
     * text is not one: localhost, an IPv6 literal, or a named host
     * with a valid port. A colon alone does not make an address —
     * `hello:world` and an out-of-range port stay searches, as does
     * a numeric host (`12:30` is a time, not a server).
     */
    private fun bareHostScheme(text: String): String? {
        val judged = withoutUserinfo(text)
        localhost.matchEntire(judged)?.let { match ->
            return if (isValidPort(match.groupValues[1])) "http" else null
        }
        // A compatibility spelling of localhost (fullwidth,
        // circled) is localhost the loader resolves, so it
        // earns http and loads dotless as the ASCII spelling
        // does; the port colon and digits stay ASCII, a
        // mapped colon being a forbidden host character.
        localhost.matchEntire(compatibilityMapped(judged))?.let { match ->
            return if (isValidPort(match.groupValues[1])) "http" else null
        }
        ipv6Literal.matchEntire(judged)?.let { match ->
            val inside = match.groupValues[1]
            val port = match.groupValues[2]
            if (':' !in inside || !isValidPort(port)) return null
            return if (isLoopbackIpv6(inside)) "http" else "https"
        }
        val match = hostPort.matchEntire(judged) ?: return null
        val host = match.groupValues[1]
        if (host.none { it.isLetter() } || !isValidPort(match.groupValues[2])) return null
        return if (host.equals("localhost", ignoreCase = true)) "http" else "https"
    }

    private fun isLoopbackIpv6(inside: String): Boolean {
        val groups = parseIpv6Groups(inside.lowercase()) ?: return false
        val mappedThisDevice =
            groups.take(5).all { it == 0 } && groups[5] == 0xFFFF &&
                groups[6] shr 8 in listOf(0, 127)
        return groups.all { it == 0 } ||
            groups.dropLast(1).all { it == 0 } && groups.last() == 1 || mappedThisDevice
    }

    /**
     * A host that can only mean this device: a `*.localhost` name,
     * a loopback spelling, or a `0.0.0.0/8` this-host address.
     */
    private fun isThisDeviceHost(text: String): Boolean {
        val host =
            compatibilityMapped(
                withoutUserinfo(text).substringBefore(':').substringBefore('/')
                    .substringBefore('\\').substringBefore('?').substringBefore('#'),
            ).filterNot { it in DROPPED_HOST_CHARS }.removeSuffix(".")
        if (host == "localhost" || host.endsWith(".localhost")) return true
        val quad = canonicalIpv4Host(host) ?: return false
        return quad.startsWith("127.") || quad.startsWith("0.")
    }
}

/**
 * A port the loader parses: empty (no port), or a value in
 * 0..65535 — port 0 included, and leading zeros are spelling
 * however many were typed, so the value is judged, never the
 * digit count.
 */
private fun isValidPort(port: String): Boolean = port.isEmpty() || port.trimStart('0').let { it.isEmpty() || it.toIntOrNull() in 1..65535 }

private val schemePrefix = Regex("""^[a-zA-Z][a-zA-Z0-9+.-]*$""")

/**
 * The token before a scheme separator (`://`, its
 * backslash forms, or the single-slash spelling) in
 * scheme position, scheme-relative marker aside. Only
 * scheme position matches: a separator after a path,
 * query or fragment marker is content, a dotted token
 * before it is a host with an empty port
 * (`127.0.0.1:/page`), and a token carrying credentials
 * or a bracketed literal is an authority the usual
 * judgement handles. A matched token that is not a
 * scheme — a dropped character hiding in it
 * (`htt­ps://`), a leading digit, an underscore, a
 * non-ASCII letter — is an address the loader refuses
 * outright; wrapping it in https would load the token
 * as a host and the real host as its path.
 */
private val schemeSeparatorToken =
    Regex("""^(?:[/\\]{2,})?([^/?#\\@:\[\].。．｡]+):[/\\]""")

/**
 * A real scheme in scheme position: a valid scheme token before
 * the first `://`. A `://` later in the text — in a path or a
 * query carrying a URL of its own — is content, and what
 * precedes it (`example.com/?next=https`) is not a scheme.
 */
private fun hasSchemePrefix(text: String): Boolean {
    val separator = text.indexOf("://")
    return separator > 0 && schemePrefix.matches(text.substring(0, separator))
}

/**
 * Whether every space in the text is address content: in
 * the path, query or fragment after the authority, or in
 * the credentials when a scheme (or scheme-relative
 * marker) makes the intent plain. A space in the host or
 * port, before the authority, or in bare credentials —
 * which read as words — is a search phrase. Whether the
 * address then loads or searches is the usual judgement's
 * to make; this only keeps the space from deciding it.
 */
private fun hasContentSpacesOnly(text: String): Boolean {
    val prefix = addressPrefixLength(text)
    val rest = text.substring(prefix)
    val authorityEnd =
        rest.indexOfFirst { it == '/' || it == '\\' || it == '?' || it == '#' }
            .let { if (it < 0) rest.length else it }
    val authority = rest.substring(0, authorityEnd)
    val hostStart = if (prefix > 0) authority.lastIndexOf('@') + 1 else 0
    val host = authority.substring(hostStart)
    return host.isNotEmpty() && ' ' !in host &&
        (authorityEnd < rest.length || hostStart > 0)
}

/**
 * Whether the authority — after any scheme or
 * scheme-relative marker, credentials aside — is one the
 * loader cannot parse: no host in it (empty, or label
 * separators alone, which canonicalisation would strip to
 * nothing), a forbidden host character in it, or a port
 * part that is not an empty colon or a number in range.
 * Such text is a search, not a URL that only fails at
 * load; whether a parseable authority then loads or
 * searches is the usual judgement's to make.
 */
private fun hasUnloadableAuthority(text: String): Boolean {
    val rest = text.substring(addressPrefixLength(text))
    val authorityEnd =
        rest.indexOfFirst { it == '/' || it == '\\' || it == '?' || it == '#' }
            .let { if (it < 0) rest.length else it }
    val authority = rest.substring(0, authorityEnd)
    val hostPort = authority.substring(authority.lastIndexOf('@') + 1)
    val hostEnd =
        if (hostPort.startsWith("[")) {
            hostPort.indexOf(']').let { if (it < 0) hostPort.length else it + 1 }
        } else {
            hostPort.indexOf(':').let { if (it < 0) hostPort.length else it }
        }
    val host = hostPort.substring(0, hostEnd)
    if (host.isEmpty() || host.all { it in LABEL_SEPARATORS }) return true
    if (hasUnloadableHost(host)) return true
    return hasUnloadablePort(hostPort.substring(hostEnd))
}

/**
 * A host the loader cannot parse: a bracketed host that is
 * not a valid IPv6 literal (zone id included — the loader
 * takes no zone), or a name carrying a forbidden host
 * character, typed or percent-encoded. The delimiters
 * (`#`, `/`, `:`, `?`, `@`, `\`) never reach the host —
 * they split the authority first — so the typed set left
 * is `<`, `>`, `[`, `]`, `^`, `|`, controls and DEL; a
 * hyphen-edge or empty label is not in it, the loader
 * parses those. A character its name conversion refuses
 * outright is unloadable the same way. An encoded `@` in
 * the credentials or the path is content, not this: only
 * the host is judged.
 */
private fun hasUnloadableHost(host: String): Boolean {
    if (host.startsWith("[")) {
        val literal = host.drop(1).dropLast(1).lowercase()
        return !(host.endsWith("]") && parseIpv6Groups(literal) != null)
    }
    val stripped =
        (decodePercentEncodedHost(host) ?: host)
            .filterNot { it in DROPPED_HOST_CHARS }
    if (stripped.isEmpty() || stripped.all { it in LABEL_SEPARATORS }) {
        return true
    }
    if (host.any { it in "<>[]^|" }) return true
    if (host.codePoints().anyMatch { isUnloadableHostCodePoint(it) }) return true
    if (hasLeadingMarkLabel(host)) return true
    if (hasBidiInvalidLabel(host)) return true
    if (hasJoinerInvalidLabel(host)) return true
    if (hasNumericEndingButNotIpv4(host)) return true
    if (hasMappedForbiddenOrDot(host)) return true
    return hasUnloadablePercentEncoding(host)
}

/**
 * A code point no host name may carry, typed or decoded:
 * a control (C0, DEL, and the C1 range the ASCII checks
 * miss), a space/line/paragraph separator (no-break and
 * ideographic spaces included — a separator is not part
 * of a name, however space-like it looks), a private-use
 * character, a bidi control, an unassigned code point
 * (noncharacters included — no name is registered under
 * one), a lone surrogate, or one of the refused specials
 * below. A character the loader drops or deviation-maps
 * instead (soft hyphen, ZWJ, BOM —
 * [UNCONVERTIBLE_HOST_CHARS]) is not in it: that name
 * still resolves, left as typed.
 */
private fun isUnloadableHostCodePoint(codePoint: Int): Boolean {
    if (codePoint in BIDI_CONTROL_CODE_POINTS) return true
    if (codePoint in REFUSED_SPECIAL_CODE_POINTS) return true
    return when (Character.getType(codePoint)) {
        Character.CONTROL.toInt(),
        Character.SPACE_SEPARATOR.toInt(),
        Character.LINE_SEPARATOR.toInt(),
        Character.PARAGRAPH_SEPARATOR.toInt(),
        Character.PRIVATE_USE.toInt(),
        Character.UNASSIGNED.toInt(),
        Character.SURROGATE.toInt(),
        -> true
        else -> false
    }
}

/** Bidi marks, embeddings, overrides and isolates. */
private val BIDI_CONTROL_CODE_POINTS: Set<Int> =
    setOf(0x061C, 0x200E, 0x200F) + (0x202A..0x202E) + (0x2066..0x2069)

/**
 * Assigned code points no name may carry all the same:
 * the object and replacement characters, the interlinear
 * annotation anchors, the tag characters, and the
 * ideographic description characters — operators that
 * describe how a character is built, not characters a
 * name is registered under.
 */
private val REFUSED_SPECIAL_CODE_POINTS: Set<Int> =
    setOf(0xFFFC, 0xFFFD, 0xE0001) + (0xFFF9..0xFFFB) +
        (0xE0020..0xE007F) + (0x2FF0..0x2FFF)

/**
 * Whether some label starts with a combining mark: a mark
 * with nothing before it in its label is refused, however
 * the label is spelled (typed, after an ideographic
 * separator, or decoded from percent-encoding). A dropped
 * character before the mark does not count as something
 * before it — the loader drops it and still refuses. A
 * mark after a letter in its label is a name as usual.
 */
private fun hasLeadingMarkLabel(host: String): Boolean =
    host.split(*LABEL_SEPARATORS.toCharArray()).any { label ->
        val rest = label.dropWhile { it in DROPPED_HOST_CHARS }
        if (rest.isEmpty()) return@any false
        Character.getType(Character.codePointAt(rest, 0)) in MARK_TYPES
    }

private val MARK_TYPES: Set<Int> =
    setOf(
        Character.NON_SPACING_MARK.toInt(),
        Character.COMBINING_SPACING_MARK.toInt(),
        Character.ENCLOSING_MARK.toInt(),
    )

/**
 * Whether some label breaks the bidi rule the loader's
 * name conversion enforces. The rule only bites a label
 * carrying a right-to-left character (Hebrew, Arabic, an
 * Arabic-Indic digit): such a label must start with that
 * letter — a left-to-right letter, a digit or a neutral
 * first is refused, however the rest reads — carry only
 * right-to-left letters, one kind of digit (European and
 * Arabic-Indic digits do not mix), neutrals and marks
 * inside it, and end with a letter or digit, a trailing
 * mark after one aside. Judged as the loader judges it:
 * percent-decoded and compatibility-mapped, with the
 * characters it drops (and other boundary neutrals, the
 * joiners aside) not counting as something before or
 * after. A label with no right-to-left character — an
 * underscore ending and kin — is not judged by it at all.
 */
private fun hasBidiInvalidLabel(host: String): Boolean {
    val decoded = decodePercentEncodedHost(host) ?: host
    return compatibilityMapped(decoded).split('.').any { label ->
        val directions = mutableListOf<Int>()
        label.codePoints().forEach { codePoint ->
            val dropped =
                codePoint <= 0xFFFF && codePoint.toChar() in DROPPED_HOST_CHARS
            val direction = Character.getDirectionality(codePoint).toInt()
            val boundaryNeutral =
                direction == Character.DIRECTIONALITY_BOUNDARY_NEUTRAL.toInt() &&
                    codePoint != 0x200C && codePoint != 0x200D
            if (!dropped && !boundaryNeutral) directions.add(direction)
        }
        if (directions.none { it in BIDI_TRIGGER_DIRECTIONS }) {
            return@any false
        }
        if (directions.first() !in BIDI_RTL_DIRECTIONS) return@any true
        if (directions.any { it !in BIDI_RTL_ALLOWED_DIRECTIONS }) {
            return@any true
        }
        if (Character.DIRECTIONALITY_EUROPEAN_NUMBER.toInt() in directions &&
            Character.DIRECTIONALITY_ARABIC_NUMBER.toInt() in directions
        ) {
            return@any true
        }
        val ending =
            directions.dropLastWhile {
                it == Character.DIRECTIONALITY_NONSPACING_MARK.toInt()
            }
        ending.lastOrNull() !in BIDI_RTL_ENDING_DIRECTIONS
    }
}

/** Right-to-left letters, Arabic included. */
private val BIDI_RTL_DIRECTIONS: Set<Int> =
    setOf(
        Character.DIRECTIONALITY_RIGHT_TO_LEFT.toInt(),
        Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC.toInt(),
    )

/** Directions whose presence makes the bidi rule bite. */
private val BIDI_TRIGGER_DIRECTIONS: Set<Int> =
    BIDI_RTL_DIRECTIONS + Character.DIRECTIONALITY_ARABIC_NUMBER.toInt()

/** Directions a right-to-left label may carry inside it. */
private val BIDI_RTL_ALLOWED_DIRECTIONS: Set<Int> =
    BIDI_TRIGGER_DIRECTIONS +
        setOf(
            Character.DIRECTIONALITY_EUROPEAN_NUMBER.toInt(),
            Character.DIRECTIONALITY_EUROPEAN_NUMBER_SEPARATOR.toInt(),
            Character.DIRECTIONALITY_EUROPEAN_NUMBER_TERMINATOR.toInt(),
            Character.DIRECTIONALITY_COMMON_NUMBER_SEPARATOR.toInt(),
            Character.DIRECTIONALITY_OTHER_NEUTRALS.toInt(),
            Character.DIRECTIONALITY_NONSPACING_MARK.toInt(),
            Character.DIRECTIONALITY_BOUNDARY_NEUTRAL.toInt(),
        )

/** Directions a right-to-left label may end with. */
private val BIDI_RTL_ENDING_DIRECTIONS: Set<Int> =
    BIDI_TRIGGER_DIRECTIONS +
        Character.DIRECTIONALITY_EUROPEAN_NUMBER.toInt()

/**
 * Whether some label carries a zero-width joiner or
 * non-joiner outside the joining context the loader's
 * name conversion enforces. A joiner is only in context
 * directly after a virama; a non-joiner after a virama,
 * or between letters that join — a dual- or left-joining
 * letter before it and a right- or dual-joining letter
 * after it, marks and the tatweel not breaking the
 * context either side. Only the first joiner in a
 * label is judged, as the loader judges it — a second
 * one, in a run or later in the label, does not refuse
 * a name the first one let through. Judged as the
 * loader judges it: percent-decoded and
 * compatibility-mapped, with the characters it drops
 * removed first. An A-label spelling carries no joiner
 * to judge and stays the loader's to validate.
 */
private fun hasJoinerInvalidLabel(host: String): Boolean {
    val decoded = decodePercentEncodedHost(host) ?: host
    return compatibilityMapped(decoded).split('.').any { label ->
        val codePoints =
            label.codePoints().toArray().filter {
                !(it <= 0xFFFF && it.toChar() in DROPPED_HOST_CHARS)
            }
        val index =
            codePoints.indexOfFirst { it == 0x200C || it == 0x200D }
        if (index < 0) return@any false
        if (codePoints.getOrNull(index - 1) in VIRAMA_CODE_POINTS) {
            return@any false
        }
        if (codePoints[index] == 0x200D) return@any true
        val before =
            codePoints.subList(0, index).lastOrNull {
                it != 0x0640 && Character.getType(it) !in MARK_TYPES
            }
        val after =
            codePoints.subList(index + 1, codePoints.size).firstOrNull {
                it !in JOINER_RUN_CODE_POINTS &&
                    Character.getType(it) !in MARK_TYPES
            }
        before !in JOINING_BEFORE_CODE_POINTS ||
            after !in JOINING_AFTER_CODE_POINTS
    }
}

/** Joiners and the tatweel: one run, judged by its first. */
private val JOINER_RUN_CODE_POINTS: Set<Int> = setOf(0x0640, 0x200C, 0x200D)

/**
 * Every code point with canonical combining class 9 (the
 * viramas and their kin), the context a joiner needs.
 * The platform exposes no combining-class lookup this
 * pure file can call, so the set is named outright, as
 * in McpConfig's copy of the same judgement.
 */
private val VIRAMA_CODE_POINTS: Set<Int> =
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

/**
 * Dual- or left-joining letters (Arabic, Syriac,
 * Mandaic, Mongolian): what may stand before a
 * non-joiner. Named as ranges, verified against the
 * loader, as the platform exposes no joining-type
 * lookup this pure file can call.
 */
private val JOINING_BEFORE_CODE_POINTS: Set<Int> =
    setOf(0x0620, 0x0626, 0x0628, 0x066E, 0x066F, 0x06C1, 0x06C2) +
        (0x062A..0x062E) + (0x0633..0x063F) + (0x0641..0x064A) +
        (0x0678..0x0687) + (0x069A..0x06BF) + setOf(0x06CC, 0x06CE) +
        (0x06D0..0x06D1) + (0x06FA..0x06FC) + setOf(0x06FF) +
        (0x0712..0x0714) + (0x071A..0x071D) + (0x071F..0x0727) +
        setOf(0x0729, 0x072B, 0x072D, 0x072E) + (0x074E..0x074F) +
        (0x0750..0x0758) + (0x075C..0x0766) +
        (0x0850..0x0853) + setOf(0x0855, 0x08A0) + (0x08A2..0x08A9) +
        setOf(0x1807) + (0x1820..0x1877) + (0x1887..0x18A8) +
        setOf(0x18AA)

/**
 * Right- or dual-joining letters: what may stand after
 * a non-joiner. The right-joining Arabic letters (the
 * alef and kin) are in this set and not the one before.
 */
private val JOINING_AFTER_CODE_POINTS: Set<Int> =
    setOf(0x0620) + (0x0622..0x063F) + (0x0641..0x064A) +
        setOf(0x066E, 0x066F) + (0x0671..0x0699) +
        (0x069A..0x06BF) + (0x06C0..0x06CF) + (0x06D0..0x06D3) +
        setOf(0x06D5, 0x06EE, 0x06EF) + (0x06FA..0x06FC) +
        setOf(0x06FF, 0x0710) + (0x0712..0x072F) + (0x074D..0x074F) +
        (0x0750..0x0766) + (0x0850..0x0855) +
        setOf(0x08A0) + (0x08A2..0x08AC) +
        setOf(0x1807) + (0x1820..0x1877) + (0x1887..0x18A8) +
        setOf(0x18AA)

/**
 * Whether the host ends in a number without being a valid
 * numeric IPv4 address: the loader judges such a host as
 * an address, never as a name, and refuses it when the
 * address does not parse (`example.123`, `999.1.1.1`,
 * `a.1.2.3`, an octal-looking `example.08`), in every
 * spelling — ideographic separators and a percent-encoded
 * host included, one trailing root separator aside. A
 * last label that is not a number (`example.123a`,
 * `example.+123`) and a valid numeric address in any
 * spelling (`123.456`, `0X7F.1`) are hosts it resolves.
 * A second trailing separator (`example.123..`) is a name
 * to the loader, but the stored form drops one separator
 * and would land on the unloadable spelling, so it
 * searches with it.
 */
private fun hasNumericEndingButNotIpv4(host: String): Boolean {
    val decoded = decodePercentEncodedHost(host) ?: host
    // Judged as the loader judges it: after compatibility
    // mapping, so a fullwidth, circled or superscript number
    // ending is the number it maps to.
    val dotted =
        compatibilityMapped(decoded).filterNot { it in DROPPED_HOST_CHARS }
    var parts = dotted.split('.')
    if (parts.size > 1 && parts.last().isEmpty()) parts = parts.dropLast(1)
    val last = parts.lastOrNull() ?: return false
    if (last.isEmpty()) {
        return parts.size > 1 && isIpv4Number(parts[parts.lastIndex - 1])
    }
    if (!isIpv4Number(last)) return false
    return canonicalIpv4Host(parts.joinToString(".")) == null
}

/**
 * A label the loader reads as a number: plain ASCII digits
 * (an octal-looking `08` included — it then fails as an
 * address), or a `0x`/`0X` hex spelling, empty hex part
 * included (`0x` alone is zero).
 */
private fun isIpv4Number(label: String): Boolean {
    if (label.isEmpty()) return false
    if (label.all { it in '0'..'9' }) return true
    if (!label.startsWith("0x") && !label.startsWith("0X")) return false
    return label.drop(2).all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
}

/**
 * A host as the loader's compatibility mapping leaves it:
 * label separators are dots, compatibility characters are
 * the characters they map to (fullwidth and circled letters
 * and digits, ligatures, the Kelvin and Ohm signs), and
 * case is folded. Judging and identity both work on this
 * form, so a mapped spelling is the name it resolves to.
 */
private fun compatibilityMapped(host: String): String =
    Normalizer.normalize(
        host.map { if (it in LABEL_SEPARATORS) '.' else it }.joinToString(""),
        Normalizer.Form.NFKC,
    ).lowercase()

/**
 * Whether compatibility mapping leaves the loader a host
 * it cannot parse: a character that maps onto a forbidden
 * domain character (℀ is `a/c`, a fullwidth colon or slash
 * is the colon or slash itself, a ligature that maps onto
 * words carries spaces), or onto label dots the typed host
 * did not carry (an ellipsis is three dots, and the empty
 * labels between them are refused where a typed empty
 * label is parsed; the vertical form of the ideographic
 * full stop maps onto that separator itself). A typed
 * separator mapping to its dot is the separator it
 * already was.
 */
private fun hasMappedForbiddenOrDot(host: String): Boolean {
    val decoded = decodePercentEncodedHost(host) ?: host
    val mapped = compatibilityMapped(decoded)
    if (mapped.any { it in FORBIDDEN_DOMAIN_CHARS }) return true
    return mapped.count { it in LABEL_SEPARATORS } >
        decoded.count { it in LABEL_SEPARATORS }
}

/** Characters the loader drops from a name outright: the
 * soft hyphen, zero-width space, word joiner, BOM, combining
 * grapheme joiner, Mongolian free variation selectors and
 * variation selectors. The Mongolian hyphen is not one of
 * them — the loader keeps it as part of the name, however
 * the platform conversion treats it. */
private val DROPPED_HOST_CHARS: Set<Char> =
    setOf(
        '\u00AD', '\u200B', '\u2060', '\uFEFF', '\u034F',
    ) + ('\u180B'..'\u180D') + ('\uFE00'..'\uFE0F')

/**
 * Percent-encoding in a host that leaves the loader
 * nothing to parse: a stray `%`, bytes that are not
 * strict UTF-8, a decoded forbidden domain character
 * (`%3a` is a colon the host may not carry, `%25` a `%`
 * likewise), or a decoded character no name may carry
 * (a no-break space, a private-use character, a bidi
 * control). A decoded character outside those sets — an
 * emoji label, a quote, a tilde — is a name the loader
 * resolves, however the stored form spells it.
 */
private fun hasUnloadablePercentEncoding(host: String): Boolean {
    if ('%' !in host) return false
    val bytes = mutableListOf<Byte>()
    var i = 0
    while (i < host.length) {
        if (host[i] == '%') {
            if (i + 2 >= host.length) return true
            val value = host.substring(i + 1, i + 3).toIntOrNull(16) ?: return true
            bytes.add(value.toByte())
            i += 3
        } else {
            val codePoint = Character.codePointAt(host, i)
            String(Character.toChars(codePoint)).toByteArray(Charsets.UTF_8)
                .forEach { bytes.add(it) }
            i += Character.charCount(codePoint)
        }
    }
    val decoded =
        try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes.toByteArray())).toString()
        } catch (e: java.nio.charset.CharacterCodingException) {
            return true
        }
    return decoded.any { it in FORBIDDEN_DOMAIN_CHARS } ||
        decoded.codePoints().anyMatch { isUnloadableHostCodePoint(it) } ||
        hasLeadingMarkLabel(decoded)
}

/** Characters a domain may not carry, decoded or typed. */
private const val FORBIDDEN_DOMAIN_CHARS = " #%/:<>?@[\\]^|"

/** A port part (`""`, `:digits`) the loader cannot parse. */
private fun hasUnloadablePort(portPart: String): Boolean {
    if (portPart.isEmpty() || portPart == ":") return false
    if (!portPart.startsWith(":")) return true
    val digits = portPart.drop(1).trimStart('0')
    return digits.any { it !in '0'..'9' } || digits.length > 5 ||
        (digits.toIntOrNull() ?: 0) > 65535
}

private val schemeRepairPrefix =
    Regex("""^(https?|ftp|wss?):[/\\]*""", RegexOption.IGNORE_CASE)

/** Length of the scheme or scheme-relative marker, if any. */
private fun addressPrefixLength(text: String): Int {
    // The special-scheme marker first: its slashes may be
    // missing, single, tripled or backslashed, and the
    // authority starts after however many were typed.
    schemeRepairPrefix.find(text)?.let { return it.value.length }
    if (hasSchemePrefix(text)) return text.indexOf("://") + 3
    return leadingSlashCount(text)
}

/**
 * A percent-encoded host typed bare or scheme-relative,
 * decoded before the address is judged, so `%6cocalhost:8000`
 * earns http and `example%2ecom` is a host, not a search.
 * Only the host segment decodes — path, query and fragment
 * keep their encoding — and a segment that does not decode
 * to a plain host name is left exactly as typed. A full
 * `scheme://` address is canonicalSchemeAndHost's to judge.
 */
private fun decodeBareHost(text: String): String {
    if (hasSchemePrefix(text)) return text
    val slashes = leadingSlashCount(text)
    val rest = text.substring(slashes)
    val segmentEnd =
        rest.indexOfAny(charArrayOf('/', '\\', '?', '#'))
            .let { if (it < 0) rest.length else it }
    val segment = rest.substring(0, segmentEnd)
    // Credentials may precede the host; only the host after
    // the last `@` decodes, the userinfo keeps its encoding.
    val hostStart = segment.lastIndexOf('@') + 1
    val hostSegment = segment.substring(hostStart)
    if (hostSegment.startsWith("[")) return text
    val typedHost = hostSegment.substringBefore(':')
    val decoded = decodePercentEncodedHost(typedHost) ?: return text
    return text.substring(0, slashes) + segment.substring(0, hostStart) + decoded +
        hostSegment.substring(typedHost.length) + rest.substring(segmentEnd)
}

/**
 * The address with any credentials removed, for judging the
 * host: the last `@` inside the authority segment splits
 * userinfo from host (an encoded `%40` is credential content,
 * an `@` in the path is content too), and what follows it —
 * host, port and suffix — is judged as typed alone.
 */
private fun withoutUserinfo(text: String): String {
    val authorityEnd =
        text.indexOfFirst { it == '/' || it == '\\' || it == '?' || it == '#' }
            .let { if (it < 0) text.length else it }
    val at = text.substring(0, authorityEnd).lastIndexOf('@')
    val bare = if (at >= 0) text.substring(at + 1) else text
    // Judged as the loader judges it: a character it drops
    // from the host is not part of the name, so a dropped
    // spelling of localhost is localhost. Only the host
    // segment is stripped — a dropped character in the
    // port or the path is content, not this.
    val hostEnd =
        bare.indexOfFirst { it in ":/?#\\" }
            .let { if (it < 0) bare.length else it }
    return bare.substring(0, hostEnd).filterNot { it in DROPPED_HOST_CHARS } +
        bare.substring(hostEnd)
}

/**
 * Credentials in their one stored form, `@` included, or empty
 * when there are none: empty credentials and an empty password
 * vanish the way the loader drops them, and a character in the
 * userinfo percent-encode set — a stray `@`, a second colon,
 * the quote/angle/backtick/caret/brace/pipe/semicolon/equals/
 * bracket characters, a space and controls — is content it
 * percent-encodes:
 * only the first colon separates user from password, and an
 * encoded `%40` or `%3A` is already that content, never a
 * separator. An empty user with a password is real credentials
 * and stays; sub-delimiters stay typed.
 */
private fun canonicalUserinfo(raw: String): String {
    val normalized = normalizePercentEncoding(raw)
    val colon = normalized.indexOf(':')
    val userPart = if (colon >= 0) normalized.substring(0, colon) else normalized
    val user = encodeUserinfo(userPart)
    val password =
        if (colon >= 0) encodeUserinfo(normalized.substring(colon + 1)) else ""
    return when {
        user.isEmpty() && password.isEmpty() -> ""
        password.isEmpty() -> "$user@"
        else -> "$user:$password@"
    }
}

/**
 * One credential part with its userinfo percent-encode set
 * characters encoded. The set's delimiters (`#`, `?`, `/`,
 * `\`) never reach here — they end the authority first — a
 * space reaches here only under an explicit scheme, and the
 * first colon was already
 * taken as the separator, so any colon left is content.
 */
private fun encodeUserinfo(text: String): String {
    if (text.none { it in USERINFO_ENCODE_CHARS || it.code < 0x20 || it.code == 0x7F }) {
        return text
    }
    return buildString(text.length) {
        for (c in text) {
            if (c in USERINFO_ENCODE_CHARS || c.code < 0x20 || c.code == 0x7F) {
                append('%').append("%02X".format(c.code))
            } else {
                append(c)
            }
        }
    }
}

private const val USERINFO_ENCODE_CHARS = " \"<>^`{|};=[]@:"

/** Leading scheme-relative slashes, when there are at least two. */
private fun leadingSlashCount(text: String): Int =
    if (text.length > 2 && text[0] in "/\\" && text[1] in "/\\") {
        text.takeWhile { it == '/' || it == '\\' }.length
    } else {
        0
    }

/** Label separators: the ASCII dot and its ideographic kin. */
private const val LABEL_SEPARATORS = ".\u3002\uFF0E\uFF61"

/** A host in its one stored form. */
private fun canonicalHost(host: String): String {
    val decoded =
        decodePercentEncodedHost(host)?.lowercase()
            ?.filterNot { it in DROPPED_HOST_CHARS }
            ?.withoutTrailingSeparator()
    if (decoded != null) {
        return canonicalIpv4Host(compatibilityMapped(decoded)) ?: asciiHost(decoded) ?: decoded
    }
    val stripped =
        host.filterNot { it in DROPPED_HOST_CHARS }.withoutTrailingSeparator()
    return canonicalIpv4Host(compatibilityMapped(stripped))
        ?: canonicalIpv6Host(stripped) ?: asciiHost(stripped) ?: stripped
}

/** The host without one trailing root separator, any spelling. */
private fun String.withoutTrailingSeparator(): String = if (isNotEmpty() && last() in LABEL_SEPARATORS) dropLast(1) else this

/**
 * A unicode host as the ASCII name the loader resolves it
 * under — its punycode A-label, or the mapped name for a
 * compatibility spelling — or null when it stays as typed:
 * all-ASCII already, a transitional-deviation or
 * silently-dropped character the platform conversion would
 * rewrite into a different name than the loader's modern
 * handling, a compatibility spelling of an A-label itself
 * (only the loader validates the label the mapping lands
 * on), or a name it refuses. Those are the loader's to
 * judge, not identity's to rename.
 */
private fun asciiHost(host: String): String? {
    if (host.all { it.code <= 127 }) return null
    if (host.any { it in UNCONVERTIBLE_HOST_CHARS }) return null
    val labels = host.split(*LABEL_SEPARATORS.toCharArray())
    if (labels.any { label ->
            compatibilityMapped(label).startsWith("xn--") &&
                !label.lowercase().startsWith("xn--")
        }
    ) {
        return null
    }
    return try {
        IDN.toASCII(host).lowercase().takeIf { ascii ->
            ascii.none { it in FORBIDDEN_DOMAIN_CHARS }
        }
    } catch (e: IllegalArgumentException) {
        null
    }
}

/**
 * Characters `IDN.toASCII` rewrites instead of encoding: the
 * transitional deviations (ß, ς, ZWJ, ZWNJ) and the ones it
 * silently drops (soft hyphen, Mongolian hyphen and free
 * variation selectors, zero-width space, word joiner, BOM,
 * variation selectors, combining grapheme joiner).
 */
private val UNCONVERTIBLE_HOST_CHARS: Set<Char> =
    setOf(
        '\u00DF', '\u03C2', '\u200C', '\u200D',
        '\u00AD', '\u1806', '\u200B', '\u2060', '\uFEFF', '\u034F',
    ) + ('\u180B'..'\u180D') + ('\uFE00'..'\uFE0F')

/**
 * A percent-encoded host as the name it decodes to, or null
 * when it stays as typed: no encoding, a stray `%`, bytes that
 * are not strict UTF-8, or a decoded character that is not
 * part of a host name the loader resolves (letters, marks,
 * numbers, punctuation and symbols outside the forbidden set,
 * label separators, and the unconvertible set above, whose
 * typed form is the stored form). An encoded forbidden
 * character (`%2f`, `%40`, `%23`, `%7c`) must never decode
 * into syntax, however its category might invite it, and a
 * decoded private-use or space character is no name either.
 */
private fun decodePercentEncodedHost(host: String): String? {
    if ('%' !in host) return null
    val bytes = mutableListOf<Byte>()
    var i = 0
    while (i < host.length) {
        if (host[i] == '%') {
            if (i + 2 >= host.length) return null
            val value = host.substring(i + 1, i + 3).toIntOrNull(16) ?: return null
            bytes.add(value.toByte())
            i += 3
        } else {
            val codePoint = Character.codePointAt(host, i)
            String(Character.toChars(codePoint)).toByteArray(Charsets.UTF_8)
                .forEach { bytes.add(it) }
            i += Character.charCount(codePoint)
        }
    }
    val decoded =
        try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes.toByteArray())).toString()
        } catch (e: java.nio.charset.CharacterCodingException) {
            return null
        }
    return decoded.takeIf {
        it.isNotEmpty() && it.codePoints().allMatch { cp -> isHostNameCodePoint(cp) }
    }
}

private fun isHostNameCodePoint(codePoint: Int): Boolean {
    // Judged per code point, not per Char: an emoji label is
    // one symbol, not two surrogate halves.
    if (codePoint < 0x20 || codePoint == 0x7F) return false
    if (codePoint <= 0xFFFF) {
        val c = codePoint.toChar()
        if (c in FORBIDDEN_DOMAIN_CHARS) return false
        if (c in "-_" || c in LABEL_SEPARATORS || c in UNCONVERTIBLE_HOST_CHARS) return true
    }
    return when (Character.getType(codePoint)) {
        Character.UPPERCASE_LETTER.toInt(), Character.LOWERCASE_LETTER.toInt(),
        Character.TITLECASE_LETTER.toInt(), Character.MODIFIER_LETTER.toInt(),
        Character.OTHER_LETTER.toInt(), Character.NON_SPACING_MARK.toInt(),
        Character.COMBINING_SPACING_MARK.toInt(), Character.ENCLOSING_MARK.toInt(),
        Character.DECIMAL_DIGIT_NUMBER.toInt(), Character.LETTER_NUMBER.toInt(),
        Character.OTHER_NUMBER.toInt(),
        Character.DASH_PUNCTUATION.toInt(), Character.START_PUNCTUATION.toInt(),
        Character.END_PUNCTUATION.toInt(), Character.CONNECTOR_PUNCTUATION.toInt(),
        Character.OTHER_PUNCTUATION.toInt(),
        Character.INITIAL_QUOTE_PUNCTUATION.toInt(),
        Character.FINAL_QUOTE_PUNCTUATION.toInt(),
        Character.MATH_SYMBOL.toInt(), Character.CURRENCY_SYMBOL.toInt(),
        Character.MODIFIER_SYMBOL.toInt(), Character.OTHER_SYMBOL.toInt(),
        -> true
        else -> false
    }
}

/**
 * A numeric IPv4 host as the dotted quad the loader resolves it
 * to, or null when the host is not one: 1-4 dot-separated parts
 * in decimal, octal (leading zero) or hex (`0x`), every part but
 * the last a byte, the last filling the remaining bytes
 * (`127.1` is `127.0.0.1`). Out-of-range numeric text is not an
 * address the loader resolves that way; a host ending in a
 * number without parsing as one searches instead.
 */
private fun canonicalIpv4Host(host: String): String? {
    val parts = host.split('.')
    if (parts.size > 4 || parts.any { it.isEmpty() }) return null
    val values = parts.map { parseIpv4Part(it) ?: return null }
    if (values.dropLast(1).any { it > 255 }) return null
    val lastLimit = 1L shl (8 * (5 - values.size))
    if (values.last() >= lastLimit) return null
    val bytes = values.dropLast(1).map { it.toInt() }.toMutableList()
    var last = values.last()
    val tail = mutableListOf<Int>()
    repeat(4 - bytes.size) {
        tail.add(0, (last and 0xFF).toInt())
        last = last shr 8
    }
    return (bytes + tail).joinToString(".")
}

private fun parseIpv4Part(part: String): Long? {
    // toLongOrNull would take a sign; an address part is digits.
    if (part[0] !in '0'..'9') return null
    return when {
        part.startsWith("0x") || part.startsWith("0X") ->
            part.drop(2).ifEmpty { "0" }.toLongOrNull(16)
        part.length > 1 && part.startsWith("0") -> part.toLongOrNull(8)
        else -> part.toLongOrNull(10)
    }
}

/**
 * A bracketed IPv6 literal in its one stored form, or null when
 * the host is not a valid literal (left as typed for the loader
 * to judge): leading zeros go, the longest run of two or more
 * zero groups compresses to `::`, and an IPv4-mapped tail is
 * written as the hex groups it names.
 */
private fun canonicalIpv6Host(host: String): String? {
    if (!host.startsWith("[") || !host.endsWith("]")) return null
    val groups = parseIpv6Groups(host.drop(1).dropLast(1)) ?: return null
    var bestStart = -1
    var bestLength = 0
    var runStart = -1
    for (i in groups.indices + groups.size) {
        if (i < groups.size && groups[i] == 0) {
            if (runStart < 0) runStart = i
        } else {
            if (runStart >= 0 && i - runStart > bestLength) {
                bestStart = runStart
                bestLength = i - runStart
            }
            runStart = -1
        }
    }
    if (bestLength < 2) return groups.joinToString(":", "[", "]") { it.toString(16) }
    val head = groups.take(bestStart).joinToString(":") { it.toString(16) }
    val tail = groups.drop(bestStart + bestLength).joinToString(":") { it.toString(16) }
    return "[$head::$tail]"
}

/** The eight groups of an IPv6 literal, or null when invalid. */
private fun parseIpv6Groups(inside: String): List<Int>? {
    val compress = inside.indexOf("::")
    if (compress >= 0 && inside.indexOf("::", compress + 1) >= 0) return null
    val headText = if (compress >= 0) inside.substring(0, compress) else inside
    val tailText = if (compress >= 0) inside.substring(compress + 2) else null
    val head = parseIpv6Side(headText, tailText == null) ?: return null
    if (tailText == null) return head.takeIf { it.size == 8 }
    val tail = parseIpv6Side(tailText, true) ?: return null
    // `::` stands for at least one group of zeros.
    if (head.size + tail.size > 7) return null
    return head + List(8 - head.size - tail.size) { 0 } + tail
}

/**
 * One side of an IPv6 literal as groups. An embedded dotted quad
 * counts as the last two groups and is only allowed where the
 * literal ends.
 */
private fun parseIpv6Side(
    text: String,
    endsLiteral: Boolean,
): List<Int>? {
    if (text.isEmpty()) return emptyList()
    val tokens = text.split(':')
    val groups = mutableListOf<Int>()
    for ((index, token) in tokens.withIndex()) {
        if ('.' in token) {
            if (!endsLiteral || index != tokens.lastIndex) return null
            val quad = parseDottedQuad(token) ?: return null
            groups += (quad[0] shl 8) or quad[1]
            groups += (quad[2] shl 8) or quad[3]
        } else {
            if (token.length !in 1..4 || token.any { it !in '0'..'9' && it !in 'a'..'f' }) return null
            groups += token.toInt(16)
        }
    }
    return groups
}

private fun parseDottedQuad(text: String): List<Int>? {
    val parts = text.split('.')
    if (parts.size != 4) return null
    return parts.map { part ->
        if (part.isEmpty() || part.any { !it.isDigit() }) return null
        if (part.length > 1 && part.startsWith("0")) return null
        part.toIntOrNull()?.takeIf { it <= 255 } ?: return null
    }
}

/**
 * The path part of a URL suffix, canonical: backslashes become
 * the slashes they were typed for, percent-encoding takes its
 * one stored form, and dot segments resolve. Query and fragment
 * are content: only their percent-encoding is canonicalised,
 * each under its own encode set.
 */
private fun canonicalPath(suffix: String): String {
    val tailStart =
        suffix.indexOfFirst { it == '?' || it == '#' }
            .let { if (it < 0) suffix.length else it }
    val path =
        normalizePercentEncoding(
            suffix.substring(0, tailStart).replace('\\', '/'),
            PATH_ENCODE_CHARS,
        )
    val tail = canonicalQueryAndFragment(suffix.substring(tailStart))
    if (path.isEmpty()) return tail
    return removeDotSegments(path) + tail
}

/**
 * The query and fragment parts of a suffix (`?`/`#` included),
 * each canonicalised under its own percent-encode set: the
 * query set on http/https carries the apostrophe but not the
 * backtick, caret or braces, and the fragment set the reverse.
 * An empty part is no part: a bare `?` or `#` marker drops,
 * while a second marker is content and stays.
 */
private fun canonicalQueryAndFragment(tail: String): String {
    val fragmentStart = tail.indexOf('#')
    val queryEnd = if (fragmentStart < 0) tail.length else fragmentStart
    val query =
        normalizePercentEncoding(tail.substring(0, queryEnd), QUERY_ENCODE_CHARS)
            .takeUnless { it == "?" } ?: ""
    if (fragmentStart < 0) return query
    val fragment =
        normalizePercentEncoding(tail.substring(fragmentStart), FRAGMENT_ENCODE_CHARS)
            .takeUnless { it == "#" } ?: ""
    return query + fragment
}

private const val PATH_ENCODE_CHARS = " \"<>`^{}"
private const val QUERY_ENCODE_CHARS = " \"<>'"
private const val FRAGMENT_ENCODE_CHARS = " \"<>`"

/**
 * One stored form for percent-encoding: an encoded unreserved
 * character decodes to the character itself, a reserved one
 * stays encoded with uppercase hex, and a `%` not followed by
 * two hex digits is content and passes through as typed.
 * Non-ASCII content takes the UTF-8 percent-encoding the loader
 * sends, one code point at a time (a surrogate pair is one
 * character, not two halves); an unpaired surrogate is not a
 * character and passes through as typed. A typed character in
 * the component's own percent-encode set ([encodeChars], plus
 * controls and DEL when a set is given) is content the loader
 * encodes, so it takes the encoded form here too; the set's
 * delimiters (`#`, `?`, `/`, `\`) never reach a component —
 * they split it first.
 */
private fun normalizePercentEncoding(
    text: String,
    encodeChars: String = "",
): String {
    if (text.none { it == '%' || it.code > 127 || isEncodeSetChar(it, encodeChars) }) return text
    val out = StringBuilder(text.length)
    var i = 0
    while (i < text.length) {
        val codePoint = Character.codePointAt(text, i)
        val hex = if (text[i] == '%' && i + 2 < text.length) text.substring(i + 1, i + 3) else ""
        val value = hex.toIntOrNull(16)
        when {
            isEncodeSetChar(text[i], encodeChars) -> {
                out.append('%').append("%02X".format(codePoint))
                i++
            }
            codePoint > 127 && codePoint !in 0xD800..0xDFFF -> {
                appendUtf8PercentEncoded(out, codePoint)
                i += Character.charCount(codePoint)
            }
            value == null -> {
                out.append(text[i])
                i++
            }
            else -> {
                // ASCII unreserved only: a byte of a UTF-8
                // sequence (`%C3%A9`) is not a character alone.
                val decoded = value.toChar()
                if (decoded in UNRESERVED_ASCII) {
                    out.append(decoded)
                } else {
                    out.append('%').append(hex.uppercase())
                }
                i += 3
            }
        }
    }
    return out.toString()
}

/** A character in a component's encode set, controls/DEL included. */
private fun isEncodeSetChar(
    c: Char,
    encodeChars: String,
): Boolean = encodeChars.isNotEmpty() && (c in encodeChars || c.code < 0x20 || c.code == 0x7F)

/** One code point as its UTF-8 bytes, each `%XX` uppercase. */
private fun appendUtf8PercentEncoded(
    out: StringBuilder,
    codePoint: Int,
) {
    val bytes = String(Character.toChars(codePoint)).toByteArray(Charsets.UTF_8)
    for (byte in bytes) {
        out.append('%').append("%02X".format(byte.toInt() and 0xFF))
    }
}

/** ASCII unreserved characters, the ones encoding never hides. */
private const val UNRESERVED_ASCII =
    "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~"

private fun removeDotSegments(path: String): String {
    val kept = mutableListOf<String>()
    var trailingSlash = false
    for (segment in path.split('/').drop(1)) {
        when {
            isDoubleDotSegment(segment) -> {
                if (kept.isNotEmpty()) kept.removeAt(kept.lastIndex)
                trailingSlash = true
            }
            segment == "." ||
                segment.equals("%2e", ignoreCase = true) ->
                trailingSlash = true
            else -> {
                kept.add(segment)
                trailingSlash = false
            }
        }
    }
    val joined = "/" + kept.joinToString("/")
    return if (trailingSlash && !joined.endsWith("/")) "$joined/" else joined
}

private fun isDoubleDotSegment(segment: String): Boolean =
    segment == ".." ||
        segment.equals(".%2e", ignoreCase = true) ||
        segment.equals("%2e.", ignoreCase = true) ||
        segment.equals("%2e%2e", ignoreCase = true)
