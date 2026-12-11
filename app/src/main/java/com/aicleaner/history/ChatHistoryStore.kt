package com.aicleaner.history

import com.aicleaner.ai.provider.Message
import com.aicleaner.viewmodel.AgentMessageKind
import com.aicleaner.viewmodel.ChatMessage
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Satu percakapan tersimpan: isi layar chat plus konteks yang dikirim ulang ke model. */
data class ChatSession(
    val id: String,
    val title: String,
    val updatedAt: Long,
    val messages: List<ChatMessage>,
    val conversation: List<Message> = emptyList()
)

data class ChatSessionSummary(
    val id: String,
    val title: String,
    val updatedAt: Long,
    val messageCount: Int
)

/**
 * Riwayat chat di penyimpanan privat app, satu berkas JSON per percakapan.
 * Langkah tool tidak disimpan; yang disimpan hanya teks yang tampil di layar.
 */
class ChatHistoryStore(private val dir: File) {

    fun save(session: ChatSession) {
        if (!isValidId(session.id)) return
        dir.mkdirs()
        val json = JSONObject()
            .put("id", session.id)
            .put("title", session.title)
            .put("updatedAt", session.updatedAt)
            .put("messages", JSONArray().apply {
                session.messages.forEach { msg ->
                    val item = JSONObject().put("timestamp", msg.timestamp)
                    when (msg) {
                        is ChatMessage.User -> item.put("type", "user").put("text", msg.text)
                        is ChatMessage.Agent -> item.put("type", "agent").put("text", msg.text)
                            .put("success", msg.success).put("kind", msg.kind.key)
                        is ChatMessage.System -> item.put("type", "system").put("text", msg.text)
                    }
                    put(item)
                }
            })
            .put("conversation", JSONArray().apply {
                session.conversation.forEach { msg ->
                    if (msg.content != null && (msg.role == "user" || msg.role == "assistant")) {
                        put(JSONObject().put("role", msg.role).put("content", msg.content))
                    }
                }
            })
        // Tulis ke berkas sementara dulu supaya riwayat lama tidak rusak kalau proses mati di tengah
        val tmp = File(dir, "${session.id}.tmp")
        tmp.writeText(json.toString())
        val target = fileFor(session.id)
        if (!tmp.renameTo(target)) {
            target.writeText(json.toString())
            tmp.delete()
        }
        prune()
    }

    /** Terbaru di atas. Berkas rusak dilewati. */
    fun list(): List<ChatSessionSummary> =
        sessionFiles().mapNotNull { file ->
            runCatching {
                val json = JSONObject(file.readText())
                ChatSessionSummary(
                    id = json.getString("id"),
                    title = json.optString("title"),
                    updatedAt = json.optLong("updatedAt"),
                    messageCount = json.optJSONArray("messages")?.length() ?: 0
                )
            }.getOrNull()
        }.sortedByDescending { it.updatedAt }

    fun load(id: String): ChatSession? {
        if (!isValidId(id)) return null
        val file = fileFor(id)
        if (!file.isFile) return null
        return runCatching {
            val json = JSONObject(file.readText())
            val messages = json.getJSONArray("messages").let { array ->
                (0 until array.length()).mapNotNull { i ->
                    val item = array.getJSONObject(i)
                    val text = item.optString("text")
                    val timestamp = item.optLong("timestamp")
                    when (item.optString("type")) {
                        "user" -> ChatMessage.User(text, timestamp)
                        "agent" -> ChatMessage.Agent(
                            text = text,
                            success = item.optBoolean("success", true),
                            timestamp = timestamp,
                            kind = AgentMessageKind.fromKey(item.optString("kind"))
                        )
                        "system" -> ChatMessage.System(text, timestamp)
                        else -> null
                    }
                }
            }
            val conversation = json.optJSONArray("conversation")?.let { array ->
                (0 until array.length()).map { i ->
                    val item = array.getJSONObject(i)
                    Message(role = item.getString("role"), content = item.getString("content"))
                }
            } ?: emptyList()
            ChatSession(
                id = json.getString("id"),
                title = json.optString("title"),
                updatedAt = json.optLong("updatedAt"),
                messages = messages,
                conversation = conversation
            )
        }.getOrNull()
    }

    fun delete(id: String) {
        if (isValidId(id)) fileFor(id).delete()
    }

    private fun prune() {
        val files = sessionFiles()
        if (files.size <= MAX_SESSIONS) return
        files.sortedByDescending { it.lastModified() }.drop(MAX_SESSIONS).forEach { it.delete() }
    }

    private fun sessionFiles(): List<File> =
        dir.listFiles { file -> file.isFile && file.name.endsWith(".json") }?.toList() ?: emptyList()

    private fun fileFor(id: String) = File(dir, "$id.json")

    // id jadi nama berkas, jadi hanya karakter aman yang diterima
    private fun isValidId(id: String) = id.isNotEmpty() && id.all { it.isLetterOrDigit() || it == '-' }

    companion object {
        const val MAX_SESSIONS = 100
    }
}
