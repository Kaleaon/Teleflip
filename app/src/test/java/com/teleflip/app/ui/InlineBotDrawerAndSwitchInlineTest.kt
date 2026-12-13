package com.teleflip.app.ui

import android.app.Application
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.SavedGifItem
import com.teleflip.app.telegram.TelegramManager
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.any
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w320dp-h533dp-hdpi", application = Application::class)
class InlineBotDrawerAndSwitchInlineTest {
    private fun setupHost(
        activity: AppCompatActivity,
        manager: TelegramManager,
        chat: ChatModel,
        replyMsg: MessageModel? = null,
    ): TestDrawerFixture {
        activity.setTheme(R.style.Theme_TeleFlip)
        val root = LayoutInflater.from(activity).inflate(R.layout.view_chat_conversation, null)
        activity.setContentView(root)
        val softkeyBar = LayoutInflater.from(activity).inflate(R.layout.layout_softkeys, null)
        val softkeyManager =
            SoftkeyManager(
                softkeyBar,
                softkeyBar.findViewById(R.id.tv_softkey_left),
                softkeyBar.findViewById(R.id.tv_softkey_center),
                softkeyBar.findViewById(R.id.tv_softkey_right),
            )
        var activeReply = replyMsg
        var openedChat: ChatModel? = null
        val toasts = mutableListOf<Pair<String, Boolean>>()
        val controller =
            InlineBotDrawerController(
                activity = activity,
                telegramManager = manager,
                softkeyManager = { softkeyManager },
                scope = { activity.lifecycleScope },
                host =
                    object : InlineBotDrawerHost {
                        override fun activeChat(): ChatModel = chat

                        override fun activeReplyMessage(): MessageModel? = activeReply

                        override fun activeEditMessage(): MessageModel? = null

                        override fun clearReplyOrEditMode() {
                            activeReply = null
                        }

                        override fun cancelDraftSync() {}

                        override fun updateComposeSoftkeys(chat: ChatModel) {}

                        override fun openChat(chat: ChatModel) {
                            openedChat = chat
                        }

                        override fun focusAboveDrawer(): Boolean = false

                        override fun showToast(
                            msg: String,
                            isError: Boolean,
                        ) {
                            toasts.add(msg to isError)
                        }
                    },
            )
        val etCompose = root.findViewById<EditText>(R.id.et_message_input)
        controller.bind(root, etCompose)
        return TestDrawerFixture(
            root = root,
            etCompose = etCompose,
            controller = controller,
            softkeyManager = softkeyManager,
            getActiveReply = { activeReply },
            getOpenedChat = { openedChat },
            toasts = toasts,
        )
    }

    private data class TestDrawerFixture(
        val root: View,
        val etCompose: EditText,
        val controller: InlineBotDrawerController,
        val softkeyManager: SoftkeyManager,
        val getActiveReply: () -> MessageModel?,
        val getOpenedChat: () -> ChatModel?,
        val toasts: MutableList<Pair<String, Boolean>>,
    )

    @Test
    fun composeInlineQueryDisplaysResultsSendsWithReplyAndClearsDraft() {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume()
        val activity = controller.get()
        val manager = TelegramManager(activity)
        val client = mock(Client::class.java)
        manager.setTdClientForTesting(client)
        val sentInlineRequests = mutableListOf<TdApi.SendInlineQueryResultMessage>()

        doAnswer { inv ->
            val req = inv.getArgument<TdApi.Function<*>>(0)
            val handler = inv.getArgument<Client.ResultHandler>(1)
            when (req) {
                is TdApi.SearchPublicChat -> handler.onResult(TdApi.Chat().apply { type = TdApi.ChatTypePrivate(50L) })
                is TdApi.GetUser ->
                    handler.onResult(
                        TdApi.User().apply {
                            id = 50L
                            type = TdApi.UserTypeBot().apply { isInline = true }
                        },
                    )
                is TdApi.GetInlineQueryResults ->
                    handler.onResult(
                        TdApi.InlineQueryResults(
                            1234L,
                            null,
                            arrayOf(
                                TdApi.InlineQueryResultArticle("res_1", "https://kotlinlang.org", "Kotlin", "Modern language", null),
                            ),
                            "",
                        ),
                    )
                is TdApi.SendInlineQueryResultMessage -> {
                    sentInlineRequests.add(req)
                    handler.onResult(TdApi.Message().apply { id = 999L })
                }
            }
            null
        }.`when`(client).send(any(), any())

        val chat = ChatModel(id = 10L, title = "General", lastMessage = "", time = "", unreadCount = 0, avatarLetters = "G", chatType = ChatType.GROUP)
        val replyMsg = MessageModel(id = 77L, chatId = 10L, senderName = "Alice", text = "What is Kotlin?", time = "12:00", isOutbound = false)
        val fixture = setupHost(activity, manager, chat, replyMsg = replyMsg)

        fixture.etCompose.setText("@wiki kotlin")
        fixture.controller.onComposeTextChanged("@wiki kotlin")
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS)

