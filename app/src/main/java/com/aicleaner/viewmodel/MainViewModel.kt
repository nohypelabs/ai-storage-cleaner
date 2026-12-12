package com.aicleaner.viewmodel

import android.app.Application
import android.content.Context
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.aicleaner.BuildConfig
import com.aicleaner.index.IndexSnapshot
import com.aicleaner.index.StorageIndex
import java.io.File
import com.aicleaner.ai.AgentEngine
import com.aicleaner.ai.AgentResult
import com.aicleaner.ai.splitFollowUps
import com.aicleaner.ai.AgentStep
import com.aicleaner.ai.provider.AIProvider
import com.aicleaner.ai.provider.Message
import com.aicleaner.ai.provider.ProviderConfig
import com.aicleaner.ai.provider.QuotaStatus
import com.aicleaner.ai.provider.ServerProvider
import com.aicleaner.auth.Account
import com.aicleaner.auth.AuthClient
import com.aicleaner.auth.AuthException
import com.aicleaner.engine.ShellEngine
import com.aicleaner.scanner.FileCategory
import com.aicleaner.ui.screens.formatSize
import com.aicleaner.ui.theme.AppTheme
import com.aicleaner.history.ChatHistoryStore
import com.aicleaner.history.ChatSession
import com.aicleaner.history.ChatSessionSummary
import com.aicleaner.tools.PendingToolAction
import com.aicleaner.tools.ToolRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import com.aicleaner.proactive.NudgeNotifier
import com.aicleaner.proactive.NudgeStore
import com.aicleaner.proactive.ReminderInterval
import com.aicleaner.proactive.ReminderScheduler
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

/** Peran sebuah pesan asisten; menentukan ilustrasi kecil di atas bubble-nya. */
enum class AgentMessageKind(val key: String) {
    REPLY("reply"),
    /** Sapaan pembuka percakapan. */
    GREETING("greeting"),
    /** Pengingat yang dikirim asisten tanpa diminta. */
    NUDGE("nudge");

    companion object {
        fun fromKey(key: String?): AgentMessageKind = entries.firstOrNull { it.key == key } ?: REPLY
    }
}

/**
 * A single message in the chat conversation.
 */
sealed class ChatMessage {
    abstract val timestamp: Long

    /** User's message. */
    data class User(
        val text: String,
        override val timestamp: Long = java.util.Date().time
    ) : ChatMessage()

    /** Agent's response with steps. */
    data class Agent(
        val text: String,
        val steps: List<AgentStep> = emptyList(),
        val success: Boolean = true,
        val iterations: Int = 0,
        override val timestamp: Long = java.util.Date().time,
        val kind: AgentMessageKind = AgentMessageKind.REPLY
    ) : ChatMessage()

    /** System/info message (small, centered). */
    data class System(
        val text: String,
        override val timestamp: Long = java.util.Date().time
    ) : ChatMessage()
}

class MainViewModel(app: Application) : AndroidViewModel(app) {

    companion object {
        private const val TAG = "MainViewModel"
        private const val PREFS_NAME = ProviderConfig.PREFS_NAME
        private const val KEY_API_KEY = ProviderConfig.KEY_API_KEY
        private const val KEY_PROVIDER = ProviderConfig.KEY_PROVIDER
        private const val KEY_MODEL = ProviderConfig.KEY_MODEL
        private const val KEY_BASE_URL = ProviderConfig.KEY_BASE_URL
        private const val KEY_USER_NAME = "user_name"
        private const val KEY_APP_THEME = "app_theme"
        private const val KEY_ONBOARDING_DONE = "onboarding_done"
        private const val KEY_INSTALL_ID = ProviderConfig.KEY_INSTALL_ID
        private const val KEY_PREMIUM_TOKEN = ProviderConfig.KEY_PREMIUM_TOKEN
        private const val KEY_IS_PREMIUM = "is_premium"
        private const val KEY_SESSION_TOKEN = ProviderConfig.KEY_SESSION_TOKEN
        private const val KEY_ACCOUNT_EMAIL = "account_email"
        private const val KEY_ACCOUNT_NAME = "account_name"

        private const val KEY_QUOTA_REMAINING = "quota_remaining"
        private const val KEY_QUOTA_TOTAL = "quota_total"
        private const val KEY_QUOTA_RESET_AT = "quota_reset_at"
        private const val FREE_DAILY_QUOTA = 20
        private const val MAX_HISTORY_MESSAGES = 20
        private const val MAX_TITLE_CHARS = 60
        private const val MIN_JUNK_TO_SUGGEST = 10L * 1024 * 1024
        private const val STORAGE_ROOT = "/storage/emulated/0"
        private const val NUDGE_LATER = "Nanti aja"
        private const val SERVER_BASE_URL = BuildConfig.SERVER_BASE_URL
        private const val APP_VERSION = BuildConfig.VERSION_NAME
        private const val GOOGLE_CLIENT_ID = BuildConfig.GOOGLE_CLIENT_ID
    }

