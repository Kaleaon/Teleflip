package com.teleflip.app.ui

import android.content.Intent
import android.os.Looper
import android.view.KeyEvent
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageReactionSummary
import com.teleflip.app.model.MessageSecondaryMetadata
import com.teleflip.app.model.PaidReactorSummary
import com.teleflip.app.telegram.ReactionMapper
import com.teleflip.app.telegram.TelegramManager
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
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.shadows.ShadowDialog
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(RobolectricTestRunner::class)
class PaidReactionMenusTest {
    private lateinit var controller: ActivityController<AppCompatActivity>
    private lateinit var activity: AppCompatActivity
    private lateinit var telegramManager: TelegramManager
    private lateinit var menus: ConversationMenus
    private lateinit var recovery: StarsTopUpRecoveryCoordinator
    private val notifications = mutableListOf<String>()
    private var activeChat: ChatModel? = null
    private val openedChats = mutableListOf<Pair<ChatModel, Long?>>()

    private val channelChat =
        ChatModel(
            id = -100100L,
            title = "Creator Channel",
            lastMessage = "New post",
            time = "12:00",
            unreadCount = 0,
            chatType = ChatType.CHANNEL,
            avatarLetters = "CC",
        )

    private val botChatId = 5314653481L

    @Before
    fun setUp() {
        controller = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume()
        activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)
        telegramManager = TelegramManager(activity)
        telegramManager.setConnectionStateForTesting("Ready")
        notifications.clear()
        openedChats.clear()
        activeChat = channelChat

        recovery =
            StarsTopUpRecoveryCoordinator(
                activity = activity,
                telegramManager = telegramManager,
                notify = { msg, _ -> notifications.add(msg) },
                activeChat = { activeChat },
                openConversation = { chat, targetMsgId ->
                    activeChat = chat
                    openedChats.add(chat to targetMsgId)
                    recovery.maybePromptRetry(chat)
                },
                showChatList = { activeChat = null },
            )

        val host =
            object : ConversationMenusHost {
                override fun refreshAfterTimerChange(updated: ChatModel) = Unit

                override fun pickerIntent(type: String): Intent = Intent(type)

                override fun launchStickerPicker(intent: Intent) = Unit

                override fun launchPhotoPicker(intent: Intent) = Unit

                override fun launchDocumentPicker(intent: Intent) = Unit

                override fun showBotCommands(chat: ChatModel) = Unit

