package com.aicleaner.ui.screens

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.ListAlt
import androidx.compose.material.icons.automirrored.outlined.ManageSearch
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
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
import com.aicleaner.viewmodel.AgentMessageKind
import com.aicleaner.viewmodel.ChatMessage
import com.aicleaner.viewmodel.MainViewModel
import com.aicleaner.ui.theme.AppTheme
import com.aicleaner.ui.glass.LiquidGlassAmbient
import com.aicleaner.ui.theme.LocalGlass
import com.aicleaner.ui.theme.glass
import com.aicleaner.ui.theme.glassBackdrop
import com.aicleaner.ui.theme.glassElevation
import com.aicleaner.ui.theme.glassSource
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.aicleaner.proactive.ReminderInterval
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import com.aicleaner.scanner.FileCategory
import androidx.compose.ui.platform.LocalDensity
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.semantics.clearAndSetSemantics
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

internal val CardShape = RoundedCornerShape(28.dp)
internal val GroupShape = RoundedCornerShape(24.dp)
internal val PillShape = RoundedCornerShape(999.dp)

// ==================== MOTION ====================
// Semua gerak pakai spring dan digambar lewat graphicsLayer (tanpa recomposition/relayout per frame),
// jadi mengikuti refresh rate layar: 60, 90, atau 120 Hz.

internal fun <T> softSpring() = spring<T>(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow)
private fun <T> snappySpring() = spring<T>(dampingRatio = 0.7f, stiffness = Spring.StiffnessMedium)

