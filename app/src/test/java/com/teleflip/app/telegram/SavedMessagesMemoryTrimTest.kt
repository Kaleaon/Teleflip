// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import android.content.ComponentCallbacks2
import android.content.Context
import android.content.SharedPreferences
import com.teleflip.app.model.LiveMessageRetentionPolicy
import com.teleflip.app.model.SavedMessagesFilter
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

class SavedMessagesMemoryTrimTest {
    private lateinit var manager: TelegramManager

    @Before
    fun setUp() {
        val context = mock(Context::class.java)
        val prefs = mock(SharedPreferences::class.java)
        `when`(context.getSharedPreferences(anyString(), anyInt())).thenReturn(prefs)
        manager = TelegramManager(context)
    }

    @Test
    fun onTrimMemoryDoesNotInitializeUnusedSavedMessagesFlowDelegate() {
        assertFalse(manager.isSavedMessagesFlowInitializedForTesting)

        manager.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW)
        manager.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)

        assertFalse(manager.isSavedMessagesFlowInitializedForTesting)
    }

    @Test
    fun onTrimMemoryTrimsInitializedSavedMessagesFlowAtTier1AndTier2() {
        val flow = manager.savedMessagesFlowForTesting
        assertTrue(manager.isSavedMessagesFlowInitializedForTesting)

        flow.setActiveFilter(SavedMessagesFilter(topicId = 1L, topicTitle = "Active"))
        val tdTags = TdApi.SavedMessagesTags(arrayOf(TdApi.SavedMessagesTag(TdApi.ReactionTypeEmoji("⭐"), "Work", 3)))
        flow.applyTagsUpdate(TdApi.UpdateSavedMessagesTags(0L, tdTags))
        flow.applyTagsUpdate(TdApi.UpdateSavedMessagesTags(1L, tdTags))
        flow.applyTagsUpdate(TdApi.UpdateSavedMessagesTags(99L, tdTags))

        val scopedField = SavedMessagesFlow::class.java.getDeclaredField("_scopedMessages")
        scopedField.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val scopedFlow = scopedField.get(flow) as kotlinx.coroutines.flow.MutableStateFlow<List<com.teleflip.app.model.MessageModel>>
        scopedFlow.value =
            (1L..120L).map { id ->
                com.teleflip.app.model.MessageModel(
                    id = id,
                    chatId = 999L,
                    senderName = "Me",
                    text = "msg $id",
                    time = "12:00",
                    isOutbound = true,
                )
            }

        // Tier 1 drops non-global, non-active tags while keeping active scopedMessages intact
        manager.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW)
        assertEquals(setOf(0L, 1L), flow.tagsByTopic.value.keys)
        assertEquals(120, flow.scopedMessages.value.size)

        // Tier 2 trims active scopedMessages down to 50
        manager.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
        assertEquals(LiveMessageRetentionPolicy.INACTIVE_CHAT_MESSAGE_LIMIT, flow.scopedMessages.value.size)
    }
}
