package top.qiuli55.fluxbot.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PendingAttachmentTest {
    @Test
    fun selectionKeepsExistingDraftsAndLimitsEachMessageToFive() {
        val result = selectAttachments(listOf("old"), listOf("a", "b", "c", "d", "e"))
        assertEquals(listOf("old", "a", "b", "c", "d"), result.items)
        assertEquals(listOf("a", "b", "c", "d"), result.added)
        assertTrue(result.overflow)
    }

    @Test
    fun emptySlotsAcceptOnlyTheRemainingNumberOfFiles() {
        val result = selectAttachments(List(5) { "old-$it" }, listOf("new"))
        assertEquals(5, result.items.size)
        assertTrue(result.added.isEmpty())
        assertTrue(result.overflow)
        assertFalse(selectAttachments(emptyList(), listOf("one")).overflow)
    }
}
