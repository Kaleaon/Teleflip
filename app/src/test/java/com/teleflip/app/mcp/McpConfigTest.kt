package com.teleflip.app.mcp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class McpConfigTest {
    @Test
    fun testNormalizeAddsHttpsWhenNoScheme() {
        assertEquals("https://example.com", McpConfig.normalizeServerUrl("example.com"))
    }

    @Test
    fun testNormalizeStripsTrailingSlash() {
        assertEquals("https://example.com", McpConfig.normalizeServerUrl("https://example.com/"))
    }

    @Test
    fun testNormalizeKeepsMcpPath() {
        assertEquals("https://example.com/mcp", McpConfig.normalizeServerUrl("https://example.com/mcp"))
        assertEquals("https://example.com/mcp", McpConfig.normalizeServerUrl("https://example.com/mcp/"))
    }

    @Test
    fun testNormalizeKeepsExplicitPort() {
        assertEquals("https://example.com:8443", McpConfig.normalizeServerUrl("example.com:8443"))
    }

    @Test
    fun testNormalizeStripsDefaultPort() {
        // The scheme's own port names the same server as no
        // port at all; keeping it stores one server under two
        // forms. The other scheme's port is a real choice and
        // stays, as does any non-default port.
        assertEquals("https://example.com", McpConfig.normalizeServerUrl("https://example.com:443"))
        assertEquals("https://example.com/mcp", McpConfig.normalizeServerUrl("https://example.com:443/mcp"))
        assertEquals("https://example.com", McpConfig.normalizeServerUrl("example.com:443"))
        assertEquals("http://localhost", McpConfig.normalizeServerUrl("http://localhost:80"))
        assertEquals("http://[::1]/mcp", McpConfig.normalizeServerUrl("http://[::1]:80/mcp"))
        assertEquals("https://example.com:80", McpConfig.normalizeServerUrl("https://example.com:80"))
        assertEquals("http://localhost:443", McpConfig.normalizeServerUrl("http://localhost:443"))
    }

    @Test
    fun testNormalizeRejectsOtherPaths() {
        assertNull(McpConfig.normalizeServerUrl("https://example.com/foo"))
        assertNull(McpConfig.normalizeServerUrl("https://example.com/mcp/extra"))
    }

    @Test
    fun testNormalizeRejectsQueryAndFragment() {
        assertNull(McpConfig.normalizeServerUrl("https://example.com?x=1"))
        assertNull(McpConfig.normalizeServerUrl("https://example.com#frag"))
    }

    @Test
    fun testNormalizeRejectsBlankAndBadScheme() {
        assertNull(McpConfig.normalizeServerUrl(""))
        assertNull(McpConfig.normalizeServerUrl("   "))
        assertNull(McpConfig.normalizeServerUrl("ftp://example.com"))
        assertNull(McpConfig.normalizeServerUrl("not a url at all"))
    }

    @Test
    fun testNormalizeAllowsHttpOnLocalHosts() {
        assertEquals("http://localhost:8000", McpConfig.normalizeServerUrl("http://localhost:8000"))
        assertEquals("http://10.0.0.5:8000", McpConfig.normalizeServerUrl("http://10.0.0.5:8000"))
        assertEquals("http://192.168.1.2", McpConfig.normalizeServerUrl("http://192.168.1.2"))
    }

    @Test
    fun testNormalizeRejectsHttpOnPublicHost() {
        assertNull(McpConfig.normalizeServerUrl("http://example.com"))
        // A subdomain of localhost is not localhost: the
        // platform resolver is not bound to answer it with
        // loopback, so the name can go to configured DNS and
        // plaintext http there could carry the bearer token
        // off-device. Only the bare name qualifies.
        assertNull(McpConfig.normalizeServerUrl("http://foo.localhost:8000"))
        assertNull(McpConfig.normalizeServerUrl("http://a.b.localhost:8000"))
    }

    @Test
    fun testNormalizeRejectsHttpOnPrivatePrefixHostnames() {
        // Public hostnames that merely start with a private-range
        // prefix must not qualify for plaintext HTTP.
        assertNull(McpConfig.normalizeServerUrl("http://10.evil.example"))
        assertNull(McpConfig.normalizeServerUrl("http://192.168.evil.example"))
        assertNull(McpConfig.normalizeServerUrl("http://10.0.0.5.evil.example"))
    }

    @Test
    fun testNormalizeRejectsHttpOnMalformedPrivateAddresses() {
        assertNull(McpConfig.normalizeServerUrl("http://10.0.0.256"))
        assertNull(McpConfig.normalizeServerUrl("http://10.0.0"))
        assertNull(McpConfig.normalizeServerUrl("http://010.0.0.1"))
        assertNull(McpConfig.normalizeServerUrl("http://192.168.1"))
    }

    @Test
    fun testNormalizeAllowsHttpOn172PrivateRange() {
        // 172.16.0.0/12 is the third RFC 1918 private range,
        // beside 10/8 and 192.168/16: a dev server on that LAN
        // range must qualify for http like the other two, while
        // the public addresses either side of it must not.
        assertEquals("http://172.16.0.5:8000", McpConfig.normalizeServerUrl("http://172.16.0.5:8000"))
        assertEquals("http://172.31.255.1:8000", McpConfig.normalizeServerUrl("http://172.31.255.1:8000"))
        assertNull(McpConfig.normalizeServerUrl("http://172.15.0.5:8000"))
        assertNull(McpConfig.normalizeServerUrl("http://172.32.0.5:8000"))
    }

    @Test
    fun testNormalizeAllowsHttpsOnPrivatePrefixHostnames() {
        assertEquals("https://10.evil.example", McpConfig.normalizeServerUrl("https://10.evil.example"))
    }

    @Test
    fun testNormalizeRejectsUserinfo() {
        // Userinfo was silently dropped when the URL was rebuilt,
        // so credentials typed into the address vanished and calls
        // went out unauthenticated; reject instead of dropping.
        assertNull(McpConfig.normalizeServerUrl("https://user:pass@example.com"))
        assertNull(McpConfig.normalizeServerUrl("https://user@example.com"))
        assertNull(McpConfig.normalizeServerUrl("https://@example.com"))
        assertNull(McpConfig.normalizeServerUrl("http://user@localhost:8000"))
    }

    @Test
    fun testNormalizeRejectsOutOfRangePort() {
        assertNull(McpConfig.normalizeServerUrl("https://example.com:0"))
        assertNull(McpConfig.normalizeServerUrl("https://example.com:65536"))
        assertNull(McpConfig.normalizeServerUrl("https://example.com:99999"))
        assertEquals("https://example.com:65535", McpConfig.normalizeServerUrl("https://example.com:65535"))
        assertEquals("https://example.com:1", McpConfig.normalizeServerUrl("https://example.com:1"))
    }

    @Test
    fun testNormalizeAllowsHttpOnLoopbackLiterals() {
        assertEquals("http://127.0.0.1:8000", McpConfig.normalizeServerUrl("http://127.0.0.1:8000"))
        assertEquals("http://127.0.0.2:8000", McpConfig.normalizeServerUrl("http://127.0.0.2:8000"))
        assertEquals("http://[::1]:8000", McpConfig.normalizeServerUrl("http://[::1]:8000"))
        assertEquals("https://[2001:db8::1]:8443/mcp", McpConfig.normalizeServerUrl("https://[2001:db8::1]:8443/mcp"))
        assertNull(McpConfig.normalizeServerUrl("http://[2001:db8::1]:8000"))
    }

    @Test
    fun testNormalizeAllowsHttpOnUnspecifiedThisHostForms() {
        // 0.0.0.0/8 is "this host on this network" and [::]
        // is the unspecified address: a dev server log line
        // ("listening on 0.0.0.0:8000") is exactly what gets
        // typed into the address field. As IP literals they
        // can only reach this device or fail — never a
        // remote host — so http there is as safe as
        // loopback, while the public address either side
        // of the range stays refused.
        assertEquals("http://0.0.0.0:8000", McpConfig.normalizeServerUrl("http://0.0.0.0:8000"))
        assertEquals("http://0.1.2.3:8000", McpConfig.normalizeServerUrl("http://0.1.2.3:8000"))
        assertEquals("http://[::]:8000", McpConfig.normalizeServerUrl("http://[::]:8000"))
        assertEquals(
            "http://[::ffff:0.0.0.0]:8000",
            McpConfig.normalizeServerUrl("http://[::ffff:0.0.0.0]:8000"),
        )
        assertNull(McpConfig.normalizeServerUrl("http://1.0.0.0:8000"))
        assertNull(McpConfig.normalizeServerUrl("http://[::2]:8000"))
    }

    @Test
    fun testNormalizeAllowsHttpOnIpv6LocalForms() {
        // fc00::/7 is IPv6's private range (the RFC 1918
        // counterpart), and an IPv4-mapped literal carries the
        // IPv4 judgement of the address inside it; both are
        // LAN dev-server forms and must qualify for http.
        assertEquals("http://[fd00::1]:8000", McpConfig.normalizeServerUrl("http://[fd00::1]:8000"))
        assertEquals("http://[fc00::1]:8000", McpConfig.normalizeServerUrl("http://[fc00::1]:8000"))
        assertEquals("http://[fdff:ffff::1]:8000", McpConfig.normalizeServerUrl("http://[fdff:ffff::1]:8000"))
        assertEquals("http://[::ffff:127.0.0.1]:8000", McpConfig.normalizeServerUrl("http://[::ffff:127.0.0.1]:8000"))
        assertEquals("http://[::ffff:192.168.1.2]:8000", McpConfig.normalizeServerUrl("http://[::ffff:192.168.1.2]:8000"))
        assertEquals("http://[::ffff:10.0.0.5]:8000", McpConfig.normalizeServerUrl("http://[::ffff:10.0.0.5]:8000"))
        assertEquals("http://[::ffff:172.31.0.5]:8000", McpConfig.normalizeServerUrl("http://[::ffff:172.31.0.5]:8000"))
        assertEquals("http://[::ffff:7f00:1]:8000", McpConfig.normalizeServerUrl("http://[::ffff:7f00:1]:8000"))
        assertEquals(
            "http://[0:0:0:0:0:ffff:127.0.0.1]:8000",
            McpConfig.normalizeServerUrl("http://[0:0:0:0:0:ffff:127.0.0.1]:8000"),
        )
        // Expanded loopback with leading zeros is still ::1.
        assertEquals(
            "http://[0000:0000:0000:0000:0000:0000:0000:0001]:8000",
            McpConfig.normalizeServerUrl("http://[0000:0000:0000:0000:0000:0000:0000:0001]:8000"),
        )
    }

    @Test
    fun testNormalizeRejectsHttpOnIpv6PublicForms() {
        // Either side of fc00::/7, link-local, and multicast
        // are not private; a mapped literal wrapping a public
        // or link-local IPv4 address is not local either.
        assertNull(McpConfig.normalizeServerUrl("http://[fbff::1]:8000"))
        assertNull(McpConfig.normalizeServerUrl("http://[fe00::1]:8000"))
        assertNull(McpConfig.normalizeServerUrl("http://[fe80::1]:8000"))
        assertNull(McpConfig.normalizeServerUrl("http://[ff02::1]:8000"))
        assertNull(McpConfig.normalizeServerUrl("http://[::ffff:8.8.8.8]:8000"))
        assertNull(McpConfig.normalizeServerUrl("http://[::ffff:172.32.0.5]:8000"))
        assertNull(McpConfig.normalizeServerUrl("http://[::ffff:169.254.1.1]:8000"))
    }

    @Test
    fun testNormalizeCanonicalisesTrailingDotHost() {
        // A trailing dot is the same host (fully-qualified form):
        // localhost. must qualify for http like localhost, and the
        // stored address drops the dot so one server has one form.
        assertEquals("http://localhost:8000", McpConfig.normalizeServerUrl("http://localhost.:8000"))
        assertEquals("https://example.com/mcp", McpConfig.normalizeServerUrl("https://example.com./mcp"))
    }

    @Test
    fun testNormalizeRejectsEmptyPortAndOverlongHost() {
        // A bare colon promises a port that is not there; it was
        // silently dropped. A label over 63 chars (or a host over
        // 253) can never resolve, so it must fail at save time,
        // not at first connect.
        assertNull(McpConfig.normalizeServerUrl("https://example.com:"))
        assertNull(McpConfig.normalizeServerUrl("https://example.com:/mcp"))
        assertNull(McpConfig.normalizeServerUrl("https://" + "a".repeat(64) + ".example"))
        assertEquals(
            "https://" + "a".repeat(63) + ".example",
            McpConfig.normalizeServerUrl("https://" + "a".repeat(63) + ".example"),
        )
        val longHost = List(5) { "a".repeat(63) }.joinToString(".")
        assertNull(McpConfig.normalizeServerUrl("https://$longHost"))
    }

    @Test
    fun testNormalizeRejectsIpv6ZoneSuffix() {
        // A zone suffix names an interface on the machine the
        // address was copied from (%25eth0, %25wlan0); it is
        // stored verbatim today and the client's URL connection
        // cannot use it, so the address saves and only fails at
        // first connect. Reject it at save time like the other
        // unconnectable shapes; the plain literal still works.
        assertNull(McpConfig.normalizeServerUrl("http://[fd00::1%25eth0]:8000"))
        assertNull(McpConfig.normalizeServerUrl("http://[::1%25lo]:8000"))
        assertNull(McpConfig.normalizeServerUrl("https://[2001:db8::1%25eth0]:8443"))
        assertNull(McpConfig.normalizeServerUrl("https://[fe80::1%25wlan0]:8443"))
        assertEquals("http://[fd00::1]:8000", McpConfig.normalizeServerUrl("http://[fd00::1]:8000"))
    }

    @Test
    fun testNormalizeConvertsUnicodeHostToPunycode() {
        // A unicode (IDN) host parsed with host=null and was
        // refused at save time, though the same server typed
        // in punycode worked. Convert it to the A-label form
        // the resolver needs and store that, so one server
        // has one stored form however it was typed.
        assertEquals(
            "https://xn--mnchen-3ya.example/mcp",
            McpConfig.normalizeServerUrl("https://münchen.example/mcp"),
        )
        assertEquals(
            "https://xn--bcher-kva.example:8443",
            McpConfig.normalizeServerUrl("bücher.example:8443"),
        )
        assertEquals(
            "https://xn--mnchen-3ya.example",
            McpConfig.normalizeServerUrl("https://MÜNCHEN.example."),
        )
        // The punycode form itself is unchanged, and a
        // unicode host still gets no plaintext http.
        assertEquals(
            "https://xn--mnchen-3ya.example",
            McpConfig.normalizeServerUrl("https://xn--mnchen-3ya.example"),
        )
        assertNull(McpConfig.normalizeServerUrl("http://münchen.example:8000"))
    }

    @Test
    fun testNormalizeRejectsTransitionalDeviationHost() {
        // java.net.IDN is IDNA2003-transitional: it maps
        // ß to "ss" and drops ZWJ/ZWNJ, where the modern
        // (UTS46 non-transitional) name is a different
        // punycode label. Converting those would silently
        // point the client — bearer token included — at a
        // different host than the one typed, so refuse
        // them at save time; the punycode form still works.
        assertNull(McpConfig.normalizeServerUrl("https://faß.example"))
        assertNull(McpConfig.normalizeServerUrl("https://ς.example"))
        assertNull(McpConfig.normalizeServerUrl("https://a\u200Db.example"))
        assertNull(McpConfig.normalizeServerUrl("https://a\u200Cb.example"))
    }

    @Test
    fun testNormalizeRejectsIdnaIgnoredCharactersInUnicodeHost() {
        // java.net.IDN is IDNA2003: beside the transitional
        // mappings, it silently drops the ignored characters
        // (soft hyphen, Mongolian hyphen, zero-width space,
        // word joiner, BOM, the variation selectors, the
        // Mongolian free variation selectors, and the
        // combining grapheme joiner) wherever they sit in a
        // label, so a host typed with one stored as a
        // different host than the one typed — bearer token
        // included, and a "localhost" carrying one even
        // earned plaintext http. The modern name rules
        // refuse those characters outright, so refuse them
        // at save time too; the plain name they would
        // collapse to still works typed plainly.
        assertNull(McpConfig.normalizeServerUrl("https://\u00ADexample.com"))
        assertNull(McpConfig.normalizeServerUrl("https://exa\u00ADmple.com"))
        assertNull(McpConfig.normalizeServerUrl("https://example\u1806.com"))
        assertNull(McpConfig.normalizeServerUrl("https://example\u200B.com"))
        assertNull(McpConfig.normalizeServerUrl("https://example\u2060.com"))
        assertNull(McpConfig.normalizeServerUrl("https://\uFEFFexample.com"))
        assertNull(McpConfig.normalizeServerUrl("https://münchen\u200B.example"))
        assertNull(McpConfig.normalizeServerUrl("https://example\uFE00.com"))
        assertNull(McpConfig.normalizeServerUrl("https://münchen\uFE0F.example"))
        assertNull(McpConfig.normalizeServerUrl("https://example\u034F.com"))
        assertNull(McpConfig.normalizeServerUrl("http://localhost\uFE0F:8000"))
        assertNull(McpConfig.normalizeServerUrl("http://localhos\u034Ft:8000"))
        // The Mongolian free variation selectors are dropped
        // the same way: a typed name carrying one collapsed
        // onto the plain name, localhost included. Their
        // punycode spelling names the selector itself, so
        // that form still works.
        assertNull(McpConfig.normalizeServerUrl("https://example\u180B.com"))
        assertNull(McpConfig.normalizeServerUrl("https://exa\u180Cmple.com"))
        assertNull(McpConfig.normalizeServerUrl("https://münchen\u180D.example"))
        assertNull(McpConfig.normalizeServerUrl("http://localhost\u180B:8000"))
        assertEquals(
            "https://xn--ab-w0o.example",
            McpConfig.normalizeServerUrl("https://xn--ab-w0o.example"),
        )
        assertEquals("https://example.com", McpConfig.normalizeServerUrl("https://example.com"))
    }

    @Test
    fun testNormalizeRejectsCompatibilityMappedUnicodeHost() {
        // java.net.IDN nameprep also applies compatibility
        // mapping: fullwidth letters, circled letters,
        // superscripts, ligatures, and fullwidth dots
        // collapse onto plain ASCII, so a host typed with
        // them stored as a different host than the one
        // typed — a fullwidth "localhost" even earned
        // plaintext http. Refuse a host whose compatibility
        // form differs from its canonical form (the
        // ideographic full stop maps to a label dot
        // without either form showing it, so it is named
        // too); a genuinely unicode name, composed or
        // decomposed, still converts.
        assertNull(McpConfig.normalizeServerUrl("https://\uFF45\uFF58\uFF41\uFF4D\uFF50\uFF4C\uFF45.com"))
        assertNull(McpConfig.normalizeServerUrl("https://\u24D4xample.com"))
        assertNull(McpConfig.normalizeServerUrl("https://\u00B2.example"))
        assertNull(McpConfig.normalizeServerUrl("https://\uFB00.example"))
        assertNull(McpConfig.normalizeServerUrl("https://example\uFF0Ecom"))
        assertNull(McpConfig.normalizeServerUrl("https://example\u3002com"))
        assertNull(McpConfig.normalizeServerUrl("https://m\u00FCnchen\u3002example"))
        assertNull(
            McpConfig.normalizeServerUrl(
                "http://\uFF4C\uFF4F\uFF43\uFF41\uFF4C\uFF48\uFF4F\uFF53\uFF54:8000",
            ),
        )
        assertEquals(
            "https://xn--mnchen-3ya.example",
            McpConfig.normalizeServerUrl("https://m\u00FCnchen.example"),
        )
        assertEquals(
            "https://xn--xample-9ua.example",
            McpConfig.normalizeServerUrl("https://e\u0301xample.example"),
        )
        // The punycode spellings decode canonically, so
        // only judging the decoded name catches them: a
        // label decoding to fullwidth letters, a circled
        // letter, a superscript, a ligature, an Arabic
        // presentation form, halfwidth katakana, or a
        // fullwidth/ideographic dot is not a name any
        // registrar takes, in any spelling.
        assertNull(McpConfig.normalizeServerUrl("https://xn--mi7chab1aes7c.com"))
        assertNull(McpConfig.normalizeServerUrl("https://xn--xample-9e7c.com"))
        assertNull(McpConfig.normalizeServerUrl("https://xn--pba.example"))
        assertNull(McpConfig.normalizeServerUrl("https://xn--im6c.example"))
        assertNull(McpConfig.normalizeServerUrl("https://xn--mg7c.example"))
        assertNull(McpConfig.normalizeServerUrl("https://xn--4j7c.example"))
        assertNull(McpConfig.normalizeServerUrl("https://xn--examplecom-7f99c.example"))
        assertNull(McpConfig.normalizeServerUrl("https://xn--examplecom-th3i.example"))
        assertEquals(
            "https://xn--xample-9ua.example",
            McpConfig.normalizeServerUrl("https://xn--xample-9ua.example"),
        )
        // A decoded name that is not in NFC is not an
        // A-label either: the decomposed spelling, a
        // canonical singleton (Kelvin sign, Ohm sign,
        // Angstrom sign), or decomposed Hangul jamo each
        // encode a second punycode label for a name whose
        // registered label is the NFC one, so the
        // non-canonical spelling can never resolve. The
        // typed spellings still convert to the NFC label.
        assertNull(McpConfig.normalizeServerUrl("https://xn--example-tge.example"))
        assertNull(McpConfig.normalizeServerUrl("https://xn--example-lv8c.example"))
        assertNull(McpConfig.normalizeServerUrl("https://xn--example-vu8c.example"))
        assertNull(McpConfig.normalizeServerUrl("https://xn--example-tv8c.example"))
        assertNull(McpConfig.normalizeServerUrl("https://xn--example-ru1a74b.example"))
        assertEquals(
            "https://xn--example-prf.example",
            McpConfig.normalizeServerUrl("https://xn--example-prf.example"),
        )
        assertEquals(
            "https://xn--example-hz00a.example",
            McpConfig.normalizeServerUrl("https://xn--example-hz00a.example"),
        )
    }

    @Test
    fun testNormalizeRejectsAmbiguousNumericIpv4Spellings() {
        // A host made only of numbers that is not a plain
        // dotted quad — one big integer, a hex form, or a
        // leading-zero octet — means different addresses to
        // different resolvers (0177 is 127 in octal, 177 in
        // decimal), and some read it as a DNS name instead.
        // It saved today and only failed, or landed on the
        // wrong host, at first connect; reject it at save
        // time. The plain dotted quad and numeric labels
        // under a real name still work.
        assertNull(McpConfig.normalizeServerUrl("https://2130706433:8443"))
        assertNull(McpConfig.normalizeServerUrl("https://4294967295"))
        assertNull(McpConfig.normalizeServerUrl("https://0"))
        assertNull(McpConfig.normalizeServerUrl("https://0x7f000001:8443"))
        assertNull(McpConfig.normalizeServerUrl("https://0X7F000001"))
        assertNull(McpConfig.normalizeServerUrl("https://0177.0.0.1:8443"))
        assertNull(McpConfig.normalizeServerUrl("https://1.2.3.04"))
        assertNull(McpConfig.normalizeServerUrl("https://00.0.0.0"))
        assertEquals("https://127.0.0.1:8443", McpConfig.normalizeServerUrl("https://127.0.0.1:8443"))
        assertEquals("https://123.example.com", McpConfig.normalizeServerUrl("https://123.example.com"))
        assertEquals("https://0x7f.example.com", McpConfig.normalizeServerUrl("https://0x7f.example.com"))
    }

    @Test
    fun testNormalizeRejectsHyphenEdgeHostLabels() {
        // A DNS label may not begin or end with a hyphen
        // (RFC 1035 preferred name syntax, kept by every
        // registrar and resolver): -example.com and
        // example-.com can never be registered or resolved,
        // so they saved today and only failed at first
        // connect. Reject them at save time, in any label
        // position; an internal hyphen is the ordinary
        // case and keeps working, punycode included.
        assertNull(McpConfig.normalizeServerUrl("https://-example.com"))
        assertNull(McpConfig.normalizeServerUrl("https://example-.com"))
        assertNull(McpConfig.normalizeServerUrl("https://mcp.-example.com:8443"))
        assertNull(McpConfig.normalizeServerUrl("https://mcp.example-.com"))
        assertNull(McpConfig.normalizeServerUrl("https://-.example.com"))
        assertNull(McpConfig.normalizeServerUrl("http://-localhost:8000"))
        // A unicode label slips past URI's ASCII judgement:
        // IDN converts -münchen to a punycode label URI
        // accepts, so the same unregistrable name saved in
        // unicode (and in its punycode spelling) while the
        // ASCII form refused.
        assertNull(McpConfig.normalizeServerUrl("https://-münchen.example"))
        assertNull(McpConfig.normalizeServerUrl("https://münchen-.example"))
        assertNull(McpConfig.normalizeServerUrl("https://mcp.-bücher.example:8443"))
        assertNull(McpConfig.normalizeServerUrl("https://xn---mnchen-o2a.example"))
        assertNull(McpConfig.normalizeServerUrl("https://xn--mnchen--n2a.example"))
        assertEquals(
            "https://my-mcp.example-host.com",
            McpConfig.normalizeServerUrl("https://my-mcp.example-host.com"),
        )
        assertEquals(
            "https://xn--mnchen-3ya.example",
            McpConfig.normalizeServerUrl("https://xn--mnchen-3ya.example"),
        )
    }

    @Test
    fun testNormalizeRejectsLeadingCombiningMarkLabels() {
        // A label may not begin with a combining mark
        // (IDNA2008 / UTS46): there is no base character
        // for it to combine with, so no registrar takes
        // the name. java.net.IDN (IDNA2003) converts it
        // anyway, and its punycode spelling decodes
        // canonically, so both forms saved and only
        // failed at first connect. A mark after a base
        // character is the ordinary decomposed accent
        // and keeps working.
        assertNull(McpConfig.normalizeServerUrl("https://\u0301example.com"))
        assertNull(McpConfig.normalizeServerUrl("https://mcp.\u0301bücher.example:8443"))
        assertNull(McpConfig.normalizeServerUrl("https://xn--example-sge.com"))
        assertEquals(
            "https://xn--xample-9ua.example",
            McpConfig.normalizeServerUrl("https://e\u0301xample.example"),
        )
    }

    @Test
    fun testNormalizeRejectsInvalidPunycodeLabels() {
        // An xn-- label is a promise that the rest is the
        // punycode encoding of a unicode name. xn--a decodes
        // to a lone control character and xn--abc- to plain
        // ASCII: no resolver can ever resolve either, so
        // they saved today and only failed at first
        // connect. Reject a label that does not decode, or
        // whose decoded name re-encodes to a different
        // label, at save time. Real A-labels keep working,
        // including xn--fa-hia: ß is the transitional-
        // deviation character the unicode path refuses, so
        // its punycode form is the only way to name that
        // server and must not be judged by a round trip
        // through the platform IDN conversion.
        assertNull(McpConfig.normalizeServerUrl("https://xn--a.example"))
        assertNull(McpConfig.normalizeServerUrl("https://xn--abc-.example"))
        assertNull(McpConfig.normalizeServerUrl("https://xn--.example"))
        assertNull(McpConfig.normalizeServerUrl("https://mcp.xn--a.example:8443"))
        assertEquals(
            "https://xn--bcher-kva.example",
            McpConfig.normalizeServerUrl("https://xn--bcher-kva.example"),
        )
        assertEquals(
            "https://xn--fa-hia.example",
            McpConfig.normalizeServerUrl("https://xn--fa-hia.example"),
        )
        assertEquals(
            "https://xn--n3h.example",
            McpConfig.normalizeServerUrl("https://xn--n3h.example"),
        )
    }

    @Test
    fun testNormalizeRejectsNonCanonicalEmbeddedIpv4Tail() {
        // The dotted tail of an IPv6 literal is an IPv4
        // address and carries the same ambiguity as the
        // plain form: a leading-zero octet (0177 is 127 in
        // octal, 177 in decimal) means different addresses
        // to different resolvers. The plain host was judged
        // already; the embedded form slipped past because
        // colon hosts skip the DNS shape checks, so it
        // saved today and could land on a different host
        // than the one typed, bearer token included. The
        // canonical tail keeps working, mapped or not, and
        // http still judges the address inside it.
        assertNull(McpConfig.normalizeServerUrl("https://[::ffff:0177.0.0.1]"))
        assertNull(McpConfig.normalizeServerUrl("https://[::ffff:127.00.0.1]"))
        assertNull(McpConfig.normalizeServerUrl("https://[::ffff:127.0.0.01]"))
        assertNull(McpConfig.normalizeServerUrl("https://[64:ff9b::010.0.0.1]"))
        assertNull(McpConfig.normalizeServerUrl("https://[::ffff:0.0.0.00]"))
        assertNull(McpConfig.normalizeServerUrl("http://[::ffff:0177.0.0.1]:8000"))
        // Already refused by URI parsing; pinned so the
        // embedded judgement keeps refusing them too.
        assertNull(McpConfig.normalizeServerUrl("https://[::ffff:256.0.0.1]"))
        assertNull(McpConfig.normalizeServerUrl("https://[::ffff:127.1]"))
        assertEquals(
            "https://[::ffff:127.0.0.1]",
            McpConfig.normalizeServerUrl("https://[::ffff:127.0.0.1]"),
        )
        assertEquals(
            "https://[::ffff:8.8.8.8]:8443",
            McpConfig.normalizeServerUrl("https://[::ffff:8.8.8.8]:8443"),
        )
        assertEquals(
            "https://[64:ff9b::8.8.8.8]",
            McpConfig.normalizeServerUrl("https://[64:ff9b::8.8.8.8]"),
        )
        assertEquals(
            "http://[::ffff:127.0.0.1]:8000",
            McpConfig.normalizeServerUrl("http://[::ffff:127.0.0.1]:8000"),
        )
    }

    @Test
    fun testNormalizeRejectsFakeALabelHyphens() {
        // Hyphens in the third and fourth positions are
        // reserved for the xn-- A-label prefix: a label
        // carrying them without that prefix (ab--cd) is a
        // fake A-label no registrar takes and strict
        // resolvers refuse, yet it saved as a plain name.
        // The unicode spelling and the punycode spelling
        // of a name carrying them are the same name, so
        // all three spellings refuse; hyphens anywhere
        // else, and a real xn-- A-label, keep working.
        assertNull(McpConfig.normalizeServerUrl("https://ab--cd.example"))
        assertNull(McpConfig.normalizeServerUrl("https://example.ab--cd"))
        assertNull(McpConfig.normalizeServerUrl("https://ab--\u00E9.example"))
        assertNull(McpConfig.normalizeServerUrl("https://xn--ab---epa.example"))
        assertEquals(
            "https://a--b.example",
            McpConfig.normalizeServerUrl("https://a--b.example"),
        )
        assertEquals(
            "https://abc--d.example",
            McpConfig.normalizeServerUrl("https://abc--d.example"),
        )
        assertEquals(
            "https://ab-cd.example",
            McpConfig.normalizeServerUrl("https://ab-cd.example"),
        )
        assertEquals(
            "https://xn--fa-hia.example",
            McpConfig.normalizeServerUrl("https://xn--fa-hia.example"),
        )
        assertNull(McpConfig.normalizeServerUrl("https://xn--\u00E9.example"))
    }

    @Test
    fun testNormalizeRejectsHangulFillerHosts() {
        // The Hangul fillers U+115F and U+1160 are
        // IDNA2008-disallowed: they are placeholders for a
        // missing initial/medial jamo, not name characters
        // any registrar takes. The platform conversion
        // punycodes them anyway, and their punycode
        // spellings decode canonically, so every spelling
        // saved and only failed at connect. A real Hangul
        // syllable keeps working in both spellings.
        assertNull(McpConfig.normalizeServerUrl("https://\u115Fexample.example"))
        assertNull(McpConfig.normalizeServerUrl("https://exam\u1160ple.example"))
        assertNull(McpConfig.normalizeServerUrl("https://xn--example-hh2a.example"))
        assertNull(McpConfig.normalizeServerUrl("https://xn--example-th2a.example"))
        assertEquals(
            "https://xn--o39a.example",
            McpConfig.normalizeServerUrl("https://\uAC00.example"),
        )
        assertEquals(
            "https://xn--o39a.example",
            McpConfig.normalizeServerUrl("https://xn--o39a.example"),
        )
    }

    @Test
    fun testNormalizeRejectsContextJHostLabels() {
        // Three CONTEXTJ punctuation marks are only name
        // characters in context: the middle dot U+00B7 only
        // between two l's (Catalan l\u00B7l), the katakana
        // middle dot U+30FB only in a label carrying a
        // Japanese-script character, and the Greek lower
        // numeral sign U+0375 only before a Greek letter.
        // The platform conversion punycodes all three
        // context-free and their punycode spellings decode
        // canonically, so every spelling saved and only
        // failed at connect. In-context names keep working
        // in both spellings.
        assertNull(McpConfig.normalizeServerUrl("https://a\u00B7b.example"))
        assertNull(McpConfig.normalizeServerUrl("https://l\u00B7a.example"))
        assertNull(McpConfig.normalizeServerUrl("https://xn--ab-0ea.example"))
        assertNull(McpConfig.normalizeServerUrl("https://a\u30FBb.example"))
        assertNull(McpConfig.normalizeServerUrl("https://xn--ab-3n4a.example"))
        assertNull(McpConfig.normalizeServerUrl("https://a\u0375b.example"))
        assertNull(McpConfig.normalizeServerUrl("https://\u0375a.example"))
        assertNull(McpConfig.normalizeServerUrl("https://xn--ab-63b.example"))
        assertEquals(
            "https://xn--ll-0ea.example",
            McpConfig.normalizeServerUrl("https://l\u00B7l.example"),
        )
        assertEquals(
            "https://xn--ll-0ea.example",
            McpConfig.normalizeServerUrl("https://xn--ll-0ea.example"),
        )
        assertEquals(
            "https://xn--l8je26c.example",
            McpConfig.normalizeServerUrl("https://\u3042\u30FB\u3044.example"),
        )
        assertEquals(
            "https://xn--l8je26c.example",
            McpConfig.normalizeServerUrl("https://xn--l8je26c.example"),
        )
        assertEquals(
            "https://xn--wva4j.example",
            McpConfig.normalizeServerUrl("https://\u0375\u03B1.example"),
        )
        assertEquals(
            "https://xn--wva4j.example",
            McpConfig.normalizeServerUrl("https://xn--wva4j.example"),
        )
        // The Hebrew geresh U+05F3 and gershayim U+05F4 are
        // name characters only after a Hebrew character,
        // and a label may not mix Arabic-Indic digits
        // U+0660..U+0669 with Extended Arabic-Indic digits
        // U+06F0..U+06F9 (RFC 5892 Appendix A). The platform
        // conversion refuses a typed geresh after Latin
        // letters but punycodes the mixed digits, and both
        // punycode spellings decode canonically, so those
        // saved and only failed at connect. In-context
        // names keep working in both spellings.
        assertNull(McpConfig.normalizeServerUrl("https://xn--ab-vod.example"))
        assertNull(McpConfig.normalizeServerUrl("https://xn--a-zjc.example"))
        assertNull(McpConfig.normalizeServerUrl("https://xn--ab-yod.example"))
        assertNull(McpConfig.normalizeServerUrl("https://a\u0661\u06F1.example"))
        assertNull(McpConfig.normalizeServerUrl("https://xn--a-bqc64b.example"))
        assertEquals(
            "https://xn--4db4e.example",
            McpConfig.normalizeServerUrl("https://\u05D0\u05F3.example"),
        )
        assertEquals(
            "https://xn--4db4e.example",
            McpConfig.normalizeServerUrl("https://xn--4db4e.example"),
        )
        assertEquals(
            "https://xn--4db6e.example",
            McpConfig.normalizeServerUrl("https://xn--4db6e.example"),
        )
        assertEquals(
            "https://xn--a-jyc.example",
            McpConfig.normalizeServerUrl("https://a\u06F1.example"),
        )
        // The joiners are CONTEXTJ too: ZWJ U+200D only
        // after a virama, ZWNJ U+200C only after a virama
        // or between Arabic-script letters. The typed
        // spellings already refuse (the platform
        // conversion drops both), but their punycode
        // spellings decode canonically, so an
        // out-of-context joiner saved and only failed at
        // connect. In-context names keep working in
        // punycode, the only spelling that can name them.
        assertNull(McpConfig.normalizeServerUrl("https://xn--ab-m1t.example"))
        assertNull(McpConfig.normalizeServerUrl("https://xn--ab-j1t.example"))
        assertNull(McpConfig.normalizeServerUrl("https://xn--a-ugn.example"))
        assertNull(McpConfig.normalizeServerUrl("https://xn--b-ooc119q.example"))
        assertNull(McpConfig.normalizeServerUrl("https://xn--a-poc019q.example"))
        assertEquals(
            "https://xn--11ba1o090g.example",
            McpConfig.normalizeServerUrl("https://xn--11ba1o090g.example"),
        )
        assertEquals(
            "https://xn--11ba1ow90g.example",
            McpConfig.normalizeServerUrl("https://xn--11ba1ow90g.example"),
        )
        assertEquals(
            "https://xn--mgbn2ecje63gr19l.example",
            McpConfig.normalizeServerUrl("https://xn--mgbn2ecje63gr19l.example"),
        )
    }

    @Test
    fun testNormalizeRejectsDisallowedDecodedPunycodeHosts() {
        // A label decoding to a code point no IDNA profile
        // takes in a name — a bidi/format control, a
        // private-use or unassigned code point, a
        // noncharacter, a tag character — is not an
        // A-label, however canonical its encoding. The
        // typed spellings already refuse (the platform
        // conversion throws on them, or drops the
        // IDNA2003-ignored soft hyphen, word joiner,
        // zero-width space, and BOM, which are named in
        // the typed judgement), but the punycode spellings
        // decode canonically, so they saved and only
        // failed at connect. The combining grapheme
        // joiner and the Khmer inherent vowels are the
        // same class in mark's clothing: ignored or
        // punycoded by the platform conversion, disallowed
        // in a registered name. The CONTEXTJ joiners in
        // context and a symbol name keep working.
        assertNull(McpConfig.normalizeServerUrl("https://xn--ab-g4t.example"))
        assertNull(McpConfig.normalizeServerUrl("https://xn--ab-p1t.example"))
        assertNull(McpConfig.normalizeServerUrl("https://xn--ab-esd.example"))
        assertNull(McpConfig.normalizeServerUrl("https://xn--ab-88t.example"))
        assertNull(McpConfig.normalizeServerUrl("https://xn--ab-3106t.example"))
        assertNull(McpConfig.normalizeServerUrl("https://xn--ab-je4l.example"))
        assertNull(McpConfig.normalizeServerUrl("https://xn--ab-jg4n.example"))
        assertNull(McpConfig.normalizeServerUrl("https://xn--ab-p22n.example"))
        assertNull(McpConfig.normalizeServerUrl("https://xn--ab-g4b.example"))
        assertNull(McpConfig.normalizeServerUrl("https://xn--ab-5da.example"))
        assertNull(McpConfig.normalizeServerUrl("https://xn--ab-q8t.example"))
        assertNull(McpConfig.normalizeServerUrl("https://xn--ab-g1t.example"))
        assertNull(McpConfig.normalizeServerUrl("https://xn--ab-ot3n.example"))
        assertNull(McpConfig.normalizeServerUrl("https://xn--ab-x0b.example"))
        assertNull(McpConfig.normalizeServerUrl("https://xn--ab-gto.example"))
        assertNull(McpConfig.normalizeServerUrl("https://a\u17B4b.example"))
        assertNull(McpConfig.normalizeServerUrl("https://a\u202Eb.example"))
        assertNull(McpConfig.normalizeServerUrl("https://a\uE000b.example"))
        assertEquals(
            "https://xn--mgbn2ecje63gr19l.example",
            McpConfig.normalizeServerUrl("https://xn--mgbn2ecje63gr19l.example"),
        )
        assertEquals(
            "https://xn--n3h.example",
            McpConfig.normalizeServerUrl("https://xn--n3h.example"),
        )
        // A registered name is case-folded: the typed
        // uppercase spelling converts to the lowercase
        // A-label, so a punycode label decoding to an
        // uppercase or titlecase letter (m\u00DCnchen,
        // \u0391\u03B8\u03AE\u03BD\u03B1, \u041C\u041E\u0421\u041A\u0412\u0410,
        // titlecase \u01C5, \u0130stanbul) is a second label
        // beside the registered one and can never resolve.
        // Its encoding is canonical, so only judging the
        // decoded name catches it. The lowercase names keep
        // working in both spellings.
        assertNull(McpConfig.normalizeServerUrl("https://xn--mnchen-psa.example"))
        assertNull(McpConfig.normalizeServerUrl("https://xn--pwa2dj0a0a.example"))
        assertNull(McpConfig.normalizeServerUrl("https://xn--c0adxhks.example"))
        assertNull(McpConfig.normalizeServerUrl("https://xn--enana-zub.example"))
        assertNull(McpConfig.normalizeServerUrl("https://xn--ubljana-8ec.example"))
        assertNull(McpConfig.normalizeServerUrl("https://xn--stanbul-ifb.example"))
        assertNull(McpConfig.normalizeServerUrl("https://xn--58d.example"))
        assertNull(McpConfig.normalizeServerUrl("https://xn--example-ekf.example"))
        assertEquals(
            "https://xn--mnchen-3ya.example",
            McpConfig.normalizeServerUrl("https://m\u00DCnchen.example"),
        )
        assertEquals(
            "https://xn--mnchen-3ya.example",
            McpConfig.normalizeServerUrl("https://xn--mnchen-3ya.example"),
        )
        assertEquals(
            "https://xn--jxafb0a0a.example",
            McpConfig.normalizeServerUrl("https://xn--jxafb0a0a.example"),
        )
        assertEquals(
            "https://xn--80adxhks.example",
            McpConfig.normalizeServerUrl("https://xn--80adxhks.example"),
        )
        assertEquals(
            "https://xn--istanbul-o0e.example",
            McpConfig.normalizeServerUrl("https://\u0130stanbul.example"),
        )
        // A label may not mix a strong left-to-right
        // letter with a strong right-to-left one (RFC
        // 5893): a Hebrew or Arabic letter beside a Latin
        // one, in either order, is not a registrable
        // name. The typed spellings already refuse — the
        // platform conversion throws on its BiDi rules —
        // but the punycode spellings decode canonically,
        // so they saved and only failed at connect. A
        // name in one direction alone keeps working in
        // both spellings.
        assertNull(McpConfig.normalizeServerUrl("https://a\u05D0.example"))
        assertNull(McpConfig.normalizeServerUrl("https://\u05D0a.example"))
        assertNull(McpConfig.normalizeServerUrl("https://a\u0628.example"))
        assertNull(McpConfig.normalizeServerUrl("https://\u0628a.example"))
        assertNull(McpConfig.normalizeServerUrl("https://xn--a-0hc.example"))
        assertNull(McpConfig.normalizeServerUrl("https://xn--a-zhc.example"))
        assertNull(McpConfig.normalizeServerUrl("https://xn--a-1mc.example"))
        assertNull(McpConfig.normalizeServerUrl("https://xn--a-0mc.example"))
        assertEquals(
            "https://xn--4dba.example",
            McpConfig.normalizeServerUrl("https://\u05D0\u05D0.example"),
        )
        assertEquals(
            "https://xn--4dba.example",
            McpConfig.normalizeServerUrl("https://xn--4dba.example"),
        )
        assertEquals(
            "https://xn--ngba.example",
            McpConfig.normalizeServerUrl("https://xn--ngba.example"),
        )
        // A right-to-left label may carry European digits
        // or Arabic-Indic digits, but not both kinds at
        // once (RFC 5893): a Hebrew or Arabic label mixing
        // the two is not a registrable name. The typed
        // spellings already refuse in the platform
        // conversion, but the punycode spellings decode
        // canonically, so they saved and only failed at
        // connect. Either digit kind alone keeps working.
        assertNull(McpConfig.normalizeServerUrl("https://\u05D0\u05D11\u0661.example"))
        assertNull(McpConfig.normalizeServerUrl("https://xn--1-zhcd19c.example"))
        assertNull(McpConfig.normalizeServerUrl("https://xn--1-zhcd09c.example"))
        assertNull(McpConfig.normalizeServerUrl("https://xn--1-ymcc4u.example"))
        assertEquals(
            "https://xn--1-zhcd.example",
            McpConfig.normalizeServerUrl("https://xn--1-zhcd.example"),
        )
        assertEquals(
            "https://xn--4dbc64b.example",
            McpConfig.normalizeServerUrl("https://xn--4dbc64b.example"),
        )
        assertBidiLabelHosts()
    }

    @Test
    fun testUsableBearerTokenTrimsSurroundingWhitespace() {
        assertEquals("token-1", McpConfig.usableBearerToken("  token-1\n"))
        assertEquals("abcXYZ-._~+/=09", McpConfig.usableBearerToken("abcXYZ-._~+/=09"))
        assertEquals("t".repeat(8192), McpConfig.usableBearerToken("t".repeat(8192)))
    }

    @Test
    fun testUsableBearerTokenRejectsUnsendableTokens() {
        // The settings dialog refuses to save these and the
        // client drops them rather than echoing them into the
        // Authorization header.
        assertNull(McpConfig.usableBearerToken(""))
        assertNull(McpConfig.usableBearerToken("   "))
        assertNull(McpConfig.usableBearerToken("tok en"))
        assertNull(McpConfig.usableBearerToken("tok\ten"))
        assertNull(McpConfig.usableBearerToken("tok\r\nX-Evil: 1"))
        assertNull(McpConfig.usableBearerToken("tok\u007Fen"))
        assertNull(McpConfig.usableBearerToken("tok\u00E9en"))
        assertNull(McpConfig.usableBearerToken("t".repeat(8193)))
    }

    @Test
    fun testIsConfiguredNeedsEnabledAndValidUrl() {
        assertTrue(McpConfig.isConfigured(McpConfig("example.com", "", true)))
        assertFalse(McpConfig.isConfigured(McpConfig("example.com", "", false)))
        assertFalse(McpConfig.isConfigured(McpConfig("not a url", "", true)))
        assertFalse(McpConfig.isConfigured(McpConfig("", "", true)))
    }
}

