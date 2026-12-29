package com.teleflip.app.ui

import android.app.Application
import android.text.TextUtils
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.R
import com.teleflip.app.Screen
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.InlineBotPolicy
import com.teleflip.app.model.InlineBotResult
import com.teleflip.app.model.InlineBotResultType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MiniAppPolicy
import com.teleflip.app.model.SavedGifItem
import com.teleflip.app.model.UiText
import com.teleflip.app.telegram.TelegramManager
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
        val tvLeft = softkeyBar.findViewById<TextView>(R.id.tv_softkey_left)
        val tvCenter = softkeyBar.findViewById<TextView>(R.id.tv_softkey_center)
        val tvRight = softkeyBar.findViewById<TextView>(R.id.tv_softkey_right)
        val softkeyManager = SoftkeyManager(softkeyBar, tvLeft, tvCenter, tvRight)
        var activeReply = replyMsg
        var openedChat: ChatModel? = null
        var composeOutboundCount = 0
        var controllerRef: InlineBotDrawerController? = null
        var drawerBinding: InlineBotDrawerBinding? = null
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

                        override fun updateComposeSoftkeys(chat: ChatModel) {
                            softkeyManager.update(
                                left = "Attach",
                                center = "Send",
                                right = if (controllerRef?.isVisible() == true) "Close" else "Back",
                                onCenter = { composeOutboundCount++ },
                            )
                        }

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
                getBinding = { drawerBinding },
                setBinding = { drawerBinding = it },
            )
        controllerRef = controller
        val etCompose = root.findViewById<EditText>(R.id.et_message_input)
        controller.bind(root, etCompose)
        return TestDrawerFixture(
            root = root,
            etCompose = etCompose,
            controller = controller,
            softkeyManager = softkeyManager,
            tvSoftkeyLeft = tvLeft,
            tvSoftkeyCenter = tvCenter,
            tvSoftkeyRight = tvRight,
            getComposeOutboundCount = { composeOutboundCount },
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
        val tvSoftkeyLeft: TextView,
        val tvSoftkeyCenter: TextView,
        val tvSoftkeyRight: TextView,
        val getComposeOutboundCount: () -> Int,
        val getActiveReply: () -> MessageModel?,
        val getOpenedChat: () -> ChatModel?,
        val toasts: MutableList<Pair<String, Boolean>>,
    )

    private fun layoutRecycler(rv: RecyclerView) {
        rv.measure(View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY))
        rv.layout(0, 0, 320, 200)
    }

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

    @Test
    fun paginationPreservesFocusSoftkeysAndHandlesEmptyPage() {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume().visible()
        val activity = controller.get()
        val manager = TelegramManager(activity)
        val client = mock(Client::class.java)
        manager.setTdClientForTesting(client)
        var pendingPage2Handler: Client.ResultHandler? = null

        doAnswer { inv ->
            val req = inv.getArgument<TdApi.Function<*>>(0)
            val handler = inv.getArgument<Client.ResultHandler>(1)
            when (req) {
                is TdApi.SearchPublicChat -> handler.onResult(TdApi.Chat().apply { type = TdApi.ChatTypePrivate(50L) })
                is TdApi.GetUser -> handler.onResult(inlineBotUser())
                is TdApi.GetInlineQueryResults ->
                    when (req.offset) {
                        "" ->
                            handler.onResult(
                                TdApi.InlineQueryResults(
                                    100L,
                                    null,
                                    arrayOf(
                                        TdApi.InlineQueryResultArticle("r1", "", "One", "", null),
                                        TdApi.InlineQueryResultArticle("r2", "", "Two", "", null),
                                    ),
                                    "p2",
                                ),
                            )
                        "p2" -> pendingPage2Handler = handler
                        "p3" -> handler.onResult(TdApi.InlineQueryResults(102L, null, emptyArray(), ""))
                    }
            }
            null
        }.`when`(client).send(any(), any())

        val fixture = setupHost(activity, manager, testGroupChat())
        fixture.etCompose.setText("@wiki test")
        fixture.controller.onComposeTextChanged("@wiki test")
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS)

        val rv = fixture.root.findViewById<RecyclerView>(R.id.rv_inline_results)
        layoutRecycler(rv)
        val loadMoreVh = rv.findViewHolderForAdapterPosition(2)
        assertNotNull(loadMoreVh)
        loadMoreVh!!.itemView.requestFocus()
        assertEquals("Load", fixture.tvSoftkeyCenter.text.toString())

        // Trigger page 2 while focused on Load More; loading state keeps focus and load-more softkeys
        loadMoreVh.itemView.performClick()
        layoutRecycler(rv)
        ShadowLooper.idleMainLooper()
        assertTrue(rv.findViewHolderForAdapterPosition(2)!!.itemView.hasFocus())
        assertEquals("Load", fixture.tvSoftkeyCenter.text.toString())

        // Deliver page 2: focus moves to first newly appended row (pos 2) with result softkeys
        pendingPage2Handler!!.onResult(
            TdApi.InlineQueryResults(
                101L,
                null,
                arrayOf(
                    TdApi.InlineQueryResultArticle("r3", "", "Three", "", null),
                    TdApi.InlineQueryResultArticle("r4", "", "Four", "", null),
                ),
                "p3",
            ),
        )
        layoutRecycler(rv)
        ShadowLooper.idleMainLooper()
        assertTrue(rv.findViewHolderForAdapterPosition(2)!!.itemView.hasFocus())
        assertEquals("Options", fixture.tvSoftkeyLeft.text.toString())
        assertEquals("Send", fixture.tvSoftkeyCenter.text.toString())
        assertEquals("Close", fixture.tvSoftkeyRight.text.toString())

        // Trigger empty page 3: focus moves to last existing row (pos 3) without OOB
        rv.scrollToPosition(4)
        layoutRecycler(rv)
        rv.findViewHolderForAdapterPosition(4)!!.itemView.apply {
            requestFocus()
            performClick()
        }
        layoutRecycler(rv)
        ShadowLooper.idleMainLooper()
        assertEquals(4, rv.adapter?.itemCount)
        assertTrue(rv.findViewHolderForAdapterPosition(3)!!.itemView.hasFocus())
        assertEquals("Options", fixture.tvSoftkeyLeft.text.toString())
        assertEquals(0, fixture.getComposeOutboundCount())

        controller.pause().stop().destroy()
    }

    @Test
    fun paginationErrorRestoresComposeFocusAndSoftkeys() {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume()
        val activity = controller.get()
        val manager = TelegramManager(activity)
        val client = mock(Client::class.java)
        manager.setTdClientForTesting(client)

        doAnswer { inv ->
            val req = inv.getArgument<TdApi.Function<*>>(0)
            val handler = inv.getArgument<Client.ResultHandler>(1)
            when (req) {
                is TdApi.SearchPublicChat -> handler.onResult(TdApi.Chat().apply { type = TdApi.ChatTypePrivate(50L) })
                is TdApi.GetUser -> handler.onResult(inlineBotUser())
                is TdApi.GetInlineQueryResults ->
                    if (req.offset.isEmpty()) {
                        handler.onResult(
                            TdApi.InlineQueryResults(
                                200L,
                                null,
                                arrayOf(TdApi.InlineQueryResultArticle("r1", "", "One", "", null)),
                                "p2",
                            ),
                        )
                    } else {
                        handler.onResult(TdApi.Error(500, "Timeout"))
                    }
            }
            null
        }.`when`(client).send(any(), any())

        val fixture = setupHost(activity, manager, testGroupChat())
        fixture.etCompose.setText("@wiki err")
        fixture.controller.onComposeTextChanged("@wiki err")
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS)

        val rv = fixture.root.findViewById<RecyclerView>(R.id.rv_inline_results)
        layoutRecycler(rv)
        rv.findViewHolderForAdapterPosition(1)!!.itemView.apply {
            requestFocus()
            performClick()
        }
        ShadowLooper.idleMainLooper()

        assertTrue(fixture.etCompose.hasFocus())
        assertEquals("Attach", fixture.tvSoftkeyLeft.text.toString())
        assertEquals("Send", fixture.tvSoftkeyCenter.text.toString())
        controller.pause().stop().destroy()
    }

    @Test
    fun centerKeyClicksDrawerRowAndDpadDownEntersDrawerFromJumpToBottom() {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume()
        val activity = controller.get()
        val manager = TelegramManager(activity)
        val client = mock(Client::class.java)
        manager.setTdClientForTesting(client)
        val sentInlineRequests = mutableListOf<TdApi.SendInlineQueryResultMessage>()
        stubSingleArticleBot(client, sentInlineRequests)

        val chat = testGroupChat()
        val fixture = setupHost(activity, manager, chat)
        fixture.etCompose.setText("@wiki go")
        fixture.controller.onComposeTextChanged("@wiki go")
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS)

        val rv = fixture.root.findViewById<RecyclerView>(R.id.rv_inline_results)
        val btnJump = fixture.root.findViewById<Button>(R.id.btn_jump_to_bottom)
        val replyBar = fixture.root.findViewById<View>(R.id.layout_reply_edit_bar)
        layoutRecycler(rv)

        // D-pad Down from btn_jump_to_bottom routes into the drawer when reply bar is hidden
        btnJump.visibility = View.VISIBLE
        btnJump.isFocusableInTouchMode = true
        replyBar.visibility = View.GONE
        val dpadFlow = buildTestDpadFlow(activity, fixture.controller, fixture.etCompose, replyBar)
        btnJump.requestFocus()
        assertTrue(dpadFlow.handleConversationDpadKey(KeyEvent.KEYCODE_DPAD_DOWN))
        val rowView = rv.findViewHolderForAdapterPosition(0)!!.itemView
        assertTrue(rowView.hasFocus())

        // Reply bar still takes precedence when visible
        replyBar.visibility = View.VISIBLE
        replyBar.isFocusableInTouchMode = true
        btnJump.requestFocus()
        assertTrue(dpadFlow.handleConversationDpadKey(KeyEvent.KEYCODE_DPAD_DOWN))
        assertTrue(replyBar.hasFocus())

        // Center key on focused drawer row dispatches inline result instead of compose outbound
        rowView.requestFocus()
        val focusFlow = buildTestFocusFlow(activity, fixture.controller, fixture.softkeyManager, btnJump, replyBar, fixture.etCompose)
        assertTrue(focusFlow.isCenterClickableView(rowView))
        val keyFlow = buildTestKeyFlow(activity, manager, chat, fixture.softkeyManager, dpadFlow, focusFlow)
        assertTrue(keyFlow.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)))
        ShadowLooper.idleMainLooper()
        assertEquals(1, sentInlineRequests.size)
        assertEquals("r1", sentInlineRequests[0].resultId)
        assertEquals(0, fixture.getComposeOutboundCount())

        controller.pause().stop().destroy()
    }

    @Test
    @Config(qualifiers = "w240dp-h320dp-mdpi")
    fun narrow240dpDrawerCapsSwitchPmButtonAndPreservesHeaderWidth() {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume().visible()
        val activity = controller.get()
        val manager = TelegramManager(activity)
        val client = mock(Client::class.java)
        manager.setTdClientForTesting(client)
        val longMiniAppLabel = "Open Interactive Bot Dashboard"
        stubNarrowDrawerPages(client, longMiniAppLabel)

        val fixture = setupHost(activity, manager, testGroupChat())
        fixture.etCompose.setText("@wiki open")
        fixture.controller.onComposeTextChanged("@wiki open")
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS)
        layoutRoot240x320(fixture.root)

        val tvHeader = fixture.root.findViewById<TextView>(R.id.tv_inline_drawer_header)
        val btnSwitchPm = fixture.root.findViewById<Button>(R.id.btn_inline_switch_pm)
        assertEquals(View.VISIBLE, btnSwitchPm.visibility)
        assertEquals(1, btnSwitchPm.maxLines)
        assertEquals(TextUtils.TruncateAt.END, btnSwitchPm.ellipsize)
        assertEquals(MiniAppPolicy.buttonLabel(longMiniAppLabel), btnSwitchPm.contentDescription)
        assertTrue("Expected button width <= 108px, was ${btnSwitchPm.width}", btnSwitchPm.width <= 108)
        assertTrue("Expected header width >= 110px, was ${tvHeader.width}", tvHeader.width >= 110)

        // When switch-PM button is GONE, header expands to full 224dp inner width
        fixture.etCompose.setText("@wiki plain")
        fixture.controller.onComposeTextChanged("@wiki plain")
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS)
        layoutRoot240x320(fixture.root)

        assertEquals(View.GONE, btnSwitchPm.visibility)
        assertNull(btnSwitchPm.contentDescription)
        assertEquals(224, tvHeader.width)

        controller.pause().stop().destroy()
    }

    @Test
    @Config(qualifiers = "w240dp-h320dp-mdpi")
    fun narrow240dpSubtitleExpandsOnFocusResetsOnRecycleAndKeepsComposeVisible() {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume().visible()
        val activity = controller.get()
        val manager = TelegramManager(activity)
        val client = mock(Client::class.java)
        manager.setTdClientForTesting(client)
        stubNarrowSubtitleBot(client)

        val fixture = setupHost(activity, manager, testGroupChat())
        fixture.etCompose.setText("@wiki docs")
        fixture.controller.onComposeTextChanged("@wiki docs")
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS)
        layoutRoot240x320(fixture.root)

        val rv = fixture.root.findViewById<RecyclerView>(R.id.rv_inline_results)
        val row0 = rv.findViewHolderForAdapterPosition(0)!!.itemView
        val sub0 = row0.findViewById<TextView>(R.id.tv_inline_subtitle)
        assertEquals(2, sub0.maxLines)

        row0.requestFocus()
        assertEquals(4, sub0.maxLines)

        // Blurring row 0 collapses subtitle back to 2 lines
        fixture.etCompose.requestFocus()
        assertEquals(2, sub0.maxLines)

        // Scrolling to row 1 and focusing it expands row 1 to 4 lines
        rv.scrollToPosition(1)
        layoutRoot240x320(fixture.root)
        val row1 = rv.findViewHolderForAdapterPosition(1)!!.itemView
        val sub1 = row1.findViewById<TextView>(R.id.tv_inline_subtitle)
        assertEquals(2, sub1.maxLines)
        row1.requestFocus()
        assertEquals(4, sub1.maxLines)

        layoutRoot240x320(fixture.root)
        val metrics = activity.resources.displayMetrics
        val expectedMaxHeight = InlineBotPolicy.drawerMaxHeightPx(metrics.heightPixels, metrics.density)
        assertEquals(expectedMaxHeight, rv.height)
        val compose = fixture.root.findViewById<View>(R.id.layout_compose)
        assertEquals(View.VISIBLE, compose.visibility)
        assertTrue("Expected compose bar visible within 320px viewport", compose.height > 0 && compose.bottom <= 320)

        // Recycled holders must reset expanded subtitle maxLines back to 2
        val recycledView = LayoutInflater.from(activity).inflate(R.layout.item_inline_bot_result, rv, false)
        val recycledHolder = InlineBotResultAdapter.RowHolder(recycledView)
        val recycledSubtitle = recycledView.findViewById<TextView>(R.id.tv_inline_subtitle)
        recycledSubtitle.maxLines = 4
        recycledHolder.bindResult(sampleInlineResult(), onFocused = {}, onSelected = {})
        assertEquals(2, recycledSubtitle.maxLines)

        recycledSubtitle.maxLines = 4
        recycledHolder.bindLoadMore(isLoading = false, onFocused = {}, onSelected = {})
        assertEquals(2, recycledSubtitle.maxLines)

        controller.pause().stop().destroy()
    }
}