        val drawer = fixture.root.findViewById<View>(R.id.layout_inline_bot_drawer)
        val rv = fixture.root.findViewById<RecyclerView>(R.id.rv_inline_results)
        assertEquals(View.VISIBLE, drawer.visibility)
        assertEquals(View.VISIBLE, rv.visibility)
        assertEquals(1, rv.adapter?.itemCount)

        // Layout and click the first result row
        rv.measure(View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(150, View.MeasureSpec.EXACTLY))
        rv.layout(0, 0, 320, 150)
        val vh = rv.findViewHolderForAdapterPosition(0)
        assertNotNull(vh)
        vh!!.itemView.performClick()
        ShadowLooper.idleMainLooper()

        assertEquals(1, sentInlineRequests.size)
        val sent = sentInlineRequests[0]
        assertEquals(10L, sent.chatId)
        assertEquals(1234L, sent.queryId)
        assertEquals("res_1", sent.resultId)
        assertEquals(77L, (sent.replyTo as? TdApi.InputMessageReplyToMessage)?.messageId)
        assertEquals("", fixture.etCompose.text.toString())
        assertEquals(null, fixture.getActiveReply())
        assertFalse(fixture.controller.isVisible())

        controller.pause().stop().destroy()
    }

    @Test
    fun dismissClosesDrawerWithoutLosingTypedTextAndNonInlineBotStaysHidden() {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume()
        val activity = controller.get()
        val manager = TelegramManager(activity)
        val client = mock(Client::class.java)
        manager.setTdClientForTesting(client)

        doAnswer { inv ->
            val req = inv.getArgument<TdApi.Function<*>>(0)
            val handler = inv.getArgument<Client.ResultHandler>(1)
            when (req) {
                is TdApi.SearchPublicChat ->
                    if (req.username == "wiki") {
                        handler.onResult(TdApi.Chat().apply { type = TdApi.ChatTypePrivate(50L) })
                    } else {
                        handler.onResult(TdApi.Chat().apply { type = TdApi.ChatTypePrivate(60L) })
                    }
                is TdApi.GetUser ->
                    if (req.userId == 50L) {
                        handler.onResult(TdApi.User().apply { type = TdApi.UserTypeBot().apply { isInline = true } })
                    } else {
                        handler.onResult(TdApi.User().apply { type = TdApi.UserTypeRegular() })
                    }
                is TdApi.GetInlineQueryResults ->
                    handler.onResult(
                        TdApi.InlineQueryResults(
                            12L,
                            TdApi.InlineQueryResultsButton("Setup Bot", TdApi.InlineQueryResultsButtonTypeStartBot("cfg")),
                            emptyArray(),
                            "",
                        ),
                    )
            }
            null
        }.`when`(client).send(any(), any())

        val chat2 = ChatModel(id = 10L, title = "General", lastMessage = "", time = "", unreadCount = 0, avatarLetters = "G", chatType = ChatType.GROUP)
        val fixture = setupHost(activity, manager, chat2)

        // Switch-PM prompt appears even when results are empty, and dismiss preserves text
        fixture.etCompose.setText("@wiki ")
        fixture.controller.onComposeTextChanged("@wiki ")
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS)

        val btnSwitchPm = fixture.root.findViewById<Button>(R.id.btn_inline_switch_pm)
        assertTrue(fixture.controller.isVisible())
        assertEquals(View.VISIBLE, btnSwitchPm.visibility)
        assertTrue(btnSwitchPm.text.toString().contains("Setup Bot"))

        fixture.controller.dismiss(preserveText = true)
        assertFalse(fixture.controller.isVisible())
        assertEquals("@wiki ", fixture.etCompose.text.toString())

        // Non-inline username fails quietly
        fixture.etCompose.setText("@alice hello")
        fixture.controller.onComposeTextChanged("@alice hello")
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS)
        assertFalse(fixture.controller.isVisible())
        assertEquals("@alice hello", fixture.etCompose.text.toString())

        controller.pause().stop().destroy()
    }

    @Test
    fun switchInlineButtonPrefillsCurrentChat() {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume()
        val activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)
        val manager = TelegramManager(activity)
        val client = mock(Client::class.java)
        manager.setTdClientForTesting(client)

        doAnswer { inv ->
            val req = inv.getArgument<TdApi.Function<*>>(0)
            val handler = inv.getArgument<Client.ResultHandler>(1)
            when (req) {
                is TdApi.GetMessage -> {
                    val btn =
                        TdApi.InlineKeyboardButton().apply {
                            text = "Share result"
                            type = TdApi.InlineKeyboardButtonTypeSwitchInline("cats", TdApi.TargetChatCurrent())
                        }
                    val msg =
                        TdApi.Message().apply {
                            id = 20L
                            chatId = 10L
                            senderId = TdApi.MessageSenderUser(88L)
                            replyMarkup = TdApi.ReplyMarkupInlineKeyboard().apply { rows = arrayOf(arrayOf(btn)) }
                        }
                    handler.onResult(msg)
                }
                is TdApi.GetUser ->
                    handler.onResult(
                        TdApi.User().apply {
                            id = 88L
                            usernames = TdApi.Usernames().apply { activeUsernames = arrayOf("vid") }
                            type = TdApi.UserTypeBot().apply { isInline = true }
                        },
                    )
            }
            null
        }.`when`(client).send(any(), any())

        var switchInlineCall: Pair<ChatModel?, String>? = null
        val menus =
            TelegramFeatureMenus(
                activity = activity,
                manager = manager,
                notify = { _, _ -> },
                openChat = {},
                openMessage = { _, _ -> },
                shareLocation = {},
                openBrowserUrl = {},
            ).apply {
                onSwitchInline = { chat, prefill -> switchInlineCall = chat to prefill }
            }

        val message = MessageModel(id = 20L, chatId = 10L, senderName = "VidBot", text = "Pick", time = "12:00", isOutbound = false)
        menus.buttons(message)
        ShadowLooper.idleMainLooper()

        val dialog = ShadowDialog.getLatestDialog()
        assertNotNull(dialog)
        val rvOptions = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)
        assertNotNull(rvOptions)
        rvOptions.measure(View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY))
        rvOptions.layout(0, 0, 300, 200)
        val optionVh = rvOptions.findViewHolderForAdapterPosition(0)
        assertNotNull(optionVh)
        val label = optionVh!!.itemView.findViewById<TextView>(R.id.tv_option_label).text.toString()
        assertEquals("🔎 Share result", label)
        optionVh.itemView.performClick()
        ShadowLooper.idleMainLooper()

        assertEquals(null to "@vid cats", switchInlineCall)
        controller.pause().stop().destroy()
    }

    @Test
    fun searchInlineGifsRoutesThroughGeneralizedEngine() {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume()
        val activity = controller.get()
        val manager = TelegramManager(activity)
        val client = mock(Client::class.java)
        manager.setTdClientForTesting(client)

        doAnswer { inv ->
            val req = inv.getArgument<TdApi.Function<*>>(0)
            val handler = inv.getArgument<Client.ResultHandler>(1)
            when (req) {
                is TdApi.SearchPublicChat -> handler.onResult(TdApi.Chat().apply { type = TdApi.ChatTypePrivate(99L) })
                is TdApi.GetInlineQueryResults -> {
                    val anim =
                        TdApi.Animation().apply {
                            duration = 3
                            fileName = "funny.mp4"
                            animation =
                                TdApi.File().apply {
                                    id = 501
                                    local =
                                        TdApi.LocalFile().apply {
                                            isDownloadingCompleted = true
                                            path = "/tmp/funny.mp4"
                                        }
                                }
                        }
                    handler.onResult(
                        TdApi.InlineQueryResults(
                            777L,
                            null,
                            arrayOf(TdApi.InlineQueryResultAnimation("gif_1", anim, "Funny Cat")),
                            "",
                        ),
                    )
                }
            }
            null
        }.`when`(client).send(any(), any())

        var gifResults: List<SavedGifItem>? = null
        manager.searchInlineGifs("cat", chatId = 10L) { gifResults = it }
        ShadowLooper.idleMainLooper()
        shadowOf(activity.mainLooper).idle()
        assertNotNull(gifResults)
        assertEquals(1, gifResults!!.size)
        assertEquals("Funny Cat", gifResults!![0].caption)
        assertEquals(777L, gifResults!![0].queryId)
        assertEquals("gif_1", gifResults!![0].resultId)

        controller.pause().stop().destroy()
    }
}
