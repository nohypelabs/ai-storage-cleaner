package com.aicleaner.proactive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.RandomAccessFile

class FactsScanTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val mb = 1024L * 1024

    /** File kosong (sparse) dengan ukuran tertentu; yang dibaca penelusuran hanya ukurannya. */
    private fun file(path: String, size: Long) {
        val target = File(tmp.root, path)
        target.parentFile?.mkdirs()
        RandomAccessFile(target, "rw").use { it.setLength(size) }
    }

    @Before
    fun setUp() {
        file("DCIM/a.jpg", 3 * mb)
        file("DCIM/Camera/b.jpg", 3 * mb)
        file("DCIM/Camera/c.jpg", 3 * mb)
        file("Movies/film.mkv", 600 * mb)
        file("Download/app.apk", 40 * mb)
        file("Download/old.tmp", 2 * mb)
        file("Download/note.txt", 10)
        file("Android/data/com.game/cache.tmp", 900 * mb)
    }

    private fun scanAll() = FactsScan.start(tmp.root, now = 1L).also { it.step(softStop = { false }) }

    @Test
    fun `full scan collects junk, same-size groups and large files`() {
        val scan = scanAll()
        assertTrue(scan.done)
        assertEquals(7, scan.files)
        val facts = scan.facts(totalSpace = 1000, freeSpace = 400)!!
        assertEquals(42 * mb, facts.junkBytes)
        assertEquals(2, facts.junkCount)
        assertEquals(1, facts.duplicateGroups)
        assertEquals(6 * mb, facts.duplicateBytes)
        assertEquals(1, facts.largeCount)
        assertEquals(600 * mb, facts.largeBytes)
        assertEquals("film.mkv", facts.largestName)
        assertEquals(1000, facts.totalSpace)
        assertEquals(400, facts.freeSpace)
    }

    @Test
    fun `app-private folders are not counted`() {
        val facts = scanAll().facts(1000, 400)!!
        // cache.tmp 900 MB di Android/data tidak ikut jadi sampah maupun file besar
        assertEquals(42 * mb, facts.junkBytes)
        assertEquals(1, facts.largeCount)
    }

    @Test
    fun `scan resumed from saved state gives the same facts`() {
        val expected = scanAll().facts(1000, 400)
        var scan = FactsScan.start(tmp.root, now = 1L)
        var runs = 0
        while (!scan.done) {
            // Tiap giliran hanya sempat membaca satu folder, lalu prosesnya "mati"
            var dirs = 0
            scan.step(softStop = { dirs++ >= 1 })
            assertNull(if (scan.done) null else scan.facts(1000, 400))
            scan = FactsScan.fromJson(scan.toJson())!!
            runs++
        }
        assertTrue(runs > 3)
        assertEquals(1L, scan.startedAt)
        assertEquals(expected, scan.facts(1000, 400))
    }

    @Test
    fun `folder cut off mid-read is retried without double counting`() {
        repeat(200) { file("Pictures/img$it.jpg", 2 * mb) }
        val expected = scanAll().facts(1000, 400)

        val scan = FactsScan.start(tmp.root, now = 1L)
        var cutOnce = false
        while (!scan.done) {
            scan.step(softStop = { false }, hardStop = { if (cutOnce) false else true.also { cutOnce = true } })
        }
        assertTrue(cutOnce)
        assertEquals(0, scan.skippedDirs)
        assertEquals(expected, scan.facts(1000, 400))
    }

    @Test
    fun `folder that never finishes is skipped so the scan still completes`() {
        repeat(200) { file("Pictures/img$it.jpg", 2 * mb) }
        val scan = FactsScan.start(tmp.root, now = 1L)
        var runs = 0
        while (!scan.done && runs++ < 50) scan.step(softStop = { false }, hardStop = { true })
        assertTrue(scan.done)
        assertEquals(1, scan.skippedDirs)
        // Folder lain tetap terhitung
        assertEquals(7, scan.files)
    }

    @Test
    fun `model attempt counter survives a restart`() {
        val scan = scanAll()
        scan.modelAttempts = 1
        assertEquals(1, FactsScan.fromJson(scan.toJson())!!.modelAttempts)
    }

    @Test
    fun `unfinished or empty scans give no facts and broken state is rejected`() {
        val scan = FactsScan.start(tmp.root, now = 1L)
        assertFalse(scan.done)
        assertNull(scan.facts(1000, 400))
        assertNull(FactsScan.fromJson("{not json"))
        assertNotNull(FactsScan.fromJson(scan.toJson()))

        val empty = FactsScan.start(tmp.newFolder("kosong"), now = 1L).also { it.step(softStop = { false }) }
        assertTrue(empty.done)
        assertNull(empty.facts(1000, 400))
    }
}
