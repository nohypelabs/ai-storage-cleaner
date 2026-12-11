package com.aicleaner.index

import android.util.Log
import com.aicleaner.scanner.FileCategory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class IndexedFile(
    val path: String,
    val parent: String,
    val name: String,
    val ext: String,
    val size: Long,
    val mtime: Long,
    val category: FileCategory
)

/** Sampai mana penelusuran berjalan: jumlah file yang sudah dicatat dan folder teratas yang sedang dibaca. */
data class ScanProgress(val files: Int = 0, val folder: String = "")

data class FolderStat(val path: String, val size: Long, val fileCount: Int)

data class FindQuery(
    val dir: String,
    val nameGlob: String? = null,
    val minSize: Long = 0,
    val maxDepth: Int? = null,
    val category: FileCategory? = null,
    val olderThanDays: Int? = null
)

data class FindResult(val files: List<IndexedFile>, val totalCount: Int, val totalSize: Long)

/**
 * In-memory index of shared storage, built with one filesystem walk.
 * Tools query this instead of spawning find/du for every question.
 *
 * @param root        real directory to walk
 * @param displayRoot path prefix reported to callers (same as root on device)
 * @param excluded    paths relative to root that are skipped (unreadable app-private dirs)
 */
class StorageIndex(
    private val root: File,
    private val displayRoot: String = root.path,
    private val excluded: Set<String> = setOf("Android/data", "Android/obb"),
    private val maxAgeMs: Long = 5 * 60 * 1000L,
    private val hardMaxAgeMs: Long = 30 * 60 * 1000L,
    private val clock: () -> Long = System::currentTimeMillis,
    private val refreshScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
) {
    companion object {
        private const val PERF_TAG = "AgentPerf"
        private const val PROGRESS_STEP = 200
    }

    private val _progress = MutableStateFlow(ScanProgress())

    /** Kemajuan penelusuran yang sedang berjalan, untuk ditampilkan selagi layar menunggu. */
    val progress: StateFlow<ScanProgress> = _progress

    private val mutex = Mutex()
    @Volatile private var current: IndexSnapshot? = null
    @Volatile private var dirty = true
    @Volatile internal var refreshJob: Job? = null

    /** Mark the index stale, e.g. after files were deleted or moved. */
    fun invalidate() {
        dirty = true
    }

    /**
     * Current snapshot. Callers only wait for a walk when there is no usable snapshot:
     * none yet, invalidated, or older than [hardMaxAgeMs]. One older than [maxAgeMs] is
     * returned immediately and refreshed in the background.
     */
    suspend fun snapshot(): IndexSnapshot {
        val existing = current
        if (existing != null && !dirty) {
            val age = clock() - existing.builtAt
            if (age < maxAgeMs) return existing
            if (age < hardMaxAgeMs) {
                refreshInBackground()
                return existing
            }
        }
        val reason = when {
            existing == null -> "missing"
            dirty -> "invalidated"
            else -> "too_old"
        }
        return rebuild(existing, reason)
    }

    private suspend fun rebuild(seen: IndexSnapshot?, reason: String): IndexSnapshot = mutex.withLock {
        // Pemanggil lain sudah membangun ulang selagi kita menunggu kunci
        current?.let { if (it !== seen && !dirty) return@withLock it }
        dirty = false
        logRebuild(reason)
        // Ringkasan ikut dihitung di sini supaya pemanggil pertama tidak menanggungnya
        val fresh = withContext(Dispatchers.IO) { build().also { it.summaryText() } }
        current = fresh
        // Root tidak terbaca (izin belum diberi): jangan simpan hasil kosong sebagai kebenaran
        if (!fresh.rootReadable) dirty = true
        fresh
    }

    private fun logRebuild(reason: String) {
        try {
            Log.i(PERF_TAG, "index_rebuild reason=$reason")
        } catch (_: Throwable) {
            // android.util.Log tidak tersedia di unit test JVM
        }
    }

    private fun refreshInBackground() {
        if (refreshJob?.isActive == true) return
        val seen = current
        refreshJob = refreshScope.launch { runCatching { rebuild(seen, "background_refresh") } }
    }

    internal fun build(): IndexSnapshot {
        val started = System.nanoTime()
        val rootPath = root.toPath()
        val skip = excluded.map { rootPath.resolve(it) }.toSet()
        val files = ArrayList<IndexedFile>()
        val dirs = ArrayList<String>()
        var unreadable = 0
        var folder = ""
        _progress.value = ScanProgress()

        fun display(p: Path): String {
            val rel = rootPath.relativize(p).toString()
            return if (rel.isEmpty()) displayRoot else "$displayRoot/$rel"
        }

        val rootReadable = root.isDirectory && root.listFiles() != null
        if (rootReadable) {
            Files.walkFileTree(rootPath, object : SimpleFileVisitor<Path>() {
                override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                    if (dir in skip) return FileVisitResult.SKIP_SUBTREE
                    dirs.add(display(dir))
                    if (dir.parent == rootPath) {
                        folder = dir.fileName.toString()
                        _progress.value = ScanProgress(files.size, folder)
                    }
                    return FileVisitResult.CONTINUE
                }

                override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                    if (attrs.isRegularFile) {
                        val name = file.fileName.toString()
                        val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
                        files.add(
                            IndexedFile(
                                path = display(file),
                                parent = display(file.parent),
                                name = name,
                                ext = ext,
                                size = attrs.size(),
                                mtime = attrs.lastModifiedTime().toMillis(),
                                category = FileCategory.fromExtension(ext)
                            )
                        )
                        if (files.size % PROGRESS_STEP == 0) _progress.value = ScanProgress(files.size, folder)
                    }
                    return FileVisitResult.CONTINUE
                }

                override fun visitFileFailed(file: Path, exc: IOException): FileVisitResult {
                    unreadable++
                    return FileVisitResult.CONTINUE
                }
            })
        }

        val buildMs = (System.nanoTime() - started) / 1_000_000
        try {
            Log.i(PERF_TAG, "index files=${files.size} dirs=${dirs.size} unreadable=$unreadable ms=$buildMs")
        } catch (_: Throwable) {
            // android.util.Log tidak tersedia di unit test JVM
        }

        return IndexSnapshot(
            root = displayRoot,
            files = files.sortedByDescending { it.size },
            dirs = dirs,
            builtAt = clock(),
            buildMs = buildMs,
            unreadable = unreadable,
            excluded = excluded.map { "$displayRoot/$it" },
            rootReadable = rootReadable,
            totalSpace = root.totalSpace,
            freeSpace = root.usableSpace
        )
    }
}

