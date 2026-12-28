package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoskModelPolicyTest {
    @Test
    fun labelsCarryStateAndSize() {
        val notDownloaded = VoskModelPolicy.settingsLabel(VoskModelPolicy.State.NOT_DOWNLOADED)
        assertTrue(notDownloaded.contains("Not downloaded"))
        assertTrue(notDownloaded.contains(DictationEnginePolicy.MODEL_SIZE_LABEL))
        assertTrue(
            VoskModelPolicy.settingsLabel(VoskModelPolicy.State.DOWNLOADING, 42)
                .contains("Downloading 42%"),
        )
        assertTrue(
            VoskModelPolicy.settingsLabel(VoskModelPolicy.State.DOWNLOADING)
                .contains("Downloading…"),
        )
        assertTrue(
            VoskModelPolicy.settingsLabel(VoskModelPolicy.State.DELETING)
                .contains("Deleting…"),
        )
        assertTrue(
            VoskModelPolicy.settingsLabel(VoskModelPolicy.State.READY)
                .contains("Downloaded"),
        )
    }

    @Test
    fun progressPercentClampsAndHandlesUnknownTotal() {
        assertEquals(0, VoskModelPolicy.progressPercent(0, 100))
        assertEquals(50, VoskModelPolicy.progressPercent(50, 100))
        assertEquals(100, VoskModelPolicy.progressPercent(150, 100))
        assertEquals(0, VoskModelPolicy.progressPercent(-5, 100))
        assertNull(VoskModelPolicy.progressPercent(50, 0))
        assertNull(VoskModelPolicy.progressPercent(50, -1))
    }

    @Test
    fun safeEntryPathAcceptsModelEntries() {
        val model = DictationEnginePolicy.MODEL_NAME
        assertEquals("$model/am/final.mdl", VoskModelPolicy.safeEntryPath("$model/am/final.mdl"))
        assertEquals("$model/conf", VoskModelPolicy.safeEntryPath("$model/conf/"))
        assertEquals("$model/graph/HCLr.fst", VoskModelPolicy.safeEntryPath("./$model/graph/HCLr.fst"))
    }

    @Test
    fun safeEntryPathRefusesTraversalAndForeignEntries() {
        val model = DictationEnginePolicy.MODEL_NAME
        assertNull(VoskModelPolicy.safeEntryPath("$model/../../evil.sh"))
        assertNull(VoskModelPolicy.safeEntryPath("../$model/am/final.mdl"))
        assertNull(VoskModelPolicy.safeEntryPath("/etc/passwd"))
        assertNull(VoskModelPolicy.safeEntryPath("other-model/am/final.mdl"))
        assertNull(VoskModelPolicy.safeEntryPath("$model\\am\\final.mdl"))
        assertNull(VoskModelPolicy.safeEntryPath("C:/$model/am/final.mdl"))
        assertNull(VoskModelPolicy.safeEntryPath(""))
        assertNull(VoskModelPolicy.safeEntryPath("   "))
    }
}
