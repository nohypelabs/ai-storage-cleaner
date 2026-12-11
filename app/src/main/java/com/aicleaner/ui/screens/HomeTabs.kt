package com.aicleaner.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.DonutLarge
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.State
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import com.aicleaner.index.ScanProgress
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Shape
import com.aicleaner.ui.glass.LiquidGlassTokens
import com.aicleaner.ui.glass.ios27DarkLiquidGlass
import androidx.compose.material.icons.filled.PieChart
import androidx.compose.material.icons.outlined.PieChartOutline
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.History
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aicleaner.history.ChatSessionSummary
import com.aicleaner.index.FolderStat
import com.aicleaner.index.IndexSnapshot
import com.aicleaner.index.IndexedFile
import com.aicleaner.scanner.FileCategory
import com.aicleaner.ui.glass.LiquidGlassActionButton
import com.aicleaner.ui.glass.LiquidGlassCard
import com.aicleaner.ui.theme.LocalGlass
import com.aicleaner.ui.theme.LocalHazeState
import com.aicleaner.ui.theme.glass
import com.aicleaner.ui.theme.glassBackdrop
import com.aicleaner.ui.theme.glassElevation
import com.aicleaner.ui.theme.glassSource
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Tab utama aplikasi, urut seperti di tab bar. */
enum class HomeTab(val label: String, val icon: ImageVector, val selectedIcon: ImageVector) {
    SUMMARY("Ringkasan", Icons.Outlined.PieChartOutline, Icons.Filled.PieChart),
    CHAT("Asisten", Icons.Outlined.ChatBubbleOutline, Icons.Filled.ChatBubble),
    FILES("File", Icons.Outlined.Folder, Icons.Filled.Folder),
    HISTORY("Riwayat", Icons.Outlined.History, Icons.Filled.History)
}


// ==================== FORMAT ====================

private val LocaleId = Locale("id", "ID")
private val FileDate = SimpleDateFormat("d MMM yyyy", LocaleId)

/** Ukuran untuk layar: satuan biner seperti yang dipakai asisten, desimal pakai koma. */
internal fun formatSize(bytes: Long): String {
    val gb = bytes / (1L shl 30).toDouble()
    val mb = bytes / (1L shl 20).toDouble()
    return when {
        gb >= 100 -> String.format(LocaleId, "%.0f GB", gb)
        gb >= 1 -> String.format(LocaleId, "%.1f GB", gb)
        mb >= 1 -> String.format(LocaleId, "%.0f MB", mb)
        bytes >= 1024 -> String.format(LocaleId, "%.0f KB", bytes / 1024.0)
        else -> "$bytes B"
    }
}

internal fun formatCount(count: Int): String = String.format(LocaleId, "%,d", count)

internal val FileCategory.label: String
    get() = when (this) {
        FileCategory.IMAGES -> "Gambar"
        FileCategory.VIDEOS -> "Video"
        FileCategory.DOCUMENTS -> "Dokumen"
        FileCategory.APK_FILES -> "Installer APK"
        FileCategory.TRASH -> "Sampah dan cache"
        FileCategory.OTHERS -> "Lainnya"
    }

/** Nama folder untuk layar; root tampil sebagai "Penyimpanan internal". */
internal fun folderLabel(snapshot: IndexSnapshot, path: String): String =
    if (path == snapshot.root) "Penyimpanan internal" else path.substringAfterLast('/')

private fun relativePath(snapshot: IndexSnapshot, path: String): String =
    path.removePrefix(snapshot.root).trimStart('/').ifEmpty { "Penyimpanan internal" }

// ==================== KERANGKA ====================

