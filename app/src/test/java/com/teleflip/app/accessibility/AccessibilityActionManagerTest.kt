package com.teleflip.app.accessibility

import android.content.Context
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.LinkPreviewSummary
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageSearchResult
import com.teleflip.app.ui.ChatListAdapter
import com.teleflip.app.ui.MessageAdapter
import com.teleflip.app.ui.MessageSearchResultAdapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
class AccessibilityActionManagerTest {
    private lateinit var context: Context

    private val sampleChat =
        ChatModel(
            id = 123L,
            title = "Test Chat",
            lastMessage = "Hello",
            time = "12:00 PM",
            unreadCount = 2,
            chatType = ChatType.DIRECT,
            avatarLetters = "TC",
            isPinned = false,
            isMuted = false,
            isArchived = false,
        )

    private val sampleMessage =
        MessageModel(
            id = 456L,
            chatId = 123L,
            senderName = "Alice",
            text = "Hello accessibility",
            time = "12:01 PM",
            isOutbound = false,
            mediaType = MediaType.NONE,
        )

    private val sampleVoiceMessage =
        MessageModel(
            id = 457L,
            chatId = 123L,
            senderName = "Bob",
            text = "",
            time = "12:02 PM",
            isOutbound = false,
            mediaType = MediaType.VOICE,
            durationSeconds = 10,
        )