    // Core components
    private val shell = ShellEngine(app)
    private val index = StorageIndex(File(STORAGE_ROOT))
    private val tools = ToolRegistry(shell, index)
    private val agent = AgentEngine(tools)
    private val prefs = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    // UI State
    private val _uiState = MutableStateFlow<UiState>(UiState.Loading)
    val uiState: StateFlow<UiState> = _uiState

    // Agent steps (for live progress)
    private val _agentSteps = MutableStateFlow<List<AgentStep>>(emptyList())
    val agentSteps: StateFlow<List<AgentStep>> = _agentSteps

    // Chat messages history
    private val _chatMessages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val chatMessages: StateFlow<List<ChatMessage>> = _chatMessages

    // Suggestion chips
    private val _suggestions = MutableStateFlow<List<String>>(emptyList())
    val suggestions: StateFlow<List<String>> = _suggestions
    private var storageSuggestionsShown = false

    // API Config — server-hosted MiMo by default, no user API key needed
    private var apiKey = prefs.getString(KEY_API_KEY, "") ?: ""
    private var providerType = prefs.getString(KEY_PROVIDER, "mimo") ?: "mimo"
    private var model = prefs.getString(KEY_MODEL, "") ?: ""
    private var baseUrl = prefs.getString(KEY_BASE_URL, SERVER_BASE_URL).let {
        normalizeServerUrl(if (it.isNullOrBlank()) SERVER_BASE_URL else it)
    }
    private val installId = getOrCreateInstallId()
    private var premiumToken = prefs.getString(KEY_PREMIUM_TOKEN, "") ?: ""

    // Akun Google (opsional). Kalau login, kuota dan premium ikut akun, bukan ikut install.
    private var sessionToken = prefs.getString(KEY_SESSION_TOKEN, "") ?: ""

    private val _account = MutableStateFlow(
        prefs.getString(KEY_ACCOUNT_EMAIL, "").orEmpty().takeIf { it.isNotBlank() && sessionToken.isNotBlank() }
            ?.let { Account(email = it, name = prefs.getString(KEY_ACCOUNT_NAME, "").orEmpty()) }
    )
    val account: StateFlow<Account?> = _account

    private val _isSigningIn = MutableStateFlow(false)
    val isSigningIn: StateFlow<Boolean> = _isSigningIn

    private val _authError = MutableStateFlow<String?>(null)
    val authError: StateFlow<String?> = _authError

    // User info
    private var userName = prefs.getString(KEY_USER_NAME, "") ?: ""
    private var onboardingDone = prefs.getBoolean(KEY_ONBOARDING_DONE, false)

    private val _quotaRemaining = MutableStateFlow(
        prefs.getInt(KEY_QUOTA_REMAINING, FREE_DAILY_QUOTA)
    )
    val quotaRemaining: StateFlow<Int> = _quotaRemaining

    private val _quotaTotal = MutableStateFlow(
        prefs.getInt(KEY_QUOTA_TOTAL, FREE_DAILY_QUOTA)
    )
    val quotaTotal: StateFlow<Int> = _quotaTotal

    private val _isPremium = MutableStateFlow(prefs.getBoolean(KEY_IS_PREMIUM, false))
    val isPremium: StateFlow<Boolean> = _isPremium

    private val _pendingActions = MutableStateFlow<List<PendingToolAction>>(emptyList())
    val pendingActions: StateFlow<List<PendingToolAction>> = _pendingActions

    // Setup progress
    private val _setupProgress = MutableStateFlow(0f)
    val setupProgress: StateFlow<Float> = _setupProgress

    private val _setupMessage = MutableStateFlow("")
    val setupMessage: StateFlow<String> = _setupMessage

    // Dikirim ulang ke model supaya "bersihin semua" nyambung ke hasil scan sebelumnya
    private val conversation = mutableListOf<Message>()