/** Header tab selain chat: tombol pengaturan dan kapsul judul yang mengambang di atas daftar. */
@Composable
internal fun PageHeader(
    title: String,
    subtitle: String,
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
                .headerCompact(compact)
        ) {
            Surface(
                modifier = Modifier.align(Alignment.CenterStart).glass(PillShape, blur = true),
                shape = PillShape,
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = glassElevation(3.dp)
            ) {
                Box(modifier = Modifier.padding(horizontal = 2.dp)) {
                    HeaderIconButton(
                        icon = SideMenuIcon,
                        contentDescription = "Settings",
                        floating = false,
                        onClick = onSettingsClick
                    )
                }
            }

            Surface(
                modifier = Modifier
                    .align(Alignment.Center)
                    // Sisakan tempat untuk kapsul tombol di kiri
                    .widthIn(max = 232.dp)
                    .glass(PillShape, blur = true),
                shape = PillShape,
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = glassElevation(3.dp)
            ) {
                Column(
                    modifier = Modifier
                        .height(48.dp)
                        .padding(horizontal = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.sp,
                        maxLines = 1
                    )
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * Tab bar mengambang selebar kolom input chat: kapsul berisi tab utama, lalu Ringkasan sebagai
 * tombol bulat terpisah di kanan. [expanded] false memendekkannya jadi deretan ikon saat konten
 * di-scroll; lebarnya tetap.
 */
@Composable
internal fun HomeTabBar(
    selected: HomeTab,
    onSelect: (HomeTab) -> Unit,
    expanded: Boolean,
    modifier: Modifier = Modifier
) {
    val height by animateDpAsState(
        targetValue = if (expanded) 64.dp else 52.dp,
        animationSpec = softSpring(),
        label = "tabBarHeight"
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .height(height),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .tabBarSurface(PillShape)
                .padding(4.dp)
        ) {
            GroupedTabs.forEach { tab ->
                TabItem(
                    tab = tab,
                    selected = tab == selected,
                    showLabel = expanded,
                    onClick = { onSelect(tab) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
        Box(
            modifier = Modifier
                .size(height)
                .tabBarSurface(CircleShape)
                .padding(4.dp)
        ) {
            TabItem(
                tab = HomeTab.SUMMARY,
                selected = selected == HomeTab.SUMMARY,
                showLabel = expanded,
                onClick = { onSelect(HomeTab.SUMMARY) },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

/** Tab yang berkumpul di kapsul; Ringkasan berdiri sendiri di kanannya. */
private val GroupedTabs = listOf(HomeTab.CHAT, HomeTab.FILES, HomeTab.HISTORY)

/** Urutan tab dari kiri ke kanan di tab bar; menentukan arah geser saat pindah halaman. */
internal val HomeTab.navPosition: Int
    get() = GroupedTabs.indexOf(this).let { if (it >= 0) it else GroupedTabs.size }

/** Kaca buram di tema Dark Glass, permukaan berbayang di tema lain. */
@Composable
private fun Modifier.tabBarSurface(shape: Shape): Modifier =
    if (LocalGlass.current) {
        // Tiap tab punya respons tekan sendiri, jadi bar-nya tidak ikut menyusut
        ios27DarkLiquidGlass(
            hazeState = LocalHazeState.current,
            shape = shape,
            interactive = false,
            refraction = false
        )
    } else {
        shadow(6.dp, shape).background(MaterialTheme.colorScheme.surface, shape)
    }

@Composable
private fun TabItem(
    tab: HomeTab,
    selected: Boolean,
    showLabel: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val ink = MaterialTheme.colorScheme.onSurface
    // Tab aktif ditandai kapsul netral bertepi tipis dan ikon versi terisi
    val highlight by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = softSpring(),
        label = "tabHighlight"
    )
    val content = if (selected) ink else MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        modifier = modifier
            .fillMaxHeight()
            .pressScale(interactionSource)
            .clip(PillShape)
            .drawBehind {
                if (highlight > 0f) {
                    val radius = CornerRadius(size.height / 2f)
                    drawRoundRect(ink.copy(alpha = 0.12f * highlight), cornerRadius = radius)
                    val stroke = 1.dp.toPx()
                    drawRoundRect(
                        ink.copy(alpha = 0.22f * highlight),
                        topLeft = Offset(stroke / 2f, stroke / 2f),
                        size = Size(size.width - stroke, size.height - stroke),
                        cornerRadius = radius,
                        style = Stroke(stroke)
                    )
                }
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Tab,
                onClick = onClick
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            if (selected) tab.selectedIcon else tab.icon,
            // Saat label disembunyikan, ikon yang membawa namanya
            contentDescription = if (showLabel) null else tab.label,
            tint = content,
            modifier = Modifier.size(22.dp)
        )
        AnimatedVisibility(
            visible = showLabel,
            enter = expandVertically(softSpring()) + fadeIn(softSpring()),
            exit = shrinkVertically(softSpring()) + fadeOut(softSpring())
        ) {
            Text(
                tab.label,
                style = MaterialTheme.typography.labelSmall,
                fontSize = 10.sp,
                letterSpacing = 0.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = content,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
    }
}

/** Kartu isi tab: kaca di tema Dark Glass, permukaan biasa di tema lain. */
@Composable
private fun StorageCard(
    modifier: Modifier = Modifier,
    wheelKey: Any? = null,
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(20.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    when {
        // Kartu ikut di-scroll di dalam sumber blur, jadi tidak memakai state blur-nya
        LocalGlass.current -> LiquidGlassCard(
            hazeState = null,
            modifier = modifier.wheel(wheelKey).fillMaxWidth(),
            shape = CardShape,
            onClick = onClick,
            contentPadding = contentPadding,
            content = content
        )
        onClick != null -> Surface(
            onClick = onClick,
            modifier = modifier.wheel(wheelKey).fillMaxWidth(),
            shape = CardShape,
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(modifier = Modifier.padding(contentPadding), content = content)
        }
        else -> Surface(
            modifier = modifier.wheel(wheelKey).fillMaxWidth(),
            shape = CardShape,
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(modifier = Modifier.padding(contentPadding), content = content)
        }
    }
}

@Composable
private fun TabList(
    contentPadding: PaddingValues,
    content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit
) {
    val listState = rememberLazyListState()
    CompositionLocalProvider(LocalWheelList provides listState) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                // Latar ikut jadi sumber supaya header dan tab bar punya sesuatu untuk diburamkan
                .glassSource()
                .glassBackdrop(),
            state = listState,
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content
        )
    }
}

private val LocalWheelList = staticCompositionLocalOf<LazyListState?> { null }

// Kartu rebah penuh dari bawah header sampai bagian tinggi daftar ini
private val WheelTopRamp = 120.dp
private const val WheelFlatBottom = 0.66f
private const val WheelMaxTilt = 42f

/**
 * Kartu "berdiri" di tepi atas dan bawah daftar lalu rebah saat mendekati tengah, seperti roda
 * pemilih tanggal. [key] harus sama dengan key item-nya di daftar.
 */
@Composable
private fun Modifier.wheel(key: Any?): Modifier {
    val state = LocalWheelList.current
    if (key == null || state == null) return this
    return graphicsLayer {
        // Dibaca di sini supaya scroll hanya memperbarui lapisan, tanpa komposisi ulang
        val info = state.layoutInfo
        val item = info.visibleItemsInfo.firstOrNull { it.key == key } ?: return@graphicsLayer
        val viewport = (info.viewportEndOffset - info.viewportStartOffset).toFloat()
        if (viewport <= 0f) return@graphicsLayer
        val center = (item.offset - info.viewportStartOffset + item.size / 2f) / viewport
        // Negatif saat kartu lewat ke bawah header, positif di bawah zona datar
        val lean = when {
            item.offset < 0 -> item.offset / WheelTopRamp.toPx()
            center > WheelFlatBottom -> (center - WheelFlatBottom) / (1f - WheelFlatBottom)
            else -> 0f
        }.coerceIn(-1f, 1f)
        val amount = lean * lean
        rotationX = (if (lean < 0f) 1f else -1f) * amount * WheelMaxTilt
        val scale = 1f - 0.08f * amount
        scaleX = scale
        scaleY = scale
        alpha = 1f - 0.35f * amount
        cameraDistance = 14f * density
        // Engselnya di sisi yang menghadap tengah layar
        transformOrigin = TransformOrigin(0.5f, if (lean < 0f) 1f else 0f)
    }
}

@Composable
private fun TabMessage(text: String) {
    Box(modifier = Modifier.fillMaxSize().glassSource().glassBackdrop(), contentAlignment = Alignment.Center) {
        Text(
            text,
            modifier = Modifier.padding(horizontal = 40.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

// ==================== KERANGKA MUAT ====================

/**
 * Tampilan selagi penyimpanan dibaca: kerangka kartu yang berkilau dan status penelusuran yang
 * sebenarnya. Kilaunya hanya digambar ulang, tanpa komposisi ulang, jadi ikut refresh rate layar.
 */
@Composable
internal fun StorageSkeleton(contentPadding: PaddingValues, scan: ScanProgress = ScanProgress()) {
    val sweep = rememberInfiniteTransition(label = "skeleton").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1300, easing = LinearEasing)),
        label = "skeletonSweep"
    )
    Column(
        modifier = Modifier
            .fillMaxSize()
            .glassSource()
            .glassBackdrop()
            .padding(contentPadding),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        StorageCard {
            Text(
                "Lagi memeriksa sistem lo...",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(6.dp))
            Text(
                when {
                    scan.folder.isNotEmpty() -> "Baca folder ${scan.folder} · ${formatCount(scan.files)} file dicek"
                    scan.files > 0 -> "${formatCount(scan.files)} file dicek"
                    else -> "Nyiapin daftar file"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(18.dp))
            SkeletonBar(sweep, widthFraction = 1f, height = 8.dp)
            Spacer(Modifier.height(16.dp))
            SkeletonBar(sweep, widthFraction = 0.72f)
            Spacer(Modifier.height(10.dp))
            SkeletonBar(sweep, widthFraction = 0.5f)
        }
        repeat(4) { row ->
            StorageCard {
                SkeletonBar(sweep, widthFraction = if (row % 2 == 0) 0.42f else 0.55f, height = 16.dp)
                Spacer(Modifier.height(10.dp))
                SkeletonBar(sweep, widthFraction = 0.24f)
                Spacer(Modifier.height(16.dp))
                SkeletonBar(sweep, widthFraction = 1f, height = 4.dp)
            }
        }
    }
}

@Composable
private fun SkeletonBar(sweep: State<Float>, widthFraction: Float, height: Dp = 12.dp) {
    val ink = MaterialTheme.colorScheme.onSurface
    Box(
        Modifier
            .fillMaxWidth(widthFraction)
            .height(height)
            .clip(CircleShape)
            .drawBehind {
                drawRect(ink.copy(alpha = 0.10f))
                // Kilau menyapu dari kiri ke kanan, lebarnya tetap berapa pun panjang batangnya
                val band = 140.dp.toPx()
                val x = -band + (size.width + 2 * band) * sweep.value
                drawRect(
                    Brush.horizontalGradient(
                        listOf(Color.Transparent, ink.copy(alpha = 0.16f), Color.Transparent),
                        startX = x - band,
                        endX = x
                    )
                )
            }
    )
}

@Composable
private fun ListLabel(text: String) {
    Text(
        text,
        modifier = Modifier.padding(start = 12.dp, top = 10.dp),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

/** Batang porsi; [segments] dijumlah dari kiri, sisanya jadi lintasan kosong. */
@Composable
private fun ShareBar(vararg segments: Pair<Float, Float>, height: Dp = 4.dp) {
    val ink = MaterialTheme.colorScheme.onSurface
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(height)
            .clip(CircleShape)
            .background(ink.copy(alpha = 0.10f))
    ) {
        segments.forEach { (fraction, alpha) ->
            if (fraction > 0f) {
                Box(
                    Modifier
                        .weight(fraction)
                        .height(height)
                        .background(ink.copy(alpha = alpha))
                )
            }
        }
        val rest = 1f - segments.sumOf { it.first.toDouble() }.toFloat()
        if (rest > 0f) Spacer(Modifier.weight(rest))
    }
}

@Composable
private fun LegendRow(alpha: Float, label: String, value: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = alpha))
        )
        Spacer(Modifier.width(10.dp))
        Text(
            label,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun FolderRow(name: String, stat: FolderStat, wheelKey: Any? = null, onClick: () -> Unit) {
    StorageCard(wheelKey = wheelKey, onClick = onClick, contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Outlined.Folder,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp)
            )
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    name,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    if (stat.fileCount == 0) "Kosong" else "${formatCount(stat.fileCount)} file",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.width(12.dp))
            Text(formatSize(stat.size), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Icon(
                Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp).size(20.dp)
            )
        }
    }
}

// ==================== RINGKASAN ====================

private class StorageSummary(snapshot: IndexSnapshot) {
    val categories = snapshot.byCategory()
    val folders = snapshot.childFolders(snapshot.root).filter { it.size > 0 }.take(6)
    private val trash = categories.firstOrNull { it.first == FileCategory.TRASH }
    private val apks = categories.firstOrNull { it.first == FileCategory.APK_FILES }
    val junkSize = (trash?.second ?: 0L) + (apks?.second ?: 0L)
    val junkDetail = listOfNotNull(
        trash?.let { "${formatCount(it.third)} file sementara" },
        apks?.let { "${formatCount(it.third)} installer APK" }
    ).joinToString(" dan ")
}

@Composable
internal fun SummaryTab(
    snapshot: IndexSnapshot?,
    canAskAssistant: Boolean,
    onCleanJunk: () -> Unit,
    onOpenCategory: (FileCategory) -> Unit,
    onOpenFolder: (String) -> Unit,
    contentPadding: PaddingValues,
    scan: ScanProgress = ScanProgress()
) {
    if (snapshot == null) {
        StorageSkeleton(contentPadding, scan)
        return
    }
    if (!snapshot.rootReadable) {
        TabMessage("Penyimpanan belum bisa dibaca. Cek izin akses file buat Beresin.")
        return
    }
    val summary = remember(snapshot) { StorageSummary(snapshot) }
    val used = (snapshot.totalSpace - snapshot.freeSpace).coerceAtLeast(0)
    val otherUsed = (used - snapshot.totalSize).coerceAtLeast(0)

    TabList(contentPadding) {
        item(key = "overview") {
            StorageCard(wheelKey = "overview") {
                if (snapshot.totalSpace > 0) {
                    Text(
                        "${formatSize(snapshot.freeSpace)} kosong",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(16.dp))
                    ShareBar(
                        snapshot.totalSize / snapshot.totalSpace.toFloat() to 0.85f,
                        otherUsed / snapshot.totalSpace.toFloat() to 0.32f,
                        height = 8.dp
                    )
                    Spacer(Modifier.height(16.dp))
                    LegendRow(0.85f, "File lo", formatSize(snapshot.totalSize))
                    Spacer(Modifier.height(8.dp))
                    LegendRow(0.32f, "Aplikasi dan sistem", formatSize(otherUsed))
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "Yang bisa dirapihin dari sini cuma file lo.",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Text(
                        "${formatSize(snapshot.totalSize)} file lo",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        if (summary.junkSize > 0) {
            item(key = "junk") {
                StorageCard(wheelKey = "junk") {
                    Text(
                        "${formatSize(summary.junkSize)} bisa dibersihin",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "${summary.junkDetail}. Asisten nunjukin daftarnya dulu dan baru hapus kalau lo setuju.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(18.dp))
                    if (LocalGlass.current) {
                        LiquidGlassActionButton(
                            text = "Bersihin lewat asisten",
                            icon = Icons.Outlined.CleaningServices,
                            enabled = canAskAssistant,
                            onClick = onCleanJunk,
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        Button(
                            onClick = onCleanJunk,
                            enabled = canAskAssistant,
                            modifier = Modifier.fillMaxWidth().height(52.dp),
                            shape = PillShape
                        ) {
                            Icon(Icons.Outlined.CleaningServices, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Bersihin lewat asisten")
                        }
                    }
                }
            }
        }

        item(key = "label-categories") { ListLabel("Jenis file") }
        items(summary.categories, key = { it.first.name }) { (category, size, count) ->
            StorageCard(wheelKey = category.name, onClick = { onOpenCategory(category) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        category.icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        category.label,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        formatSize(size),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    "${formatCount(count)} file",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(14.dp))
                // Porsi jenis ini dari semua file milik pengguna
                ShareBar((size / snapshot.totalSize.coerceAtLeast(1).toFloat()).coerceIn(0.01f, 1f) to 0.72f)
            }
        }

        if (summary.folders.isNotEmpty()) {
            item(key = "label-folders") { ListLabel("Folder terbesar") }
            items(summary.folders, key = { it.path }) { folder ->
                FolderRow(
                    name = folderLabel(snapshot, folder.path),
                    stat = folder,
                    wheelKey = folder.path,
                    onClick = { onOpenFolder(folder.path) }
                )
            }
        }
    }
}

// ==================== FILE ====================

private const val CATEGORY_FILE_LIMIT = 200

/**
 * Penjelajah baca-saja di atas index. [dir] null berarti root; [category] menampilkan file
 * terbesar dari satu jenis di seluruh penyimpanan, tanpa melihat folder.
 */
@Composable
internal fun FilesTab(
    snapshot: IndexSnapshot?,
    dir: String?,
    category: FileCategory?,
    onOpenFolder: (String?) -> Unit,
    onClearCategory: () -> Unit,
    contentPadding: PaddingValues,
    scan: ScanProgress = ScanProgress()
) {
    if (snapshot == null) {
        StorageSkeleton(contentPadding, scan)
        return
    }
    if (!snapshot.rootReadable) {
        TabMessage("Penyimpanan belum bisa dibaca. Cek izin akses file buat Beresin.")
        return
    }
    val current = dir ?: snapshot.root
    val folders = remember(snapshot, current, category) {
        if (category != null) emptyList() else snapshot.childFolders(current)
    }
    val categoryCount = remember(snapshot, category) {
        if (category == null) 0 else snapshot.files.count { it.category == category }
    }
    val files = remember(snapshot, current, category) {
        if (category != null) {
            // Index sudah urut dari yang terbesar
            snapshot.files.asSequence().filter { it.category == category }.take(CATEGORY_FILE_LIMIT).toList()
        } else {
            snapshot.filesIn(current)
        }
    }

    // Tiap folder mulai dari atas, bukan dari posisi scroll folder sebelumnya
    key(current, category) {
    TabList(contentPadding) {
        when {
            category != null -> item(key = "up") {
                UpRow("Semua folder", onClick = onClearCategory)
            }
            current != snapshot.root -> item(key = "up") {
                val parent = current.substringBeforeLast('/')
                UpRow(
                    folderLabel(snapshot, parent),
                    onClick = { onOpenFolder(parent.takeIf { it != snapshot.root }) }
                )
            }
        }
        if (category != null && categoryCount > files.size) {
            item(key = "limit") {
                ListLabel("${formatCount(files.size)} terbesar dari ${formatCount(categoryCount)} file")
            }
        }
        items(folders, key = { "d:" + it.path }) { folder ->
            FolderRow(
                name = folderLabel(snapshot, folder.path),
                stat = folder,
                onClick = { onOpenFolder(folder.path) }
            )
        }
        items(files, key = { "f:" + it.path }) { file ->
            FileRow(file, location = if (category != null) relativePath(snapshot, file.parent) else null)
        }
        if (folders.isEmpty() && files.isEmpty()) {
            item(key = "empty") {
                Text(
                    "Gak ada file di sini.",
                    modifier = Modifier.fillMaxWidth().padding(vertical = 40.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
    }
}

@Composable
private fun UpRow(label: String, onClick: () -> Unit) {
    StorageCard(onClick = onClick, contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.AutoMirrored.Outlined.ArrowBack,
                contentDescription = "Kembali",
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(14.dp))
            Text(
                label,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun FileRow(file: IndexedFile, location: String?) {
    StorageCard(contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                file.category.icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp)
            )
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    file.name,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    listOfNotNull(FileDate.format(Date(file.mtime)), location).joinToString(" · "),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(12.dp))
            Text(formatSize(file.size), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        }
    }
}

// ==================== RIWAYAT ====================

@Composable
internal fun HistoryTab(
    sessions: List<ChatSessionSummary>,
    currentSessionId: String,
    onOpen: (String) -> Unit,
    onDelete: (String) -> Unit,
    contentPadding: PaddingValues
) {
    if (sessions.isEmpty()) {
        TabMessage("Belum ada riwayat. Chat yang lo kirim bakal muncul di sini.")
        return
    }
    TabList(contentPadding) {
        items(sessions, key = { it.id }) { session ->
            HistoryRow(
                session = session,
                isCurrent = session.id == currentSessionId,
                onOpen = { onOpen(session.id) },
                onDelete = { onDelete(session.id) },
                modifier = Modifier.animateItem().wheel(session.id)
            )
        }
    }
}
