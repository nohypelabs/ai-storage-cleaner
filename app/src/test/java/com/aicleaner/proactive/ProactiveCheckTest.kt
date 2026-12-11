package com.aicleaner.proactive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProactiveCheckTest {

    private val mb = 1024L * 1024
    private val gb = 1024L * mb

    private fun facts(
        total: Long = 256 * gb,
        free: Long = 100 * gb,
        junk: Long = 0,
        duplicates: Long = 0,
        large: Long = 0
    ) = StorageFacts(
        totalSpace = total,
        freeSpace = free,
        junkBytes = junk,
        junkCount = if (junk > 0) 12 else 0,
        duplicateGroups = if (duplicates > 0) 3 else 0,
        duplicateBytes = duplicates,
        largeCount = if (large > 0) 2 else 0,
        largeBytes = large,
        largestName = if (large > 0) "film.mkv" else "",
        largestBytes = large / 2
    )

    @Test
    fun `healthy storage produces no nudge`() {
        assertNull(ProactiveCheck.pick(facts(junk = 5 * mb, duplicates = 10 * mb, large = 600 * mb)))
    }

    @Test
    fun `low free space wins over everything else`() {
        val nudge = ProactiveCheck.pick(facts(free = 10 * gb, junk = 5 * gb, duplicates = 9 * gb))
        assertEquals(NudgeTopic.LOW_SPACE, nudge?.topic)
    }

    @Test
    fun `largest reclaimable topic is picked first`() {
        val nudge = ProactiveCheck.pick(facts(junk = 300 * mb, duplicates = 2 * gb, large = gb))
        assertEquals(NudgeTopic.DUPLICATES, nudge?.topic)
    }

    @Test
    fun `junk nudge carries the size in text and follow-ups`() {
        val nudge = ProactiveCheck.pick(facts(junk = 256 * mb))
        assertNotNull(nudge)
        assertEquals(NudgeTopic.JUNK, nudge!!.topic)
        assertTrue(nudge.text.contains("256.0 MB"))
        assertTrue(nudge.followUps.first().contains("256.0 MB"))
    }

    @Test
    fun `duplicate nudge is worded as a possibility`() {
        val nudge = ProactiveCheck.pick(facts(duplicates = 500 * mb))
        assertTrue(nudge!!.text.contains("kemungkinan"))
    }

    @Test
    fun `same topic is not repeated until it grows`() {
        val last = LastNudge(NudgeTopic.JUNK, 300 * mb)
        assertNull(ProactiveCheck.pick(facts(junk = 320 * mb), listOf(last)))
        assertEquals(NudgeTopic.JUNK, ProactiveCheck.pick(facts(junk = 400 * mb), listOf(last))?.topic)
    }

    @Test
    fun `after a nudge the next topic gets its turn`() {
        val last = LastNudge(NudgeTopic.DUPLICATES, 2 * gb)
        val nudge = ProactiveCheck.pick(facts(junk = 300 * mb, duplicates = 2 * gb), listOf(last))
        assertEquals(NudgeTopic.JUNK, nudge?.topic)
    }

    @Test
    fun `topics already sent do not take turns forever`() {
        val now = facts(junk = 300 * mb, large = 2 * gb)
        val sent = listOf(LastNudge(NudgeTopic.LARGE_FILES, 2 * gb), LastNudge(NudgeTopic.JUNK, 300 * mb))
        assertNull(ProactiveCheck.pick(now, sent))
        // Baru muncul lagi setelah salah satunya membesar
        assertEquals(NudgeTopic.JUNK, ProactiveCheck.pick(facts(junk = 400 * mb, large = 2 * gb), sent)?.topic)
    }

    @Test
    fun `low space repeats only when free space shrinks further`() {
        val last = LastNudge(NudgeTopic.LOW_SPACE, 10 * gb)
        assertNull(ProactiveCheck.pick(facts(free = 9 * gb), listOf(last)))
        assertEquals(NudgeTopic.LOW_SPACE, ProactiveCheck.pick(facts(free = 8 * gb), listOf(last))?.topic)
    }

    @Test
    fun `model text is accepted only when it looks like a short plain message`() {
        assertEquals(
            "Sampah di HP lo udah 256 MB nih. Mau gw beresin?",
            ProactiveCheck.acceptModelText("  \"Sampah di HP lo udah 256 MB nih.\n Mau gw beresin?\" ")
        )
        assertNull(ProactiveCheck.acceptModelText(""))
        assertNull(ProactiveCheck.acceptModelText(null))
        assertNull(ProactiveCheck.acceptModelText("oke"))
        assertNull(ProactiveCheck.acceptModelText("**Sampah** di HP lo udah numpuk banyak banget"))
        assertNull(ProactiveCheck.acceptModelText("a".repeat(401)))
    }

    @Test
    fun `interval falls back to the default for unknown keys`() {
        assertEquals(ReminderInterval.Default, ReminderInterval.fromKey(null))
        assertEquals(ReminderInterval.Default, ReminderInterval.fromKey("???"))
        assertEquals(ReminderInterval.OFF, ReminderInterval.fromKey("off"))
        assertEquals(168, ReminderInterval.fromKey("weekly").hours)
    }
}
