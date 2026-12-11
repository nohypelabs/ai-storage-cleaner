package com.aicleaner

import android.app.Application
import android.util.Log
import com.aicleaner.ai.provider.ProviderConfig
import com.aicleaner.proactive.NudgeStore
import com.aicleaner.proactive.ReminderScheduler

class App : Application() {

    companion object {
        private const val TAG = "AICleaner"

        init {
            Log.i(TAG, "AI Storage Cleaner initializing...")
        }
    }

    override fun onCreate() {
        super.onCreate()
        Log.i(TAG, "App started. Files dir: ${filesDir.absolutePath}")
        // Jadwal pengingat Dora ikut hidup lagi setelah app di-update atau datanya dipulihkan
        runCatching {
            val prefs = getSharedPreferences(ProviderConfig.PREFS_NAME, MODE_PRIVATE)
            ReminderScheduler.ensure(this, NudgeStore(prefs).interval)
        }.onFailure { Log.w(TAG, "Reminder schedule failed: ${it.message}") }
    }
}
