package com.teleflip.app.storage

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.model.QuickReplyPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class QuickReplyRepositoryTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun load_seedsDefaultsOnFirstLaunchAndPersistsAcrossReloads() {
        val initial = QuickReplyRepository.load(context)
        assertEquals(QuickReplyPolicy.DEFAULT_QUICK_REPLIES, initial)

        val added = QuickReplyRepository.add(context, "Running 10 min late")
        assertEquals(QuickReplyPolicy.DEFAULT_QUICK_REPLIES + "Running 10 min late", added)

        val reloaded = QuickReplyRepository.load(context)
        assertEquals(QuickReplyPolicy.DEFAULT_QUICK_REPLIES + "Running 10 min late", reloaded)
    }

    @Test
    fun repository_isolatesQuickRepliesPerAccountSlot() {
        AccountSlots.setActiveSlot(context, 1)
        QuickReplyRepository.save(context, listOf("Slot 1 Phrase"))

        AccountSlots.setActiveSlot(context, 2)
        val slot2Default = QuickReplyRepository.load(context)
        assertEquals(QuickReplyPolicy.DEFAULT_QUICK_REPLIES, slot2Default)
        QuickReplyRepository.save(context, listOf("Slot 2 Phrase A", "Slot 2 Phrase B"))

        AccountSlots.setActiveSlot(context, 1)
        assertEquals(listOf("Slot 1 Phrase"), QuickReplyRepository.load(context))

        AccountSlots.setActiveSlot(context, 2)
        assertEquals(listOf("Slot 2 Phrase A", "Slot 2 Phrase B"), QuickReplyRepository.load(context))
    }

    @Test
    fun crudReorderAndReset_persistAndEnforceGuards() {
        QuickReplyRepository.save(context, listOf("Alpha", "Beta", "Gamma"))

        assertNull(QuickReplyRepository.add(context, "   "))
        assertNull(QuickReplyRepository.edit(context, 0, "  "))

        assertEquals(listOf("Alpha!", "Beta", "Gamma"), QuickReplyRepository.edit(context, 0, " Alpha! "))
        assertEquals(listOf("Beta", "Alpha!", "Gamma"), QuickReplyRepository.moveUp(context, 1))
        assertEquals(listOf("Beta", "Gamma", "Alpha!"), QuickReplyRepository.moveDown(context, 1))
        assertEquals(listOf("Beta", "Alpha!"), QuickReplyRepository.delete(context, 1))

        assertEquals(QuickReplyPolicy.DEFAULT_QUICK_REPLIES, QuickReplyRepository.resetToDefaults(context))
    }
}