    // Riwayat chat: percakapan aktif disimpan tiap ada pesan baru
    private val history = ChatHistoryStore(File(app.filesDir, "chats"))
    @OptIn(ExperimentalCoroutinesApi::class)
    private val historyDispatcher = Dispatchers.IO.limitedParallelism(1)
    private var sessionId = UUID.randomUUID().toString()
    private var sessionTitle = ""

    private val _chatSessions = MutableStateFlow<List<ChatSessionSummary>>(emptyList())
    val chatSessions: StateFlow<List<ChatSessionSummary>> = _chatSessions

    private val _currentSessionId = MutableStateFlow(sessionId)
    val currentSessionId: StateFlow<String> = _currentSessionId

    // Snapshot index untuk tab Ringkasan dan File; null selama belum pernah terbaca
    private val _storage = MutableStateFlow<IndexSnapshot?>(null)
    val storage: StateFlow<IndexSnapshot?> = _storage
    val scanProgress: StateFlow<com.aicleaner.index.ScanProgress> = index.progress
    private var storageJob: Job? = null

    // Pengingat Dora: jadwal, dan pesan yang disusun di latar lalu menunggu ditampilkan
    private val nudges = NudgeStore(prefs)
    /** Diisi activity: true selama app tampil di layar. */
    @Volatile
    var appVisible = false

    /** Selama sapaan pembuka belum memutuskan isinya, pengingat ditahan supaya tidak muncul dua kali. */
    private var greetingStarting = false

    private val _openChat = MutableStateFlow(0)

    /** Naik tiap pengingat ditampilkan saat app dibuka, supaya layar pindah ke tab Asisten. */
    val openChat: StateFlow<Int> = _openChat

    private val _reminderInterval = MutableStateFlow(nudges.interval)
    val reminderInterval: StateFlow<ReminderInterval> = _reminderInterval

    private var setupJob: Job? = null
    private var agentJob: Job? = null
    private var greetingJob: Job? = null

    init {
        // Auto-start greeting on launch
        greetingJob = viewModelScope.launch {
            delay(500) // Small delay for UI to settle
            startGreeting()
        }
        viewModelScope.launch {
            _chatSessions.value = withContext(historyDispatcher) { history.list() }
        }
        // Pengingat yang selesai disusun saat chat sedang terbuka langsung muncul
        viewModelScope.launch {
            // Hanya saat app sedang dilihat; di latar, pengingat menunggu bersama notifikasinya
            NudgeStore.arrivals.drop(1).collect { if (appVisible) showPendingNudge(openChat = false) }
        }
        // Bangun index di latar supaya permintaan pertama tidak menunggu scan
        refreshStorage()
    }

    fun setReminderInterval(interval: ReminderInterval) {
        nudges.interval = interval
        _reminderInterval.value = interval
        runCatching { ReminderScheduler.apply(getApplication(), interval) }
            .onFailure { Log.w(TAG, "Reminder schedule failed: ${it.message}") }
    }

    /** True kalau izin notifikasi perlu ditanyakan sekarang; hanya sekali seumur install. */
    fun shouldAskNotificationPermission(): Boolean {
        if (nudges.interval == ReminderInterval.OFF || nudges.permissionAsked) return false
        nudges.permissionAsked = true
        return true
    }

    /**
     * Tampilkan pengingat yang disusun di latar sebagai pesan Dora, lengkap dengan pilihan lanjutannya.
     * Dipanggil saat app dibuka lagi atau saat pengingat baru tiba.
     *
     * @return true kalau ada pengingat yang ditampilkan
     */
    fun showPendingNudge(openChat: Boolean = true): Boolean {
        if (_uiState.value !is UiState.Ready || greetingStarting) return false
        val pending = nudges.pending() ?: return false
        if (openChat) _openChat.value += 1
        nudges.clearPending()
        NudgeNotifier.cancel(getApplication())
        addAgentMessage(pending.text, AgentMessageKind.NUDGE)
        // Masuk percakapan supaya jawaban seperti "iya boleh" punya konteks; tersimpan ke riwayat
        // begitu user membalas, sama seperti sapaan
        conversation.add(Message(role = "assistant", content = pending.text))
        while (conversation.size > MAX_HISTORY_MESSAGES) conversation.removeAt(0)
        storageSuggestionsShown = false
        _suggestions.value = pending.followUps
        return true
    }

