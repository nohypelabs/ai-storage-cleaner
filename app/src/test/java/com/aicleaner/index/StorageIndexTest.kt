package com.aicleaner.index

import com.aicleaner.engine.ShellEngine
import com.aicleaner.scanner.FileCategory
import com.aicleaner.tools.FindFilesTool
import com.aicleaner.tools.GetStorageSummaryTool
import com.aicleaner.tools.ListDirectoryTool
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.mockito.Mockito.mock
import org.mockito.Mockito.verifyNoInteractions
import java.io.File

/**
 * Index tests run against a real temporary directory, reported under the device's storage root.
 */
class StorageIndexTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val root = "/storage/emulated/0"
    private val day = 24L * 60 * 60 * 1000
    private var now = 1_800_000_000_000L
    private lateinit var index: StorageIndex

    private fun file(rel: String, size: Int, ageDays: Int = 0): File {
        val f = File(tmp.root, rel)
        f.parentFile!!.mkdirs()
        f.writeBytes(ByteArray(size))
        f.setLastModified(now - ageDays * day)
        return f
    }

    @Before
    fun setup() {
        file("DCIM/Camera/a.jpg", 3000)
        file("DCIM/Camera/b.mp4", 9000)
        file("DCIM/Screenshots/s.png", 500)
        file("Download/app.apk", 4000, ageDays = 200)
        file("Download/new.pdf", 100, ageDays = 1)
        file("Download/deep/x/y/old.log", 50, ageDays = 400)
        file("Android/data/com.app/cache.bin", 99999)
        file("Android/media/com.chat/v.mp4", 2000)
        File(tmp.root, "Empty").mkdirs()
        index = StorageIndex(tmp.root, displayRoot = root, clock = { now })
    }

    @Test
    fun `indexes every file except excluded app-private dirs`() = runBlocking {
        val snap = index.snapshot()

        assertEquals(7, snap.files.size)
        assertEquals(3000L + 9000 + 500 + 4000 + 100 + 50 + 2000, snap.totalSize)
        assertTrue(snap.files.none { it.path.contains("/Android/data/") })
        assertTrue(snap.files.any { it.path == "$root/Android/media/com.chat/v.mp4" })
        assertEquals("$root/DCIM/Camera/b.mp4", snap.files.first().path)
    }

    @Test
    fun `folder sizes are recursive and include empty folders`() = runBlocking {
        val snap = index.snapshot()

        assertEquals(FolderStat("$root/DCIM", 12500, 3), snap.folderStat("$root/DCIM"))
        assertEquals(FolderStat("$root/Download", 4150, 3), snap.folderStat("$root/Download"))
        val top = snap.childFolders(root)
        assertEquals("$root/DCIM", top.first().path)
        assertTrue(top.any { it.path == "$root/Empty" && it.size == 0L })
    }

    @Test
    fun `find reports totals for all matches and honours filters`() = runBlocking {
        val snap = index.snapshot()

        val videos = snap.find(FindQuery(dir = root, category = FileCategory.VIDEOS))
        assertEquals(2, videos.totalCount)
        assertEquals(11000L, videos.totalSize)

        val apks = snap.find(FindQuery(dir = root, nameGlob = "*.APK"))
        assertEquals(listOf("$root/Download/app.apk"), apks.files.map { it.path })

        val old = snap.find(FindQuery(dir = "$root/Download", olderThanDays = 90))
        assertEquals(2, old.totalCount)

        val shallow = snap.find(FindQuery(dir = "$root/Download", maxDepth = 1))
        assertEquals(2, shallow.totalCount)

        val big = snap.find(FindQuery(dir = root, minSize = 3000), limit = 1)
        assertEquals(3, big.totalCount)
        assertEquals(1, big.files.size)

        // "Down" must not match "Download"
        assertEquals(0, snap.find(FindQuery(dir = "$root/Down")).totalCount)
    }

    @Test
    fun `same-size groups flag possible duplicates`() = runBlocking {
        file("Download/copy-of-b.mp4", 9000)
        val groups = index.snapshot().sameSizeGroups(minSize = 1000)

        assertEquals(1, groups.size)
        assertEquals(2, groups[0].size)
    }

    @Test
    fun `snapshot is cached until invalidated or expired`() = runBlocking {
        val first = index.snapshot()
        file("Download/later.txt", 10)
        assertSame(first, index.snapshot())

        index.invalidate()
        val second = index.snapshot()
        assertEquals(8, second.files.size)

    }

    @Test
    fun `expired snapshot is served at once and refreshed in the background`() = runBlocking {
        val first = index.snapshot()
        file("Download/later.txt", 10)

        now += 6 * 60 * 1000
        assertSame(first, index.snapshot())
        index.refreshJob!!.join()
        val refreshed = index.snapshot()
        assertNotSame(first, refreshed)
        assertEquals(8, refreshed.files.size)
    }

    @Test
    fun `snapshot past the hard limit is rebuilt before use`() = runBlocking {
        val first = index.snapshot()
        file("Download/later.txt", 10)

        now += 31 * 60 * 1000
        assertEquals(8, index.snapshot().files.size)
        assertNotSame(first, index.snapshot())
    }

    @Test
    fun `invalidation during a rebuild is not lost`() = runBlocking {
        index.snapshot()
        index.invalidate()
        val second = index.snapshot()
        file("Download/later.txt", 10)
        index.invalidate()
        assertNotSame(second, index.snapshot())
    }

    @Test
    fun `unreadable root is reported and never cached`() = runBlocking {
        val missing = StorageIndex(File(tmp.root, "nope"), displayRoot = root, clock = { now })
        val snap = missing.snapshot()

        assertFalse(snap.rootReadable)
        assertTrue(snap.summaryText().contains("not readable"))
        assertNotSame(snap, missing.snapshot())
    }

    @Test
    fun `summary reconciles sizes and lists cleanup candidates`() = runBlocking {
        val text = index.snapshot().summaryText()

        assertTrue(text, text.contains("indexed 7 files"))
        assertTrue(text, text.contains("APK installers: 1 files"))
        assertTrue(text, text.contains("Download files older than 90 days: 2 files"))
        assertTrue(text, text.contains("$root/DCIM"))
    }

    @Test
    fun `tools answer from the index without touching the shell`() = runBlocking {
        val shell = mock(ShellEngine::class.java)

        val summary = GetStorageSummaryTool(shell, index).execute(JSONObject())
        assertTrue(summary.output.contains("=== Largest files ==="))

        val listing = ListDirectoryTool(shell, index).execute(JSONObject().put("path", "/sdcard/DCIM"))
        assertTrue(listing.output, listing.output.contains("Camera/"))
        assertTrue(listing.output, listing.output.contains("3 files (recursive)"))

        val found = FindFilesTool(shell, index).execute(
            JSONObject().put("path", "/sdcard").put("category", "videos").put("min_size", "1K")
        )
        assertTrue(found.output, found.output.startsWith("Found 2 files"))
        assertEquals(2, found.metadata["count"])

        val bad = FindFilesTool(shell, index).execute(JSONObject().put("path", "/sdcard").put("min_size", "big"))
        assertFalse(bad.success)

        verifyNoInteractions(shell)
    }

    @Test
    fun `parseSize understands units`() {
        assertEquals(10L shl 20, parseSize("10M"))
        assertEquals(1L shl 30, parseSize("1g"))
        assertEquals(500L shl 10, parseSize("500KB"))
        assertEquals(42L, parseSize("42"))
        assertNull(parseSize("huge"))
    }
}
