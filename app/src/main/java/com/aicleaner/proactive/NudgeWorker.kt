package com.aicleaner.proactive

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.aicleaner.BuildConfig
import com.aicleaner.ai.provider.ChatRequest
import com.aicleaner.ai.provider.Message
import com.aicleaner.ai.provider.ProviderConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Pemeriksaan terjadwal: telusuri penyimpanan, putuskan apakah ada yang layak diingatkan, minta model
 * menyusun kalimatnya, lalu simpan sebagai pesan Dora yang menunggu di chat dan kabari lewat
 * notifikasi. Tidak pernah menghapus atau memindahkan file.
 *
 * Pekerjaan dicicil: HyperOS/MIUI menghentikan pekerjaan latar setelah sekitar 10 detik, jadi tiap
 * giliran hanya memakai beberapa detik, menyimpan kemajuannya, lalu minta dijalankan lagi.
 */
class NudgeWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    companion object {
        private const val TAG = "NudgeWorker"
        const val KEY_FORCED = "forced"
        private const val STORAGE_ROOT = "/storage/emulated/0"
        private const val SCAN_FILE = "nudge_scan.json"

        /** Jatah satu giliran: berhenti rapi di [SCAN_SOFT_MS], potong folder yang sedang dibaca di [SCAN_HARD_MS]. */
        private const val SCAN_SOFT_MS = 5_000L
        private const val SCAN_HARD_MS = 6_500L

        /** Model hanya dipanggil di giliran yang masih segar, dan ditunggu paling lama segini. */
        private const val MODEL_FRESH_MS = 1_500L
        private const val MODEL_WAIT_MS = 7_000L

        /** Hidup selama proses, bukan selama satu giliran pekerja. */
        private val modelScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        /** Penelusuran setengah jalan yang lebih tua dari ini dibuang dan diulang dari awal. */
        private const val SCAN_MAX_AGE_MS = 3 * 60 * 60 * 1000L
        private const val MAX_RUNS = 20
    }

    override suspend fun doWork(): Result {
        val runStarted = System.currentTimeMillis()
        val context = applicationContext
        val prefs = context.getSharedPreferences(ProviderConfig.PREFS_NAME, Context.MODE_PRIVATE)
        val store = NudgeStore(prefs)
        val forced = inputData.getBoolean(KEY_FORCED, false)
        val scanFile = File(context.filesDir, SCAN_FILE)

        if (store.interval == ReminderInterval.OFF && !forced) return finish(scanFile)
        if (!hasStorageAccess(context)) {
            Log.i(TAG, "skip: no storage access")
            return finish(scanFile)
        }
        // Satu pengingat saja yang menunggu; yang belum dibaca tidak ditimpa
        if (store.pending() != null && !forced) {
            Log.i(TAG, "skip: previous reminder still unread")
            return finish(scanFile)
        }
        if (runAttemptCount >= MAX_RUNS) {
            Log.w(TAG, "giving up after $runAttemptCount runs")
            return finish(scanFile)
        }

        val root = File(STORAGE_ROOT)
        val scan = scanFile.takeIf { it.exists() }
            ?.let { runCatching { FactsScan.fromJson(it.readText()) }.getOrNull() }
            ?.takeIf { runStarted - it.startedAt in 0..SCAN_MAX_AGE_MS }
            ?: FactsScan.start(root, runStarted)

        if (!scan.done) {
            scan.step(
                softStop = { System.currentTimeMillis() - runStarted >= SCAN_SOFT_MS },
                hardStop = { isStopped || System.currentTimeMillis() - runStarted >= SCAN_HARD_MS }
            )
            scanFile.writeText(scan.toJson())
            Log.i(
                TAG,
                "scan files=${scan.files} done=${scan.done} skipped=${scan.skippedDirs} " +
                    "ms=${System.currentTimeMillis() - runStarted}"
            )
            if (!scan.done) return Result.retry()
        }

        val facts = scan.facts(root.totalSpace, root.usableSpace) ?: return finish(scanFile)
        val nudge = ProactiveCheck.pick(facts, if (forced) emptyList() else store.sent())
        if (nudge == null) {
            Log.i(TAG, "nothing worth a reminder")
            return finish(scanFile)
        }

        var written: String? = null
        var call: Deferred<String?>? = null
        if (scan.modelAttempts == 0) {
            // Giliran ini sudah terpakai menelusuri: kalimat dari model disusun di giliran berikutnya
            if (System.currentTimeMillis() - runStarted > MODEL_FRESH_MS) return Result.retry()
            // Dicatat dulu: kalau giliran ini dihentikan di tengah panggilan, giliran berikutnya pakai template
            scan.modelAttempts = 1
            scanFile.writeText(scan.toJson())
            call = composeWithModel(prefs, facts, nudge)
            written = call?.let { withTimeoutOrNull(MODEL_WAIT_MS) { it.await() } }
        }
        val text = written ?: nudge.text
        val createdAt = System.currentTimeMillis()
        store.savePending(nudge, text, createdAt)
        val notified = NudgeNotifier.show(context, nudge.title, text)
        Log.i(TAG, "reminder topic=${nudge.topic.key} model=${written != null} notified=$notified")

        if (written == null && call != null) {
            // Model belum selesai: pengingat sudah terkirim dengan template. Kalau jawabannya datang
            // selagi proses masih hidup dan pengingatnya belum dibaca, kalimatnya diganti diam-diam.
            val late = call
            modelScope.launch {
                val lateText = late.await() ?: return@launch
                if (store.replacePendingText(createdAt, lateText)) {
                    NudgeNotifier.show(context, nudge.title, lateText, quiet = true)
                    Log.i(TAG, "reminder text replaced by late model reply")
                }
            }
        }
        return finish(scanFile)
    }

    private fun finish(scanFile: File): Result {
        scanFile.delete()
        return Result.success()
    }

    /**
     * Satu panggilan tanpa tool, berjalan lepas dari pekerja karena HTTP-nya memblokir. Hasilnya null
     * kalau gagal atau jawabannya aneh; saat itu template yang dipakai.
     */
    private fun composeWithModel(
        prefs: android.content.SharedPreferences,
        facts: StorageFacts,
        nudge: Nudge
    ): Deferred<String?>? {
        val config = ProviderConfig.fromPrefs(prefs, BuildConfig.SERVER_BASE_URL, BuildConfig.VERSION_NAME)
        if (!config.usable || (config.providerType == "mimo" && config.installId.isBlank())) return null
        return modelScope.async {
            runCatching {
                val response = config.create(UUID.randomUUID().toString()).chat(
                    ChatRequest(
                        messages = listOf(
                            Message(role = "user", content = ProactiveCheck.factsForModel(facts, nudge))
                        ),
                        tools = null,
                        systemPrompt = ProactiveCheck.SYSTEM_PROMPT,
                        maxTokens = 200,
                        temperature = 0.7
                    )
                )
                ProactiveCheck.acceptModelText(response.text)
            }.onFailure { Log.w(TAG, "model failed, using template: ${it.message}") }.getOrNull()
        }
    }

    private fun hasStorageAccess(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) ==
                PackageManager.PERMISSION_GRANTED
        }
}