/** Mengecil sedikit saat ditekan, memantul balik saat dilepas. */
@Composable
internal fun Modifier.pressScale(interactionSource: InteractionSource): Modifier {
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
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
    val storage by viewModel.storage.collectAsState()
    val scanProgress by viewModel.scanProgress.collectAsState()
    val chatSessions by viewModel.chatSessions.collectAsState()
    val currentSessionId by viewModel.currentSessionId.collectAsState()

    // Tab hanya ada setelah izin file diberi; sebelum itu layarnya cuma permintaan izin
    val showTabs = hasStoragePermission && uiState !is MainViewModel.UiState.Loading
    // User baru mulai di chat karena Dora kenalan dulu di sana
    var tab by rememberSaveable {
        mutableStateOf(if (viewModel.getUserName().isBlank()) HomeTab.CHAT else HomeTab.SUMMARY)
    }
    // Pengingat Dora muncul di chat: buka tab itu supaya langsung kelihatan
    val openChat by viewModel.openChat.collectAsState()
    LaunchedEffect(openChat) { if (openChat > 0) tab = HomeTab.CHAT }
    var filesDir by rememberSaveable { mutableStateOf<String?>(null) }
    var filesCategory by rememberSaveable { mutableStateOf<FileCategory?>(null) }
    var tabBarShown by remember { mutableStateOf(true) }
    var tabBarHeight by remember { mutableStateOf(0.dp) }
    val tabStates = rememberSaveableStateHolder()
    val density = LocalDensity.current
    val imeVisible = WindowInsets.isImeVisible

    LaunchedEffect(uiState) {
        if (uiState is MainViewModel.UiState.Onboarding) tab = HomeTab.CHAT
    }
    // Index dibaca ulang tiap tab penyimpanan dibuka dan setelah asisten selesai mengubah file
    LaunchedEffect(tab, hasStoragePermission, isAgentRunning, pendingActions.size) {
        if (hasStoragePermission && !isAgentRunning && tab != HomeTab.CHAT) viewModel.refreshStorage()
    }

    // Scroll turun menyembunyikan tab bar dan mengecilkan logo, scroll naik mengembalikannya
    // Jarak dikumpulkan per arah, supaya scroll pelan pun tetap terhitung
    val travelled = remember { floatArrayOf(0f) }
    LaunchedEffect(tab) {
        tabBarShown = true
        travelled[0] = 0f
    }
    // Dibaca hanya di graphicsLayer: geraknya tidak memicu recomposition atau relayout per frame
    val barHide = animateFloatAsState(if (tabBarShown) 0f else 1f, softSpring(), label = "tabBarHide")
    val scrollWatcher = remember {
        object : NestedScrollConnection {

            // Hanya jarak yang benar-benar digulir yang dihitung: halaman yang isinya muat di layar
            // tidak ikut mengecilkan header dan tab bar
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (consumed.y == 0f) return Offset.Zero
                if (consumed.y * travelled[0] < 0f) travelled[0] = 0f
                travelled[0] += consumed.y
                if (travelled[0] < -48f) tabBarShown = false else if (travelled[0] > 48f) tabBarShown = true
                return Offset.Zero
            }
        }
    }

    BackHandler(enabled = showTabs && tab == HomeTab.FILES && (filesDir != null || filesCategory != null)) {
        if (filesCategory != null) {
            filesCategory = null
        } else {
            val root = storage?.root
            filesDir = filesDir?.substringBeforeLast('/')?.takeIf { it != root && it.isNotEmpty() }
        }
    }

    val sheetOpen = showSettingsDialog || showPremiumDialog
    Scaffold(
        modifier = Modifier.glassBackdrop(),
        containerColor = if (LocalGlass.current) Color.Transparent else MaterialTheme.colorScheme.background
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
                                StorageSkeleton(
                                    PaddingValues(
                                        start = 16.dp,
                                        end = 16.dp,
                                        top = statusBarHeight + 16.dp,
                                        bottom = 16.dp
                                    ),
                                    scanProgress
                                )
                            }
                            // Halaman bergeser ke samping searah letak tab tujuannya di tab bar
                            else -> AnimatedContent(
                                targetState = tab,
                                transitionSpec = {
                                    val direction = if (targetState.navPosition > initialState.navPosition) 1 else -1
                                    (slideInHorizontally(softSpring()) { it * direction } + fadeIn(softSpring()))
                                        .togetherWith(slideOutHorizontally(softSpring()) { -it * direction } + fadeOut(softSpring()))
                                },
                                label = "tabPage"
                            ) { page ->
                              tabStates.SaveableStateProvider(page.name) {
                              val listPadding = PaddingValues(
                                  start = 16.dp,
                                  end = 16.dp,
                                  top = statusBarHeight + HeaderHeight + 8.dp,
                                  bottom = 112.dp
                              )
                              Box(modifier = Modifier.fillMaxSize().nestedScroll(scrollWatcher)) {
                              when (page) {
                                HomeTab.SUMMARY -> SummaryTab(
                                    snapshot = storage,
                                    canAskAssistant = !isAgentRunning && uiState !is MainViewModel.UiState.Onboarding,
                                    onCleanJunk = {
                                        tab = HomeTab.CHAT
                                        viewModel.cleanJunk()
                                    },
                                    onOpenCategory = {
                                        filesCategory = it
                                        tab = HomeTab.FILES
                                    },
                                    onOpenFolder = {
                                        filesCategory = null
                                        filesDir = it
                                        tab = HomeTab.FILES
                                    },
                                    contentPadding = listPadding,
                                    scan = scanProgress
                                )
                                HomeTab.FILES -> FilesTab(
                                    snapshot = storage,
                                    dir = filesDir,
                                    category = filesCategory,
                                    onOpenFolder = { filesDir = it },
                                    onClearCategory = { filesCategory = null },
                                    contentPadding = listPadding,
                                    scan = scanProgress
                                )
                                HomeTab.HISTORY -> HistoryTab(
                                    sessions = chatSessions,
                                    currentSessionId = currentSessionId,
                                    onOpen = {
                                        viewModel.openChatSession(it)
                                        tab = HomeTab.CHAT
                                    },
                                    onDelete = { viewModel.deleteChatSession(it) },
                                    contentPadding = listPadding
                                )
                                HomeTab.CHAT ->
                                ChatScreen(
                                    onNewChat = { viewModel.clearChat() },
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
                                    onConfirmAllActions = { viewModel.confirmAllPendingActions() },
                                    onCancelAllActions = { viewModel.cancelAllPendingActions() },
                                    onUpgrade = { showPremiumDialog = true },
                                    isAgentRunning = isAgentRunning,
                                    onCancel = { viewModel.cancelAgent() },
                                    topInset = statusBarHeight + HeaderHeight,
                                    // Tab bar duduk di bawah kolom input, dan minggir saat keyboard muncul
                                    bottomInset = if (imeVisible) 0.dp else tabBarHeight + 16.dp,
                                    barHide = { barHide.value }
                                )
                              }
                              }
                              }
                            }
                        }
                    }
                }
            }

            // Jam dan ikon status tetap terbaca saat header disembunyikan
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .height(statusBarHeight + 10.dp)
                    .background(
                        Brush.verticalGradient(
                            0f to MaterialTheme.colorScheme.background,
                            0.7f to MaterialTheme.colorScheme.background.copy(alpha = 0.9f),
                            1f to Color.Transparent
                        )
                    )
            )

            // Logo mengecil saat tab bar sembunyi; tombol di kiri kanannya diam
            Box(modifier = Modifier.align(Alignment.TopCenter)) {
                if (showTabs && tab != HomeTab.CHAT) {
                    PageHeader(
                        isAgentRunning = isAgentRunning,
                        onSettingsClick = { showSettingsDialog = true },
                        statusBarHeight = statusBarHeight,
                        compact = !tabBarShown,
                    )
                } else
                BeresinHeader(
                    isPremium = isPremium,
                    isAgentRunning = isAgentRunning,
                    onPremiumClick = { showPremiumDialog = true },
                    onSettingsClick = { showSettingsDialog = true },
                    statusBarHeight = statusBarHeight,
                    compact = !tabBarShown,
                )
            }

            AnimatedVisibility(
                visible = showTabs && !imeVisible,
                modifier = Modifier.align(Alignment.BottomCenter),
                enter = barEnter(),
                exit = barExit()
            ) {
                HomeTabBar(
                    selected = tab,
                    onSelect = { tab = it },
                    modifier = Modifier
                        // Scroll turun: bar turun keluar layar sambil memudar
                        .graphicsLayer {
                            val p = barHide.value.coerceIn(0f, 1f)
                            alpha = 1f - p
                            translationY = p * (size.height + 48.dp.toPx())
                        }
                        .padding(bottom = 10.dp)
                        .onSizeChanged { tabBarHeight = with(density) { it.height.toDp() } }
                )
            }
        }
    }

    DisposableEffect(sheetOpen) {
        LiquidGlassAmbient.paused = sheetOpen
        onDispose { LiquidGlassAmbient.paused = false }
    }

    // Panel disusun sekali di latar setelah layar utama tampil, supaya frame pertama saat dibuka ringan
    var settingsWarm by remember { mutableStateOf(false) }
    var premiumWarm by remember { mutableStateOf(false) }
    LaunchedEffect(showTabs) {
        if (showTabs) {
            delay(PanelWarmDelayMs)
            settingsWarm = true
            delay(PanelWarmDelayMs / 2)
            premiumWarm = true
        }
    }
    if (settingsWarm || showSettingsDialog) {
        SettingsPanel(viewModel, open = showSettingsDialog, onClose = { showSettingsDialog = false })
    }
    if (premiumWarm || showPremiumDialog) {
        PremiumDialog(
            open = showPremiumDialog,
            installId = remember { viewModel.getInstallId() },
            onStartBilling = onStartPremiumPurchase,
            onDismiss = { showPremiumDialog = false },
            onSaveToken = {
                viewModel.savePremiumToken(it)
                showPremiumDialog = false
            }
        )
    }
}

