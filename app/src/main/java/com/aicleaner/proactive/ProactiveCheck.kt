package com.aicleaner.proactive

import com.aicleaner.index.IndexSnapshot
import com.aicleaner.scanner.FileCategory
import com.aicleaner.scanner.formatSize

/** Seberapa sering Dora memeriksa penyimpanan dan menyapa duluan. */
enum class ReminderInterval(val key: String, val label: String, val hours: Long) {
    OFF("off", "Mati", 0),
    SIX_HOURS("6h", "Tiap 6 jam", 6),
    DAILY("daily", "Tiap hari", 24),
    THREE_DAYS("3d", "Tiap 3 hari", 72),
    WEEKLY("weekly", "Tiap minggu", 168);

    companion object {
        val Default = DAILY
        fun fromKey(key: String?): ReminderInterval = entries.firstOrNull { it.key == key } ?: Default
    }
}

enum class NudgeTopic(val key: String) {
    LOW_SPACE("low_space"),
    JUNK("junk"),
    DUPLICATES("duplicates"),
    LARGE_FILES("large_files");

    companion object {
        fun fromKey(key: String?): NudgeTopic? = entries.firstOrNull { it.key == key }
    }
}

/** Angka-angka penyimpanan yang jadi dasar pengingat. Semuanya dihitung dari index, tanpa membaca isi file. */
data class StorageFacts(
    val totalSpace: Long,
    val freeSpace: Long,
    val junkBytes: Long,
    val junkCount: Int,
    /** Grup file berukuran persis sama; petunjuk kuat duplikat, isinya belum dibandingkan. */
    val duplicateGroups: Int,
    val duplicateBytes: Long,
    val largeCount: Int,
    val largeBytes: Long,
    val largestName: String = "",
    val largestBytes: Long = 0
)

/** Pengingat yang siap ditampilkan: [text] dari template, bisa diganti kalimat buatan model. */
data class Nudge(
    val topic: NudgeTopic,
    /** Ukuran masalahnya (byte), dipakai untuk memutuskan apakah topik yang sama layak diulang. */
    val amount: Long,
    val title: String,
    val text: String,
    val followUps: List<String>
)

/** Pengingat terakhir yang sudah dikirim. */
data class LastNudge(val topic: NudgeTopic, val amount: Long)

object ProactiveCheck {
    const val LARGE_FILE_BYTES = 500L * 1024 * 1024
    const val MIN_JUNK_BYTES = 100L * 1024 * 1024
    const val MIN_DUPLICATE_BYTES = 100L * 1024 * 1024
    const val MIN_LARGE_BYTES = 1024L * 1024 * 1024
    const val LOW_SPACE_FRACTION = 0.10

    /** Topik yang sama baru diulang kalau masalahnya sudah membesar sebanyak ini. */
    const val REPEAT_GROWTH = 1.2

    fun factsOf(snapshot: IndexSnapshot): StorageFacts? {
        if (!snapshot.rootReadable || snapshot.files.isEmpty()) return null
        val junk = snapshot.files.filter {
            it.category == FileCategory.TRASH || it.category == FileCategory.APK_FILES
        }
        val groups = snapshot.sameSizeGroups()
        val large = snapshot.files.takeWhile { it.size >= LARGE_FILE_BYTES }
        return StorageFacts(
            totalSpace = snapshot.totalSpace,
            freeSpace = snapshot.freeSpace,
            junkBytes = junk.sumOf { it.size },
            junkCount = junk.size,
            duplicateGroups = groups.size,
            duplicateBytes = groups.sumOf { it[0].size * (it.size - 1) },
            largeCount = large.size,
            largeBytes = large.sumOf { it.size },
            largestName = large.firstOrNull()?.name.orEmpty(),
            largestBytes = large.firstOrNull()?.size ?: 0
        )
    }

    /**
     * Pilih satu hal yang paling layak diingatkan, atau null kalau penyimpanan baik-baik saja atau
     * hal yang sama baru saja diingatkan dan belum bertambah parah.
     */
    fun pick(facts: StorageFacts, last: LastNudge? = null): Nudge? =
        candidates(facts).firstOrNull { nudge ->
            last == null || nudge.topic != last.topic || worsened(nudge, last)
        }

    private fun worsened(nudge: Nudge, last: LastNudge): Boolean =
        // Ruang kosong: makin kecil makin parah. Sisanya: makin besar makin parah.
        if (nudge.topic == NudgeTopic.LOW_SPACE) nudge.amount * REPEAT_GROWTH <= last.amount
        else nudge.amount >= last.amount * REPEAT_GROWTH

