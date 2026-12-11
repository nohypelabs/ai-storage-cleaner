package com.aicleaner.proactive

import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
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
        private const val KEY_LAST_TOPIC = "nudge_last_topic"
        private const val KEY_LAST_AMOUNT = "nudge_last_amount"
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

    fun last(): LastNudge? {
        val topic = NudgeTopic.fromKey(prefs.getString(KEY_LAST_TOPIC, null)) ?: return null
        return LastNudge(topic, prefs.getLong(KEY_LAST_AMOUNT, 0))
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

    /** Simpan pengingat baru dan catat sebagai yang terakhir dikirim. */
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
            .putString(KEY_LAST_TOPIC, nudge.topic.key)
            .putLong(KEY_LAST_AMOUNT, nudge.amount)
            .commit()
        _arrivals.value += 1
    }

    fun clearPending() {
        prefs.edit().remove(KEY_PENDING).apply()
    }
}