    /** Ambil snapshot index terbaru untuk layar. Murah kalau index masih segar. */
    fun refreshStorage() {
        if (storageJob?.isActive == true) return
        storageJob = viewModelScope.launch {
            runCatching { index.snapshot() }.onSuccess {
                _storage.value = it
                // Pilihan yang disusun dari penyimpanan ikut angka terbaru
                if (storageSuggestionsShown) showStorageSuggestions()
            }
        }
    }

    /**
     * Start the greeting flow. If first time, ask for name. Otherwise, say hi.
     */
    private suspend fun startGreeting() {
        if (!onboardingDone || userName.isBlank()) {
            // First time — ask for name
            _uiState.value = UiState.Onboarding
            addAgentMessageWithDelay(
                "Halo! Gw Dora, AI assistant yang bakal bantuin HP lo tetep enteng dan rapi.",
                AgentMessageKind.GREETING
            )
            addAgentMessageWithDelay(
                "Panggilannya siapa nih? Biar gw bisa nyapa lo nanti."
            )
        } else {
            // Returning user — greet with name
            _uiState.value = UiState.Ready
            // Ada pengingat yang menunggu: Dora langsung membuka dengan itu, bukan sapaan biasa
            greetingStarting = true
            delay(600)
            greetingStarting = false
            if (showPendingNudge()) return
            addAgentMessageWithDelay(
                "Halo ${userName}! Gw Dora, siap beresin HP lo hari ini.",
                AgentMessageKind.GREETING
            )
            showStorageSuggestions()
        }
    }

    /**
     * Handle user introducing their name.
     */
    fun setUserName(name: String) {
        userName = name.trim()
        prefs.edit()
            .putString(KEY_USER_NAME, userName)
            .putBoolean(KEY_ONBOARDING_DONE, true)
            .apply()
        onboardingDone = true

        // Add user message
        addUserMessage(userName)

        // Respond with name
        viewModelScope.launch {
            delay(800)
            addAgentMessage("Asik, kenalan sama $userName!")
            delay(600)
            addAgentMessage(
                "Oke $userName, gw siap bantuin lo. HP lo ada yang mau dibersihin? " +
                "Atau mau gw scan dulu aja?"
            )
            _uiState.value = UiState.Ready
            showStorageSuggestions()
        }
    }

    /**
     * Pilihan pembuka dan cadangan: disusun dari isi penyimpanan saat ini, bukan daftar tetap.
     * Setelah asisten menjawab, pilihan dari jawabannya yang dipakai (lihat [splitFollowUps]).
     */
    private fun showStorageSuggestions() {
        storageSuggestionsShown = true
        _suggestions.value = storageSuggestions(_storage.value)
    }

    private fun storageSuggestions(snapshot: IndexSnapshot?): List<String> {
        if (snapshot == null || !snapshot.rootReadable || snapshot.files.isEmpty()) {
            return listOf("Scan HP gw", "Cari file sampah", "Cari foto duplikat")
        }
        val categories = snapshot.byCategory()
        fun sizeOf(category: FileCategory) = categories.firstOrNull { it.first == category }?.second ?: 0L
        val junk = sizeOf(FileCategory.TRASH) + sizeOf(FileCategory.APK_FILES)
        val media = categories.firstOrNull { it.first == FileCategory.VIDEOS || it.first == FileCategory.IMAGES }
        val topFolder = snapshot.childFolders(snapshot.root).firstOrNull { it.size > 0 }
        return listOfNotNull(
            if (junk >= MIN_JUNK_TO_SUGGEST) "Bersihin ${formatSize(junk)} file sampah" else null,
            when (media?.first) {
                FileCategory.VIDEOS -> "Cari video paling gede"
                FileCategory.IMAGES -> "Cari foto duplikat"
                else -> null
            },
            topFolder?.let { "Bedah folder ${it.path.substringAfterLast('/')}" },
            "Scan HP gw"
        ).take(3)
    }

    /**
     * Clear suggestions (while agent is running).
     */
    fun clearSuggestions() {
        storageSuggestionsShown = false
        _suggestions.value = emptyList()
    }

    /**
     * Handle suggestion chip tap.
     */
    fun onSuggestionTap(suggestion: String) {
        clearSuggestions()
        // Menunda pengingat cukup dijawab di tempat, tidak perlu memanggil model
        if (suggestion == NUDGE_LATER) {
            addUserMessage(suggestion)
            addAgentMessage("Oke, santai. Nanti gw kabarin lagi kalau makin numpuk.")
            showStorageSuggestions()
            return
        }
        runAgent(suggestion)
    }

