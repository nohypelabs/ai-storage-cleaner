package com.aicleaner.tools

import com.aicleaner.engine.ShellEngine
import com.aicleaner.index.FindQuery
import com.aicleaner.index.StorageIndex
import com.aicleaner.index.fileLine
import com.aicleaner.index.humanBytes
import com.aicleaner.index.parseSize
import com.aicleaner.scanner.FileCategory
import org.json.JSONObject
import java.nio.file.Paths

/**
 * Validate that a path is under shared storage and normalize it before shell use.
 */
private const val SHARED_STORAGE_ROOT = "/storage/emulated/0"

private fun normalizeSharedStoragePath(path: String): String {
    val trimmed = path.trim()
    require(trimmed.isNotBlank()) { "Path is required" }
    require(trimmed.startsWith("/")) { "Access denied: path must be absolute" }
    require(!trimmed.any { it == '\u0000' || it == '\n' || it == '\r' }) {
        "Access denied: path contains unsafe characters"
    }

    val normalized = Paths.get(trimmed).normalize().toString()
    val isSharedStorage =
        normalized == "/sdcard" ||
        normalized.startsWith("/sdcard/") ||
        normalized == "/storage/emulated/0" ||
        normalized.startsWith("/storage/emulated/0/")

    require(isSharedStorage) {
        "Access denied: path must be under /sdcard or /storage/emulated/0"
    }

    val protectedAndroidDir =
        normalized == "/sdcard/Android" ||
        normalized.startsWith("/sdcard/Android/") ||
        normalized == "/storage/emulated/0/Android" ||
        normalized.startsWith("/storage/emulated/0/Android/")

    require(!protectedAndroidDir) {
        "Access denied: Android app-private directories are protected"
    }

    // /sdcard itu symlink; ls dan find tidak mengikutinya, jadi pakai path aslinya
    return if (normalized == "/sdcard" || normalized.startsWith("/sdcard/")) {
        SHARED_STORAGE_ROOT + normalized.removePrefix("/sdcard")
    } else {
        normalized
    }
}

private fun validateSharedStoragePath(path: String): Result<String> {
    return runCatching { normalizeSharedStoragePath(path) }
}

private fun shellQuote(value: String): String {
    return "'" + value.replace("'", "'\"'\"'") + "'"
}

/**
 * Ukuran tiap isi folder (termasuk yang tersembunyi), terbesar dulu.
 * Android/ dilewati: isinya terproteksi dan menghitungnya makan belasan detik.
 * Pakai KB + sort -rn karena sort di Android (toybox) tidak punya -h.
 */
private fun sizesCommand(dir: String, dirsOnly: Boolean, limit: Int): String {
    val q = shellQuote(dir)
    val dirFilter = if (dirsOnly) "[ -d \"\$f\" ] || continue; " else ""
    return "for f in $q/* $q/.[!.]*; do [ -e \"\$f\" ] || continue; $dirFilter" +
        "[ \"\$f\" = ${shellQuote("$SHARED_STORAGE_ROOT/Android")} ] && continue; " +
        "du -sk \"\$f\" 2>/dev/null; done | sort -rn | head -$limit"
}

private fun formatSizes(duOutput: String): String {
    return duOutput.lines().joinToString("\n") { line ->
        val parts = line.split("\t", limit = 2)
        val kb = parts.firstOrNull()?.trim()?.toLongOrNull()
        if (kb == null || parts.size < 2) line else "${humanSize(kb)}\t${parts[1]}"
    }
}

private fun humanSize(kb: Long): String = when {
    kb >= 1024L * 1024L -> String.format(java.util.Locale.US, "%.1fG", kb / (1024.0 * 1024.0))
    kb >= 1024L -> String.format(java.util.Locale.US, "%.0fM", kb / 1024.0)
    else -> "${kb}K"
}

/** Pecah command di tanda | yang berada di luar tanda kutip. */
private fun splitPipeline(command: String): List<String> {
    val segments = mutableListOf<String>()
    val current = StringBuilder()
    var quote: Char? = null
    for (c in command) {
        when {
            quote != null -> { if (c == quote) quote = null; current.append(c) }
            c == '\'' || c == '"' -> { quote = c; current.append(c) }
            c == '|' -> { segments.add(current.toString()); current.clear() }
            else -> current.append(c)
        }
    }
    segments.add(current.toString())
    return segments.map { it.trim() }
}

