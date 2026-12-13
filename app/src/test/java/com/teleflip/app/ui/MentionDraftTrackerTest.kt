package com.teleflip.app.ui

import com.teleflip.app.model.GroupMember
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MentionDraftTrackerTest {
    @Test
    fun testFindMentionTriggerAtLineStartAndAfterWhitespace() {
        val tracker = MentionDraftTracker()

        val atStart = tracker.findMentionTrigger("@", 1)
        assertNotNull(atStart)
        assertEquals(0, atStart!!.startIndex)
        assertEquals(1, atStart.endIndex)
        assertEquals("", atStart.query)

        val withQuery = tracker.findMentionTrigger("Hello @ali", 10)
        assertNotNull(withQuery)
        assertEquals(6, withQuery!!.startIndex)
        assertEquals(10, withQuery.endIndex)
        assertEquals("ali", withQuery.query)

        val afterNewline = tracker.findMentionTrigger("Line1\n@bob", 10)
        assertNotNull(afterNewline)
        assertEquals(6, afterNewline!!.startIndex)
        assertEquals("bob", afterNewline.query)
    }

    @Test
    fun testFindMentionTriggerIgnoresEmailAddresses() {
        val tracker = MentionDraftTracker()

        assertNull(tracker.findMentionTrigger("user@example.com", 5))
        assertNull(tracker.findMentionTrigger("user@example.com", 16))
        assertNull(tracker.findMentionTrigger("Contact foo@bar", 15))
    }

    @Test
    fun testSuppressTriggerPreventsReopeningSameTokenOnly() {
        val tracker = MentionDraftTracker()
        val first = tracker.findMentionTrigger("Hi @", 4)
        assertNotNull(first)

        tracker.suppressTriggerAt(first!!.startIndex)
        assertNull(tracker.findMentionTrigger("Hi @", 4))
        assertNull(tracker.findMentionTrigger("Hi @a", 5))

        // Typing a second @ token later in the draft should still trigger.
        val second = tracker.findMentionTrigger("Hi @a @b", 8)
        assertNotNull(second)
        assertEquals(6, second!!.startIndex)
        assertEquals("b", second.query)
    }

    @Test
    fun testInsertMentionWithUsernameInsertsAtUsernameWithoutEntity() {
        val tracker = MentionDraftTracker()
        val alice = GroupMember(userId = 101L, name = "Alice Smith", username = "alice_s")
        val trigger = tracker.findMentionTrigger("Hey @al", 7)

        val result = tracker.insertMention("Hey @al", 7, alice, trigger)

        assertEquals("Hey @alice_s ", result.newText)
        assertEquals(13, result.newCursor)
        assertTrue(tracker.trackedSpans().isEmpty())
        assertTrue(tracker.buildEntitiesForTrimmedText(result.newText).isEmpty())
    }

    @Test
    fun testInsertMentionWithoutUsernameTracksMentionNameEntity() {
        val tracker = MentionDraftTracker()
        val bob = GroupMember(userId = 202L, name = "Bob Jones", username = "")
        val trigger = tracker.findMentionTrigger("Hey @bo", 7)

        val result = tracker.insertMention("Hey @bo", 7, bob, trigger)

        assertEquals("Hey Bob Jones ", result.newText)
        assertEquals(14, result.newCursor)

        val entities = tracker.buildEntitiesForTrimmedText(result.newText)
        assertEquals(1, entities.size)
        assertEquals(4, entities[0].offset)
        assertEquals(9, entities[0].length)
        assertTrue(entities[0].type is TdApi.TextEntityTypeMentionName)
        assertEquals(202L, (entities[0].type as TdApi.TextEntityTypeMentionName).userId)
    }

    @Test
    fun testOffsetShiftsOnEditsBeforeAndDropsOnEditInsideMention() {
        val tracker = MentionDraftTracker()
        val bob = GroupMember(userId = 202L, name = "Bob Jones", username = "")
        val inserted = tracker.insertMention("Hi @", 4, bob, MentionTrigger(3, 4, ""))
        assertEquals("Hi Bob Jones ", inserted.newText)

        // Insert "Oh, " at index 0 -> "Oh, Hi Bob Jones "
        val shiftedText = "Oh, " + inserted.newText
        tracker.onTextChanged(start = 0, deletedCount = 0, insertedCount = 4, currentText = shiftedText)

        val shiftedEntities = tracker.buildEntitiesForTrimmedText(shiftedText)
        assertEquals(1, shiftedEntities.size)
        assertEquals(7, shiftedEntities[0].offset)
        assertEquals(9, shiftedEntities[0].length)

        // Appending after the mention keeps offset intact.
        val appendedText = shiftedText + "how are you?"
        tracker.onTextChanged(start = shiftedText.length, deletedCount = 0, insertedCount = 12, currentText = appendedText)
        val appendedEntities = tracker.buildEntitiesForTrimmedText(appendedText)
        assertEquals(1, appendedEntities.size)
        assertEquals(7, appendedEntities[0].offset)

        // Editing inside "Bob Jones" (deleting 'J' at index 11) drops the tracked mention.
        val brokenText = appendedText.removeRange(11, 12)
        tracker.onTextChanged(start = 11, deletedCount = 1, insertedCount = 0, currentText = brokenText)
        assertTrue(tracker.buildEntitiesForTrimmedText(brokenText).isEmpty())
    }

    @Test
    fun testBuildEntitiesAdjustsForLeadingTrimmedWhitespace() {
        val tracker = MentionDraftTracker()
        val bob = GroupMember(userId = 303L, name = "Bob", username = "")
        val inserted = tracker.insertMention("   @", 4, bob, MentionTrigger(3, 4, ""))
        val rawText = inserted.newText + "check this   "
        assertEquals("   Bob check this   ", rawText)

        val entities = tracker.buildEntitiesForTrimmedText(rawText)
        assertEquals(1, entities.size)
        assertEquals(0, entities[0].offset)
        assertEquals(3, entities[0].length)
        assertEquals(303L, (entities[0].type as TdApi.TextEntityTypeMentionName).userId)
    }

    @Test
    fun testClearResetsTrackedMentionsAndSuppression() {
        val tracker = MentionDraftTracker()
        val bob = GroupMember(userId = 404L, name = "Bob", username = "")
        tracker.insertMention("@", 1, bob, MentionTrigger(0, 1, ""))
        tracker.suppressTriggerAt(0)

        tracker.clear()

        assertTrue(tracker.trackedSpans().isEmpty())
        assertNotNull(tracker.findMentionTrigger("@", 1))
    }
}
