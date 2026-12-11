package com.aicleaner.ui.screens

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ListAlt
import androidx.compose.material.icons.automirrored.outlined.ManageSearch
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aicleaner.ai.AgentStep
import com.aicleaner.ai.StepType
import com.aicleaner.auth.Account
import com.aicleaner.auth.requestGoogleIdToken
import com.aicleaner.history.ChatSessionSummary
import com.aicleaner.ui.theme.*
import com.aicleaner.viewmodel.ChatMessage
import com.aicleaner.viewmodel.MainViewModel
import androidx.credentials.exceptions.GetCredentialCancellationException
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private val CardShape = RoundedCornerShape(28.dp)
private val GroupShape = RoundedCornerShape(24.dp)
private val PillShape = RoundedCornerShape(999.dp)

// ==================== MOTION ====================
// Semua gerak pakai spring dan digambar lewat graphicsLayer (tanpa recomposition/relayout per frame),
// jadi mengikuti refresh rate layar: 60, 90, atau 120 Hz.

private fun <T> softSpring() = spring<T>(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow)
private fun <T> snappySpring() = spring<T>(dampingRatio = 0.7f, stiffness = Spring.StiffnessMedium)

/** Mengecil sedikit saat ditekan, memantul balik saat dilepas. */
@Composable
private fun Modifier.pressScale(interactionSource: InteractionSource): Modifier {
    val pressed by interactionSource.collectIsPressedAsState()
    val scale = animateFloatAsState(
        targetValue = if (pressed) 0.94f else 1f,
        animationSpec = snappySpring(),
        label = "pressScale"
    )
    return graphicsLayer {
        scaleX = scale.value
        scaleY = scale.value
    }
}

/** Muncul sekali: pudar masuk sambil naik sedikit. */
@Composable
private fun Modifier.enterOnce(animate: Boolean): Modifier {
    val progress = remember { Animatable(if (animate) 0f else 1f) }
    LaunchedEffect(Unit) {
        progress.animateTo(1f, softSpring())
    }
    return graphicsLayer {
        val p = progress.value
        alpha = p.coerceIn(0f, 1f)
        translationY = (1f - p) * 28.dp.toPx()
        val s = 0.97f + 0.03f * p
        scaleX = s
        scaleY = s
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    viewModel: MainViewModel,
    hasStoragePermission: Boolean,
    onRequestPermission: () -> Unit,
    onStartPremiumPurchase: () -> Unit = {}
) {
    val uiState by viewModel.uiState.collectAsState()
    val chatMessages by viewModel.chatMessages.collectAsState()
    val suggestions by viewModel.suggestions.collectAsState()
    val pendingActions by viewModel.pendingActions.collectAsState()
    val isPremium by viewModel.isPremium.collectAsState()
    val quotaRemaining by viewModel.quotaRemaining.collectAsState()
    val quotaTotal by viewModel.quotaTotal.collectAsState()
    val isAgentRunning = uiState is MainViewModel.UiState.AgentRunning
    var showSettingsDialog by remember { mutableStateOf(false) }
    var showPremiumDialog by remember { mutableStateOf(false) }
    var showHistorySheet by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        // Header mengambang di atas konten: chat menggulir lewat di bawahnya sampai ke balik status bar.
        val statusBarHeight = padding.calculateTopPadding()
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = padding.calculateBottomPadding())
                .consumeWindowInsets(padding)
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                when {
                    !hasStoragePermission -> PermissionScreen(onRequestPermission)
                    else -> {
                        when (uiState) {
                            is MainViewModel.UiState.Loading -> {
                                LoadingState()
                            }
                            else -> {
                                ChatScreen(
                                    messages = chatMessages,
                                    suggestions = suggestions,
                                    pendingActions = pendingActions,
                                    hasApiKey = viewModel.hasApiKey(),
                                    isOnboarding = uiState is MainViewModel.UiState.Onboarding,
                                    isPremium = isPremium,
                                    quotaRemaining = quotaRemaining,
                                    quotaTotal = quotaTotal,
                                    onSendMessage = { viewModel.runAgent(it) },
                                    onSetName = { viewModel.setUserName(it) },
                                    onSuggestionTap = { viewModel.onSuggestionTap(it) },
                                    onConfirmAction = { viewModel.confirmPendingAction(it) },
                                    onCancelAction = { viewModel.cancelPendingAction(it) },
                                    onUpgrade = { showPremiumDialog = true },
                                    isAgentRunning = isAgentRunning,
                                    onCancel = { viewModel.cancelAgent() },
                                    topInset = statusBarHeight + HeaderHeight
                                )
                            }
                        }
                    }
                }
            }

            BeresinHeader(
                isPremium = isPremium,
                quotaRemaining = quotaRemaining,
                quotaTotal = quotaTotal,
                isAgentRunning = isAgentRunning,
                hasMessages = chatMessages.isNotEmpty(),
                onPremiumClick = { showPremiumDialog = true },
                onClearChat = { viewModel.clearChat() },
                onSettingsClick = { showSettingsDialog = true },
                onHistoryClick = { showHistorySheet = true },
                statusBarHeight = statusBarHeight,
                modifier = Modifier.align(Alignment.TopCenter)
            )
        }
    }

    // Settings Dialog
    if (showSettingsDialog) {
        val account by viewModel.account.collectAsState()
        val isSigningIn by viewModel.isSigningIn.collectAsState()
        val authError by viewModel.authError.collectAsState()
        val activity = LocalContext.current as? Activity
        val scope = rememberCoroutineScope()
        SettingsDialog(
            account = account,
            googleSignInAvailable = viewModel.isGoogleSignInAvailable(),
            isSigningIn = isSigningIn,
            authError = authError,
            onGoogleSignIn = {
                viewModel.clearAuthError()
                if (activity != null) {
                    scope.launch {
                        try {
                            viewModel.signInWithGoogle(
                                requestGoogleIdToken(activity, viewModel.getGoogleClientId())
                            )
                        } catch (e: GetCredentialCancellationException) {
                            // User menutup pemilih akun: bukan error
                        } catch (e: Exception) {
                            viewModel.onGoogleSignInFailed("Login Google gagal. Coba lagi.")
                        }
                    }
                }
            },
            onSignOut = { viewModel.signOut() },
            currentProvider = viewModel.getProviderType(),
            currentKey = viewModel.getApiKey(),
            currentModel = viewModel.getModel(),
            currentBaseUrl = viewModel.getBaseUrl(),
            onDismiss = { showSettingsDialog = false },
            onSave = { provider, key, model, baseUrl ->
                viewModel.saveConfig(provider, key, model, baseUrl)
                showSettingsDialog = false
            }
        )
    }

    if (showHistorySheet) {
        val chatSessions by viewModel.chatSessions.collectAsState()
        val currentSessionId by viewModel.currentSessionId.collectAsState()
        HistorySheet(
            sessions = chatSessions,
            currentSessionId = currentSessionId,
            onOpen = {
                viewModel.openChatSession(it)
                showHistorySheet = false
            },
            onDelete = { viewModel.deleteChatSession(it) },
            onDismiss = { showHistorySheet = false }
        )
    }

    if (showPremiumDialog) {
        PremiumDialog(
            installId = viewModel.getInstallId(),
            onStartBilling = onStartPremiumPurchase,
            onDismiss = { showPremiumDialog = false },
            onSaveToken = {
                viewModel.savePremiumToken(it)
                showPremiumDialog = false
            }
        )
    }
}