// ============================================================
// list_directory
// ============================================================

class ListDirectoryTool(
    private val shell: ShellEngine,
    private val index: StorageIndex? = null
) : Tool(
    name = "list_directory",
    description = "List files and folders in a directory with sizes. Returns file names, sizes, types, and modification dates.",
    parameters = mapOf(
        "path" to ParamDef("string", "Directory path to list (must be under /sdcard)", required = true),
        "max_depth" to ParamDef("integer", "Max depth to scan (default 1, max 3)", required = false)
    )
) {
    override suspend fun execute(args: JSONObject): ToolResult {
        val path = validateSharedStoragePath(args.getString("path"))
            .getOrElse { return ToolResult(false, "", it.message) }

        indexedListing(path)?.let { return ToolResult(true, it) }

        val maxDepth = args.optInt("max_depth", 1).coerceIn(1, 3)
        val quotedPath = shellQuote(path)

        val listing = shell.exec("ls -lah $quotedPath 2>/dev/null")
        val sizes = formatSizes(shell.exec(sizesCommand(path, dirsOnly = maxDepth > 1, limit = 30)))

        val output = """
            |=== Directory: $path ===
            |$listing
            |
            |=== Sizes ===
            |$sizes
        """.trimMargin()

        return ToolResult(true, output)
    }

    /** Listing from the index; null means "fall back to the shell". */
    private suspend fun indexedListing(path: String): String? {
        val snap = runCatching { index?.snapshot() }.getOrNull() ?: return null
        if (!snap.rootReadable || !snap.isDirectory(path)) return null

        val total = snap.folderStat(path)
        val folders = snap.childFolders(path)
        val files = snap.filesIn(path)
        return buildString {
            appendLine("=== Directory: $path ===")
            appendLine("Total ${humanBytes(total.size)} in ${total.fileCount} files (recursive)")
            appendLine()
            appendLine("=== Subfolders (${folders.size}, largest first) ===")
            folders.take(LIST_LIMIT).forEach { appendLine("${humanBytes(it.size)}\t${it.path.substringAfterLast('/')}/\t${it.fileCount} files") }
            if (folders.size > LIST_LIMIT) appendLine("... ${folders.size - LIST_LIMIT} more folders")
            appendLine()
            appendLine("=== Files (${files.size}, ${humanBytes(files.sumOf { it.size })}, largest first) ===")
            files.take(LIST_LIMIT).forEach { appendLine(fileLine(it)) }
            if (files.size > LIST_LIMIT) appendLine("... ${files.size - LIST_LIMIT} more files")
        }.trimEnd()
    }

    private companion object {
        const val LIST_LIMIT = 40
    }
}

// ============================================================
// find_files
// ============================================================