    private val sampleSearchResult =
        MessageSearchResult(
            messageId = 456L,
            chatId = 123L,
            chatTitle = "Test Chat",
            senderName = "Alice",
            text = "Hello accessibility",
            time = "12:01 PM",
        )

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        // Adapters inflate item layouts (e.g. view_active_call_overlay)
        // against the context theme; the raw application context resolves
        // to Theme.DeviceDefault under Robolectric, which defines none of
        // the ?attr/tf* attrs. Inflate under the app theme, as the other
        // layout tests in this tree do.
        context.setTheme(R.style.Theme_TeleFlip)
        AccessibilityActionManager.resetProviders()
    }

    @Test
    fun testDefaultProvidersRegistered() {
        val chatProvider = AccessibilityActionManager.getProvider(ChatModel::class.java)
        val messageProvider = AccessibilityActionManager.getProvider(MessageModel::class.java)
        val searchProvider = AccessibilityActionManager.getProvider(MessageSearchResult::class.java)

        assertNotNull("ChatModel provider should be registered", chatProvider)
        assertNotNull("MessageModel provider should be registered", messageProvider)
        assertNotNull("MessageSearchResult provider should be registered", searchProvider)
    }

    @Test
    fun testCustomProviderRegistrationAndUnregistration() {
        class CustomEntity(val id: Int)

        val customProvider =
            object : AccessibilityActionProvider<CustomEntity> {
                override fun getActions(
                    item: CustomEntity,
                    listener: AccessibilityActionListener<CustomEntity>?,
                ): List<AccessibilityAction<CustomEntity>> {
                    return listOf(AccessibilityAction(1001, "Custom Action") { true })
                }
            }

        AccessibilityActionManager.registerProvider(CustomEntity::class.java, customProvider)
        assertNotNull(AccessibilityActionManager.getProvider(CustomEntity::class.java))

        AccessibilityActionManager.unregisterProvider(CustomEntity::class.java)
        assertNull(AccessibilityActionManager.getProvider(CustomEntity::class.java))
    }

    @Test
    fun testChatModelDynamicStateTransitions() {
        val provider = AccessibilityActionManager.getProvider(ChatModel::class.java)!!

        val unpinnedUnmutedActions = provider.getActions(sampleChat)
        val pinAction = unpinnedUnmutedActions.find { it.id == R.id.action_chat_pin }
        val muteAction = unpinnedUnmutedActions.find { it.id == R.id.action_chat_mute }
        val archiveAction = unpinnedUnmutedActions.find { it.id == R.id.action_chat_archive }

        assertNotNull("Unpinned chat should have Pin Chat action", pinAction)
        assertEquals("Pin Chat", pinAction?.label)
        assertNotNull("Unmuted chat should have Mute Notifications action", muteAction)
        assertEquals("Mute Notifications", muteAction?.label)
        assertNotNull("Unarchived chat should have Archive Chat action", archiveAction)
        assertEquals("Archive Chat", archiveAction?.label)

        val pinnedMutedArchivedChat = sampleChat.copy(isPinned = true, isMuted = true, isArchived = true)
        val stateActions = provider.getActions(pinnedMutedArchivedChat)

        val unpinAction = stateActions.find { it.id == R.id.action_chat_unpin }
        val unmuteAction = stateActions.find { it.id == R.id.action_chat_unmute }
        val unarchiveAction = stateActions.find { it.id == R.id.action_chat_unarchive }

        assertNotNull("Pinned chat should have Unpin Chat action", unpinAction)
        assertEquals("Unpin Chat", unpinAction?.label)
        assertNotNull("Muted chat should have Unmute Notifications action", unmuteAction)
        assertEquals("Unmute Notifications", unmuteAction?.label)
        assertNotNull("Archived chat should have Unarchive Chat action", unarchiveAction)
        assertEquals("Unarchive Chat", unarchiveAction?.label)
    }

    @Test
    fun testMessageModelDynamicActions() {
        val provider = AccessibilityActionManager.getProvider(MessageModel::class.java)!!

        val textActions = provider.getActions(sampleMessage)
        assertTrue("Text message should have Copy Text action", textActions.any { it.id == R.id.action_message_copy })
        assertFalse("Text message should not have Transcribe Voice action", textActions.any { it.id == R.id.action_message_transcribe })
        assertFalse("Non-reply message should not have Jump to Quoted Message action", textActions.any { it.id == R.id.action_message_jump_to_quoted })

        val replyMessage = sampleMessage.copy(id = 458L, replyToMessageId = 456L, replyToPreview = "Alice: Hello accessibility")
        val replyActions = provider.getActions(replyMessage)
        val jumpQuoted = replyActions.find { it.id == R.id.action_message_jump_to_quoted }
        assertNotNull("Reply message should have Jump to Quoted Message action", jumpQuoted)
        assertEquals("Jump to Quoted Message", jumpQuoted?.label)

        val voiceActions = provider.getActions(sampleVoiceMessage)
        assertFalse("Empty voice message should not have Copy Text action", voiceActions.any { it.id == R.id.action_message_copy })
        assertTrue("Voice message should have Transcribe Voice action", voiceActions.any { it.id == R.id.action_message_transcribe })
        assertTrue("Voice message should have Play Voice action", voiceActions.any { it.id == R.id.action_message_play_voice })

        val previewOnlyLinkMessage =
            sampleMessage.copy(
                id = 459L,
                linkPreview = LinkPreviewSummary(url = "https://teleflip.app/preview", title = "TeleFlip"),
            )
        val previewLinkActions = provider.getActions(previewOnlyLinkMessage)
        val openLinkAction = previewLinkActions.find { it.id == R.id.action_message_open_link }
        assertNotNull("Preview-only URL message should expose Open Link action", openLinkAction)
        assertEquals("Open Link", openLinkAction?.label)

        val blankPreviewMessage =
            sampleMessage.copy(
                id = 460L,
                linkPreview = LinkPreviewSummary(url = "   ", title = "Blank Preview"),
            )
        val blankPreviewActions = provider.getActions(blankPreviewMessage)
        assertFalse(
            "Blank link preview URL should not expose Open Link action",
            blankPreviewActions.any { it.id == R.id.action_message_open_link },
        )
    }

    @Test
    fun testMessageSearchResultActions() {
        val provider = AccessibilityActionManager.getProvider(MessageSearchResult::class.java)!!
        val actions = provider.getActions(sampleSearchResult)
        assertEquals(1, actions.size)
        assertEquals(R.id.action_search_jump, actions[0].id)
        assertEquals("Jump to Message", actions[0].label)
    }

    private fun inspectCustomActions(view: View): List<AccessibilityNodeInfoCompat.AccessibilityActionCompat> {
        val nodeInfo = AccessibilityNodeInfo.obtain()
        try {
            view.onInitializeAccessibilityNodeInfo(nodeInfo)
            val compat = AccessibilityNodeInfoCompat.wrap(nodeInfo)
            return compat.actionList.filter { it.label != null }
        } finally {
            @Suppress("DEPRECATION")
            nodeInfo.recycle()
        }
    }

    @Test
    fun testBindAndClearActionsOnView() {
        val view = View(context)
        var dispatchedChat: ChatModel? = null
        var dispatchedActionId = 0

        AccessibilityActionManager.bindActions(view, sampleChat) { actionId, item ->
            dispatchedActionId = actionId
            dispatchedChat = item
            actionId == R.id.action_chat_open
        }

        val delegate = ViewCompat.getAccessibilityDelegate(view)
        assertNotNull("Lazy delegate should be installed on first bind", delegate)

        val boundActions = inspectCustomActions(view)
        assertEquals(
            listOf(
                R.id.action_chat_open to "Open Chat",
                R.id.action_chat_pin to "Pin Chat",
                R.id.action_chat_mute to "Mute Notifications",
                R.id.action_chat_archive to "Archive Chat",
            ),
            boundActions.map { it.id to it.label.toString() },
        )

        assertTrue(view.performAccessibilityAction(R.id.action_chat_open, null))
        assertEquals(R.id.action_chat_open, dispatchedActionId)
        assertEquals(sampleChat, dispatchedChat)

        AccessibilityActionManager.clearActions(view)

        assertSame(
            "clearActions must keep the reusable delegate attached",
            delegate,
            ViewCompat.getAccessibilityDelegate(view),
        )
        assertTrue(
            "Cleared view should expose zero custom actions",
            inspectCustomActions(view).isEmpty(),
        )

        dispatchedChat = null
        assertFalse(
            "Cleared view must not dispatch stale custom actions",
            view.performAccessibilityAction(R.id.action_chat_open, null),
        )
        assertNull("Cleared view must not invoke listener with stale item", dispatchedChat)
    }

    @Test
    fun testActionExecutionAndErrorHandling() {
        val view = View(context)

        AccessibilityActionManager.bindActions(view, sampleChat) { _, _ ->
            throw RuntimeException("Simulated error during action execution")
        }

        // Verify performing an action that throws returns false safely without crashing
        val result = view.performAccessibilityAction(R.id.action_chat_open, null)
        assertFalse("Failing action perform should return false without throwing", result)

        // Verify non-matching standard action falls back to super.performAccessibilityAction
        var clicked = false
        view.setOnClickListener { clicked = true }
        assertTrue(
            "Standard ACTION_CLICK should fall back to View.performAccessibilityAction",
            view.performAccessibilityAction(AccessibilityNodeInfoCompat.ACTION_CLICK, null),
        )
        assertTrue("Click listener should be invoked by fallback", clicked)
    }

    @Test
    fun testRebindDoesNotQueryProviderOrReplaceDelegate() {
        val view = View(context)
        val providerCalls = AtomicInteger(0)
        val defaultProvider = DefaultChatActionProvider()

        AccessibilityActionManager.registerProvider(
            ChatModel::class.java,
            object : AccessibilityActionProvider<ChatModel> {
                override fun getActions(
                    item: ChatModel,
                    listener: AccessibilityActionListener<ChatModel>?,
                ): List<AccessibilityAction<ChatModel>> {
                    providerCalls.incrementAndGet()
                    return defaultProvider.getActions(item, listener)
                }
            },
        )

        val listener =
            AccessibilityActionListener<ChatModel> { _, _ ->
                true
            }

        AccessibilityActionManager.bindActions(view, sampleChat, listener)
        val initialDelegate = ViewCompat.getAccessibilityDelegate(view)
        assertNotNull("Delegate should be installed after initial bind", initialDelegate)
        assertEquals("Initial bind must not eagerly query provider", 0, providerCalls.get())

        val secondChat = sampleChat.copy(id = 124L, isPinned = true, isMuted = true)
        AccessibilityActionManager.bindActions(view, secondChat, listener)
        assertSame("Rebind must reuse the same delegate instance", initialDelegate, ViewCompat.getAccessibilityDelegate(view))
        assertEquals("Rebind must not eagerly query provider", 0, providerCalls.get())

        AccessibilityActionManager.clearActions(view)
        AccessibilityActionManager.bindActions(view, secondChat, listener)
        assertSame(
            "Rebind after clearActions must reuse the same delegate instance",
            initialDelegate,
            ViewCompat.getAccessibilityDelegate(view),
        )
        assertEquals("Rebind after clearActions must not eagerly query provider", 0, providerCalls.get())

        val actions = inspectCustomActions(view)
        assertEquals("Node inspection should query provider lazily once", 1, providerCalls.get())
        assertTrue(actions.any { it.id == R.id.action_chat_unpin && it.label == "Unpin Chat" })
        assertTrue(actions.any { it.id == R.id.action_chat_unmute && it.label == "Unmute Notifications" })
    }

    @Test
    fun testDynamicProviderUpdatesReflectedLazily() {
        class CustomEntity(val name: String)

        val view = View(context)
        val entity = CustomEntity("first")
        AccessibilityActionManager.bindActions(view, entity)

        assertTrue("No provider registered yet should yield zero custom actions", inspectCustomActions(view).isEmpty())

        var performedName: String? = null
        AccessibilityActionManager.registerProvider(
            CustomEntity::class.java,
            object : AccessibilityActionProvider<CustomEntity> {
                override fun getActions(
                    item: CustomEntity,
                    listener: AccessibilityActionListener<CustomEntity>?,
                ): List<AccessibilityAction<CustomEntity>> {
                    return listOf(
                        AccessibilityAction(R.id.action_chat_open, "Dynamic ${item.name}") {
                            performedName = it.name
                            true
                        },
                    )
                }
            },
        )

        val actions = inspectCustomActions(view)
        assertEquals(listOf(R.id.action_chat_open to "Dynamic first"), actions.map { it.id to it.label.toString() })
        assertTrue(view.performAccessibilityAction(R.id.action_chat_open, null))
        assertEquals("first", performedName)

        AccessibilityActionManager.unregisterProvider(CustomEntity::class.java)
        assertTrue(inspectCustomActions(view).isEmpty())
    }

    @Test
    fun testAdapterRecyclingClearsActionsAndReusesDelegate() {
        val parent = FrameLayout(context)
        var selectedChat: ChatModel? = null
        var messageAction: Pair<Int, MessageModel>? = null
        var clickedSearch: MessageSearchResult? = null

        val chatAdapter = ChatListAdapter(onChatSelected = { selectedChat = it })
        val messageAdapter =
            MessageAdapter(
                onMessageAccessibilityAction = { actionId, msg ->
                    messageAction = actionId to msg
                    true
                },
            )
        val searchAdapter = MessageSearchResultAdapter(onItemClick = { clickedSearch = it })

        val chatHolder = chatAdapter.onCreateViewHolder(parent, 0)
        val msgHolder = messageAdapter.onCreateViewHolder(parent, 0)
        val searchHolder = searchAdapter.onCreateViewHolder(parent, 0) as MessageSearchResultAdapter.ViewHolder

        chatHolder.bind(sampleChat, 0)
        msgHolder.bind(sampleMessage)
        searchHolder.bind(sampleSearchResult)

        val chatDelegate = ViewCompat.getAccessibilityDelegate(chatHolder.itemView)
        val msgDelegate = ViewCompat.getAccessibilityDelegate(msgHolder.itemView)
        val searchDelegate = ViewCompat.getAccessibilityDelegate(searchHolder.itemView)
        assertNotNull(chatDelegate)
        assertNotNull(msgDelegate)
        assertNotNull(searchDelegate)

        assertTrue(inspectCustomActions(chatHolder.itemView).any { it.id == R.id.action_chat_open })
        assertTrue(inspectCustomActions(msgHolder.itemView).any { it.id == R.id.action_message_reply })
        assertTrue(inspectCustomActions(searchHolder.itemView).any { it.id == R.id.action_search_jump })

        chatAdapter.onViewRecycled(chatHolder)
        messageAdapter.onViewRecycled(msgHolder)
        searchAdapter.onViewRecycled(searchHolder)

        assertTrue(inspectCustomActions(chatHolder.itemView).isEmpty())
        assertTrue(inspectCustomActions(msgHolder.itemView).isEmpty())
        assertTrue(inspectCustomActions(searchHolder.itemView).isEmpty())
        assertFalse(chatHolder.itemView.performAccessibilityAction(R.id.action_chat_open, null))
        assertFalse(msgHolder.itemView.performAccessibilityAction(R.id.action_message_reply, null))
        assertFalse(searchHolder.itemView.performAccessibilityAction(R.id.action_search_jump, null))
        assertNull(selectedChat)
        assertNull(messageAction)
        assertNull(clickedSearch)

        val reboundChat = sampleChat.copy(id = 999L, title = "Rebound Chat", isPinned = true)
        val reboundMessage = sampleMessage.copy(id = 998L, text = "Rebound text")
        val reboundSearch = sampleSearchResult.copy(messageId = 997L, text = "Rebound search")

        chatHolder.bind(reboundChat, 1)
        msgHolder.bind(reboundMessage)
        searchHolder.bind(reboundSearch)

        assertSame(chatDelegate, ViewCompat.getAccessibilityDelegate(chatHolder.itemView))
        assertSame(msgDelegate, ViewCompat.getAccessibilityDelegate(msgHolder.itemView))
        assertSame(searchDelegate, ViewCompat.getAccessibilityDelegate(searchHolder.itemView))

        assertTrue(chatHolder.itemView.performAccessibilityAction(R.id.action_chat_open, null))
        assertTrue(msgHolder.itemView.performAccessibilityAction(R.id.action_message_reply, null))
        assertTrue(searchHolder.itemView.performAccessibilityAction(R.id.action_search_jump, null))

        assertEquals(reboundChat, selectedChat)
        assertEquals(R.id.action_message_reply to reboundMessage, messageAction)
        assertEquals(reboundSearch, clickedSearch)
    }

    @Test
    fun testRepeatedBindActionsBenchmarkHasZeroProviderInvocations() {
        val view = View(context)
        val providerCalls = AtomicInteger(0)
        val defaultProvider = DefaultMessageActionProvider()
        AccessibilityActionManager.registerProvider(
            MessageModel::class.java,
            object : AccessibilityActionProvider<MessageModel> {
                override fun getActions(
                    item: MessageModel,
                    listener: AccessibilityActionListener<MessageModel>?,
                ): List<AccessibilityAction<MessageModel>> {
                    providerCalls.incrementAndGet()
                    return defaultProvider.getActions(item, listener)
                }
            },
        )

        val listener = AccessibilityActionListener<MessageModel> { _, _ -> true }
        val messages = List(20) { idx -> sampleMessage.copy(id = 1000L + idx, text = "Message $idx") }

        AccessibilityActionManager.bindActions(view, messages[0], listener)
        val delegate = ViewCompat.getAccessibilityDelegate(view)

        val iterations = 1_000
        val startNs = System.nanoTime()
        for (i in 0 until iterations) {
            AccessibilityActionManager.bindActions(view, messages[i % messages.size], listener)
        }
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0

        assertEquals("Repeated bindActions must not invoke provider when no node is queried", 0, providerCalls.get())
        assertSame("Repeated bindActions must keep the same delegate instance", delegate, ViewCompat.getAccessibilityDelegate(view))
        assertTrue("1,000 lazy rebinds should complete well under 250ms (was ${elapsedMs}ms)", elapsedMs < 250.0)
    }
}
