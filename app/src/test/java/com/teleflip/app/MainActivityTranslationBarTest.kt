package com.teleflip.app

import android.view.KeyEvent
import android.view.View
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatSecondaryMetadata
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageStatus
import com.teleflip.app.telegram.TelegramManager
import com.teleflip.app.ui.MenuOption
import com.teleflip.app.ui.OptionsMenuDialog
import kotlinx.coroutines.flow.MutableStateFlow
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito
import org.mockito.Mockito.mock
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w320dp-h640dp")
class MainActivityTranslationBarTest {
    private lateinit var controller: ActivityController<MainActivity>
    private lateinit var activity: MainActivity
    private lateinit var telegramManager: TelegramManager
    private lateinit var mockClient: Client

    private val chatId = 3001L
    private val sampleMessages =
        listOf(
            MessageModel(
                id = 201L,
                chatId = chatId,
                senderName = "Carlos",
                text = "Hola equipo",
                time = "10:00",
                isOutbound = false,
                status = MessageStatus.SENT,
                mediaType = MediaType.NONE,
                isPinned = true,
            ),
            MessageModel(
                id = 202L,
                chatId = chatId,
                senderName = "Carlos",
                text = "[Photo]",
                time = "10:01",
                isOutbound = false,
                status = MessageStatus.SENT,
                mediaType = MediaType.PHOTO,
                mediaCaption = "Foto de la oficina",
            ),
        )

    @Before
    fun setUp() {
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        activity = controller.get()
        mockClient = mock(Client::class.java)

        val tgField = MainActivity::class.java.getDeclaredField("telegramManager")
        tgField.isAccessible = true
        telegramManager = tgField.get(activity) as TelegramManager
        telegramManager.setTdClientForTesting(mockClient)
        telegramManager.translationTargetLanguage = "en"
    }

    @After
    fun tearDown() {
        controller.pause().stop().destroy()
        ShadowLooper.idleMainLooper()
    }

    private fun openConversation(
        isTranslatable: Boolean = true,
        hasAutomaticTranslation: Boolean = false,
        pinnedIds: List<Long> = listOf(201L),
    ): ChatModel {
        val chat =
            ChatModel(
                id = chatId,
                title = "Equipo ES",
                lastMessage = "Hola equipo",
                time = "10:01",
                unreadCount = 0,
                chatType = ChatType.GROUP,
                avatarLetters = "EQ",
                pinnedMessageIds = pinnedIds,
                secondaryMetadata = ChatSecondaryMetadata(isTranslatable = isTranslatable, hasAutomaticTranslation = hasAutomaticTranslation),
            )

        val messagesField = TelegramManager::class.java.getDeclaredField("_messages")
        messagesField.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val messagesFlow = messagesField.get(telegramManager) as MutableStateFlow<Map<Long, List<MessageModel>>>
        messagesFlow.value = mapOf(chatId to sampleMessages)

        val renderMethod =
            MainActivity::class.java.getDeclaredMethod(
                "renderConversation",
                ChatModel::class.java,
                java.lang.Long::class.java,
            )
        renderMethod.isAccessible = true
        renderMethod.invoke(activity, chat, null)
        ShadowLooper.idleMainLooper()
        layoutDecorView()
        return chat
    }

    private fun layoutDecorView() {
        val root = activity.window.decorView
        root.measure(
            View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
        )
        root.layout(0, 0, 320, 800)
        ShadowLooper.idleMainLooper()
    }

    private fun dispatchDown(keyCode: Int): Boolean {
        val handled = activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        ShadowLooper.idleMainLooper()
        return handled
    }

    private fun focusMessage(pos: Int) {
        val method =
            MainActivity::class.java.getDeclaredMethod(
                "focusMessageAt",
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
            )
        method.isAccessible = true
        method.invoke(activity, pos, 0)
        ShadowLooper.idleMainLooper()
    }

    private fun getDialogOptions(dialog: OptionsMenuDialog): List<MenuOption> {
        val optionsField = OptionsMenuDialog::class.java.getDeclaredField("options")
        optionsField.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        return optionsField.get(dialog) as List<MenuOption>
    }

    @Test
    fun bannerIsHiddenForNonTranslatableChat() {
        openConversation(isTranslatable = false, hasAutomaticTranslation = false)
        val banner = activity.findViewById<View>(R.id.layout_translation_banner)
        assertEquals(View.GONE, banner.visibility)
    }