    /** Semua hal yang melewati ambang, paling mendesak dulu. */
    fun candidates(facts: StorageFacts): List<Nudge> {
        val found = mutableListOf<Nudge>()
        val lowSpace = facts.totalSpace > 0 && facts.freeSpace < facts.totalSpace * LOW_SPACE_FRACTION
        if (lowSpace) {
            found += Nudge(
                topic = NudgeTopic.LOW_SPACE,
                amount = facts.freeSpace,
                title = "Penyimpanan hampir penuh",
                text = "Penyimpanan HP lo tinggal ${formatSize(facts.freeSpace)} dari " +
                    "${formatSize(facts.totalSpace)}. Mau gw cariin yang paling makan tempat?",
                followUps = listOf("Cari file paling gede", "Cari file sampah", "Scan HP gw")
            )
        }
        val rest = mutableListOf<Nudge>()
        if (facts.junkBytes >= MIN_JUNK_BYTES) {
            rest += Nudge(
                topic = NudgeTopic.JUNK,
                amount = facts.junkBytes,
                title = "Sampah mulai numpuk",
                text = "Sampah di HP lo udah numpuk ${formatSize(facts.junkBytes)} " +
                    "(${facts.junkCount} file). Mau gw beresin sekarang?",
                followUps = listOf(
                    "Bersihin ${formatSize(facts.junkBytes)} file sampah",
                    "Liat dulu file sampahnya",
                    "Nanti aja"
                )
            )
        }
        if (facts.duplicateBytes >= MIN_DUPLICATE_BYTES && facts.duplicateGroups > 0) {
            rest += Nudge(
                topic = NudgeTopic.DUPLICATES,
                amount = facts.duplicateBytes,
                title = "Ada file yang kayaknya dobel",
                text = "Gw nemu ${facts.duplicateGroups} grup file berukuran sama persis, kemungkinan " +
                    "duplikat. Kalau bener dobel, bisa hemat sekitar ${formatSize(facts.duplicateBytes)}. " +
                    "Mau gw cek satu-satu?",
                followUps = listOf("Cek file duplikat", "Cari foto duplikat", "Nanti aja")
            )
        }
        if (facts.largeBytes >= MIN_LARGE_BYTES && facts.largeCount > 0) {
            rest += Nudge(
                topic = NudgeTopic.LARGE_FILES,
                amount = facts.largeBytes,
                title = "Ada file gede banget",
                text = "Ada ${facts.largeCount} file di atas 500 MB, totalnya ${formatSize(facts.largeBytes)}. " +
                    "Yang paling gede ${facts.largestName} (${formatSize(facts.largestBytes)}). " +
                    "Mau gw tunjukin daftarnya?",
                followUps = listOf("Tunjukin file paling gede", "Cari video paling gede", "Nanti aja")
            )
        }
        // Di antara yang tidak mendesak, yang paling banyak membebaskan ruang duluan
        return found + rest.sortedByDescending { it.amount }
    }

    /** Fakta ringkas untuk model; hanya angka agregat dan satu nama file, tanpa path. */
    fun factsForModel(facts: StorageFacts, nudge: Nudge): String = buildString {
        appendLine("Topik pengingat: ${nudge.topic.key}")
        appendLine("Total penyimpanan: ${formatSize(facts.totalSpace)}, kosong: ${formatSize(facts.freeSpace)}")
        appendLine("File sampah (cache, temp, APK): ${facts.junkCount} file, ${formatSize(facts.junkBytes)}")
        appendLine(
            "Grup file berukuran sama persis (kemungkinan duplikat, isi belum dibandingkan): " +
                "${facts.duplicateGroups} grup, potensi hemat ${formatSize(facts.duplicateBytes)}"
        )
        append("File di atas 500 MB: ${facts.largeCount} file, total ${formatSize(facts.largeBytes)}")
        if (facts.largestName.isNotBlank()) {
            append(", terbesar ${facts.largestName} (${formatSize(facts.largestBytes)})")
        }
    }

    const val SYSTEM_PROMPT =
        "Lo Dora, asisten bersih-bersih HP di aplikasi Beresin. Lo menyapa user duluan karena ada hal di " +
            "penyimpanan yang perlu diperhatikan. Tulis SATU pesan singkat, maksimal 2 kalimat, bahasa " +
            "Indonesia santai (gw/lo), tentang topik pengingat yang diberikan. Pakai hanya angka dari fakta, " +
            "jangan mengarang. Untuk duplikat, bilang 'kemungkinan' karena isi file belum dibandingkan. " +
            "Jangan bilang sudah menghapus apa pun. Tutup dengan tawaran bantuan. Tanpa markdown, tanpa " +
            "daftar, tanpa emoji."

    /** Kalimat dari model dipakai hanya kalau wajar; selain itu template yang dipakai. */
    fun acceptModelText(raw: String?): String? {
        val text = raw.orEmpty().trim().trim('"').replace(Regex("\\s+"), " ")
        return text.takeIf { it.length in 20..400 && !it.contains("```") && !it.contains("**") }
    }
}