    /**
     * Add agent message with typing delay effect.
     */
    private suspend fun addAgentMessageWithDelay(text: String, kind: AgentMessageKind = AgentMessageKind.REPLY) {
        delay(600) // Simulate typing
        addAgentMessage(text, kind)
    }

    /**
     * Add agent message to chat.
     */
    private fun addAgentMessage(text: String, kind: AgentMessageKind = AgentMessageKind.REPLY) {
        val current = _chatMessages.value.toMutableList()
        current.add(ChatMessage.Agent(text = text, kind = kind))
        _chatMessages.value = current
    }

    /**
     * Add user message to chat.
     */
    private fun addUserMessage(text: String) {
        val current = _chatMessages.value.toMutableList()
        current.add(ChatMessage.User(text = text))
        _chatMessages.value = current
    }

    /**
     * Save API configuration.
     */
    fun saveConfig(
        provider: String,
        key: String,
        model: String = "",
        baseUrl: String = ""
    ) {
        val normalizedBaseUrl = if (provider == "mimo") {
            normalizeServerUrl(baseUrl.ifBlank { SERVER_BASE_URL })
        } else {
            baseUrl
        }

        this.providerType = provider
        this.apiKey = key
        this.model = model
        this.baseUrl = normalizedBaseUrl

        prefs.edit()
            .putString(KEY_API_KEY, key)
            .putString(KEY_PROVIDER, provider)
            .putString(KEY_MODEL, model)
            .putString(KEY_BASE_URL, normalizedBaseUrl)
            .apply()

        Log.i(TAG, "Config saved: provider=$provider, model=$model")
    }

    fun hasApiKey(): Boolean = providerType == "mimo" || apiKey.isNotBlank()
    fun getApiKey(): String = apiKey
    fun getProviderType(): String = providerType
    fun getModel(): String = model
    fun getBaseUrl(): String = baseUrl
    fun getUserName(): String = userName
    fun getInstallId(): String = installId

    private val _appTheme = MutableStateFlow(AppTheme.fromKey(prefs.getString(KEY_APP_THEME, null)))
    val appTheme: StateFlow<AppTheme> = _appTheme

    fun setAppTheme(theme: AppTheme) {
        prefs.edit().putString(KEY_APP_THEME, theme.key).apply()
        _appTheme.value = theme
    }

    fun isGoogleSignInAvailable(): Boolean = GOOGLE_CLIENT_ID.isNotBlank()
    fun getGoogleClientId(): String = GOOGLE_CLIENT_ID

    private fun authClient() = AuthClient(
        serverUrl = baseUrl.ifBlank { SERVER_BASE_URL },
        installId = installId,
        appVersion = APP_VERSION
    )