class FindFilesTool(
    private val shell: ShellEngine,
    private val index: StorageIndex? = null
) : Tool(
    name = "find_files",
    description = "Find files matching criteria, largest first, with the total count and size of ALL matches. Can filter by name pattern, size, category, age, file type, and depth.",
    parameters = mapOf(
        "path" to ParamDef("string", "Directory to search in", required = true),
        "name_pattern" to ParamDef("string", "Filename pattern (*.apk, *.log, etc)", required = false),
        "min_size" to ParamDef("string", "Minimum size (e.g., 10M, 1G)", required = false),
        "max_depth" to ParamDef("integer", "Max directory depth (default: unlimited)", required = false),
        "file_type" to ParamDef("string", "File type: f (file) or d (directory)", required = false),
        "category" to ParamDef("string", "Only this category: images, videos, documents, apk, trash, others", required = false),
        "older_than_days" to ParamDef("integer", "Only files last modified more than this many days ago", required = false)
    )
) {
    override suspend fun execute(args: JSONObject): ToolResult {
        val path = validateSharedStoragePath(args.getString("path"))
            .getOrElse { return ToolResult(false, "", it.message) }

        indexedFind(path, args)?.let { return it }

        val cmd = buildString {
            append("find ${shellQuote(path)}")
            args.optInt("max_depth", 3).coerceIn(1, 5).let { append(" -maxdepth $it") }
            args.optString("file_type").let {
                if (it == "f" || it == "d") append(" -type $it")
            }
            args.optString("name_pattern").let {
                if (it.isNotEmpty()) append(" -name ${shellQuote(it)}")
            }
            args.optString("min_size").let {
                if (it.matches(Regex("""\d+[kKmMgG]?"""))) append(" -size +$it")
            }
            append(" 2>/dev/null | head -50")
        }

        val output = shell.exec(cmd)
        val count = output.lines().filter { it.isNotBlank() }.size

        return ToolResult(
            success = true,
            output = "Found $count files:\n$output",
            metadata = mapOf("count" to count)
        )
    }

    /** Search the index; null means "fall back to the shell". */
    private suspend fun indexedFind(path: String, args: JSONObject): ToolResult? {
        val snap = runCatching { index?.snapshot() }.getOrNull() ?: return null
        if (!snap.rootReadable) return null
        val pattern = args.optString("name_pattern").ifBlank { null }

        if (args.optString("file_type") == "d") {
            val folders = snap.findFolders(path, pattern)
            val lines = folders.joinToString("\n") { "${humanBytes(it.size)}\t${it.path}/\t${it.fileCount} files" }
            return ToolResult(true, "Found ${folders.size} folders (largest first):\n$lines", metadata = mapOf("count" to folders.size))
        }

        val minSize = args.optString("min_size").ifBlank { null }?.let {
            parseSize(it) ?: return ToolResult(false, "", "Invalid min_size '$it' (use e.g. 10M, 1G)")
        } ?: 0L
        val category = args.optString("category").ifBlank { null }?.let {
            CATEGORY_NAMES[it.lowercase()]
                ?: return ToolResult(false, "", "Unknown category '$it'. Use: ${CATEGORY_NAMES.keys.joinToString()}")
        }
        val result = snap.find(
            FindQuery(
                dir = path,
                nameGlob = pattern,
                minSize = minSize,
                maxDepth = if (args.has("max_depth")) args.optInt("max_depth").coerceAtLeast(1) else null,
                category = category,
                olderThanDays = if (args.has("older_than_days")) args.optInt("older_than_days").coerceAtLeast(0) else null
            )
        )
        val shown = if (result.totalCount > result.files.size) " (showing the ${result.files.size} largest)" else ""
        val output = buildString {
            appendLine("Found ${result.totalCount} files, total ${humanBytes(result.totalSize)}$shown:")
            result.files.forEach { appendLine(fileLine(it)) }
        }.trimEnd()
        return ToolResult(true, output, metadata = mapOf("count" to result.totalCount))
    }

    private companion object {
        val CATEGORY_NAMES = mapOf(
            "images" to FileCategory.IMAGES,
            "videos" to FileCategory.VIDEOS,
            "documents" to FileCategory.DOCUMENTS,
            "apk" to FileCategory.APK_FILES,
            "trash" to FileCategory.TRASH,
            "others" to FileCategory.OTHERS
        )
    }
}

// ============================================================
// get_file_info
// ============================================================

class GetFileInfoTool(private val shell: ShellEngine) : Tool(
    name = "get_file_info",
    description = "Get detailed info about a file or directory: size, type, permissions, modification date.",
    parameters = mapOf(
        "path" to ParamDef("string", "File or directory path", required = true)
    )
) {
    override suspend fun execute(args: JSONObject): ToolResult {
        val path = validateSharedStoragePath(args.getString("path"))
            .getOrElse { return ToolResult(false, "", it.message) }
        val quotedPath = shellQuote(path)

        val size = shell.exec("du -sh $quotedPath 2>/dev/null").trim()
        val stat = shell.exec("stat $quotedPath 2>/dev/null")
        val type = shell.exec("file $quotedPath 2>/dev/null").trim()

        return ToolResult(true, "Path: $path\nSize: $size\nType: $type\nDetails:\n$stat")
    }
}

// ============================================================
// delete_file
// ============================================================

