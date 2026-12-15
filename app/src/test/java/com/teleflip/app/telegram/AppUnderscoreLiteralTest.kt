package com.teleflip.app.telegram

import org.junit.Assert.assertEquals
import org.junit.Test

class AppUnderscoreLiteralTest {
    @Test
    fun underscoresAfterAppStayLiteral() {
        assertEquals(
            "app\\_build\\_gradle",
            AppUnderscoreLiteral.escapeForMarkdownV2("app_build_gradle"),
        )
        assertEquals(
            "see app\\_name here",
            AppUnderscoreLiteral.escapeForMarkdownV2("see app_name here"),
        )
    }

    @Test
    fun underscoresInAppPathsStayLiteral() {
        assertEquals(
            "app/src/main\\_file.kt",
            AppUnderscoreLiteral.escapeForMarkdownV2("app/src/main_file.kt"),
        )
        assertEquals(
            "app-build\\_name",
            AppUnderscoreLiteral.escapeForMarkdownV2("app-build_name"),
        )
    }

    @Test
    fun intentionalItalicElsewhereIsUntouched() {
        assertEquals(
            "_italic_ and my_file_name",
            AppUnderscoreLiteral.escapeForMarkdownV2("_italic_ and my_file_name"),
        )
        assertEquals(
            "apple_pie and app2_name",
            AppUnderscoreLiteral.escapeForMarkdownV2("apple_pie and app2_name"),
        )
    }

    @Test
    fun codeSpansAndEscapedUnderscoresAreUntouched() {
        assertEquals(
            "`app_name` and app\\_name",
            AppUnderscoreLiteral.escapeForMarkdownV2("`app_name` and app\\_name"),
        )
    }

    @Test
    fun linkDestinationsAreUntouched() {
        assertEquals(
            "[app\\_name](https://example.com/app_name)",
            AppUnderscoreLiteral.escapeForMarkdownV2("[app_name](https://example.com/app_name)"),
        )
    }

    @Test
    fun underscoresInMentionsStayLiteral() {
        assertEquals(
            "ping @linkpoint\\_flip now",
            AppUnderscoreLiteral.escapeForMarkdownV2("ping @linkpoint_flip now"),
        )
        assertEquals(
            "@xynthetix\\_bot and @a\\_b\\_c",
            AppUnderscoreLiteral.escapeForMarkdownV2("@xynthetix_bot and @a_b_c"),
        )
        assertEquals(
            "(@some\\_one)",
            AppUnderscoreLiteral.escapeForMarkdownV2("(@some_one)"),
        )
    }

    @Test
    fun emailsAreNotMentions() {
        assertEquals(
            "mail user@host_name.example",
            AppUnderscoreLiteral.escapeForMarkdownV2("mail user@host_name.example"),
        )
    }

    @Test
    fun textWithoutUnderscoresIsUnchanged() {
        assertEquals("plain text", AppUnderscoreLiteral.escapeForMarkdownV2("plain text"))
        assertEquals("", AppUnderscoreLiteral.escapeForMarkdownV2(""))
    }
}