/** Panel pengaturan beserta state akunnya, dipisah supaya tidak ikut tersusun ulang bersama layar utama. */
@Composable
private fun SettingsPanel(viewModel: MainViewModel, open: Boolean, onClose: () -> Unit) {
    val account by viewModel.account.collectAsState()
    val isSigningIn by viewModel.isSigningIn.collectAsState()
    val authError by viewModel.authError.collectAsState()
    val activity = LocalContext.current as? Activity
    val scope = rememberCoroutineScope()
    val appTheme by viewModel.appTheme.collectAsState()
    val reminderInterval by viewModel.reminderInterval.collectAsState()
    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }
    // Konfigurasi dibaca ulang tiap panel dibuka atau ditutup, bukan tiap layar utama tersusun ulang
    val config = remember(open) {
        listOf(viewModel.getProviderType(), viewModel.getApiKey(), viewModel.getModel(), viewModel.getBaseUrl())
    }
    SettingsDialog(
        open = open,
        currentTheme = appTheme,
        onThemeChange = { viewModel.setAppTheme(it) },
        currentReminder = reminderInterval,
        onReminderChange = { interval ->
            viewModel.setReminderInterval(interval)
            val needsPermission = interval != ReminderInterval.OFF &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                activity != null &&
                ContextCompat.checkSelfPermission(activity, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            if (needsPermission) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        },
        account = account,
        googleSignInAvailable = remember { viewModel.isGoogleSignInAvailable() },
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
        currentProvider = config[0],
        currentKey = config[1],
        currentModel = config[2],
        currentBaseUrl = config[3],
        onDismiss = onClose,
        onSave = { provider, key, model, baseUrl ->
            viewModel.saveConfig(provider, key, model, baseUrl)
            onClose()
        }
    )
}

private const val PanelWarmDelayMs = 900L

internal val HeaderHeight = 64.dp

private const val HeaderCompactScale = 0.78f

/** Logo header mengecil saat daftar digulir turun, dan kembali penuh saat digulir naik. */
@Composable
internal fun Modifier.headerCompact(compact: Boolean): Modifier {
    val shrink by animateFloatAsState(if (compact) 1f else 0f, softSpring(), label = "headerCompact")
    return graphicsLayer {
        val scale = 1f - (1f - HeaderCompactScale) * shrink
        scaleX = scale
        scaleY = scale
    }
}

private fun barEnter() = fadeIn(tween(180)) + scaleIn(softSpring(), initialScale = 0.7f)

// Menyusut pelan dulu, baru memudar di ujung gerakan
private fun barExit() = scaleOut(tween(360, easing = FastOutSlowInEasing), targetScale = 0.7f) +
    fadeOut(tween(200, delayMillis = 160))

/** Kabut tipis supaya konten yang lewat di bawah header memudar, bukan terpotong. */
@Composable
internal fun Modifier.headerFog(): Modifier {
    val background = MaterialTheme.colorScheme.background
    // Di tema kaca kabutnya lebih tipis: konten yang lewat diburamkan oleh kapsulnya sendiri
    val glass = LocalGlass.current
    return background(
        Brush.verticalGradient(
            0f to background,
            (if (glass) 0.30f else 0.45f) to background.copy(alpha = if (glass) 0.92f else 0.82f),
            (if (glass) 0.70f else 1f) to background.copy(alpha = 0f),
            1f to background.copy(alpha = 0f)
        )
    )
}

@Composable
fun BeresinHeader(
    isPremium: Boolean,
    isAgentRunning: Boolean,
    onPremiumClick: () -> Unit,
    onSettingsClick: () -> Unit,
    modifier: Modifier = Modifier,
    statusBarHeight: Dp = 0.dp,
    compact: Boolean = false
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .headerFog()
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
                modifier = Modifier.align(Alignment.CenterStart).glass(PillShape, blur = true),
                shape = PillShape,
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = glassElevation(3.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    HeaderIconButton(
                        icon = SideMenuIcon,
                        contentDescription = "Menu",
                        floating = false,
                        onClick = onSettingsClick
                    )
                }
            }

            // Logo mengambang; geraknya makin cepat selagi asisten bekerja
            HeaderLogo(active = isAgentRunning, modifier = Modifier.align(Alignment.Center).headerCompact(compact))

            PremiumButton(
                isPremium = isPremium,
                onClick = onPremiumClick,
                modifier = Modifier.align(Alignment.CenterEnd)
            )
        }
    }
}

