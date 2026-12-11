package com.aicleaner.ai

/** Jawaban asisten yang sudah dipisah dari blok pilihan lanjutannya. */
data class ReplyWithFollowUps(val text: String, val followUps: List<String>)

private const val MAX_FOLLOW_UPS = 3
private const val MAX_FOLLOW_UP_CHARS = 60
private val OpenTag = Regex("<saran>", RegexOption.IGNORE_CASE)
private val CloseTag = Regex("</saran>", RegexOption.IGNORE_CASE)
private val Bullet = Regex("^([-*•]|\\d+[.)])\\s*")

/**
 * Asisten menutup jawabannya dengan blok `<saran>` berisi satu pilihan per baris. Blok itu dipotong
 * dari teks yang tampil dan dijadikan tombol. Jawaban tanpa blok dikembalikan apa adanya.
 */
fun splitFollowUps(reply: String): ReplyWithFollowUps {
    val open = OpenTag.findAll(reply).lastOrNull() ?: return ReplyWithFollowUps(reply.trim(), emptyList())
    val block = reply.substring(open.range.last + 1)
    val body = CloseTag.find(block)?.let { block.substring(0, it.range.first) } ?: block
    val followUps = body.lineSequence()
        .map { it.trim().replace(Bullet, "").trim('"', '\'', ' ') }
        .filter { it.isNotEmpty() && it.length <= MAX_FOLLOW_UP_CHARS }
        .distinct()
        .take(MAX_FOLLOW_UPS)
        .toList()
    return ReplyWithFollowUps(reply.substring(0, open.range.first).trim(), followUps)
}
