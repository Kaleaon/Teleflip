// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Plain-JUnit tests for [BrowserDownload] (standards gap WEB-01):
 * filename derivation, target selection with resume identity, and the
 * download allow-list. No network is used: the downloader itself is
 * covered by UpdateDownloaderTest against stub connections.
 */
class BrowserDownloadTest {
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("browser-download-test").toFile()
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    @Test
    fun testContentDispositionFilenameWinsOverUrl() {
        assertEquals(
            "report.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/download?id=7",
                "attachment; filename=\"report.pdf\"",
                "application/pdf",
            ),
        )
    }

    @Test
    fun testContentDispositionBareFilename() {
        assertEquals(
            "notes.txt",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=notes.txt",
                "text/plain",
            ),
        )
    }

    @Test
    fun testContentDispositionRfc5987Decoded() {
        assertEquals(
            "réport.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename*=UTF-8''r%C3%A9port.pdf",
                "application/pdf",
            ),
        )
    }

    @Test
    fun testContentDispositionGrammarAndPlusSign() {
        // Parameter names are case-insensitive, and the RFC 5987
        // form carries a language tag between the quotes.
        assertEquals(
            "report.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; FILENAME=\"report.pdf\"",
                "application/pdf",
            ),
        )
        assertEquals(
            "réport+final.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; FileName*=UTF-8'en'r%C3%A9port+final.pdf",
                "application/pdf",
            ),
        )
        // The named charset decodes the bytes, not UTF-8 by fiat.
        assertEquals(
            "réport.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename*=ISO-8859-1''r%E9port.pdf",
                "application/pdf",
            ),
        )
        // A longer parameter name ending in filename is not it.
        assertEquals(
            "real.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/real.pdf",
                "attachment; xfilename=\"decoy.pdf\"",
                "application/pdf",
            ),
        )
        // An escaped quote inside the quoted name is content.
        assertEquals(
            "a_b.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"a\\\"b.pdf\"",
                "application/pdf",
            ),
        )
        // A plus in a path segment is a plus, not a space.
        assertEquals(
            "a+b.zip",
            BrowserDownload.filenameFor("https://example.com/a+b.zip", null, "application/zip"),
        )
    }

    @Test
    fun testContentDispositionParametersAreNotTextInsideOtherValues() {
        // Filename-looking text inside another parameter's quoted
        // value is that value's content, not a parameter of its own,
        // even when a semicolon inside the quotes precedes it.
        assertEquals(
            "real.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; note=\"see; filename=decoy.pdf\"; filename=\"real.pdf\"",
                "application/pdf",
            ),
        )
        // The same holds for an unquoted value carrying the text.
        assertEquals(
            "real.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; note=filename=decoy.pdf; filename=real.pdf",
                "application/pdf",
            ),
        )
        // A blank RFC 5987 name does not shadow the plain filename
        // the server sent beside it as the fallback.
        assertEquals(
            "real.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename*=UTF-8''; filename=\"real.pdf\"",
                "application/pdf",
            ),
        )
        // A blank plain name likewise falls through to the URL.
        assertEquals(
            "real.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/real.pdf",
                "attachment; filename=\"\"",
                "application/pdf",
            ),
        )
        // A semicolon inside a quoted extended value is content.
        assertEquals(
            "a;b.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename*=\"UTF-8''a;b.pdf\"",
                "application/pdf",
            ),
        )
    }

    @Test
    fun testUrlSegmentUsedWhenNoHeader() {
        assertEquals(
            "photo.jpg",
            BrowserDownload.filenameFor(
                "https://example.com/files/photo.jpg?token=abc#frag",
                null,
                "image/jpeg",
            ),
        )
    }

    @Test
    fun testHostIsNotAFilenameWhenUrlHasNoPath() {
        // A download served from the site root has no path segment
        // to name it after: the host is not a filename, so the
        // MIME fallback names it instead of "example.com".
        assertEquals(
            "download.pdf",
            BrowserDownload.filenameFor("https://example.com", null, "application/pdf"),
        )
        // The query-driven form is the same download.
        assertEquals(
            "download.pdf",
            BrowserDownload.filenameFor(
                "https://example.com?download=1",
                null,
                "application/pdf",
            ),
        )
        assertEquals(
            "download.pdf",
            BrowserDownload.filenameFor("https://example.com#frag", null, "application/pdf"),
        )
        // Credentials, a port, and an IPv6 literal are authority,
        // not a path segment either.
        assertEquals(
            "download.pdf",
            BrowserDownload.filenameFor(
                "https://user:pass@example.com:8080",
                null,
                "application/pdf",
            ),
        )
        assertEquals(
            "download.zip",
            BrowserDownload.filenameFor("https://[::1]:8080", null, "application/zip"),
        )
        assertEquals(
            "download.pdf",
            BrowserDownload.filenameFor("//example.com", null, "application/pdf"),
        )
        // A root slash already fell back, and a real path segment
        // that merely looks like a host is still the filename.
        assertEquals(
            "download.pdf",
            BrowserDownload.filenameFor("https://example.com/", null, "application/pdf"),
        )
        assertEquals(
            "example.com",
            BrowserDownload.filenameFor(
                "https://example.com/example.com",
                null,
                "application/pdf",
            ),
        )
    }

    @Test
    fun testRepairedSchemeSlashesStillLeaveHostOutOfFilename() {
        // The loader repairs a special scheme's missing,
        // single, or extra slashes into the same authority
        // (https:example.com, https:/example.com and
        // https:///example.com all load https://example.com/),
        // so a root download spelled any of those ways has
        // no path segment either and the MIME fallback names
        // it, never the host or the scheme token. A real
        // path after the repaired authority still names the
        // file, and a doubled slash inside the path is path,
        // not authority.
        val rootSpellings =
            listOf(
                "https:example.com",
                "https:/example.com",
                "https:///example.com",
                "https:////example.com",
                "HTTPS:EXAMPLE.COM",
                "https:user@example.com:8080",
                "https:[::1]:8080",
                "ftp:example.com",
                "ws:example.com",
                "///example.com",
                "https:example.com?download=1",
            )
        for (url in rootSpellings) {
            assertEquals(
                url,
                "download.pdf",
                BrowserDownload.filenameFor(url, null, "application/pdf"),
            )
        }
        assertEquals(
            "report.pdf",
            BrowserDownload.filenameFor(
                "https:example.com/report.pdf",
                null,
                "application/pdf",
            ),
        )
        assertEquals(
            "report.pdf",
            BrowserDownload.filenameFor(
                "https:///example.com/report.pdf",
                null,
                "application/pdf",
            ),
        )
        assertEquals(
            "report.pdf",
            BrowserDownload.filenameFor(
                "https://example.com//report.pdf",
                null,
                "application/pdf",
            ),
        )
    }

    @Test
    fun testUrlTailSegmentNamingNothingDoesNotShadowRealSegment() {
        // A trailing slash leaves an empty last segment, and
        // the empty tail shadowed the real name before it:
        // the same download spelled without the slash saved
        // as report.pdf, with it as download.pdf. A tail
        // that names nothing — empty, only path parameters,
        // only dots or spaces once decoded — is skipped for
        // the last segment that does name the file, while a
        // path with no naming segment at all still falls
        // back, and an extension-only tail is a name and
        // keeps its extension.
        assertEquals(
            "report.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/files/report.pdf/",
                null,
                "application/pdf",
            ),
        )
        assertEquals(
            "report.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/files/report.pdf//",
                null,
                "application/pdf",
            ),
        )
        // The directory spelling names the same file with
        // and without its trailing slash.
        assertEquals(
            "files.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/files/",
                null,
                "application/pdf",
            ),
        )
        assertEquals(
            "report.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/report.pdf/;jsessionid=ABC123",
                null,
                "application/pdf",
            ),
        )
        // A double-dot tail is not a tail naming nothing:
        // it resolves, leaving the root, so the fallback
        // names that download (see the dot-segment test).
        assertEquals(
            "download.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/report.pdf/%2E%2E",
                null,
                "application/pdf",
            ),
        )
        assertEquals(
            "report.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/report.pdf/%20",
                null,
                "application/pdf",
            ),
        )
        // Nothing naming anywhere: the MIME fallback, as
        // before.
        assertEquals(
            "download.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/%2E%2E/",
                null,
                "application/pdf",
            ),
        )
        // An extension-only tail names something and is not
        // skipped for the segment before it.
        assertEquals(
            "download.zip",
            BrowserDownload.filenameFor(
                "https://example.com/report.pdf/.zip",
                null,
                "application/pdf",
            ),
        )
    }

    @Test
    fun testUrlSegmentPercentDecoded() {
        assertEquals(
            "my file.zip",
            BrowserDownload.filenameFor(
                "https://example.com/my%20file.zip",
                null,
                "application/zip",
            ),
        )
    }

    @Test
    fun testStrayPercentDoesNotBlockDecoding() {
        // A percent that is not an escape is a literal percent,
        // not a reason to leave the whole name encoded: the
        // valid escapes around it still decode.
        assertEquals(
            "réport%zz.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/r%C3%A9port%zz.pdf",
                null,
                "application/pdf",
            ),
        )
        assertEquals(
            "100% done file.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/100%25%20done%20file.pdf",
                null,
                "application/pdf",
            ),
        )
        assertEquals(
            "100%_done file.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/100%_done%20file.pdf",
                null,
                "application/pdf",
            ),
        )
        // The same holds in the RFC 5987 form, and a plus beside
        // the stray percent stays a plus.
        assertEquals(
            "réport+%2.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename*=UTF-8''r%C3%A9port+%2.pdf",
                "application/pdf",
            ),
        )
        // A trailing lone percent is literal, as before.
        assertEquals(
            "100%.pdf",
            BrowserDownload.filenameFor("https://example.com/100%.pdf", null, "application/pdf"),
        )
    }

    @Test
    fun testUrlPathParametersAreNotPartOfFilename() {
        // A semicolon in a URL path segment starts path
        // parameters, not filename text: servlet containers put
        // the session id there, and it must not ride into the
        // saved name (nor push a second extension onto it).
        assertEquals(
            "report.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/report.pdf;jsessionid=ABC123",
                null,
                "application/pdf",
            ),
        )
        assertEquals(
            "download.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/download;jsessionid=ABC123",
                null,
                "application/pdf",
            ),
        )
        assertEquals(
            "report.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/report.pdf;foo=bar;baz=qux",
                null,
                "application/pdf",
            ),
        )
        // A segment that is only path parameters names nothing,
        // so the MIME fallback names that download.
        assertEquals(
            "download.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/;jsessionid=ABC123",
                null,
                "application/pdf",
            ),
        )
        // An encoded semicolon is filename content, not a
        // delimiter, and stays.
        assertEquals(
            "a;b.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/a%3Bb.pdf",
                null,
                "application/pdf",
            ),
        )
    }

    @Test
    fun testBackslashIsAPathSeparatorInDownloadUrl() {
        // The loader reads a backslash in an http(s) address as a
        // path separator, so the download namer must too: the
        // last segment names the file, not the whole tail with
        // the separators flattened into underscores, and a
        // backslash-only path is still a path (not the host, and
        // not no path at all).
        assertEquals(
            "report.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/files\\report.pdf",
                null,
                "application/pdf",
            ),
        )
        assertEquals(
            "report.pdf",
            BrowserDownload.filenameFor(
                "https://example.com\\files\\report.pdf",
                null,
                "application/pdf",
            ),
        )
        assertEquals(
            "report.pdf",
            BrowserDownload.filenameFor(
                "https:\\\\example.com\\report.pdf",
                null,
                "application/pdf",
            ),
        )
        assertEquals(
            "report.pdf",
            BrowserDownload.filenameFor(
                "//example.com\\report.pdf",
                null,
                "application/pdf",
            ),
        )
        // A backslash path with no file segment still names
        // nothing, so the MIME fallback names that download.
        assertEquals(
            "download.pdf",
            BrowserDownload.filenameFor(
                "https:\\\\example.com\\",
                null,
                "application/pdf",
            ),
        )
        // An encoded backslash is filename content, not a
        // separator, and is flattened by the sanitiser as before.
        assertEquals(
            "a_b.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/a%5Cb.pdf",
                null,
                "application/pdf",
            ),
        )
    }

    @Test
    fun testSingleQuotedContentDispositionFilename() {
        // Sloppy servers single-quote the filename instead of
        // double-quoting it (the platform's own guesser reads
        // that spelling too). The quotes are quoting, not name
        // text: left in, the saved file carried them and gained
        // a second extension, because the quoted tail is not an
        // extension. A space or semicolon inside the quotes is
        // name content, as in the double-quoted form.
        assertEquals(
            "report.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename='report.pdf'",
                "application/pdf",
            ),
        )
        assertEquals(
            "my report.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename='my report.pdf'",
                "application/pdf",
            ),
        )
        assertEquals(
            "a;b.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename='a;b.pdf'; size=12",
                "application/pdf",
            ),
        )
        // Filename-looking text inside another single-quoted
        // value is that value's content, not a parameter.
        assertEquals(
            "real.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; note='see; filename=decoy.pdf'; filename=real.pdf",
                "application/pdf",
            ),
        )
        // An apostrophe that is not quoting stays: unquoted and
        // double-quoted names keep theirs, and the RFC 5987
        // form's own single quotes still parse as before.
        assertEquals(
            "O'Brien.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=O'Brien.pdf; size=12",
                "application/pdf",
            ),
        )
        assertEquals(
            "O'Brien.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"O'Brien.pdf\"",
                "application/pdf",
            ),
        )
        assertEquals(
            "report.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename*=UTF-8''report.pdf; size=12",
                "application/pdf",
            ),
        )
        // An empty single-quoted name names nothing, so the URL
        // segment names the download.
        assertEquals(
            "from-url.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/from-url.pdf",
                "attachment; filename=''",
                "application/pdf",
            ),
        )
    }

    @Test
    fun testEscapedPunctuationInContentDispositionFilename() {
        // A backslash before punctuation is an escape, not name
        // text: servers that escape the delimiters in a quoted
        // name mean the punctuation itself, so the backslash
        // must not ride into the saved name as an underscore.
        assertEquals(
            "a;b.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"a\\;b.pdf\"",
                "application/pdf",
            ),
        )
        assertEquals(
            "my report.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"my\\ report.pdf\"",
                "application/pdf",
            ),
        )
        assertEquals(
            "a,b=c.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"a\\,b\\=c.pdf\"",
                "application/pdf",
            ),
        )
        // The sloppy single-quoted spelling escapes the same way.
        assertEquals(
            "a;b.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename='a\\;b.pdf'; size=12",
                "application/pdf",
            ),
        )
        // A bare value escapes too: the escaped semicolon does
        // not end the parameter, and an escaped space does not
        // end the token.
        assertEquals(
            "a;b.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=a\\;b.pdf; size=12",
                "application/pdf",
            ),
        )
        assertEquals(
            "my report.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=my\\ report.pdf; size=12",
                "application/pdf",
            ),
        )
        // Escaped filename-looking text inside another value is
        // that value's content, not a parameter of its own.
        assertEquals(
            "real.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; note=see\\; filename=decoy.pdf; filename=real.pdf",
                "application/pdf",
            ),
        )
        // A backslash before a letter is no escape: a Windows-
        // style path still flattens in the sanitiser, and an
        // escaped backslash is one backslash, flattened too.
        assertEquals(
            "a_b_c.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"a\\b\\c.pdf\"",
                "application/pdf",
            ),
        )
        assertEquals(
            "a_b.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"a\\\\b.pdf\"",
                "application/pdf",
            ),
        )
    }

    @Test
    fun testDotAndSpaceEdgesDoNotSurviveInFilename() {
        // Dots and spaces at the edges are trimmed as one edge,
        // not one pass each: a dot before a space used to leave
        // the space leading the saved name, and a space before
        // a trailing dot left it trailing — an invisible edge
        // the file list cannot show and dedup cannot match.
        assertEquals(
            "report.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\". report.pdf\"",
                "application/pdf",
            ),
        )
        assertEquals(
            "report.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"report.pdf .\"",
                "application/pdf",
            ),
        )
        assertEquals(
            "report.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/%2E%20.%20report.pdf%20.%20%2E",
                null,
                "application/pdf",
            ),
        )
        assertEquals(
            "report.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename*=UTF-8''%2E%20report.pdf%20%2E",
                "application/pdf",
            ),
        )
        // A name that is only dots and spaces names nothing,
        // so it shadows nothing: like a blank name, it falls
        // through to the URL segment instead of landing as
        // a name made of invisible edges.
        assertEquals(
            "x.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\". . .\"",
                "application/pdf",
            ),
        )
        // Interior dots and spaces are name content and stay,
        // as do the plain edge trims that already worked.
        assertEquals(
            "my . report.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"my . report.pdf\"",
                "application/pdf",
            ),
        )
        assertEquals(
            "hidden.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\".hidden.pdf\"",
                "application/pdf",
            ),
        )
        assertEquals(
            "report.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"  report.pdf...  \"",
                "application/pdf",
            ),
        )
    }

    @Test
    fun testExtensionOnlyNameGetsDownloadStem() {
        // A name that is only an extension has no stem: trimming
        // its leading dot left the extension standing as the
        // stem, so ".pdf" saved as "pdf.pdf" — and with a
        // different MIME type, as "pdf.zip". The fallback stem
        // names it instead, keeping the extension it arrived
        // with, however the name arrives.
        assertEquals(
            "download.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\".pdf\"",
                "application/pdf",
            ),
        )
        assertEquals(
            "download.zip",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\".zip\"",
                "application/pdf",
            ),
        )
        assertEquals(
            "download.docx",
            BrowserDownload.filenameFor(
                "https://example.com/.docx",
                null,
                "application/octet-stream",
            ),
        )
        assertEquals(
            "download.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename*=UTF-8''%2Epdf",
                "application/pdf",
            ),
        )
        // Extra leading dots and a trailing dot or space are
        // still the same extension-only name.
        assertEquals(
            "download.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\" ..pdf. \"",
                "application/pdf",
            ),
        )
        // A leading dot before a real stem is not extension-
        // only: the stem stays, as it already did.
        assertEquals(
            "hidden.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\".hidden.pdf\"",
                "application/pdf",
            ),
        )
        assertEquals(
            "tar.gz",
            BrowserDownload.filenameFor(
                "https://example.com/.tar.gz",
                null,
                "application/zip",
            ),
        )
    }

    @Test
    fun testDecomposedUnicodeNameSavesInComposedForm() {
        // The same visible name can arrive composed (é as one
        // code point) or decomposed (e plus a combining acute),
        // depending on the server that spelled it. Saved as
        // spelled, the two are different files on disk: dedup
        // cannot match them and a re-tap cannot resume the
        // partial beside the other spelling. The composed form
        // is the one saved, however the name arrives.
        assertEquals(
            "café.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"cafe\u0301.pdf\"",
                "application/pdf",
            ),
        )
        assertEquals(
            "café.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/cafe%CC%81.pdf",
                null,
                "application/pdf",
            ),
        )
        assertEquals(
            "café.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename*=UTF-8''cafe%CC%81.pdf",
                "application/pdf",
            ),
        )
        // Canonical equivalents fold the same way: the angstrom
        // sign is Å, not a separate spelling of the name.
        assertEquals(
            "Å.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"\u212B.pdf\"",
                "application/pdf",
            ),
        )
        // Compatibility characters are not folded: a ligature
        // or fullwidth letter is the name as spelled, and the
        // composed spelling that already worked stays.
        assertEquals(
            "ﬁle.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"ﬁle.pdf\"",
                "application/pdf",
            ),
        )
        assertEquals(
            "café.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"café.pdf\"",
                "application/pdf",
            ),
        )
    }

    @Test
    fun testControlAndBidiCharactersDoNotSurviveInFilename() {
        // A right-to-left override can make the saved name read
        // as a different extension than the file really has, so
        // direction controls are replaced like other controls,
        // however they arrive: raw in the header, percent-encoded
        // in the URL segment, or encoded in the RFC 5987 form.
        assertEquals(
            "report_fdp.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"report\u202Efdp.pdf\"",
                "application/pdf",
            ),
        )
        assertEquals(
            "report_fdp.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/report%E2%80%AEfdp.pdf",
                null,
                "application/pdf",
            ),
        )
        assertEquals(
            "report_fdp.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename*=UTF-8''report%E2%80%AEfdp.pdf",
                "application/pdf",
            ),
        )
        // DEL and the C1 controls are controls too, as are the
        // bidi marks and isolates and the line/paragraph
        // separators: none of them is a visible part of a name.
        assertEquals(
            "a_b_c.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"a\u007Fb\u0085c.pdf\"",
                "application/pdf",
            ),
        )
        assertEquals(
            "a_b_c_d_e_f.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"a\u200Eb\u2066c\u061Cd\u2028e\u2029f.pdf\"",
                "application/pdf",
            ),
        )
        // Real right-to-left text is a name, not a control: the
        // letters stay, as do the joiner/non-joiner that Persian
        // spelling and emoji sequences are written with.
        assertEquals(
            "דוח.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"דוח.pdf\"",
                "application/pdf",
            ),
        )
        assertEquals(
            "می\u200Cخواهم.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"می\u200Cخواهم.pdf\"",
                "application/pdf",
            ),
        )
        assertEquals(
            "👨\u200D👩\u200D👧.png",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"👨\u200D👩\u200D👧.png\"",
                "image/png",
            ),
        )
    }

    @Test
    fun testInvisibleFormatCharactersDoNotSurviveInFilename() {
        // Format characters with no visible form of their own —
        // zero-width space, byte-order mark, soft hyphen, word
        // joiner, invisible operators — are not part of a name:
        // two names differing only by one look identical in the
        // downloads folder yet land as two files dedup cannot
        // match. Replaced like the direction controls, however
        // they arrive.
        assertEquals(
            "a_b_c_d_e.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"a\u200Bb\uFEFFc\u00ADd\u2060e.pdf\"",
                "application/pdf",
            ),
        )
        assertEquals(
            "report_.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/report%E2%80%8B.pdf",
                null,
                "application/pdf",
            ),
        )
        assertEquals(
            "a_b_c.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename*=UTF-8''a%E2%81%A1b%E2%80%8Bc.pdf",
                "application/pdf",
            ),
        )
        // The joiner/non-joiner and variation selectors are
        // spelling, not decoration: Persian text and emoji
        // presentation are written with them, so they stay.
        assertEquals(
            "می\u200Cخواهم.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"می\u200Cخواهم.pdf\"",
                "application/pdf",
            ),
        )
        assertEquals(
            "❤\uFE0F.png",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"❤\uFE0F.png\"",
                "image/png",
            ),
        )
    }

    @Test
    fun testSupplementaryInvisibleCharactersDoNotSurviveInFilename() {
        // Invisible characters past the basic plane arrive as
        // surrogate pairs, which a character-wise map cannot
        // judge: tag characters and the musical format controls
        // rode into the saved name whole, and the combining
        // grapheme joiner (U+034F, a mark, not a format
        // character) with them. Each is one invisible character,
        // so each leaves one underscore, however it arrives.
        assertEquals(
            "a_b_c_d_e.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"a\uDB40\uDC61b\uDB40\uDC62c\uD834\uDD73d\u034Fe.pdf\"",
                "application/pdf",
            ),
        )
        assertEquals(
            "report_.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/report%F3%A0%81%A1.pdf",
                null,
                "application/pdf",
            ),
        )
        assertEquals(
            "a_b.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename*=UTF-8''a%CD%8Fb.pdf",
                "application/pdf",
            ),
        )
        // Visible supplementary characters are spelling: an
        // emoji, a Gothic letter and a musical symbol stay, and
        // so does a subdivision flag, which is written with tag
        // characters after the black flag.
        assertEquals(
            "😀𐍈𝄞.png",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"😀𐍈𝄞.png\"",
                "image/png",
            ),
        )
        assertEquals(
            "🏴\uDB40\uDC67\uDB40\uDC62\uDB40\uDC65\uDB40\uDC6E\uDB40\uDC67\uDB40\uDC7F.png",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"🏴\uDB40\uDC67\uDB40\uDC62\uDB40\uDC65" +
                    "\uDB40\uDC6E\uDB40\uDC67\uDB40\uDC7F.png\"",
                "image/png",
            ),
        )
    }

    @Test
    fun testUnassignedAndLoneSurrogateCharactersDoNotSurviveInFilename() {
        // A noncharacter (U+FDD0, U+FFFE, a plane-ending
        // U+1FFFE) is permanently not a character for
        // interchange, an unassigned code point (U+0378) has no
        // glyph anywhere, and a lone surrogate half is not a
        // character at all — it cannot even be encoded. All of
        // them rode into the saved name, where two names
        // differing only by one look identical yet land as two
        // files dedup and resume cannot match. Each leaves one
        // underscore, however it arrives.
        assertEquals(
            "a_b_c_d_e_f.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"a\uFDD0b\uFFFEc\uD83F\uDFFEd\u0378e\uD800f.pdf\"",
                "application/pdf",
            ),
        )
        assertEquals(
            "report_.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/report%EF%B7%90.pdf",
                null,
                "application/pdf",
            ),
        )
        assertEquals(
            "a_b.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename*=UTF-8''a%CD%B8b.pdf",
                "application/pdf",
            ),
        )
        // A private-use character is spelling its sender chose
        // (icon fonts name files with them), so it stays, and
        // so does an assigned character next to the unassigned
        // range.
        assertEquals(
            "a\uE000b\u0377.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"a\uE000b\u0377.pdf\"",
                "application/pdf",
            ),
        )
    }

    @Test
    fun testDefaultIgnorableFillersDoNotSurviveInDownloadName() {
        // The blank fillers Unicode calls default-ignorable —
        // the Hangul choseong/jungseong fillers, the Khmer
        // inherent vowels, the Mongolian vowel separator, and
        // the Hangul fillers proper — render as nothing, but
        // they are letters and marks, not format characters,
        // so the invisible-family judgement never saw them.
        // Two names differing only by one look identical yet
        // land as two files dedup and resume cannot match.
        assertEquals(
            "a_b_c_d_e_f_g_h.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"a\u115Fb\u1160c\u17B4d\u17B5e\u180Ef\u3164g\uFFA0h.pdf\"",
                "application/pdf",
            ),
        )
        assertEquals(
            "report_.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/report%E3%85%A4.pdf",
                null,
                "application/pdf",
            ),
        )
        assertEquals(
            "a_b.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename*=UTF-8''a%E1%A0%8Eb.pdf",
                "application/pdf",
            ),
        )
        // A braille blank is braille spelling — a space with a
        // width of its own, not a default-ignorable — and the
        // visible neighbours of the fillers stay with it.
        assertEquals(
            "a\u2800b\u3163c\u1820.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"a\u2800b\u3163c\u1820.pdf\"",
                "application/pdf",
            ),
        )
    }

    @Test
    fun testUnicodeSpacesSaveAsPlainSpaceInDownloadName() {
        // A space separator that is not the ASCII space — a
        // no-break, figure, narrow no-break, medium mathematical
        // or ideographic space — reads as a space in the saved
        // name, so the same visible name spelled with one and
        // spelled with a plain space landed as two files dedup
        // and resume cannot match. Each saves as the plain
        // space it reads as, however it arrives.
        assertEquals(
            "a b c d e f g.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"a\u00A0b\u2007c\u202Fd\u205Fe\u3000f\u2003g.pdf\"",
                "application/pdf",
            ),
        )
        assertEquals(
            "my report.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/my%C2%A0report.pdf",
                null,
                "application/pdf",
            ),
        )
        assertEquals(
            "a b.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename*=UTF-8''a%E3%80%80b.pdf",
                "application/pdf",
            ),
        )
        // At the edges a Unicode space trims like a plain one,
        // and a name of only dots and Unicode spaces names
        // nothing.
        assertEquals(
            "report.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"\u00A0report.pdf\u3000\"",
                "application/pdf",
            ),
        )
        assertEquals(
            "x.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\".\u00A0.\u2007.\u3000\"",
                "application/pdf",
            ),
        )
        // A braille blank is braille spelling, not a space
        // separator, and stays as spelled.
        assertEquals(
            "a\u2800b.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"a\u2800b.pdf\"",
                "application/pdf",
            ),
        )
    }

    @Test
    fun testPlaceholderCharactersDoNotSurviveInDownloadName() {
        // The object replacement character stands for an
        // embedded object that is not in the name, and the
        // replacement character marks bytes that failed to
        // decode; neither carries name content, and both
        // render as a generic placeholder box. They are
        // symbols, not format characters, so the invisible
        // judgement never saw them, and two names differing
        // only by which placeholder they carry looked the
        // same yet landed as two files. The interlinear
        // annotation anchors are format characters and
        // already go; pinned here beside them.
        assertEquals(
            "a_b_c_d_e_f.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"a\uFFFCb\uFFFDc\uFFF9d\uFFFAe\uFFFBf.pdf\"",
                "application/pdf",
            ),
        )
        assertEquals(
            "report_.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/report%EF%BF%BC.pdf",
                null,
                "application/pdf",
            ),
        )
        assertEquals(
            "a_b.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename*=UTF-8''a%EF%BF%BDb.pdf",
                "application/pdf",
            ),
        )
        // A visible symbol neighbour — a white square, a
        // ballot box — is spelling the sender chose and
        // stays, placeholders or not.
        assertEquals(
            "a\u25A1b\u2610.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"a\u25A1b\u2610.pdf\"",
                "application/pdf",
            ),
        )
    }

    @Test
    fun testFullwidthStructuralPunctuationSavesAsPlainInDownloadName() {
        // A fullwidth slash, colon or quote reads as the plain
        // character no filename here accepts, and a fullwidth
        // full stop reads as the dot before an extension — yet
        // both rode in whole: the name looked like a path (or
        // carried a forbidden mark), and report．pdf gained a
        // second extension because the dot it visibly has was
        // not the dot the extension check reads. The fullwidth
        // forms of the forbidden set and the dot save as the
        // plain characters they read as, however they arrive.
        assertEquals(
            "a_b_c_d_e_f_g_h_i_j.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"a\uFF0Fb\uFF3Cc\uFF1Ad\uFF0Ae\uFF1Ff" +
                    "\uFF02g\uFF1Ch\uFF1Ei\uFF5Cj.pdf\"",
                "application/pdf",
            ),
        )
        assertEquals(
            "report.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/report%EF%BC%8Epdf",
                null,
                "application/pdf",
            ),
        )
        assertEquals(
            "a_b.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename*=UTF-8''a%EF%BC%8Fb.pdf",
                "application/pdf",
            ),
        )
        // A fullwidth letter is spelling, not structure, and
        // stays as spelled beside them.
        assertEquals(
            "\uFF46ile.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"\uFF46ile.pdf\"",
                "application/pdf",
            ),
        )
    }

    @Test
    fun testSmallFormAndSlashLookalikesSaveAsPlainInDownloadName() {
        // The fullwidth forms save as plain, but their small-form,
        // ideographic and halfwidth neighbours rode in whole: a
        // small colon or fraction slash still reads as the mark
        // no filename here accepts, and report。pdf gained a
        // second extension past the full stop it visibly has.
        // Those lookalikes of the forbidden set and the dot save
        // as the plain characters they read as, however they
        // arrive.
        assertEquals(
            "a_b_c_d_e_f_g_h_i_j_k.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"a\uFE55b\uFE56c\uFE61d\uFE64e\uFE65f" +
                    "\uFE68g\u2044h\u2215i\u29F5j\u29F8k.pdf\"",
                "application/pdf",
            ),
        )
        assertEquals(
            "report.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/report%E3%80%82pdf",
                null,
                "application/pdf",
            ),
        )
        assertEquals(
            "a.b.c.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename*=UTF-8''a%EF%B9%92b%EF%BD%A1c.pdf",
                "application/pdf",
            ),
        )
        // A small comma and the halfwidth katakana middle dot
        // are spelling, not structure, and stay as spelled.
        assertEquals(
            "a\uFE50b\uFF65c.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"a\uFE50b\uFF65c.pdf\"",
                "application/pdf",
            ),
        )
    }

    @Test
    fun testDiagonalAndPresentationLookalikesSaveAsPlainInDownloadName() {
        // The slash operators and small forms already save as
        // plain, but the remaining diagonals — solidus with
        // overbar, reverse solidus with stroke, the box-drawing
        // diagonals — still read as a path separator yet rode
        // in whole, the vertical colon presentation forms read
        // as a colon, and report․pdf gained a second extension
        // past the one-dot leader it visibly has. Those
        // lookalikes save as the plain characters they read
        // as, however they arrive.
        assertEquals(
            "a_b_c_d_e_f_g.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"a\u29F6b\u29F7c\u2571d\u2572e" +
                    "\uFE13f\uFE30g.pdf\"",
                "application/pdf",
            ),
        )
        assertEquals(
            "report.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/report%E2%80%A4pdf",
                null,
                "application/pdf",
            ),
        )
        assertEquals(
            "a_b.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename*=UTF-8''a%E2%A7%B6b.pdf",
                "application/pdf",
            ),
        )
        // Script punctuation and a broken bar are spelling,
        // not structure, and stay as spelled.
        assertEquals(
            "a\u0589b\u1361c\u00A6d.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"a\u0589b\u1361c\u00A6d.pdf\"",
                "application/pdf",
            ),
        )
    }

    @Test
    fun testBigDottedHeavyAndVerticalLookalikesSaveAsPlainInDownloadName() {
        // The big solidus saves as plain, but its reverse twin
        // rode in whole, as did the dotted and very heavy
        // solidus forms; the vertical colon presentation forms
        // save as plain, but the vertical question mark beside
        // them read as a forbidden mark yet stayed, and
        // report︒pdf gained a second extension past the
        // vertical ideographic full stop it visibly has. Those
        // lookalikes save as the plain characters they read
        // as, however they arrive.
        assertEquals(
            "a_b_c_d_e_f.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"a\u29F9b\u2E4Ac\uFE16d" +
                    "\uD83D\uDE7Ce\uD83D\uDE7Df.pdf\"",
                "application/pdf",
            ),
        )
        assertEquals(
            "report.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/report%EF%B8%92pdf",
                null,
                "application/pdf",
            ),
        )
        assertEquals(
            "a_b.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename*=UTF-8''a%E2%A7%B9b.pdf",
                "application/pdf",
            ),
        )
        // Ornaments and the vertical exclamation mark are
        // spelling, not structure, and stay as spelled.
        assertEquals(
            "a\u2731b\u2753c\u2016d\uFE15e.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"a\u2731b\u2753c\u2016d\uFE15e.pdf\"",
                "application/pdf",
            ),
        )
    }

    @Test
    fun testRfc2231ContinuationFilenameIsAssembled() {
        // A long name split across RFC 2231 continuation
        // segments (filename*0, filename*1, ...) was not read
        // at all, so the download fell back to the URL segment
        // or the MIME name and lost the name the server sent.
        // The segments assemble in index order however they
        // arrive in the header, quoted or bare.
        assertEquals(
            "quarterly report.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename*1=\".pdf\"; " +
                    "filename*0=\"quarterly report\"",
                "application/pdf",
            ),
        )
        assertEquals(
            "report-final.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename*0=report-; filename*1=final.pdf",
                "application/pdf",
            ),
        )
        // An encoded first segment names the charset, and a
        // character split across the segment boundary still
        // decodes as one character.
        assertEquals(
            "r\u00E9port.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename*0*=UTF-8''r%C3; " +
                    "filename*1*=%A9port.pdf",
                "application/pdf",
            ),
        )
        // A plain segment after an encoded one is name text
        // in the same charset, not percent-encoding.
        assertEquals(
            "r\u00E9port final.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename*0*=UTF-8''r%C3%A9port; " +
                    "filename*1=\" final.pdf\"",
                "application/pdf",
            ),
        )
        // The assembled name beats a plain fallback beside
        // it, and a single RFC 5987 name beats both.
        assertEquals(
            "real-name.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"truncated.pdf\"; " +
                    "filename*0=\"real-\"; filename*1=\"name.pdf\"",
                "application/pdf",
            ),
        )
        assertEquals(
            "extended.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename*0=\"split-\"; " +
                    "filename*1=\"name.pdf\"; " +
                    "filename*=UTF-8''extended.pdf",
                "application/pdf",
            ),
        )
        // A gap in the segments is not a name: the plain
        // fallback beside it still counts, and with none the
        // URL segment names the file.
        assertEquals(
            "fallback.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"fallback.pdf\"; " +
                    "filename*0=\"part-\"; filename*2=\"name.pdf\"",
                "application/pdf",
            ),
        )
        assertEquals(
            "from-url.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/from-url.pdf",
                "attachment; filename*1=\"name.pdf\"",
                "application/pdf",
            ),
        )
    }

    @Test
    fun testBareNameGainsMimeExtension() {
        assertEquals(
            "download.pdf",
            BrowserDownload.filenameFor("https://example.com/", null, "application/pdf"),
        )
        assertEquals(
            "download",
            BrowserDownload.filenameFor("https://example.com/", null, "application/octet-stream"),
        )
    }

    @Test
    fun testExistingExtensionIsKept() {
        assertEquals(
            "song.mp3",
            BrowserDownload.filenameFor("https://example.com/song.mp3", null, "audio/ogg"),
        )
    }

    @Test
    fun testPathTraversalSanitized() {
        assertEquals(
            "_secret.txt",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"../secret.txt\"",
                "text/plain",
            ),
        )
        assertEquals(
            "a_b_c_d.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"a/b\\c:d.pdf\"",
                "application/pdf",
            ),
        )
    }

    @Test
    fun testLongNameCappedWithExtensionPreserved() {
        val longName = "a".repeat(150) + ".pdf"
        val filename = BrowserDownload.filenameFor("https://example.com/$longName", null, "application/pdf")
        assertEquals(BrowserDownload.MAX_FILENAME_LENGTH, filename.length)
        assertTrue(filename.endsWith(".pdf"))
    }

    @Test
    fun testFilenameCapCoversExtensionBytesAndNumbering() {
        // The cap is on the finished name: a long bare name that
        // gains its extension from the MIME type is capped with
        // the extension inside the limit, not appended past it.
        val bare =
            BrowserDownload.filenameFor(
                "https://example.com/" + "a".repeat(150),
                null,
                "application/pdf",
            )
        assertEquals(BrowserDownload.MAX_FILENAME_LENGTH, bare.length)
        assertTrue(bare.endsWith(".pdf"))
        // The filesystem limit is bytes, not characters: a name
        // of three-byte characters fits the character cap long
        // before it fits a 255-byte path component (with room
        // for the identity sidecar beside it).
        val wide =
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"" + "漢".repeat(90) + ".pdf\"",
                "application/pdf",
            )
        assertTrue(wide.toByteArray(Charsets.UTF_8).size <= 240)
        assertTrue(wide.endsWith(".pdf"))
        // Truncation never splits a surrogate pair: the emoji
        // that would straddle the cap is left out whole.
        val emoji =
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"" + "a".repeat(95) + "😀".repeat(10) + ".pdf\"",
                "application/pdf",
            )
        assertEquals("a".repeat(95) + ".pdf", emoji)
        // A numbered dedup name stays inside the cap too, with
        // its number and extension intact.
        val longName = "a".repeat(96) + ".pdf"
        BrowserDownload.resolveTarget(tempDir, longName, "https://a.example/x", 1L)
        File(tempDir, longName).writeBytes(ByteArray(1))
        val numbered = BrowserDownload.resolveTarget(tempDir, longName, "https://b.example/x", 2L)
        assertTrue(numbered.name.length <= BrowserDownload.MAX_FILENAME_LENGTH)
        assertTrue(numbered.name.endsWith(" (1).pdf"))
    }

    @Test
    fun testResolveTargetFreeNameWritesIdentity() {
        val target =
            BrowserDownload.resolveTarget(tempDir, "report.pdf", "https://example.com/report.pdf", 1024L)
        assertEquals(File(tempDir, "report.pdf"), target)
        assertEquals(
            "https://example.com/report.pdf" to 1024L,
            DownloadIdentity.readIdentity(target),
        )
    }

    @Test
    fun testResolveTargetResumesMatchingPartial() {
        val target =
            BrowserDownload.resolveTarget(tempDir, "report.pdf", "https://example.com/report.pdf", 1024L)
        target.writeBytes(ByteArray(100))
        val resumed =
            BrowserDownload.resolveTarget(tempDir, "report.pdf", "https://example.com/report.pdf", 1024L)
        assertEquals(target, resumed)
    }

    @Test
    fun testResolveTargetDedupsOnDifferentUrl() {
        val first =
            BrowserDownload.resolveTarget(tempDir, "report.pdf", "https://a.example/report.pdf", 1024L)
        first.writeBytes(ByteArray(10))
        val second =
            BrowserDownload.resolveTarget(tempDir, "report.pdf", "https://b.example/report.pdf", 1024L)
        assertEquals(File(tempDir, "report (1).pdf"), second)
        assertEquals(
            "https://b.example/report.pdf" to 1024L,
            DownloadIdentity.readIdentity(second),
        )
    }

    @Test
    fun testResolveTargetDedupsOnDifferentSize() {
        BrowserDownload.resolveTarget(tempDir, "report.pdf", "https://example.com/report.pdf", 1024L)
        File(tempDir, "report.pdf").writeBytes(ByteArray(10))
        val second =
            BrowserDownload.resolveTarget(tempDir, "report.pdf", "https://example.com/report.pdf", 2048L)
        assertEquals(File(tempDir, "report (1).pdf"), second)
    }

    @Test
    fun testResolveTargetDedupsWithoutSidecar() {
        File(tempDir, "report.pdf").writeBytes(ByteArray(10))
        val target =
            BrowserDownload.resolveTarget(tempDir, "report.pdf", "https://example.com/report.pdf", 1024L)
        assertEquals(File(tempDir, "report (1).pdf"), target)
    }

    @Test
    fun testResolveTargetIncrementsPastTakenNames() {
        BrowserDownload.resolveTarget(tempDir, "report.pdf", "https://a.example/report.pdf", 1L)
        File(tempDir, "report.pdf").writeBytes(ByteArray(1))
        BrowserDownload.resolveTarget(tempDir, "report.pdf", "https://b.example/report.pdf", 2L)
        File(tempDir, "report (1).pdf").writeBytes(ByteArray(2))
        val third =
            BrowserDownload.resolveTarget(tempDir, "report.pdf", "https://c.example/report.pdf", 3L)
        assertEquals(File(tempDir, "report (2).pdf"), third)
    }

    @Test
    fun testReadIdentityNullWithoutSidecar() {
        val target = File(tempDir, "report.pdf")
        target.writeBytes(ByteArray(10))
        assertNull(DownloadIdentity.readIdentity(target))
    }

    @Test
    fun testIsDownloadableFollowsAllowList() {
        assertTrue(BrowserDownload.isDownloadable("https://example.com/file.pdf"))
        assertTrue(BrowserDownload.isDownloadable("http://example.com/file.pdf"))
        assertFalse(BrowserDownload.isDownloadable("tel:+13095551234"))
        assertFalse(BrowserDownload.isDownloadable("file:///sdcard/secret.txt"))
        assertFalse(BrowserDownload.isDownloadable("javascript:alert(1)"))
    }

    @Test
    fun testMimeExtensionKnownTypes() {
        assertEquals("pdf", BrowserDownload.mimeExtension("application/pdf"))
        assertEquals("jpg", BrowserDownload.mimeExtension("image/jpeg"))
        assertEquals("mp3", BrowserDownload.mimeExtension("audio/mpeg"))
        assertEquals("apk", BrowserDownload.mimeExtension("application/vnd.android.package-archive"))
        assertEquals("", BrowserDownload.mimeExtension("application/octet-stream"))
        assertEquals("", BrowserDownload.mimeExtension(null))
        assertEquals("png", BrowserDownload.mimeExtension("image/png; charset=utf-8"))
    }

    @Test
    fun testMimeExtensionCoversCommonDownloads() {
        // Only fourteen types were known, so a download the
        // server named without an extension — or served from
        // the site root, where the MIME type names it — saved
        // extensionless for most of what people actually
        // download: books, documents, pictures, music, video
        // and archives alike, and no other app could open it
        // by tapping. The common types now name their
        // extension, the sloppy alias spellings servers send
        // count as the type they mean, and a structured
        // suffix (+json, +xml, +zip) names the format inside
        // a type nobody listed — while a type with its own
        // extension keeps it over its suffix (an epub is not
        // a zip, an svg is not an xml), and a genuinely
        // unknown type still names nothing.
        val known =
            mapOf(
                "image/svg+xml" to "svg",
                "image/avif" to "avif",
                "image/bmp" to "bmp",
                "image/tiff" to "tiff",
                "image/x-icon" to "ico",
                "image/heic" to "heic",
                "image/jpg" to "jpg",
                "audio/wav" to "wav",
                "audio/x-wav" to "wav",
                "audio/flac" to "flac",
                "audio/mp4" to "m4a",
                "audio/aac" to "aac",
                "audio/opus" to "opus",
                "audio/midi" to "mid",
                "video/quicktime" to "mov",
                "video/x-matroska" to "mkv",
                "video/x-msvideo" to "avi",
                "video/mpeg" to "mpg",
                "video/3gpp" to "3gp",
                "text/csv" to "csv",
                "text/markdown" to "md",
                "text/xml" to "xml",
                "text/calendar" to "ics",
                "application/epub+zip" to "epub",
                "application/x-mobipocket-ebook" to "mobi",
                "application/msword" to "doc",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document" to "docx",
                "application/vnd.ms-excel" to "xls",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" to "xlsx",
                "application/vnd.ms-powerpoint" to "ppt",
                "application/vnd.openxmlformats-officedocument.presentationml.presentation" to "pptx",
                "application/vnd.oasis.opendocument.text" to "odt",
                "application/rtf" to "rtf",
                "application/x-tar" to "tar",
                "application/gzip" to "gz",
                "application/x-bzip2" to "bz2",
                "application/x-xz" to "xz",
                "application/x-7z-compressed" to "7z",
                "application/vnd.rar" to "rar",
                "application/x-zip-compressed" to "zip",
                "application/x-iso9660-image" to "iso",
                "application/wasm" to "wasm",
                "font/woff2" to "woff2",
                "application/vnd.example+json" to "json",
                "application/vnd.example+xml" to "xml",
                "application/vnd.example+zip" to "zip",
            )
        for ((mime, extension) in known) {
            assertEquals(mime, extension, BrowserDownload.mimeExtension(mime))
        }
        assertEquals("", BrowserDownload.mimeExtension("application/x-no-such-thing"))
        assertEquals("", BrowserDownload.mimeExtension("application/vnd.example+unknown"))
        // The extension reaches the saved name: a root-served
        // book and a bare-named document both gain theirs,
        // and a name that already has one keeps it.
        assertEquals(
            "download.epub",
            BrowserDownload.filenameFor("https://example.com?get=1", null, "application/epub+zip"),
        )
        assertEquals(
            "report.docx",
            BrowserDownload.filenameFor(
                "https://example.com/report",
                null,
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            ),
        )
        assertEquals(
            "report.pdf",
            BrowserDownload.filenameFor("https://example.com/report.pdf", null, "application/epub+zip"),
        )
    }

    @Test
    fun testLongRealExtensionIsAnExtension() {
        // An extension was judged short — six characters at
        // most — so a name already carrying a longer real
        // one gained a second: notes.markdown saved as
        // notes.markdown.md, data.geojson as
        // data.geojson.json, an event.icalendar with .ics
        // after it. The long real extensions now count as
        // the extension they are, in any case, however the
        // name arrives — and the types whose own extension
        // is long (a torrent, a geojson, a sqlite3
        // database, an appimage) name a bare download with
        // it, a geojson keeping its own name over the
        // +json suffix inside its type. An unknown long
        // suffix is still not an extension: a name ending
        // in a word or a date still gains the type's.
        val named =
            listOf(
                Triple("notes.markdown", "text/markdown", "notes.markdown"),
                Triple("NOTES.MARKDOWN", "text/markdown", "NOTES.MARKDOWN"),
                Triple("data.geojson", "application/geo+json", "data.geojson"),
                Triple("data.topojson", "application/json", "data.topojson"),
                Triple("event.icalendar", "text/calendar", "event.icalendar"),
                Triple("clip.quicktime", "video/quicktime", "clip.quicktime"),
                Triple("notes.asciidoc", "text/plain", "notes.asciidoc"),
                Triple("notes.textile", "text/plain", "notes.textile"),
                Triple("app.properties", "text/plain", "app.properties"),
                Triple("ubuntu.torrent", "application/x-bittorrent", "ubuntu.torrent"),
                Triple("library.sqlite3", "application/vnd.sqlite3", "library.sqlite3"),
                Triple("tool.appimage", "application/vnd.appimage", "tool.appimage"),
                Triple("report.something", "application/pdf", "report.something.pdf"),
                Triple("report.20261227", "application/pdf", "report.20261227.pdf"),
            )
        for ((name, mime, expected) in named) {
            assertEquals(
                name,
                expected,
                BrowserDownload.filenameFor("https://example.com/$name", null, mime),
            )
        }
        // The long types name a bare download too.
        assertEquals("torrent", BrowserDownload.mimeExtension("application/x-bittorrent"))
        assertEquals("geojson", BrowserDownload.mimeExtension("application/geo+json"))
        assertEquals("sqlite3", BrowserDownload.mimeExtension("application/vnd.sqlite3"))
        assertEquals("appimage", BrowserDownload.mimeExtension("application/vnd.appimage"))
        assertEquals(
            "download.torrent",
            BrowserDownload.filenameFor("https://example.com?get=1", null, "application/x-bittorrent"),
        )
        // A name that is only a long extension gets the
        // fallback stem, as a short one does.
        assertEquals(
            "download.markdown",
            BrowserDownload.filenameFor("https://example.com/.markdown", null, "text/markdown"),
        )
        assertEquals(
            "download.torrent",
            BrowserDownload.filenameFor(
                "https://example.com/get",
                "attachment; filename=\".torrent\"",
                "application/x-bittorrent",
            ),
        )
        // The cap keeps a long extension whole.
        val capped =
            BrowserDownload.filenameFor(
                "https://example.com/" + "a".repeat(90) + ".properties",
                null,
                "text/plain",
            )
        assertEquals(BrowserDownload.MAX_FILENAME_LENGTH, capped.length)
        assertTrue(capped, capped.endsWith(".properties"))
    }

    @Test
    fun testReservedDeviceNameIsNotSavedAsIs() {
        // Downloads land in the public Downloads folder or on
        // the SD card, where a reserved device name — CON,
        // PRN, AUX, NUL, COM1, LPT9, in any case, with or
        // without an extension after it — is not a file a
        // PC can open, copy or delete; the name saved as-is
        // and only failed there. It now saves with a leading
        // underscore, the rest of the name untouched, while
        // a name merely starting with those letters
        // (console, auxiliary, com10) is ordinary spelling
        // and stays.
        val named =
            listOf(
                Triple("CON", "application/pdf", "_CON.pdf"),
                Triple("con.txt", "text/plain", "_con.txt"),
                Triple("Prn", "text/plain", "_Prn.txt"),
                Triple("AUX.mp3", "audio/mpeg", "_AUX.mp3"),
                Triple("nul", "application/zip", "_nul.zip"),
                Triple("COM1", "text/plain", "_COM1.txt"),
                Triple("lpt9.log", "text/plain", "_lpt9.log"),
                Triple("com0", "text/plain", "_com0.txt"),
                Triple("CONIN$", "text/plain", "_CONIN$.txt"),
                Triple("conout$.txt", "text/plain", "_conout$.txt"),
                Triple("COM\u00B9.txt", "text/plain", "_COM\u00B9.txt"),
                Triple("console.txt", "text/plain", "console.txt"),
                Triple("auxiliary.txt", "text/plain", "auxiliary.txt"),
                Triple("com10.txt", "text/plain", "com10.txt"),
                Triple("mycon.txt", "text/plain", "mycon.txt"),
            )
        for ((name, mime, expected) in named) {
            assertEquals(
                name,
                expected,
                BrowserDownload.filenameFor("https://example.com/$name", null, mime),
            )
        }
        // However the name arrives — a header name, and one
        // whose reserved stem carries a compound extension.
        assertEquals(
            "_con.tar.gz",
            BrowserDownload.filenameFor(
                "https://example.com/get",
                "attachment; filename=\"con.tar.gz\"",
                "application/gzip",
            ),
        )
        assertEquals(
            "_aux",
            BrowserDownload.filenameFor(
                "https://example.com/get",
                "attachment; filename=\"aux.\"",
                null,
            ),
        )
    }

    @Test
    fun testMarkOrJoinerWithNothingToJoinDoesNotSurviveInDownloadName() {
        // A combining mark, variation selector or joiner is
        // spelling only with something to mark or join. With
        // nothing before it — or only a space, a dot, or a
        // character the sanitiser replaced — it renders as
        // nothing (or on a dotted circle), so a name carrying
        // one looks identical to the same name without it yet
        // lands as a second file dedup and resume cannot
        // match. A joiner with nothing joining on either
        // side, and a variation selector after a letter it
        // cannot present, are the same invisible difference.
        // Each stray leaves one underscore, however it
        // arrives, while a mark on a real base, Persian and
        // emoji joining, and a selector on a symbol or an
        // ideograph stay as spelled.
        val stray =
            listOf(
                "\u0301report.pdf" to "_report.pdf",
                "\u0301\u0300report.pdf" to "__report.pdf",
                "my \u0301report.pdf" to "my _report.pdf",
                "\u093Ereport.pdf" to "_report.pdf",
                "\u20E3.png" to "_.png",
                "\uFE0Freport.png" to "_report.png",
                "report\uFE0F.pdf" to "report_.pdf",
                "report\u180B.pdf" to "report_.pdf",
                "a/\u0301b.pdf" to "a__b.pdf",
                "\u200Dreport.pdf" to "_report.pdf",
                "report\u200D.pdf" to "report_.pdf",
                "my \u200C report.pdf" to "my _ report.pdf",
                "(\u200Dreport.pdf" to "(_report.pdf",
            )
        for ((name, expected) in stray) {
            assertEquals(
                name,
                expected,
                BrowserDownload.filenameFor(
                    "https://example.com/x",
                    "attachment; filename=\"$name\"",
                    "application/pdf",
                ),
            )
        }
        assertEquals(
            "_report.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/%CC%81report.pdf",
                null,
                "application/pdf",
            ),
        )
        assertEquals(
            "_report.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename*=UTF-8''%E2%80%8Dreport.pdf",
                "application/pdf",
            ),
        )
        // Spelling stays: a mark on its base (an uncomposable
        // accent, a vowel sign, a keycap), a selector on a
        // symbol, a digit, an ideograph or a Mongolian
        // letter, joining between letters and emoji, and a
        // skin-tone swatch, which is visible on its own.
        val spelled =
            listOf(
                "report\u0301.pdf",
                "\u0915\u093E.pdf",
                "1\uFE0F\u20E3.png",
                "\u845B\uDB40\uDD00.pdf",
                "\u1820\u180B.pdf",
                "\u0915\u094D\u200D\u0937.pdf",
                "\uD83C\uDFFD.png",
            )
        for (name in spelled) {
            assertEquals(
                name,
                name,
                BrowserDownload.filenameFor(
                    "https://example.com/x",
                    "attachment; filename=\"$name\"",
                    "application/pdf",
                ),
            )
        }
    }

    @Test
    fun testFourthMongolianSelectorAndEmojiPunctuationBasesInDownloadName() {
        // The fourth Mongolian free variation selector is
        // spelling only on a Mongolian letter, like the
        // first three; after an ordinary letter it renders
        // as nothing, so the name carrying it looks
        // identical to the same name without it yet lands
        // as a second file. The other way, an emoji
        // presentation selector is spelling after the
        // punctuation and letter bases emoji are written
        // with — double exclamation,
        // exclamation question, information, wavy dash and
        // part alternation mark — not only after a symbol,
        // a digit, an ideograph or the number sign; a
        // selector after ordinary punctuation is still
        // stray.
        val stray =
            listOf(
                "report᠏.pdf" to "report_.pdf",
                "᠏report.pdf" to "_report.pdf",
                "wow!️.png" to "wow!_.png",
                "*️⃣.png" to "___.png",
            )
        for ((name, expected) in stray) {
            assertEquals(
                name,
                expected,
                BrowserDownload.filenameFor(
                    "https://example.com/x",
                    "attachment; filename=\"$name\"",
                    "application/pdf",
                ),
            )
        }
        assertEquals(
            "report_.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/report%E1%A0%8F.pdf",
                null,
                "application/pdf",
            ),
        )
        assertEquals(
            "report_.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename*=UTF-8''report%E1%A0%8F.pdf",
                "application/pdf",
            ),
        )
        val spelled =
            listOf(
                "ᠠ᠏.pdf",
                "‼️.png",
                "⁉️.png",
                "ℹ️.png",
                "〰️.png",
                "〽️.png",
            )
        for (name in spelled) {
            assertEquals(
                name,
                name,
                BrowserDownload.filenameFor(
                    "https://example.com/x",
                    "attachment; filename=\"$name\"",
                    "application/pdf",
                ),
            )
        }
    }

    @Test
    fun testFilenameCapDoesNotLeaveHalfASequence() {
        // The cap cuts the finished name to length, but a cut
        // through a written sequence leaves the half the
        // sanitiser would never have saved: a joiner whose
        // next character was cut renders as nothing before
        // the extension, half a flag is a boxed letter, and
        // flag tags without their cancel tag are invisible.
        // The cut backs off the incomplete tail instead,
        // however the name arrived, and a numbered dedup
        // name gives up the same tail before its number.
        // A sequence that fits whole, and a short name the
        // cap never cuts, stay as spelled.
        val woman = "\uD83D\uDC69"
        val joiner = "\u200D"
        val capped =
            listOf(
                // Joiner at the cut.
                "a".repeat(93) + woman + joiner + woman + "b".repeat(10) + ".pdf" to
                    "a".repeat(93) + woman + ".pdf",
                // Half a flag: one regional indicator of the
                // pair, and one behind a space the edge trim
                // would have exposed it from.
                "a".repeat(94) + "\uD83C\uDDEC\uD83C\uDDE7" + "b".repeat(10) + ".pdf" to
                    "a".repeat(94) + ".pdf",
                "a".repeat(93) + "\uD83C\uDDEC " + "b".repeat(10) + ".pdf" to
                    "a".repeat(93) + ".pdf",
                // Flag tags whose cancel tag was cut: the black
                // flag they spelled from stays, the tags go.
                "a".repeat(92) + "\uD83C\uDFF4\uDB40\uDC67\uDB40\uDC62" +
                    "\uDB40\uDC65\uDB40\uDC6E\uDB40\uDC67\uDB40\uDC7F" +
                    "b".repeat(10) + ".pdf" to
                    "a".repeat(92) + "\uD83C\uDFF4.pdf",
            )
        for ((name, expected) in capped) {
            assertEquals(
                name,
                expected,
                BrowserDownload.filenameFor(
                    "https://example.com/x",
                    "attachment; filename=\"$name\"",
                    "application/pdf",
                ),
            )
        }
        assertEquals(
            "a".repeat(93) + woman + ".pdf",
            BrowserDownload.filenameFor(
                "https://example.com/" + "a".repeat(93) +
                    "%F0%9F%91%A9%E2%80%8D%F0%9F%91%A9" + "b".repeat(10) + ".pdf",
                null,
                "application/pdf",
            ),
        )
        // Numbered dedup: the stem budget is the cap less the
        // number and extension, and the same tail backs off.
        val longName = "a".repeat(89) + woman + joiner + woman + "b".repeat(10) + ".pdf"
        val cappedName =
            BrowserDownload.filenameFor("https://example.com/x", "attachment; filename=\"$longName\"", "application/pdf")
        BrowserDownload.resolveTarget(tempDir, cappedName, "https://a.example/x", 1L)
        File(tempDir, cappedName).writeBytes(ByteArray(1))
        val numbered = BrowserDownload.resolveTarget(tempDir, cappedName, "https://b.example/x", 2L)
        assertEquals("a".repeat(89) + woman + " (1).pdf", numbered.name)
        // Spelling stays: each sequence whole at exactly the
        // cap, and a lone regional indicator in a short name
        // the cap never cuts.
        val spelled =
            listOf(
                "a".repeat(91) + woman + joiner + woman + ".pdf",
                "a".repeat(92) + "\uD83C\uDDEC\uD83C\uDDE7.pdf",
                "a".repeat(82) + "\uD83C\uDFF4\uDB40\uDC67\uDB40\uDC62" +
                    "\uDB40\uDC65\uDB40\uDC6E\uDB40\uDC67\uDB40\uDC7F.pdf",
                "\uD83C\uDDEC.png",
            )
        for (name in spelled) {
            assertEquals(
                name,
                name,
                BrowserDownload.filenameFor(
                    "https://example.com/x",
                    "attachment; filename=\"$name\"",
                    "application/pdf",
                ),
            )
        }
    }

    @Test
    fun testNumberedNameSplitsOnlyARealExtension() {
        // A numbered dedup name split at the last dot
        // whatever followed it, so a suffix the extension
        // check had already judged not an extension — a
        // long unknown word, a hyphenated tail — was
        // preserved whole as if it were one: the number
        // landed in the middle of the name, and a suffix
        // near the cap pushed the numbered name past it
        // with the stem lost to the fallback. The number
        // now goes after the whole name unless the suffix
        // is a real extension, short or long, and the
        // numbered name stays inside the cap.
        fun numbered(filename: String): String {
            val dir = File(tempDir, "case" + filename.hashCode())
            val name =
                BrowserDownload.filenameFor(
                    "https://example.com/x",
                    "attachment; filename=\"$filename\"",
                    null,
                )
            BrowserDownload.resolveTarget(dir, name, "https://a.example/x", 1L)
            File(dir, name).writeBytes(ByteArray(1))
            return BrowserDownload.resolveTarget(dir, name, "https://b.example/x", 2L).name
        }
        assertEquals("a." + "b".repeat(94) + " (1)", numbered("a." + "b".repeat(97)))
        assertEquals("report.tar-gz (1)", numbered("report.tar-gz"))
        assertEquals("report.1234567 (1)", numbered("report.1234567"))
        // A real extension still splits, short, long, and
        // the last of several.
        assertEquals("report (1).pdf", numbered("report.pdf"))
        assertEquals("notes (1).markdown", numbered("notes.markdown"))
        assertEquals("archive.tar (1).gz", numbered("archive.tar.gz"))
        assertEquals("report (1).123456", numbered("report.123456"))
    }

    @Test
    fun testNameOfOnlyDotsAndSpacesShadowsNothing() {
        // A header name of only dots and spaces is not blank
        // text, so it shadowed every fallback beside it —
        // then the sanitiser trimmed it to nothing and the
        // download landed as "download.pdf" although the
        // server (or the URL) had sent a real name. A name
        // that names nothing now falls through exactly as
        // a blank one does, in each header form.
        assertEquals(
            "real.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/real.pdf",
                "attachment; filename=\"..\"",
                "application/pdf",
            ),
        )
        assertEquals(
            "real.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename*=UTF-8''%2E%2E; filename=\"real.pdf\"",
                "application/pdf",
            ),
        )
        assertEquals(
            "real.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename*0=\" . \"; filename=\"real.pdf\"",
                "application/pdf",
            ),
        )
        // Unicode spaces and a lookalike dot name nothing
        // either: they save as the plain space and dot the
        // edge trim removes.
        assertEquals(
            "real.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/real.pdf",
                "attachment; filename=\"\u3000\uFF0E\u00A0\"",
                "application/pdf",
            ),
        )
        // With no real name anywhere the MIME fallback
        // still names it, and an extension-only name is a
        // name — it keeps its extension on the fallback
        // stem instead of falling through.
        assertEquals(
            "download.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/",
                "attachment; filename=\"...\"",
                "application/pdf",
            ),
        )
        assertEquals(
            "download.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/real.pdf",
                "attachment; filename=\".pdf\"",
                "application/zip",
            ),
        )
    }

    @Test
    fun testNameOfOnlyInvisiblesShadowsNothing() {
        // A name of only invisible characters — a zero-width
        // space, a byte-order mark, a blank filler, a stray
        // mark or joiner with nothing to join — is not blank
        // text and not only dots and spaces, so it shadowed
        // every fallback beside it, then the sanitiser
        // replaced each invisible with an underscore and the
        // download landed as "_.pdf" although a real name
        // had been sent. A name with no visible character in
        // it now falls through exactly as a blank one does,
        // in each header form and as a URL tail segment.
        assertEquals(
            "real.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/real.pdf",
                "attachment; filename=\"\u200B\uFEFF\"",
                "application/pdf",
            ),
        )
        assertEquals(
            "real.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename*=UTF-8''%E2%80%8B; filename=\"real.pdf\"",
                "application/pdf",
            ),
        )
        assertEquals(
            "real.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename*0=\"\u3164\"; filename=\"real.pdf\"",
                "application/pdf",
            ),
        )
        // A stray combining mark, a lone joiner, and a lone
        // variation selector name nothing either: each is
        // spelling only on a base this name does not have.
        assertEquals(
            "real.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/real.pdf",
                "attachment; filename=\"\u0301\u200D\uFE0F\"",
                "application/pdf",
            ),
        )
        // The same tail in a URL does not shadow the real
        // segment before it.
        assertEquals(
            "report.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/report.pdf/%E2%80%8B",
                null,
                "application/pdf",
            ),
        )
        // With no real name anywhere the MIME fallback
        // still names it, not an underscore; and an
        // invisible beside a real stem is still just
        // replaced in place, the name itself standing.
        assertEquals(
            "download.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/",
                "attachment; filename=\"\u200B\"",
                "application/pdf",
            ),
        )
        assertEquals(
            "a_b.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"a\u200Bb.pdf\"",
                "application/pdf",
            ),
        )
    }

    @Test
    fun testNameOfOnlyForbiddenCharactersShadowsNothing() {
        // A name of only characters no filename here accepts
        // — asterisks, a colon, a question mark, or a
        // lookalike of one — is not blank and not only dots
        // and invisibles, so it shadowed every fallback
        // beside it, then the sanitiser replaced each one
        // with an underscore and the download landed as
        // "__.pdf" although a real name had been sent. A
        // name with no character the sanitiser saves as
        // itself now falls through exactly as a blank one
        // does, in each header form and as a URL tail.
        assertEquals(
            "real.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/real.pdf",
                "attachment; filename=\"***\"",
                "application/pdf",
            ),
        )
        assertEquals(
            "real.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename*=UTF-8''%3A%3F; filename=\"real.pdf\"",
                "application/pdf",
            ),
        )
        assertEquals(
            "real.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename*0=\"\uFF0A\u2044\"; filename=\"real.pdf\"",
                "application/pdf",
            ),
        )
        // Forbidden characters mixed with the dots, spaces
        // and invisibles that already named nothing still
        // name nothing together.
        assertEquals(
            "real.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/real.pdf",
                "attachment; filename=\"* . \u200B|\"",
                "application/pdf",
            ),
        )
        // The same tail in a URL does not shadow the real
        // segment before it.
        assertEquals(
            "report.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/report.pdf/%2A%2A",
                null,
                "application/pdf",
            ),
        )
        // With no real name anywhere the MIME fallback
        // still names it, not underscores; a forbidden
        // character beside a real stem is still just
        // replaced in place, and an underscore the sender
        // actually spelled is a name and stays.
        assertEquals(
            "download.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/",
                "attachment; filename=\"***\"",
                "application/pdf",
            ),
        )
        assertEquals(
            "a_b.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"a*b.pdf\"",
                "application/pdf",
            ),
        )
        assertEquals(
            "_.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"_\"",
                "application/pdf",
            ),
        )
    }

    @Test
    fun testResolveTargetResumesWhenSizeWasUnknown() {
        // A size the server never stated (-1) is not a
        // different size: a partial fetched without a
        // length, re-tapped when the server states one
        // (or the other way round), is the same download
        // and resumes the same file instead of starting
        // a numbered copy from scratch. The sidecar
        // learns the stated size; a known size is never
        // forgotten for an unknown one.
        val target =
            BrowserDownload.resolveTarget(tempDir, "report.pdf", "https://example.com/report.pdf", -1L)
        target.writeBytes(ByteArray(100))
        val resumed =
            BrowserDownload.resolveTarget(tempDir, "report.pdf", "https://example.com/report.pdf", 1024L)
        assertEquals(target, resumed)
        assertEquals(
            "https://example.com/report.pdf" to 1024L,
            DownloadIdentity.readIdentity(target),
        )
        val known =
            BrowserDownload.resolveTarget(tempDir, "other.pdf", "https://example.com/other.pdf", 2048L)
        known.writeBytes(ByteArray(100))
        val resumedUnknown =
            BrowserDownload.resolveTarget(tempDir, "other.pdf", "https://example.com/other.pdf", -1L)
        assertEquals(known, resumedUnknown)
        assertEquals(
            "https://example.com/other.pdf" to 2048L,
            DownloadIdentity.readIdentity(known),
        )
        // An unknown size does not make another URL the
        // same download, and two stated sizes that
        // differ still dedup.
        val first =
            BrowserDownload.resolveTarget(tempDir, "third.pdf", "https://a.example/third.pdf", -1L)
        first.writeBytes(ByteArray(10))
        val second =
            BrowserDownload.resolveTarget(tempDir, "third.pdf", "https://b.example/third.pdf", -1L)
        assertEquals(File(tempDir, "third (1).pdf"), second)
        val stated =
            BrowserDownload.resolveTarget(tempDir, "fourth.pdf", "https://example.com/fourth.pdf", 1024L)
        stated.writeBytes(ByteArray(10))
        val changed =
            BrowserDownload.resolveTarget(tempDir, "fourth.pdf", "https://example.com/fourth.pdf", 2048L)
        assertEquals(File(tempDir, "fourth (1).pdf"), changed)
    }

    @Test
    fun testRepeatedFilenameParameterNamingNothingShadowsNothing() {
        // A repeated filename parameter whose first value
        // names nothing (only forbidden characters, only
        // invisibles, only dots) must not shadow the real
        // name in the second one, in either the plain or
        // the RFC 5987 form; a first real name still wins
        // over a second.
        assertEquals(
            "report.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"***\"; filename=\"report.pdf\"",
                "application/pdf",
            ),
        )
        assertEquals(
            "report.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename*=UTF-8''%2A%2A%2A; filename*=UTF-8''report.pdf",
                "application/pdf",
            ),
        )
        assertEquals(
            "first.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"first.pdf\"; filename=\"second.pdf\"",
                "application/pdf",
            ),
        )
    }

    @Test
    fun testRepeatedContinuationSegmentNamingNothingShadowsNothing() {
        // A repeated RFC 2231 continuation segment whose
        // first value names nothing (empty, or only
        // forbidden characters) must not shadow the real
        // fragment in the second one, plain or encoded;
        // a first real fragment still wins over a second.
        assertEquals(
            "report.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename*0=; filename*0=report; filename*1=.pdf",
                "application/pdf",
            ),
        )
        assertEquals(
            "report.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename*0=report; filename*1=***; filename*1=.pdf",
                "application/pdf",
            ),
        )
        assertEquals(
            "report.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename*0*=UTF-8''%2A%2A%2A; filename*0*=UTF-8''report; filename*1=.pdf",
                "application/pdf",
            ),
        )
        assertEquals(
            "first.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename*0=first; filename*0=second; filename*1=.pdf",
                "application/pdf",
            ),
        )
    }

    @Test
    fun testDotSegmentsResolveBeforeNamingDownload() {
        // The loader resolves dot segments before loading:
        // /files/.. is the site root, so that download is
        // named by the MIME fallback, not after the
        // directory the address leaves. The encoded
        // spellings are dot segments too, a backslash
        // spelling likewise, and a tab inside one is
        // removed before parsing like everywhere else in
        // the address. A single dot leaves its directory
        // standing, an empty segment is what a following
        // double dot leaves, and a real file after the
        // resolution still names the download.
        for (url in listOf(
            "https://example.com/files/..",
            "https://example.com/files/../",
            "https://example.com/a/b/../..",
            "https://example.com/files/%2e%2e",
            "https://example.com/files/.%2E",
            "https://example.com/files/%2e.",
            "https://example.com/files\\..",
            "https://example.com/files/.\t.",
        )) {
            assertEquals(
                url,
                "download.pdf",
                BrowserDownload.filenameFor(url, null, "application/pdf"),
            )
        }
        assertEquals(
            "files.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/files/.",
                null,
                "application/pdf",
            ),
        )
        assertEquals(
            "a.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/a//..",
                null,
                "application/pdf",
            ),
        )
        assertEquals(
            "report.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/a/b/../../report.pdf",
                null,
                "application/pdf",
            ),
        )
        assertEquals(
            "report.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/a/./report.pdf",
                null,
                "application/pdf",
            ),
        )
    }

    @Test
    fun testAddressEdgeControlsAndSpacesStripBeforeNamingDownload() {
        // The loader strips leading and trailing C0
        // controls and spaces before parsing, so a root
        // download spelled with them still has no path
        // segment to name it after its host, however its
        // scheme slashes are spelled, and one after a
        // real filename is not filename content. A
        // no-break space is not stripped, and a control
        // inside the filename stays content.
        for (url in listOf(
            " https:example.com",
            "\u0001https:/example.com",
            " //example.com",
            "\u0000https://example.com ",
        )) {
            assertEquals(
                url,
                "download.pdf",
                BrowserDownload.filenameFor(url, null, "application/pdf"),
            )
        }
        assertEquals(
            "report.pdf",
            BrowserDownload.filenameFor(
                " https:example.com/report.pdf\u0001 ",
                null,
                "application/pdf",
            ),
        )
        assertEquals(
            "https_example.com",
            BrowserDownload.filenameFor(
                "\u00A0https:example.com",
                null,
                "application/pdf",
            ),
        )
        assertEquals(
            "report_.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/report\u0001.pdf",
                null,
                "application/pdf",
            ),
        )
    }

    @Test
    fun testDotSegmentWithPathParametersStillResolves() {
        // Path parameters are not segment text, so a dot
        // segment carrying them — the session-rewritten
        // parent link a servlet container sends — is
        // still a dot segment: /report.pdf/..;jsessionid
        // is the site root and names nothing, not the
        // file the address leaves, and the encoded dot
        // spellings resolve the same way. A single dot
        // with parameters leaves its directory standing,
        // a real file after the resolution still names
        // the download, and an encoded semicolon is
        // filename content, not a parameter.
        for (url in listOf(
            "https://example.com/report.pdf/..;jsessionid=ABC123",
            "https://example.com/files/%2e%2e;jsessionid=ABC123",
            "https://example.com/files/.%2E;jsessionid=ABC123",
        )) {
            assertEquals(
                url,
                "download.pdf",
                BrowserDownload.filenameFor(url, null, "application/pdf"),
            )
        }
        assertEquals(
            "a.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/a/b/..;jsessionid=ABC123/",
                null,
                "application/pdf",
            ),
        )
        assertEquals(
            "files.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/files/.;jsessionid=ABC123",
                null,
                "application/pdf",
            ),
        )
        assertEquals(
            "report.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/a/b/..;jsessionid=ABC123/report.pdf",
                null,
                "application/pdf",
            ),
        )
        assertEquals(
            ";jsessionid=ABC123.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/files/..%3Bjsessionid=ABC123",
                null,
                "application/pdf",
            ),
        )
    }

    @Test
    fun testRemainingDiagonalOperatorsSaveAsPlainInDownloadName() {
        // The set minus reads as the reverse solidus and
        // the double and triple solidus operators read as
        // the path separators they are spelled with, yet
        // all three rode into the saved name whole, so a
        // name could look like a path while being one
        // file. They save as the plain characters they
        // read as, however they arrive, and a name of
        // only them names nothing and shadows no real
        // name beside it. A circled reverse solidus is an
        // ornament, not structure, and stays as spelled.
        assertEquals(
            "a_b_c_d.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"a\u2216b\u2AFDc\u2AFBd.pdf\"",
                "application/pdf",
            ),
        )
        assertEquals(
            "a_b.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/a%E2%88%96b.pdf",
                null,
                "application/pdf",
            ),
        )
        assertEquals(
            "a_b.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename*=UTF-8''a%E2%AB%BD" +
                    "b.pdf",
                "application/pdf",
            ),
        )
        assertEquals(
            "report.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"\u2216\u2AFD\u2AFB\"; " +
                    "filename=report.pdf",
                "application/pdf",
            ),
        )
        assertEquals(
            "a\u29B8b.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"a\u29B8b.pdf\"",
                "application/pdf",
            ),
        )
    }

    @Test
    fun testOperatorAndTypographicLookalikesSaveAsPlainInDownloadName() {
        // The asterisk operator and low asterisk read as
        // the asterisk, the vertical line extension as
        // the vertical line, the Z notation type colon,
        // tricolon and triple colon operator as the
        // colon, and the double question mark as the
        // question mark, yet all seven rode into the
        // saved name whole, so a name could read as
        // carrying characters no filename here accepts
        // while being one file. They save as the plain
        // characters they read as, however they arrive,
        // and a name of only them names nothing and
        // shadows no real name beside it. A heavy
        // asterisk and a question mark ornament are
        // ornaments, not structure, and stay as spelled.
        assertEquals(
            "a_b_c_d_e_f_g_h.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"a\u2217b\u204Ec" +
                    "\u23D0d\u2982e\u205Df\u2AF6g\u2047h.pdf\"",
                "application/pdf",
            ),
        )
        assertEquals(
            "a_b.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/a%E2%88%97b.pdf",
                null,
                "application/pdf",
            ),
        )
        assertEquals(
            "a_b.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename*=UTF-8''a%E2%81%87" +
                    "b.pdf",
                "application/pdf",
            ),
        )
        assertEquals(
            "report.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"\u2217\u204E\u23D0" +
                    "\u2982\u205D\u2AF6\u2047\"; " +
                    "filename=report.pdf",
                "application/pdf",
            ),
        )
        assertEquals(
            "a\u2731b\u2753c.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"a\u2731b\u2753c.pdf\"",
                "application/pdf",
            ),
        )
    }

    @Test
    fun testDoublePrimeQuotationLookalikesSaveAsPlainInDownloadName() {
        // The double prime, quadruple prime, modifier
        // double prime, and the reversed, plain and low
        // double prime quotation marks all read as the
        // double quote, yet all six rode into the saved
        // name whole, so a name could read as carrying a
        // character no filename here accepts while being
        // one file. They save as the plain character
        // they read as, however they arrive, and a name
        // of only them names nothing and shadows no
        // real name beside it. Curly double quotes and
        // a heavy double comma quotation ornament are
        // typographic spelling, not structure, and stay
        // as spelled.
        assertEquals(
            "a_b_c_d_e_f_g.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"a\u2033b\u2057c" +
                    "\u02BAd\u301De\u301Ef\u301Fg.pdf\"",
                "application/pdf",
            ),
        )
        assertEquals(
            "a_b.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/a%E2%80%B3b.pdf",
                null,
                "application/pdf",
            ),
        )
        assertEquals(
            "a_b.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename*=UTF-8''a%E3%80%9E" +
                    "b.pdf",
                "application/pdf",
            ),
        )
        assertEquals(
            "report.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"\u2033\u2057\u02BA" +
                    "\u301D\u301E\u301F\"; " +
                    "filename=report.pdf",
                "application/pdf",
            ),
        )
        assertEquals(
            "a\u201Cb\u201Dc\u275Dd.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"a\u201Cb\u201Dc" +
                    "\u275Dd.pdf\"",
                "application/pdf",
            ),
        )
    }

    @Test
    fun testVerticalBarLookalikesSaveAsPlainInDownloadName() {
        // The light, medium and heavy vertical bars,
        // divides and parallel to, and the box-drawing
        // light, heavy and double verticals all read as
        // the vertical line, yet all eight rode into the
        // saved name whole, so a name could read as
        // carrying a character no filename here accepts
        // while being one file.
        // They save as the plain character they read as,
        // however they arrive, and a name of only them
        // names nothing and shadows no real name beside
        // it. A broken bar, a double vertical line and a
        // dental click letter are spelling, not
        // structure, and stay as spelled.
        assertEquals(
            "a_b_c_d_e_f_g_h_i.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"a\u2758b\u2759c" +
                    "\u275Ad\u2223e\u2225f" +
                    "\u2502g\u2503h\u2551i.pdf\"",
                "application/pdf",
            ),
        )
        assertEquals(
            "a_b.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/a%E2%9D%98b.pdf",
                null,
                "application/pdf",
            ),
        )
        assertEquals(
            "a_b.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename*=UTF-8''a%E2%94%82" +
                    "b.pdf",
                "application/pdf",
            ),
        )
        assertEquals(
            "report.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"\u2758\u2759\u275A" +
                    "\u2223\u2225\u2502\u2503\u2551\"; " +
                    "filename=report.pdf",
                "application/pdf",
            ),
        )
        assertEquals(
            "a\u00A6b\u2016c\u01C0d.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"a\u00A6b\u2016c\u01C0d.pdf\"",
                "application/pdf",
            ),
        )
    }

    @Test
    fun testVerticalDelimiterLookalikesSaveAsPlainInDownloadName() {
        // The integral extension, the triple vertical
        // bar delimiter and binary relation, the white
        // vertical bar, and does not divide and not
        // parallel to all read as the vertical line,
        // yet all six rode into the saved name whole,
        // so a name could read as carrying a character
        // no filename here accepts while being one
        // file. They save as the plain character they
        // read as, however they arrive, and a name of
        // only them names nothing and shadows no real
        // name beside it. Lateral and alveolar click
        // letters and a CJK vertical stroke are
        // spelling, not structure, and stay as spelled.
        assertEquals(
            "a_b_c_d_e_f_g.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"a\u23AEb\u2980c" +
                    "\u2AF4d\u2AFEe\u2224f\u2226g.pdf\"",
                "application/pdf",
            ),
        )
        assertEquals(
            "a_b.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/a%E2%8E%AEb.pdf",
                null,
                "application/pdf",
            ),
        )
        assertEquals(
            "a_b.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename*=UTF-8''a%E2%A6%80" +
                    "b.pdf",
                "application/pdf",
            ),
        )
        assertEquals(
            "report.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"\u23AE\u2980" +
                    "\u2AF4\u2AFE\u2224\u2226\"; " +
                    "filename=report.pdf",
                "application/pdf",
            ),
        )
        assertEquals(
            "a\u01C1b\u01C2c\u4E28d.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"a\u01C1b\u01C2c" +
                    "\u4E28d.pdf\"",
                "application/pdf",
            ),
        )
    }

    @Test
    fun testAngleBracketLookalikesSaveAsPlainInDownloadName() {
        // The mathematical and CJK angle brackets, the
        // mathematical double angle brackets, the curved
        // angle brackets, the vertical presentation
        // forms for the single and double angle
        // brackets, and the deprecated left- and
        // right-pointing angle brackets all read as the
        // less-than and greater-than signs, yet all
        // rode into the saved name whole, so a name
        // could read as carrying characters no filename
        // here accepts while being one file. They save
        // as the plain character they read as, however
        // they arrive, and a name of only them names
        // nothing and shadows no real name beside it.
        // Guillemets and a heavy angle quotation
        // ornament are spelling, not structure, and
        // stay as spelled.
        assertEquals(
            "a_b_c_d_e_f_g_h_i_j_k_l_m_n_o.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"a\u27E8b\u27E9c" +
                    "\u3008d\u3009e\u27EAf\u27EBg" +
                    "\u29FCh\u29FDi\uFE3Fj\uFE40k" +
                    "\uFE3Dl\uFE3Em\u2329n\u232Ao.pdf\"",
                "application/pdf",
            ),
        )
        assertEquals(
            "a_b.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/a%E2%9F%A8b.pdf",
                null,
                "application/pdf",
            ),
        )
        assertEquals(
            "a_b.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename*=UTF-8''a%E3%80%88" +
                    "b.pdf",
                "application/pdf",
            ),
        )
        assertEquals(
            "report.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"\u27E8\u27E9" +
                    "\u3008\u3009\u27EA\u27EB\u29FC" +
                    "\u29FD\uFE3F\uFE40\uFE3D\uFE3E" +
                    "\u2329\u232A\"; " +
                    "filename=report.pdf",
                "application/pdf",
            ),
        )
        assertEquals(
            "a\u00ABb\u00BBc\u2039d\u203Ae\u276Ef.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"a\u00ABb\u00BBc" +
                    "\u2039d\u203Ae\u276Ef.pdf\"",
                "application/pdf",
            ),
        )
    }

    @Test
    fun testRemainingPrimeLookalikesSaveAsPlainInDownloadName() {
        // The triple prime, the reversed double and
        // triple primes, and the modifier double
        // apostrophe all read as the double quote,
        // yet all four rode into the saved name whole,
        // so a name could read as carrying a character
        // no filename here accepts while being one
        // file. They save as the plain character they
        // read as, however they arrive, and a name of
        // only them names nothing and shadows no real
        // name beside it. Heavy double comma quotation
        // ornaments are spelling, not structure, and
        // stay as spelled.
        assertEquals(
            "a_b_c_d_e.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"a\u2034b\u2036c" +
                    "\u2037d\u02EEe.pdf\"",
                "application/pdf",
            ),
        )
        assertEquals(
            "a_b.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/a%E2%80%B4b.pdf",
                null,
                "application/pdf",
            ),
        )
        assertEquals(
            "a_b.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename*=UTF-8''a%CB%AE" +
                    "b.pdf",
                "application/pdf",
            ),
        )
        assertEquals(
            "report.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"\u2034\u2036" +
                    "\u2037\u02EE\"; " +
                    "filename=report.pdf",
                "application/pdf",
            ),
        )
        assertEquals(
            "a\u275Db\u275Ec.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"a\u275Db\u275Ec.pdf\"",
                "application/pdf",
            ),
        )
    }

    @Test
    fun testModifierLetterLookalikesSaveAsPlainInDownloadName() {
        // The modifier letter arrowheads, vertical
        // lines and colons all read as less-than,
        // greater-than, the vertical line or the
        // colon, yet all eight rode into the saved
        // name whole, so a name could read as
        // carrying characters no filename here
        // accepts while being one file. They save
        // as the plain character they read as,
        // however they arrive, and a name of only
        // them names nothing and shadows no real
        // name beside it. A modifier prime and a
        // turned comma are spelling, not structure,
        // and stay as spelled.
        assertEquals(
            "a_b_c_d_e_f_g_h_i.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"a\u02C2b\u02C3c" +
                    "\u02C8d\u02CCe\u02D0f\u02D1g" +
                    "\u02F8h\uA789i.pdf\"",
                "application/pdf",
            ),
        )
        assertEquals(
            "a_b.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/a%CB%88b.pdf",
                null,
                "application/pdf",
            ),
        )
        assertEquals(
            "a_b.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename*=UTF-8''a%EA%9E%89" +
                    "b.pdf",
                "application/pdf",
            ),
        )
        assertEquals(
            "report.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"\u02C2\u02C3" +
                    "\u02C8\u02CC\u02D0\u02D1\u02F8" +
                    "\uA789\"; " +
                    "filename=report.pdf",
                "application/pdf",
            ),
        )
        assertEquals(
            "a\u02B9b\u02BBc.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"a\u02B9b\u02BBc.pdf\"",
                "application/pdf",
            ),
        )
    }

    @Test
    fun testRemainingPunctuationLookalikesSaveAsPlainInDownloadName() {
        // The CJK double angle brackets, the two-dot,
        // vertical four-dot and vertical six-dot
        // punctuation and the superscript triangular
        // colons, the two asterisks aligned vertically
        // and the asterism, the double acute accents,
        // and the reversed question mark all read as
        // less-than, greater-than, the colon, the
        // asterisk, the double quote or the question
        // mark, yet all twelve rode into the saved
        // name whole, so a name could read as
        // carrying characters no filename here
        // accepts while being one file. They save
        // as the plain character they read as,
        // however they arrive, and a name of only
        // them names nothing and shadows no real
        // name beside it. An inverted question mark
        // and an Ethiopic colon are spelling, not
        // structure, and stay as spelled.
        assertEquals(
            "a_b_c_d_e_f_g_h_i_j_k_l_m.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"a\u300Ab\u300Bc" +
                    "\u205Ad\u205Ee\u2E3Df\uD801\uDF81g" +
                    "\uD801\uDF82h\u2051i\u2042j\u02DDk" +
                    "\u02F6l\u2E2Em.pdf\"",
                "application/pdf",
            ),
        )
        assertEquals(
            "a_b.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/a%E3%80%8Ab.pdf",
                null,
                "application/pdf",
            ),
        )
        assertEquals(
            "a_b.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename*=UTF-8''a%E2%81%9A" +
                    "b.pdf",
                "application/pdf",
            ),
        )
        assertEquals(
            "report.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"\u300A\u300B" +
                    "\u205A\u205E\u2E3D\uD801\uDF81" +
                    "\uD801\uDF82\u2051\u2042\u02DD" +
                    "\u02F6\u2E2E\"; " +
                    "filename=report.pdf",
                "application/pdf",
            ),
        )
        assertEquals(
            "a\u00BFb\u1365c.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"a\u00BFb\u1365c.pdf\"",
                "application/pdf",
            ),
        )
    }

    @Test
    fun testDiagonalAndArcBracketLookalikesSaveAsPlainInDownloadName() {
        // The mathematical rising and falling diagonals,
        // the OCR double backslash, the squared rising
        // and falling diagonal slashes, the angle
        // brackets with a dot, and the arc and double
        // arc less-than and greater-than brackets all
        // read as the solidus, the reverse solidus,
        // less-than or greater-than, yet all eleven
        // rode into the saved name whole, so a name
        // could read as carrying characters no
        // filename here accepts while being one file.
        // They save as the plain character they read
        // as, however they arrive, and a name of only
        // them names nothing and shadows no real name
        // beside it. Circled less-than and greater-than
        // signs are ornaments, not structure, and stay
        // as spelled.
        assertEquals(
            "a_b_c_d_e_f_g_h_i_j_k_l.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"a\u27CBb\u27CDc" +
                    "\u244Ad\u29C4e\u29C5f\u2991g" +
                    "\u2992h\u2993i\u2994j\u2995k" +
                    "\u2996l.pdf\"",
                "application/pdf",
            ),
        )
        assertEquals(
            "a_b.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/a%E2%9F%8Bb.pdf",
                null,
                "application/pdf",
            ),
        )
        assertEquals(
            "a_b.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename*=UTF-8''a%E2%A6%93" +
                    "b.pdf",
                "application/pdf",
            ),
        )
        assertEquals(
            "report.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"\u27CB\u27CD" +
                    "\u244A\u29C4\u29C5\u2991" +
                    "\u2992\u2993\u2994\u2995" +
                    "\u2996\"; " +
                    "filename=report.pdf",
                "application/pdf",
            ),
        )
        assertEquals(
            "a\u29C0b\u29C1c.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"a\u29C0b\u29C1c.pdf\"",
                "application/pdf",
            ),
        )
    }

    @Test
    fun testRemainingVerticalBarOperatorsSaveAsPlainInDownloadName() {
        // The vertical line with a middle dot, the
        // vertical bar with a horizontal stroke, the
        // vertical lines with a circle above and
        // below, the triple vertical bar with a
        // horizontal stroke, the large triple and
        // n-ary white vertical bar operators, and
        // the wiggly vertical line all read as the
        // vertical line, yet all eight rode into
        // the saved name whole, so a name could
        // read as carrying a character no filename
        // here accepts while being one file. They
        // save as the plain character they read
        // as, however they arrive, and a name of
        // only them names nothing and shadows no
        // real name beside it. The double vertical
        // line and the circled vertical bar are
        // spelling and ornament, not structure,
        // and stay as spelled.
        assertEquals(
            "a_b_c_d_e_f_g_h_i.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"a\u237Fb\u27CAc" +
                    "\u2AEFd\u2AF0e\u2AF5f\u2AFCg" +
                    "\u2AFFh\u2E3Ei.pdf\"",
                "application/pdf",
            ),
        )
        assertEquals(
            "a_b.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/a%E2%AB%BCb.pdf",
                null,
                "application/pdf",
            ),
        )
        assertEquals(
            "a_b.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename*=UTF-8''a%E2%B8%BE" +
                    "b.pdf",
                "application/pdf",
            ),
        )
        assertEquals(
            "report.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"\u237F\u27CA" +
                    "\u2AEF\u2AF0\u2AF5\u2AFC" +
                    "\u2AFF\u2E3E\"; " +
                    "filename=report.pdf",
                "application/pdf",
            ),
        )
        assertEquals(
            "a\u2016b\u29B6c.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/x",
                "attachment; filename=\"a\u2016b\u29B6c.pdf\"",
                "application/pdf",
            ),
        )
    }

    @Test
    fun testResumeIdentityReadsUrlAsLoaderReadsIt() {
        // The loader removes tabs and newlines anywhere in
        // the address and strips C0 controls and spaces at
        // its edges before loading, so a download spelled
        // with them is the same download as the clean
        // spelling. The sidecar kept the raw spelling, so
        // the clean re-tap missed its own partial and
        // started a numbered copy from scratch — and a
        // newline in the spelling broke the sidecar's two
        // lines outright, so that partial could never
        // resume at all. The identity now reads the
        // address as the loader reads it, both ways round,
        // while another address still dedups.
        val spelled =
            BrowserDownload.resolveTarget(
                tempDir,
                "report.pdf",
                " https://example.com/rep\tort.pdf\n",
                1024L,
            )
        assertEquals(
            "https://example.com/report.pdf" to 1024L,
            DownloadIdentity.readIdentity(spelled),
        )
        spelled.writeBytes(ByteArray(100))
        val resumed =
            BrowserDownload.resolveTarget(
                tempDir,
                "report.pdf",
                "https://example.com/report.pdf",
                1024L,
            )
        assertEquals(spelled, resumed)
        val respelled =
            BrowserDownload.resolveTarget(
                tempDir,
                "report.pdf",
                "\u0001https://example.com/report.pdf ",
                1024L,
            )
        assertEquals(spelled, respelled)
        val other =
            BrowserDownload.resolveTarget(
                tempDir,
                "report.pdf",
                " https://other.example/report.pdf\n",
                1024L,
            )
        assertEquals(File(tempDir, "report (1).pdf"), other)
    }

    @Test
    fun testResumeIdentityReadsBackslashAndSchemeSlashesAsLoader() {
        // The loader reads a backslash in a special-scheme
        // address as a path separator and repairs the
        // scheme's slashes however they are spelled —
        // missing, single, or extra all introduce the same
        // authority — and a scheme-relative address's extra
        // slashes likewise. The namer already judges those
        // spellings one download, but the identity sidecar
        // kept them raw, so a re-tap in the clean spelling
        // missed its own partial and started a numbered
        // copy from scratch. The identity now judges and
        // stores the address as the loader reads it, both
        // ways round. A backslash in the query is content,
        // an encoded backslash is content, a backslash in
        // a non-special scheme is content, and another
        // address still dedups.
        val spelled =
            BrowserDownload.resolveTarget(
                tempDir,
                "report.pdf",
                "https:\\\\example.com\\files\\report.pdf",
                1024L,
            )
        assertEquals(
            "https://example.com/files/report.pdf" to 1024L,
            DownloadIdentity.readIdentity(spelled),
        )
        spelled.writeBytes(ByteArray(100))
        for (spelling in listOf(
            "https://example.com/files/report.pdf",
            "https:example.com/files/report.pdf",
            "https:/example.com/files/report.pdf",
            "https:///example.com/files/report.pdf",
        )) {
            assertEquals(
                spelled,
                BrowserDownload.resolveTarget(tempDir, "report.pdf", spelling, 1024L),
            )
        }
        val queryBackslash =
            BrowserDownload.resolveTarget(
                tempDir,
                "report.pdf",
                "https://example.com/files/report.pdf?x=1\\2",
                1024L,
            )
        assertEquals(File(tempDir, "report (1).pdf"), queryBackslash)
        queryBackslash.writeBytes(ByteArray(10))
        assertEquals(
            queryBackslash,
            BrowserDownload.resolveTarget(
                tempDir,
                "report.pdf",
                "https:\\\\example.com\\files\\report.pdf?x=1\\2",
                1024L,
            ),
        )
        val encoded =
            BrowserDownload.resolveTarget(
                tempDir,
                "report.pdf",
                "https://example.com/files%5Creport.pdf",
                1024L,
            )
        assertEquals(File(tempDir, "report (2).pdf"), encoded)
        encoded.writeBytes(ByteArray(10))
        val custom =
            BrowserDownload.resolveTarget(
                tempDir,
                "report.pdf",
                "custom:\\\\example.com\\report.pdf",
                1024L,
            )
        assertEquals(File(tempDir, "report (3).pdf"), custom)
        custom.writeBytes(ByteArray(10))
        val customSlash =
            BrowserDownload.resolveTarget(
                tempDir,
                "report.pdf",
                "custom://example.com/report.pdf",
                1024L,
            )
        assertEquals(File(tempDir, "report (4).pdf"), customSlash)
        customSlash.writeBytes(ByteArray(10))
        val relative =
            BrowserDownload.resolveTarget(
                tempDir,
                "report.pdf",
                "///example.com/files/report.pdf",
                1024L,
            )
        assertEquals(File(tempDir, "report (5).pdf"), relative)
        relative.writeBytes(ByteArray(10))
        for (spelling in listOf(
            "//example.com/files/report.pdf",
            "\\\\example.com\\files\\report.pdf",
        )) {
            assertEquals(
                relative,
                BrowserDownload.resolveTarget(tempDir, "report.pdf", spelling, 1024L),
            )
        }
        val other =
            BrowserDownload.resolveTarget(
                tempDir,
                "report.pdf",
                "https:\\\\other.example\\files\\report.pdf",
                1024L,
            )
        assertEquals(File(tempDir, "report (6).pdf"), other)
    }

    @Test
    fun testResumeIdentityReadsSchemeHostAndDefaultPortAsLoader() {
        // The loader reads a special scheme and its host
        // without case and drops the scheme's default port
        // however it is spelled, so those spellings are one
        // download. The identity sidecar kept them raw, so
        // a re-tap in the clean spelling missed its own
        // partial and started a numbered copy from scratch.
        // The identity now judges and stores the address
        // as the loader reads it, both ways round. The
        // path, query, and userinfo keep their case, a
        // non-default port is content, a scheme-relative
        // address keeps its port (its scheme is not known
        // here), and another address still dedups.
        val spelled =
            BrowserDownload.resolveTarget(
                tempDir,
                "report.pdf",
                "HTTPS://EXAMPLE.COM:443/files/Report.PDF",
                1024L,
            )
        assertEquals(
            "https://example.com/files/Report.PDF" to 1024L,
            DownloadIdentity.readIdentity(spelled),
        )
        spelled.writeBytes(ByteArray(100))
        for (spelling in listOf(
            "https://example.com/files/Report.PDF",
            "Https://Example.Com:0443/files/Report.PDF",
            "https://EXAMPLE.com:/files/Report.PDF",
        )) {
            assertEquals(
                spelled,
                BrowserDownload.resolveTarget(tempDir, "report.pdf", spelling, 1024L),
            )
        }
        assertEquals(
            "http://example.com/a",
            DownloadIdentity.canonicalUrl("HTTP://EXAMPLE.COM:80/a"),
        )
        assertEquals(
            "ftp://example.com/a",
            DownloadIdentity.canonicalUrl("FTP://EXAMPLE.COM:21/a"),
        )
        assertEquals(
            "ws://example.com/a",
            DownloadIdentity.canonicalUrl("WS://EXAMPLE.COM:80/a"),
        )
        assertEquals(
            "wss://example.com/a",
            DownloadIdentity.canonicalUrl("WSS://EXAMPLE.COM:443/a"),
        )
        assertEquals(
            "https://User:Pass@example.com/a",
            DownloadIdentity.canonicalUrl("https://User:Pass@EXAMPLE.COM:443/a"),
        )
        assertEquals(
            "https://[2001:db8::1]/a",
            DownloadIdentity.canonicalUrl("https://[2001:DB8::1]:443/a"),
        )
        assertEquals(
            "//example.com:443/a",
            DownloadIdentity.canonicalUrl("//EXAMPLE.COM:443/a"),
        )
        val otherPort =
            BrowserDownload.resolveTarget(
                tempDir,
                "report.pdf",
                "https://EXAMPLE.COM:8443/files/Report.PDF",
                1024L,
            )
        assertEquals(File(tempDir, "report (1).pdf"), otherPort)
        otherPort.writeBytes(ByteArray(10))
        assertEquals(
            otherPort,
            BrowserDownload.resolveTarget(
                tempDir,
                "report.pdf",
                "https://example.com:08443/files/Report.PDF",
                1024L,
            ),
        )
        val otherCase =
            BrowserDownload.resolveTarget(
                tempDir,
                "report.pdf",
                "https://example.com/files/report.pdf",
                1024L,
            )
        assertEquals(File(tempDir, "report (2).pdf"), otherCase)
        otherCase.writeBytes(ByteArray(10))
        val other =
            BrowserDownload.resolveTarget(
                tempDir,
                "report.pdf",
                "HTTPS://OTHER.EXAMPLE:443/files/Report.PDF",
                1024L,
            )
        assertEquals(File(tempDir, "report (3).pdf"), other)
    }

    @Test
    fun testResumeIdentityResolvesDotSegmentsAsLoader() {
        // The loader resolves dot segments before loading
        // and gives an address with no path the root path,
        // so those spellings are one download. The identity
        // sidecar kept them raw, so a re-tap in the clean
        // spelling missed its own partial and started a
        // numbered copy from scratch. The identity now
        // judges and stores the address as the loader reads
        // it, both ways round. A dot segment carrying path
        // parameters is content to the loader, an empty
        // segment is a segment, and another address still
        // dedups.
        val spelled =
            BrowserDownload.resolveTarget(
                tempDir,
                "report.pdf",
                "https://example.com/files/../report.pdf",
                1024L,
            )
        assertEquals(
            "https://example.com/report.pdf" to 1024L,
            DownloadIdentity.readIdentity(spelled),
        )
        spelled.writeBytes(ByteArray(100))
        for (spelling in listOf(
            "https://example.com/report.pdf",
            "https://example.com/./report.pdf",
            "https://example.com/files/%2e%2e/report.pdf",
            "https://example.com/a/b/../../report.pdf",
            "https://example.com/%2E/report.pdf",
        )) {
            assertEquals(
                spelled,
                BrowserDownload.resolveTarget(tempDir, "report.pdf", spelling, 1024L),
            )
        }
        assertEquals(
            "https://example.com/",
            DownloadIdentity.canonicalUrl("https://example.com"),
        )
        assertEquals(
            "https://example.com/?x=1",
            DownloadIdentity.canonicalUrl("https://example.com?x=1"),
        )
        assertEquals(
            "//example.com/",
            DownloadIdentity.canonicalUrl("//example.com"),
        )
        assertEquals(
            "https://example.com/files/",
            DownloadIdentity.canonicalUrl("https://example.com/files/."),
        )
        assertEquals(
            "https://example.com/files/",
            DownloadIdentity.canonicalUrl(
                "https://example.com/files/report.pdf/..",
            ),
        )
        assertEquals(
            "https://example.com/a/",
            DownloadIdentity.canonicalUrl("https://example.com/a//.."),
        )
        assertEquals(
            "https://example.com/a//",
            DownloadIdentity.canonicalUrl("https://example.com/a//."),
        )
        val parameterDot =
            BrowserDownload.resolveTarget(
                tempDir,
                "report.pdf",
                "https://example.com/files/..;jsessionid=x/report.pdf",
                1024L,
            )
        assertEquals(File(tempDir, "report (1).pdf"), parameterDot)
        parameterDot.writeBytes(ByteArray(10))
        val emptySegment =
            BrowserDownload.resolveTarget(
                tempDir,
                "report.pdf",
                "https://example.com//report.pdf",
                1024L,
            )
        assertEquals(File(tempDir, "report (2).pdf"), emptySegment)
        emptySegment.writeBytes(ByteArray(10))
        val other =
            BrowserDownload.resolveTarget(
                tempDir,
                "report.pdf",
                "https://other.example/files/../report.pdf",
                1024L,
            )
        assertEquals(File(tempDir, "report (3).pdf"), other)
    }

    @Test
    fun testResumeIdentityIgnoresFragmentAsLoaderDoes() {
        // The fragment is never sent to the server: it
        // names a place inside the file, so a link to
        // report.pdf#page=2 fetches the same bytes as the
        // bare address. The identity sidecar kept the
        // fragment raw, so a re-tap without it (or at
        // another page) missed its own partial and started
        // a numbered copy from scratch. The identity now
        // judges and stores the address without its
        // fragment, both ways round. The query is sent, so
        // a different query — an empty one included — is
        // content, an encoded hash is content, and another
        // address still dedups.
        val spelled =
            BrowserDownload.resolveTarget(
                tempDir,
                "report.pdf",
                "https://example.com/report.pdf#page=2",
                1024L,
            )
        assertEquals(
            "https://example.com/report.pdf" to 1024L,
            DownloadIdentity.readIdentity(spelled),
        )
        spelled.writeBytes(ByteArray(100))
        for (spelling in listOf(
            "https://example.com/report.pdf",
            "https://example.com/report.pdf#page=9",
            "https://example.com/report.pdf#",
        )) {
            assertEquals(
                spelled,
                BrowserDownload.resolveTarget(tempDir, "report.pdf", spelling, 1024L),
            )
        }
        assertEquals(
            "https://example.com/report.pdf?x=1",
            DownloadIdentity.canonicalUrl(
                "https://example.com/report.pdf?x=1#page=2",
            ),
        )
        assertEquals(
            "//example.com/report.pdf",
            DownloadIdentity.canonicalUrl("//example.com/report.pdf#page=2"),
        )
        val emptyQuery =
            BrowserDownload.resolveTarget(
                tempDir,
                "report.pdf",
                "https://example.com/report.pdf?",
                1024L,
            )
        assertEquals(File(tempDir, "report (1).pdf"), emptyQuery)
        emptyQuery.writeBytes(ByteArray(10))
        val encodedHash =
            BrowserDownload.resolveTarget(
                tempDir,
                "report.pdf",
                "https://example.com/report%23x.pdf",
                1024L,
            )
        assertEquals(File(tempDir, "report (2).pdf"), encodedHash)
        encodedHash.writeBytes(ByteArray(10))
        val otherQuery =
            BrowserDownload.resolveTarget(
                tempDir,
                "report.pdf",
                "https://example.com/report.pdf?x=1#page=2",
                1024L,
            )
        assertEquals(File(tempDir, "report (3).pdf"), otherQuery)
    }

    @Test
    fun testResumeIdentityReadsPercentHexCaseAsOneByte() {
        // A percent triplet names one byte whatever case
        // its hex digits carry: %2f and %2F are the same
        // encoded slash to the server, in the path, the
        // query, and the userinfo alike. The identity
        // sidecar kept the spelling raw, so a re-tap
        // spelled the other way missed its own partial
        // and started a numbered copy from scratch. The
        // identity now judges and stores the triplet in
        // one case, both ways round. A percent that
        // names no byte (%zz, a lone %) is content as
        // spelled, an encoded character is not its
        // decoded spelling, and a different byte still
        // dedups.
        val spelled =
            BrowserDownload.resolveTarget(
                tempDir,
                "report.pdf",
                "https://%7aser@example.com/files%2freport%2epdf?x=%3f",
                1024L,
            )
        assertEquals(
            "https://%7Aser@example.com/files%2Freport%2Epdf?x=%3F" to 1024L,
            DownloadIdentity.readIdentity(spelled),
        )
        spelled.writeBytes(ByteArray(100))
        for (spelling in listOf(
            "https://%7Aser@example.com/files%2Freport%2Epdf?x=%3F",
        )) {
            assertEquals(
                spelled,
                BrowserDownload.resolveTarget(tempDir, "report.pdf", spelling, 1024L),
            )
        }
        assertEquals(
            "//example.com/files%2Freport.pdf",
            DownloadIdentity.canonicalUrl("//example.com/files%2freport.pdf"),
        )
        assertEquals(
            "https://example.com/%zz%2",
            DownloadIdentity.canonicalUrl("https://example.com/%zz%2"),
        )
        val decoded =
            BrowserDownload.resolveTarget(
                tempDir,
                "report.pdf",
                "https://%7aser@example.com/files/report.pdf?x=?",
                1024L,
            )
        assertEquals(File(tempDir, "report (1).pdf"), decoded)
        decoded.writeBytes(ByteArray(10))
        val otherByte =
            BrowserDownload.resolveTarget(
                tempDir,
                "report.pdf",
                "https://%7aser@example.com/files%5creport%2epdf?x=%3f",
                1024L,
            )
        assertEquals(File(tempDir, "report (2).pdf"), otherByte)
    }

    @Test
    fun testResumeIdentityDropsEmptyUserinfoAsLoaderDoes() {
        // An empty username with no password (or an empty
        // one) names nobody: the loader drops the whole
        // userinfo, and an empty password drops its colon,
        // so https://@example.com, https://:@example.com
        // and the bare address fetch the same bytes, as do
        // user:@ and user@. The identity sidecar kept the
        // spelling raw, so a clean re-tap missed its own
        // partial and started a numbered copy from scratch.
        // The identity now judges and stores the address
        // without the empty parts, both ways round. A real
        // password with an empty username is content, an
        // encoded at-sign is a real username, and a stated
        // user and password stay as spelled.
        val spelled =
            BrowserDownload.resolveTarget(
                tempDir,
                "report.pdf",
                "https://@example.com/report.pdf",
                1024L,
            )
        assertEquals(
            "https://example.com/report.pdf" to 1024L,
            DownloadIdentity.readIdentity(spelled),
        )
        spelled.writeBytes(ByteArray(100))
        for (spelling in listOf(
            "https://example.com/report.pdf",
            "https://:@example.com/report.pdf",
        )) {
            assertEquals(
                spelled,
                BrowserDownload.resolveTarget(tempDir, "report.pdf", spelling, 1024L),
            )
        }
        assertEquals(
            "//example.com/report.pdf",
            DownloadIdentity.canonicalUrl("//:@example.com/report.pdf"),
        )
        val named =
            BrowserDownload.resolveTarget(
                tempDir,
                "report.pdf",
                "https://user:@example.com/report.pdf",
                1024L,
            )
        assertEquals(File(tempDir, "report (1).pdf"), named)
        assertEquals(
            "https://user@example.com/report.pdf" to 1024L,
            DownloadIdentity.readIdentity(named),
        )
        named.writeBytes(ByteArray(10))
        assertEquals(
            named,
            BrowserDownload.resolveTarget(
                tempDir,
                "report.pdf",
                "https://user@example.com/report.pdf",
                1024L,
            ),
        )
        assertEquals(
            "https://user:pass@example.com/report.pdf",
            DownloadIdentity.canonicalUrl(
                "https://user:pass@example.com/report.pdf",
            ),
        )
        val passwordOnly =
            BrowserDownload.resolveTarget(
                tempDir,
                "report.pdf",
                "https://:pass@example.com/report.pdf",
                1024L,
            )
        assertEquals(File(tempDir, "report (2).pdf"), passwordOnly)
        passwordOnly.writeBytes(ByteArray(10))
        val encodedAt =
            BrowserDownload.resolveTarget(
                tempDir,
                "report.pdf",
                "https://%40@example.com/report.pdf",
                1024L,
            )
        assertEquals(File(tempDir, "report (3).pdf"), encodedAt)
    }

    @Test
    fun testResumeIdentityReadsIdnHostAsLoaderDoes() {
        // A host written in its own script and the same host
        // in punycode are one host to the loader: it converts
        // the script spelling before connecting, case and
        // the ideographic full stop as a label separator
        // included. The identity sidecar kept the spelling
        // raw, so a re-tap spelled the other way missed its
        // own partial and started a numbered copy from
        // scratch. The identity now judges and stores the
        // punycode spelling, both ways round, while a host
        // whose script spelling the platform converter reads
        // differently from the loader (the sharp s, which
        // the loader keeps distinct from a double s) stays
        // as spelled rather than merging two hosts, and a
        // different host still dedups.
        val spelled =
            BrowserDownload.resolveTarget(
                tempDir,
                "report.pdf",
                "https://münchen.de/report.pdf",
                1024L,
            )
        assertEquals(
            "https://xn--mnchen-3ya.de/report.pdf" to 1024L,
            DownloadIdentity.readIdentity(spelled),
        )
        spelled.writeBytes(ByteArray(100))
        for (spelling in listOf(
            "https://xn--mnchen-3ya.de/report.pdf",
            "https://MÜNCHEN.DE/report.pdf",
            "https://münchen。de/report.pdf",
        )) {
            assertEquals(
                spelled,
                BrowserDownload.resolveTarget(tempDir, "report.pdf", spelling, 1024L),
            )
        }
        assertEquals(
            "//xn--bcher-kva.example/report.pdf",
            DownloadIdentity.canonicalUrl("//bücher.example/report.pdf"),
        )
        assertEquals(
            "https://xn--wgv71a119e.jp/report.pdf",
            DownloadIdentity.canonicalUrl("https://日本語.jp/report.pdf"),
        )
        assertEquals(
            "https://example.com/report.pdf",
            DownloadIdentity.canonicalUrl("https://example。com/report.pdf"),
        )
        assertEquals(
            "https://faß.de/report.pdf",
            DownloadIdentity.canonicalUrl("https://faß.de/report.pdf"),
        )
        val otherHost =
            BrowserDownload.resolveTarget(
                tempDir,
                "report.pdf",
                "https://fass.de/report.pdf",
                1024L,
            )
        assertEquals(File(tempDir, "report (1).pdf"), otherHost)
    }

    @Test
    fun testResumeIdentityReadsPercentSpelledHostAsLoaderDoes() {
        // A percent-spelled host and the same host spelled
        // plain are one host to the loader: it decodes the
        // percent spellings before connecting — an encoded
        // letter, an encoded dot between labels, and an
        // encoded script spelling it then converts to
        // punycode included. The identity sidecar kept the
        // spelling raw, so a re-tap spelled the other way
        // missed its own partial and started a numbered copy
        // from scratch. The identity now judges and stores
        // the decoded spelling, both ways round, while a
        // spelling that decodes to a character no host may
        // carry, a percent naming no byte, and a double
        // encoding stay as spelled, and a different host
        // still dedups.
        val spelled =
            BrowserDownload.resolveTarget(
                tempDir,
                "report.pdf",
                "https://%65xample.com/report.pdf",
                1024L,
            )
        assertEquals(
            "https://example.com/report.pdf" to 1024L,
            DownloadIdentity.readIdentity(spelled),
        )
        spelled.writeBytes(ByteArray(100))
        for (spelling in listOf(
            "https://example.com/report.pdf",
            "https://example%2ecom/report.pdf",
            "https://EXAMPLE%2ECOM/report.pdf",
        )) {
            assertEquals(
                spelled,
                BrowserDownload.resolveTarget(tempDir, "report.pdf", spelling, 1024L),
            )
        }
        assertEquals(
            "https://xn--mnchen-3ya.de/report.pdf",
            DownloadIdentity.canonicalUrl("https://m%C3%BCnchen.de/report.pdf"),
        )
        assertEquals(
            "https://faß.de/report.pdf",
            DownloadIdentity.canonicalUrl("https://fa%C3%9F.de/report.pdf"),
        )
        assertEquals(
            "https://127.0.0.1/report.pdf",
            DownloadIdentity.canonicalUrl("https://127%2e0%2e0%2e1/report.pdf"),
        )
        assertEquals(
            "https://exam%2Fple.com/report.pdf",
            DownloadIdentity.canonicalUrl("https://exam%2fple.com/report.pdf"),
        )
        assertEquals(
            "https://exam%20ple.com/report.pdf",
            DownloadIdentity.canonicalUrl("https://exam%20ple.com/report.pdf"),
        )
        assertEquals(
            "https://example%252ecom/report.pdf",
            DownloadIdentity.canonicalUrl("https://example%252ecom/report.pdf"),
        )
        assertEquals(
            "https://%zz.com/report.pdf",
            DownloadIdentity.canonicalUrl("https://%zz.com/report.pdf"),
        )
        val otherHost =
            BrowserDownload.resolveTarget(
                tempDir,
                "report.pdf",
                "https://other.example/report.pdf",
                1024L,
            )
        assertEquals(File(tempDir, "report (1).pdf"), otherHost)
    }

    @Test
    fun testResumeIdentityReadsIpv4SpellingsAsLoaderDoes() {
        // An IPv4 address spelled short, in hex, in octal,
        // or as one number is the same address to the
        // loader: it reads 127.1, 0x7f.1, 0177.0.0.1, and
        // 2130706433 all as 127.0.0.1 before connecting, a
        // trailing dot included. The identity sidecar kept
        // the spelling raw, so a re-tap spelled the other
        // way missed its own partial and started a numbered
        // copy from scratch. The identity now judges and
        // stores the four-part decimal spelling, both ways
        // round, while a spelling the loader refuses — a
        // part past its range, an octal part carrying an
        // 8, too many parts, an empty part — and a name
        // that merely ends in a number stay as spelled,
        // and a different address still dedups.
        val spelled =
            BrowserDownload.resolveTarget(
                tempDir,
                "report.pdf",
                "https://127.1/report.pdf",
                1024L,
            )
        assertEquals(
            "https://127.0.0.1/report.pdf" to 1024L,
            DownloadIdentity.readIdentity(spelled),
        )
        spelled.writeBytes(ByteArray(100))
        for (spelling in listOf(
            "https://127.0.0.1/report.pdf",
            "https://0x7f.1/report.pdf",
            "https://0177.0.0.1/report.pdf",
            "https://2130706433/report.pdf",
            "https://127.0.0.1./report.pdf",
        )) {
            assertEquals(
                spelled,
                BrowserDownload.resolveTarget(tempDir, "report.pdf", spelling, 1024L),
            )
        }
        for ((spelling, canonical) in listOf(
            "https://0300.0250.0.1/report.pdf" to "https://192.168.0.1/report.pdf",
            "https://3232235521/report.pdf" to "https://192.168.0.1/report.pdf",
            "https://0xc0.0250.0.1/report.pdf" to "https://192.168.0.1/report.pdf",
            "https://1.2.65535/report.pdf" to "https://1.2.255.255/report.pdf",
            "https://1.16777215/report.pdf" to "https://1.255.255.255/report.pdf",
            "https://4294967295/report.pdf" to "https://255.255.255.255/report.pdf",
            "https://0x/report.pdf" to "https://0.0.0.0/report.pdf",
            "https://1.2.3.0x/report.pdf" to "https://1.2.3.0/report.pdf",
            "https://%31%32%37.1/report.pdf" to "https://127.0.0.1/report.pdf",
            "https://１２７.1/report.pdf" to "https://127.0.0.1/report.pdf",
            "https://256.0.0.1/report.pdf" to "https://256.0.0.1/report.pdf",
            "https://1.2.3.256/report.pdf" to "https://1.2.3.256/report.pdf",
            "https://1.2.65536/report.pdf" to "https://1.2.65536/report.pdf",
            "https://4294967296/report.pdf" to "https://4294967296/report.pdf",
            "https://08.0.0.1/report.pdf" to "https://08.0.0.1/report.pdf",
            "https://1.2.3.4.5/report.pdf" to "https://1.2.3.4.5/report.pdf",
            "https://example.123/report.pdf" to "https://example.123/report.pdf",
            "https://127..0.1/report.pdf" to "https://127..0.1/report.pdf",
            "https://127.0.0.1../report.pdf" to "https://127.0.0.1../report.pdf",
            "https://1.2.3.-4/report.pdf" to "https://1.2.3.-4/report.pdf",
            "https://123.example.com/report.pdf" to "https://123.example.com/report.pdf",
        )) {
            assertEquals(canonical, DownloadIdentity.canonicalUrl(spelling))
        }
        val otherHost =
            BrowserDownload.resolveTarget(
                tempDir,
                "report.pdf",
                "https://127.0.0.2/report.pdf",
                1024L,
            )
        assertEquals(File(tempDir, "report (1).pdf"), otherHost)
    }

    @Test
    fun testResumeIdentityReadsIpv6SpellingsAsLoaderDoes() {
        // A bracketed IPv6 address spelled in full, with
        // leading zeros or uppercase hex, or with its
        // last bytes as a dotted IPv4 tail is the same
        // address to the loader: it reads
        // [0:0:0:0:0:0:0:1] as [::1] and
        // [::ffff:127.0.0.1] as [::ffff:7f00:1] before
        // connecting. The identity sidecar kept the
        // spelling raw (case aside), so a re-tap spelled
        // the other way missed its own partial and
        // started a numbered copy from scratch. The
        // identity now judges and stores the loader's
        // compressed spelling, both ways round, while a
        // spelling the loader refuses — a zone id, a
        // piece past four hex digits, too many pieces, a
        // doubled compression, a short or leading-zero
        // IPv4 tail — stays as spelled, and a different
        // address still dedups.
        val spelled =
            BrowserDownload.resolveTarget(
                tempDir,
                "report.pdf",
                "https://[0:0:0:0:0:0:0:1]/report.pdf",
                1024L,
            )
        assertEquals(
            "https://[::1]/report.pdf" to 1024L,
            DownloadIdentity.readIdentity(spelled),
        )
        spelled.writeBytes(ByteArray(100))
        for (spelling in listOf(
            "https://[::1]/report.pdf",
            "https://[0000::0001]/report.pdf",
            "https://[0::1]/report.pdf",
        )) {
            assertEquals(
                spelled,
                BrowserDownload.resolveTarget(tempDir, "report.pdf", spelling, 1024L),
            )
        }
        for ((spelling, canonical) in listOf(
            "https://[::]/report.pdf" to "https://[::]/report.pdf",
            "https://[0:0:0:0:0:0:0:0]/report.pdf" to "https://[::]/report.pdf",
            "https://[2001:0DB8:0000:0000:0000:ff00:0042:8329]/report.pdf" to
                "https://[2001:db8::ff00:42:8329]/report.pdf",
            "https://[::ffff:127.0.0.1]/report.pdf" to
                "https://[::ffff:7f00:1]/report.pdf",
            "https://[0:0:0:0:0:ffff:127.0.0.1]/report.pdf" to
                "https://[::ffff:7f00:1]/report.pdf",
            "https://[::13.1.2.3]/report.pdf" to "https://[::d01:203]/report.pdf",
            "https://[1:0:0:2:0:0:0:3]/report.pdf" to
                "https://[1:0:0:2::3]/report.pdf",
            "https://[1::2:0:0:0:3]/report.pdf" to
                "https://[1:0:0:2::3]/report.pdf",
            "https://[0:0:1:0:0:2:0:0]/report.pdf" to
                "https://[::1:0:0:2:0:0]/report.pdf",
            "https://[1:0:2:3:4:5:6:7]/report.pdf" to
                "https://[1:0:2:3:4:5:6:7]/report.pdf",
            "https://[1:2:3:4:5:6:7::]/report.pdf" to
                "https://[1:2:3:4:5:6:7:0]/report.pdf",
            "https://[fe80::1%25eth0]/report.pdf" to
                "https://[fe80::1%25eth0]/report.pdf",
            "https://[12345::]/report.pdf" to "https://[12345::]/report.pdf",
            "https://[1:2:3:4:5:6:7:8:9]/report.pdf" to
                "https://[1:2:3:4:5:6:7:8:9]/report.pdf",
            "https://[1::2::3]/report.pdf" to "https://[1::2::3]/report.pdf",
            "https://[::ffff:127.1]/report.pdf" to
                "https://[::ffff:127.1]/report.pdf",
            "https://[::ffff:0127.0.0.1]/report.pdf" to
                "https://[::ffff:0127.0.0.1]/report.pdf",
            "https://[::ffff:256.0.0.1]/report.pdf" to
                "https://[::ffff:256.0.0.1]/report.pdf",
            "https://[v1.fe80]/report.pdf" to "https://[v1.fe80]/report.pdf",
            "https://[127.0.0.1::]/report.pdf" to
                "https://[127.0.0.1::]/report.pdf",
        )) {
            assertEquals(canonical, DownloadIdentity.canonicalUrl(spelling))
        }
        val otherHost =
            BrowserDownload.resolveTarget(
                tempDir,
                "report.pdf",
                "https://[::2]/report.pdf",
                1024L,
            )
        assertEquals(File(tempDir, "report (1).pdf"), otherHost)
    }

    @Test
    fun testResumeIdentityEncodesCharactersAsLoaderDoes() {
        // A character the loader cannot send as spelled
        // is percent-encoded before fetching: a space or
        // a letter in its own script in the path, query,
        // or userinfo loads in its encoded spelling, so
        // the spelled and encoded addresses fetch the
        // same bytes. The identity sidecar kept the
        // spelling raw, so a re-tap spelled the other
        // way missed its own partial and started a
        // numbered copy from scratch. The identity now
        // judges and stores the encoded spelling, both
        // ways round — each part encoding the characters
        // the loader encodes there — while a character
        // the loader sends as spelled in that part (a
        // vertical bar in the path, a caret in the
        // query, a plus anywhere) stays content, and a
        // different address still dedups.
        val spelled =
            BrowserDownload.resolveTarget(
                tempDir,
                "my file.pdf",
                "https://example.com/my file.pdf",
                1024L,
            )
        assertEquals(
            "https://example.com/my%20file.pdf" to 1024L,
            DownloadIdentity.readIdentity(spelled),
        )
        spelled.writeBytes(ByteArray(100))
        for (spelling in listOf(
            "https://example.com/my%20file.pdf",
            "https://example.com/my file.pdf",
        )) {
            assertEquals(
                spelled,
                BrowserDownload.resolveTarget(tempDir, "my file.pdf", spelling, 1024L),
            )
        }
        for ((spelling, canonical) in listOf(
            "https://example.com/café.pdf" to
                "https://example.com/caf%C3%A9.pdf",
            "https://example.com/😀.pdf" to
                "https://example.com/%F0%9F%98%80.pdf",
            "https://example.com/a\"b<c>d`e^f{g}h.pdf" to
                "https://example.com/a%22b%3Cc%3Ed%60e%5Ef%7Bg%7Dh.pdf",
            "https://example.com/a|b.pdf" to
                "https://example.com/a|b.pdf",
            "https://example.com/a+b.pdf" to
                "https://example.com/a+b.pdf",
            "https://example.com/report.pdf?q=a b" to
                "https://example.com/report.pdf?q=a%20b",
            "https://example.com/report.pdf?q=café" to
                "https://example.com/report.pdf?q=caf%C3%A9",
            "https://example.com/report.pdf?q=a'b<c>\"d" to
                "https://example.com/report.pdf?q=a%27b%3Cc%3E%22d",
            "https://example.com/report.pdf?q=a|b^c`d{e}f" to
                "https://example.com/report.pdf?q=a|b^c`d{e}f",
            "https://example.com/report.pdf?q=a+b" to
                "https://example.com/report.pdf?q=a+b",
            "https://user name:pa ss@example.com/report.pdf" to
                "https://user%20name:pa%20ss@example.com/report.pdf",
            "https://üser@example.com/report.pdf" to
                "https://%C3%BCser@example.com/report.pdf",
            "https://us|er@example.com/report.pdf" to
                "https://us%7Cer@example.com/report.pdf",
            "https://user:pa:ss@example.com/report.pdf" to
                "https://user:pa%3Ass@example.com/report.pdf",
        )) {
            assertEquals(canonical, DownloadIdentity.canonicalUrl(spelling))
        }
        val otherFile =
            BrowserDownload.resolveTarget(
                tempDir,
                "my file.pdf",
                "https://example.com/other file.pdf",
                1024L,
            )
        assertEquals(File(tempDir, "my file (1).pdf"), otherFile)
    }

    @Test
    fun testMimeExtensionReadsRemainingStructuredSuffixes() {
        // A structured suffix names the format inside a
        // type nobody listed, but only three were read —
        // +json, +xml and +zip — so a download typed with
        // one of the other registered suffixes saved
        // extensionless when the server named it without
        // one, or served it from the site root where the
        // type names it: a vendor CBOR or YAML document,
        // a gzip- or zstd-compressed bundle, a JWT, a
        // SQLite database, a BER or DER encoding, a Fast
        // Infoset or WBXML document. Those suffixes now
        // name the extension their format is opened by —
        // gzip as the .gz its own type saves with, zstd
        // as .zst, sqlite as the .sqlite3 its own type
        // saves with, Fast Infoset as .finf, WBXML as
        // .wbxml — and the plain types for the same
        // formats name theirs too, the sloppy YAML and
        // zstd spellings servers send included. A type
        // with its own extension still keeps it over its
        // suffix, and a suffix nobody registered still
        // names nothing.
        val known =
            mapOf(
                "application/vnd.example+cbor" to "cbor",
                "application/vnd.example+yaml" to "yaml",
                "application/vnd.example+gzip" to "gz",
                "application/vnd.example+zstd" to "zst",
                "application/vnd.example+jwt" to "jwt",
                "application/vnd.example+sqlite" to "sqlite3",
                "application/vnd.example+ber" to "ber",
                "application/vnd.example+der" to "der",
                "application/vnd.example+fastinfoset" to "finf",
                "application/vnd.example+wbxml" to "wbxml",
                "application/cbor" to "cbor",
                "application/yaml" to "yaml",
                "text/yaml" to "yaml",
                "application/x-yaml" to "yaml",
                "application/zstd" to "zst",
                "application/x-zstd" to "zst",
                "application/jwt" to "jwt",
                "application/geo+json" to "geojson",
            )
        for ((mime, extension) in known) {
            assertEquals(mime, extension, BrowserDownload.mimeExtension(mime))
        }
        assertEquals("", BrowserDownload.mimeExtension("application/vnd.example+unknown"))
        assertEquals(
            "download.yaml",
            BrowserDownload.filenameFor(
                "https://example.com?get=1",
                null,
                "application/vnd.example+yaml",
            ),
        )
        assertEquals(
            "bundle.gz",
            BrowserDownload.filenameFor(
                "https://example.com/bundle",
                null,
                "application/vnd.example+gzip",
            ),
        )
        assertEquals(
            "report.pdf",
            BrowserDownload.filenameFor(
                "https://example.com/report.pdf",
                null,
                "application/vnd.example+yaml",
            ),
        )
    }

    @Test
    fun testMimeExtensionKeepsOwnExtensionOverSuffix() {
        // A listed type keeps its own extension over its
        // structured suffix — an epub is not a zip, an
        // svg is not an xml — but the rest of that family
        // was unlisted, so judged by the suffix alone an
        // XHTML page, a comic book, a FictionBook, a
        // DASH manifest, a GPX track, a KML place, a
        // glTF model and a web app manifest saved as
        // plain xml, zip or json when the server named
        // them without an extension, or served them from
        // the site root where the type names them, and
        // the app that opens them by extension never saw
        // them. They now save with their own, the plain
        // companion types servers send for the same files
        // included, a name already carrying the long
        // manifest extension gains no second, and a
        // vendor type still reads by its suffix.
        val known =
            mapOf(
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
            )
        for ((mime, extension) in known) {
            assertEquals(mime, extension, BrowserDownload.mimeExtension(mime))
        }
        assertEquals("json", BrowserDownload.mimeExtension("application/vnd.example+json"))
        assertEquals(
            "download.cbz",
            BrowserDownload.filenameFor(
                "https://example.com?get=1",
                null,
                "application/vnd.comicbook+zip",
            ),
        )
        assertEquals(
            "manifest.webmanifest",
            BrowserDownload.filenameFor(
                "https://example.com/manifest",
                null,
                "application/manifest+json",
            ),
        )
        assertEquals(
            "app.webmanifest",
            BrowserDownload.filenameFor(
                "https://example.com/app.webmanifest",
                null,
                "application/manifest+json",
            ),
        )
        assertEquals(
            "track.gpx",
            BrowserDownload.filenameFor(
                "https://example.com/track",
                null,
                "application/gpx+xml",
            ),
        )
    }

    @Test
    fun testMimeExtensionNamesInstallersAndPackages() {
        // The Android package and the AppImage named
        // their extensions, but the rest of the installer
        // family did not: a Debian or Red Hat package, a
        // Mac disk image or installer package, a Windows
        // installer, cabinet or program, an iOS app or a
        // disc image served without an extension in its
        // name — or from the site root, where the type
        // names it — saved extensionless (the Apple
        // installer package even saved as plain xml by
        // its suffix), and nothing on the phone or a PC
        // would open it by extension. The archive
        // companions beside tar and the compressors
        // already listed name theirs too, and a name
        // already carrying its extension gains no second.
        val known =
            mapOf(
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
            )
        for ((mime, extension) in known) {
            assertEquals(mime, extension, BrowserDownload.mimeExtension(mime))
        }
        assertEquals(
            "download.deb",
            BrowserDownload.filenameFor(
                "https://example.com?get=1",
                null,
                "application/vnd.debian.binary-package",
            ),
        )
        assertEquals(
            "installer.pkg",
            BrowserDownload.filenameFor(
                "https://example.com/installer",
                null,
                "application/vnd.apple.installer+xml",
            ),
        )
        assertEquals(
            "setup.deb",
            BrowserDownload.filenameFor(
                "https://example.com/setup.deb",
                null,
                "application/vnd.debian.binary-package",
            ),
        )
    }

    @Test
    fun testMimeExtensionNamesMediaCompanions() {
        // The common picture, sound and movie types named
        // their extensions, but their companions did not:
        // a JPEG XL, Photoshop or GIMP picture, an AIFF,
        // AU, CAF or Windows Media sound, or a Flash,
        // Windows Media, M4V, transport-stream, 3GPP2 or
        // ASF movie served without an extension in its
        // name — or from the site root, where the type
        // names it — saved extensionless, and nothing
        // would open it by extension. The portable
        // pixmap family and the X bitmaps name theirs
        // too, and a name already carrying its extension
        // gains no second.
        val known =
            mapOf(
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
            )
        for ((mime, extension) in known) {
            assertEquals(mime, extension, BrowserDownload.mimeExtension(mime))
        }
        assertEquals(
            "download.jxl",
            BrowserDownload.filenameFor(
                "https://example.com?get=1",
                null,
                "image/jxl",
            ),
        )
        assertEquals(
            "movie.ts",
            BrowserDownload.filenameFor(
                "https://example.com/movie",
                null,
                "video/mp2t",
            ),
        )
        assertEquals(
            "photo.jxl",
            BrowserDownload.filenameFor(
                "https://example.com/photo.jxl",
                null,
                "image/jxl",
            ),
        )
    }

    @Test
    fun testMimeExtensionNamesDocumentCompanions() {
        // The common office documents and the epub/mobi
        // books named their extensions, but their
        // companions did not: an OpenDocument drawing,
        // formula or template, a macro-enabled, template
        // or slideshow Office file, a Visio drawing, an
        // Access database, a Publisher or OneNote file,
        // or a Kindle book served without an extension
        // in its name — or from the site root, where the
        // type names it — saved extensionless, and
        // nothing would open it by extension. A name
        // already carrying its extension gains no second.
        val known =
            mapOf(
                "application/vnd.oasis.opendocument.graphics" to "odg",
                "application/vnd.oasis.opendocument.formula" to "odf",
                "application/vnd.oasis.opendocument.text-template" to "ott",
                "application/vnd.oasis.opendocument.spreadsheet-template" to "ots",
                "application/vnd.oasis.opendocument.presentation-template" to "otp",
                "application/vnd.oasis.opendocument.graphics-template" to "otg",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.template" to "dotx",
                "application/vnd.ms-word.document.macroEnabled.12" to "docm",
                "application/vnd.ms-word.template.macroEnabled.12" to "dotm",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.template" to "xltx",
                "application/vnd.ms-excel.sheet.macroEnabled.12" to "xlsm",
                "application/vnd.ms-excel.template.macroEnabled.12" to "xltm",
                "application/vnd.ms-excel.sheet.binary.macroEnabled.12" to "xlsb",
                "application/vnd.openxmlformats-officedocument.presentationml.template" to "potx",
                "application/vnd.openxmlformats-officedocument.presentationml.slideshow" to "ppsx",
                "application/vnd.ms-powerpoint.presentation.macroEnabled.12" to "pptm",
                "application/vnd.ms-powerpoint.slideshow.macroEnabled.12" to "ppsm",
                "application/vnd.visio" to "vsd",
                "application/vnd.ms-visio.drawing" to "vsdx",
                "application/vnd.ms-access" to "mdb",
                "application/x-msaccess" to "mdb",
                "application/x-mspublisher" to "pub",
                "application/onenote" to "one",
                "application/vnd.amazon.ebook" to "azw",
                "application/vnd.amazon.mobi8-ebook" to "azw3",
            )
        for ((mime, extension) in known) {
            assertEquals(mime, extension, BrowserDownload.mimeExtension(mime))
        }
        assertEquals(
            "download.azw3",
            BrowserDownload.filenameFor(
                "https://example.com?get=1",
                null,
                "application/vnd.amazon.mobi8-ebook",
            ),
        )
        assertEquals(
            "drawing.odg",
            BrowserDownload.filenameFor(
                "https://example.com/drawing",
                null,
                "application/vnd.oasis.opendocument.graphics",
            ),
        )
        assertEquals(
            "book.azw3",
            BrowserDownload.filenameFor(
                "https://example.com/book.azw3",
                null,
                "application/vnd.amazon.mobi8-ebook",
            ),
        )
    }

    @Test
    fun testMimeExtensionNamesCodeAndDataCompanions() {
        // Plain text, HTML, CSS, JavaScript, Markdown and
        // CSV named their extensions, but their code and
        // data companions did not: a Python, Java, C, C++,
        // shell, PHP, Ruby, Go, Rust, TypeScript or Perl
        // source, a SQL or TOML file, a TeX document, a
        // tab-separated table, an ini file or a log served
        // without an extension in its name — or from the
        // site root, where the type names it — saved
        // extensionless, and nothing would open it by
        // extension. A name already carrying its extension
        // gains no second.
        val known =
            mapOf(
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
            )
        for ((mime, extension) in known) {
            assertEquals(mime, extension, BrowserDownload.mimeExtension(mime))
        }
        assertEquals(
            "download.py",
            BrowserDownload.filenameFor(
                "https://example.com?get=1",
                null,
                "text/x-python",
            ),
        )
        assertEquals(
            "query.sql",
            BrowserDownload.filenameFor(
                "https://example.com/query",
                null,
                "application/sql",
            ),
        )
        assertEquals(
            "script.py",
            BrowserDownload.filenameFor(
                "https://example.com/script.py",
                null,
                "text/x-python",
            ),
        )
    }

    @Test
    fun testMimeExtensionNamesFontAndModelCompanions() {
        // The woff/woff2/ttf/otf fonts and the glTF models
        // named their extensions, but their companions did
        // not: a font collection or embedded font, an STL,
        // OBJ, Collada, USDZ, X3D or 3MF model, a Blender
        // or SketchUp scene, or a DWG, DXF, STEP or IGES
        // drawing served without an extension in its name
        // — or from the site root, where the type names it
        // — saved extensionless (the USDZ and Collada as
        // plain zip and xml by their suffixes), and nothing
        // opens it by extension. A name already carrying
        // its extension gains no second.
        val known =
            mapOf(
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
            )
        for ((mime, extension) in known) {
            assertEquals(mime, extension, BrowserDownload.mimeExtension(mime))
        }
        assertEquals(
            "download.usdz",
            BrowserDownload.filenameFor(
                "https://example.com?get=1",
                null,
                "model/vnd.usdz+zip",
            ),
        )
        assertEquals(
            "bracket.stl",
            BrowserDownload.filenameFor(
                "https://example.com/bracket",
                null,
                "model/stl",
            ),
        )
        assertEquals(
            "bracket.stl",
            BrowserDownload.filenameFor(
                "https://example.com/bracket.stl",
                null,
                "model/stl",
            ),
        )
    }

    @Test
    fun testMimeExtensionNamesCertificateAndKeyCompanions() {
        // No certificate, key or signature type named its
        // extension: a CA or user certificate, a PEM file,
        // a PKCS#8, PKCS#12 or PKCS#7 bundle, a certificate
        // request or revocation list, or a PGP key,
        // signature or encrypted file served without an
        // extension in its name — or from the site root,
        // where the type names it — saved extensionless,
        // and nothing opens it by extension. A name
        // already carrying its extension gains no second.
        val known =
            mapOf(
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
            )
        for ((mime, extension) in known) {
            assertEquals(mime, extension, BrowserDownload.mimeExtension(mime))
        }
        assertEquals(
            "download.crt",
            BrowserDownload.filenameFor(
                "https://example.com?get=1",
                null,
                "application/x-x509-ca-cert",
            ),
        )
        assertEquals(
            "bundle.p12",
            BrowserDownload.filenameFor(
                "https://example.com/bundle",
                null,
                "application/x-pkcs12",
            ),
        )
        assertEquals(
            "bundle.p12",
            BrowserDownload.filenameFor(
                "https://example.com/bundle.p12",
                null,
                "application/x-pkcs12",
            ),
        )
    }

    @Test
    fun testMimeExtensionNamesCameraRawAndImageCompanions() {
        // The everyday image types named their extensions,
        // but camera-raw and image companions did not: a
        // Canon, Nikon, Sony, Fuji or other raw photo, a
        // Targa, Radiance HDR or OpenEXR image, a JPEG 2000
        // or JPEG XR image, or a DjVu scan served without
        // an extension in its name — or from the site root,
        // where the type names it — saved extensionless,
        // and nothing opens it by extension. A name
        // already carrying its extension gains no second.
        val known =
            mapOf(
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
            )
        for ((mime, extension) in known) {
            assertEquals(mime, extension, BrowserDownload.mimeExtension(mime))
        }
        assertEquals(
            "download.cr2",
            BrowserDownload.filenameFor(
                "https://example.com?get=1",
                null,
                "image/x-canon-cr2",
            ),
        )
        assertEquals(
            "scan.djvu",
            BrowserDownload.filenameFor(
                "https://example.com/scan",
                null,
                "image/vnd.djvu",
            ),
        )
        assertEquals(
            "scan.djvu",
            BrowserDownload.filenameFor(
                "https://example.com/scan.djvu",
                null,
                "image/vnd.djvu",
            ),
        )
    }

    @Test
    fun testMimeExtensionNamesMessageCalendarAndContactCompanions() {
        // The calendar and contact types named their
        // extensions, but their companions did not: a saved
        // email, a mailbox, an Outlook message, a TNEF
        // attachment bundle or a web archive, a vCard or
        // vCalendar in its other spellings, an xCal, jCal,
        // xCard or jCard, or an LDIF directory entry served
        // without an extension in its name — or from the
        // site root, where the type names it — saved
        // extensionless (the xCal and jCal as plain xml and
        // json by their suffixes), and nothing opens it by
        // extension. A name already carrying its extension
        // gains no second.
        val known =
            mapOf(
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
            )
        for ((mime, extension) in known) {
            assertEquals(mime, extension, BrowserDownload.mimeExtension(mime))
        }
        assertEquals(
            "download.eml",
            BrowserDownload.filenameFor(
                "https://example.com?get=1",
                null,
                "message/rfc822",
            ),
        )
        assertEquals(
            "invite.xcs",
            BrowserDownload.filenameFor(
                "https://example.com/invite",
                null,
                "application/calendar+xml",
            ),
        )
        assertEquals(
            "invite.xcs",
            BrowserDownload.filenameFor(
                "https://example.com/invite.xcs",
                null,
                "application/calendar+xml",
            ),
        )
    }

    @Test
    fun testMimeExtensionNamesScientificAndMapDataCompanions() {
        // GeoJSON, GPX and KML named their extensions, but
        // their scientific and map-data companions did not:
        // a GeoPackage, an HDF or HDF5 dataset, a netCDF or
        // FITS file, a protein, molecule or crystal file, a
        // MusicXML score or a playlist served without an
        // extension in its name — or from the site root,
        // where the type names it — saved extensionless
        // (the score as plain xml by its suffix), and nothing
        // opens it by extension. A name already carrying
        // its extension gains no second.
        val known =
            mapOf(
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
            )
        for ((mime, extension) in known) {
            assertEquals(mime, extension, BrowserDownload.mimeExtension(mime))
        }
        assertEquals(
            "download.gpkg",
            BrowserDownload.filenameFor(
                "https://example.com?get=1",
                null,
                "application/geopackage+sqlite3",
            ),
        )
        assertEquals(
            "score.musicxml",
            BrowserDownload.filenameFor(
                "https://example.com/score",
                null,
                "application/vnd.recordare.musicxml+xml",
            ),
        )
        assertEquals(
            "score.musicxml",
            BrowserDownload.filenameFor(
                "https://example.com/score.musicxml",
                null,
                "application/vnd.recordare.musicxml+xml",
            ),
        )
    }

    @Test
    fun testMimeExtensionNamesPrintAndDesignCompanions() {
        // The Photoshop and GIMP pictures named their
        // extensions, but their print and design
        // companions did not: a PostScript page, a Scribus
        // layout, an Xfig or KIllustrator drawing, a
        // CorelDRAW picture, pattern, template or
        // Photo-Paint file, or a legacy raster (CMU, RGB,
        // X window dump, JNG, ART) served without an
        // extension in its name — or from the site root,
        // where the type names it — saved extensionless,
        // and nothing opens it by extension. A name
        // already carrying its extension gains no second.
        val known =
            mapOf(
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
            )
        for ((mime, extension) in known) {
            assertEquals(mime, extension, BrowserDownload.mimeExtension(mime))
        }
        assertEquals(
            "download.ps",
            BrowserDownload.filenameFor(
                "https://example.com?get=1",
                null,
                "application/postscript",
            ),
        )
        assertEquals(
            "layout.sla",
            BrowserDownload.filenameFor(
                "https://example.com/layout",
                null,
                "application/vnd.scribus",
            ),
        )
        assertEquals(
            "layout.sla",
            BrowserDownload.filenameFor(
                "https://example.com/layout.sla",
                null,
                "application/vnd.scribus",
            ),
        )
    }

    @Test
    fun testMimeExtensionNamesRemainingOfficeCompanions() {
        // The common office documents named their
        // extensions, but the rest of the office family
        // did not: an OpenDocument database, chart, image,
        // master or web document or its template, an
        // Apple Pages, Numbers or Keynote file, an XPS
        // page, a WordPerfect, AbiWord or Gnumeric file, a
        // compiled help, project or theme file, or a
        // macro-enabled add-in, slide or template served
        // without an extension in its name — or from the
        // site root, where the type names it — saved
        // extensionless, and nothing opens it by
        // extension. A name already carrying its
        // extension gains no second, the long keynote,
        // numbers and gnumeric spellings included.
        val known =
            mapOf(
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
            )
        for ((mime, extension) in known) {
            assertEquals(mime, extension, BrowserDownload.mimeExtension(mime))
        }
        assertEquals(
            "download.odb",
            BrowserDownload.filenameFor(
                "https://example.com?get=1",
                null,
                "application/vnd.oasis.opendocument.base",
            ),
        )
        assertEquals(
            "talk.keynote",
            BrowserDownload.filenameFor(
                "https://example.com/talk",
                null,
                "application/vnd.apple.keynote",
            ),
        )
        assertEquals(
            "talk.keynote",
            BrowserDownload.filenameFor(
                "https://example.com/talk.keynote",
                null,
                "application/vnd.apple.keynote",
            ),
        )
        assertEquals(
            "sheet.gnumeric",
            BrowserDownload.filenameFor(
                "https://example.com/sheet.gnumeric",
                null,
                "application/x-gnumeric",
            ),
        )
    }

    @Test
    fun testMimeExtensionNamesRemainingImageCompanions() {
        // The common images named their extensions, but
        // the rest of the picture family did not: an
        // animated PNG, an AVIF or HEIF sequence, a KTX
        // texture, a PCX, WMF, EMF or CGM drawing, a DPX
        // frame, a wireless bitmap, a Valve texture, an
        // Epson raw, or a JPEG XR or JPM page served
        // without an extension in its name — or from the
        // site root, where the type names it — saved
        // extensionless, and nothing opens it by
        // extension. A name already carrying its
        // extension gains no second.
        val known =
            mapOf(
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
            )
        for ((mime, extension) in known) {
            assertEquals(mime, extension, BrowserDownload.mimeExtension(mime))
        }
        assertEquals(
            "download.apng",
            BrowserDownload.filenameFor(
                "https://example.com?get=1",
                null,
                "image/apng",
            ),
        )
        assertEquals(
            "frame.ktx2",
            BrowserDownload.filenameFor(
                "https://example.com/frame",
                null,
                "image/ktx2",
            ),
        )
        assertEquals(
            "frame.ktx2",
            BrowserDownload.filenameFor(
                "https://example.com/frame.ktx2",
                null,
                "image/ktx2",
            ),
        )
    }

    @Test
    fun testMimeExtensionNamesRemainingAudioVideoCompanions() {
        // The common sounds and movies named their
        // extensions, but the rest of the family did
        // not: an AC3, DTS or MLP surround track, a
        // wideband AMR or GSM voice file, a RealAudio
        // or Windows Media playlist, a SID tune, a DV
        // or Motion JPEG 2000 clip, an ISO segment, a
        // Bink or Smacker game movie, an MNG
        // animation, or a Flash movie served without
        // an extension in its name — or from the site
        // root, where the type names it — saved
        // extensionless, and nothing opens it by
        // extension. A name already carrying its
        // extension gains no second.
        val known =
            mapOf(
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
            )
        for ((mime, extension) in known) {
            assertEquals(mime, extension, BrowserDownload.mimeExtension(mime))
        }
        assertEquals(
            "download.ac3",
            BrowserDownload.filenameFor(
                "https://example.com?get=1",
                null,
                "audio/ac3",
            ),
        )
        assertEquals(
            "clip.m4s",
            BrowserDownload.filenameFor(
                "https://example.com/clip",
                null,
                "video/iso.segment",
            ),
        )
        assertEquals(
            "clip.m4s",
            BrowserDownload.filenameFor(
                "https://example.com/clip.m4s",
                null,
                "video/iso.segment",
            ),
        )
    }

    @Test
    fun testMimeExtensionNamesRemainingCodeCompanions() {
        // The common source files named their
        // extensions, but the rest of the family did
        // not: a C#, Kotlin, Swift, Scala, Haskell,
        // Lua, Erlang, Elixir, Clojure, Groovy or Dart
        // source, a diff, an awk or assembly file, or
        // a BibTeX, Texinfo, DVI or LaTeX document
        // served without an extension in its name —
        // or from the site root, where the type names
        // it — saved extensionless, and nothing opens
        // it by extension. A name already carrying its
        // extension gains no second.
        val known =
            mapOf(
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
            )
        for ((mime, extension) in known) {
            assertEquals(mime, extension, BrowserDownload.mimeExtension(mime))
        }
        assertEquals(
            "download.cs",
            BrowserDownload.filenameFor(
                "https://example.com?get=1",
                null,
                "text/x-csharp",
            ),
        )
        assertEquals(
            "main.kt",
            BrowserDownload.filenameFor(
                "https://example.com/main",
                null,
                "text/x-kotlin",
            ),
        )
        assertEquals(
            "main.kt",
            BrowserDownload.filenameFor(
                "https://example.com/main.kt",
                null,
                "text/x-kotlin",
            ),
        )
    }

    @Test
    fun testMimeExtensionNamesFeedAndLinkedDataCompanions() {
        // The structured-suffix fallback named the format
        // inside a feed or linked-data file, not the file
        // itself: an Atom or RSS feed, an RDF, JSON-LD,
        // Turtle, N-Triples, N-Quads, TriG or Notation3
        // graph, a SPARQL query or result, a SARIF or
        // SPDX report, a citation style, a chess game, a
        // genealogy file, a Metalink, an OpenStreetMap or
        // GML map, a Graphviz graph or a Go game record
        // served without an extension in its name — or
        // from the site root, where the type names it —
        // saved as plain xml or json, or extensionless,
        // and nothing opens it by extension. A name
        // already carrying its extension gains no second.
        val known =
            mapOf(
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
            )
        for ((mime, extension) in known) {
            assertEquals(mime, extension, BrowserDownload.mimeExtension(mime))
        }
        assertEquals(
            "download.atom",
            BrowserDownload.filenameFor(
                "https://example.com?get=1",
                null,
                "application/atom+xml",
            ),
        )
        assertEquals(
            "graph.ttl",
            BrowserDownload.filenameFor(
                "https://example.com/graph",
                null,
                "text/turtle",
            ),
        )
        assertEquals(
            "graph.ttl",
            BrowserDownload.filenameFor(
                "https://example.com/graph.ttl",
                null,
                "text/turtle",
            ),
        )
    }

    @Test
    fun testMimeExtensionNamesLegacyOfficeCompanions() {
        // The office family above covers the current
        // documents, but its legacy companions were
        // missing: a Lotus 1-2-3, Approach, Freelance,
        // Notes, Organizer, ScreenCam or Word Pro file,
        // a StarDivision calc, chart, draw, impress,
        // math or writer file, or a Sun XML document or
        // template served without an extension in its
        // name — or from the site root, where the type
        // names it — saved extensionless, and nothing
        // opens it by extension. A name already carrying
        // its extension gains no second.
        val known =
            mapOf(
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
            )
        for ((mime, extension) in known) {
            assertEquals(mime, extension, BrowserDownload.mimeExtension(mime))
        }
        assertEquals(
            "download.123",
            BrowserDownload.filenameFor(
                "https://example.com?get=1",
                null,
                "application/vnd.lotus-1-2-3",
            ),
        )
        assertEquals(
            "notes.nsf",
            BrowserDownload.filenameFor(
                "https://example.com/notes",
                null,
                "application/vnd.lotus-notes",
            ),
        )
        assertEquals(
            "notes.nsf",
            BrowserDownload.filenameFor(
                "https://example.com/notes.nsf",
                null,
                "application/vnd.lotus-notes",
            ),
        )
    }

    @Test
    fun testMimeExtensionNamesKdeCollabioAndFujitsuOfficeCompanions() {
        // The office family covers the plain and legacy
        // documents, but its KDE, Collabio and Fujitsu
        // companions were missing: a KWord, KSpread,
        // KPresenter, Karbon, KChart, KFormula, Kivio
        // or Kontour file, a Collabio document,
        // spreadsheet or presentation, a Fujitsu Oasys
        // file, or a Fuji Xerox DocuWorks file served
        // without an extension in its name — or from
        // the site root, where the type names it —
        // saved extensionless, and nothing opens it by
        // extension. A name already carrying its
        // extension gains no second.
        val known =
            mapOf(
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
            )
        for ((mime, extension) in known) {
            assertEquals(mime, extension, BrowserDownload.mimeExtension(mime))
        }
        assertEquals(
            "download.kwd",
            BrowserDownload.filenameFor(
                "https://example.com?get=1",
                null,
                "application/vnd.kde.kword",
            ),
        )
        assertEquals(
            "sheet.ksp",
            BrowserDownload.filenameFor(
                "https://example.com/sheet",
                null,
                "application/vnd.kde.kspread",
            ),
        )
        assertEquals(
            "sheet.ksp",
            BrowserDownload.filenameFor(
                "https://example.com/sheet.ksp",
                null,
                "application/vnd.kde.kspread",
            ),
        )
    }

    @Test
    fun testMimeExtensionNamesMicrosoftAdobeAndPublishingCompanions() {
        // The office and design families cover the
        // current documents, but their legacy Microsoft,
        // Adobe and desktop-publishing companions were
        // missing: a Works document, Windows Media
        // playlist or skin, Access database, Adobe form
        // or package, Director movie, FrameMaker,
        // QuarkXPress, Vectorworks or Xara file served
        // without an extension in its name — or from
        // the site root, where the type names it —
        // saved extensionless (the Adobe XML form as
        // plain xml by its suffix), and nothing opens
        // it by extension. A name already carrying its
        // extension gains no second.
        val known =
            mapOf(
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
            )
        for ((mime, extension) in known) {
            assertEquals(mime, extension, BrowserDownload.mimeExtension(mime))
        }
        assertEquals(
            "download.wps",
            BrowserDownload.filenameFor(
                "https://example.com?get=1",
                null,
                "application/vnd.ms-works",
            ),
        )
        assertEquals(
            "layout.qxd",
            BrowserDownload.filenameFor(
                "https://example.com/layout",
                null,
                "application/vnd.quark.quarkxpress",
            ),
        )
        assertEquals(
            "layout.qxd",
            BrowserDownload.filenameFor(
                "https://example.com/layout.qxd",
                null,
                "application/vnd.quark.quarkxpress",
            ),
        )
    }

    @Test
    fun testMimeExtensionNamesGameAndLearningCompanions() {
        // The game and learning companions were missing:
        // a Doom WAD, Nintendo ROM, Unity web build,
        // Valve material or compiled map, StepMania
        // package or stepchart, Clonk group, OpenBlox
        // game, DeSmuME movie, Anki deck, GeoGebra file,
        // Kahootz or Kidspiration file, SMART Notebook
        // or Teacher file, Cinderella construction, or
        // Wolfram Mathematica notebook or player file
        // served without an extension in its name — or
        // from the site root, where the type names it —
        // saved extensionless, and nothing opens it by
        // extension. A name already carrying its
        // extension gains no second, including the long
        // unityweb, notebook and teacher extensions.
        val known =
            mapOf(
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
            )
        for ((mime, extension) in known) {
            assertEquals(mime, extension, BrowserDownload.mimeExtension(mime))
        }
        assertEquals(
            "download.wad",
            BrowserDownload.filenameFor(
                "https://example.com?get=1",
                null,
                "application/x-doom",
            ),
        )
        assertEquals(
            "lesson.notebook",
            BrowserDownload.filenameFor(
                "https://example.com/lesson",
                null,
                "application/vnd.smart.notebook",
            ),
        )
        assertEquals(
            "lesson.notebook",
            BrowserDownload.filenameFor(
                "https://example.com/lesson.notebook",
                null,
                "application/vnd.smart.notebook",
            ),
        )
        assertEquals(
            "game.unityweb",
            BrowserDownload.filenameFor(
                "https://example.com/game.unityweb",
                null,
                "application/vnd.unity",
            ),
        )
        assertEquals(
            "plan.teacher",
            BrowserDownload.filenameFor(
                "https://example.com/plan.teacher",
                null,
                "application/vnd.smart.teacher",
            ),
        )
    }

    @Test
    fun testMimeExtensionNamesPackageDataAndDeveloperCompanions() {
        // The package, data and developer companions
        // were missing: an Arrow data file or stream, a
        // packet capture, a Firefox or Symbian package,
        // a Java Web Start, class, serialized or Python
        // bytecode file, an object file, an Android OTA
        // or OpenOffice extension package, a widget, a
        // C shell, Tcl, LilyPond, CoffeeScript, Gentoo
        // or Scilab file served without an extension
        // in its name — or from the site root, where
        // the type names it — saved extensionless, and
        // nothing opens it by extension. A name already
        // carrying its extension gains no second.
        val known =
            mapOf(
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
            )
        for ((mime, extension) in known) {
            assertEquals(mime, extension, BrowserDownload.mimeExtension(mime))
        }
        assertEquals(
            "download.arrow",
            BrowserDownload.filenameFor(
                "https://example.com?get=1",
                null,
                "application/vnd.apache.arrow.file",
            ),
        )
        assertEquals(
            "capture.pcap",
            BrowserDownload.filenameFor(
                "https://example.com/capture",
                null,
                "application/vnd.tcpdump.pcap",
            ),
        )
        assertEquals(
            "capture.pcap",
            BrowserDownload.filenameFor(
                "https://example.com/capture.pcap",
                null,
                "application/vnd.tcpdump.pcap",
            ),
        )
    }

    @Test
    fun testMimeExtensionNamesChemicalCompanions() {
        // The chemical companions beside the protein,
        // molecule and crystal files above were
        // missing: an Alchemy, CACHE, Cactvs, ChemDraw
        // or Chem3D file, a CMDF, Compass, CrossFire,
        // CSML, CTX or CXF file, an EMBL sequence, a
        // Galactic spectrum, a GAMESS or Gaussian
        // input, checkpoint, cube or log file, a GCG
        // or GenBank sequence, a HIN file, or an
        // IsoStar file served without an extension in
        // its name — or from the site root, where the
        // type names it — saved extensionless, and
        // nothing opens it by extension. A name
        // already carrying its extension gains no
        // second.
        val known =
            mapOf(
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
            )
        for ((mime, extension) in known) {
            assertEquals(mime, extension, BrowserDownload.mimeExtension(mime))
        }
        assertEquals(
            "download.alc",
            BrowserDownload.filenameFor(
                "https://example.com?get=1",
                null,
                "chemical/x-alchemy",
            ),
        )
        assertEquals(
            "structure.cdx",
            BrowserDownload.filenameFor(
                "https://example.com/structure",
                null,
                "chemical/x-cdx",
            ),
        )
        assertEquals(
            "structure.cdx",
            BrowserDownload.filenameFor(
                "https://example.com/structure.cdx",
                null,
                "chemical/x-cdx",
            ),
        )
    }

    @Test
    fun testMimeExtensionNamesRemainingChemicalCompanions() {
        // The remaining chemical companions were
        // missing: a JCAMP spectrum, Kinemage,
        // MacMolecule or MacroModel file, an MDL
        // RD, RXN, SD or TGF file, an mmCIF, MOPAC
        // graph, input, output or vibration file,
        // an NCBI ASN.1 file, a Rosdal, Swiss-Prot,
        // VAMAS, VMD or Xtel file served without an
        // extension in its name — or from the site
        // root, where the type names it — saved
        // extensionless, and nothing opens it by
        // extension. A name already carrying its
        // extension gains no second.
        val known =
            mapOf(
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
            )
        for ((mime, extension) in known) {
            assertEquals(mime, extension, BrowserDownload.mimeExtension(mime))
        }
        assertEquals(
            "download.jdx",
            BrowserDownload.filenameFor(
                "https://example.com?get=1",
                null,
                "chemical/x-jcamp-dx",
            ),
        )
        assertEquals(
            "structure.mcif",
            BrowserDownload.filenameFor(
                "https://example.com/structure",
                null,
                "chemical/x-mmcif",
            ),
        )
        assertEquals(
            "structure.mcif",
            BrowserDownload.filenameFor(
                "https://example.com/structure.mcif",
                null,
                "chemical/x-mmcif",
            ),
        )
    }

    @Test
    fun testMimeExtensionNamesRemainingModelCompanions() {
        // The remaining model companions were
        // missing: a JT, mesh, material or PRC file,
        // a STEP XML, zip or XML-zip file, a Bary,
        // CLD, DWF, GDL, GTW, MoML, MTS or OpenGEX
        // file, a Pytha, SAP VDS, USDA or VTU file,
        // a VRML world, or an X3D fast-infoset or
        // VRML file served without an extension in
        // its name — or from the site root, where
        // the type names it — saved extensionless
        // (the STEP and MoML XML and zip spellings
        // as plain xml or zip by suffix), and
        // nothing opens it by extension. A name
        // already carrying its extension gains no
        // second.
        val known =
            mapOf(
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
            )
        for ((mime, extension) in known) {
            assertEquals(mime, extension, BrowserDownload.mimeExtension(mime))
        }
        assertEquals(
            "download.jt",
            BrowserDownload.filenameFor(
                "https://example.com?get=1",
                null,
                "model/jt",
            ),
        )
        assertEquals(
            "scene.wrl",
            BrowserDownload.filenameFor(
                "https://example.com/scene",
                null,
                "model/vrml",
            ),
        )
        assertEquals(
            "scene.wrl",
            BrowserDownload.filenameFor(
                "https://example.com/scene.wrl",
                null,
                "model/vrml",
            ),
        )
    }

    @Test
    fun testMimeExtensionNamesMoreImageCompanions() {
        // More image companions were missing: an
        // ACES, DICOM RLE, HEIF JPEG 2000
        // or HSJ2 picture, an IEF, JPEG 2000
        // codestream, JPEG-LS, JPEG XT or HTJ2K
        // picture, a JPEG XR or JPEG XS picture, a
        // BTIF, PTI or TIFF-FX picture, or an
        // AirZip, DECE, FastBidSheet or FlashPix
        // picture served without an extension in
        // its name — or from the site root, where
        // the type names it — saved extensionless,
        // and nothing opens it by extension. A name
        // already carrying its extension gains no
        // second.
        val known =
            mapOf(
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
            )
        for ((mime, extension) in known) {
            assertEquals(mime, extension, BrowserDownload.mimeExtension(mime))
        }
        assertEquals(
            "download.exr",
            BrowserDownload.filenameFor(
                "https://example.com?get=1",
                null,
                "image/aces",
            ),
        )
        assertEquals(
            "photo.jls",
            BrowserDownload.filenameFor(
                "https://example.com/photo",
                null,
                "image/jls",
            ),
        )
        assertEquals(
            "photo.jls",
            BrowserDownload.filenameFor(
                "https://example.com/photo.jls",
                null,
                "image/jls",
            ),
        )
    }

    @Test
    fun testMimeExtensionNamesRemainingImageMessageMultipart() {
        // The last image companions, the global
        // message types and the multipart types were
        // missing: an FST, Fujixerox EDMICS, PGB,
        // PCO B16, sealed PNG/GIF/JPEG, Tencent TAP
        // or XIFF picture, a global message, delivery
        // status, disposition notification or header
        // file, or a Bint med-plus or voice-message
        // file served without an extension in its
        // name — or from the site root, where the
        // type names it — saved extensionless, and
        // nothing opens it by extension. A name
        // already carrying its extension gains no
        // second.
        val known =
            mapOf(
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
            )
        for ((mime, extension) in known) {
            assertEquals(mime, extension, BrowserDownload.mimeExtension(mime))
        }
        assertEquals(
            "download.fst",
            BrowserDownload.filenameFor(
                "https://example.com?get=1",
                null,
                "image/vnd.fst",
            ),
        )
        assertEquals(
            "note.u8msg",
            BrowserDownload.filenameFor(
                "https://example.com/note",
                null,
                "message/global",
            ),
        )
        assertEquals(
            "note.u8msg",
            BrowserDownload.filenameFor(
                "https://example.com/note.u8msg",
                null,
                "message/global",
            ),
        )
    }

    @Test
    fun testMimeExtensionNamesTextCompanions() {
        // The text companions beside plain text, HTML,
        // CSS, Markdown and CSV were missing: an app
        // cache manifest, CQL query, CSV schema, DNS
        // zone, GFF3 feature, JCR node definition,
        // Mizar, provenance, reStructuredText, lines
        // tag, SGML, SHACL, ShEx or TeXmacs file, a
        // URI list, ABC notation, ASCII art, curl,
        // Debian copyright, DMClientScript, theme
        // descriptor, FLT, Fly or Flexstor file
        // served without an extension in its name —
        // or from the site root, where the type
        // names it — saved extensionless, and
        // nothing opens it by extension. A name
        // already carrying its extension, the long
        // appcache and copyright included, gains no
        // second.
        val known =
            mapOf(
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
            )
        for ((mime, extension) in known) {
            assertEquals(mime, extension, BrowserDownload.mimeExtension(mime))
        }
        assertEquals(
            "download.appcache",
            BrowserDownload.filenameFor(
                "https://example.com?get=1",
                null,
                "text/cache-manifest",
            ),
        )
        assertEquals(
            "cache.appcache",
            BrowserDownload.filenameFor(
                "https://example.com/cache",
                null,
                "text/cache-manifest",
            ),
        )
        assertEquals(
            "cache.appcache",
            BrowserDownload.filenameFor(
                "https://example.com/cache.appcache",
                null,
                "text/cache-manifest",
            ),
        )
        assertEquals(
            "copyright.copyright",
            BrowserDownload.filenameFor(
                "https://example.com/copyright.copyright",
                null,
                "text/vnd.debian.copyright",
            ),
        )
    }

    @Test
    fun testMimeExtensionNamesRemainingTextCompanions() {
        // The remaining text types were missing: a
        // troff, Hans, HGL, 3DML, Spot, media-package,
        // commcenter, WarpScript, SOSI or Java ME
        // descriptor file, a Qt Linguist, WAP SI, SL,
        // WML or WMLScript file, a WGSL shader, or a
        // Boo, C/C++ header, component, D, Java, moc,
        // Pascal, GCD, setext, SFV or shell file
        // served without an extension in its name —
        // or from the site root, where the type
        // names it — saved extensionless, and
        // nothing opens it by extension. A name
        // already carrying its extension gains no
        // second.
        val known =
            mapOf(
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
            )
        for ((mime, extension) in known) {
            assertEquals(mime, extension, BrowserDownload.mimeExtension(mime))
        }
        assertEquals(
            "download.t",
            BrowserDownload.filenameFor(
                "https://example.com?get=1",
                null,
                "text/troff",
            ),
        )
        assertEquals(
            "page.wml",
            BrowserDownload.filenameFor(
                "https://example.com/page",
                null,
                "text/vnd.wap.wml",
            ),
        )
        assertEquals(
            "page.wml",
            BrowserDownload.filenameFor(
                "https://example.com/page.wml",
                null,
                "text/vnd.wap.wml",
            ),
        )
    }

    @Test
    fun testMimeExtensionNamesRemainingAudioCompanions() {
        // The remaining audio types were missing: a
        // 32k ADPCM, Annodex, ASC, ATRAC, Csound, DLS,
        // EVRC, iLBC, L16, MHAS, mobile XMF, SMV,
        // SOFA or USAC file, or an Audiokoz, DECE,
        // Digital Winds, Everad, Lucent, PlayReady,
        // Nortel, Nuera, PreSonus, RIP, sealed MPEG
        // or SD2 file served without an extension in
        // its name — or from the site root, where the
        // type names it — saved extensionless, and
        // nothing opens it by extension. A name
        // already carrying its extension gains no
        // second, the long Nuera and PreSonus
        // extensions included.
        val known =
            mapOf(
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
            )
        for ((mime, extension) in known) {
            assertEquals(mime, extension, BrowserDownload.mimeExtension(mime))
        }
        assertEquals(
            "download.726",
            BrowserDownload.filenameFor(
                "https://example.com?get=1",
                null,
                "audio/32kadpcm",
            ),
        )
        assertEquals(
            "song.at3",
            BrowserDownload.filenameFor(
                "https://example.com/song",
                null,
                "audio/atrac3",
            ),
        )
        assertEquals(
            "song.at3",
            BrowserDownload.filenameFor(
                "https://example.com/song.at3",
                null,
                "audio/atrac3",
            ),
        )
        assertEquals(
            "take.multitrack",
            BrowserDownload.filenameFor(
                "https://example.com/take.multitrack",
                null,
                "audio/vnd.presonus.multitrack",
            ),
        )
        assertEquals(
            "voice.ecelp9600",
            BrowserDownload.filenameFor(
                "https://example.com/voice.ecelp9600",
                null,
                "audio/vnd.nuera.ecelp9600",
            ),
        )
    }

    @Test
    fun testMimeExtensionNamesRemainingVideoCompanions() {
        // The remaining video types were missing: an
        // Annodex, FLI or GL clip, a DECE, DVB, FVT,
        // MPEG URL, PlayReady, Nokia, sealed, Vivo or
        // YouTube file, or an LA-ASF or SGI movie
        // served without an extension in its name —
        // or from the site root, where the type names
        // it — saved extensionless, and nothing opens
        // it by extension. A name already carrying its
        // extension gains no second.
        val known =
            mapOf(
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
            )
        for ((mime, extension) in known) {
            assertEquals(mime, extension, BrowserDownload.mimeExtension(mime))
        }
        assertEquals(
            "download.axv",
            BrowserDownload.filenameFor(
                "https://example.com?get=1",
                null,
                "video/annodex",
            ),
        )
        assertEquals(
            "clip.movie",
            BrowserDownload.filenameFor(
                "https://example.com/clip",
                null,
                "video/x-sgi-movie",
            ),
        )
        assertEquals(
            "clip.movie",
            BrowserDownload.filenameFor(
                "https://example.com/clip.movie",
                null,
                "video/x-sgi-movie",
            ),
        )
    }

    @Test
    fun testMimeExtensionNamesApplicationCompanions() {
        // The first application types were missing: an
        // A2L, AML, Andrew inset, Annodex, ATF, ATFX,
        // Atom category, deleted-entry, service or
        // service-document file, an ATSC DWD, HELD or
        // RSAT file, an ATXML or auth-policy file, an
        // AutomationML or BACnet package, a BBN or
        // CCCEX file, a CCMP, CCXML or CDFX file
        // served without an extension in its name —
        // or from the site root, where the type names
        // it — saved extensionless, and nothing opens
        // it by extension. A name already carrying its
        // extension gains no second.
        val known =
            mapOf(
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
            )
        for ((mime, extension) in known) {
            assertEquals(mime, extension, BrowserDownload.mimeExtension(mime))
        }
        assertEquals(
            "download.a2l",
            BrowserDownload.filenameFor(
                "https://example.com?get=1",
                null,
                "application/a2l",
            ),
        )
        assertEquals(
            "spec.cdfx",
            BrowserDownload.filenameFor(
                "https://example.com/spec",
                null,
                "application/cdfx+xml",
            ),
        )
        assertEquals(
            "spec.cdfx",
            BrowserDownload.filenameFor(
                "https://example.com/spec.cdfx",
                null,
                "application/cdfx+xml",
            ),
        )
    }

    @Test
    fun testMimeExtensionNamesMoreApplicationCompanions() {
        // The next application types were missing: a
        // CDMI capability, container, domain, object
        // or queue file, a CEA, CellML, CLR, clue,
        // CMS, CPL, CSR-attributes, CU-SeeMe or CWL
        // file, a DASH delta, DAV mount, DCD, DICOM,
        // DII, DIT or DSKPP file served without an
        // extension in its name — or from the site
        // root, where the type names it — saved
        // extensionless, and nothing opens it by
        // extension. A name already carrying its
        // extension gains no second.
        val known =
            mapOf(
                "application/cdmi-capability" to "cdmia",
                "application/cdmi-container" to "cdmic",
                "application/cdmi-domain" to "cdmid",
                "application/cdmi-object" to "cdmio",
                "application/cdmi-queue" to "cdmiq",
                "application/cea" to "cea",
                "application/cellml+xml" to "cellml",
                "application/clr" to "1clr",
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
            )
        for ((mime, extension) in known) {
            assertEquals(mime, extension, BrowserDownload.mimeExtension(mime))
        }
        assertEquals(
            "download.cdmia",
            BrowserDownload.filenameFor(
                "https://example.com?get=1",
                null,
                "application/cdmi-capability",
            ),
        )
        assertEquals(
            "keys.csrattrs",
            BrowserDownload.filenameFor(
                "https://example.com/keys",
                null,
                "application/csrattrs",
            ),
        )
        assertEquals(
            "keys.csrattrs",
            BrowserDownload.filenameFor(
                "https://example.com/keys.csrattrs",
                null,
                "application/csrattrs",
            ),
        )
        assertEquals(
            "mount.davmount",
            BrowserDownload.filenameFor(
                "https://example.com/mount.davmount",
                null,
                "application/davmount+xml",
            ),
        )
    }

    @Test
    fun testMimeExtensionNamesFurtherApplicationCompanions() {
        // The next application types were missing: a
        // DSP, DSSC, DVCS, EFI, EMMA, EmotionML, EXI,
        // EXPRESS, Fast Infoset, FDF, FDT, font,
        // glTF buffer, HyperStudio, InkML, IPFIX, ITS,
        // JRD, JSON Patch, LGR or link-format file
        // served without an extension in its name — or
        // from the site root, where the type names it
        // — saved extensionless, and nothing opens it
        // by extension. A name already carrying its
        // extension gains no second, the long
        // EmotionML and hyphenated JSON Patch ones
        // included.
        val known =
            mapOf(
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
            )
        for ((mime, extension) in known) {
            assertEquals(mime, extension, BrowserDownload.mimeExtension(mime))
        }
        assertEquals(
            "download.tsp",
            BrowserDownload.filenameFor(
                "https://example.com?get=1",
                null,
                "application/dsptype",
            ),
        )
        assertEquals(
            "face.emotionml",
            BrowserDownload.filenameFor(
                "https://example.com/face.emotionml",
                null,
                "application/emotionml+xml",
            ),
        )
        assertEquals(
            "patch.json-patch",
            BrowserDownload.filenameFor(
                "https://example.com/patch.json-patch",
                null,
                "application/json-patch+json",
            ),
        )
    }

    @Test
    fun testMimeExtensionNamesLostToP21Companions() {
        // The next application types were missing: a
        // LoST, LoST sync, LPF, LXF, M3G, MADS, MARC,
        // MARCXML, Mathematica, METS, MF4, MMT AEI,
        // MMT USD, MODS, MP21, MXF, OCSP request or
        // response, ODA, ODX, Ogg or P21 file served
        // without an extension in its name — or from
        // the site root, where the type names it —
        // saved extensionless, and nothing opens it
        // by extension. A name already carrying its
        // extension gains no second, the long LoST
        // ones included.
        val known =
            mapOf(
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
            )
        for ((mime, extension) in known) {
            assertEquals(mime, extension, BrowserDownload.mimeExtension(mime))
        }
        assertEquals(
            "download.lostxml",
            BrowserDownload.filenameFor(
                "https://example.com?get=1",
                null,
                "application/lost+xml",
            ),
        )
        assertEquals(
            "sync.lostsyncxml",
            BrowserDownload.filenameFor(
                "https://example.com/sync.lostsyncxml",
                null,
                "application/lostsync+xml",
            ),
        )
    }

    @Test
    fun testMimeExtensionNamesP2pOverlayToRouteSTsidCompanions() {
        // The next application types were missing: a
        // P2P overlay, PDX, PEM certificate
        // chain, PICS rules, PKIX attribute
        // certificate, PKIX path or PKIX CMP file, a
        // provenance, CWW, HPUB, NPREND, RDF-XML
        // crypt or XSF file, or a PSKC, reginfo,
        // RELAX NG compact, resource lists,
        // resource-lists diff, RFC, RLS services,
        // route APD or route S-TSID file served without an extension
        // in its name — or from the site root, where
        // the type names it — saved extensionless
        // (or as plain xml/zip by suffix), and
        // nothing opens it by extension. A name
        // already carrying its extension gains no
        // second, the long PKIX path, RDF-XML crypt
        // and PSKC ones included.
        val known =
            mapOf(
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
            )
        for ((mime, extension) in known) {
            assertEquals(mime, extension, BrowserDownload.mimeExtension(mime))
        }
        assertEquals(
            "download.relo",
            BrowserDownload.filenameFor(
                "https://example.com?get=1",
                null,
                "application/p2p-overlay+xml",
            ),
        )
        assertEquals(
            "path.pkipath",
            BrowserDownload.filenameFor(
                "https://example.com/path.pkipath",
                null,
                "application/pkix-pkipath",
            ),
        )
        assertEquals(
            "secret.rdf-crypt",
            BrowserDownload.filenameFor(
                "https://example.com/secret.rdf-crypt",
                null,
                "application/prs.rdf-xml-crypt",
            ),
        )
        assertEquals(
            "key.pskcxml",
            BrowserDownload.filenameFor(
                "https://example.com/key.pskcxml",
                null,
                "application/pskc+xml",
            ),
        )
    }

    @Test
    fun testMimeExtensionNamesRouteUsdToSgmlCatalogCompanions() {
        // The next application types were missing: a
        // route USD, RPKI ghostbusters, manifest or
        // ROA file, a SARIF external-properties or
        // SCIM file, an SCVP certificate or policy
        // request or response, an SDP file, a SenML
        // or SenML-etch or SensML file in any of its
        // encodings, or an SGML open catalog served
        // without an extension in its name — or from
        // the site root, where the type names it —
        // saved extensionless (or as plain xml/json
        // by suffix), and nothing opens it by
        // extension. A name already carrying its
        // extension gains no second, the long SARIF
        // and SenML ones included.
        val known =
            mapOf(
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
            )
        for ((mime, extension) in known) {
            assertEquals(mime, extension, BrowserDownload.mimeExtension(mime))
        }
        assertEquals(
            "download.rusd",
            BrowserDownload.filenameFor(
                "https://example.com?get=1",
                null,
                "application/route-usd+xml",
            ),
        )
        assertEquals(
            "report.sarif-external-properties",
            BrowserDownload.filenameFor(
                "https://example.com/report.sarif-external-properties",
                null,
                "application/sarif-external-properties+json",
            ),
        )
        assertEquals(
            "sensor.senml-etchc",
            BrowserDownload.filenameFor(
                "https://example.com/sensor.senml-etchc",
                null,
                "application/senml-etch+cbor",
            ),
        )
        assertEquals(
            "sensor.sensmlx",
            BrowserDownload.filenameFor(
                "https://example.com/sensor.sensmlx",
                null,
                "application/sensml+xml",
            ),
        )
    }

    @Test
    fun testMimeExtensionNamesShfToThingDescriptionCompanions() {
        // The next application types were missing: an
        // SHF, Sieve filter, simple filter or SMIL
        // file, an SPDX JSON, speech grammar or
        // grammar XML, SRU, SSML or STIX file, a SWID
        // tag in either encoding, a TAMP update,
        // confirmation, community update, error,
        // sequence adjustment or their confirmations,
        // or a Thing Description served without an
        // extension in its name — or from the site
        // root, where the type names it — saved
        // extensionless (or as plain xml/json by
        // suffix), and nothing opens it by extension.
        // A name already carrying its extension gains
        // no second, the long SWID tag one included.
        val known =
            mapOf(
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
            )
        for ((mime, extension) in known) {
            assertEquals(mime, extension, BrowserDownload.mimeExtension(mime))
        }
        assertEquals(
            "download.shf",
            BrowserDownload.filenameFor(
                "https://example.com?get=1",
                null,
                "application/shf+xml",
            ),
        )
        assertEquals(
            "tag.swidtag",
            BrowserDownload.filenameFor(
                "https://example.com/tag.swidtag",
                null,
                "application/swid+xml",
            ),
        )
        assertEquals(
            "report.spdx.json",
            BrowserDownload.filenameFor(
                "https://example.com/report.spdx.json",
                null,
                "application/spdx+json",
            ),
        )
    }

    @Test
    fun testMimeExtensionNamesTeiToAccpacSimplyCompanions() {
        // The next application types were missing: a
        // TEI, Thraud, timestamp query, reply or
        // timestamped-data file, a Thing Model or
        // TTML file, a URC group sheet, resource
        // sheet, target description or UI socket
        // description, a 1000minds decision model,
        // 1ob, 3GPP picture-bandwidth, 3GPP2 SMS or
        // TCAP, 3lightssoftware image-scale or 3M
        // Post-it Notes file, or an Accpac Simply
        // ASO or IMP file served without an extension
        // in its name — or from the site root, where
        // the type names it — saved extensionless
        // (or as plain xml/json by suffix), and
        // nothing opens it by extension. A name
        // already carrying its extension gains no
        // second.
        val known =
            mapOf(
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
            )
        for ((mime, extension) in known) {
            assertEquals(mime, extension, BrowserDownload.mimeExtension(mime))
        }
        assertEquals(
            "download.tei",
            BrowserDownload.filenameFor(
                "https://example.com?get=1",
                null,
                "application/tei+xml",
            ),
        )
        assertEquals(
            "thing.tm.jsonld",
            BrowserDownload.filenameFor(
                "https://example.com/thing.tm.jsonld",
                null,
                "application/tm+json",
            ),
        )
        assertEquals(
            "sheet.gsheet",
            BrowserDownload.filenameFor(
                "https://example.com/sheet.gsheet",
                null,
                "application/urc-grpsheet+xml",
            ),
        )
    }

    @Test
    fun testMimeExtensionNamesAcucobolToBalsamiqCompanions() {
        // The next application types were missing: an
        // AcuCOBOL or ACUCOBOL, Adobe Flash movie,
        // AFP MODCA, overlay or page-segment, age,
        // Ahead space, AirZip AZF or AZS, American
        // Dynamics ACC, Amiga AMI, Anser certificate
        // or funds initiation, ApexLang, Arista SWI,
        // Artisan, Astraea IOTA, Audiograph,
        // Autopackage, or Balsamiq BMML or BMPR file
        // served without an extension in its name —
        // or from the site root, where the type names
        // it — saved extensionless (or as plain
        // xml/json by suffix), and nothing opens it
        // by extension. A name already carrying its
        // extension gains no second, long ones
        // included.
        val known =
            mapOf(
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
            )
        for ((mime, extension) in known) {
            assertEquals(mime, extension, BrowserDownload.mimeExtension(mime))
        }
        assertEquals(
            "download.acu",
            BrowserDownload.filenameFor(
                "https://example.com?get=1",
                null,
                "application/vnd.acucobol",
            ),
        )
        assertEquals(
            "print.list3820",
            BrowserDownload.filenameFor(
                "https://example.com/print.list3820",
                null,
                "application/vnd.afpc.modca",
            ),
        )
        assertEquals(
            "thing.package",
            BrowserDownload.filenameFor(
                "https://example.com/thing.package",
                null,
                "application/vnd.autopackage",
            ),
        )
    }

    @Test
    fun testMimeExtensionNamesBananaToCrickClickerCompanions() {
        // The next application types were missing: a
        // Banana accounting, BeLightSoft LHZD or LHZL,
        // Blueice multipass, Bluetooth EP or LE
        // out-of-band, BMI, BusinessObjects, Cendio
        // ThinLinc client config, ChemDraw, Chipnuts
        // karaoke, Claymore, Cloanto RP9, ClueTrust
        // CartoMobile config or package, Commerce
        // Battelle, CommonSpace, Contact CMSG, CoreOS
        // Ignition, CosmoCaller, or Crick Clicker or
        // Clicker keyboard file served without an
        // extension in its name — or from the site
        // root, where the type names it — saved
        // extensionless (or as plain xml/json/zip by
        // suffix), and nothing opens it by extension.
        // A name already carrying its extension gains
        // no second, long ones included.
        val known =
            mapOf(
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
            )
        for ((mime, extension) in known) {
            assertEquals(mime, extension, BrowserDownload.mimeExtension(mime))
        }
        assertEquals(
            "download.ac2",
            BrowserDownload.filenameFor(
                "https://example.com?get=1",
                null,
                "application/vnd.banana-accounting",
            ),
        )
        assertEquals(
            "client.tlclient",
            BrowserDownload.filenameFor(
                "https://example.com/client.tlclient",
                null,
                "application/vnd.cendio.thinlinc.clientconf",
            ),
        )
        assertEquals(
            "message.cdbcmsg",
            BrowserDownload.filenameFor(
                "https://example.com/message.cdbcmsg",
                null,
                "application/vnd.contact.cmsg",
            ),
        )
    }

    @Test
    fun testMimeExtensionNamesCrickPaletteToDPGraphCompanions() {
        // The next application types were missing: a
        // Crick Clicker palette, template or wordbank,
        // CriticalTools WBS, crypto-shade, Cryptomator
        // encrypted or vault, CTC POSML, CUPS PPD, Dart,
        // Data-Vision RDZ, Datalog, DBF, DECE data,
        // TTML, unspecified or zip, Denovo FCS layout
        // link, DNA, document, Doremir ScoreCloud, or
        // DPGraph file served without an extension in
        // its name — or from the site root, where the
        // type names it — saved extensionless (or as
        // plain xml/json/zip by suffix), and nothing
        // opens it by extension. A name already
        // carrying its extension gains no second, long
        // ones included.
        val known =
            mapOf(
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
            )
        for ((mime, extension) in known) {
            assertEquals(mime, extension, BrowserDownload.mimeExtension(mime))
        }
        assertEquals(
            "download.clkp",
            BrowserDownload.filenameFor(
                "https://example.com?get=1",
                null,
                "application/vnd.crick.clicker.palette",
            ),
        )
        assertEquals(
            "vault.cryptomator",
            BrowserDownload.filenameFor(
                "https://example.com/vault.cryptomator",
                null,
                "application/vnd.cryptomator.vault",
            ),
        )
        assertEquals(
            "layout.fe_launch",
            BrowserDownload.filenameFor(
                "https://example.com/layout.fe_launch",
                null,
                "application/vnd.denovo.fcselayout-link",
            ),
        )
        assertEquals(
            "page.docjson",
            BrowserDownload.filenameFor(
                "https://example.com/page.docjson",
                null,
                "application/vnd.document+json",
            ),
        )
    }

    @Test
    fun testMimeExtensionNamesDreamFactoryToEvolvCompanions() {
        // The next application types were missing: a
        // DreamFactory, DTG local flash, DVB AIT or
        // service, Dynageo, Dzr, Ecowin chart, ELN,
        // Enliven, Epson ESF, MSF, QuickAnime, SALT or
        // SSF, Ericsson QuickCall, eSpass, eSzigno3,
        // ETSI ASiC-E, ASiC-S or timestamp token,
        // Kasparian CAR, or Evolv ECig profile file
        // served without an extension in its name — or
        // from the site root, where the type names it —
        // saved extensionless (or as plain xml/json/zip
        // by suffix), and nothing opens it by extension.
        // A name already carrying its extension gains no
        // second, long ones included.
        val known =
            mapOf(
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
            )
        for ((mime, extension) in known) {
            assertEquals(mime, extension, BrowserDownload.mimeExtension(mime))
        }
        assertEquals(
            "download.dfac",
            BrowserDownload.filenameFor(
                "https://example.com?get=1",
                null,
                "application/vnd.dreamfactory",
            ),
        )
        assertEquals(
            "car.carjson",
            BrowserDownload.filenameFor(
                "https://example.com/car.carjson",
                null,
                "application/vnd.eu.kasparian.car+json",
            ),
        )
        assertEquals(
            "profile.ecigprofile",
            BrowserDownload.filenameFor(
                "https://example.com/profile.ecigprofile",
                null,
                "application/vnd.evolv.ecig.profile",
            ),
        )
    }

    @Test
    fun testMimeExtensionNamesEvolvSettingsToGeonextCompanions() {
        // The next application types were missing: an
        // Evolv ECig settings or theme, Exstream empower
        // or package, EZPix album or package, FastCopy
        // disk image, FDSN miniSEED or SEED, Ficlab FLB,
        // Filmit ZFC, FloGraphIt, Fluxtime clip,
        // FontForge SFD, FSC weblaunch, Fuzzysheet,
        // Genomatix Tuxedo, Genozip, Gentics GRD, Gentoo
        // GPKG, Geometry Explorer, or Geonext file served
        // without an extension in its name — or from the
        // site root, where the type names it — saved
        // extensionless (or as plain json/zip by suffix),
        // and nothing opens it by extension. A name
        // already carrying its extension gains no second,
        // long ones included.
        val known =
            mapOf(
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
            )
        for ((mime, extension) in known) {
            assertEquals(mime, extension, BrowserDownload.mimeExtension(mime))
        }
        assertEquals(
            "download.ecig",
            BrowserDownload.filenameFor(
                "https://example.com?get=1",
                null,
                "application/vnd.evolv.ecig.settings",
            ),
        )
        assertEquals(
            "theme.ecigtheme",
            BrowserDownload.filenameFor(
                "https://example.com/theme.ecigtheme",
                null,
                "application/vnd.evolv.ecig.theme",
            ),
        )
        assertEquals(
            "genome.genozip",
            BrowserDownload.filenameFor(
                "https://example.com/genome.genozip",
                null,
                "application/vnd.genozip",
            ),
        )
        assertEquals(
            "package.gpkg.tar",
            BrowserDownload.filenameFor(
                "https://example.com/package.gpkg.tar",
                null,
                "application/vnd.gentoo.gpkg",
            ),
        )
    }

    @Test
    fun testMimeExtensionNamesGeoplanToIbmElectronicCompanions() {
        // The next application types were missing: a
        // Geoplan, Geospace, Grafeq, Groove account, help,
        // identity message, injector, tool message, tool
        // template or vCard, HAL, HBCI, HDT, HHE lesson
        // player, HP HPGL, HPID, HPS, JLYT or PCL, HSL,
        // Hydrostatix SOF data, or IBM electronic media
        // file served without an extension in its name —
        // or from the site root, where the type names it —
        // saved extensionless (or as plain xml by suffix),
        // and nothing opens it by extension. A name
        // already carrying its extension gains no second,
        // long ones included.
        val known =
            mapOf(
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
            )
        for ((mime, extension) in known) {
            assertEquals(mime, extension, BrowserDownload.mimeExtension(mime))
        }
        assertEquals(
            "download.g2w",
            BrowserDownload.filenameFor(
                "https://example.com?get=1",
                null,
                "application/vnd.geoplan",
            ),
        )
        assertEquals(
            "data.sfd-hdstx",
            BrowserDownload.filenameFor(
                "https://example.com/data.sfd-hdstx",
                null,
                "application/vnd.hydrostatix.sof-data",
            ),
        )
    }

    @Test
    fun testMimeExtensionNamesHandheldToIsXprCompanions() {
        // The next application types were missing: a
        // HandHeld Entertainment, IBM MiniPay, rights
        // management or secure container, ICC profile,
        // IEEE 1905, igloader, ImageMeter folder or image,
        // Immervision IVP or IVU, IMS Common Cartridge,
        // Insors IGM, Intercon FormNet, Intergeo, Intuit
        // QBO or QFX, IPFS IPNS record, IPLD CAR, IP
        // Unplugged RC profile, iRepository package, or
        // IS-XPR file served without an extension in its
        // name — or from the site root, where the type
        // names it — saved extensionless (or as plain
        // xml/zip by suffix), and nothing opens it by
        // extension. A name already carrying its extension
        // gains no second, long ones included. The
        // HandHeld type is keyed lowercase, as the lookup
        // reads.
        val known =
            mapOf(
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
            )
        for ((mime, extension) in known) {
            assertEquals(mime, extension, BrowserDownload.mimeExtension(mime))
        }
        assertEquals(
            "download.zmm",
            BrowserDownload.filenameFor(
                "https://example.com?get=1",
                null,
                "application/vnd.handheld-entertainment+xml",
            ),
        )
        assertEquals(
            "record.ipns-record",
            BrowserDownload.filenameFor(
                "https://example.com/record.ipns-record",
                null,
                "application/vnd.ipfs.ipns-record",
            ),
        )
        assertEquals(
            "profile.rcprofile",
            BrowserDownload.filenameFor(
                "https://example.com/profile.rcprofile",
                null,
                "application/vnd.ipunplugged.rcprofile",
            ),
        )
    }

    @Test
    fun testMimeExtensionNamesIsacFcsToMcdCompanions() {
        // The next application types were missing: an ISAC
        // FCS, JAM, Java ME MIDlet RMS, JISP, Joost Joda
        // archive, Kenamea app, Kinar, Koan, Kodak
        // descriptor, LAS, LAS JSON or XML, Llamagraphics
        // Life Balance desktop or exchange, Logipipe
        // circuit, Loom, MacPorts port package, Mapbox
        // vector tile, Marlin DRM MDCF, Maxar 3TZ archive,
        // MaxMind database, or MCD file served without an
        // extension in its name — or from the site root,
        // where the type names it — saved extensionless
        // (or as plain json/xml/zip by suffix), and
        // nothing opens it by extension. A name already
        // carrying its extension gains no second, long
        // ones included.
        val known =
            mapOf(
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
            )
        for ((mime, extension) in known) {
            assertEquals(mime, extension, BrowserDownload.mimeExtension(mime))
        }
        assertEquals(
            "download.fcs",
            BrowserDownload.filenameFor(
                "https://example.com?get=1",
                null,
                "application/vnd.isac.fcs",
            ),
        )
        assertEquals(
            "data.lasjson",
            BrowserDownload.filenameFor(
                "https://example.com/data.lasjson",
                null,
                "application/vnd.las.las+json",
            ),
        )
        assertEquals(
            "package.portpkg",
            BrowserDownload.filenameFor(
                "https://example.com/package.portpkg",
                null,
                "application/vnd.macports.portpkg",
            ),
        )
    }

    @Test
    fun testMimeExtensionNamesMdlToMseqCompanions() {
        // The next application types were missing: an MDL,
        // MDL MBSDF, MedCalc data, MediaStation CD key,
        // MedicalHolodeck RecordXR, MFER, MFMP, Micrografx
        // Flo or IGX, Mobius DAF, DIS, MBK, MQY, MSL, PLC
        // or TXF, MODL, Mophun application or certificate,
        // MS-ASF, MSA disk image, or MSEQ file served
        // without an extension in its name — or from the
        // site root, where the type names it — saved
        // extensionless, and nothing opens it by
        // extension. A name already carrying its extension
        // gains no second.
        val known =
            mapOf(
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
            )
        for ((mime, extension) in known) {
            assertEquals(mime, extension, BrowserDownload.mimeExtension(mime))
        }
        assertEquals(
            "download.mdl",
            BrowserDownload.filenameFor(
                "https://example.com?get=1",
                null,
                "application/vnd.mdl",
            ),
        )
        assertEquals(
            "data.mbsdf",
            BrowserDownload.filenameFor(
                "https://example.com/data.mbsdf",
                null,
                "application/vnd.mdl-mbsdf",
            ),
        )
    }

    @Test
    fun testMimeExtensionNamesMultiadToOnepagerCompanions() {
        // The next application types were missing: a MultiAd
        // Creator or Creator CIF, Musician, muvee style,
        // MyNFC taglet, Nebumind line, Nervana,
        // Neurolanguage NLU, NIMN, NITF, NobleNet
        // directory, sealer or web, Nokia N-Gage data or
        // radio preset or presets, Novadigm EDM, EDX or
        // EXT, OLPC Sugar, OMA DD2, or OnePager file served
        // without an extension in its name — or from the
        // site root, where the type names it — saved
        // extensionless (the OMA DD2 as plain xml by its
        // suffix), and nothing opens it by extension. A
        // name already carrying its extension gains no
        // second.
        val known =
            mapOf(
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
            )
        for ((mime, extension) in known) {
            assertEquals(mime, extension, BrowserDownload.mimeExtension(mime))
        }
        assertEquals(
            "download.crtr",
            BrowserDownload.filenameFor(
                "https://example.com?get=1",
                null,
                "application/vnd.multiad.creator",
            ),
        )
        assertEquals(
            "data.cif",
            BrowserDownload.filenameFor(
                "https://example.com/data.cif",
                null,
                "application/vnd.multiad.creator.cif",
            ),
        )
    }

    @Test
    fun testMimeExtensionNamesOnepagertampToPowerbuilderCompanions() {
        // The next application types were missing: a
        // OnePager tamp, tamx, tat, tatp or tatx, OpenEye
        // OEB, OSA NetDeploy, OSGeo MapGuide package, OSGi
        // deployment package or subsystem, OXLI countgraph,
        // Palm, Panoply, PatentDive, Pawaafile, PG format
        // or osasli, PiAccess application licence, Picsel,
        // PMI widget, PocketLearn, or PowerBuilder file
        // served without an extension in its name — or from
        // the site root, where the type names it — saved
        // extensionless, and nothing opens it by extension.
        // A name already carrying its extension gains no
        // second.
        val known =
            mapOf(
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
            )
        for ((mime, extension) in known) {
            assertEquals(mime, extension, BrowserDownload.mimeExtension(mime))
        }
        assertEquals(
            "download.tamp",
            BrowserDownload.filenameFor(
                "https://example.com?get=1",
                null,
                "application/vnd.onepagertamp",
            ),
        )
        assertEquals(
            "data.tamx",
            BrowserDownload.filenameFor(
                "https://example.com/data.tamx",
                null,
                "application/vnd.onepagertamx",
            ),
        )
    }

    @Test
    fun testMimeExtensionNamesPreminetToSealedPptCompanions() {
        // The next application types were missing: a
        // Preminet, PreviewSystems Box, Proteus magazine,
        // PSFS, Publishare delta tree, PVI PTID1, Qualcomm
        // BREW app resource, Quobject Quox document,
        // Rainstor data, RealVNC BED, Resilient Logic,
        // RIG CryptoNote, RIM COD, Route 66 Link66,
        // SailingTracker track, SAR, or Sealed 3DF, CSF,
        // DOC, EML, MHT or PPT file served without an
        // extension in its name — or from the site root,
        // where the type names it — saved extensionless,
        // and nothing opens it by extension. A name already
        // carrying its extension gains no second, including
        // the long Preminet and CryptoNote extensions.
        val known =
            mapOf(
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
            )
        for ((mime, extension) in known) {
            assertEquals(mime, extension, BrowserDownload.mimeExtension(mime))
        }
        assertEquals(
            "download.preminet",
            BrowserDownload.filenameFor(
                "https://example.com?get=1",
                null,
                "application/vnd.preminet",
            ),
        )
        assertEquals(
            "data.cryptonote",
            BrowserDownload.filenameFor(
                "https://example.com/data.cryptonote",
                null,
                "application/vnd.rig.cryptonote",
            ),
        )
    }

    @Test
    fun testMimeExtensionNamesSealedTiffToSoftware602Companions() {
        // The next application types were missing: a Sealed
        // TIFF or XLS, SealedMedia SoftSeal HTML or PDF,
        // SeeMail, Sema, Semd, Semf, Shade save file, Shana
        // Informed form data, form template, interchange or
        // package, SHP, SHX, Sigrok session, SimTech
        // MindMapper, SMAF, Smintio portals archive, SNESDev
        // page table, or Software602 filler form or zipped
        // form file served without an extension in its name
        // — or from the site root, where the type names it —
        // saved extensionless (the Software602 form as plain
        // xml by its suffix), and nothing opens it by
        // extension. The SimTech type is keyed lowercase for
        // the lowercasing lookup. A name already carrying its
        // extension gains no second.
        val known =
            mapOf(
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
            )
        for ((mime, extension) in known) {
            assertEquals(mime, extension, BrowserDownload.mimeExtension(mime))
        }
        assertEquals(
            "download.stif",
            BrowserDownload.filenameFor(
                "https://example.com?get=1",
                null,
                "application/vnd.sealed.tiff",
            ),
        )
        assertEquals(
            "data.ptrom",
            BrowserDownload.filenameFor(
                "https://example.com/data.ptrom",
                null,
                "application/vnd.snesdev-page-table",
            ),
        )
    }

    @Test
    fun testMimeExtensionNamesSolentToUiqCompanions() {
        // The next application types were missing: a Solent
        // SDKM, Spotfire DXP or SFS, Sun WADL, SUS calendar,
        // Sybyl MOL2, Sycle, Syft, SyncML, SyncML DM WBXML,
        // DM XML or DM DDF, Tao intent module archive, QVD,
        // think-cell PPTTC, TML, T-Mobile LiveTV, Trid TPT,
        // Triscape MXS, TrueApp, UFDL, or UIQ theme file
        // served without an extension in its name — or from
        // the site root, where the type names it — saved
        // extensionless (the XML and JSON types as plain
        // xml or json by their suffix), and nothing opens
        // it by extension. A name already carrying its
        // extension gains no second.
        val known =
            mapOf(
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
            )
        for ((mime, extension) in known) {
            assertEquals(mime, extension, BrowserDownload.mimeExtension(mime))
        }
        assertEquals(
            "download.sdkm",
            BrowserDownload.filenameFor(
                "https://example.com?get=1",
                null,
                "application/vnd.solent.sdkm+xml",
            ),
        )
        assertEquals(
            "data.utz",
            BrowserDownload.filenameFor(
                "https://example.com/data.utz",
                null,
                "application/vnd.uiq.theme",
            ),
        )
    }

    @Test
    fun testMimeExtensionNamesUmajinToWolframCompanions() {
        // The next application types were missing: an Umajin,
        // UOML, URI map, VCX, VD study, Veritone AION,
        // Veryant Thin, VES encrypted, Vidsoft
        // vidconference, Visionary, VSF, WAP SIC, SLC,
        // WBXML, WMLC or WMLScriptC, Wasmflow WAFL,
        // WebTurbo, WFA P2P or WSC, WMC, or Wolfram
        // Mathematica package file served without an
        // extension in its name — or from the site root,
        // where the type names it — saved extensionless
        // (the XML and JSON types as plain xml or json by
        // their suffix), and nothing opens it by extension.
        // A name already carrying its extension gains no
        // second.
        val known =
            mapOf(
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
            )
        for ((mime, extension) in known) {
            assertEquals(mime, extension, BrowserDownload.mimeExtension(mime))
        }
        assertEquals(
            "download.umj",
            BrowserDownload.filenameFor(
                "https://example.com?get=1",
                null,
                "application/vnd.umajin",
            ),
        )
        assertEquals(
            "data.m",
            BrowserDownload.filenameFor(
                "https://example.com/data.m",
                null,
                "application/vnd.wolfram.mathematica.package",
            ),
        )
    }

    @Test
    fun testMimeExtensionNamesWqdToWsdlCompanions() {
        // The next application types were missing: a WQD,
        // WT STF, WV CSP, XFDL, XMPie CPKG, DPKG, PPKG
        // or XLIM, Yamaha HV dictionary, script or voice,
        // OpenScoreFormat, SMAF audio or phrase, Yaoweme,
        // Yellowriver custom menu, ZUL, Zzazz deck,
        // VoiceXML, voucher CMS, watcher info, or WSDL
        // file served without an extension in its name —
        // or from the site root, where the type names it
        // — saved extensionless (the XML and JSON types
        // as plain xml or json by their suffix), and
        // nothing opens it by extension. A name already
        // carrying its extension gains no second.
        val known =
            mapOf(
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
            )
        for ((mime, extension) in known) {
            assertEquals(mime, extension, BrowserDownload.mimeExtension(mime))
        }
        assertEquals(
            "download.wqd",
            BrowserDownload.filenameFor(
                "https://example.com?get=1",
                null,
                "application/vnd.wqd",
            ),
        )
        assertEquals(
            "data.wsdl",
            BrowserDownload.filenameFor(
                "https://example.com/data.wsdl",
                null,
                "application/wsdl+xml",
            ),
        )
    }

    @Test
    fun testMimeExtensionNamesWspolicyToMakerCompanions() {
        // The next application types were missing: a
        // WS-Policy, Lotus 1-2-3, bcpio, CDF, CDLink,
        // COMSOL, font, PCF font, GanttProject, graphing
        // calculator, GNU tar or compressed GNU tar, HWP,
        // ICA, Info, Internet signup, iPhone, Jmol, LyX,
        // LZH, LZX, or FrameMaker file served without an
        // extension in its name — or from the site root,
        // where the type names it — saved extensionless
        // (the XML type as plain xml by its suffix), and
        // nothing opens it by extension. A name already
        // carrying its extension gains no second.
        val known =
            mapOf(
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
            )
        for ((mime, extension) in known) {
            assertEquals(mime, extension, BrowserDownload.mimeExtension(mime))
        }
        assertEquals(
            "download.wspolicy",
            BrowserDownload.filenameFor(
                "https://example.com?get=1",
                null,
                "application/wspolicy+xml",
            ),
        )
        assertEquals(
            "data.wspolicy",
            BrowserDownload.filenameFor(
                "https://example.com/data.wspolicy",
                null,
                "application/wspolicy+xml",
            ),
        )
    }

    @Test
    fun testMimeExtensionNamesMsdosToXcapDiffCompanions() {
        // The next application types were missing: an
        // MS-DOS program, Netscape proxy autoconfig, NWC,
        // Oz application, QGIS, QuickTime player, RDP,
        // Silverlight, SV4 cpio or CRC, TeX GF or PK,
        // trash, troff man/me/ms, ustar, WAIS source,
        // Wingz, or XCAP att/caps/diff file served without
        // an extension in its name — or from the site root,
        // where the type names it — saved extensionless
        // (the XML types as plain xml by their suffix),
        // and nothing opens it by extension. A name
        // already carrying its extension gains no second.
        val known =
            mapOf(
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
            )
        for ((mime, extension) in known) {
            assertEquals(mime, extension, BrowserDownload.mimeExtension(mime))
        }
        assertEquals(
            "download.sv4cpio",
            BrowserDownload.filenameFor(
                "https://example.com?get=1",
                null,
                "application/x-sv4cpio",
            ),
        )
        assertEquals(
            "data.sv4cpio",
            BrowserDownload.filenameFor(
                "https://example.com/data.sv4cpio",
                null,
                "application/x-sv4cpio",
            ),
        )
    }

    @Test
    fun testMimeExtensionNamesXcapElToParasolidCompanions() {
        // The last listed types were missing: an XCAP el,
        // error or ns, XFDF, XLIFF, XML DTD or external
        // parsed entity, XOP, XV, YANG or YIN file, a
        // Molconn-Z file, or a Parasolid transmit binary
        // or text file served without an extension in its
        // name — or from the site root, where the type
        // names it — saved extensionless (the XML types
        // as plain xml by their suffix), and nothing opens
        // it by extension. A name already carrying its
        // extension gains no second, the underscored
        // Parasolid extensions included.
        val known =
            mapOf(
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
        for ((mime, extension) in known) {
            assertEquals(mime, extension, BrowserDownload.mimeExtension(mime))
        }
        assertEquals(
            "download.x_b",
            BrowserDownload.filenameFor(
                "https://example.com?get=1",
                null,
                "model/vnd.parasolid.transmit.binary",
            ),
        )
        assertEquals(
            "data.x_b",
            BrowserDownload.filenameFor(
                "https://example.com/data.x_b",
                null,
                "model/vnd.parasolid.transmit.binary",
            ),
        )
        assertEquals(
            "data.x_t",
            BrowserDownload.filenameFor(
                "https://example.com/data.x_t",
                null,
                "model/vnd.parasolid.transmit.text",
            ),
        )
    }
}