private val PremiumGold = Color(0xFFF6CD86)
private val PremiumTint = Brush.linearGradient(listOf(PremiumGold, Clay))
private val PremiumRim = Brush.linearGradient(
    listOf(PremiumGold.copy(alpha = 0.95f), Clay.copy(alpha = 0.30f), PremiumGold.copy(alpha = 0.55f))
)

/** Warna emas-terakota untuk isi tombol premium; digambar ulang di atas ikon dan teksnya. */
private fun Modifier.premiumTint(): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        drawRect(PremiumTint, blendMode = BlendMode.SrcIn)
    }

/**
 * Tombol premium di header. Belum premium: kapsul "Upgrade" bertepi emas supaya jelas bisa diketuk.
 * Sudah premium: tinggal mahkotanya, tetap dengan tepi emas sebagai tanda statusnya.
 */
@Composable
private fun PremiumButton(isPremium: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interactionSource = remember { MutableInteractionSource() }
    Surface(
        onClick = onClick,
        modifier = modifier
            .pressScale(interactionSource)
            .height(48.dp)
            .then(if (isPremium) Modifier.width(48.dp) else Modifier)
            .glass(PillShape, blur = true)
            .border(1.2.dp, PremiumRim, PillShape),
        shape = PillShape,
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = glassElevation(3.dp),
        interactionSource = interactionSource
    ) {
        Row(
            modifier = Modifier
                // Pendar hangat dari sisi ikon
                .drawBehind {
                    drawRect(
                        Brush.radialGradient(
                            listOf(PremiumGold.copy(alpha = 0.20f), Color.Transparent),
                            center = Offset(size.height / 2f, size.height / 2f),
                            radius = size.height * 0.9f
                        )
                    )
                }
                .padding(start = if (isPremium) 0.dp else 14.dp, end = if (isPremium) 0.dp else 16.dp)
                .premiumTint(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                CrownIcon,
                contentDescription = if (isPremium) "Premium aktif" else null,
                modifier = Modifier.size(if (isPremium) 24.dp else 20.dp)
            )
            if (!isPremium) {
                Spacer(modifier = Modifier.width(7.dp))
                Text(
                    "Upgrade",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.sp
                )
            }
        }
    }
}

/** Mahkota garis, setebal ikon panel samping. */
private val CrownIcon: ImageVector by lazy {
    ImageVector.Builder("Crown", 24.dp, 24.dp, 24f, 24f).apply {
        path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.7f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ) {
            moveTo(3.5f, 8.5f); lineTo(7.8f, 12.4f); lineTo(12f, 5.5f); lineTo(16.2f, 12.4f); lineTo(20.5f, 8.5f)
            lineTo(18.6f, 17f); horizontalLineTo(5.4f); close()
            moveTo(6f, 20.3f); horizontalLineTo(18f)
        }
    }.build()
}

