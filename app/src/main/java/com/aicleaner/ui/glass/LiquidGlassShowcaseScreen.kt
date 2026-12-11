package com.aicleaner.ui.glass

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.DonutLarge
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource

private data class StorageGroup(val name: String, val size: String, val detail: String, val share: Float)

private val StorageGroups = listOf(
    StorageGroup("Gambar", "17,1 GB", "26.400 file, paling banyak di DCIM/Camera", 0.52f),
    StorageGroup("Video", "13,9 GB", "499 file, yang terbesar 1,9 GB", 0.43f),
    StorageGroup("WhatsApp dan media aplikasi", "5,2 GB", "Android/media", 0.16f),
    StorageGroup("Screenshot", "2,1 GB", "4.337 file", 0.07f),
    StorageGroup("Dokumen", "665 MB", "PDF, Word, dan spreadsheet", 0.03f),
    StorageGroup("Lainnya", "660 MB", "File yang jenisnya belum dikenali", 0.03f),
    StorageGroup("Sampah dan cache", "172 MB", "5.310 file sementara, aman dihapus", 0.02f),
    StorageGroup("Installer APK", "89 MB", "6 file yang sudah terpasang", 0.01f)
)

private val ShowcaseTabs = listOf(
    LiquidGlassTab("Ringkasan", Icons.Outlined.DonutLarge),
    LiquidGlassTab("File", Icons.Outlined.Folder),
    LiquidGlassTab("Riwayat", Icons.Outlined.History),
    LiquidGlassTab("Akun", Icons.Outlined.PersonOutline)
)

/** Layar contoh: daftar yang di-scroll di bawah header dan tab bar kaca yang mengambang. */
@Composable
fun LiquidGlassShowcaseScreen(modifier: Modifier = Modifier) {
    val hazeState = remember { HazeState() }
    var selectedTab by remember { mutableIntStateOf(0) }
    var tabBarExpanded by remember { mutableStateOf(true) }
    var cleaned by remember { mutableStateOf(false) }

    // Scroll turun menyusutkan tab bar, scroll naik mengembangkannya lagi
    val scrollWatcher = remember {
        object : NestedScrollConnection {
            // Jarak dikumpulkan per arah, supaya scroll pelan pun tetap terhitung
            private var travelled = 0f

            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y * travelled < 0f) travelled = 0f
                travelled += available.y
                if (travelled < -48f) tabBarExpanded = false else if (travelled > 48f) tabBarExpanded = true
                return Offset.Zero
            }
        }
    }

    val statusBar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navigationBar = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Box(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .hazeSource(hazeState)
                .liquidGlassAmbientBackground()
                .nestedScroll(scrollWatcher),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = statusBar + 96.dp,
                bottom = navigationBar + 120.dp
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                LiquidGlassCard(hazeState = null) {
                    Text(
                        if (cleaned) "261 MB sudah dibersihkan" else "261 MB bisa dibersihkan sekarang",
                        style = LiquidGlassTokens.Title
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (cleaned) "File sementara dan installer lama sudah dihapus."
                        else "File sementara dan installer lama. Foto dan video tidak disentuh.",
                        style = LiquidGlassTokens.Footnote
                    )
                    Spacer(Modifier.height(18.dp))
                    LiquidGlassActionButton(
                        text = if (cleaned) "Dibersihkan" else "Bersihkan 261 MB",
                        icon = Icons.Outlined.CleaningServices,
                        enabled = !cleaned,
                        onClick = { cleaned = true },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
            items(StorageGroups, key = { it.name }) { group ->
                LiquidGlassCard(hazeState = null, onClick = {}) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(group.name, style = LiquidGlassTokens.Headline, modifier = Modifier.weight(1f))
                        Text(group.size, style = LiquidGlassTokens.Headline)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(group.detail, style = LiquidGlassTokens.Footnote)
                    Spacer(Modifier.height(14.dp))
                    // Porsi kelompok ini dari 32,6 GB file milik pengguna
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(LiquidGlassTokens.PillShape)
                            .background(Color.White.copy(alpha = 0.10f))
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth(group.share.coerceIn(0.02f, 1f))
                                .height(4.dp)
                                .clip(LiquidGlassTokens.PillShape)
                                .background(Color.White.copy(alpha = 0.72f))
                        )
                    }
                }
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = statusBar + 12.dp)
                .ios27DarkLiquidGlass(hazeState = hazeState, shape = LiquidGlassTokens.PillShape, interactive = false)
                .padding(horizontal = 28.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("Penyimpanan", style = LiquidGlassTokens.Headline)
            Text("32,6 GB file kamu dari 131 GB terpakai", style = LiquidGlassTokens.Footnote)
        }

        LiquidGlassFloatingTabBar(
            tabs = ShowcaseTabs,
            selectedIndex = selectedTab,
            onSelect = { selectedTab = it },
            expanded = tabBarExpanded,
            hazeState = hazeState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = navigationBar + 20.dp)
        )
    }
}
