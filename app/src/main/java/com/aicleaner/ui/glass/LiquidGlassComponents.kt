package com.aicleaner.ui.glass

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState

/**
 * Kartu kaca. Kartu yang ikut di-scroll di dalam `hazeSource` harus memakai [hazeState] null
 * (lihat [ios27DarkLiquidGlass]); kartu yang mengambang di atas sumber boleh memakai state-nya.
 */
@Composable
fun LiquidGlassCard(
    hazeState: HazeState?,
    modifier: Modifier = Modifier,
    shape: Shape = LiquidGlassTokens.CardShape,
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(20.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    Column(
        modifier = modifier
            .ios27DarkLiquidGlass(
                hazeState = hazeState,
                shape = shape,
                interactionSource = interactionSource,
                interactive = onClick != null,
                shadowElevation = if (hazeState != null) 24.dp else 0.dp
            )
            .then(
                if (onClick != null) Modifier.clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = onClick
                ) else Modifier
            )
            .padding(contentPadding),
        content = content
    )
}

/** Tombol aksi utama: satu-satunya tempat warna aksen dipakai penuh. */
@Composable
fun LiquidGlassActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val press by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = LiquidGlassTokens.pressSpring(),
        label = "actionPress"
    )
    Row(
        modifier = modifier
            .graphicsLayer {
                val scale = 1f - 0.03f * press
                scaleX = scale
                scaleY = scale
                alpha = if (enabled) 1f else 0.45f
            }
            .shadow(
                elevation = 18.dp,
                shape = LiquidGlassTokens.PillShape,
                clip = false,
                ambientColor = LiquidGlassTokens.Accent,
                spotColor = LiquidGlassTokens.Accent
            )
            .clip(LiquidGlassTokens.PillShape)
            .background(LiquidGlassTokens.Accent)
            .drawWithContent {
                // Pendar putih di dalam sisi atas, menguat saat ditekan
                drawRect(
                    Brush.verticalGradient(
                        0f to Color.White.copy(alpha = 0.30f + 0.10f * press),
                        0.55f to Color.Transparent
                    )
                )
                drawContent()
            }
            .border(
                width = 1.dp,
                brush = Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = 0.55f), Color.White.copy(alpha = 0.06f))
                ),
                shape = LiquidGlassTokens.PillShape
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick
            )
            .defaultMinSize(minHeight = 50.dp)
            .padding(horizontal = 24.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, style = LiquidGlassTokens.Headline.copy(color = Color.White))
    }
}

data class LiquidGlassTab(val label: String, val icon: ImageVector)

/**
 * Tab bar mengambang. [expanded] false menyusutkannya jadi deretan ikon saja; biasanya diikat ke
 * arah scroll (turun = susut, naik = kembang).
 */
@Composable
fun LiquidGlassFloatingTabBar(
    tabs: List<LiquidGlassTab>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    expanded: Boolean,
    hazeState: HazeState?,
    modifier: Modifier = Modifier
) {
    val barPadding by animateDpAsState(
        targetValue = if (expanded) 6.dp else 4.dp,
        animationSpec = LiquidGlassTokens.layoutSpring(),
        label = "tabBarPadding"
    )
    val tabHorizontal by animateDpAsState(
        targetValue = if (expanded) 18.dp else 13.dp,
        animationSpec = LiquidGlassTokens.layoutSpring(),
        label = "tabHorizontal"
    )
    val tabVertical by animateDpAsState(
        targetValue = if (expanded) 8.dp else 10.dp,
        animationSpec = LiquidGlassTokens.layoutSpring(),
        label = "tabVertical"
    )
    Row(
        modifier = modifier
            // Tiap tab punya respons tekan sendiri, jadi bar-nya tidak ikut menyusut.
            // Lensa tepi dimatikan: pil tab yang aktif menempel ke tepi bar dan akan ikut tertekuk.
            .ios27DarkLiquidGlass(
                hazeState = hazeState,
                shape = LiquidGlassTokens.PillShape,
                interactive = false,
                refraction = false
            )
            .padding(barPadding),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        tabs.forEachIndexed { index, tab ->
            val selected = index == selectedIndex
            val interactionSource = remember { MutableInteractionSource() }
            val pressed by interactionSource.collectIsPressedAsState()
            val press by animateFloatAsState(
                targetValue = if (pressed) 1f else 0f,
                animationSpec = LiquidGlassTokens.pressSpring(),
                label = "tabPress"
            )
            val fill by animateColorAsState(
                targetValue = if (selected) LiquidGlassTokens.Accent else Color.Transparent,
                animationSpec = LiquidGlassTokens.layoutSpring(),
                label = "tabFill"
            )
            val content by animateColorAsState(
                targetValue = if (selected) Color.White else LiquidGlassTokens.LabelSecondary,
                animationSpec = LiquidGlassTokens.layoutSpring(),
                label = "tabContent"
            )
            Column(
                modifier = Modifier
                    .graphicsLayer {
                        val scale = 1f - 0.03f * press
                        scaleX = scale
                        scaleY = scale
                    }
                    .clip(LiquidGlassTokens.PillShape)
                    .background(fill)
                    .drawWithContent {
                        if (selected) {
                            drawRect(
                                Brush.verticalGradient(
                                    0f to Color.White.copy(alpha = 0.28f),
                                    0.6f to Color.Transparent
                                )
                            )
                        }
                        drawContent()
                    }
                    .clickable(
                        interactionSource = interactionSource,
                        indication = null,
                        role = Role.Tab,
                        onClick = { onSelect(index) }
                    )
                    .padding(horizontal = tabHorizontal, vertical = tabVertical),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = tab.icon,
                    // Saat label disembunyikan, ikon yang membawa namanya
                    contentDescription = if (expanded) null else tab.label,
                    tint = content,
                    modifier = Modifier.size(22.dp)
                )
                AnimatedVisibility(
                    visible = expanded,
                    enter = expandVertically(LiquidGlassTokens.layoutSpring()) + fadeIn(LiquidGlassTokens.layoutSpring()),
                    exit = shrinkVertically(LiquidGlassTokens.layoutSpring()) + fadeOut(LiquidGlassTokens.layoutSpring())
                ) {
                    Text(
                        text = tab.label,
                        style = LiquidGlassTokens.TabLabel.copy(color = content),
                        maxLines = 1,
                        modifier = Modifier.padding(top = 3.dp)
                    )
                }
            }
        }
    }
}
