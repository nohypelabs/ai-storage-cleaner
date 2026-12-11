package com.aicleaner.proactive

import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject

/** Pengingat yang sudah disusun di latar dan menunggu ditampilkan di chat. */
data class PendingNudge(
    val topic: NudgeTopic,
    val title: String,
    val text: String,
    val followUps: List<String>,
    val createdAt: Long
)

/** Jadwal pengingat, pengingat yang menunggu, dan pengingat terakhir yang dikirim. */
class NudgeStore(private val prefs: SharedPreferences) {

    companion object {
        private const val KEY_INTERVAL = "nudge_interval"
        private const val KEY_PENDING = "nudge_pending"
        private const val KEY_SENT_PREFIX = "nudge_sent_"
        private const val KEY_PERMISSION_ASKED = "nudge_permission_asked"

        private val _arrivals = MutableStateFlow(0)

        /** Naik tiap pengingat baru tersimpan, supaya chat yang sedang terbuka langsung menampilkannya. */
        val arrivals: StateFlow<Int> = _arrivals
    }

    var interval: ReminderInterval
        get() = ReminderInterval.fromKey(prefs.getString(KEY_INTERVAL, null))
        set(value) = prefs.edit().putString(KEY_INTERVAL, value.key).apply()

    /** Izin notifikasi cukup ditanyakan sekali; setelah itu lewat pengaturan. */
    var permissionAsked: Boolean
        get() = prefs.getBoolean(KEY_PERMISSION_ASKED, false)
        set(value) = prefs.edit().putBoolean(KEY_PERMISSION_ASKED, value).apply()

    /** Ukuran masalah saat tiap topik terakhir diingatkan; topik yang belum pernah tidak ada di sini. */
    fun sent(): List<LastNudge> = NudgeTopic.entries.mapNotNull { topic ->
        val key = KEY_SENT_PREFIX + topic.key
        if (prefs.contains(key)) LastNudge(topic, prefs.getLong(key, 0)) else null
    }

    fun pending(): PendingNudge? {
        val raw = prefs.getString(KEY_PENDING, null).orEmpty()
        if (raw.isBlank()) return null
        return runCatching {
            val json = JSONObject(raw)
            val followUps = json.optJSONArray("followUps") ?: JSONArray()
            PendingNudge(
                topic = NudgeTopic.fromKey(json.optString("topic")) ?: return null,
                title = json.optString("title"),
                text = json.getString("text"),
                followUps = List(followUps.length()) { followUps.getString(it) },
                createdAt = json.optLong("createdAt")
            )
        }.getOrNull()
    }

    /** Simpan pengingat baru dan catat ukuran masalahnya untuk topik itu. */
    fun savePending(nudge: Nudge, text: String, now: Long) {
        val json = JSONObject()
            .put("topic", nudge.topic.key)
            .put("title", nudge.title)
            .put("text", text)
            .put("followUps", JSONArray(nudge.followUps))
            .put("createdAt", now)
        // commit: pekerja latar bisa dimatikan begitu selesai, sebelum apply sempat menulis
        prefs.edit()
            .putString(KEY_PENDING, json.toString())
            .putLong(KEY_SENT_PREFIX + nudge.topic.key, nudge.amount)
            .commit()
        _arrivals.update { it + 1 }
    }

    /** Ganti kalimat pengingat yang masih menunggu; false kalau sudah dibaca atau sudah diganti yang lain. */
    fun replacePendingText(createdAt: Long, text: String): Boolean {
        val raw = prefs.getString(KEY_PENDING, null).orEmpty()
        val json = runCatching { JSONObject(raw) }.getOrNull() ?: return false
        if (json.optLong("createdAt") != createdAt) return false
        return prefs.edit().putString(KEY_PENDING, json.put("text", text).toString()).commit()
    }

    fun clearPending() {
        prefs.edit().remove(KEY_PENDING).apply()
    }
}