private fun assertBidiLabelHosts() {
    // A label carrying a right-to-left letter or an
    // Arabic-Indic digit is a BiDi label (RFC 5893):
    // its first character must be a strong letter,
    // left-to-right or right-to-left, and a
    // left-to-right label may not carry Arabic-Indic
    // digits at all. A digit-first Hebrew or Arabic
    // label, an Arabic-Indic digit beside a Latin
    // letter in either order, and a label of
    // Arabic-Indic digits alone are not registrable
    // names. The platform conversion punycodes some
    // typed spellings and the punycode spellings
    // decode canonically, so they saved and only
    // failed at connect. A digit-first
    // label with no right-to-left character, and a
    // right-to-left label carrying one digit kind,
    // keep working.
    assertNull(McpConfig.normalizeServerUrl("https://a\u0661.example"))
    assertNull(McpConfig.normalizeServerUrl("https://\u0661a.example"))
    assertNull(McpConfig.normalizeServerUrl("https://1\u05D0.example"))
    assertNull(McpConfig.normalizeServerUrl("https://xn--a-bqc.example"))
    assertNull(McpConfig.normalizeServerUrl("https://xn--a-9pc.example"))
    assertNull(McpConfig.normalizeServerUrl("https://xn--1-0hc.example"))
    assertNull(McpConfig.normalizeServerUrl("https://xn--4db30a.example"))
    assertNull(McpConfig.normalizeServerUrl("https://xn--1-1mc.example"))
    assertNull(McpConfig.normalizeServerUrl("https://xn--9hbc.example"))
    assertNull(McpConfig.normalizeServerUrl("https://xn--1-bqc.example"))
    assertEquals(
        "https://xn--1-bga.example",
        McpConfig.normalizeServerUrl("https://1\u00E9.example"),
    )
    assertEquals(
        "https://xn--1-bga.example",
        McpConfig.normalizeServerUrl("https://xn--1-bga.example"),
    )
    assertEquals(
        "https://xn--1-zhc.example",
        McpConfig.normalizeServerUrl("https://xn--1-zhc.example"),
    )
    assertEquals(
        "https://xn--4db40a.example",
        McpConfig.normalizeServerUrl("https://xn--4db40a.example"),
    )
    // A label carrying a strong letter also may not end
    // on a weak or neutral character (RFC 5893): the
    // last character of a right-to-left label must be a
    // right-to-left letter, a digit, or a combining
    // mark, and a left-to-right label likewise ends on
    // a letter, a European digit, or a combining mark.
    // A Hebrew or Arabic label ending on a plus (ES), a
    // dollar sign (ET), a comma (CS), or a snowman (ON),
    // and a Latin label ending on a snowman or a dollar
    // sign, are not registrable names; the punycode
    // spellings decode canonically, so they saved and
    // only failed at connect. A weak character inside
    // the label, a combining-mark ending, and a symbol
    // label with no strong letter at all (the snowman
    // name) keep working.
    assertNull(McpConfig.normalizeServerUrl("https://\u05D0\u2603.example"))
    assertNull(McpConfig.normalizeServerUrl("https://xn--+-zhc.example"))
    assertNull(McpConfig.normalizeServerUrl("https://xn--$-zhc.example"))
    assertNull(McpConfig.normalizeServerUrl("https://xn--,-zhc.example"))
    assertNull(McpConfig.normalizeServerUrl("https://xn--4db006n.example"))
    assertNull(McpConfig.normalizeServerUrl("https://xn--ngb424n.example"))
    assertNull(McpConfig.normalizeServerUrl("https://xn--a-1xp.example"))
    assertNull(McpConfig.normalizeServerUrl("https://xn--$-9fa.example"))
    assertEquals(
        "https://xn--4dba248v.example",
        McpConfig.normalizeServerUrl("https://xn--4dba248v.example"),
    )
    assertEquals(
        "https://xn--aa-fsx.example",
        McpConfig.normalizeServerUrl("https://xn--aa-fsx.example"),
    )
    assertEquals(
        "https://xn--7cb7d.example",
        McpConfig.normalizeServerUrl("https://xn--7cb7d.example"),
    )
    assertEquals(
        "https://xn--n3h.example",
        McpConfig.normalizeServerUrl("https://xn--n3h.example"),
    )
    assertEquals(
        "https://xn--1-1xp.example",
        McpConfig.normalizeServerUrl("https://xn--1-1xp.example"),
    )
}
