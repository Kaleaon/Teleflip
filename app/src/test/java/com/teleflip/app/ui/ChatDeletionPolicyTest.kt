package com.teleflip.app.ui

import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatDeletionPolicyTest {
    private fun sampleChat(
        chatType: ChatType = ChatType.DIRECT,
        isSecretChat: Boolean = false,
        secretChatId: Int = 0,
        canDeleteSelf: Boolean = true,
        canDeleteAll: Boolean = false,
        title: String = "Alice",
    ): ChatModel =
        ChatModel(
            id = 42L,
            title = title,
            lastMessage = "Hello",
            time = "10:00",
            unreadCount = 0,
            chatType = chatType,
            avatarLetters = "A",
            isSecretChat = isSecretChat,
            secretChatId = secretChatId,
            canBeDeletedOnlyForSelf = canDeleteSelf,
            canBeDeletedForAllUsers = canDeleteAll,
        )

    @Test
    fun deleteChatDirectWithBothPermissionsOffersSelfAndMutualDefaultingToSelf() {
        val chat = sampleChat(chatType = ChatType.DIRECT, canDeleteSelf = true, canDeleteAll = true)
        val spec = ChatDeletionPolicy.buildPromptSpec(chat, DeletionActionType.DELETE_CHAT)

        assertEquals(2, spec.scopes.size)
        assertEquals(0, spec.defaultScopeIndex)
        assertFalse(spec.scopes[0].revoke)
        assertTrue(spec.scopes[1].revoke)
        assertEquals("Cancel", spec.cancelLabel)
    }

    @Test
    fun deleteChatBotOffersSelfOnlyEvenIfFlagSet() {
        val chat = sampleChat(chatType = ChatType.BOT, canDeleteSelf = true, canDeleteAll = true, title = "BotFather")
        val spec = ChatDeletionPolicy.buildPromptSpec(chat, DeletionActionType.DELETE_CHAT)

        assertEquals(1, spec.scopes.size)
        assertFalse(spec.scopes[0].revoke)
    }

    @Test
    fun deleteSecretChatOffersCloseAndDelete() {
        val chat = sampleChat(chatType = ChatType.DIRECT, isSecretChat = true, secretChatId = 77)
        val spec = ChatDeletionPolicy.buildPromptSpec(chat, DeletionActionType.DELETE_CHAT)

        assertEquals("Delete Secret Chat?", spec.title)
        assertEquals(1, spec.scopes.size)
        assertFalse(spec.scopes[0].revoke)
        assertTrue(ChatDeletionPolicy.deleteMenuLabel(chat).contains("Secret"))
    }

    @Test
    fun deleteGroupMemberOffersLeaveOnly() {
        val chat = sampleChat(chatType = ChatType.GROUP, canDeleteAll = false, title = "Family")
        val spec = ChatDeletionPolicy.buildPromptSpec(chat, DeletionActionType.DELETE_CHAT)

        assertEquals(1, spec.scopes.size)
        assertFalse(spec.scopes[0].deleteForAllMembers)
        assertTrue(ChatDeletionPolicy.deleteMenuLabel(chat).contains("Delete / Leave"))
    }

    @Test
    fun deleteChannelCreatorOffersLeaveAndDeleteForAll() {
        val chat = sampleChat(chatType = ChatType.CHANNEL, canDeleteAll = true, title = "News")
        val spec = ChatDeletionPolicy.buildPromptSpec(chat, DeletionActionType.DELETE_CHAT)

        assertEquals(2, spec.scopes.size)
        assertFalse(spec.scopes[0].deleteForAllMembers)
        assertTrue(spec.scopes[1].deleteForAllMembers)
        assertTrue(spec.scopes[1].revoke)
    }

    @Test
    fun clearHistoryWithBothPermissionsOffersSelfAndMutualDefaultingToSelf() {
        val chat = sampleChat(chatType = ChatType.DIRECT, canDeleteSelf = true, canDeleteAll = true)
        val spec = ChatDeletionPolicy.buildPromptSpec(chat, DeletionActionType.CLEAR_HISTORY)

        assertEquals("Clear Chat History?", spec.title)
        assertEquals(2, spec.scopes.size)
        assertEquals(0, spec.defaultScopeIndex)
        assertFalse(spec.scopes[0].revoke)
        assertTrue(spec.scopes[1].revoke)
    }

    @Test
    fun clearHistoryWithSelfOnlyOffersSingleScope() {
        val chat = sampleChat(chatType = ChatType.DIRECT, canDeleteSelf = true, canDeleteAll = false)
        val spec = ChatDeletionPolicy.buildPromptSpec(chat, DeletionActionType.CLEAR_HISTORY)

        assertEquals(1, spec.scopes.size)
        assertFalse(spec.scopes[0].revoke)
    }

    @Test
    fun buildDeleteFolderSpecReturnsSingleScopeKeepingMemberChatsAndNotingUndo() {
        val spec = ChatDeletionPolicy.buildDeleteFolderSpec("Work")

        assertEquals("Delete Folder?", spec.title)
        assertEquals("Cancel", spec.cancelLabel)
        assertEquals("Delete Folder", spec.confirmLabel)
        assertEquals(1, spec.scopes.size)
        assertEquals(0, spec.defaultScopeIndex)
        assertFalse(spec.scopes[0].revoke)
        assertTrue("Prompt message must name the folder", spec.message.contains("Work"))
        assertTrue("Prompt message must state chats stay in chat list", spec.message.contains("stay in your chat list"))
        assertTrue("Prompt message must note 5-second undo window", spec.message.contains("5 seconds to undo"))
    }

    @Test
    fun buildLogoutSpecReturnsSingleScopeWarningAboutSecretChats() {
        val spec = ChatDeletionPolicy.buildLogoutSpec()

        assertEquals("Log Out?", spec.title)
        assertEquals("Log Out", spec.confirmLabel)
        assertEquals("Cancel", spec.cancelLabel)
        assertEquals(1, spec.scopes.size)
        assertEquals(0, spec.defaultScopeIndex)
        assertFalse(spec.scopes[0].revoke)
        assertTrue("Prompt message must warn about local Secret Chats", spec.message.contains("Secret Chats"))
        assertTrue(
            "Scope description must warn about permanently deleting local Secret Chats",
            spec.scopes[0].description.contains("Secret Chats"),
        )
    }

    @Test
    fun buildDeleteCallSpecOffersSelfAndEveryoneDefaultingToSelf() {
        val spec = ChatDeletionPolicy.buildDeleteCallSpec("Alex Rivera")

        assertEquals("Delete Call?", spec.title)
        assertEquals("Delete Call", spec.confirmLabel)
        assertEquals("Cancel", spec.cancelLabel)
        assertEquals(2, spec.scopes.size)
        assertEquals(0, spec.defaultScopeIndex)
        assertEquals("Delete only for me", spec.scopes[0].label)
        assertFalse(spec.scopes[0].revoke)
        assertEquals("Delete for everyone", spec.scopes[1].label)
        assertTrue(spec.scopes[1].revoke)
        assertTrue(spec.message.contains("Alex Rivera"))
        assertTrue(spec.scopes[1].description.contains("Alex Rivera"))

        val fallback = ChatDeletionPolicy.buildDeleteCallSpec("   ")
        assertTrue(fallback.message.contains("this contact"))
    }

    @Test
    fun buildClearCallHistorySpecOffersSelfAndEveryoneDefaultingToSelf() {
        val spec = ChatDeletionPolicy.buildClearCallHistorySpec()

        assertEquals("Clear Call History?", spec.title)
        assertEquals("Clear History", spec.confirmLabel)
        assertEquals("Cancel", spec.cancelLabel)
        assertEquals(2, spec.scopes.size)
        assertEquals(0, spec.defaultScopeIndex)
        assertEquals("Delete only for me", spec.scopes[0].label)
        assertFalse(spec.scopes[0].revoke)
        assertEquals("Delete for everyone", spec.scopes[1].label)
        assertTrue(spec.scopes[1].revoke)
    }
}