private fun testGroupChat(): ChatModel {
    return ChatModel(
        id = 10L,
        title = "General",
        lastMessage = "",
        time = "",
        unreadCount = 0,
        avatarLetters = "G",
        chatType = ChatType.GROUP,
    )
}

private fun layoutRoot240x320(root: View) {
    root.measure(
        View.MeasureSpec.makeMeasureSpec(240, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
    )
    root.layout(0, 0, 240, 320)
}

private fun stubNarrowDrawerPages(
    client: Client,
    miniAppButtonText: String,
) {
    doAnswer { inv ->
        val req = inv.getArgument<TdApi.Function<*>>(0)
        val handler = inv.getArgument<Client.ResultHandler>(1)
        when (req) {
            is TdApi.SearchPublicChat -> handler.onResult(TdApi.Chat().apply { type = TdApi.ChatTypePrivate(50L) })
            is TdApi.GetUser -> handler.onResult(inlineBotUser())
            is TdApi.GetInlineQueryResults -> {
                val button =
                    if (req.query == "open") {
                        TdApi.InlineQueryResultsButton(
                            miniAppButtonText,
                            TdApi.InlineQueryResultsButtonTypeWebApp("https://example.com/app"),
                        )
                    } else {
                        null
                    }
                handler.onResult(
                    TdApi.InlineQueryResults(
                        400L,
                        button,
                        arrayOf(TdApi.InlineQueryResultArticle("r1", "", "Article", "Summary", null)),
                        "",
                    ),
                )
            }
        }
        null
    }.`when`(client).send(any(), any())
}

private fun stubNarrowSubtitleBot(client: Client) {
    val longDesc =
        "Detailed inline result description that wraps across multiple lines on narrow 240dp flip-phone screens when focused."
    doAnswer { inv ->
        val req = inv.getArgument<TdApi.Function<*>>(0)
        val handler = inv.getArgument<Client.ResultHandler>(1)
        when (req) {
            is TdApi.SearchPublicChat -> handler.onResult(TdApi.Chat().apply { type = TdApi.ChatTypePrivate(50L) })
            is TdApi.GetUser -> handler.onResult(inlineBotUser())
            is TdApi.GetInlineQueryResults ->
                handler.onResult(
                    TdApi.InlineQueryResults(
                        401L,
                        null,
                        arrayOf(
                            TdApi.InlineQueryResultArticle("r1", "", "First", longDesc, null),
                            TdApi.InlineQueryResultArticle("r2", "", "Second", longDesc, null),
                        ),
                        "p2",
                    ),
                )
        }
        null
    }.`when`(client).send(any(), any())
}

private fun sampleInlineResult(): InlineBotResult =
    InlineBotResult(
        queryId = 401L,
        id = "r_recycled",
        type = InlineBotResultType.ARTICLE,
        title = "Recycled",
        subtitle = UiText.Dynamic("Recycled subtitle text"),
    )

private fun inlineBotUser(): TdApi.User {
    return TdApi.User().apply {
        id = 50L
        type = TdApi.UserTypeBot().apply { isInline = true }
    }
}

private fun stubSingleArticleBot(
    client: Client,
    sentInlineRequests: MutableList<TdApi.SendInlineQueryResultMessage>,
) {
    doAnswer { inv ->
        val req = inv.getArgument<TdApi.Function<*>>(0)
        val handler = inv.getArgument<Client.ResultHandler>(1)
        when (req) {
            is TdApi.SearchPublicChat -> handler.onResult(TdApi.Chat().apply { type = TdApi.ChatTypePrivate(50L) })
            is TdApi.GetUser -> handler.onResult(inlineBotUser())
            is TdApi.GetInlineQueryResults ->
                handler.onResult(
                    TdApi.InlineQueryResults(300L, null, arrayOf(TdApi.InlineQueryResultArticle("r1", "", "Article", "", null)), ""),
                )
            is TdApi.SendInlineQueryResultMessage -> {
                sentInlineRequests.add(req)
                handler.onResult(TdApi.Message().apply { id = 1L })
            }
        }
        null
    }.`when`(client).send(any(), any())
}

private fun buildTestDpadFlow(
    activity: AppCompatActivity,
    drawerController: InlineBotDrawerController,
    etCompose: EditText,
    replyBar: View,
): ConversationDpadFlow =
    ConversationDpadFlow(
        activity = activity,
        inlineBotDrawerController = { drawerController },
        views = ConversationDpadViews({ null }, { etCompose }, { null }, { null }, { replyBar }, { null }),
        actions = ConversationDpadActions({ 0 }, { false }, { false }, { _, _ -> }, { false }, { _, _, _, _ -> false }, {}, {}),
    )

private fun buildTestFocusFlow(
    activity: AppCompatActivity,
    drawerController: InlineBotDrawerController,
    softkeyManager: SoftkeyManager,
    btnJump: Button,
    replyBar: View,
    etCompose: EditText,
): ConversationFocusFlow =
    ConversationFocusFlow(
        views = ConversationFocusViews({ null }, { btnJump }, { replyBar }, { null }, { null }, { etCompose }, { null }, { null }),
        state =
            ConversationFocusState(
                audioCaptureMode = { AudioCaptureMode.NONE },
                isTabView = { false },
                isViewInsideDrawer = { drawerController.isViewInsideDrawer(it) },
                drawerFocusFromAbove = { drawerController.focusFromAbove() },
                drawerFocusFromCompose = { drawerController.focusFromCompose() },
                currentFocus = { activity.currentFocus ?: activity.window?.decorView?.findFocus() },
                clearFocusedMessageId = {},
            ),
        actions = ConversationFocusActions({ softkeyManager }, { "Close" }, {}, {}, { _, _ -> }, { false }),
    )

private fun buildTestKeyFlow(
    activity: AppCompatActivity,
    manager: TelegramManager,
    chat: ChatModel,
    softkeyManager: SoftkeyManager,
    dpadFlow: ConversationDpadFlow,
    focusFlow: ConversationFocusFlow,
): KeyDispatchFlow =
    KeyDispatchFlow(
        views = KeyDispatchViews({ activity.currentFocus }, { activity.window?.decorView?.findFocus() }, { null }, { null }, { null }, { null }, { null }),
        state =
            KeyDispatchState(
                currentScreen = { Screen.CONVERSATION },
                activeChat = { chat },
                chatListAdapter = { null },
                settingsInputEngines = { emptyMap() },
                loginInputEngine = { null },
                registerFirstNameEngine = { null },
                registerLastNameEngine = { null },
                audioCaptureMode = { AudioCaptureMode.NONE },
                softkeyManager = { softkeyManager },
            ),
        flows =
            KeyDispatchFlows(
                telegramManager = { manager },
                inCallScreen = { mock(InCallScreen::class.java) },
                focusNavigationFlow = { mock(FocusNavigationFlow::class.java) },
                conversationDpadFlow = { dpadFlow },
                conversationKeypadSoftkeyFlow = { mock(ConversationKeypadSoftkeyFlow::class.java) },
                conversationFocusFlow = { focusFlow },
                overlaySoftkeySync = { mock(OverlaySoftkeySync::class.java) },
                chatListTabFilter = { mock(ChatListTabFilter::class.java) },
            ),
        actions = KeyDispatchActions({ _, _ -> false }, {}, {}, {}, {}, {}, {}, { false }),
        callsScreen = { mock(CallsScreen::class.java) },
        showCallsScreen = {},
    )
