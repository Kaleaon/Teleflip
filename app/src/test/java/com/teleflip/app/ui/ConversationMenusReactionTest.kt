package com.teleflip.app.ui

import android.content.Intent
import android.os.Looper
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageReactionSummary
import com.teleflip.app.telegram.TelegramManager
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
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

@RunWith(RobolectricTestRunner::class)
class ConversationMenusReactionTest {
    private lateinit var controller: ActivityController<AppCompatActivity>
    private lateinit var activity: AppCompatActivity
    private lateinit var telegramManager: TelegramManager
    private lateinit var menus: ConversationMenus
    private val notifications = mutableListOf<String>()

    @Before
    fun setUp() {
        controller = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume()
        activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)
        telegramManager = TelegramManager(activity)
        telegramManager.setConnectionStateForTesting("Ready")
        notifications.clear()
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

    private fun waitForDialogOrNotification() {
        repeat(40) {
            shadowOf(Looper.getMainLooper()).idle()
            if (ShadowDialog.getLatestDialog() != null || notifications.isNotEmpty()) return
            Thread.sleep(25)
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun showReactionPickerListsOnlyAllowedReactionsAndViewReactionsForGroupMessage() {
        val mockClient = Mockito.mock(Client::class.java)
        Mockito.doAnswer { invocation ->
            val fn = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler>(1)
            when (fn) {
                is TdApi.GetMessageAvailableReactions -> {
                    handler.onResult(
                        TdApi.AvailableReactions(
                            arrayOf(
                                TdApi.AvailableReaction(TdApi.ReactionTypeEmoji("👍"), false),
                                TdApi.AvailableReaction(TdApi.ReactionTypeEmoji("🔥"), false),
                            ),
                            emptyArray(),
                            emptyArray(),
                            false,
                            false,
                            null,
                        ),
                    )
                }
                else -> handler.onResult(TdApi.Ok())
            }
            null
        }.`when`(mockClient).send(anyKotlin<TdApi.Function<*>>(), anyKotlin<Client.ResultHandler>())

        telegramManager.setTdClientForTesting(mockClient)
        val msg =
            MessageModel(
                id = 10L,
                chatId = 1L,
                senderName = "Alice",
                text = "Hi group",
                time = "12:00",
                isOutbound = false,
                reactions = listOf(MessageReactionSummary("👍", totalCount = 3, isChosen = true, recentSenderIds = listOf(100L))),
                canGetAddedReactions = true,
            )
        telegramManager.setMessagesForTesting(mapOf(1L to listOf(msg)))

        menus.showReactionPickerDialog(msg)
        waitForDialogOrNotification()

        val dialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull("OptionsMenuDialog should be shown", dialog)
        val rv = dialog!!.findViewById<RecyclerView>(R.id.rv_menu_options)
        assertNotNull(rv)
        // Option 1: View reactions, Option 2: 👍 (chosen), Option 3: 🔥 (no Custom Emoji since allowCustomEmoji=false)
        assertEquals(3, rv.adapter?.itemCount)
    }

    @Test
    fun showReactionPickerNotifiesWhenReactionsDisabled() {
        val mockClient = Mockito.mock(Client::class.java)
        Mockito.doAnswer { invocation ->
            val handler = invocation.getArgument<Client.ResultHandler>(1)
            handler.onResult(
                TdApi.AvailableReactions(
                    emptyArray(),
                    emptyArray(),
                    emptyArray(),
                    false,
                    false,
                    TdApi.ReactionUnavailabilityReasonRestricted(),
                ),
            )
            null
        }.`when`(mockClient).send(anyKotlin<TdApi.Function<*>>(), anyKotlin<Client.ResultHandler>())

        telegramManager.setTdClientForTesting(mockClient)
        val msg =
            MessageModel(
                id = 11L,
                chatId = 2L,
                senderName = "Channel",
                text = "Announcement",
                time = "12:01",
                isOutbound = false,
            )

        menus.showReactionPickerDialog(msg)
        waitForDialogOrNotification()

        assertTrue(
            "Should notify user that reactions are disabled",
            notifications.any { it.contains("disabled", ignoreCase = true) },
        )
    }

    @Test
    fun showMessageReactorsDialogDisplaysSenders() {
        val mockClient = Mockito.mock(Client::class.java)
        Mockito.doAnswer { invocation ->
            val fn = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler>(1)
            when (fn) {
                is TdApi.GetMessageAddedReactions -> {
                    handler.onResult(
                        TdApi.AddedReactions(
                            2,
                            arrayOf(
                                TdApi.AddedReaction(TdApi.ReactionTypeEmoji("👍"), TdApi.MessageSenderUser(501L), false, 1000),
                                TdApi.AddedReaction(TdApi.ReactionTypeEmoji("❤️"), TdApi.MessageSenderUser(502L), true, 1001),
                            ),
                            "",
                        ),
                    )
                }
                is TdApi.GetUser -> {
                    val user =
                        TdApi.User().apply {
                            id = fn.userId
                            firstName = if (fn.userId == 501L) "Alice" else "Me"
                            lastName = ""
                        }
                    handler.onResult(user)
                }
                else -> handler.onResult(TdApi.Ok())
            }
            null
        }.`when`(mockClient).send(anyKotlin<TdApi.Function<*>>(), anyKotlin<Client.ResultHandler>())

        telegramManager.setTdClientForTesting(mockClient)
        val msg =
            MessageModel(
                id = 12L,
                chatId = 3L,
                senderName = "Group",
                text = "Reacted message",
                time = "12:02",
                isOutbound = false,
                reactions = listOf(MessageReactionSummary("👍", totalCount = 1), MessageReactionSummary("❤️", totalCount = 1, isChosen = true)),
                canGetAddedReactions = true,
            )

        menus.showMessageReactorsDialog(msg)
        waitForDialogOrNotification()

        val dialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull("Reactors OptionsMenuDialog should be shown", dialog)
        val title = dialog!!.findViewById<TextView>(R.id.tv_menu_title)?.text?.toString().orEmpty()
        assertTrue("Title should include total count", title.contains("2"))
        val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)
        assertEquals(2, rv.adapter?.itemCount)
    }
}