class DeleteFileTool(private val shell: ShellEngine) : Tool(
    name = "delete_file",
    description = "Delete a file or directory permanently. Use with caution!",
    parameters = mapOf(
        "path" to ParamDef("string", "Path to delete", required = true),
        "recursive" to ParamDef("boolean", "Delete directories recursively (required for dirs)", required = false)
    )
) {
    override suspend fun execute(args: JSONObject): ToolResult {
        val path = validateSharedStoragePath(args.getString("path"))
            .getOrElse { return ToolResult(false, "", it.message) }

        // Safety: don't delete /sdcard itself
        if (path == "/sdcard" || path == "/storage/emulated/0") {
            return ToolResult(false, "", "Cannot delete shared storage root!")
        }

        val quotedPath = shellQuote(path)
        val sizeBefore = shell.exec("du -sh $quotedPath 2>/dev/null").trim()
        val recursive = args.optBoolean("recursive", false)

        val cmd = if (recursive) "rm -rf $quotedPath" else "rm -f $quotedPath"
        val result = shell.exec("$cmd 2>&1; if [ -e $quotedPath ]; then echo __BERESIN_DELETE_FAILED__; fi")

        return if (!result.contains("__BERESIN_DELETE_FAILED__") &&
            !result.contains("ERROR:", ignoreCase = true)
        ) {
            ToolResult(true, "Deleted: $path (freed $sizeBefore)")
        } else {
            ToolResult(false, "", "Failed to delete $path: $result")
        }
    }
}

// ============================================================
// move_file
// ============================================================

class MoveFileTool(private val shell: ShellEngine) : Tool(
    name = "move_file",
    description = "Move or rename a file/directory to a new location.",
    parameters = mapOf(
        "source" to ParamDef("string", "Source path", required = true),
        "destination" to ParamDef("string", "Destination path", required = true)
    )
) {
    override suspend fun execute(args: JSONObject): ToolResult {
        val source = validateSharedStoragePath(args.getString("source"))
            .getOrElse { return ToolResult(false, "", it.message) }
        val destination = validateSharedStoragePath(args.getString("destination"))
            .getOrElse { return ToolResult(false, "", it.message) }

        val quotedSource = shellQuote(source)
        val quotedDestination = shellQuote(destination)

        // Create destination directory if needed
        val destDir = destination.substringBeforeLast("/")
        shell.exec("mkdir -p ${shellQuote(destDir)}")

        val result = shell.exec(
            "mv $quotedSource $quotedDestination 2>&1; " +
                "if [ -e $quotedSource ] || [ ! -e $quotedDestination ]; then echo __BERESIN_MOVE_FAILED__; fi"
        )

        return if (!result.contains("__BERESIN_MOVE_FAILED__") &&
            !result.contains("ERROR:", ignoreCase = true)
        ) {
            ToolResult(true, "Moved: $source → $destination")
        } else {
            ToolResult(false, "", "Failed to move: $result")
        }
    }
}

// ============================================================
// copy_file
// ============================================================

class CopyFileTool(private val shell: ShellEngine) : Tool(
    name = "copy_file",
    description = "Copy a file or directory to a new location.",
    parameters = mapOf(
        "source" to ParamDef("string", "Source path", required = true),
        "destination" to ParamDef("string", "Destination path", required = true),
        "recursive" to ParamDef("boolean", "Copy directories recursively", required = false)
    )
) {
    override suspend fun execute(args: JSONObject): ToolResult {
        val source = validateSharedStoragePath(args.getString("source"))
            .getOrElse { return ToolResult(false, "", it.message) }
        val destination = validateSharedStoragePath(args.getString("destination"))
            .getOrElse { return ToolResult(false, "", it.message) }
        val recursive = args.optBoolean("recursive", false)

        val flag = if (recursive) "-r" else ""
        val result = shell.exec(
            "cp $flag ${shellQuote(source)} ${shellQuote(destination)} 2>&1; " +
                "if [ ! -e ${shellQuote(destination)} ]; then echo __BERESIN_COPY_FAILED__; fi"
        )

        return if (!result.contains("__BERESIN_COPY_FAILED__") &&
            !result.contains("ERROR:", ignoreCase = true)
        ) {
            ToolResult(true, "Copied: $source → $destination")
        } else {
            ToolResult(false, "", "Failed to copy: $result")
        }
    }
}

// ============================================================
// get_storage_summary
// ============================================================