/** Immutable result of one walk. [files] is sorted largest first. */
class IndexSnapshot(
    val root: String,
    val files: List<IndexedFile>,
    val dirs: List<String>,
    val builtAt: Long,
    val buildMs: Long,
    val unreadable: Int,
    val excluded: List<String>,
    val rootReadable: Boolean,
    val totalSpace: Long,
    val freeSpace: Long
) {
    val totalSize: Long = files.sumOf { it.size }

    /** Recursive size and file count of every directory that contains files. */
    private val folderStats: Map<String, FolderStat> by lazy {
        val sizes = HashMap<String, LongArray>()
        for (f in files) {
            var dir = f.parent
            while (true) {
                val acc = sizes.getOrPut(dir) { LongArray(2) }
                acc[0] += f.size
                acc[1]++
                if (dir == root || dir.length <= root.length) break
                dir = dir.substringBeforeLast('/')
            }
        }
        sizes.mapValues { (path, acc) -> FolderStat(path, acc[0], acc[1].toInt()) }
    }

    private val dirSet: Set<String> by lazy { dirs.toHashSet() }

    fun isDirectory(path: String): Boolean = path in dirSet

    fun folderStat(path: String): FolderStat = folderStats[path] ?: FolderStat(path, 0, 0)

    /** Direct subfolders of [dir], largest first (empty folders included). */
    fun childFolders(dir: String): List<FolderStat> {
        val prefix = "$dir/"
        return dirs.asSequence()
            .filter { it.startsWith(prefix) && it.indexOf('/', prefix.length) == -1 }
            .map { folderStat(it) }
            .sortedByDescending { it.size }
            .toList()
    }

    /** Files directly inside [dir], largest first. */
    fun filesIn(dir: String): List<IndexedFile> = files.filter { it.parent == dir }

    fun byCategory(): List<Triple<FileCategory, Long, Int>> =
        files.groupBy { it.category }
            .map { (cat, list) -> Triple(cat, list.sumOf { it.size }, list.size) }
            .sortedByDescending { it.second }

    fun byExtension(limit: Int): List<Triple<String, Long, Int>> =
        files.groupBy { it.ext.ifEmpty { "(no extension)" } }
            .map { (ext, list) -> Triple(ext, list.sumOf { it.size }, list.size) }
            .sortedByDescending { it.second }
            .take(limit)

    /** Matching files, largest first. Counts and sizes cover every match, not just the first [limit]. */
    fun find(query: FindQuery, limit: Int = 50): FindResult {
        val prefix = "${query.dir}/"
        val baseDepth = query.dir.count { it == '/' }
        val nameRegex = query.nameGlob?.takeIf { it.isNotBlank() }?.let(::globToRegex)
        val cutoff = query.olderThanDays?.let { builtAt - it * 24L * 60 * 60 * 1000 }

        var count = 0
        var size = 0L
        val shown = ArrayList<IndexedFile>()
        for (f in files) {
            if (f.size < query.minSize) break // sorted largest first
            if (!f.path.startsWith(prefix)) continue
            if (query.maxDepth != null && f.path.count { it == '/' } - baseDepth > query.maxDepth) continue
            if (query.category != null && f.category != query.category) continue
            if (cutoff != null && f.mtime >= cutoff) continue
            if (nameRegex != null && !nameRegex.matches(f.name)) continue
            count++
            size += f.size
            if (shown.size < limit) shown.add(f)
        }
        return FindResult(shown, count, size)
    }

    /** Directories whose name matches [nameGlob] under [dir], largest first. */
    fun findFolders(dir: String, nameGlob: String?, limit: Int = 50): List<FolderStat> {
        val prefix = "$dir/"
        val nameRegex = nameGlob?.takeIf { it.isNotBlank() }?.let(::globToRegex)
        return dirs.asSequence()
            .filter { it.startsWith(prefix) }
            .filter { nameRegex == null || nameRegex.matches(it.substringAfterLast('/')) }
            .map { folderStat(it) }
            .sortedByDescending { it.size }
            .take(limit)
            .toList()
    }

    /**
     * Groups of files larger than [minSize] that share the exact same byte size.
     * A strong hint for duplicates, but content is NOT compared.
     */
    fun sameSizeGroups(minSize: Long = 1024 * 1024L): List<List<IndexedFile>> =
        files.asSequence()
            .takeWhile { it.size >= minSize }
            .groupBy { it.size }
            .values
            .filter { it.size > 1 }
            .sortedByDescending { it[0].size * (it.size - 1) }

    /** Compact overview handed to the model so a scan needs no further tool calls. */
    fun summaryText(now: Long = builtAt): String {
        if (!rootReadable) {
            return "Storage index unavailable: $root is not readable (storage permission missing?)."
        }
        val ageSec = ((now - builtAt) / 1000).coerceAtLeast(0)
        return "=== Storage (indexed ${files.size} files in $buildMs ms, ${ageSec}s ago) ===\n$summaryBody"
    }

    /** Everything in the summary except the age line; computed once per snapshot. */
    private val summaryBody: String by lazy {
        val used = totalSpace - freeSpace
        val sb = StringBuilder()

        if (totalSpace > 0) {
            sb.appendLine("Total ${humanBytes(totalSpace)}, used ${humanBytes(used)} (${used * 100 / totalSpace}%), free ${humanBytes(freeSpace)}")
            sb.appendLine("User files this app can see: ${humanBytes(totalSize)}")
            sb.appendLine("Rest of used space (installed apps, system, app-private data): ${humanBytes((used - totalSize).coerceAtLeast(0))} — cannot be cleaned by this app")
        } else {
            sb.appendLine("User files this app can see: ${humanBytes(totalSize)}")
        }
        if (unreadable > 0) sb.appendLine("Unreadable entries skipped: $unreadable")

        sb.appendLine().appendLine("=== By category ===")
        byCategory().forEach { (cat, size, count) ->
            sb.appendLine("${humanBytes(size)}\t${cat.displayName}\t$count files")
        }

        sb.appendLine().appendLine("=== Top folders (recursive size) ===")
        childFolders(root).take(12).forEach { top ->
            sb.appendLine("${humanBytes(top.size)}\t${top.path}\t${top.fileCount} files")
            if (top.size >= totalSize / 20) {
                childFolders(top.path).take(3).filter { it.size > 0 }.forEach { sub ->
                    sb.appendLine("    ${humanBytes(sub.size)}\t${sub.path}\t${sub.fileCount} files")
                }
            }
        }

        sb.appendLine().appendLine("=== Largest files ===")
        files.take(15).forEach { sb.appendLine(fileLine(it)) }

        sb.appendLine().appendLine("=== Top file types by size ===")
        byExtension(10).forEach { (ext, size, count) ->
            sb.appendLine("${humanBytes(size)}\t.$ext\t$count files")
        }

        sb.appendLine().appendLine("=== Cleanup candidates ===")
        val apks = files.filter { it.category == FileCategory.APK_FILES }
        val trash = files.filter { it.category == FileCategory.TRASH }
        val oldDownloads = find(FindQuery(dir = "$root/Download", olderThanDays = 90), limit = 0)
        val sameSize = sameSizeGroups()
        val sameSizeWaste = sameSize.sumOf { it[0].size * (it.size - 1) }
        sb.appendLine("APK installers: ${apks.size} files, ${humanBytes(apks.sumOf { it.size })}")
        sb.appendLine("Temp/log/cache files: ${trash.size} files, ${humanBytes(trash.sumOf { it.size })}")
        sb.appendLine("Download files older than 90 days: ${oldDownloads.totalCount} files, ${humanBytes(oldDownloads.totalSize)}")
        sb.appendLine("Possible duplicates (same exact size, content NOT verified): ${sameSize.size} groups, up to ${humanBytes(sameSizeWaste)} reclaimable")
        sameSize.take(5).forEach { group ->
            sb.appendLine("    ${humanBytes(group[0].size)} x${group.size}: ${group.joinToString(" | ") { it.path }}")
        }

        sb.toString().trimEnd()
    }
}

