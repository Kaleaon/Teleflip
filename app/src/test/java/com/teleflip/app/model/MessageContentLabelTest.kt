package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageContentLabelTest {
    @Test
    fun checklistShowsTitleProgressAndTickedTasks() {
        val label =
            MessageContentLabel.checklistLabel(
                "Groceries",
                listOf(
                    MessageContentLabel.Task("Milk", isDone = true),
                    MessageContentLabel.Task("Eggs", isDone = false),
                ),
            )
        assertEquals("☑️ [Groceries • 1/2 done]\n☑ Milk\n☐ Eggs", label)
    }

    @Test
    fun checklistCapsListedTasksAndCountsTheRest() {
        val tasks = (1..13).map { MessageContentLabel.Task("Task $it", isDone = false) }
        val label = MessageContentLabel.checklistLabel("", tasks)
        assertTrue(label.startsWith("☑️ [Checklist • 0/13 done]"))
        assertTrue(label.contains("☐ Task 10"))
        assertTrue(label.endsWith("…and 3 more"))
        assertEquals("☑️ [Empty • 0/0 done]", MessageContentLabel.checklistLabel("Empty", emptyList()))
    }

    @Test
    fun checklistTaskUpdatesReadPlainly() {
        assertEquals(
            "☑️ [2 tasks added to checklist]\n☐ Bread\n☐ Butter",
            MessageContentLabel.checklistTasksAddedLabel(listOf("Bread", "Butter")),
        )
        assertEquals("☑️ [Checklist tasks added]", MessageContentLabel.checklistTasksAddedLabel(emptyList()))
        assertEquals("☑️ [Checklist: 1 task done]", MessageContentLabel.checklistTasksDoneLabel(1, 0))
        assertEquals(
            "☑️ [Checklist: 2 tasks done, 1 task not done]",
            MessageContentLabel.checklistTasksDoneLabel(2, 1),
        )
        assertEquals("☑️ [Checklist updated]", MessageContentLabel.checklistTasksDoneLabel(0, 0))
    }

    @Test
    fun gameAndStoryLabels() {
        assertEquals("🎮 [Chess]\nPlay chess with a friend", MessageContentLabel.gameLabel("Chess", "Play chess with a friend"))
        assertEquals("🎮 [Game]", MessageContentLabel.gameLabel("", ""))
        assertEquals(
            "🎮 [Chess]\nPlay chess with a friend\nYour move, white to play",
            MessageContentLabel.gameLabel("Chess", "Play chess with a friend", "Your move, white to play"),
        )
        assertEquals(
            "🎮 [Chess]\nYour move",
            MessageContentLabel.gameLabel("Chess", "", "  Your move  "),
        )
        assertEquals(
            "🎮 [Chess]\nPlay chess",
            MessageContentLabel.gameLabel("Chess", "Play chess", "Play chess"),
        )
        assertEquals(
            "🎮 [Chess • chess_game • with photo and animation]\nPlay chess",
            MessageContentLabel.gameLabel("Chess", "Play chess", "", "chess_game", hasPhoto = true, hasAnimation = true),
        )
        assertEquals(
            "🎮 [Chess • with photo]",
            MessageContentLabel.gameLabel("Chess", "", "", "chess", hasPhoto = true),
        )
        assertEquals(
            "🎮 [Chess • with animation]",
            MessageContentLabel.gameLabel("Chess", "", "", "", hasAnimation = true),
        )
        assertEquals("📖 [Story]", MessageContentLabel.storyLabel(viaMention = false))
        assertEquals("📖 [Story mentioning you]", MessageContentLabel.storyLabel(viaMention = true))
    }

    @Test
    fun groupCallStatesAndLength() {
        assertEquals(
            "📞 [Voice chat in progress • 3 other participants]",
            MessageContentLabel.groupCallLabel(
                isActive = true,
                wasMissed = false,
                isVideo = false,
                durationSeconds = 0,
                otherParticipantCount = 3,
            ),
        )
        assertEquals(
            "📞 [Video chat missed]",
            MessageContentLabel.groupCallLabel(
                isActive = false,
                wasMissed = true,
                isVideo = true,
                durationSeconds = 0,
                otherParticipantCount = 0,
            ),
        )
        assertEquals(
            "📞 [Voice chat ended • 1h 2m]",
            MessageContentLabel.groupCallLabel(
                isActive = false,
                wasMissed = false,
                isVideo = false,
                durationSeconds = 3720,
                otherParticipantCount = 0,
            ),
        )
    }

    @Test
    fun proximityStakeDiceAndSharedLabels() {
        assertEquals("📍 [Proximity alert • 250 m away]", MessageContentLabel.proximityAlertLabel(250))
        assertEquals("📍 [Proximity alert • 1.5 km away]", MessageContentLabel.proximityAlertLabel(1500))
        assertEquals("📍 [Proximity alert]", MessageContentLabel.proximityAlertLabel(0))
        assertEquals("🎲 [Stake dice: rolled 4]", MessageContentLabel.stakeDiceLabel(4))
        assertEquals("🎲 [Stake dice: rolling…]", MessageContentLabel.stakeDiceLabel(0))
        assertEquals("💬 [Shared chat: Flip Fans (@flipfans)]", MessageContentLabel.sharedChatLabel("Flip Fans", "flipfans"))
        assertEquals("💬 [Shared a chat]", MessageContentLabel.sharedChatLabel("", ""))
        assertEquals("👤 [Shared 2 users]\nAda Lovelace, @grace", MessageContentLabel.sharedUsersLabel(listOf("Ada Lovelace", "@grace")))
        assertEquals("👤 [Shared users]", MessageContentLabel.sharedUsersLabel(emptyList()))
    }
}