    /**
     * Tukar ID token dari Google dengan sesi di server. Akun dibuat otomatis saat login pertama.
     */
    fun signInWithGoogle(idToken: String) {
        if (_isSigningIn.value) return
        _isSigningIn.value = true
        _authError.value = null
        viewModelScope.launch {
            try {
                val session = authClient().signInWithGoogle(idToken)
                sessionToken = session.token
                prefs.edit()
                    .putString(KEY_SESSION_TOKEN, session.token)
                    .putString(KEY_ACCOUNT_EMAIL, session.account.email)
                    .putString(KEY_ACCOUNT_NAME, session.account.name)
                    .apply()
                _account.value = session.account
                session.quota?.let { updateQuotaSnapshot(it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Google sign-in failed: ${e.message}", e)
                _authError.value = when ((e as? AuthException)?.code) {
                    "auth_not_configured" -> "Login Google belum diaktifkan di server."
                    "invalid_token", "email_not_verified" -> "Google menolak login ini. Coba akun lain."
                    null -> "Nggak bisa nyambung ke server. Cek koneksi, lalu coba lagi."
                    else -> "Login gagal. Coba lagi sebentar lagi."
                }
            } finally {
                _isSigningIn.value = false
            }
        }
    }

    fun onGoogleSignInFailed(message: String) {
        _authError.value = message
    }

    fun clearAuthError() {
        _authError.value = null
    }

    fun signOut() {
        val token = sessionToken
        clearLocalSession()
        if (token.isNotBlank()) viewModelScope.launch { authClient().signOut(token) }
    }

    private fun clearLocalSession() {
        sessionToken = ""
        prefs.edit()
            .remove(KEY_SESSION_TOKEN)
            .remove(KEY_ACCOUNT_EMAIL)
            .remove(KEY_ACCOUNT_NAME)
            .apply()
        _account.value = null
    }

    fun savePremiumToken(token: String) {
        premiumToken = token.trim()
        prefs.edit()
            .putString(KEY_PREMIUM_TOKEN, premiumToken)
            .apply()
        addAgentMessage("Premium token disimpan. Dora bakal validasi ke server pas chat berikutnya.")
    }

    /**
     * Create AI provider based on config.
     */
    private fun createProvider(turnId: String): AIProvider = ProviderConfig(
        providerType = providerType,
        apiKey = apiKey,
        model = model,
        baseUrl = if (providerType == "mimo") baseUrl.ifBlank { SERVER_BASE_URL } else baseUrl,
        installId = installId,
        premiumToken = premiumToken,
        sessionToken = sessionToken,
        appVersion = APP_VERSION
    ).create(turnId)

    /**
     * Check environment and setup if needed.
     */
    fun checkAndSetup() {
        _uiState.value = UiState.Ready
    }

    /**
     * Run AI agent with user request.
     */
    fun runAgent(userRequest: String) {
        Log.d(TAG, "runAgent called: $userRequest, provider=$providerType, baseUrl=$baseUrl, hasApiKey=${hasApiKey()}")

        if (apiKey.isBlank() && providerType != "mimo") {
            Log.w(TAG, "No API key for provider: $providerType")
            addUserMessage(userRequest)
            addAgentMessage("API key belum di-set. Buka Pengaturan di pojok kiri atas buat konfigurasi ya.")
            return
        }

        // Add user message
        addUserMessage(userRequest)
        if (sessionTitle.isBlank()) sessionTitle = userRequest.trim().take(MAX_TITLE_CHARS)
        persistSession()

        // Clear suggestions while running
        clearSuggestions()

        agentJob = viewModelScope.launch {
            Log.d(TAG, "Agent coroutine started")
            _uiState.value = UiState.AgentRunning("Starting...", emptyList())
            _agentSteps.value = emptyList()

            try {
                Log.d(TAG, "Creating provider...")
                val turnId = UUID.randomUUID().toString()
                val provider = createProvider(turnId)
                Log.d(TAG, "Provider created: ${provider.name}")

                val snapshotStarted = System.currentTimeMillis()
                val storageSnapshot = runCatching {
                    index.snapshot().summaryText(System.currentTimeMillis())
                }.getOrNull()
                Log.i("AgentPerf", "snapshot_wait ms=${System.currentTimeMillis() - snapshotStarted}")

                Log.d(TAG, "Calling agent.run()...")
                val result = agent.run(
                    provider = provider,
                    userRequest = userRequest,
                    userName = userName,
                    history = conversation.toList(),
                    storageSnapshot = storageSnapshot,
                    onStep = { step ->
                        val currentSteps = _agentSteps.value.toMutableList()
                        val existingIndex = currentSteps.indexOfFirst {
                            it.iteration == step.iteration &&
                            it.toolName == step.toolName &&
                            it.type == step.type
                        }
                        if (existingIndex >= 0) {
                            currentSteps[existingIndex] = step
                        } else {
                            currentSteps.add(step)
                        }
                        _agentSteps.value = currentSteps
                        _uiState.value = UiState.AgentRunning(
                            step.content,
                            currentSteps
                        )
                    }
                )

                if (provider is ServerProvider) {
                    provider.latestQuota?.let { updateQuotaSnapshot(it) }
                }

                Log.d(TAG, "Agent result: ${result.finalResponse.take(100)}")
                val reply = splitFollowUps(result.finalResponse)
                if (result.success) {
                    conversation.add(Message(role = "user", content = userRequest))
                    conversation.add(Message(role = "assistant", content = reply.text))
                    while (conversation.size > MAX_HISTORY_MESSAGES) conversation.removeAt(0)
                }
                _pendingActions.value = tools.getPendingActions()

                // Sesi akun ditolak server: keluar lokal supaya chat berikutnya jalan lagi tanpa akun
                if (!result.success && result.error.orEmpty().contains("invalid_session")) {
                    clearLocalSession()
                }

                // Add agent response
                addAgentMessage(
                    if (result.success) reply.text
                    else formatUserFacingError(result.error ?: result.finalResponse)
                )
                if (_pendingActions.value.isNotEmpty()) {
                    addAgentMessage("Ada ${_pendingActions.value.size} aksi file yang butuh konfirmasi lo dulu.")
                }
                persistSession()

                // Pilihan lanjutan dari jawaban asisten; kalau tidak ada, dari isi penyimpanan
                delay(300)
                if (_pendingActions.value.isNotEmpty()) {
                    // Keputusannya ada di tombol izin; pilihan lanjutan seperti "Gas" hanya akan mengirim chat baru
                    storageSuggestionsShown = false
                    _suggestions.value = emptyList()
                } else if (result.success && reply.followUps.isNotEmpty()) {
                    storageSuggestionsShown = false
                    _suggestions.value = reply.followUps
                } else {
                    showStorageSuggestions()
                }

                _uiState.value = UiState.Ready

            } catch (e: CancellationException) {
                // Dibatalkan (Stop, chat baru, buka riwayat): jangan tulis pesan error ke chat
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Agent failed: ${e.message}", e)
                addAgentMessage(formatUserFacingError(e.message ?: e.javaClass.simpleName))
                persistSession()
                _uiState.value = UiState.Ready
                showStorageSuggestions()
            }
        }
    }

    /** Hasil izin/batal masuk ke chat, ke konteks model, dan ke riwayat, supaya tidak hilang saat chat dibuka lagi. */
    private fun reportActionResult(text: String) {
        addAgentMessage(text)
        conversation.add(Message(role = "assistant", content = text))
        while (conversation.size > MAX_HISTORY_MESSAGES) conversation.removeAt(0)
        persistSession()
    }

    fun confirmPendingAction(actionId: String) {
        viewModelScope.launch {
            val result = tools.confirmPendingAction(actionId)
            _pendingActions.value = tools.getPendingActions()
            reportActionResult(
                if (result.success) {
                    result.output
                } else {
                    "Gagal jalanin aksi: ${result.error ?: result.output}"
                }
            )
            if (_pendingActions.value.isEmpty()) showStorageSuggestions()
        }
    }

    fun cancelPendingAction(actionId: String) {
        tools.cancelPendingAction(actionId)
        _pendingActions.value = tools.getPendingActions()
        reportActionResult("Oke, aksi file itu gue batalin.")
        if (_pendingActions.value.isEmpty()) showStorageSuggestions()
    }

    /** Jalankan semua aksi yang menunggu, satu per satu, lalu laporkan sekali saja. */
    fun confirmAllPendingActions() {
        val actions = _pendingActions.value
        if (actions.isEmpty()) return
        // Panel langsung dikosongkan supaya ketukan kedua tidak menjalankan ulang
        _pendingActions.value = emptyList()
        viewModelScope.launch {
            val failed = ArrayList<String>()
            actions.forEach { action ->
                val result = tools.confirmPendingAction(action.id)
                if (!result.success) failed.add("${action.title}: ${result.error ?: result.output}")
            }
            _pendingActions.value = tools.getPendingActions()
            val done = actions.size - failed.size
            reportActionResult(
                buildString {
                    append(if (failed.isEmpty()) "Beres, $done aksi file udah jalan." else "$done dari ${actions.size} aksi file jalan.")
                    if (failed.isNotEmpty()) {
                        append("\n\nYang gagal:")
                        failed.take(5).forEach { append("\n- $it") }
                        if (failed.size > 5) append("\n- dan ${failed.size - 5} lainnya")
                    }
                }
            )
            showStorageSuggestions()
        }
    }

    fun cancelAllPendingActions() {
        val actions = tools.getPendingActions()
        if (actions.isEmpty()) return
        actions.forEach { tools.cancelPendingAction(it.id) }
        _pendingActions.value = tools.getPendingActions()
        reportActionResult("Oke, ${actions.size} aksi file itu gue batalin semua.")
        showStorageSuggestions()
    }

    /**
     * Quick actions (pre-built prompts).
     */
    fun scanStorage() {
        runAgent("Scan HP gw, kasih tau apa aja yang makan tempat dan bisa dibersihin.")
    }

    fun organizeDownloads() {
        runAgent("Rapihin folder Download gw, kategorisasi file-nya.")
    }

    fun findDuplicates() {
        runAgent("Cari file duplikat di HP gw.")
    }

    fun cleanJunk() {
        runAgent("Bersihin file sampah di HP gw — cache, tmp, log, APK lama.")
    }

    /**
     * Cancel running agent.
     */
    fun cancelAgent() {
        agentJob?.cancel()
        agentJob = null
        _uiState.value = UiState.Ready
        showStorageSuggestions()
    }

    /**
     * Go back to ready state.
     */
    fun resetToReady() {
        _agentSteps.value = emptyList()
        _uiState.value = UiState.Ready
    }

    /**
     * Clear chat history and restart greeting.
     */
    fun clearChat() {
        agentJob?.cancel()
        agentJob = null
        greetingJob?.cancel()
        startNewSession()
        conversation.clear()
        _chatMessages.value = emptyList()
        _agentSteps.value = emptyList()
        clearSuggestions()
        greetingJob = viewModelScope.launch {
            startGreeting()
        }
    }

    private fun startNewSession() {
        sessionId = UUID.randomUUID().toString()
        sessionTitle = ""
        _currentSessionId.value = sessionId
    }

    /**
     * Simpan percakapan aktif ke riwayat. Baru dipanggil setelah user mengirim permintaan,
     * jadi sesi yang isinya cuma sapaan tidak ikut tersimpan.
     */
    private fun persistSession() {
        val session = ChatSession(
            id = sessionId,
            title = sessionTitle,
            updatedAt = System.currentTimeMillis(),
            messages = _chatMessages.value,
            conversation = conversation.toList()
        )
        viewModelScope.launch {
            _chatSessions.value = withContext(historyDispatcher) {
                runCatching { history.save(session) }
                    .onFailure { Log.e(TAG, "Gagal menyimpan riwayat chat", it) }
                history.list()
            }
        }
    }

    /**
     * Buka lagi percakapan lama dari riwayat dan lanjutkan dari sana.
     */
    fun openChatSession(id: String) {
        if (id == sessionId) return
        agentJob?.cancel()
        agentJob = null
        greetingJob?.cancel()
        viewModelScope.launch {
            val session = withContext(historyDispatcher) { history.load(id) } ?: return@launch
            sessionId = session.id
            sessionTitle = session.title
            _currentSessionId.value = sessionId
            conversation.clear()
            conversation.addAll(session.conversation)
            _agentSteps.value = emptyList()
            _chatMessages.value = session.messages
            _uiState.value = UiState.Ready
            showStorageSuggestions()
        }
    }

    fun deleteChatSession(id: String) {
        viewModelScope.launch {
            _chatSessions.value = withContext(historyDispatcher) {
                history.delete(id)
                history.list()
            }
        }
        if (id == sessionId) clearChat()
    }

    // UI State definitions
    sealed class UiState {
        data object Loading : UiState()
        data object Onboarding : UiState()
        data object Ready : UiState()
        data class AgentRunning(val message: String, val steps: List<AgentStep>) : UiState()
        data class AgentResult(val result: com.aicleaner.ai.AgentResult) : UiState()
        data class Error(val message: String) : UiState()
    }

    private fun getOrCreateInstallId(): String {
        val existing = prefs.getString(KEY_INSTALL_ID, "") ?: ""
        if (existing.isNotBlank()) return existing

        val created = UUID.randomUUID().toString()
        prefs.edit().putString(KEY_INSTALL_ID, created).apply()
        return created
    }

    private fun normalizeServerUrl(url: String): String = ProviderConfig.normalizeServerUrl(url)

    private fun updateQuotaSnapshot(quota: QuotaStatus) {
        _quotaRemaining.value = quota.remaining
        _quotaTotal.value = quota.total
        _isPremium.value = quota.isPremium
        prefs.edit()
            .putInt(KEY_QUOTA_REMAINING, quota.remaining)
            .putInt(KEY_QUOTA_TOTAL, quota.total)
            .putBoolean(KEY_IS_PREMIUM, quota.isPremium)
            .putString(KEY_QUOTA_RESET_AT, quota.resetAt ?: "")
            .apply()
    }

    private fun formatUserFacingError(message: String): String {
        return when {
            message.contains("402") || message.contains("quota_exceeded", ignoreCase = true) ->
                "Kuota gratis hari ini habis. Upgrade premium buat lanjut unlimited."
            message.contains("429") || message.contains("rate_limited", ignoreCase = true) ->
                "Kebanyakan request bentar ini. Tunggu sebentar, terus coba lagi."
            message.contains("invalid_session", ignoreCase = true) ->
                "Sesi login lo udah habis, jadi gw keluarin dulu. Masuk lagi lewat Pengaturan kalau mau pakai akun."
            message.contains("401") || message.contains("install id", ignoreCase = true) ->
                "Sesi app belum valid. Tutup-buka app, lalu coba lagi."
            else -> "Error: $message"
        }
    }
}