@Composable
internal fun HeaderIconButton(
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
            .size(48.dp)
            .then(if (floating) Modifier.glass(CircleShape) else Modifier),
        shape = CircleShape,
        color = if (floating) MaterialTheme.colorScheme.surface else Color.Transparent,
        shadowElevation = glassElevation(if (floating) 3.dp else 0.dp),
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

/** Tiga garis dengan garis bawah lebih pendek: pembuka panel samping. */
internal val SideMenuIcon: ImageVector by lazy {
    ImageVector.Builder("SideMenu", 24.dp, 24.dp, 24f, 24f).apply {
        path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.7f,
            strokeLineCap = StrokeCap.Round
        ) {
            moveTo(2.5f, 4.5f); horizontalLineTo(21.5f)
            moveTo(2.5f, 12f); horizontalLineTo(21.5f)
            moveTo(2.5f, 19.5f); horizontalLineTo(12f)
        }
    }.build()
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
            modifier = Modifier.size(88.dp).glass(CircleShape),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surface,
            shadowElevation = glassElevation(3.dp)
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
    onConfirmAllActions: () -> Unit = {},
    onCancelAllActions: () -> Unit = {},
    onUpgrade: () -> Unit,
    onNewChat: () -> Unit = {},
    isAgentRunning: Boolean = false,
    onCancel: (() -> Unit)? = null,
    topInset: Dp = 0.dp,
    bottomInset: Dp = 0.dp,
    /** 0 = tab bar tampil, 1 = sembunyi; kolom input turun mengisi tempatnya. */
    barHide: () -> Float = { 0f }
) {
    var inputText by rememberSaveable { mutableStateOf("") }
    val listState = rememberLazyListState()
    val context = LocalContext.current

    // Pesan yang sudah ada saat layar dibuka tidak dianimasikan; hanya yang baru datang.
    val shownMessages = remember { messages.indices.toMutableSet() }

    // Pilihan lanjutan duduk di dalam bubble asisten yang paling akhir
    val followUps = if (!isAgentRunning && !isOnboarding) suggestions else emptyList()
    val followUpHost = messages.lastIndex.takeIf { followUps.isNotEmpty() && messages[it] is ChatMessage.Agent }
    // Bubble yang memanjang karena pilihannya muncul tetap terlihat utuh kalau user memang sedang di ujung chat
    LaunchedEffect(followUps) {
        val info = listState.layoutInfo
        val atEnd = (info.visibleItemsInfo.lastOrNull()?.index ?: -1) >= info.totalItemsCount - 1
        if (followUps.isNotEmpty() && atEnd && info.totalItemsCount > 0) {
            delay(120)
            listState.animateScrollToItem(listState.layoutInfo.totalItemsCount - 1, Int.MAX_VALUE / 2)
        }
    }

    // Auto-scroll to bottom when new messages arrive
    LaunchedEffect(messages.size, isAgentRunning) {
        if (messages.isEmpty()) {
            shownMessages.clear()
        } else {
            listState.animateScrollToItem(if (isAgentRunning) messages.size else messages.lastIndex)
        }
    }

    // Di tema kaca chat menggulir lewat di bawah panel input supaya kacanya punya sesuatu untuk diburamkan;
    // di tema lain daftar berhenti tepat di atas panel.
    val glass = LocalGlass.current
    val density = LocalDensity.current
    var bottomPanelHeight by remember { mutableStateOf(0.dp) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding()
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .then(
                    // Latar ikut jadi sumber supaya berkas cahayanya terlihat dari balik kaca
                    if (glass) Modifier.glassSource().glassBackdrop()
                    else Modifier.padding(bottom = bottomPanelHeight)
                ),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = topInset + 8.dp,
                bottom = 12.dp + if (glass) bottomPanelHeight else 0.dp
            ),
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
                            kind = message.kind,
                            followUps = if (index == followUpHost) followUps else emptyList(),
                            onFollowUp = onSuggestionTap,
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

            // Tanpa bubble asisten di ujung chat, pilihannya tampil sebagai bubble sendiri
            if (followUps.isNotEmpty() && followUpHost == null) {
                item(key = "followups") {
                    Box(modifier = Modifier.animateItem().enterOnce(animate = true)) {
                        Surface(
                            modifier = Modifier.fillMaxWidth().glass(CardShape),
                            shape = CardShape,
                            color = MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            FollowUpOptions(
                                suggestions = followUps,
                                onTap = onSuggestionTap,
                                modifier = Modifier.padding(12.dp)
                            )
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
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .onSizeChanged { bottomPanelHeight = with(density) { it.height.toDp() } }
                .graphicsLayer {
                    translationY = barHide().coerceIn(0f, 1f) * (bottomInset - 10.dp).coerceAtLeast(0.dp).toPx()
                }
                .then(
                    // Kabut bawah: chat yang lewat di sela chip dan input memudar, bukan bertabrakan
                    if (glass) Modifier.background(
                        Brush.verticalGradient(
                            0f to Color.Transparent,
                            0.2f to MaterialTheme.colorScheme.background.copy(alpha = 0.86f),
                            // Dari kolom input ke bawah rapat penuh: teks kuota dan tab bar harus terbaca
                            0.5f to MaterialTheme.colorScheme.background,
                            1f to MaterialTheme.colorScheme.background
                        )
                    ) else Modifier
                )
                .imePadding()
                .animateContentSize(softSpring())
                .padding(top = 4.dp, bottom = 6.dp + bottomInset),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            PendingActionPanel(
                actions = pendingActions,
                onConfirm = onConfirmAction,
                onCancel = onCancelAction,
                onConfirmAll = onConfirmAllActions,
                onCancelAll = onCancelAllActions
            )

            AnimatedVisibility(
                visible = isAgentRunning && onCancel != null,
                enter = fadeIn(softSpring()) + expandVertically(softSpring()),
                exit = fadeOut(softSpring()) + shrinkVertically(softSpring())
            ) {
                RunningControl(onCancel = { onCancel?.invoke() })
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
                    isEnabled = !isAgentRunning && hasApiKey,
                    onNewChat = onNewChat,
                    canStartNewChat = messages.isNotEmpty()
                )
            }

            // Premium tidak punya kuota, jadi tidak ada yang perlu ditampilkan
            if (!isPremium) {
                QuotaBar(
                    remaining = quotaRemaining,
                    total = quotaTotal,
                    isPremium = false,
                    onUpgrade = onUpgrade
                )
            }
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
            .padding(horizontal = 16.dp)
            .glass(PillShape, blur = true),
        shape = PillShape,
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = glassElevation(2.dp)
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
    onCancel: (String) -> Unit,
    onConfirmAll: () -> Unit = {},
    onCancelAll: () -> Unit = {}
) {
    if (actions.isEmpty()) return

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (actions.size > 1) {
            Surface(
                modifier = Modifier.fillMaxWidth().glass(GroupShape, blur = true),
                shape = GroupShape,
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = glassElevation(3.dp)
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Text(
                        "${actions.size} aksi file nunggu izin lo",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Button(onClick = onConfirmAll, modifier = Modifier.weight(1f), shape = PillShape) {
                            Icon(Icons.Outlined.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Izinkan semua")
                        }
                        OutlinedButton(onClick = onCancelAll, modifier = Modifier.weight(1f), shape = PillShape) {
                            Text("Batalin semua")
                        }
                    }
                }
            }
        }
        // Daftar per aksi digulir sendiri supaya banyak aksi tidak menutupi chat
        Column(
            modifier = Modifier
                .heightIn(max = 300.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
        actions.forEach { action ->
            Surface(
                modifier = Modifier.fillMaxWidth().glass(GroupShape, blur = true),
                shape = GroupShape,
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = glassElevation(3.dp)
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
}

// ==================== SUGGESTION CHIPS ====================

/**
 * Pilihan lanjutan di dalam bubble asisten: satu kelompok baris yang menyatu, tiap baris satu balasan
 * yang tinggal diketuk.
 */
@Composable
fun FollowUpOptions(
    suggestions: List<String>,
    onTap: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val line = MaterialTheme.colorScheme.outlineVariant
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(FollowUpShape)
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f))
            .border(1.dp, line, FollowUpShape)
    ) {
        suggestions.forEachIndexed { index, suggestion ->
            if (index > 0) HorizontalDivider(modifier = Modifier.padding(start = 46.dp), color = line)
            FollowUpRow(text = suggestion, onClick = { onTap(suggestion) })
        }
    }
}

private val FollowUpShape = RoundedCornerShape(18.dp)

@Composable
private fun FollowUpRow(text: String, onClick: () -> Unit) {
    val icon = remember(text) { suggestionIcon(text) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(start = 14.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(14.dp))
        Text(
            text = text,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.width(8.dp))
        Icon(
            Icons.AutoMirrored.Outlined.ArrowForward,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            modifier = Modifier.size(16.dp)
        )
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
    submitDescription: String,
    modifier: Modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
) {
    Surface(
        modifier = modifier.glass(CardShape, blur = true),
        shape = CardShape,
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = glassElevation(4.dp)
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
    isEnabled: Boolean,
    onNewChat: (() -> Unit)? = null,
    canStartNewChat: Boolean = false
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        if (onNewChat != null) {
            // Tombol chat baru berdiri sendiri di kiri kolom input
            val newChatSource = remember { MutableInteractionSource() }
            Surface(
                onClick = onNewChat,
                enabled = canStartNewChat,
                modifier = Modifier
                    .pressScale(newChatSource)
                    .size(56.dp)
                    .glass(CircleShape, blur = true),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = glassElevation(4.dp),
                interactionSource = newChatSource
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Outlined.Add,
                        contentDescription = "Chat baru",
                        tint = MaterialTheme.colorScheme.onSurface.copy(alpha = if (canStartNewChat) 1f else 0.4f),
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
        InputBar(
            value = value,
            onValueChange = onValueChange,
            placeholder = if (isEnabled) "Kasih perintah ke Dora..." else "Tunggu Dora selesai...",
            enabled = isEnabled,
            singleLine = false,
            imeAction = ImeAction.Send,
            onSubmit = onSend,
            submitIcon = Icons.Outlined.ArrowUpward,
            submitDescription = "Send",
            modifier = Modifier.weight(1f)
        )
    }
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
            modifier = Modifier.glass(RoundedCornerShape(22.dp)),
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            shadowElevation = glassElevation(1.dp)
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
    kind: AgentMessageKind = AgentMessageKind.REPLY,
    followUps: List<String> = emptyList(),
    onFollowUp: (String) -> Unit = {},
    onCopy: ((String) -> Unit)? = null
) {
    // Sapaan tidak perlu tombol salin
    val canCopy = onCopy != null && text.isNotBlank() && kind != AgentMessageKind.GREETING
    Surface(
        modifier = Modifier.fillMaxWidth().glass(CardShape),
        shape = CardShape,
        color = MaterialTheme.colorScheme.surfaceVariant
    ) {
        Column(modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 10.dp)) {
            // Ilustrasi kecil di atas sapaan dan pengingat
            val sketch = when (kind) {
                AgentMessageKind.GREETING -> BroomSketch
                AgentMessageKind.NUDGE -> NudgeSketch
                AgentMessageKind.REPLY -> null
            }
            if (sketch != null) {
                Icon(
                    sketch,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(top = 4.dp).size(52.dp)
                )
                Spacer(modifier = Modifier.height(14.dp))
            }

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

            // Pilihan terakhir tetap tergambar selama animasi tutupnya
            var shownFollowUps by remember { mutableStateOf(followUps) }
            if (followUps.isNotEmpty()) shownFollowUps = followUps
            AnimatedVisibility(
                visible = followUps.isNotEmpty(),
                enter = expandVertically(softSpring()) + fadeIn(softSpring()),
                exit = shrinkVertically(softSpring()) + fadeOut(softSpring())
            ) {
                FollowUpOptions(
                    suggestions = shownFollowUps,
                    onTap = onFollowUp,
                    // Kelompok pilihan sedikit lebih lebar dari teks supaya sejajar dengan lengkung bubble
                    modifier = Modifier
                        .padding(top = 16.dp, bottom = if (canCopy) 0.dp else 4.dp)
                        .layout { measurable, constraints ->
                            val extra = 8.dp.roundToPx()
                            val placeable = measurable.measure(
                                constraints.copy(maxWidth = constraints.maxWidth + extra * 2)
                            )
                            layout(constraints.maxWidth, placeable.height) { placeable.place(-extra, 0) }
                        }
                )
            }

            // Copy button
            if (canCopy) {
                TextButton(
                    onClick = { onCopy?.invoke(text) },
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
            modifier = Modifier.glass(PillShape),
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

// ==================== PANEL SAMPING ====================

private val PanelCorner = 32.dp

/**
 * Panel yang meluncur dari sisi tombol pembukanya: judul di tengah, aksi di kiri-kanan.
 * Digambar di jendela yang sama dengan layar utama dan digerakkan lewat graphicsLayer, jadi tidak ada
 * jendela kedua yang berebut buffer tiap frame. Menutup selalu lewat animasi keluar dulu.
 *
 * Panel tetap terkomposisi saat [open] false (digeser ke luar layar, tanpa sentuhan dan semantik),
 * jadi membukanya tinggal menggeser layer yang sudah jadi, bukan menyusun isinya di frame pertama.
 */
@Composable
private fun BeresinSheet(
    open: Boolean,
    title: String,
    dismissLabel: String,
    confirmLabel: String,
    confirmEnabled: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    fromEnd: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    val progress = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    var closing by remember { mutableStateOf(false) }
    var panelWidth by remember { mutableIntStateOf(0) }
    val side = if (fromEnd) 1f else -1f
    val slide = remember { spring<Float>(dampingRatio = 1f, stiffness = Spring.StiffnessMediumLow, visibilityThreshold = 0.002f) }

    fun close(then: () -> Unit) {
        if (closing) return
        closing = true
        focusManager.clearFocus()
        scope.launch {
            progress.animateTo(0f, slide)
            then()
        }
    }

    val scroll = rememberScrollState()
    LaunchedEffect(open) {
        if (open) {
            closing = false
            progress.animateTo(1f, slide)
        } else {
            progress.snapTo(0f)
            scroll.scrollTo(0)
        }
    }
    BackHandler(enabled = open) { close(onDismiss) }

    val panelShape = if (fromEnd) RoundedCornerShape(topStart = PanelCorner, bottomStart = PanelCorner)
        else RoundedCornerShape(topEnd = PanelCorner, bottomEnd = PanelCorner)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .drawBehind { if (progress.value > 0f) drawRect(Color.Black, alpha = 0.55f * progress.value) }
            .then(
                if (open) Modifier.pointerInput(Unit) { detectTapGestures { close(onDismiss) } }
                else Modifier.focusProperties { canFocus = false }.clearAndSetSemantics { }
            )
    ) {
        Surface(
            modifier = Modifier
                .align(if (fromEnd) Alignment.CenterEnd else Alignment.CenterStart)
                .widthIn(max = 420.dp)
                .fillMaxWidth(0.88f)
                .fillMaxHeight()
                .onSizeChanged { panelWidth = it.width }
                .graphicsLayer {
                    translationX = side * (1f - progress.value) * size.width
                    // Di luar layar: tidak perlu digambar sama sekali
                    alpha = if (progress.value > 0f) 1f else 0f
                }
                // Ketukan di dalam panel tidak boleh tembus ke latar dan menutupnya
                .pointerInput(Unit) { detectTapGestures { } }
                .draggable(
                    orientation = Orientation.Horizontal,
                    enabled = open && !closing,
                    state = rememberDraggableState { delta ->
                        if (panelWidth > 0) {
                            val next = (progress.value - side * delta / panelWidth).coerceIn(0f, 1f)
                            scope.launch { progress.snapTo(next) }
                        }
                    },
                    onDragStopped = { velocity ->
                        // Lempar ke arah sisi asal, atau lepas setelah lewat setengah jalan: tutup
                        if (side * velocity > 900f || progress.value < 0.55f) close(onDismiss)
                        else progress.animateTo(1f, slide)
                    }
                ),
            shape = panelShape,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            contentColor = MaterialTheme.colorScheme.onBackground
        ) {
            Column(
                modifier = Modifier
                    // Di tema kaca panel memakai latar ambient yang sama dengan layar utama, bertepi kaca
                    .glassBackdrop()
                    .glass(panelShape)
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(top = 8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                ) {
                    if (LocalGlass.current) {
                        Surface(
                            onClick = { close(onDismiss) },
                            modifier = Modifier
                                .align(Alignment.CenterStart)
                                .padding(start = 4.dp)
                                .glass(PillShape),
                            shape = PillShape,
                            color = MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            Text(
                                dismissLabel,
                                modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        TextButton(
                            onClick = { close(onDismiss) },
                            modifier = Modifier.align(Alignment.CenterStart),
                            colors = ButtonDefaults.textButtonColors(
                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        ) {
                            Text(dismissLabel)
                        }
                    }
                    Text(
                        title,
                        modifier = Modifier.align(Alignment.Center),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Surface(
                        onClick = { close(onConfirm) },
                        enabled = confirmEnabled,
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(end = 4.dp)
                            .glass(PillShape),
                        shape = PillShape,
                        color = MaterialTheme.colorScheme.surface,
                        shadowElevation = glassElevation(if (confirmEnabled) 2.dp else 0.dp)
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
                        .weight(1f)
                        // Area gulir yang mengecil saat keyboard muncul, supaya kolom yang diketik ikut naik
                        .then(if (open) Modifier.imePadding() else Modifier)
                        .verticalScroll(scroll)
                        .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
                    content = content
                )
            }
        }
    }
}

@Composable
internal fun HistoryRow(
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
        modifier = modifier.fillMaxWidth().glass(GroupShape),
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
        modifier = Modifier.fillMaxWidth().glass(GroupShape),
        shape = GroupShape,
        color = MaterialTheme.colorScheme.surface
    ) {
        Column(content = content)
    }
}

private val SheetFieldShape = RoundedCornerShape(20.dp)

/** Tombol aksi utama di dalam panel: kapsul kaca di tema Dark Glass, tombol isi di tema lain. */
@Composable
private fun SheetActionButton(label: String, icon: ImageVector, onClick: () -> Unit) {
    if (!LocalGlass.current) {
        Button(
            onClick = onClick,
            modifier = Modifier.fillMaxWidth().height(54.dp),
            shape = PillShape
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(label)
        }
        return
    }
    val interactionSource = remember { MutableInteractionSource() }
    Surface(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp)
            .pressScale(interactionSource)
            .glass(PillShape)
            .border(1.2.dp, PremiumRim, PillShape),
        shape = PillShape,
        color = MaterialTheme.colorScheme.surface,
        interactionSource = interactionSource
    ) {
        Row(
            modifier = Modifier.premiumTint(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        }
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
    open: Boolean,
    currentTheme: AppTheme,
    onThemeChange: (AppTheme) -> Unit,
    currentReminder: ReminderInterval,
    onReminderChange: (ReminderInterval) -> Unit,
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
    // Isian yang batal disimpan dibuang begitu panel tertutup
    LaunchedEffect(open, currentProvider, currentKey, currentModel, currentBaseUrl) {
        if (!open) {
            provider = currentProvider
            key = currentKey
            model = currentModel
            baseUrl = currentBaseUrl
            showKey = false
        }
    }

    BeresinSheet(
        open = open,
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

        SectionLabel("Tampilan")

        GroupCard {
            AppTheme.entries.forEachIndexed { index, theme ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onThemeChange(theme) }
                        .padding(horizontal = 18.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        if (theme == AppTheme.GLASS) Icons.Outlined.BlurOn else Icons.Outlined.Contrast,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(14.dp))
                    Text(
                        theme.label,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyLarge
                    )
                    AnimatedVisibility(
                        visible = currentTheme == theme,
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
                if (index < AppTheme.entries.lastIndex) {
                    HorizontalDivider(
                        modifier = Modifier.padding(start = 52.dp),
                        color = MaterialTheme.colorScheme.outlineVariant
                    )
                }
            }
        }

        SectionLabel("Pengingat Dora")

        GroupCard {
            ReminderInterval.entries.forEachIndexed { index, interval ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onReminderChange(interval) }
                        .padding(horizontal = 18.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        if (interval == ReminderInterval.OFF) Icons.Outlined.NotificationsOff
                        else Icons.Outlined.NotificationsNone,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(14.dp))
                    Text(
                        interval.label,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyLarge
                    )
                    AnimatedVisibility(
                        visible = currentReminder == interval,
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
                if (index < ReminderInterval.entries.lastIndex) {
                    HorizontalDivider(
                        modifier = Modifier.padding(start = 52.dp),
                        color = MaterialTheme.colorScheme.outlineVariant
                    )
                }
            }
        }
        Text(
            "Dora ngecek penyimpanan sesuai jadwal dan nyapa duluan kalau ada duplikat, file gede, " +
                "atau sampah numpuk. Tiap sapaan pakai 1 jatah chat.",
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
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
                modifier = Modifier.fillMaxWidth().glass(SheetFieldShape),
                singleLine = true,
                shape = SheetFieldShape,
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
                    modifier = Modifier.fillMaxWidth().glass(SheetFieldShape),
                    singleLine = true,
                    shape = SheetFieldShape,
                    colors = sheetFieldColors()
                )
            }

            if (provider != "mimo" || baseUrl.contains("https://")) {
                TextField(
                    value = key,
                    onValueChange = { key = it },
                    label = { Text("API Key") },
                    modifier = Modifier.fillMaxWidth().glass(SheetFieldShape),
                    singleLine = true,
                    shape = SheetFieldShape,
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
                    .pressScale(interactionSource)
                    .glass(PillShape),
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
    open: Boolean,
    installId: String,
    onStartBilling: () -> Unit,
    onDismiss: () -> Unit,
    onSaveToken: (String) -> Unit
) {
    var token by remember { mutableStateOf("") }
    LaunchedEffect(open) { if (!open) token = "" }

    BeresinSheet(
        open = open,
        title = "Beresin Premium",
        dismissLabel = "Nanti",
        confirmLabel = "Aktifkan",
        confirmEnabled = token.isNotBlank(),
        onDismiss = onDismiss,
        onConfirm = { onSaveToken(token) },
        fromEnd = true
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

        SheetActionButton("Beli via Google Play", Icons.Outlined.ShoppingCart, onClick = onStartBilling)

        SectionLabel("Sudah punya token?")

        TextField(
            value = token,
            onValueChange = { token = it },
            label = { Text("Premium token") },
            placeholder = { Text("purchase-token / dev token") },
            modifier = Modifier.fillMaxWidth().glass(SheetFieldShape),
            minLines = 2,
            shape = SheetFieldShape,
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