/** Menjadwalkan [NudgeWorker] sesuai interval yang dipilih user. */
object ReminderScheduler {
    private const val PERIODIC_NAME = "dora_reminder"
    private const val ONCE_NAME = "dora_reminder_now"

    /** Jeda antar giliran pemeriksaan yang dicicil (batas bawah WorkManager). */
    private const val RETRY_SECONDS = 10L

    /** Dipanggil saat app mulai: pasang jadwal kalau belum ada, tanpa menggeser jadwal yang berjalan. */
    fun ensure(context: Context, interval: ReminderInterval) = schedule(context, interval, replace = false)

    /** Dipanggil saat user mengganti interval. */
    fun apply(context: Context, interval: ReminderInterval) = schedule(context, interval, replace = true)

    private fun schedule(context: Context, interval: ReminderInterval, replace: Boolean) {
        val work = WorkManager.getInstance(context)
        if (interval == ReminderInterval.OFF) {
            work.cancelUniqueWork(PERIODIC_NAME)
            return
        }
        val request = PeriodicWorkRequestBuilder<NudgeWorker>(interval.hours, TimeUnit.HOURS)
            // Pemeriksaan pertama satu interval setelah dijadwalkan, bukan saat itu juga
            .setInitialDelay(interval.hours, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
            .setBackoffCriteria(BackoffPolicy.LINEAR, RETRY_SECONDS, TimeUnit.SECONDS)
            .build()
        work.enqueueUniquePeriodicWork(
            PERIODIC_NAME,
            if (replace) ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE else ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }

    /** Periksa sekarang juga, di luar jadwal. Hanya untuk pengujian di build non-rilis. */
    fun runNow(context: Context, delaySeconds: Long = 0) {
        val request = OneTimeWorkRequestBuilder<NudgeWorker>()
            .setInputData(workDataOf(NudgeWorker.KEY_FORCED to true))
            .setInitialDelay(delaySeconds, TimeUnit.SECONDS)
            .setBackoffCriteria(BackoffPolicy.LINEAR, RETRY_SECONDS, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(ONCE_NAME, ExistingWorkPolicy.REPLACE, request)
    }
}
