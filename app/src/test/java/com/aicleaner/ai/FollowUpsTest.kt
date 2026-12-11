package com.aicleaner.ai

import org.junit.Assert.assertEquals
import org.junit.Test

class FollowUpsTest {
    @Test
    fun `block is cut from the text and becomes options`() {
        val reply = "Ada 261 MB sampah.\n\n<saran>\nBersihin semuanya\n- Lihat daftarnya dulu\n2. Cek video gede\n</saran>"
        val split = splitFollowUps(reply)
        assertEquals("Ada 261 MB sampah.", split.text)
        assertEquals(listOf("Bersihin semuanya", "Lihat daftarnya dulu", "Cek video gede"), split.followUps)
    }

    @Test
    fun `reply without a block is left alone`() {
        val split = splitFollowUps("  Oke, beres.  ")
        assertEquals("Oke, beres.", split.text)
        assertEquals(emptyList<String>(), split.followUps)
    }

    @Test
    fun `unclosed block, extra options and overlong lines are handled`() {
        val long = "x".repeat(61)
        val split = splitFollowUps("Halo\n<SARAN>\nsatu\n$long\ndua\nsatu\ntiga\nempat")
        assertEquals("Halo", split.text)
        assertEquals(listOf("satu", "dua", "tiga"), split.followUps)
    }
}