                override fun initiateAudioCall(
                    userId: Long,
                    onResult: (Boolean, String?) -> Unit,
                ) = Unit
            }
        menus =
            ConversationMenus(
                activity = activity,
                telegramManager = telegramManager,
                notify = { msg, _ -> notifications.add(msg) },
                commitInputEngines = {},
                views = ConversationMenusViews(etComposeInput = { null }),
                host = host,
                starsTopUpRecovery = { recovery },
            )
    }

    @After
    fun tearDown() {
        telegramManager.setTdClientForTesting(null)
        ShadowDialog.reset()
        controller.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun <T> anyKotlin(): T {
        Mockito.any<T>()
        @Suppress("UNCHECKED_CAST")
        return null as T
    }

    private fun waitForDialog(predicate: (android.app.Dialog?) -> Boolean = { it != null }) {
        repeat(50) {
            shadowOf(Looper.getMainLooper()).idle()
            if (predicate(ShadowDialog.getLatestDialog())) return
            Thread.sleep(20)
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun waitForCondition(predicate: () -> Boolean) {
        repeat(50) {
            shadowOf(Looper.getMainLooper()).idle()
            if (predicate()) return
            Thread.sleep(20)
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun optionLabels(dialog: OptionsMenuDialog): List<String> {
        val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)
        rv.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(320, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(640, android.view.View.MeasureSpec.AT_MOST),
        )
        rv.layout(0, 0, 320, 640)
        return (0 until (rv.adapter?.itemCount ?: 0)).map { idx ->
            val holder = rv.findViewHolderForAdapterPosition(idx)
            holder?.itemView?.findViewById<TextView>(R.id.tv_option_label)?.text?.toString().orEmpty()
        }
    }

    private fun clickOption(
        dialog: OptionsMenuDialog,
        index: Int,
    ) {
        val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)
        rv.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(320, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(640, android.view.View.MeasureSpec.AT_MOST),
        )
        rv.layout(0, 0, 320, 640)
        rv.findViewHolderForAdapterPosition(index)?.itemView?.performClick()
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun starReactionHiddenWhenUnavailableAndShownWhenAvailable() {
        val mockClient = Mockito.mock(Client::class.java)
        var paidAvailable = false
        Mockito.doAnswer { invocation ->
            val fn = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler>(1)
            when (fn) {
                is TdApi.GetMessageAvailableReactions -> {
                    val top =
                        if (paidAvailable) {
                            arrayOf(
                                TdApi.AvailableReaction(TdApi.ReactionTypePaid(), false),
                                TdApi.AvailableReaction(TdApi.ReactionTypeEmoji("👍"), false),
                            )
                        } else {
                            arrayOf(TdApi.AvailableReaction(TdApi.ReactionTypeEmoji("👍"), false))
                        }
                    handler.onResult(TdApi.AvailableReactions(top, emptyArray(), emptyArray(), false, false, null))
                }
                else -> handler.onResult(TdApi.Ok())
            }
            null
        }.`when`(mockClient).send(anyKotlin<TdApi.Function<*>>(), anyKotlin<Client.ResultHandler>())

        telegramManager.setTdClientForTesting(mockClient)
        val msg =
            MessageModel(
                id = 100L,
                chatId = channelChat.id,
                senderName = "Creator Channel",
                text = "Channel post",
                time = "12:00",
                isOutbound = false,
            )

        menus.showReactionPickerDialog(msg)
        waitForDialog()
        val dialogWithoutPaid = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val labelsWithoutPaid = optionLabels(dialogWithoutPaid)
        assertFalse(labelsWithoutPaid.any { it.contains("Send Star reaction") })
        dialogWithoutPaid.dismiss()
        ShadowDialog.reset()

        paidAvailable = true
        menus.showReactionPickerDialog(msg)
        waitForDialog()
        val dialogWithPaid = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val labelsWithPaid = optionLabels(dialogWithPaid)
        assertTrue(labelsWithPaid.any { it.contains("Send Star reaction") })
    }

    @Test
    fun dpadFlowSendsPaidReactionWithOwnedChannelAfterConfirmation() {
        val mockClient = Mockito.mock(Client::class.java)
        val requests = CopyOnWriteArrayList<TdApi.Function<*>>()
        Mockito.doAnswer { invocation ->
            val fn = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler>(1)
            requests.add(fn)
            when (fn) {
                is TdApi.GetMessageAvailableReactions ->
                    handler.onResult(
                        TdApi.AvailableReactions(
                            arrayOf(TdApi.AvailableReaction(TdApi.ReactionTypePaid(), false)),
                            emptyArray(),
                            emptyArray(),
                            false,
                            false,
                            null,
                        ),
                    )
                is TdApi.GetChatAvailablePaidMessageReactionSenders ->
                    handler.onResult(
                        TdApi.MessageSenders(
                            2,
                            arrayOf(
                                TdApi.MessageSenderUser(1L),
                                TdApi.MessageSenderChat(-100777L),
                            ),
                        ),
                    )
                is TdApi.GetChat -> {
                    val chat =
                        TdApi.Chat().apply {
                            id = fn.chatId
                            title = "My Owned Channel"
                        }
                    handler.onResult(chat)
                }
                else -> handler.onResult(TdApi.Ok())
            }
            null
        }.`when`(mockClient).send(anyKotlin<TdApi.Function<*>>(), anyKotlin<Client.ResultHandler>())

        telegramManager.setTdClientForTesting(mockClient)
        val msg =
            MessageModel(
                id = 101L,
                chatId = channelChat.id,
                senderName = "Creator Channel",
                text = "Channel post",
                time = "12:00",
                isOutbound = false,
            )
        telegramManager.setMessagesForTesting(mapOf(channelChat.id to listOf(msg)))

        // 1. Reaction picker -> "⭐ Send Star reaction..."
        menus.showReactionPickerDialog(msg)
        waitForDialog()
        val picker = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        clickOption(picker, 0)

        // 2. Amount picker -> select index 2 (10 Stars)
        waitForDialog { it !== picker && it is OptionsMenuDialog }
        val amountDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertTrue(optionLabels(amountDialog)[2].contains("10 Stars"))
        clickOption(amountDialog, 2)

        // 3. Identity picker -> Public, Anonymous, My Owned Channel
        waitForDialog { it !== amountDialog && it is OptionsMenuDialog }
        val identityDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val identityLabels = optionLabels(identityDialog)
        assertEquals(3, identityLabels.size)
        assertTrue(identityLabels[2].contains("My Owned Channel"))
        clickOption(identityDialog, 2)

        // 4. Explicit confirmation dialog with exact amount and identity
        waitForDialog { it is PromptDialog }
        val confirmDialog = ShadowDialog.getLatestDialog() as PromptDialog
        val confirmMessage = confirmDialog.findViewById<TextView>(R.id.tv_prompt_message).text.toString()
        assertTrue(confirmMessage.contains("10 Telegram Stars"))
        assertTrue(confirmMessage.contains("My Owned Channel"))
        assertFalse(
            "Must not call AddPendingPaidMessageReaction before confirmation",
            requests.any { it is TdApi.AddPendingPaidMessageReaction },
        )

        // Confirm spend
        confirmDialog.findViewById<Button>(R.id.btn_prompt_positive).performClick()
        waitForCondition { requests.any { it is TdApi.CommitPendingPaidMessageReactions } }

        val addReq = requests.filterIsInstance<TdApi.AddPendingPaidMessageReaction>().first()
        assertEquals(10L, addReq.starCount)
        assertEquals(-100777L, (addReq.type as TdApi.PaidReactionTypeChat).chatId)
    }

    @Test
    fun customAmountKeypadInputProceedsToIdentityAndConfirm() {
        val mockClient = Mockito.mock(Client::class.java)
        Mockito.doAnswer { invocation ->
            val fn = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler>(1)
            when (fn) {
                is TdApi.GetChatAvailablePaidMessageReactionSenders ->
                    handler.onResult(TdApi.MessageSenders(0, emptyArray()))
                else -> handler.onResult(TdApi.Ok())
            }
            null
        }.`when`(mockClient).send(anyKotlin<TdApi.Function<*>>(), anyKotlin<Client.ResultHandler>())

        telegramManager.setTdClientForTesting(mockClient)
        val msg =
            MessageModel(
                id = 102L,
                chatId = channelChat.id,
                senderName = "Creator Channel",
                text = "Channel post",
                time = "12:00",
                isOutbound = false,
            )

        val paidMenus = PaidReactionMenus(activity, telegramManager, { m, _ -> notifications.add(m) }, { recovery })
        paidMenus.showAmountPicker(msg)
        waitForDialog()
        val amountDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val customIdx = optionLabels(amountDialog).indexOfFirst { it.contains("Custom amount") }
        assertTrue(customIdx >= 0)
        clickOption(amountDialog, customIdx)

        waitForDialog { it is KeypadTextDialog }
        val keypadDialog = ShadowDialog.getLatestDialog() as KeypadTextDialog
        val input = keypadDialog.findViewById<LabeledInputView>(R.id.liv_keypad_text_input).editText
        input.setText("42")
        keypadDialog.findViewById<Button>(R.id.btn_keypad_text_submit).performClick()

        waitForDialog { it is OptionsMenuDialog && it !== amountDialog }
        val identityDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        clickOption(identityDialog, 1) // Anonymous

        waitForDialog { it is PromptDialog }
        val confirmDialog = ShadowDialog.getLatestDialog() as PromptDialog
        val body = confirmDialog.findViewById<TextView>(R.id.tv_prompt_message).text.toString()
        assertTrue(body.contains("42 Telegram Stars"))
        assertTrue(body.contains("Anonymous"))
    }

    @Test
    fun leaderboardShowsSupportersAnonymousAndYouMarkerAndAllowsPrivacyUpdate() {
        val mockClient = Mockito.mock(Client::class.java)
        val requests = CopyOnWriteArrayList<TdApi.Function<*>>()
        Mockito.doAnswer { invocation ->
            val fn = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler>(1)
            requests.add(fn)
            when (fn) {
                is TdApi.GetUser -> {
                    val u =
                        TdApi.User().apply {
                            id = fn.userId
                            firstName = "Alice"
                            lastName = ""
                        }
                    handler.onResult(u)
                }
                is TdApi.GetChatAvailablePaidMessageReactionSenders ->
                    handler.onResult(TdApi.MessageSenders(0, emptyArray()))
                else -> handler.onResult(TdApi.Ok())
            }
            null
        }.`when`(mockClient).send(anyKotlin<TdApi.Function<*>>(), anyKotlin<Client.ResultHandler>())

        telegramManager.setTdClientForTesting(mockClient)
        val msg =
            MessageModel(
                id = 103L,
                chatId = channelChat.id,
                senderName = "Creator Channel",
                text = "Channel post",
                time = "12:00",
                isOutbound = false,
                reactions = listOf(MessageReactionSummary(ReactionMapper.PAID_KEY, totalCount = 75, isChosen = true)),
                secondaryMetadata =
                    MessageSecondaryMetadata(
                        paidReactors =
                            listOf(
                                PaidReactorSummary(senderId = 501L, senderName = "", starCount = 50L, isTop = true, isMe = true),
                                PaidReactorSummary(senderId = 0L, senderName = "Anonymous", starCount = 25L, isTop = true, isAnonymous = true),
                            ),
                    ),
            )
        telegramManager.setMessagesForTesting(mapOf(channelChat.id to listOf(msg)))

        val paidMenus = PaidReactionMenus(activity, telegramManager, { m, _ -> notifications.add(m) }, { recovery })
        paidMenus.showLeaderboardDialog(msg)
        waitForDialog()

        val leaderboardDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val labels = optionLabels(leaderboardDialog)
        assertEquals(3, labels.size)
        assertTrue(labels[0].contains("#1 Alice (You)"))
        assertTrue(labels[0].contains("⭐ 50"))
        assertTrue(labels[1].contains("#2 Anonymous"))
        assertTrue(labels[1].contains("⭐ 25"))
        assertTrue(labels[2].contains("Change my Star privacy"))

        // Open privacy picker from leaderboard and switch to Anonymous
        clickOption(leaderboardDialog, 2)
        waitForDialog { it !== leaderboardDialog && it is OptionsMenuDialog }
        val privacyDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val privacyLabels = optionLabels(privacyDialog)
        assertTrue(privacyLabels[0].startsWith("✓ ")) // Public is currently selected
        clickOption(privacyDialog, 1) // Anonymous

        waitForCondition { requests.any { it is TdApi.SetPaidMessageReactionType } }
        val setReq = requests.filterIsInstance<TdApi.SetPaidMessageReactionType>().first()
        assertEquals(channelChat.id, setReq.chatId)
        assertEquals(103L, setReq.messageId)
        assertTrue(setReq.type is TdApi.PaidReactionTypeAnonymous)
    }

    @Test
    fun lowBalanceRoutesToPremiumBotAndPromptsRetryOnReturn() {
        val mockClient = Mockito.mock(Client::class.java)
        var failLowBalance = true
        val requests = CopyOnWriteArrayList<TdApi.Function<*>>()
        Mockito.doAnswer { invocation ->
            val fn = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler>(1)
            requests.add(fn)
            when (fn) {
                is TdApi.CommitPendingPaidMessageReactions -> {
                    if (failLowBalance) {
                        handler.onResult(TdApi.Error(400, "BALANCE_TOO_LOW"))
                    } else {
                        handler.onResult(TdApi.Ok())
                    }
                }
                is TdApi.SearchPublicChat -> {
                    val botChat =
                        TdApi.Chat().apply {
                            id = botChatId
                            title = "PremiumBot"
                            type = TdApi.ChatTypePrivate(botChatId)
                        }
                    handler.onResult(botChat)
                }
                else -> handler.onResult(TdApi.Ok())
            }
            null
        }.`when`(mockClient).send(anyKotlin<TdApi.Function<*>>(), anyKotlin<Client.ResultHandler>())

        telegramManager.setTdClientForTesting(mockClient)
        val msg =
            MessageModel(
                id = 104L,
                chatId = channelChat.id,
                senderName = "Creator Channel",
                text = "Channel post",
                time = "12:00",
                isOutbound = false,
            )

        val paidMenus = PaidReactionMenus(activity, telegramManager, { m, _ -> notifications.add(m) }, { recovery })
        paidMenus.showSpendConfirmDialog(msg, 25L, com.teleflip.app.telegram.PaidReactionSenderChoice.Regular)
        waitForDialog()
        val confirmDialog = ShadowDialog.getLatestDialog() as PromptDialog
        confirmDialog.findViewById<Button>(R.id.btn_prompt_positive).performClick()

        // Low-balance error should open Insufficient Stars dialog
        waitForDialog { it !== confirmDialog && it is PromptDialog }
        val insufficientDialog = ShadowDialog.getLatestDialog() as PromptDialog
        val insufficientTitle = insufficientDialog.findViewById<TextView>(R.id.tv_prompt_title).text.toString()
        assertEquals("Insufficient Stars Balance", insufficientTitle)

        // Click "Top Up Stars" -> opens @PremiumBot
        insufficientDialog.findViewById<Button>(R.id.btn_prompt_positive).performClick()
        waitForCondition { activeChat?.id == botChatId }
        assertEquals(botChatId, activeChat?.id)

        // User tops up and presses Back from @PremiumBot
        failLowBalance = false
        val handled = recovery.returnFromTopUpIfActive(activeChat)
        assertTrue(handled)
        assertEquals(channelChat.id, activeChat?.id)
        assertEquals(104L, openedChats.last().second)

        // Retry confirmation dialog appears with the exact same Star count and identity
        waitForDialog { it !== insufficientDialog && it is PromptDialog }
        val retryDialog = ShadowDialog.getLatestDialog() as PromptDialog
        assertEquals("Retry Star Reaction", retryDialog.findViewById<TextView>(R.id.tv_prompt_title).text.toString())
        val retryBody = retryDialog.findViewById<TextView>(R.id.tv_prompt_message).text.toString()
        assertTrue(retryBody.contains("25 Telegram Stars"))
        assertTrue(retryBody.contains("yourself (Public)"))

        // Confirm retry -> succeeds
        val commitCountBefore = requests.count { it is TdApi.CommitPendingPaidMessageReactions }
        retryDialog.findViewById<Button>(R.id.btn_prompt_positive).performClick()
        waitForCondition { requests.count { it is TdApi.CommitPendingPaidMessageReactions } > commitCountBefore }
        waitForCondition { notifications.any { it.contains("Sent 25 Stars reaction") } }
        assertNotNull(notifications.find { it.contains("Sent 25 Stars reaction") })
    }

    @Test
    fun backAndRightSoftkeyStepBackThroughCustomAmountIdentityConfirmAndAmountPicker() {
        val mockClient = Mockito.mock(Client::class.java)
        Mockito.doAnswer { invocation ->
            val fn = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler>(1)
            when (fn) {
                is TdApi.GetChatAvailablePaidMessageReactionSenders ->
                    handler.onResult(TdApi.MessageSenders(0, emptyArray()))
                else -> handler.onResult(TdApi.Ok())
            }
            null
        }.`when`(mockClient).send(anyKotlin<TdApi.Function<*>>(), anyKotlin<Client.ResultHandler>())

        telegramManager.setTdClientForTesting(mockClient)
        val msg =
            MessageModel(
                id = 105L,
                chatId = channelChat.id,
                senderName = "Creator Channel",
                text = "Channel post",
                time = "12:00",
                isOutbound = false,
            )

        val paidMenus = PaidReactionMenus(activity, telegramManager, { m, _ -> notifications.add(m) }, { recovery })
        paidMenus.showAmountPicker(msg)
        waitForDialog()
        val amountDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val customIdx = optionLabels(amountDialog).indexOfFirst { it.contains("Custom amount") }
        clickOption(amountDialog, customIdx)

        waitForDialog { it is KeypadTextDialog }
        val customDialog = ShadowDialog.getLatestDialog() as KeypadTextDialog
        customDialog.findViewById<LabeledInputView>(R.id.liv_keypad_text_input).editText.setText("33")
        customDialog.findViewById<Button>(R.id.btn_keypad_text_submit).performClick()

        waitForDialog { it is OptionsMenuDialog && it !== amountDialog }
        val identityDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        clickOption(identityDialog, 0) // Public

        waitForDialog { it is PromptDialog }
        val confirmDialog = ShadowDialog.getLatestDialog() as PromptDialog

        // 1. Back from Confirm -> returns to Identity Picker
        confirmDialog.onBackPressed()
        waitForDialog { it !== confirmDialog && it is OptionsMenuDialog }
        val returnedIdentity = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals("Choose Sender Identity", returnedIdentity.findViewById<TextView>(R.id.tv_menu_title).text.toString())

        // 2. Right softkey from Identity Picker -> returns to Custom Amount with "33" preserved
        returnedIdentity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT))
        waitForDialog { it is KeypadTextDialog && it !== customDialog }
        val returnedCustom = ShadowDialog.getLatestDialog() as KeypadTextDialog
        assertEquals(
            "33",
            returnedCustom.findViewById<LabeledInputView>(R.id.liv_keypad_text_input).editText.text.toString(),
        )

        // 3. Back from Custom Amount -> returns to Amount Picker
        returnedCustom.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK))
        waitForDialog { it is OptionsMenuDialog && it !== returnedIdentity }
        val returnedAmount = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals("Send Star Reaction", returnedAmount.findViewById<TextView>(R.id.tv_menu_title).text.toString())

        // 4. Preset path: Amount -> Identity -> Confirm -> Right softkey -> Identity -> Back -> Amount
        clickOption(returnedAmount, 0) // 1 Star
        waitForDialog { it is OptionsMenuDialog && it !== returnedAmount }
        val presetIdentity = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        clickOption(presetIdentity, 1) // Anonymous
        waitForDialog { it is PromptDialog && it !== confirmDialog }
        val presetConfirm = ShadowDialog.getLatestDialog() as PromptDialog

        presetConfirm.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT))
        waitForDialog { it is OptionsMenuDialog && it !== presetIdentity }
        val presetIdentityBack = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals("Choose Sender Identity", presetIdentityBack.findViewById<TextView>(R.id.tv_menu_title).text.toString())

        presetIdentityBack.onBackPressed()
        waitForDialog { it is OptionsMenuDialog && it !== presetIdentityBack }
        val presetAmountBack = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals("Send Star Reaction", presetAmountBack.findViewById<TextView>(R.id.tv_menu_title).text.toString())
    }

    @Test
    fun privacyPickerBackReturnsToLeaderboardWhenOpenedFromLeaderboardAndClosesWhenDirect() {
        val mockClient = Mockito.mock(Client::class.java)
        Mockito.doAnswer { invocation ->
            val fn = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler>(1)
            when (fn) {
                is TdApi.GetUser -> {
                    val u =
                        TdApi.User().apply {
                            id = fn.userId
                            firstName = "Alice"
                            lastName = ""
                        }
                    handler.onResult(u)
                }
                is TdApi.GetChatAvailablePaidMessageReactionSenders ->
                    handler.onResult(TdApi.MessageSenders(0, emptyArray()))
                else -> handler.onResult(TdApi.Ok())
            }
            null
        }.`when`(mockClient).send(anyKotlin<TdApi.Function<*>>(), anyKotlin<Client.ResultHandler>())

        telegramManager.setTdClientForTesting(mockClient)
        val msg =
            MessageModel(
                id = 106L,
                chatId = channelChat.id,
                senderName = "Creator Channel",
                text = "Channel post",
                time = "12:00",
                isOutbound = false,
                secondaryMetadata =
                    MessageSecondaryMetadata(
                        paidReactors =
                            listOf(
                                PaidReactorSummary(senderId = 501L, senderName = "", starCount = 50L, isTop = true, isMe = true),
                            ),
                    ),
            )

        val paidMenus = PaidReactionMenus(activity, telegramManager, { m, _ -> notifications.add(m) }, { recovery })
        paidMenus.showLeaderboardDialog(msg)
        waitForDialog()
        val leaderboard = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        clickOption(leaderboard, 1) // "Change my Star privacy..."

        waitForDialog { it !== leaderboard && it is OptionsMenuDialog }
        val privacyDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals("Star Reaction Privacy", privacyDialog.findViewById<TextView>(R.id.tv_menu_title).text.toString())

        // Right softkey returns to Leaderboard
        privacyDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT))
        waitForDialog { it !== privacyDialog && it is OptionsMenuDialog }
        val returnedLeaderboard = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertTrue(returnedLeaderboard.isShowing)
        assertEquals("Top Star Supporters", returnedLeaderboard.findViewById<TextView>(R.id.tv_menu_title).text.toString())
        returnedLeaderboard.dismiss()

        // Direct showPrivacyPicker closes cleanly on Back
        paidMenus.showPrivacyPicker(msg)
        waitForDialog { it !== returnedLeaderboard && it is OptionsMenuDialog }
        val directPrivacy = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        directPrivacy.onBackPressed()
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(directPrivacy.isShowing)
    }
}