private val HeaderHeight = 64.dp

@Composable
fun BeresinHeader(
    isPremium: Boolean,
    quotaRemaining: Int,
    quotaTotal: Int,
    isAgentRunning: Boolean,
    hasMessages: Boolean,
    onPremiumClick: () -> Unit,
    onClearChat: () -> Unit,
    onSettingsClick: () -> Unit,
    onHistoryClick: () -> Unit,
    modifier: Modifier = Modifier,
    statusBarHeight: Dp = 0.dp
) {
    val background = MaterialTheme.colorScheme.background
    Box(
        modifier = modifier
            .fillMaxWidth()
            // Kabut tipis supaya teks chat yang lewat di bawah tombol memudar, bukan terpotong
            .background(
                Brush.verticalGradient(
                    0f to background,
                    0.45f to background.copy(alpha = 0.82f),
                    1f to background.copy(alpha = 0f)
                )
            )
            .padding(top = statusBarHeight)
            .height(HeaderHeight + 14.dp)
            .padding(horizontal = 16.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(HeaderHeight)
        ) {
            // Pengaturan dan riwayat dalam satu kapsul, seimbang dengan kapsul kanan
            Surface(
                modifier = Modifier.align(Alignment.CenterStart),
                shape = PillShape,
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 3.dp
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    HeaderIconButton(
                        icon = Icons.Outlined.Tune,
                        contentDescription = "Settings",
                        floating = false,
                        onClick = onSettingsClick
                    )
                    HeaderIconButton(
                        icon = Icons.Outlined.History,
                        contentDescription = "History",
                        floating = false,
                        onClick = onHistoryClick
                    )
                }
            }

            // Judul mengambang
            Surface(
                modifier = Modifier.align(Alignment.Center),
                shape = PillShape,
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 3.dp
            ) {
                Column(
                    modifier = Modifier
                        .height(48.dp)
                        .padding(horizontal = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        "Beresin",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.sp
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StatusPill(
                            text = if (isAgentRunning) "Running" else "Ready",
                            color = if (isAgentRunning) Clay else AccentGreen
                        )
                        Text(
                            " · " + if (isPremium) "Premium" else "$quotaRemaining/$quotaTotal",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Dua tombol kanan dalam satu kapsul mengambang
            Surface(
                modifier = Modifier.align(Alignment.CenterEnd),
                shape = PillShape,
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 3.dp
            ) {
                Row(
                    modifier = Modifier
                        .animateContentSize(softSpring())
                        .padding(horizontal = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AnimatedVisibility(
                        visible = hasMessages,
                        enter = fadeIn(softSpring()) + scaleIn(snappySpring(), initialScale = 0.6f),
                        exit = fadeOut(softSpring()) + scaleOut(softSpring(), targetScale = 0.6f)
                    ) {
                        HeaderIconButton(
                            icon = Icons.Outlined.Refresh,
                            contentDescription = "New chat",
                            floating = false,
                            onClick = onClearChat
                        )
                    }
                    HeaderIconButton(
                        icon = Icons.Outlined.WorkspacePremium,
                        selected = isPremium,
                        contentDescription = "Premium",
                        floating = false,
                        onClick = onPremiumClick
                    )
                }
            }
        }
    }
}

@Composable
private fun HeaderIconButton(
    icon: ImageVector,
    contentDescription: String,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    floating: Boolean = true,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    Surface(
        onClick = onClick,
        modifier = modifier
            .pressScale(interactionSource)
            .size(48.dp),
        shape = CircleShape,
        color = if (floating) MaterialTheme.colorScheme.surface else Color.Transparent,
        shadowElevation = if (floating) 3.dp else 0.dp,
        interactionSource = interactionSource
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                icon,
                contentDescription = contentDescription,
                tint = if (selected) Clay else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@Composable
private fun StatusPill(text: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun LoadingState() {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(
                modifier = Modifier.size(32.dp),
                strokeWidth = 2.5.dp,
                color = Clay
            )
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                "Booting Dora",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

// ==================== PERMISSION SCREEN ====================

@Composable
fun PermissionScreen(onRequestPermission: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Surface(
            modifier = Modifier.size(88.dp),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surface,
            shadowElevation = 3.dp
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    Icons.Outlined.FolderOpen,
                    contentDescription = null,
                    modifier = Modifier.size(40.dp),
                    tint = Clay
                )
            }
        }
        Spacer(modifier = Modifier.height(24.dp))
        Text(
            "Storage access",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.sp
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            "Dora butuh akses file supaya bisa scan, sortir, dan ngerapihin storage lo.",
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(32.dp))
        Button(
            onClick = onRequestPermission,
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp),
            shape = PillShape
        ) {
            Icon(Icons.Outlined.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text("Izinkan Akses", fontSize = 16.sp)
        }
    }
}

// ==================== CHAT SCREEN ====================

@Composable
fun ChatScreen(
    messages: List<ChatMessage>,
    suggestions: List<String>,
    pendingActions: List<com.aicleaner.tools.PendingToolAction>,
    hasApiKey: Boolean,
    isOnboarding: Boolean,
    isPremium: Boolean,
    quotaRemaining: Int = 20,
    quotaTotal: Int = 20,
    onSendMessage: (String) -> Unit,
    onSetName: (String) -> Unit,
    onSuggestionTap: (String) -> Unit,
    onConfirmAction: (String) -> Unit,
    onCancelAction: (String) -> Unit,
    onUpgrade: () -> Unit,
    isAgentRunning: Boolean = false,
    onCancel: (() -> Unit)? = null,
    topInset: Dp = 0.dp
) {
    var inputText by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    val context = LocalContext.current

    // Pesan yang sudah ada saat layar dibuka tidak dianimasikan; hanya yang baru datang.
    val shownMessages = remember { messages.indices.toMutableSet() }

    // Auto-scroll to bottom when new messages arrive
    LaunchedEffect(messages.size, isAgentRunning) {
        if (messages.isEmpty()) {
            shownMessages.clear()
        } else {
            listState.animateScrollToItem(if (isAgentRunning) messages.size else messages.lastIndex)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding()
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = topInset + 8.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (messages.isEmpty()) {
                item(key = "hero") {
                    Box(modifier = Modifier.animateItem().enterOnce(animate = true)) {
                        EmptyChatHero(isOnboarding = isOnboarding)
                    }
                }
            }

            itemsIndexed(messages, key = { index, _ -> index }) { index, message ->
                val isNew = remember { shownMessages.add(index) }
                Box(modifier = Modifier.animateItem().enterOnce(animate = isNew)) {
                when (message) {
                    is ChatMessage.User -> {
                        UserBubble(text = message.text)
                    }
                    is ChatMessage.Agent -> {
                        AgentBubble(
                            text = message.text,
                            steps = message.steps,
                            success = message.success,
                            onCopy = { text ->
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                clipboard.setPrimaryClip(ClipData.newPlainText("Beresin", text))
                                Toast.makeText(context, "Disalin!", Toast.LENGTH_SHORT).show()
                            }
                        )
                    }
                    is ChatMessage.System -> {
                        SystemMessage(text = message.text)
                    }
                }
                }
            }

            // Agent running indicator
            if (isAgentRunning) {
                item(key = "typing") {
                    Box(modifier = Modifier.animateItem().enterOnce(animate = true)) {
                        AgentTypingIndicator()
                    }
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .animateContentSize(softSpring())
                .padding(top = 4.dp, bottom = 6.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            PendingActionPanel(
                actions = pendingActions,
                onConfirm = onConfirmAction,
                onCancel = onCancelAction
            )

            AnimatedVisibility(
                visible = isAgentRunning && onCancel != null,
                enter = fadeIn(softSpring()) + expandVertically(softSpring()),
                exit = fadeOut(softSpring()) + shrinkVertically(softSpring())
            ) {
                RunningControl(onCancel = { onCancel?.invoke() })
            }

            AnimatedVisibility(
                visible = suggestions.isNotEmpty() && !isAgentRunning,
                enter = fadeIn(softSpring()) + slideInVertically(softSpring()) { it / 2 },
                exit = fadeOut(softSpring())
            ) {
                SuggestionChips(
                    suggestions = suggestions,
                    onTap = onSuggestionTap
                )
            }

            if (isOnboarding) {
                NameInputField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    onSubmit = {
                        if (inputText.isNotBlank()) {
                            onSetName(inputText.trim())
                            inputText = ""
                        }
                    }
                )
            } else {
                ChatInputField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    onSend = {
                        if (inputText.isNotBlank()) {
                            onSendMessage(inputText.trim())
                            inputText = ""
                        }
                    },
                    isEnabled = !isAgentRunning && hasApiKey
                )
            }

            QuotaBar(
                remaining = quotaRemaining,
                total = quotaTotal,
                isPremium = isPremium,
                onUpgrade = onUpgrade
            )
        }
    }
}

@Composable
private fun EmptyChatHero(isOnboarding: Boolean) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 56.dp, bottom = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            Icons.Outlined.AutoAwesome,
            contentDescription = null,
            tint = Clay,
            modifier = Modifier.size(40.dp)
        )
        Spacer(modifier = Modifier.height(20.dp))
        Text(
            if (isOnboarding) "Kenalan dulu" else "Command center storage lo",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            letterSpacing = 0.sp
        )
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            if (isOnboarding) {
                "Dora bakal pakai nama ini buat ngobrol lebih natural."
            } else {
                "Scan, sortir, rapihin, dan eksekusi file tetap minta izin lo dulu."
            },
            modifier = Modifier.widthIn(max = 310.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun RunningControl(onCancel: () -> Unit) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        shape = PillShape,
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 2.dp
    ) {
        Row(
            modifier = Modifier.padding(start = 18.dp, end = 6.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                strokeWidth = 2.dp,
                color = Clay
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                "Dora lagi jalanin request",
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            TextButton(onClick = onCancel) {
                Text("Stop", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

// ==================== QUOTA BAR ====================

@Composable
fun QuotaBar(
    remaining: Int,
    total: Int,
    isPremium: Boolean,
    onUpgrade: () -> Unit
) {
    val low = !isPremium && remaining <= 3

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            if (isPremium) "Premium aktif" else "Sisa $remaining chat dari $total hari ini",
            style = MaterialTheme.typography.labelSmall,
            color = if (low) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (low) {
            Text(
                "Upgrade",
                modifier = Modifier
                    .padding(start = 8.dp)
                    .clip(PillShape)
                    .clickable(onClick = onUpgrade)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = Clay
            )
        }
    }
}

@Composable
fun PendingActionPanel(
    actions: List<com.aicleaner.tools.PendingToolAction>,
    onConfirm: (String) -> Unit,
    onCancel: (String) -> Unit
) {
    if (actions.isEmpty()) return

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        actions.forEach { action ->
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = GroupShape,
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 3.dp
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Outlined.Warning,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            action.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        action.details,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Button(
                            onClick = { onConfirm(action.id) },
                            modifier = Modifier.weight(1f),
                            shape = PillShape
                        ) {
                            Icon(Icons.Outlined.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Izinkan")
                        }
                        OutlinedButton(
                            onClick = { onCancel(action.id) },
                            modifier = Modifier.weight(1f),
                            shape = PillShape
                        ) {
                            Text("Batal")
                        }
                    }
                }
            }
        }
    }
}

// ==================== SUGGESTION CHIPS ====================

@Composable
fun SuggestionChips(
    suggestions: List<String>,
    onTap: (String) -> Unit
) {
    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        // Padding vertikal memberi ruang bayangan chip supaya tidak terpotong
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(suggestions) { suggestion ->
            SuggestionChip(
                text = suggestion,
                onClick = { onTap(suggestion) }
            )
        }
    }
}

@Composable
fun SuggestionChip(
    text: String,
    onClick: () -> Unit
) {
    val icon = remember(text) { suggestionIcon(text) }
    val interactionSource = remember { MutableInteractionSource() }
    Surface(
        onClick = onClick,
        modifier = Modifier.pressScale(interactionSource),
        shape = PillShape,
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 2.dp,
        interactionSource = interactionSource
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

private fun suggestionIcon(text: String): ImageVector {
    val lower = text.lowercase()
    return when {
        lower.contains("scan") -> Icons.Outlined.Radar
        lower.contains("duplikat") -> Icons.Outlined.ContentCopy
        lower.contains("rapih") || lower.contains("folder") -> Icons.Outlined.FolderCopy
        lower.contains("bersih") || lower.contains("sampah") || lower.contains("clean") -> Icons.Outlined.CleaningServices
        lower.contains("detail") -> Icons.AutoMirrored.Outlined.ListAlt
        else -> Icons.Outlined.AutoAwesome
    }
}

// ==================== INPUT BAR ====================

@Composable
private fun inputBarColors() = TextFieldDefaults.colors(
    focusedContainerColor = Color.Transparent,
    unfocusedContainerColor = Color.Transparent,
    disabledContainerColor = Color.Transparent,
    focusedIndicatorColor = Color.Transparent,
    unfocusedIndicatorColor = Color.Transparent,
    disabledIndicatorColor = Color.Transparent,
    cursorColor = Clay
)

/** Pil putih melayang berisi kolom teks dan satu tombol bulat gelap di kanan. */
@Composable
private fun InputBar(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    enabled: Boolean,
    singleLine: Boolean,
    imeAction: ImeAction,
    onSubmit: () -> Unit,
    submitIcon: ImageVector,
    submitDescription: String
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        shape = CardShape,
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 4.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 6.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier.weight(1f),
                placeholder = {
                    Text(
                        placeholder,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                textStyle = MaterialTheme.typography.bodyLarge,
                enabled = enabled,
                singleLine = singleLine,
                maxLines = if (singleLine) 1 else 4,
                keyboardOptions = KeyboardOptions(imeAction = imeAction),
                keyboardActions = KeyboardActions(onSend = { onSubmit() }, onDone = { onSubmit() }),
                colors = inputBarColors()
            )

            val canSubmit = enabled && value.isNotBlank()
            val submitSource = remember { MutableInteractionSource() }
            val submitContainer by animateColorAsState(
                if (canSubmit) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                animationSpec = softSpring(),
                label = "submitContainer"
            )
            val submitContent by animateColorAsState(
                if (canSubmit) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                animationSpec = softSpring(),
                label = "submitContent"
            )
            FilledIconButton(
                onClick = onSubmit,
                enabled = canSubmit,
                modifier = Modifier
                    .pressScale(submitSource)
                    .size(40.dp),
                shape = CircleShape,
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = submitContainer,
                    contentColor = submitContent,
                    disabledContainerColor = submitContainer,
                    disabledContentColor = submitContent
                ),
                interactionSource = submitSource
            ) {
                Icon(
                    submitIcon,
                    contentDescription = submitDescription,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
fun NameInputField(
    value: String,
    onValueChange: (String) -> Unit,
    onSubmit: () -> Unit
) {
    InputBar(
        value = value,
        onValueChange = onValueChange,
        placeholder = "Ketik nama lo...",
        enabled = true,
        singleLine = true,
        imeAction = ImeAction.Done,
        onSubmit = onSubmit,
        submitIcon = Icons.Outlined.Check,
        submitDescription = "Submit"
    )
}

@Composable
fun ChatInputField(
    value: String,
    onValueChange: (String) -> Unit,
    onSend: () -> Unit,
    isEnabled: Boolean
) {
    InputBar(
        value = value,
        onValueChange = onValueChange,
        placeholder = if (isEnabled) "Kasih perintah ke Dora..." else "Tunggu Dora selesai...",
        enabled = isEnabled,
        singleLine = false,
        imeAction = ImeAction.Send,
        onSubmit = onSend,
        submitIcon = Icons.Outlined.ArrowUpward,
        submitDescription = "Send"
    )
}

// ==================== CHAT BUBBLES ====================

@Composable
fun UserBubble(text: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 48.dp),
        horizontalArrangement = Arrangement.End
    ) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            shadowElevation = 1.dp
        ) {
            Text(
                text = text,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.bodyLarge
            )
        }
    }
}

@Composable
fun AgentBubble(
    text: String,
    steps: List<AgentStep> = emptyList(),
    success: Boolean = true,
    onCopy: ((String) -> Unit)? = null
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = CardShape,
        color = MaterialTheme.colorScheme.surfaceVariant
    ) {
        Column(modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 10.dp)) {
            // Show steps summary if there are tool calls
            val toolSteps = steps.filter { it.type == StepType.TOOL_CALL }
            if (toolSteps.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Outlined.Terminal,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        "${toolSteps.size} operasi",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
            }

            // Main response text
            Text(
                text = text,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                lineHeight = 24.sp
            )

            // Success/failure indicator
            if (!success) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    "Selesai dengan catatan",
                    style = MaterialTheme.typography.labelMedium,
                    color = Clay
                )
            }

            // Copy button
            if (onCopy != null && text.isNotBlank()) {
                TextButton(
                    onClick = { onCopy(text) },
                    modifier = Modifier.align(Alignment.End),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                ) {
                    Icon(
                        Icons.Outlined.ContentCopy,
                        contentDescription = "Salin",
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        "Salin",
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            } else {
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }
}

@Composable
fun SystemMessage(text: String) {
    Text(
        text = text,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 4.dp),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center
    )
}

@Composable
fun AgentTypingIndicator() {
    val infiniteTransition = rememberInfiniteTransition(label = "typing")

    Row(modifier = Modifier.fillMaxWidth()) {
        Surface(
            shape = PillShape,
            color = MaterialTheme.colorScheme.surfaceVariant
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                repeat(3) { index ->
                    // Tiap titik berdenyut bergantian (gelombang), bukan loncat
                    val pulse = infiniteTransition.animateFloat(
                        initialValue = 0f,
                        targetValue = 1f,
                        animationSpec = infiniteRepeatable(
                            animation = tween(520, easing = FastOutSlowInEasing),
                            repeatMode = RepeatMode.Reverse,
                            initialStartOffset = StartOffset(index * 160)
                        ),
                        label = "dot$index"
                    )
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .graphicsLayer {
                                alpha = 0.3f + 0.7f * pulse.value
                                translationY = -3.dp.toPx() * pulse.value
                            }
                            .clip(CircleShape)
                            .background(Clay)
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    "Dora lagi mikir...",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

// ==================== SHEETS ====================

/** Lembar bawah bergaya kartu: pegangan, judul di tengah, aksi di kiri-kanan. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BeresinSheet(
    title: String,
    dismissLabel: String,
    confirmLabel: String,
    confirmEnabled: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = Modifier.statusBarsPadding(),
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
        containerColor = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
        ) {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.align(Alignment.CenterStart),
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                )
            ) {
                Text(dismissLabel)
            }
            Text(
                title,
                modifier = Modifier.align(Alignment.Center),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Surface(
                onClick = onConfirm,
                enabled = confirmEnabled,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 4.dp),
                shape = PillShape,
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = if (confirmEnabled) 2.dp else 0.dp
            ) {
                Text(
                    confirmLabel,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = if (confirmEnabled) MaterialTheme.colorScheme.onSurface
                        else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
            content = content
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HistorySheet(
    sessions: List<ChatSessionSummary>,
    currentSessionId: String,
    onOpen: (String) -> Unit,
    onDelete: (String) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = Modifier.statusBarsPadding(),
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
        containerColor = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
        ) {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.align(Alignment.CenterStart),
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                )
            ) {
                Text("Tutup")
            }
            Text(
                "Riwayat chat",
                modifier = Modifier.align(Alignment.Center),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
        }

        if (sessions.isEmpty()) {
            Text(
                "Belum ada riwayat. Chat yang lo kirim bakal muncul di sini.",
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 32.dp, vertical = 48.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(sessions, key = { it.id }) { session ->
                    HistoryRow(
                        session = session,
                        isCurrent = session.id == currentSessionId,
                        onOpen = { onOpen(session.id) },
                        onDelete = { onDelete(session.id) },
                        modifier = Modifier.animateItem()
                    )
                }
            }
        }
    }
}

@Composable
private fun HistoryRow(
    session: ChatSessionSummary,
    isCurrent: Boolean,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    // Hapus butuh dua ketukan: ketukan pertama cuma minta konfirmasi
    var confirmDelete by remember { mutableStateOf(false) }
    Surface(
        onClick = onOpen,
        modifier = modifier.fillMaxWidth(),
        shape = GroupShape,
        color = MaterialTheme.colorScheme.surface
    ) {
        Row(
            modifier = Modifier.padding(start = 18.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    session.title.ifBlank { "Chat tanpa judul" },
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    buildString {
                        if (isCurrent) append("Sedang dibuka · ")
                        append(formatHistoryTime(session.updatedAt))
                        append(" · ${session.messageCount} pesan")
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isCurrent) Clay else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (confirmDelete) {
                TextButton(
                    onClick = onDelete,
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    Text("Hapus?", fontWeight = FontWeight.SemiBold)
                }
            } else {
                IconButton(onClick = { confirmDelete = true }) {
                    Icon(
                        Icons.Outlined.DeleteOutline,
                        contentDescription = "Hapus chat",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

private fun formatHistoryTime(timestamp: Long): String {
    val locale = Locale("id", "ID")
    val now = Calendar.getInstance()
    val then = Calendar.getInstance().apply { timeInMillis = timestamp }
    val sameYear = now.get(Calendar.YEAR) == then.get(Calendar.YEAR)
    val sameDay = sameYear && now.get(Calendar.DAY_OF_YEAR) == then.get(Calendar.DAY_OF_YEAR)
    val pattern = when {
        sameDay -> "'Hari ini' HH.mm"
        sameYear -> "d MMM, HH.mm"
        else -> "d MMM yyyy"
    }
    return SimpleDateFormat(pattern, locale).format(Date(timestamp))
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text,
        modifier = Modifier.padding(start = 16.dp, top = 18.dp, bottom = 8.dp),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun GroupCard(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = GroupShape,
        color = MaterialTheme.colorScheme.surface
    ) {
        Column(content = content)
    }
}

@Composable
private fun sheetFieldColors() = TextFieldDefaults.colors(
    focusedContainerColor = MaterialTheme.colorScheme.surface,
    unfocusedContainerColor = MaterialTheme.colorScheme.surface,
    focusedIndicatorColor = Color.Transparent,
    unfocusedIndicatorColor = Color.Transparent,
    focusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
    cursorColor = Clay
)

// ==================== SETTINGS DIALOG ====================

@Composable
fun SettingsDialog(
    account: Account?,
    googleSignInAvailable: Boolean,
    isSigningIn: Boolean,
    authError: String?,
    onGoogleSignIn: () -> Unit,
    onSignOut: () -> Unit,
    currentProvider: String,
    currentKey: String,
    currentModel: String,
    currentBaseUrl: String,
    onDismiss: () -> Unit,
    onSave: (provider: String, key: String, model: String, baseUrl: String) -> Unit
) {
    var provider by remember { mutableStateOf(currentProvider) }
    var key by remember { mutableStateOf(currentKey) }
    var model by remember { mutableStateOf(currentModel) }
    var baseUrl by remember { mutableStateOf(currentBaseUrl) }
    var showKey by remember { mutableStateOf(false) }

    BeresinSheet(
        title = "Pengaturan AI",
        dismissLabel = "Batal",
        confirmLabel = "Simpan",
        confirmEnabled = when (provider) {
            "mimo" -> true
            else -> key.isNotBlank()
        },
        onDismiss = onDismiss,
        onConfirm = { onSave(provider, key, model, baseUrl) }
    ) {
        SectionLabel("Akun")
        AccountSection(
            account = account,
            googleSignInAvailable = googleSignInAvailable,
            isSigningIn = isSigningIn,
            authError = authError,
            onGoogleSignIn = onGoogleSignIn,
            onSignOut = onSignOut
        )

        SectionLabel("Provider")

        val providers = listOf(
            "mimo" to "Beresin MiMo",
            "openai" to "OpenAI GPT",
            "claude" to "Claude",
            "deepseek" to "DeepSeek",
            "custom" to "Custom API"
        )

        GroupCard {
            providers.forEachIndexed { index, (id, label) ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { provider = id }
                        .padding(horizontal = 18.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        providerIcon(id),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(14.dp))
                    Text(
                        label,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyLarge
                    )
                    AnimatedVisibility(
                        visible = provider == id,
                        enter = fadeIn(softSpring()) + scaleIn(snappySpring(), initialScale = 0.4f),
                        exit = fadeOut(softSpring()) + scaleOut(softSpring(), targetScale = 0.4f)
                    ) {
                        Icon(
                            Icons.Outlined.Check,
                            contentDescription = "Dipilih",
                            tint = Clay,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                if (index < providers.lastIndex) {
                    HorizontalDivider(
                        modifier = Modifier.padding(start = 52.dp),
                        color = MaterialTheme.colorScheme.outlineVariant
                    )
                }
            }
        }

        SectionLabel("Model & koneksi")

        Column(
            modifier = Modifier.animateContentSize(softSpring()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            TextField(
                value = model,
                onValueChange = { model = it },
                label = { Text("Model (opsional)") },
                placeholder = {
                    Text(when (provider) {
                        "mimo" -> "MiMo-2.5-Pro"
                        "openai" -> "gpt-4o"
                        "claude" -> "claude-sonnet-4-20250514"
                        "deepseek" -> "deepseek-chat"
                        else -> "model-name"
                    })
                },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                shape = RoundedCornerShape(20.dp),
                colors = sheetFieldColors()
            )

            if (provider == "mimo" || provider == "custom") {
                TextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it },
                    label = { Text(if (provider == "mimo") "Server URL" else "API URL") },
                    placeholder = {
                        Text(if (provider == "mimo") "http://your-beresin-server:3000"
                             else "https://api.example.com/v1")
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    shape = RoundedCornerShape(20.dp),
                    colors = sheetFieldColors()
                )
            }

            if (provider != "mimo" || baseUrl.contains("https://")) {
                TextField(
                    value = key,
                    onValueChange = { key = it },
                    label = { Text("API Key") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    shape = RoundedCornerShape(20.dp),
                    colors = sheetFieldColors(),
                    visualTransformation = if (showKey) VisualTransformation.None
                        else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showKey = !showKey }) {
                            Icon(
                                if (showKey) Icons.Outlined.VisibilityOff
                                else Icons.Outlined.Visibility,
                                contentDescription = null
                            )
                        }
                    }
                )
            }
        }

        Text(
            when (provider) {
                "mimo" -> "User tidak perlu API key. Server Beresin yang pegang provider key, quota, dan premium."
                "openai" -> "Get key: platform.openai.com"
                "claude" -> "Get key: console.anthropic.com"
                "deepseek" -> "Get key: platform.deepseek.com"
                else -> "Masukkan URL dan API key custom provider"
            },
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun AccountSection(
    account: Account?,
    googleSignInAvailable: Boolean,
    isSigningIn: Boolean,
    authError: String?,
    onGoogleSignIn: () -> Unit,
    onSignOut: () -> Unit
) {
    Column(modifier = Modifier.animateContentSize(softSpring())) {
        if (account != null) {
            GroupCard {
                Row(
                    modifier = Modifier.padding(start = 18.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Outlined.AccountCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            account.name.ifBlank { account.email },
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (account.name.isNotBlank()) {
                            Text(
                                account.email,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    TextButton(
                        onClick = onSignOut,
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    ) {
                        Text("Keluar")
                    }
                }
            }
        } else {
            val enabled = googleSignInAvailable && !isSigningIn
            val contentColor = MaterialTheme.colorScheme.onSurface.copy(
                alpha = if (googleSignInAvailable) 1f else 0.4f
            )
            val interactionSource = remember { MutableInteractionSource() }
            Surface(
                onClick = onGoogleSignIn,
                enabled = enabled,
                modifier = Modifier
                    .fillMaxWidth()
                    .pressScale(interactionSource),
                shape = PillShape,
                color = MaterialTheme.colorScheme.surface,
                interactionSource = interactionSource
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (isSigningIn) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = contentColor
                        )
                    } else {
                        Icon(
                            Icons.Outlined.AccountCircle,
                            contentDescription = null,
                            tint = contentColor,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        if (isSigningIn) "Lagi masuk..." else "Masuk dengan Google",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = contentColor
                    )
                }
            }
            Text(
                authError ?: if (googleSignInAvailable) {
                    "Akun baru dibuat otomatis. Kuota dan premium ikut akun lo."
                } else {
                    "Login Google belum diaktifkan di build ini."
                },
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp),
                style = MaterialTheme.typography.labelMedium,
                color = if (authError != null) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun providerIcon(provider: String): ImageVector {
    return when (provider) {
        "mimo" -> Icons.Outlined.AutoAwesome
        "openai" -> Icons.Outlined.Psychology
        "claude" -> Icons.Outlined.ChatBubble
        "deepseek" -> Icons.AutoMirrored.Outlined.ManageSearch
        else -> Icons.Outlined.Api
    }
}

@Composable
fun PremiumDialog(
    installId: String,
    onStartBilling: () -> Unit,
    onDismiss: () -> Unit,
    onSaveToken: (String) -> Unit
) {
    var token by remember { mutableStateOf("") }

    BeresinSheet(
        title = "Beresin Premium",
        dismissLabel = "Nanti",
        confirmLabel = "Aktifkan",
        confirmEnabled = token.isNotBlank(),
        onDismiss = onDismiss,
        onConfirm = { onSaveToken(token) }
    ) {
        SectionLabel("Keuntungan")

        GroupCard {
            Column(
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                PremiumBenefit("Kuota chat lebih longgar")
                PremiumBenefit("Prioritas server MiMo")
                PremiumBenefit("Token divalidasi server, bukan cuma disimpan di app")
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        Button(
            onClick = onStartBilling,
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp),
            shape = PillShape
        ) {
            Icon(Icons.Outlined.ShoppingCart, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text("Beli via Google Play")
        }

        SectionLabel("Sudah punya token?")

        TextField(
            value = token,
            onValueChange = { token = it },
            label = { Text("Premium token") },
            placeholder = { Text("purchase-token / dev token") },
            modifier = Modifier.fillMaxWidth(),
            minLines = 2,
            shape = RoundedCornerShape(20.dp),
            colors = sheetFieldColors()
        )
        Text(
            "Install ID: ${installId.take(8)}...",
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun PremiumBenefit(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            Icons.Outlined.Check,
            contentDescription = null,
            tint = Clay,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

// ==================== ERROR SCREEN ====================

@Composable
fun ErrorScreen(message: String, onRetry: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            Icons.Outlined.ErrorOutline,
            contentDescription = null,
            modifier = Modifier.size(56.dp),
            tint = MaterialTheme.colorScheme.error
        )
        Spacer(modifier = Modifier.height(24.dp))
        Text(
            "Oops!",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Medium
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            message,
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(32.dp))
        Button(
            onClick = onRetry,
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp),
            shape = PillShape
        ) {
            Text("Coba Lagi")
        }
    }
}