    @Test
    fun dpadNavigationFocusesTranslationBannerAndTogglesInlineTranslationsWithoutStealingFocus() {
        openConversation(isTranslatable = true, pinnedIds = listOf(201L))
        Mockito.reset(mockClient)

        val translateCalls = mutableListOf<TdApi.TranslateMessageText>()
        Mockito.doAnswer { inv ->
            val fn = inv.getArgument<TdApi.Function<*>>(0)
            val handler = inv.getArgument<Client.ResultHandler>(1)
            if (fn is TdApi.TranslateMessageText) {
                translateCalls.add(fn)
                val translated =
                    if (fn.messageId == 201L) "Hello team" else "Photo of the office"
                handler.onResult(TdApi.FormattedText(translated, emptyArray()))
            }
            null
        }.`when`(mockClient).send(Mockito.any<TdApi.Function<*>>(), Mockito.any<Client.ResultHandler>())

        val translationBanner = activity.findViewById<View>(R.id.layout_translation_banner)
        val translationBannerText = activity.findViewById<TextView>(R.id.tv_translation_banner_text)
        val pinnedBanner = activity.findViewById<View>(R.id.layout_pinned_banner)
        val leftSoftkey = activity.findViewById<TextView>(R.id.tv_softkey_left)
        val centerSoftkey = activity.findViewById<TextView>(R.id.tv_softkey_center)
        val rv = activity.findViewById<RecyclerView>(R.id.rv_messages)

        assertEquals(View.VISIBLE, translationBanner.visibility)
        assertEquals("Translate to EN", translationBannerText.text.toString())

        // Single-slot top banner shows translation (higher priority than pinned) and cycles horizontally
        focusMessage(0)
        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_UP))
        assertTrue(translationBanner.hasFocus())
        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_RIGHT))
        assertTrue(pinnedBanner.hasFocus())
        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_LEFT))
        assertTrue(translationBanner.hasFocus())
        assertEquals("Options", leftSoftkey.text.toString())
        assertEquals("Translate", centerSoftkey.text.toString())

        // Toggle whole-chat translation ON
        translationBanner.performClick()
        ShadowLooper.idleMainLooper()
        layoutDecorView()

        assertEquals(2, translateCalls.size)
        assertEquals("Translated to EN · Show Original", translationBannerText.text.toString())
        assertEquals("Original", centerSoftkey.text.toString())
        assertTrue("Focus must remain on translation banner", translationBanner.hasFocus())

        // Verify inline text and caption + footer rendered without mutating MessageModel
        val holder0 = rv.findViewHolderForAdapterPosition(0)
        val holder1 = rv.findViewHolderForAdapterPosition(1)
        assertNotNull(holder0)
        assertNotNull(holder1)
        assertEquals("Hello team", holder0!!.itemView.findViewById<TextView>(R.id.tv_message_text).text.toString())
        assertEquals(
            "Translated · EN",
            holder0.itemView.findViewById<TextView>(R.id.tv_translation_footer).text.toString(),
        )
        assertEquals(
            View.VISIBLE,
            holder0.itemView.findViewById<TextView>(R.id.tv_translation_footer).visibility,
        )
        assertEquals(
            "Photo of the office",
            holder1!!.itemView.findViewById<TextView>(R.id.tv_message_text).text.toString(),
        )
        assertEquals("Hola equipo", sampleMessages[0].text)
        assertEquals("Foto de la oficina", sampleMessages[1].mediaCaption)

        // Toggle OFF restores originals immediately without re-fetching
        translationBanner.performClick()
        ShadowLooper.idleMainLooper()
        layoutDecorView()

        assertEquals(2, translateCalls.size)
        assertEquals("Translate to EN", translationBannerText.text.toString())
        assertEquals("Translate", centerSoftkey.text.toString())
        assertEquals(
            "Hola equipo",
            rv.findViewHolderForAdapterPosition(0)!!
                .itemView.findViewById<TextView>(R.id.tv_message_text).text.toString(),
        )
        assertEquals(
            View.GONE,
            rv.findViewHolderForAdapterPosition(0)!!
                .itemView.findViewById<TextView>(R.id.tv_translation_footer).visibility,
        )

        // D-pad Down moves from the single-slot top banner directly back to message 0
        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_DOWN))
        assertTrue(rv.findViewHolderForAdapterPosition(0)!!.itemView.hasFocus())
    }

    @Test
    fun lskOnTranslationBannerOpensOptionsAndHideBarHidesBanner() {
        openConversation(isTranslatable = true, pinnedIds = listOf(201L))
        val translationBanner = activity.findViewById<View>(R.id.layout_translation_banner)
        val pinnedBanner = activity.findViewById<View>(R.id.layout_pinned_banner)
        translationBanner.requestFocus()
        ShadowLooper.idleMainLooper()

        assertTrue(dispatchDown(KeyEvent.KEYCODE_MENU))
        val dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull("Translation options menu should open on LSK", dialog)
        val options = getDialogOptions(dialog!!)
        assertEquals(2, options.size)
        assertTrue(options[0].title.contains("Switch Language"))
        assertTrue(options[1].title.contains("Hide Translation Bar"))

        options[1].action()
        ShadowLooper.idleMainLooper()

        assertEquals(View.GONE, translationBanner.visibility)
        assertFalse(translationBanner.hasFocus())
        assertTrue(pinnedBanner.hasFocus())
    }
}