fun fileLine(f: IndexedFile): String =
    "${humanBytes(f.size)}\t${SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(f.mtime))}\t${f.path}"

fun humanBytes(bytes: Long): String = when {
    bytes >= 1L shl 30 -> String.format(Locale.US, "%.1fG", bytes / (1L shl 30).toDouble())
    bytes >= 1L shl 20 -> String.format(Locale.US, "%.0fM", bytes / (1L shl 20).toDouble())
    bytes >= 1L shl 10 -> String.format(Locale.US, "%.0fK", bytes / (1L shl 10).toDouble())
    else -> "${bytes}B"
}

/** Parse sizes like "10M", "1G", "500k"; a bare number means bytes. Returns null when malformed. */
fun parseSize(text: String): Long? {
    val match = Regex("""(\d+)\s*([kKmMgG]?)[bB]?""").matchEntire(text.trim()) ?: return null
    val number = match.groupValues[1].toLongOrNull() ?: return null
    return when (match.groupValues[2].lowercase(Locale.ROOT)) {
        "k" -> number shl 10
        "m" -> number shl 20
        "g" -> number shl 30
        else -> number
    }
}

private fun globToRegex(glob: String): Regex {
    val sb = StringBuilder()
    for (c in glob) {
        when (c) {
            '*' -> sb.append(".*")
            '?' -> sb.append('.')
            else -> sb.append(Regex.escape(c.toString()))
        }
    }
    return Regex(sb.toString(), RegexOption.IGNORE_CASE)
}