class GetStorageSummaryTool(
    private val shell: ShellEngine,
    private val index: StorageIndex? = null
) : Tool(
    name = "get_storage_summary",
    description = "Get overall storage usage: total, used, free space, categories, top folders, largest files, and cleanup candidates.",
    parameters = emptyMap()
) {
    override suspend fun execute(args: JSONObject): ToolResult {
        val snap = runCatching { index?.snapshot() }.getOrNull()
        if (snap != null && snap.rootReadable) {
            return ToolResult(true, snap.summaryText(System.currentTimeMillis()))
        }

        val df = shell.exec("df -h $SHARED_STORAGE_ROOT 2>/dev/null")
        val topFolders = formatSizes(shell.exec(sizesCommand(SHARED_STORAGE_ROOT, dirsOnly = true, limit = 15)))
        val fileTypes = shell.exec("""
            find $SHARED_STORAGE_ROOT -maxdepth 3 -type f 2>/dev/null |
            sed 's/.*\.//' | sort | uniq -c | sort -rn | head -15
        """.trimIndent())

        return ToolResult(true, """
            |=== Storage Usage ===
            |$df
            |
            |=== Top Folders (by size, Android/ not included) ===
            |$topFolders
            |
            |=== File Types ===
            |$fileTypes
        """.trimMargin())
    }
}

// ============================================================
// execute_shell (read-only whitelist)
// ============================================================

class ExecuteShellTool(private val shell: ShellEngine) : Tool(
    name = "execute_shell",
    description = "Execute a read-only shell command under /sdcard. Only safe commands are allowed (ls, find, du, df, cat, stat, wc, head, tail, grep, sort, etc). Pipes between safe commands are allowed (e.g. find ... | sort | head). No ;, &&, redirects, find -exec/-delete, or sed -i. Note: sort has no -h flag here; use du -sk with sort -rn.",
    parameters = mapOf(
        "command" to ParamDef("string", "Shell command to execute", required = true)
    )
) {
    // Whitelist of safe commands (read-only)
    private val SAFE_COMMANDS = setOf(
        "ls", "find", "du", "df", "cat", "stat", "file",
        "wc", "head", "tail", "grep", "awk", "sed", "sort",
        "uniq", "tree", "md5sum", "sha256sum", "basename",
        "dirname", "realpath", "readlink", "which", "echo",
        "date", "whoami", "id", "uname", "printenv"
    )

    // Opsi yang membuat command "baca saja" jadi bisa mengubah atau menjalankan sesuatu
    private val UNSAFE_ARGS = setOf(
        "-delete", "-exec", "-execdir", "-ok", "-okdir", "-fprint", "-fprintf", "-fls"
    )

    // Dangerous operators that could enable injection
    private val DANGEROUS_OPS = listOf(
        ";", "&", "||", ">", "<", "`", "$(",
        "${"$"}{", "\n", "\r"
    )

    override suspend fun execute(args: JSONObject): ToolResult {
        // /sdcard itu symlink yang tidak diikuti find/ls, jadi pakai path aslinya
        val command = args.getString("command").trim()
            .replace(Regex("/sdcard(?![A-Za-z0-9_.-])"), SHARED_STORAGE_ROOT)

        // Validate: no destructive operators
        for (op in DANGEROUS_OPS) {
            if (command.contains(op)) {
                return ToolResult(false, "", "Command contains unsafe operator: '$op'")
            }
        }

        // Validate: every command in the pipeline must be whitelisted and read-only
        for (segment in splitPipeline(command)) {
            val words = segment.split("\\s+".toRegex())
            val firstWord = words.firstOrNull() ?: ""
            if (firstWord !in SAFE_COMMANDS) {
                return ToolResult(
                    false, "",
                    "Command not allowed: '$firstWord'. Allowed: ${SAFE_COMMANDS.sorted().joinToString()}"
                )
            }
            val unsafeArg = words.firstOrNull { it in UNSAFE_ARGS }
                ?: words.firstOrNull { firstWord == "sed" && (it.startsWith("-i") || it.startsWith("--in-place")) }
                ?: if (firstWord == "awk" && segment.contains("system")) "system()" else null
            if (unsafeArg != null) {
                return ToolResult(false, "", "Option not allowed in read-only mode: '$unsafeArg'")
            }
        }

        // Validate: must operate under /sdcard if path is specified
        if (command.contains("/") && !command.contains("/sdcard") && !command.contains(SHARED_STORAGE_ROOT)) {
            return ToolResult(false, "", "Commands must operate under /sdcard")
        }

        val output = shell.exec("$command 2>&1")
        return ToolResult(true, output)
    }
}
