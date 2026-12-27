package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BrowserUrlTest {
    @Test
    fun testBareHostGainsHttpsScheme() {
        assertEquals("https://example.com", BrowserUrl.normalize("example.com"))
    }

    @Test
    fun testHostWithPathGainsHttpsScheme() {
        assertEquals("https://example.com/some/page", BrowserUrl.normalize("example.com/some/page"))
    }

    @Test
    fun testHttpsUrlIsUnchanged() {
        assertEquals("https://example.com", BrowserUrl.normalize("https://example.com"))
    }

    @Test
    fun testHttpUrlIsUnchanged() {
        assertEquals("http://example.com", BrowserUrl.normalize("http://example.com"))
    }

    @Test
    fun testLeadingAndTrailingSpacesAreTrimmed() {
        assertEquals("https://example.com", BrowserUrl.normalize("  example.com  "))
    }

    @Test
    fun testBlankInputReturnsNull() {
        assertNull(BrowserUrl.normalize(""))
        assertNull(BrowserUrl.normalize("   "))
    }

    @Test
    fun testBareSearchTextBecomesSearchUrl() {
        assertEquals(
            "https://duckduckgo.com/?q=hello+world",
            BrowserUrl.normalize("hello world"),
        )
    }

    @Test
    fun testSearchTextUsesChosenEngine() {
        assertEquals(
            "https://www.google.com/search?q=hello+world",
            BrowserUrl.normalize("hello world", BrowserSearchEngine.GOOGLE),
        )
        assertEquals(
            "https://www.bing.com/search?q=teleflip",
            BrowserUrl.normalize("teleflip", BrowserSearchEngine.BING),
        )
        assertEquals(
            "https://search.brave.com/search?q=teleflip",
            BrowserUrl.normalize("teleflip", BrowserSearchEngine.BRAVE),
        )
    }

    @Test
    fun testChosenEngineDoesNotAffectHosts() {
        assertEquals(
            "https://example.com",
            BrowserUrl.normalize("example.com", BrowserSearchEngine.GOOGLE),
        )
    }

    @Test
    fun testUnknownEngineIdFallsBackToDuckDuckGo() {
        assertEquals(BrowserSearchEngine.DUCKDUCKGO, BrowserSearchEngine.fromId(null))
        assertEquals(BrowserSearchEngine.DUCKDUCKGO, BrowserSearchEngine.fromId("altavista"))
        assertEquals(BrowserSearchEngine.BING, BrowserSearchEngine.fromId("bing"))
    }

    @Test
    fun testSingleWordWithoutDotBecomesSearchUrl() {
        assertEquals(
            "https://duckduckgo.com/?q=teleflip",
            BrowserUrl.normalize("teleflip"),
        )
    }

    @Test
    fun testLocalhostWithPortIsUrlNotSearch() {
        assertEquals("http://localhost:8000", BrowserUrl.normalize("localhost:8000"))
        assertEquals("http://localhost:8000/mcp", BrowserUrl.normalize("localhost:8000/mcp"))
        assertEquals("http://localhost", BrowserUrl.normalize("localhost"))
        assertEquals("http://127.0.0.1:8000", BrowserUrl.normalize("127.0.0.1:8000"))
    }

    @Test
    fun testIpv6LiteralWithPortIsUrlNotSearch() {
        assertEquals("http://[::1]:8000", BrowserUrl.normalize("[::1]:8000"))
        assertEquals("https://[2001:db8::1]/page", BrowserUrl.normalize("[2001:db8::1]/page"))
    }

    @Test
    fun testIntranetHostWithPortIsUrlNotSearch() {
        assertEquals("https://myserver:8080", BrowserUrl.normalize("myserver:8080"))
        assertEquals(
            "https://myserver:8080/page?q=1",
            BrowserUrl.normalize("myserver:8080/page?q=1"),
        )
    }

    @Test
    fun testSchemeRelativeHostGainsHttps() {
        assertEquals("https://example.com/page", BrowserUrl.normalize("//example.com/page"))
    }

    @Test
    fun testSchemeAndHostAreLowercasedPathCaseKept() {
        assertEquals(
            "https://example.com/Some/Page?Q=AbC#Frag",
            BrowserUrl.normalize("HTTPS://EXAMPLE.COM/Some/Page?Q=AbC#Frag"),
        )
        assertEquals(
            "https://example.com/Some/Page",
            BrowserUrl.normalize("Example.COM/Some/Page"),
        )
        assertEquals(
            "https://User:Pass@example.com:8443/Path",
            BrowserUrl.normalize("https://User:Pass@EXAMPLE.com:8443/Path"),
        )
        assertEquals("http://localhost:8000", BrowserUrl.normalize("LOCALHOST:8000"))
        assertEquals(
            "https://[2001:db8::1]/page",
            BrowserUrl.normalize("[2001:DB8::1]/page"),
        )
    }

    @Test
    fun testPastedTabAndNewlineWrappingIsJoined() {
        assertEquals(
            "https://example.com/path",
            BrowserUrl.normalize("https://exam\tple.com/pa\nth"),
        )
        assertEquals("https://example.com", BrowserUrl.normalize("example.\r\ncom"))
        assertEquals(
            "https://duckduckgo.com/?q=hello+world",
            BrowserUrl.normalize("hello\tworld"),
        )
    }

    @Test
    fun testTabOrNewlineBesideAContentSpaceIsRemovedNotASpace() {
        // The loader removes every tab/newline before parsing,
        // even when the address also carries a real space in its
        // path, query, fragment or credentials — that space is
        // content (%20), the tab is nothing, never a second space.
        assertEquals(
            "https://example.com/a%20bc",
            BrowserUrl.normalize("example.com/a b\tc"),
        )
        assertEquals(
            "https://example.com/ab%20c",
            BrowserUrl.normalize("example.com/a\tb c"),
        )
        assertEquals(
            "https://example.com/?q=hello%20worldfoo",
            BrowserUrl.normalize("https://example.com/?q=hello world\nfoo"),
        )
        assertEquals(
            "https://example.com/#a%20bc",
            BrowserUrl.normalize("https://example.com/#a b\rc"),
        )
        assertEquals(
            "https://example.com/a%20bc",
            BrowserUrl.normalize("//example.com/a b\tc"),
        )
        assertEquals(
            "http://localhost:8000/a%20bc",
            BrowserUrl.normalize("localhost:8000/a b\tc"),
        )
        assertEquals(
            "https://user%20name@example.com/",
            BrowserUrl.normalize("https://user name\t@example.com/"),
        )
        // Between search words the tab is still the space it is:
        // a phrase, a space in or before the host, and bare
        // credentials with a space all stay searches, words apart.
        assertEquals(
            "https://duckduckgo.com/?q=see+example.com+please+now",
            BrowserUrl.normalize("see example.com\tplease now"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=example.com+hello+world",
            BrowserUrl.normalize("example.com hello\tworld"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=user+name+%40example.com",
            BrowserUrl.normalize("user name\t@example.com"),
        )
    }

    @Test
    fun testSchemeTypedWithoutProperSlashesIsRepaired() {
        assertEquals("https://example.com", BrowserUrl.normalize("https:example.com"))
        assertEquals(
            "http://example.com/Page",
            BrowserUrl.normalize("http:/example.com/Page"),
        )
        assertEquals("https://example.com", BrowserUrl.normalize("https:///example.com"))
        assertEquals("https://example.com", BrowserUrl.normalize("https:////example.com"))
        assertEquals(
            "https://example.com/Path",
            BrowserUrl.normalize("HTTPS:EXAMPLE.COM/Path"),
        )
        assertEquals("http://localhost:8000", BrowserUrl.normalize("http:localhost:8000"))
        assertEquals("https://[::1]:8000", BrowserUrl.normalize("https:[::1]:8000"))
        assertEquals(
            "https://example.com/path",
            BrowserUrl.normalize("https:\\\\example.com/path"),
        )
        // An explicit scheme is intent even for a dotless intranet host.
        assertEquals("https://myserver", BrowserUrl.normalize("https:myserver"))
        // No host after the scheme: still a search, not a broken load.
        assertEquals(
            "https://duckduckgo.com/?q=https%3A",
            BrowserUrl.normalize("https:"),
        )
    }

    @Test
    fun testSchemeSeparatorInPathOrQueryIsContentNotAScheme() {
        // A bare host whose path or query carries a URL of its own
        // still needs its scheme: the `://` in the content is not
        // one, and what precedes it is not a scheme either.
        assertEquals(
            "https://example.com/?next=https://other.com",
            BrowserUrl.normalize("example.com/?next=https://other.com"),
        )
        assertEquals(
            "https://example.com/Path?Next=HTTPS://OTHER.COM",
            BrowserUrl.normalize("EXAMPLE.COM/Path?Next=HTTPS://OTHER.COM"),
        )
        assertEquals(
            "http://localhost:8000/redirect?to=https://other.com",
            BrowserUrl.normalize("localhost:8000/redirect?to=https://other.com"),
        )
        // An encoded loopback host is still judged as the host it
        // decodes to, URL-in-query notwithstanding.
        assertEquals(
            "http://localhost:8000/?next=https://other.com",
            BrowserUrl.normalize("%6cocalhost:8000/?next=https://other.com"),
        )
        // A real scheme in scheme position still stands as typed.
        assertEquals(
            "ftp://example.com/file",
            BrowserUrl.normalize("ftp://example.com/file"),
        )
    }

    @Test
    fun testInvalidSchemeTokenSearchesInsteadOfWrapping() {
        // A token in scheme position that is not a scheme — a
        // character the loader drops from a name hiding in it, a
        // leading digit, an underscore, a non-ASCII letter — is
        // an address the loader refuses outright. Wrapping it in
        // https loads the token as a host and the real host as
        // its path, the wrong page entirely, so it searches.
        assertEquals(
            "https://duckduckgo.com/?q=htt%C2%ADps%3A%2F%2Fexample.com",
            BrowserUrl.normalize("htt\u00ADps://example.com"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=htt%E2%80%8Bps%3A%2F%2Fexample.com",
            BrowserUrl.normalize("htt\u200Bps://example.com"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=1https%3A%2F%2Fexample.com",
            BrowserUrl.normalize("1https://example.com"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=https_%3A%2F%2Fexample.com",
            BrowserUrl.normalize("https_://example.com"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=https%C3%A9%3A%2F%2Fexample.com",
            BrowserUrl.normalize("httpsé://example.com"),
        )
        // The backslash and single-slash spellings of the
        // separator, and the scheme-relative spelling, are the
        // same refused address.
        assertEquals(
            "https://duckduckgo.com/?q=htt%C2%ADps%3A%5C%5Cexample.com",
            BrowserUrl.normalize("htt\u00ADps:\\\\example.com"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=1https%3A%2Fexample.com",
            BrowserUrl.normalize("1https:/example.com"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=%2F%2Fhtt%C2%ADps%3A%2F%2Fexample.com",
            BrowserUrl.normalize("//htt\u00ADps://example.com"),
        )
        // A valid scheme token with its plus, a dotted host with
        // an empty port, and a separator in the path are not
        // this: they load as they did.
        assertEquals(
            "a+b://example.com",
            BrowserUrl.normalize("a+b://example.com"),
        )
        assertEquals(
            "http://127.0.0.1/page",
            BrowserUrl.normalize("127.0.0.1:/page"),
        )
        assertEquals(
            "https://example.com/path://other.com",
            BrowserUrl.normalize("example.com/path://other.com"),
        )
    }

    @Test
    fun testTrailingDotAndDefaultPortAreCanonicalised() {
        // Same page, one stored form: history/bookmark identity
        // compares the normalised URL.
        assertEquals("https://example.com/page", BrowserUrl.normalize("example.com./page"))
        assertEquals(
            "https://example.com/page",
            BrowserUrl.normalize("https://EXAMPLE.com.:443/page"),
        )
        assertEquals("http://example.com", BrowserUrl.normalize("http://example.com:80"))
        assertEquals("https://example.com", BrowserUrl.normalize("https://example.com:0443"))
        assertEquals("https://example.com:8080", BrowserUrl.normalize("example.com:08080"))
        // The other scheme's port is a real, different origin: kept.
        assertEquals("http://example.com:443", BrowserUrl.normalize("http://example.com:443"))
        assertEquals("https://example.com:80", BrowserUrl.normalize("https://example.com:80"))
        // A bare colon is an empty port, not part of the host.
        assertEquals("https://example.com/page", BrowserUrl.normalize("example.com:/page"))
        // Loopback spellings keep http with the root dot typed.
        assertEquals("http://localhost:8000", BrowserUrl.normalize("localhost.:8000"))
        assertEquals("http://localhost", BrowserUrl.normalize("localhost."))
        assertEquals("http://127.0.0.1:8000", BrowserUrl.normalize("127.0.0.1.:8000"))
    }

    @Test
    fun testBackslashPathAndDotSegmentsAreCanonicalised() {
        // A backslash typed where the path slash belongs is a path
        // separator for http/https, not part of the host.
        assertEquals("https://example.com/page", BrowserUrl.normalize("example.com\\page"))
        assertEquals(
            "https://example.com/Some/Page",
            BrowserUrl.normalize("https://example.com\\Some\\Page"),
        )
        assertEquals("http://localhost:8000/mcp", BrowserUrl.normalize("localhost:8000\\mcp"))
        assertEquals("http://127.0.0.1:8000/page", BrowserUrl.normalize("127.0.0.1:8000\\page"))
        // Dot segments resolve the way the loader resolves them, so
        // the stored form matches the page actually shown.
        assertEquals("https://example.com/b", BrowserUrl.normalize("example.com/a/../b"))
        assertEquals("https://example.com/a/b", BrowserUrl.normalize("example.com/a/./b"))
        assertEquals("https://example.com/a/", BrowserUrl.normalize("example.com/a/b/.."))
        assertEquals("https://example.com/a/b/", BrowserUrl.normalize("example.com/a/b/."))
        assertEquals("https://example.com/", BrowserUrl.normalize("example.com/.."))
        assertEquals("https://example.com/", BrowserUrl.normalize("example.com/."))
        // Percent-encoded dots are dot segments too (any hex case).
        assertEquals(
            "https://example.com/b",
            BrowserUrl.normalize("example.com/a/%2e%2e/b"),
        )
        assertEquals("https://example.com/a/b", BrowserUrl.normalize("example.com/a/%2E/b"))
        // Empty segments, hidden names, and dots or backslashes in
        // the query/fragment are content, not navigation: kept.
        assertEquals("https://example.com/a//b", BrowserUrl.normalize("example.com/a//b"))
        assertEquals(
            "https://example.com/.hidden/file",
            BrowserUrl.normalize("example.com/.hidden/file"),
        )
        assertEquals(
            "https://example.com/page?q=a\\b/../c#d/../e",
            BrowserUrl.normalize("example.com/page?q=a\\b/../c#d/../e"),
        )
    }

    @Test
    fun testPercentEncodingIsCanonicalised() {
        // Percent-encoded unreserved characters are the character
        // itself, and hex digits have one case: same page, one
        // stored form for history/bookmark identity.
        assertEquals("https://example.com/~user", BrowserUrl.normalize("example.com/%7euser"))
        assertEquals("https://example.com/ABC-._~", BrowserUrl.normalize("example.com/%41%42%43%2d%2e%5f%7E"))
        assertEquals(
            "https://example.com/page?q=~&r=%2F#~",
            BrowserUrl.normalize("example.com/page?q=%7e&r=%2f#%7E"),
        )
        // Reserved characters stay encoded: %2F is data, not a
        // path separator, and %25 is a literal percent sign.
        assertEquals("https://example.com/a%2Fb", BrowserUrl.normalize("example.com/a%2fb"))
        assertEquals("https://example.com/100%25", BrowserUrl.normalize("example.com/100%25"))
        // A stray or truncated percent is content, left as typed.
        assertEquals("https://example.com/100%", BrowserUrl.normalize("example.com/100%"))
        assertEquals("https://example.com/%2", BrowserUrl.normalize("example.com/%2"))
        assertEquals("https://example.com/%zz", BrowserUrl.normalize("example.com/%zz"))
        // UTF-8 bytes stay encoded (hex uppercased), never decoded
        // byte-by-byte into Latin-1 characters.
        assertEquals(
            "https://example.com/caf%C3%A9",
            BrowserUrl.normalize("example.com/caf%c3%a9"),
        )
    }

    @Test
    fun testNumericIpv4SpellingsAreCanonicalised() {
        // The loader resolves octal, hex and short numeric forms
        // as the dotted quad they name, so the stored form must
        // too — and a loopback spelling earns http like 127.0.0.1.
        assertEquals("http://127.0.0.1:8000", BrowserUrl.normalize("0177.0.0.1:8000"))
        assertEquals("http://127.0.0.1", BrowserUrl.normalize("127.1"))
        assertEquals("http://127.0.0.1/page", BrowserUrl.normalize("127.0.1/page"))
        assertEquals("http://127.0.0.1", BrowserUrl.normalize("0x7f.0.0.1"))
        assertEquals("http://127.1.0.1", BrowserUrl.normalize("127.65537"))
        assertEquals("https://192.168.0.1", BrowserUrl.normalize("192.168.1"))
        assertEquals(
            "https://127.0.0.1:8443",
            BrowserUrl.normalize("https://0177.0.0.1:8443"),
        )
        // Out-of-range or overlong numeric text is an authority
        // the loader cannot parse at all — see the numeric-ending
        // search test below.
    }

    @Test
    fun testIpv6SpellingsAreCanonicalised() {
        // The loader resolves every spelling of one address to the
        // same host, so the stored form must too — and a loopback
        // spelling earns http however it is written.
        assertEquals("http://[::1]:8000", BrowserUrl.normalize("[0:0:0:0:0:0:0:1]:8000"))
        assertEquals("http://[::1]", BrowserUrl.normalize("[0000::0001]"))
        assertEquals("http://[::ffff:7f00:1]:8000", BrowserUrl.normalize("[::ffff:127.0.0.1]:8000"))
        assertEquals("http://[::ffff:7f00:1]", BrowserUrl.normalize("[0:0:0:0:0:ffff:7f00:0001]"))
        assertEquals(
            "https://[2001:db8::1]/page",
            BrowserUrl.normalize("[2001:0db8:0000:0000:0000:0000:0000:0001]/page"),
        )
        assertEquals(
            "https://[2001:db8:0:1:1:1:1:1]",
            BrowserUrl.normalize("https://[2001:db8:0:1:1:1:1:1]"),
        )
        // A single zero group is not compressed, and an invalid
        // literal is an authority the loader cannot parse, so
        // it searches like any other unloadable authority.
        assertEquals(
            "https://[2001:db8:1:1:1:1:1:1]",
            BrowserUrl.normalize("https://[2001:0db8:0001:1:1:1:1:1]"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=https%3A%2F%2F%5B12345%3A%3A1%5D",
            BrowserUrl.normalize("https://[12345::1]"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=https%3A%2F%2F%5B1%3A2%3A3%3A4%3A5%3A6%3A7%3A8%3A9%5D",
            BrowserUrl.normalize("https://[1:2:3:4:5:6:7:8:9]"),
        )
    }

    @Test
    fun testSchemeRelativeLoopbackAndExtraSlashesAreCanonicalised() {
        // A scheme-relative address carries no scheme of its own,
        // so a loopback host earns http exactly as typed bare —
        // https to a local dev server just fails.
        assertEquals("http://localhost:8000", BrowserUrl.normalize("//localhost:8000"))
        assertEquals("http://127.0.0.1:8000", BrowserUrl.normalize("//127.0.0.1:8000"))
        assertEquals("http://[::1]:8000", BrowserUrl.normalize("//[::1]:8000"))
        assertEquals("http://127.0.0.1", BrowserUrl.normalize("//0177.0.0.1"))
        // Extra or backslashed leading slashes are the same
        // scheme-relative marker, not an empty host.
        assertEquals("https://example.com/page", BrowserUrl.normalize("///example.com/page"))
        assertEquals("https://example.com/page", BrowserUrl.normalize("\\\\example.com/page"))
        assertEquals("https://example.com/page", BrowserUrl.normalize("/\\example.com/page"))
        assertEquals("http://localhost:8000", BrowserUrl.normalize("///localhost:8000"))
        // A public scheme-relative host still gains https, and a
        // dotless word with no port is still a search.
        assertEquals("https://myserver:8080", BrowserUrl.normalize("//myserver:8080"))
        assertEquals(
            "https://duckduckgo.com/?q=%2F%2Fteleflip",
            BrowserUrl.normalize("//teleflip"),
        )
    }

    @Test
    fun testLocalhostSubdomainAndThisHostFormsEarnHttp() {
        // A *.localhost name resolves to loopback, and 0.0.0.0/8
        // plus [::] are this-host forms a dev server log prints:
        // typed bare (or scheme-relative) they earn http like
        // localhost itself, not an https that just fails.
        assertEquals("http://app.localhost:8000", BrowserUrl.normalize("app.localhost:8000"))
        assertEquals("http://app.localhost/page", BrowserUrl.normalize("app.localhost/page"))
        assertEquals("http://app.localhost:8000", BrowserUrl.normalize("//app.localhost:8000"))
        assertEquals("http://app.localhost", BrowserUrl.normalize("APP.LOCALHOST."))
        assertEquals("http://0.0.0.0:8000", BrowserUrl.normalize("0.0.0.0:8000"))
        assertEquals("http://0.1.2.3:8000", BrowserUrl.normalize("//0.1.2.3:8000"))
        assertEquals("http://[::]:8000", BrowserUrl.normalize("[::]:8000"))
        assertEquals("http://[::ffff:0:0]:8000", BrowserUrl.normalize("[::ffff:0.0.0.0]:8000"))
        // Lookalikes are public names/addresses and keep https, and
        // an explicit https scheme is intent and stays.
        assertEquals("https://notlocalhost.com", BrowserUrl.normalize("notlocalhost.com"))
        assertEquals(
            "https://localhost.example.com",
            BrowserUrl.normalize("localhost.example.com"),
        )
        assertEquals("https://1.0.0.0", BrowserUrl.normalize("1.0.0.0"))
        assertEquals("https://[::2]:8000", BrowserUrl.normalize("[::2]:8000"))
        assertEquals(
            "https://app.localhost:8443",
            BrowserUrl.normalize("https://app.localhost:8443"),
        )
    }

    @Test
    fun testUnderscoreIntranetHostWithPortIsUrlNotSearch() {
        // Router and NAS names carry underscores (my_server,
        // nas_box): with a port they are addresses like any other
        // dotless host, not searches. The dotted spelling already
        // loads, so the dotless one must too.
        assertEquals("https://my_server:8080", BrowserUrl.normalize("my_server:8080"))
        assertEquals(
            "https://nas_box:9000/page?q=1",
            BrowserUrl.normalize("nas_box:9000/page?q=1"),
        )
        assertEquals("https://my_server:8080", BrowserUrl.normalize("//my_server:8080"))
        assertEquals(
            "https://my_server.example.com",
            BrowserUrl.normalize("my_server.example.com"),
        )
        // No port and no dot is still just a word: a search.
        assertEquals(
            "https://duckduckgo.com/?q=my_server",
            BrowserUrl.normalize("my_server"),
        )
        // An out-of-range port stays a search, underscore or not.
        assertEquals(
            "https://duckduckgo.com/?q=my_server%3A99999",
            BrowserUrl.normalize("my_server:99999"),
        )
    }

    @Test
    fun testUnicodePathQueryFragmentAndUserinfoArePercentEncoded() {
        // The loader percent-encodes non-ASCII as UTF-8 before the
        // request, so the typed form and the encoded form are one
        // page: the stored form must be the encoded one, or
        // history/bookmarks duplicate it.
        assertEquals(
            "https://example.com/caf%C3%A9",
            BrowserUrl.normalize("example.com/café"),
        )
        assertEquals(
            "https://example.com/page?q=caf%C3%A9#caf%C3%A9",
            BrowserUrl.normalize("example.com/page?q=café#café"),
        )
        // A character outside the BMP is one code point, encoded
        // as its four UTF-8 bytes, not as two surrogate halves.
        assertEquals(
            "https://example.com/%F0%9F%A6%9D",
            BrowserUrl.normalize("example.com/🦝"),
        )
        // Userinfo is content the same way, and its percent
        // encoding canonicalises like the path's.
        assertEquals(
            "https://caf%C3%A9@example.com/",
            BrowserUrl.normalize("https://café@example.com/"),
        )
        assertEquals(
            "https://~user@example.com/",
            BrowserUrl.normalize("https://%7euser@example.com/"),
        )
        // ASCII content is untouched.
        assertEquals(
            "https://example.com/plain-._~!$&'()*+,;=:@",
            BrowserUrl.normalize("example.com/plain-._~!$&'()*+,;=:@"),
        )
    }

    @Test
    fun testUnicodeHostStoredAsPunycode() {
        // The loader resolves a unicode host under its punycode
        // A-label, so the typed and punycode spellings are one
        // page: the stored form must be the A-label, or history
        // and bookmarks duplicate it.
        assertEquals(
            "https://xn--mnchen-3ya.de",
            BrowserUrl.normalize("münchen.de"),
        )
        assertEquals(
            "https://xn--mnchen-3ya.de/page",
            BrowserUrl.normalize("https://MÜNCHEN.DE/page"),
        )
        assertEquals(
            "https://xn--bcher-kva.de",
            BrowserUrl.normalize("//bücher.de"),
        )
        // A decomposed accent is the same name as the composed
        // one, and the ideographic full stop is a label
        // separator, not search text.
        assertEquals(
            "https://xn--caf-dma.de",
            BrowserUrl.normalize("cafe\u0301.de"),
        )
        assertEquals(
            "https://xn--mnchen-3ya.de",
            BrowserUrl.normalize("münchen。de"),
        )
        assertEquals(
            "https://example.com",
            BrowserUrl.normalize("example。com"),
        )
        assertEquals(
            "http://app.localhost:8000",
            BrowserUrl.normalize("app。localhost:8000"),
        )
        // The transitional-deviation characters are left as
        // typed for the loader's modern (non-transitional)
        // handling: converting here would store a different
        // host than the one named (faß is not fass, ς is not σ).
        assertEquals("https://faß.de", BrowserUrl.normalize("faß.de"))
        assertEquals("https://ς.gr", BrowserUrl.normalize("ς.gr"))
        // A joiner in its joining context likewise; out of
        // context the loader refuses the name outright and
        // it searches instead (the joiner test below).
        assertEquals(
            "https://\u0915\u094D\u200D\u0937.de",
            BrowserUrl.normalize("\u0915\u094D\u200D\u0937.de"),
        )
        // Characters the platform conversion silently drops are
        // likewise left as typed rather than stored as a
        // different name. A compatibility character it maps
        // onto ASCII is the mapped name the loader resolves,
        // so that spelling is stored instead (fullwidth
        // example is example, one page, not two).
        assertEquals(
            "https://softhyphen.de",
            BrowserUrl.normalize("soft\u00adhyphen.de"),
        )
        assertEquals(
            "https://example.com",
            BrowserUrl.normalize("ｅｘａｍｐｌｅ.com"),
        )
        // A host the conversion refuses (an emoji label) stays
        // as typed for the loader to judge.
        assertEquals("https://🦝.de", BrowserUrl.normalize("🦝.de"))
    }

    @Test
    fun testDotlessUnicodeHostWithPortLoads() {
        // A named host with a port is an address even without a
        // dot, and that does not stop at ASCII: an intranet name
        // in the user's own script loads (stored as its A-label)
        // instead of searching, exactly as its dotted spelling
        // already did.
        assertEquals(
            "https://xn--mnchen-3ya:8080",
            BrowserUrl.normalize("münchen:8080"),
        )
        assertEquals(
            "https://xn--bcher-kva:9000/page",
            BrowserUrl.normalize("//bücher:9000/page"),
        )
        // A decomposed accent is the same name, composed.
        assertEquals(
            "https://xn--caf-dma:8080",
            BrowserUrl.normalize("cafe\u0301:8080"),
        )
        // Without a port a dotless unicode word is still a
        // search, and an out-of-range port stays one too.
        assertEquals(
            "https://duckduckgo.com/?q=m%C3%BCnchen",
            BrowserUrl.normalize("münchen"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=m%C3%BCnchen%3A99999",
            BrowserUrl.normalize("münchen:99999"),
        )
    }

    @Test
    fun testPercentEncodedHostIsTheDecodedHost() {
        // The loader percent-decodes the host before resolving
        // it, so the encoded and typed spellings are one page:
        // the stored form must be the decoded name (its A-label
        // for a unicode name), or history/bookmarks duplicate it.
        assertEquals("https://example.com/page", BrowserUrl.normalize("%65xample.com/page"))
        assertEquals(
            "https://example.com/page",
            BrowserUrl.normalize("https://%45XAMPLE.com/page"),
        )
        assertEquals(
            "https://xn--mnchen-3ya.de",
            BrowserUrl.normalize("%6d%C3%BCnchen.de"),
        )
        assertEquals("https://example.com", BrowserUrl.normalize("example%2ecom"))
        assertEquals("https://example.com", BrowserUrl.normalize("example.com%2e"))
        assertEquals("https://my_server:8080", BrowserUrl.normalize("my%5fserver:8080"))
        assertEquals("https://example:8080", BrowserUrl.normalize("//%65xample:8080"))
        // An encoded loopback name/address earns http exactly as
        // the typed spelling does.
        assertEquals("http://localhost:8000", BrowserUrl.normalize("%6cocalhost:8000"))
        assertEquals("http://localhost", BrowserUrl.normalize("localhost%2e"))
        assertEquals("http://app.localhost:8000", BrowserUrl.normalize("app%2elocalhost:8000"))
        assertEquals("http://127.0.0.1:8000", BrowserUrl.normalize("%31%32%37.0.0.1:8000"))
        // A deviation character decodes to the typed form slice
        // 831 leaves for the loader, not to a different name.
        assertEquals("https://faß.de", BrowserUrl.normalize("fa%C3%9F.de"))
        // An encoded forbidden host character, a stray
        // percent, or bytes that are not UTF-8 are an
        // authority the loader cannot parse at all, so they
        // search (see the forbidden-host test below), never
        // decode into syntax. An emoji label is a real name
        // the loader resolves, stored as the typed label (see
        // the encoded-loadable-host test below).
        assertEquals(
            "https://duckduckgo.com/?q=https%3A%2F%2Fexample%252fcom",
            BrowserUrl.normalize("https://example%2fcom"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=https%3A%2F%2Fexample%2540com",
            BrowserUrl.normalize("https://example%40com"),
        )
        assertEquals(
            "https://🦝.de",
            BrowserUrl.normalize("https://%F0%9F%A6%9D.de"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=exam%25ple.com",
            BrowserUrl.normalize("exam%ple.com"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=exam%25C3%2528ple.com",
            BrowserUrl.normalize("exam%C3%28ple.com"),
        )
        // Without a port or dot the decoded word is still a
        // search, the same search as the typed word.
        assertEquals(
            "https://duckduckgo.com/?q=m%C3%BCnchen",
            BrowserUrl.normalize("%6d%C3%BCnchen"),
        )
    }

    @Test
    fun testUserinfoDoesNotHideTheHost() {
        // Credentials typed bare or scheme-relative are judged
        // by the host after the last `@`, exactly as the host
        // alone is: a loopback host earns http, a named host
        // with a port loads, and the credentials keep their
        // case in the stored form.
        assertEquals("http://user@localhost", BrowserUrl.normalize("user@localhost"))
        assertEquals(
            "http://User:Pass@localhost:8000/page",
            BrowserUrl.normalize("User:Pass@localhost:8000/page"),
        )
        assertEquals(
            "http://user@localhost:8000",
            BrowserUrl.normalize("//user@localhost:8000"),
        )
        assertEquals(
            "http://user@127.0.0.1:8000",
            BrowserUrl.normalize("user@127.0.0.1:8000"),
        )
        assertEquals(
            "http://user@app.localhost:8000",
            BrowserUrl.normalize("user@app.localhost:8000"),
        )
        assertEquals(
            "http://user@[::1]:8000",
            BrowserUrl.normalize("user@[::1]:8000"),
        )
        assertEquals(
            "https://user@myserver:8080/page",
            BrowserUrl.normalize("user@myserver:8080/page"),
        )
        assertEquals(
            "https://user:pass@myserver:8080",
            BrowserUrl.normalize("//user:pass@myserver:8080"),
        )
        // An encoded host behind credentials decodes as slice
        // 833's bare host does, loopback scheme included.
        assertEquals(
            "http://user@localhost:8000",
            BrowserUrl.normalize("user@%6cocalhost:8000"),
        )
        assertEquals(
            "https://user@example.com",
            BrowserUrl.normalize("user@%65xample.com"),
        )
        // An encoded `@` is credential content, not the
        // separator: the last literal `@` splits.
        assertEquals(
            "http://user%40name@localhost:8000",
            BrowserUrl.normalize("user%40name@localhost:8000"),
        )
        // A dotless named host without a port is still a
        // search, credentials or not, and an out-of-range
        // port stays one too.
        assertEquals(
            "https://duckduckgo.com/?q=user%40myserver",
            BrowserUrl.normalize("user@myserver"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=user%40myserver%3A99999",
            BrowserUrl.normalize("user@myserver:99999"),
        )
        // An `@` in the path is content, not credentials: it
        // must not turn search text into a loopback address.
        assertEquals(
            "https://duckduckgo.com/?q=word%2F%40localhost%3A8000",
            BrowserUrl.normalize("word/@localhost:8000"),
        )
    }

    @Test
    fun testUserinfoSeparatorsHaveOneStoredForm() {
        // Empty credentials are no credentials: the loader drops
        // the `@`, so keeping it would duplicate the plain host
        // in history and bookmarks.
        assertEquals("https://example.com", BrowserUrl.normalize("https://@example.com"))
        assertEquals("https://example.com", BrowserUrl.normalize("https://:@example.com"))
        assertEquals("https://example.com", BrowserUrl.normalize("@example.com"))
        assertEquals("http://localhost:8000", BrowserUrl.normalize("//@localhost:8000"))
        assertEquals("https://myserver:8080", BrowserUrl.normalize("@myserver:8080"))
        // An empty password is no password; the colon goes, the
        // user stays. An empty user with a password is real
        // credentials and stays exactly as typed.
        assertEquals(
            "https://user@example.com",
            BrowserUrl.normalize("https://user:@example.com"),
        )
        assertEquals(
            "https://:pass@example.com",
            BrowserUrl.normalize("https://:pass@example.com"),
        )
        // A stray `@` inside the credentials and a second colon
        // in the password are content the loader percent-encodes,
        // so the typed and encoded spellings store as one.
        assertEquals(
            "https://a%40b@example.com",
            BrowserUrl.normalize("https://a@b@example.com"),
        )
        assertEquals(
            "http://a%40b@localhost:8000",
            BrowserUrl.normalize("a@b@localhost:8000"),
        )
        assertEquals(
            "https://user:pa%3Ass@example.com",
            BrowserUrl.normalize("https://user:pa:ss@example.com"),
        )
        assertEquals(
            "https://user:pa%3Ass@example.com",
            BrowserUrl.normalize("https://user:pa%3ass@example.com"),
        )
        // An encoded colon in the user is content, not the
        // password separator, and stays encoded.
        assertEquals(
            "https://us%3Aer@example.com",
            BrowserUrl.normalize("https://us%3aer@example.com"),
        )
    }

    @Test
    fun testUserinfoEncodeSetCharactersHaveOneStoredForm() {
        // Characters in the WHATWG userinfo percent-encode set
        // are content the loader percent-encodes, so the typed
        // and encoded spellings must store as one, not duplicate
        // in history and bookmarks.
        assertEquals(
            "https://a%22b%3Cc%3Ed%60e%5Ef%7Bg%7Ch%7Di@example.com",
            BrowserUrl.normalize("https://a\"b<c>d`e^f{g|h}i@example.com"),
        )
        assertEquals(
            "https://u%3Bser:p%3Ba%3Ds%5Bs%5D@example.com",
            BrowserUrl.normalize("https://u;ser:p;a=s[s]@example.com"),
        )
        assertEquals(
            "http://a%22b@localhost:8000",
            BrowserUrl.normalize("a\"b@localhost:8000"),
        )
        assertEquals(
            "https://user:p%7Cpe@myserver:8080",
            BrowserUrl.normalize("//user:p|pe@myserver:8080"),
        )
        // Control characters are in the set too.
        assertEquals(
            "https://a%01b%7Fc@example.com",
            BrowserUrl.normalize("https://a\u0001b\u007Fc@example.com"),
        )
        // The encoded spelling is already that content and
        // stays encoded, hex uppercased as elsewhere.
        assertEquals(
            "https://a%22b%3Cc@example.com",
            BrowserUrl.normalize("https://a%22b%3cc@example.com"),
        )
        // Sub-delimiters and unreserved characters are not in
        // the set: the loader leaves them, so they stay typed.
        assertEquals(
            "https://a!b\$c&d'e(f)g*h+i,j-k.l_m~n@example.com",
            BrowserUrl.normalize("https://a!b\$c&d'e(f)g*h+i,j-k.l_m~n@example.com"),
        )
    }

    @Test
    fun testPathQueryFragmentEncodeSetCharactersHaveOneStoredForm() {
        // Characters in the WHATWG path percent-encode set are
        // content the loader percent-encodes, so the typed and
        // encoded spellings must store as one, not duplicate in
        // history and bookmarks.
        assertEquals(
            "https://example.com/a%22b%3Cc%3Ed%60e%5Ef%7Bg%7Dh",
            BrowserUrl.normalize("https://example.com/a\"b<c>d`e^f{g}h"),
        )
        assertEquals(
            "http://localhost:8000/a%22b",
            BrowserUrl.normalize("localhost:8000/a\"b"),
        )
        assertEquals(
            "https://example.com/a%22b",
            BrowserUrl.normalize("//example.com/a\"b"),
        )
        // Control characters and DEL are in the set too.
        assertEquals(
            "https://example.com/a%01b%7Fc",
            BrowserUrl.normalize("https://example.com/a\u0001b\u007Fc"),
        )
        // The query set is narrower (no backtick/caret/braces)
        // but adds the apostrophe on http/https; the fragment
        // set keeps the backtick and leaves the apostrophe.
        assertEquals(
            "https://example.com/?q=a%22b%3Cc%3Ed%27e`f^g{h}",
            BrowserUrl.normalize("https://example.com/?q=a\"b<c>d'e`f^g{h}"),
        )
        assertEquals(
            "https://example.com/#a%22b%3Cc%3Ed%60e'f^g{h}",
            BrowserUrl.normalize("https://example.com/#a\"b<c>d`e'f^g{h}"),
        )
        assertEquals(
            "https://example.com/?q=a%01b#x%7Fy",
            BrowserUrl.normalize("https://example.com/?q=a\u0001b#x\u007Fy"),
        )
        // The encoded spelling is already that content and
        // stays encoded, hex uppercased as elsewhere.
        assertEquals(
            "https://example.com/a%22b%3Cc?q=d%27e#%60f",
            BrowserUrl.normalize("https://example.com/a%22b%3cc?q=d%27e#%60f"),
        )
        // Characters outside each set stay typed, as the loader
        // leaves them: pipe, brackets, semicolon, equals and
        // the apostrophe in a path, pipe in query/fragment.
        assertEquals(
            "https://example.com/a|b[c]d;e=f'g?q=h|i#j|k",
            BrowserUrl.normalize("https://example.com/a|b[c]d;e=f'g?q=h|i#j|k"),
        )
    }

    @Test
    fun testEmptyQueryAndFragmentHaveOneStoredForm() {
        // An empty query or fragment is no query or fragment:
        // the bare marker must not duplicate the same page in
        // history and bookmarks, typed bare or scheme-relative
        // included.
        assertEquals(
            "https://example.com/page",
            BrowserUrl.normalize("https://example.com/page?"),
        )
        assertEquals(
            "https://example.com/page",
            BrowserUrl.normalize("https://example.com/page#"),
        )
        assertEquals(
            "https://example.com/page",
            BrowserUrl.normalize("https://example.com/page?#"),
        )
        assertEquals(
            "https://example.com",
            BrowserUrl.normalize("example.com?"),
        )
        assertEquals(
            "http://localhost:8000/",
            BrowserUrl.normalize("localhost:8000/#"),
        )
        assertEquals(
            "https://example.com/page",
            BrowserUrl.normalize("//example.com/page?#"),
        )
        // Each marker drops on its own: an empty query before a
        // real fragment, and an empty fragment after a real
        // query, leave the real part standing.
        assertEquals(
            "https://example.com/page#frag",
            BrowserUrl.normalize("https://example.com/page?#frag"),
        )
        assertEquals(
            "https://example.com/page?q=1",
            BrowserUrl.normalize("https://example.com/page?q=1#"),
        )
        // A second marker is content, not another empty part:
        // a query or fragment holding only "?" or "#" is real
        // and stays, as does a "?" inside a fragment.
        assertEquals(
            "https://example.com/page??",
            BrowserUrl.normalize("https://example.com/page??"),
        )
        assertEquals(
            "https://example.com/page##",
            BrowserUrl.normalize("https://example.com/page##"),
        )
        assertEquals(
            "https://example.com/page#?",
            BrowserUrl.normalize("https://example.com/page?#?"),
        )
        assertEquals(
            "https://example.com/page#frag?q=1",
            BrowserUrl.normalize("https://example.com/page#frag?q=1"),
        )
        assertEquals(
            "https://example.com/page?q=",
            BrowserUrl.normalize("https://example.com/page?q=#"),
        )
    }

    @Test
    fun testSpaceInAddressContentIsEncodedNotSearched() {
        // A space after the authority is content the loader
        // percent-encodes, not a search phrase: a pasted or
        // typed address whose path, query or fragment carries
        // one loads, in the one stored form its encoded
        // spelling already has.
        assertEquals(
            "https://example.com/a%20b",
            BrowserUrl.normalize("https://example.com/a b"),
        )
        assertEquals(
            "https://example.com/a%20b",
            BrowserUrl.normalize("example.com/a b"),
        )
        assertEquals(
            "https://example.com/?q=hello%20world",
            BrowserUrl.normalize("example.com/?q=hello world"),
        )
        assertEquals(
            "https://example.com/page#hello%20world",
            BrowserUrl.normalize("//example.com/page#hello world"),
        )
        assertEquals(
            "http://localhost:8000/a%20b",
            BrowserUrl.normalize("localhost:8000/a b"),
        )
        assertEquals(
            "https://example.com/a%20%20b",
            BrowserUrl.normalize("https:example.com/a  b"),
        )
        // Credentials under an explicit scheme are content
        // too; the host after the last "@" is still judged
        // space-free.
        assertEquals(
            "https://user%20name@example.com/",
            BrowserUrl.normalize("https://user name@example.com/"),
        )
        // The encoded spelling is already that content.
        assertEquals(
            "https://example.com/a%20b?q=c%20d",
            BrowserUrl.normalize("example.com/a%20b?q=c%20d"),
        )
        // A space in or before the authority is a search
        // phrase, however address-like the rest looks: no
        // host carries one, and bare credentials with one
        // read as words, not an address.
        assertEquals(
            "https://duckduckgo.com/?q=example.com+is+down",
            BrowserUrl.normalize("example.com is down"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=what+is+example.com%2Ffoo",
            BrowserUrl.normalize("what is example.com/foo"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=https%3A%2F%2Fexa+mple.com%2Ffoo",
            BrowserUrl.normalize("https://exa mple.com/foo"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=user+name%40example.com%2Ffoo",
            BrowserUrl.normalize("user name@example.com/foo"),
        )
        // A dotless path with words after it is still a
        // search, as it was without the space.
        assertEquals(
            "https://duckduckgo.com/?q=cats%2Fdogs+are+cute",
            BrowserUrl.normalize("cats/dogs are cute"),
        )
    }

    @Test
    fun testUnloadableAuthorityIsSearchNotBrokenUrl() {
        // A port the loader cannot parse — out of range, or
        // not digits at all — makes the whole address
        // unloadable, dotted host or explicit scheme or not:
        // it is a search, exactly as the dotless spelling
        // already was, not a URL that only fails at load.
        assertEquals(
            "https://duckduckgo.com/?q=example.com%3A99999",
            BrowserUrl.normalize("example.com:99999"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=https%3A%2F%2Fexample.com%3A99999%2F",
            BrowserUrl.normalize("https://example.com:99999/"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=%2F%2Fexample.com%3Aabc",
            BrowserUrl.normalize("//example.com:abc"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=user%40example.com%3A80a",
            BrowserUrl.normalize("user@example.com:80a"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=example.com%3A99999999999999999999",
            BrowserUrl.normalize("example.com:99999999999999999999"),
        )
        // An authority with no host in it is unloadable the
        // same way, however address-like the rest looks.
        assertEquals(
            "https://duckduckgo.com/?q=https%3A%2F%2F%3Fq%3D1",
            BrowserUrl.normalize("https://?q=1"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=https%3A%2F%2Fuser%40%3A8080%2F",
            BrowserUrl.normalize("https://user@:8080/"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=%2Fexample.com",
            BrowserUrl.normalize("/example.com"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=https%3A%2F%2F.%2F",
            BrowserUrl.normalize("https://./"),
        )
        // A real port at the edge of the range, an empty
        // port colon, and a colon in the path or query are
        // addresses and content, not this.
        assertEquals(
            "https://example.com:65535",
            BrowserUrl.normalize("example.com:65535"),
        )
        assertEquals(
            "https://example.com/path",
            BrowserUrl.normalize("example.com:/path"),
        )
        assertEquals(
            "https://example.com/a:b?t=12:30",
            BrowserUrl.normalize("example.com/a:b?t=12:30"),
        )
        assertEquals(
            "http://[::ffff:7f00:1]:8000",
            BrowserUrl.normalize("[::ffff:127.0.0.1]:8000"),
        )
    }

    @Test
    fun testForbiddenHostCharacterIsSearchNotBrokenUrl() {
        // A forbidden host character — typed, or percent-encoded
        // so it only appears when the loader decodes the host —
        // makes the authority one the loader cannot parse: it
        // is a search in every spelling, not a URL that only
        // fails at load.
        assertEquals(
            "https://duckduckgo.com/?q=example%3C.com",
            BrowserUrl.normalize("example<.com"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=https%3A%2F%2Fexample%7C.com%2F",
            BrowserUrl.normalize("https://example|.com/"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=%2F%2Fexample%5E.com",
            BrowserUrl.normalize("//example^.com"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=user%40ex%5Bample.com%3A8080",
            BrowserUrl.normalize("user@ex[ample.com:8080"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=example%5D.com",
            BrowserUrl.normalize("example].com"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=example.com%253a8080",
            BrowserUrl.normalize("example.com%3a8080"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=https%3A%2F%2Fexample.com%252fpath",
            BrowserUrl.normalize("https://example.com%2fpath"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=%2F%2Fexample.com%2540evil.com",
            BrowserUrl.normalize("//example.com%40evil.com"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=example.com%2520",
            BrowserUrl.normalize("example.com%20"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=example.com%2500",
            BrowserUrl.normalize("example.com%00"),
        )
        // A bracketed host that is not a valid IPv6 literal is
        // unloadable the same way, zone id and missing bracket
        // included.
        assertEquals(
            "https://duckduckgo.com/?q=%5Bexample.com%5D",
            BrowserUrl.normalize("[example.com]"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=%5B%3A%3A1",
            BrowserUrl.normalize("[::1"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=https%3A%2F%2F%5Bfe80%3A%3A1%2525eth0%5D%2F",
            BrowserUrl.normalize("https://[fe80::1%25eth0]/"),
        )
        // What the loader does parse stays an address: a
        // hyphen-edge or empty label, an encoded character
        // outside the forbidden set, an encoded `@` in the
        // credentials or the path, and a valid literal in
        // uppercase hex.
        assertEquals("https://-example.com", BrowserUrl.normalize("-example.com"))
        assertEquals("https://example-.com", BrowserUrl.normalize("example-.com"))
        assertEquals("https://example..com", BrowserUrl.normalize("example..com"))
        assertEquals("https://.example.com", BrowserUrl.normalize(".example.com"))
        assertEquals("https://example.com\"", BrowserUrl.normalize("example.com%22"))
        assertEquals(
            "https://user%40name@example.com/",
            BrowserUrl.normalize("https://user%40name@example.com/"),
        )
        assertEquals(
            "https://example.com/a%2Fb",
            BrowserUrl.normalize("example.com/a%2fb"),
        )
        assertEquals(
            "https://[2001:db8::1]",
            BrowserUrl.normalize("https://[2001:DB8::1]"),
        )
    }

    @Test
    fun testEncodedLoadableHostCharacterIsTheTypedHost() {
        // The loader percent-decodes the host before resolving
        // it, and a decoded character outside the forbidden
        // set is part of the name: punctuation it keeps typed
        // (`"`, `~`, the sub-delimiters, backtick/braces), a
        // symbol label it resolves under punycode, and an
        // emoji label are the same page in encoded and typed
        // spelling, so the stored form is the typed one (its
        // A-label included), not the encoding.
        assertEquals("https://example.com\"", BrowserUrl.normalize("example.com%22"))
        assertEquals(
            "https://example~.com",
            BrowserUrl.normalize("https://example%7e.com"),
        )
        assertEquals(
            "https://example~.com",
            BrowserUrl.normalize("//example%7E.com"),
        )
        assertEquals(
            "https://example!\$&'()*+,;=.com",
            BrowserUrl.normalize("example%21%24%26%27%28%29%2a%2b%2c%3b%3d.com"),
        )
        assertEquals(
            "https://example`{}.com",
            BrowserUrl.normalize("example%60%7b%7d.com"),
        )
        assertEquals(
            "https://xn--n3h.de",
            BrowserUrl.normalize("%E2%98%83.de"),
        )
        assertEquals("https://xn--n3h.de", BrowserUrl.normalize("\u2603.de"))
        assertEquals(
            "https://xn--example-1ma.com",
            BrowserUrl.normalize("example%C2%B7.com"),
        )
        assertEquals(
            "https://🦝.de",
            BrowserUrl.normalize("%F0%9F%A6%9D.de"),
        )
        // A decoded forbidden character still never decodes
        // into syntax, however the category broadening above
        // might invite it: it searches, as slice 843 pinned.
        assertEquals(
            "https://duckduckgo.com/?q=example%2523.com",
            BrowserUrl.normalize("example%23.com"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=example%257c.com",
            BrowserUrl.normalize("example%7c.com"),
        )
        // A decoded character that is not part of a name the
        // loader resolves (private use) is unloadable and
        // searches (see the test below), never loads as typed.
        assertEquals(
            "https://duckduckgo.com/?q=https%3A%2F%2Fexample%25EE%2580%2580.com",
            BrowserUrl.normalize("https://example%EE%80%80.com"),
        )
    }

    @Test
    fun testUnloadableNonAsciiHostCharacterIsSearchNotBrokenUrl() {
        // A host character the loader's name conversion
        // refuses outright — a space separator (no-break,
        // ideographic), a private-use character, a C1
        // control, a bidi control — makes the authority
        // unloadable typed or percent-encoded alike: it
        // searches, not a URL that only fails at load.
        assertEquals(
            "https://duckduckgo.com/?q=exa%C2%A0mple.com",
            BrowserUrl.normalize("exa\u00A0mple.com"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=https%3A%2F%2Fexample%E3%80%80.com%2F",
            BrowserUrl.normalize("https://example\u3000.com/"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=%2F%2Fexample%EE%80%80.com",
            BrowserUrl.normalize("//example\uE000.com"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=user%40exa%E2%80%AE.mple.com%3A8080",
            BrowserUrl.normalize("user@exa\u202E.mple.com:8080"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=example%C2%85.com",
            BrowserUrl.normalize("example\u0085.com"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=example%E2%80%A8.com",
            BrowserUrl.normalize("example\u2028.com"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=example%25C2%25A0.com",
            BrowserUrl.normalize("example%C2%A0.com"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=example%25E2%2580%25AE.com",
            BrowserUrl.normalize("example%E2%80%AE.com"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=%2F%2Fexample%25C2%2585.com",
            BrowserUrl.normalize("//example%C2%85.com"),
        )
        // What the loader does resolve stays an address: a
        // character it drops (soft hyphen, typed or encoded),
        // and the same characters as content in the path or
        // the credentials, where only the host is judged.
        assertEquals(
            "https://softhyphen.de",
            BrowserUrl.normalize("soft%C2%ADhyphen.de"),
        )
        assertEquals(
            "https://example.com/a%C2%A0b",
            BrowserUrl.normalize("example.com/a\u00A0b"),
        )
        assertEquals(
            "https://user%C2%A0name@example.com/",
            BrowserUrl.normalize("https://user\u00A0name@example.com/"),
        )
    }

    @Test
    fun testRefusedHostCharacterAndLeadingMarkIsSearchNotBrokenUrl() {
        // The rest of the characters the loader's name
        // conversion refuses outright — an unassigned code
        // point, a noncharacter, the replacement character,
        // an interlinear annotation anchor, a tag character
        // — and a combining mark with nothing before it in
        // its label: unloadable typed or percent-encoded
        // alike, so they search instead of failing at load.
        assertEquals(
            "https://duckduckgo.com/?q=example%CD%B8.com",
            BrowserUrl.normalize("example\u0378.com"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=https%3A%2F%2Fexample%EF%BF%BD.com%2F",
            BrowserUrl.normalize("https://example\uFFFD.com/"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=%2F%2Fexample%EF%B7%90.com",
            BrowserUrl.normalize("//example\uFDD0.com"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=example%F3%A0%80%A0.com",
            BrowserUrl.normalize("example\uDB40\uDC20.com"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=example%EF%BF%B9.com",
            BrowserUrl.normalize("example\uFFF9.com"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=example%25CD%25B8.com",
            BrowserUrl.normalize("example%CD%B8.com"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=%2F%2Fexample%EF%BF%BD.com",
            BrowserUrl.normalize("//example%EF%BF%BD.com"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=%CC%81example.com",
            BrowserUrl.normalize("\u0301example.com"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=example.%CC%81com",
            BrowserUrl.normalize("example.\u0301com"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=https%3A%2F%2Fexample%252E%25CC%2581com%2F",
            BrowserUrl.normalize("https://example%2E%CC%81com/"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=example%E3%80%82%CC%81com",
            BrowserUrl.normalize("example\u3002\u0301com"),
        )
        // What the loader does resolve stays an address: a
        // format character it drops (word joiner), a mark
        // with a letter before it in its label, and the
        // refused characters as path content.
        assertEquals(
            "https://wordjoiner.de",
            BrowserUrl.normalize("word\u2060joiner.de"),
        )
        assertEquals(
            "https://xn--1ca.example.com",
            BrowserUrl.normalize("a\u0301.example.com"),
        )
        assertEquals(
            "https://example.com/%EF%BF%BD",
            BrowserUrl.normalize("example.com/\uFFFD"),
        )
    }

    @Test
    fun testNumericEndingHostThatIsNotIpv4IsSearchNotBrokenUrl() {
        // A host ending in a number is judged as an IPv4
        // address by the loader, never as a name: when the
        // whole host is not a valid numeric address it
        // refuses the authority outright, in every spelling.
        assertEquals(
            "https://duckduckgo.com/?q=example.123",
            BrowserUrl.normalize("example.123"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=https%3A%2F%2Fexample.0x123%2F",
            BrowserUrl.normalize("https://example.0x123/"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=%2F%2F999.1.1.1",
            BrowserUrl.normalize("//999.1.1.1"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=1.2.3.4.5",
            BrowserUrl.normalize("1.2.3.4.5"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=127.16777216",
            BrowserUrl.normalize("127.16777216"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=a.1.2.3",
            BrowserUrl.normalize("a.1.2.3"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=example.08",
            BrowserUrl.normalize("example.08"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=example.123.",
            BrowserUrl.normalize("example.123."),
        )
        assertEquals(
            "https://duckduckgo.com/?q=example%E3%80%82123",
            BrowserUrl.normalize("example\u3002123"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=https%3A%2F%2Fexample.%2531%2532%2533",
            BrowserUrl.normalize("https://example.%31%32%33"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=user%40example.123%3A8080%2Fpage",
            BrowserUrl.normalize("user@example.123:8080/page"),
        )
        // What the loader does resolve stays an address: a
        // valid numeric host in any spelling, a last label
        // that is not a number, and a numeric label under a
        // real name.
        assertEquals("http://127.0.0.1", BrowserUrl.normalize("0X7F.1"))
        assertEquals("https://123.0.1.200", BrowserUrl.normalize("123.456"))
        assertEquals("https://example.123a", BrowserUrl.normalize("example.123a"))
        assertEquals("https://example.+123", BrowserUrl.normalize("example.+123"))
        // A second trailing separator is a name to the loader,
        // but the stored form drops one separator and would
        // land on the unloadable spelling above, so it
        // searches with it.
        assertEquals(
            "https://duckduckgo.com/?q=example.123..",
            BrowserUrl.normalize("example.123.."),
        )
        assertEquals("https://123.example.com", BrowserUrl.normalize("123.example.com"))
    }

    @Test
    fun testCompatibilityMappedHostIsTheMappedHost() {
        // The loader compatibility-maps a host before resolving
        // it (fullwidth, circled, ligature and kin), so the
        // typed and mapped spellings are one page: the stored
        // form is the mapped name, a mapped localhost or
        // loopback earns http as its ASCII spelling does, and
        // a mapped name the loader then refuses — a numeric
        // ending that is not an address, or a character that
        // maps onto a forbidden one — is a search.
        assertEquals(
            "https://example.com",
            BrowserUrl.normalize("ⓔⓧⓐⓜⓟⓛⓔ.com"),
        )
        assertEquals("https://example.ff", BrowserUrl.normalize("example.ﬀ"))
        assertEquals("https://example.k", BrowserUrl.normalize("example.K"))
        assertEquals(
            "https://example.xn--bya",
            BrowserUrl.normalize("example.Ω"),
        )
        assertEquals(
            "https://example.xn--5ca",
            BrowserUrl.normalize("example.Å"),
        )
        assertEquals(
            "https://xn--mnchen-3ya.de",
            BrowserUrl.normalize("münchen.ｄｅ"),
        )
        assertEquals(
            "https://example.com",
            BrowserUrl.normalize("e%EF%BD%98ample.com"),
        )
        assertEquals(
            "http://localhost:8000",
            BrowserUrl.normalize("ｌｏｃａｌｈｏｓｔ:8000"),
        )
        assertEquals(
            "http://localhost",
            BrowserUrl.normalize("ｌｏｃａｌｈｏｓｔ"),
        )
        assertEquals(
            "http://app.localhost",
            BrowserUrl.normalize("ａｐｐ.ｌｏｃａｌｈｏｓｔ"),
        )
        assertEquals(
            "http://127.0.0.1",
            BrowserUrl.normalize("１２７.０.０.１"),
        )
        assertEquals("http://127.0.0.1", BrowserUrl.normalize("０ｘ７ｆ.１"))
        // A mapped last label that is not a number, and a
        // mapped numeric label under a real name, resolve.
        assertEquals(
            "https://example.123a",
            BrowserUrl.normalize("example.１２３ａ"),
        )
        assertEquals(
            "https://123.example.com",
            BrowserUrl.normalize("１２３.example.com"),
        )
        assertEquals(
            "https://example.+123",
            BrowserUrl.normalize("example.＋１２３"),
        )
        // A compatibility spelling of an A-label itself stays
        // as typed for the loader to judge: only it validates
        // the label the mapping lands on.
        assertEquals(
            "https://ｘｎ--mnchen-3ya.de",
            BrowserUrl.normalize("ｘｎ--mnchen-3ya.de"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=example.%EF%BC%91%EF%BC%92%EF%BC%93",
            BrowserUrl.normalize("example.１２３"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=https%3A%2F%2Fexample.%E2%91%A0%E2%91%A1%E2%91%A2%2F",
            BrowserUrl.normalize("https://example.①②③/"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=%2F%2Fexample.%C2%B2",
            BrowserUrl.normalize("//example.²"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=user%40example.%EF%BC%90%EF%BD%98%EF%BC%91%EF%BC%92%EF%BC%93%3A8080%2Fpage",
            BrowserUrl.normalize("user@example.０ｘ１２３:8080/page"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=fa%C3%9F.%EF%BC%91%EF%BC%92%EF%BC%93",
            BrowserUrl.normalize("faß.１２３"),
        )
        // A character that maps onto a forbidden domain
        // character (a slash, a colon, spaces) is a host the
        // loader cannot parse, typed or percent-encoded.
        assertEquals(
            "https://duckduckgo.com/?q=example.%E2%84%80",
            BrowserUrl.normalize("example.℀"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=https%3A%2F%2Fexample.%25E2%2584%2580",
            BrowserUrl.normalize("https://example.%E2%84%80"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=example.com%EF%BC%9A8080",
            BrowserUrl.normalize("example.com：8080"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=example%EF%BC%8Fcom",
            BrowserUrl.normalize("example／com"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=example.%EF%B7%BA",
            BrowserUrl.normalize("example.ﷺ"),
        )
        // A character that maps onto label dots the typed
        // host did not carry (an ellipsis is three) likewise
        // leaves the loader an empty label it refuses.
        assertEquals(
            "https://duckduckgo.com/?q=example%E2%80%A6com",
            BrowserUrl.normalize("example…com"),
        )
        // The port is not mapped: its digits are ASCII or it
        // is not a port, however digit-like they look.
        assertEquals(
            "https://duckduckgo.com/?q=example.com%3A%EF%BC%98%EF%BC%90%EF%BC%90%EF%BC%90",
            BrowserUrl.normalize("example.com:８０００"),
        )
    }

    @Test
    fun testBidiInvalidHostLabelIsSearchNotBrokenUrl() {
        // A label carrying a right-to-left character (Hebrew,
        // Arabic, an Arabic-Indic digit) must satisfy the
        // loader's bidi rule or it refuses the authority
        // outright: left-to-right and right-to-left letters
        // do not mix in one label, a right-to-left label
        // starts with its letter (not a digit or a neutral)
        // and ends with a letter or digit (not a neutral),
        // and European and Arabic-Indic digits do not mix.
        // Typed, scheme-relative, explicit-scheme,
        // credentials, compatibility-mapped and
        // percent-encoded spellings alike search instead of
        // loading a URL that only fails at load.
        assertEquals(
            "https://duckduckgo.com/?q=a%D7%90.com",
            BrowserUrl.normalize("a\u05D0.com"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=https%3A%2F%2F%D7%90a.com%2F",
            BrowserUrl.normalize("https://\u05D0a.com/"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=%2F%2F1%D7%90.com",
            BrowserUrl.normalize("//1\u05D0.com"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=user%40%D7%90-.com%3A8080",
            BrowserUrl.normalize("user@\u05D0-.com:8080"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=-%D7%90.com",
            BrowserUrl.normalize("-\u05D0.com"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=example.%D7%90a",
            BrowserUrl.normalize("example.\u05D0a"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=%D8%A7%D9%A11.com",
            BrowserUrl.normalize("\u0627\u06611.com"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=a%D9%A1.com",
            BrowserUrl.normalize("a\u0661.com"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=%D9%A1%D9%A2.com",
            BrowserUrl.normalize("\u0661\u0662.com"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=%D7%90%24.com",
            BrowserUrl.normalize("\u05D0$.com"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=%24%D7%90.com",
            BrowserUrl.normalize("$\u05D0.com"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=%D7%90_.com",
            BrowserUrl.normalize("\u05D0_.com"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=%D7%90%F0%9F%98%80.com",
            BrowserUrl.normalize("\u05D0\uD83D\uDE00.com"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=%F0%9F%98%80%D7%90.com",
            BrowserUrl.normalize("\uD83D\uDE00\u05D0.com"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=%D8%A7%D8%89.com",
            BrowserUrl.normalize("\u0627\u0609.com"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=%EF%BD%81%D7%90.com",
            BrowserUrl.normalize("\uFF41\u05D0.com"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=%E2%91%A0%D7%90.com",
            BrowserUrl.normalize("\u2460\u05D0.com"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=https%3A%2F%2Fa%25D7%2590.com%2F",
            BrowserUrl.normalize("https://a%D7%90.com/"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=%2F%2F%24%D7%90.com",
            BrowserUrl.normalize("//%24%D7%90.com"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=%D7%90a%3A8080",
            BrowserUrl.normalize("\u05D0a:8080"),
        )
        // What the loader does resolve stays an address: a
        // right-to-left label on its own, with one kind of
        // digit, a neutral inside it, a mark after its
        // letter, a dropped character before it, and a
        // zero-width non-joiner in its Persian spelling
        // (left as typed, as deviation spellings are). A
        // label with no right-to-left character is not
        // judged by the rule at all, and an A-label spelling
        // is the loader's to validate, not this judgement's.
        assertEquals("https://xn--4dbc.com", BrowserUrl.normalize("\u05D0\u05D1.com"))
        assertEquals("https://xn--mgb2d.com", BrowserUrl.normalize("\u0627\u0644.com"))
        assertEquals("https://\u05D01.com", BrowserUrl.normalize("\u05D01.com"))
        assertEquals("https://\u0627\u0661.com", BrowserUrl.normalize("\u0627\u0661.com"))
        assertEquals("https://\u0627\u06F1.com", BrowserUrl.normalize("\u0627\u06F1.com"))
        assertEquals(
            "https://xn--\$-zhcb.com",
            BrowserUrl.normalize("\u05D0$\u05D0.com"),
        )
        assertEquals(
            "https://xn--_-zhcb.com",
            BrowserUrl.normalize("\u05D0_\u05D0.com"),
        )
        assertEquals(
            "https://xn----zhcb.com",
            BrowserUrl.normalize("\u05D0-\u05D0.com"),
        )
        assertEquals("https://\u05D0\u0301.com", BrowserUrl.normalize("\u05D0\u0301.com"))
        assertEquals(
            "https://\u0645\u06CC\u200C\u062E\u0648\u0627\u0647\u0645.com",
            BrowserUrl.normalize("\u0645\u06CC\u200C\u062E\u0648\u0627\u0647\u0645.com"),
        )
        assertEquals(
            "https://xn--4db.com",
            BrowserUrl.normalize("\u00AD\u05D0.com"),
        )
        assertEquals("https://xn--4dbc:8080", BrowserUrl.normalize("\u05D0\u05D1:8080"))
        assertEquals("https://a_.com", BrowserUrl.normalize("a_.com"))
        assertEquals("https://xn--a-zhc.com", BrowserUrl.normalize("xn--a-zhc.com"))
    }

    @Test
    fun testJoinerOutOfContextHostLabelIsSearchNotBrokenUrl() {
        // A zero-width joiner or non-joiner in a label must
        // sit in the joining context the loader's name
        // conversion enforces or it refuses the authority
        // outright: a joiner only after a virama, a
        // non-joiner after a virama or between letters that
        // join (a right-joining letter before it, a digit
        // after it, or a label edge on either side is no
        // context). Typed, scheme-relative, explicit-scheme,
        // credentials, compatibility-mapped and
        // percent-encoded spellings alike search instead of
        // loading a URL that only fails at load.
        assertEquals(
            "https://duckduckgo.com/?q=a%E2%80%8Db.com",
            BrowserUrl.normalize("a\u200Db.com"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=a%E2%80%8Cb.com",
            BrowserUrl.normalize("a\u200Cb.com"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=%E2%80%8Dexample.com",
            BrowserUrl.normalize("\u200Dexample.com"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=example%E2%80%8C.com",
            BrowserUrl.normalize("example\u200C.com"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=%D7%90%E2%80%8D%D7%90.com",
            BrowserUrl.normalize("\u05D0\u200D\u05D0.com"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=%D7%90%E2%80%8C%D7%90.com",
            BrowserUrl.normalize("\u05D0\u200C\u05D0.com"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=%D8%A8%E2%80%8D%D8%A8.com",
            BrowserUrl.normalize("\u0628\u200D\u0628.com"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=%D8%A7%E2%80%8C%D8%A8.com",
            BrowserUrl.normalize("\u0627\u200C\u0628.com"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=%D8%A8%E2%80%8C1.com",
            BrowserUrl.normalize("\u0628\u200C1.com"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=https%3A%2F%2Fa%E2%80%8Db.com%2F",
            BrowserUrl.normalize("https://a\u200Db.com/"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=%2F%2Fa%E2%80%8Cb.com",
            BrowserUrl.normalize("//a\u200Cb.com"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=user%40a%E2%80%8Db.com%3A8080",
            BrowserUrl.normalize("user@a\u200Db.com:8080"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=%EF%BD%81%E2%80%8D%EF%BD%82.com",
            BrowserUrl.normalize("\uFF41\u200D\uFF42.com"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=a%E2%80%8Db.com",
            BrowserUrl.normalize("a%E2%80%8Db.com"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=%E0%A4%95%E2%80%8D%E0%A4%B7.com",
            BrowserUrl.normalize("\u0915\u200D\u0937.com"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=%D8%A8%E2%80%8C%D9%80.com",
            BrowserUrl.normalize("\u0628\u200C\u0640.com"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=%D9%80%E2%80%8C%D8%A8.com",
            BrowserUrl.normalize("\u0640\u200C\u0628.com"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=example.c%E2%80%8Dom",
            BrowserUrl.normalize("example.c\u200Dom"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=localhost%E2%80%8D",
            BrowserUrl.normalize("localhost\u200D"),
        )
        // What the loader does resolve stays an address,
        // left as typed as deviation spellings are: a
        // joiner or non-joiner after a virama (trailing
        // included), a non-joiner between joining letters
        // (Arabic, Syriac, Mongolian; a mark, a tatweel, a
        // dropped character or a second joiner in the run
        // does not break the context), and an A-label
        // spelling, which is the loader's to validate.
        assertEquals(
            "https://\u0915\u094D\u200D\u0937.com",
            BrowserUrl.normalize("\u0915\u094D\u200D\u0937.com"),
        )
        assertEquals(
            "https://\u0915\u094D\u200C.com",
            BrowserUrl.normalize("\u0915\u094D\u200C.com"),
        )
        assertEquals(
            "https://\u0628\u200C\u0628.com",
            BrowserUrl.normalize("\u0628\u200C\u0628.com"),
        )
        assertEquals(
            "https://\u0712\u200C\u0712.com",
            BrowserUrl.normalize("\u0712\u200C\u0712.com"),
        )
        assertEquals(
            "https://\u1820\u200C\u1820.com",
            BrowserUrl.normalize("\u1820\u200C\u1820.com"),
        )
        assertEquals(
            "https://\u0628\u064E\u200C\u0628.com",
            BrowserUrl.normalize("\u0628\u064E\u200C\u0628.com"),
        )
        assertEquals(
            "https://\u0628\u200C\u064E\u0628.com",
            BrowserUrl.normalize("\u0628\u200C\u064E\u0628.com"),
        )
        assertEquals(
            "https://\u0628\u200C\u0640\u0628.com",
            BrowserUrl.normalize("\u0628\u200C\u0640\u0628.com"),
        )
        assertEquals(
            "https://\u0628\u200C\u200C\u0628.com",
            BrowserUrl.normalize("\u0628\u200C\u200C\u0628.com"),
        )
        assertEquals(
            "https://\u0628\u200C\u200D\u0628.com",
            BrowserUrl.normalize("\u0628\u200C\u200D\u0628.com"),
        )
        assertEquals(
            "https://\u0915\u094D\u200D\u0937.com",
            BrowserUrl.normalize("\u0915\u094D\u00AD\u200D\u0937.com"),
        )
        assertEquals(
            "https://\u0628\u200C\u0628\u200D\u0628.com",
            BrowserUrl.normalize("\u0628\u200C\u0628\u200D\u0628.com"),
        )
        assertEquals(
            "https://xn--ab-m1t.com",
            BrowserUrl.normalize("xn--ab-m1t.com"),
        )
    }

    @Test
    fun testIdeographicDescriptionHostIsSearchNotBrokenUrl() {
        // An ideographic description character (the ⿰–⿻
        // operators that describe how a character is built,
        // not characters a name is registered under) is
        // refused by the loader's name conversion outright,
        // however it is spelled: typed, scheme-relative,
        // explicit-scheme, credentials, percent-encoded, or
        // between the ideographs it would describe. The
        // vertical presentation form of the ideographic
        // full stop is refused the same way: it maps onto
        // the label separator itself, a dot the typed host
        // did not carry. Both search instead of loading a
        // URL that only fails at load.
        assertEquals(
            "https://duckduckgo.com/?q=a%E2%BF%B0b.de",
            BrowserUrl.normalize("a\u2FF0b.de"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=%2F%2Fa%E2%BF%B1b.de",
            BrowserUrl.normalize("//a\u2FF1b.de"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=https%3A%2F%2Fa%E2%BF%B2b.de%2F",
            BrowserUrl.normalize("https://a\u2FF2b.de/"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=user%40a%E2%BF%B3b.de%3A8080",
            BrowserUrl.normalize("user@a\u2FF3b.de:8080"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=a%E2%BF%B4b.de",
            BrowserUrl.normalize("a%E2%BF%B4b.de"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=%E6%BC%A2%E2%BF%B0%E5%AD%97.de",
            BrowserUrl.normalize("\u6F22\u2FF0\u5B57.de"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=example.%E2%BF%BB",
            BrowserUrl.normalize("example.\u2FFB"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=localhost%E2%BF%B0",
            BrowserUrl.normalize("localhost\u2FF0"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=a%EF%B8%92b.de",
            BrowserUrl.normalize("a\uFE12b.de"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=https%3A%2F%2Fexample%EF%B8%92com%2F",
            BrowserUrl.normalize("https://example\uFE12com/"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=example%EF%B8%92com",
            BrowserUrl.normalize("example%EF%B8%92com"),
        )
        // What the loader does resolve stays an address:
        // the ideographs themselves, and the ideographic
        // full stop typed as the label separator it is.
        assertEquals(
            "https://xn--p8s937b.de",
            BrowserUrl.normalize("\u6F22\u5B57.de"),
        )
        assertEquals(
            "https://a.b.de",
            BrowserUrl.normalize("a\u3002b.de"),
        )
        assertEquals(
            "https://example.com",
            BrowserUrl.normalize("example\u3002com"),
        )
    }

    @Test
    fun testDroppedHostCharacterIsNotPartOfTheName() {
        // A character the loader drops from a name outright
        // (soft hyphen, zero-width space, word joiner, BOM,
        // combining grapheme joiner, a variation selector, a
        // Mongolian free variation selector) is not part of
        // the name it resolves, however it is spelled: it
        // cannot hide a numeric ending the loader refuses,
        // a host of nothing but dropped characters is no
        // host, and the stored form is the name without it,
        // so the two spellings do not duplicate in history
        // or bookmarks and a dropped-spelling localhost
        // earns http as the plain spelling does.
        assertEquals(
            "https://duckduckgo.com/?q=example.123%C2%AD",
            BrowserUrl.normalize("example.123\u00AD"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=%2F%2Fexample.%E2%80%8B123",
            BrowserUrl.normalize("//example.\u200B123"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=https%3A%2F%2Fexample.1%EF%BB%BF23%2F",
            BrowserUrl.normalize("https://example.1\uFEFF23/"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=user%40example.08%CD%8F%3A8080",
            BrowserUrl.normalize("user@example.08\u034F:8080"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=example.123%C2%AD",
            BrowserUrl.normalize("example.123%C2%AD"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=https%3A%2F%2F%C2%AD%2F",
            BrowserUrl.normalize("https://\u00AD/"),
        )
        assertEquals(
            "https://example.com",
            BrowserUrl.normalize("example\u00AD.com"),
        )
        assertEquals(
            "https://example.com/",
            BrowserUrl.normalize("https://example.com.\u2060/"),
        )
        assertEquals(
            "https://xn--mnchen-3ya.de",
            BrowserUrl.normalize("m\u00FCnchen\uFE0F.de"),
        )
        assertEquals(
            "https://.de",
            BrowserUrl.normalize("\u180B.de"),
        )
        assertEquals(
            "http://localhost",
            BrowserUrl.normalize("local\u00ADhost"),
        )
        assertEquals(
            "http://localhost:8000",
            BrowserUrl.normalize("//localhost\u200B:8000"),
        )
        assertEquals(
            "http://sub.localhost",
            BrowserUrl.normalize("sub.local\u00ADhost"),
        )
        assertEquals(
            "http://127.0.0.1:8000",
            BrowserUrl.normalize("127.0.0.1\u00AD:8000"),
        )
        // The Mongolian hyphen is not dropped by the loader
        // — it is part of the name, punycoded with it — so
        // it neither vanishes from the stored form nor
        // hides what follows it: a mark after it is not a
        // leading mark, and a Hebrew label carrying it
        // breaks the bidi rule the dropped spelling hid.
        assertEquals(
            "https://example\u1806.com",
            BrowserUrl.normalize("example\u1806.com"),
        )
        assertEquals(
            "https://\u1806\u0301.de",
            BrowserUrl.normalize("\u1806\u0301.de"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=%D7%90%E1%A0%86.de",
            BrowserUrl.normalize("\u05D0\u1806.de"),
        )
    }

    @Test
    fun testLeadingAndTrailingC0ControlsAreStripped() {
        // The loader strips leading/trailing C0 controls and
        // spaces before parsing, so a pasted address carrying
        // them is that address, in every spelling — bare,
        // explicit scheme, scheme-relative, loopback — not a
        // search for the control characters, and a trailing
        // one is not path content to percent-encode.
        assertEquals(
            "https://example.com",
            BrowserUrl.normalize("\u0000example.com"),
        )
        assertEquals(
            "https://example.com",
            BrowserUrl.normalize("\u0001https://example.com"),
        )
        assertEquals(
            "https://example.com/page",
            BrowserUrl.normalize("https://example.com/page\u001F"),
        )
        assertEquals(
            "https://example.com",
            BrowserUrl.normalize("\u0000\u0001 example.com \u0002"),
        )
        assertEquals(
            "https://example.com",
            BrowserUrl.normalize("//example.com\u0003"),
        )
        assertEquals(
            "http://localhost:8000",
            BrowserUrl.normalize("\u0004localhost:8000"),
        )
        // A search phrase sheds them the same way, and
        // controls alone are blank input, not a search.
        assertEquals(
            "https://duckduckgo.com/?q=hello+world",
            BrowserUrl.normalize("\u0006hello world\u0007"),
        )
        assertNull(BrowserUrl.normalize("\u0001\u0002"))
        assertNull(BrowserUrl.normalize(" \u0001 "))
        // Inside the address a control is content or a
        // refusal, never stripped: encoded in the path,
        // a search in the host or the scheme token. DEL
        // is not a C0 control and is not stripped either.
        assertEquals(
            "https://example.com/a%01b",
            BrowserUrl.normalize("https://example.com/a\u0001b"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=exam%01ple.com",
            BrowserUrl.normalize("exam\u0001ple.com"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=ht%01tps%3A%2F%2Fexample.com",
            BrowserUrl.normalize("ht\u0001tps://example.com"),
        )
        assertEquals(
            "https://example.com/a%7F",
            BrowserUrl.normalize("https://example.com/a\u007F"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=%7Fexample.com",
            BrowserUrl.normalize("\u007Fexample.com"),
        )
    }

    @Test
    fun testLeadingAndTrailingUnicodeSpacesAreNotStripped() {
        // Only C0 controls and the ASCII space strip before
        // parsing. A Unicode space (no-break, em, ideographic)
        // at either end is not stripped by the loader: leading,
        // it refuses the address outright, so every spelling
        // searches instead of loading the clean address the
        // trim used to hand it; trailing in the path it is
        // content the loader percent-encodes, and trailing on
        // the host it is a refused host character.
        assertEquals(
            "https://duckduckgo.com/?q=%C2%A0example.com",
            BrowserUrl.normalize("\u00A0example.com"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=%E2%80%83https%3A%2F%2Fexample.com",
            BrowserUrl.normalize("\u2003https://example.com"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=%E3%80%80%2F%2Fexample.com",
            BrowserUrl.normalize("\u3000//example.com"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=%C2%A0localhost%3A8000",
            BrowserUrl.normalize("\u00A0localhost:8000"),
        )
        assertEquals(
            "https://example.com/page%C2%A0",
            BrowserUrl.normalize("https://example.com/page\u00A0"),
        )
        assertEquals(
            "https://example.com/page%E2%80%83",
            BrowserUrl.normalize("example.com/page\u2003"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=example.com%C2%A0",
            BrowserUrl.normalize("example.com\u00A0"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=https%3A%2F%2Fexample.com%E3%80%80",
            BrowserUrl.normalize("https://example.com\u3000"),
        )
        // A search phrase keeps them too, and a Unicode space
        // alone is a search, not blank input — only C0
        // controls and ASCII spaces shed to nothing.
        assertEquals(
            "https://duckduckgo.com/?q=%C2%A0hello+world",
            BrowserUrl.normalize("\u00A0hello world"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=hello+world%C2%A0",
            BrowserUrl.normalize("hello world\u00A0"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=%C2%A0",
            BrowserUrl.normalize("\u00A0"),
        )
    }

    @Test
    fun testDotlessHostWithPortZeroOrLongLeadingZerosLoads() {
        // Port 0 is a port the loader parses, and a port's
        // leading zeros are spelling, however many: the
        // value is judged, not the digit count. A dotless
        // host carrying either loads as its dotted and
        // explicit spellings already did, stored under the
        // one canonical port.
        assertEquals("https://myserver:0", BrowserUrl.normalize("myserver:0"))
        assertEquals("https://myserver:0/page", BrowserUrl.normalize("myserver:000000/page"))
        assertEquals("https://myserver:8080", BrowserUrl.normalize("myserver:00008080"))
        assertEquals("http://localhost:0", BrowserUrl.normalize("localhost:0"))
        assertEquals("http://localhost", BrowserUrl.normalize("localhost:00080"))
        assertEquals("http://[::1]:0", BrowserUrl.normalize("[::1]:0"))
        assertEquals("https://[2001:db8::1]:0", BrowserUrl.normalize("[2001:db8::1]:000000"))
        assertEquals("https://my_server:0", BrowserUrl.normalize("my_server:0"))
        assertEquals(
            "https://xn--mnchen-3ya:0",
            BrowserUrl.normalize("münchen:0"),
        )
        assertEquals("https://user@myserver:0", BrowserUrl.normalize("user@myserver:0"))
        assertEquals("https://myserver:0", BrowserUrl.normalize("//myserver:0"))
        assertEquals("http://localhost:0", BrowserUrl.normalize("//localhost:000000"))
        // The dotted and explicit spellings already loaded.
        assertEquals("https://example.com:0", BrowserUrl.normalize("example.com:000000"))
        assertEquals("https://myserver:0", BrowserUrl.normalize("https://myserver:0"))
        // Out of range stays a search, leading zeros or not,
        // and a numeric host is a time, not a server.
        assertEquals(
            "https://duckduckgo.com/?q=myserver%3A00065536",
            BrowserUrl.normalize("myserver:00065536"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=localhost%3A00099999",
            BrowserUrl.normalize("localhost:00099999"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=12%3A0",
            BrowserUrl.normalize("12:0"),
        )
    }

    @Test
    fun testOtherSpecialSchemesRepairSlashesAndDropDefaultPort() {
        // ftp, ws and wss are special schemes with an authority,
        // like http and https: the loader repairs their missing,
        // single, tripled or backslashed slashes the same way,
        // and an explicit scheme is intent even for a dotless
        // host. Only http/https were repaired, so ftp:example.com
        // searched and ftp:/example.com loaded the scheme token
        // as a host under https — the wrong page entirely.
        assertEquals("ftp://example.com/file", BrowserUrl.normalize("ftp:example.com/file"))
        assertEquals("ftp://example.com/file", BrowserUrl.normalize("ftp:/example.com/file"))
        assertEquals("ftp://example.com/file", BrowserUrl.normalize("ftp:///example.com/file"))
        assertEquals(
            "ftp://example.com/file",
            BrowserUrl.normalize("ftp:\\\\example.com\\file"),
        )
        assertEquals("ws://example.com/chat", BrowserUrl.normalize("ws:example.com/chat"))
        assertEquals("wss://example.com/chat", BrowserUrl.normalize("wss:/example.com/chat"))
        assertEquals(
            "ftp://example.com/File",
            BrowserUrl.normalize("FTP:EXAMPLE.COM/File"),
        )
        assertEquals("ftp://myserver/file", BrowserUrl.normalize("ftp:myserver/file"))
        assertEquals("ws://myserver:8080/chat", BrowserUrl.normalize("ws:myserver:8080/chat"))
        // No host after the scheme: still a search, not a broken load.
        assertEquals(
            "https://duckduckgo.com/?q=ftp%3A",
            BrowserUrl.normalize("ftp:"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=ws%3A",
            BrowserUrl.normalize("ws:"),
        )
        // An unloadable authority under a repaired scheme is a
        // search, exactly as under https.
        assertEquals(
            "https://duckduckgo.com/?q=ftp%3Aexample.com%3A99999%2Ffile",
            BrowserUrl.normalize("ftp:example.com:99999/file"),
        )
        // Each special scheme's own default port is no port, so
        // the spelling with it does not duplicate the page in
        // history or bookmarks; another scheme's port stays.
        assertEquals("ftp://example.com/file", BrowserUrl.normalize("ftp://example.com:21/file"))
        assertEquals("ftp://example.com/file", BrowserUrl.normalize("ftp://example.com:0021/file"))
        assertEquals("ws://example.com/chat", BrowserUrl.normalize("ws://example.com:80/chat"))
        assertEquals("wss://example.com/chat", BrowserUrl.normalize("wss://example.com:0443/chat"))
        assertEquals("ws://localhost/chat", BrowserUrl.normalize("ws://localhost:80/chat"))
        assertEquals(
            "ftp://user@example.com/file",
            BrowserUrl.normalize("ftp://user@example.com:21/file"),
        )
        assertEquals("ftp://example.com:80/file", BrowserUrl.normalize("ftp://example.com:80/file"))
        assertEquals("ws://example.com:443/chat", BrowserUrl.normalize("ws://example.com:443/chat"))
        assertEquals("wss://example.com:80/chat", BrowserUrl.normalize("wss://example.com:80/chat"))
    }

    @Test
    fun testRepairedSchemeAuthorityNeedNotStartWithALetter() {
        // The authority after a scheme typed without its slashes
        // need not start with a letter or digit: empty
        // credentials, an empty user with a password, a
        // percent-encoded host, an underscore or hyphen-edge
        // name, an empty first label and a symbol label are all
        // authorities the loader loads after the scheme, exactly
        // as after the proper slashes. Only a letter, digit or
        // bracket was repaired, so these wrapped in https and
        // loaded the scheme token as a host instead.
        assertEquals("https://example.com/", BrowserUrl.normalize("https:@example.com/"))
        assertEquals(
            "https://:pass@example.com/",
            BrowserUrl.normalize("https::pass@example.com/"),
        )
        assertEquals("https://example.com/", BrowserUrl.normalize("https:%65xample.com/"))
        assertEquals("https://_myserver/", BrowserUrl.normalize("https:_myserver/"))
        assertEquals("https://-example.com/", BrowserUrl.normalize("https:-example.com/"))
        assertEquals("https://.example.com/", BrowserUrl.normalize("https:.example.com/"))
        assertEquals("https://xn--n3h.de/", BrowserUrl.normalize("https:☃.de/"))
        assertEquals("ftp://example.com/file", BrowserUrl.normalize("ftp:@example.com/file"))
        assertEquals(
            "ws://localhost:8000/chat",
            BrowserUrl.normalize("ws:%6cocalhost:8000/chat"),
        )
        // No host after the scheme is still a search, however
        // the empty authority is spelled.
        assertEquals(
            "https://duckduckgo.com/?q=https%3A%3Fq%3D1",
            BrowserUrl.normalize("https:?q=1"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=https%3A%40%2F",
            BrowserUrl.normalize("https:@/"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=https%3A%3A8080%2F",
            BrowserUrl.normalize("https::8080/"),
        )
    }

    @Test
    fun testAboutBlankIsTheBlankPageNotASearch() {
        // The one opaque address the browser policy loads in
        // the WebView: typed in the address bar it is the
        // blank page, in its one stored form, not a search
        // for the text — and a finished blank page must not
        // record that search in history either. Case, the
        // usual surrounding trim, and a pasted tab/newline
        // (which the loader removes) are the same page.
        assertEquals("about:blank", BrowserUrl.normalize("about:blank"))
        assertEquals("about:blank", BrowserUrl.normalize("ABOUT:BLANK"))
        assertEquals("about:blank", BrowserUrl.normalize("  about:blank  "))
        assertEquals("about:blank", BrowserUrl.normalize("abo\tut:bla\nnk"))
        // Anything else about: is not the blank page the
        // policy loads, and stays a search, as does a
        // spaced-out spelling.
        assertEquals(
            "https://duckduckgo.com/?q=about%3Aconfig",
            BrowserUrl.normalize("about:config"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=about%3Ablank%23x",
            BrowserUrl.normalize("about:blank#x"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=about%3A+blank",
            BrowserUrl.normalize("about: blank"),
        )
    }

    @Test
    fun testColonTextWithoutPortStaysSearch() {
        assertEquals(
            "https://duckduckgo.com/?q=hello%3Aworld",
            BrowserUrl.normalize("hello:world"),
        )
        assertEquals(
            "https://duckduckgo.com/?q=myserver%3A99999",
            BrowserUrl.normalize("myserver:99999"),
        )
    }
}
