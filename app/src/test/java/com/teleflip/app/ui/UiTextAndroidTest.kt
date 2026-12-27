package com.teleflip.app.ui

import android.content.Context
import android.content.res.Configuration
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.R
import com.teleflip.app.model.ChatMetadataPolicy
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatUnreadCountsLabel
import com.teleflip.app.model.UiText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class UiTextAndroidTest {
    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    fun resolvesStringPluralNestedAndJoinedResourcesWithAndroidContext() {
        val single = UiText.plural(R.plurals.label_unread_mentions_cd, 1, 1)
        val multi = UiText.plural(R.plurals.label_unread_mentions_cd, 3, 3)
        assertEquals("1 unread mention", single.resolve(context))
        assertEquals("3 unread mentions", multi.resolve(context))

        val joined =
            UiText.joined(
                listOf(UiText.of("10:15"), multi),
                UiText.of(", "),
            )
        assertEquals("10:15, 3 unread mentions", joined.resolve(context))

        val unreadCd = ChatUnreadCountsLabel.contentDescription(2, 1, 0)
        assertEquals("2 unread mentions, 1 unread reaction", unreadCd?.resolve(context))
    }

    @Test
    fun resolvesSoftkeyLayoutAndLocalizedSoftkeyContentDescriptions() {
        val themedContext = ContextThemeWrapper(context, R.style.Theme_TeleFlip)
        val view = LayoutInflater.from(themedContext).inflate(R.layout.layout_softkeys, null)
        val tvLeft = view.findViewById<TextView>(R.id.tv_softkey_left)
        val tvCenter = view.findViewById<TextView>(R.id.tv_softkey_center)
        val tvRight = view.findViewById<TextView>(R.id.tv_softkey_right)

        assertEquals(context.getString(R.string.softkey_options), tvLeft.text.toString())
        assertEquals(context.getString(R.string.softkey_open), tvCenter.text.toString())
        assertEquals(context.getString(R.string.softkey_back), tvRight.text.toString())

        val manager = SoftkeyManager(tvLeft, tvCenter, tvRight)
        manager.updateUiText(
            UiText.resource(R.string.softkey_options),
            UiText.resource(R.string.softkey_select),
            UiText.resource(R.string.softkey_back),
        )
        assertEquals("Options softkey", tvLeft.contentDescription.toString())
        assertEquals("Select softkey", tvCenter.contentDescription.toString())
        assertEquals("Back softkey", tvRight.contentDescription.toString())
    }

    @Test
    fun resolvesOptionsMenuDialogUiTextOptionTitles() {
        val option = MenuOption(1, UiText.resource(R.string.softkey_options)) {}
        val dialog = OptionsMenuDialog(context, "Menu", listOf(option))
        val field = OptionsMenuDialog::class.java.getDeclaredField("options").apply { isAccessible = true }

        @Suppress("UNCHECKED_CAST")
        val resolved = field.get(dialog) as List<MenuOption>
        assertEquals("Options", resolved.single().title)
    }

    @Test
    fun resolvesUnderPseudolocaleEnXaConfiguration() {
        val config = Configuration(context.resources.configuration)
        config.setLocale(Locale.Builder().setLanguage("en").setRegion("XA").build())
        val pseudoContext = context.createConfigurationContext(config)

        val chat =
            ChatModel(
                id = 1L,
                title = "Test",
                lastMessage = "Hi",
                time = "12:00",
                unreadCount = 0,
                chatType = com.teleflip.app.model.ChatType.DIRECT,
                avatarLetters = "T",
                unreadMentionCount = 4,
            )
        val desc = ChatMetadataPolicy.timeContentDescription(chat)?.resolve(pseudoContext)
        assertNotNull(desc)
        assertTrue(desc!!.contains("12:00"))
        assertTrue(desc.contains("4"))
    }
}
