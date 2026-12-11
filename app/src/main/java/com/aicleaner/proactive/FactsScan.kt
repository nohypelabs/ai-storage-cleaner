package com.aicleaner.proactive

import com.aicleaner.scanner.FileCategory
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.attribute.BasicFileAttributes
import java.util.Locale

/**
 * Penelusuran penyimpanan yang bisa dicicil. Sebagian HP (HyperOS/MIUI) menghentikan pekerjaan latar
 * setelah sekitar 10 detik, lebih pendek daripada satu penelusuran penuh, jadi penelusuran ini berjalan
 * per folder, bisa berhenti kapan saja, disimpan sebagai JSON, lalu dilanjutkan di giliran berikutnya.
 *
 * Hanya angka agregat yang dikumpulkan. Aturannya sama dengan `StorageIndex`: folder yang dikecualikan
 * dilewati, symlink tidak diikuti, kategori dari ekstensi.
 */
class FactsScan private constructor(
    private val root: String,
    private val excluded: Set<String>,
    val startedAt: Long,
    private val pending: ArrayDeque<String>,
    private val attempts: MutableMap<String, Int>,
    private var acc: Totals,
    /** Berapa kali kalimat dari model sudah dicoba untuk hasil penelusuran ini. */
    var modelAttempts: Int
) {
    /** Angka yang terkumpul; [sizes] = ukuran file >= 1 MB beserta jumlah file berukuran persis itu. */
    private data class Totals(
        var files: Int = 0,
        var junkBytes: Long = 0,
        var junkCount: Int = 0,
        var largeCount: Int = 0,
        var largeBytes: Long = 0,
        var largestName: String = "",
        var largestBytes: Long = 0,
        var skippedDirs: Int = 0,
        val sizes: MutableMap<Long, Int> = HashMap()
    ) {
        fun add(name: String, size: Long) {
            files++
            val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
            val category = FileCategory.fromExtension(ext)
            if (category == FileCategory.TRASH || category == FileCategory.APK_FILES) {
                junkBytes += size
                junkCount++
            }
            if (size >= DUPLICATE_MIN_BYTES) sizes[size] = (sizes[size] ?: 0) + 1
            if (size >= ProactiveCheck.LARGE_FILE_BYTES) {
                largeCount++
                largeBytes += size
                if (size > largestBytes) {
                    largestBytes = size
                    largestName = name
                }
            }
        }

        fun merge(other: Totals) {
            files += other.files
            junkBytes += other.junkBytes
            junkCount += other.junkCount
            largeCount += other.largeCount
            largeBytes += other.largeBytes
            if (other.largestBytes > largestBytes) {
                largestBytes = other.largestBytes
                largestName = other.largestName
            }
            other.sizes.forEach { (size, count) -> sizes[size] = (sizes[size] ?: 0) + count }
        }
    }

    companion object {
        const val DUPLICATE_MIN_BYTES = 1024L * 1024
        private const val MAX_DIR_ATTEMPTS = 2

        fun start(
            root: File,
            now: Long,
            excluded: Set<String> = setOf("Android/data", "Android/obb")
        ) = FactsScan(
            root = root.path,
            excluded = excluded.map { File(root, it).path }.toSet(),
            startedAt = now,
            pending = ArrayDeque(listOf(root.path)),
            attempts = HashMap(),
            acc = Totals(),
            modelAttempts = 0
        )

        fun fromJson(raw: String): FactsScan? = runCatching {
            val json = JSONObject(raw)
            val sizes = json.getJSONObject("sizes")
            val attempts = json.getJSONObject("attempts")
            FactsScan(
                root = json.getString("root"),
                excluded = json.getJSONArray("excluded").let { a -> List(a.length()) { a.getString(it) } }.toSet(),
                startedAt = json.getLong("startedAt"),
                pending = ArrayDeque(json.getJSONArray("pending").let { a -> List(a.length()) { a.getString(it) } }),
                attempts = attempts.keys().asSequence().associateWithTo(HashMap()) { attempts.getInt(it) },
                acc = Totals(
                    files = json.getInt("files"),
                    junkBytes = json.getLong("junkBytes"),
                    junkCount = json.getInt("junkCount"),
                    largeCount = json.getInt("largeCount"),
                    largeBytes = json.getLong("largeBytes"),
                    largestName = json.getString("largestName"),
                    largestBytes = json.getLong("largestBytes"),
                    skippedDirs = json.getInt("skippedDirs"),
                    sizes = sizes.keys().asSequence().associateTo(HashMap()) { it.toLong() to sizes.getInt(it) }
                ),
                modelAttempts = json.optInt("modelAttempts")
            )
        }.getOrNull()
    }

    val done: Boolean get() = pending.isEmpty()
    val files: Int get() = acc.files
    val skippedDirs: Int get() = acc.skippedDirs

    /**
     * Lanjutkan penelusuran. Berhenti di antara folder begitu [softStop] true. Folder yang sedang dibaca
     * saat [hardStop] true dibatalkan dan diulang paling awal di giliran berikutnya, saat jatah waktunya
     * masih utuh; folder yang dua kali tidak selesai dilewati supaya penelusuran tetap tuntas.
     */
    fun step(softStop: () -> Boolean, hardStop: () -> Boolean = { false }) {
        while (pending.isNotEmpty() && !softStop()) {
            val dir = pending.removeFirst()
            if (dir in excluded) continue
            val delta = Totals()
            val subDirs = ArrayList<String>()
            val finished = readDir(dir, delta, subDirs, hardStop)
            if (finished) {
                acc.merge(delta)
                pending.addAll(subDirs)
                attempts.remove(dir)
            } else {
                val tried = (attempts[dir] ?: 0) + 1
                if (tried >= MAX_DIR_ATTEMPTS) {
                    attempts.remove(dir)
                    acc.skippedDirs++
                } else {
                    attempts[dir] = tried
                    pending.addFirst(dir)
                }
                return
            }
        }
    }

    /** @return false kalau terpotong [hardStop] sebelum folder ini habis dibaca */
    private fun readDir(dir: String, delta: Totals, subDirs: MutableList<String>, hardStop: () -> Boolean): Boolean {
        val stream = try {
            Files.newDirectoryStream(File(dir).toPath())
        } catch (e: Exception) {
            return true // tidak terbaca: dianggap kosong, sama seperti index
        }
        stream.use { entries ->
            var seen = 0
            for (entry in entries) {
                if (++seen % 64 == 0 && hardStop()) return false
                val attrs = try {
                    Files.readAttributes(entry, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
                } catch (e: Exception) {
                    continue
                }
                when {
                    attrs.isDirectory -> subDirs.add(entry.toString())
                    attrs.isRegularFile -> delta.add(entry.fileName.toString(), attrs.size())
                }
            }
        }
        return true
    }

    fun facts(totalSpace: Long, freeSpace: Long): StorageFacts? {
        if (!done || acc.files == 0) return null
        val groups = acc.sizes.filterValues { it > 1 }
        return StorageFacts(
            totalSpace = totalSpace,
            freeSpace = freeSpace,
            junkBytes = acc.junkBytes,
            junkCount = acc.junkCount,
            duplicateGroups = groups.size,
            duplicateBytes = groups.entries.sumOf { it.key * (it.value - 1) },
            largeCount = acc.largeCount,
            largeBytes = acc.largeBytes,
            largestName = acc.largestName,
            largestBytes = acc.largestBytes
        )
    }

    fun toJson(): String = JSONObject()
        .put("root", root)
        .put("excluded", JSONArray(excluded.toList()))
        .put("startedAt", startedAt)
        .put("pending", JSONArray(pending.toList()))
        .put("attempts", JSONObject().apply { attempts.forEach { (dir, n) -> put(dir, n) } })
        .put("files", acc.files)
        .put("junkBytes", acc.junkBytes)
        .put("junkCount", acc.junkCount)
        .put("largeCount", acc.largeCount)
        .put("largeBytes", acc.largeBytes)
        .put("largestName", acc.largestName)
        .put("largestBytes", acc.largestBytes)
        .put("skippedDirs", acc.skippedDirs)
        .put("sizes", JSONObject().apply { acc.sizes.forEach { (size, n) -> put(size.toString(), n) } })
        .put("modelAttempts", modelAttempts)
        .toString()
}
