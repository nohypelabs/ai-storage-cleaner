package com.aicleaner.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.aicleaner.ui.glass.ios27DarkLiquidGlass
import com.aicleaner.ui.glass.liquidGlassAmbientBackground
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource

/** True saat tema Dark Glass aktif. Komponen memakainya untuk menggambar kaca, bukan kartu berbayang. */
val LocalGlass = staticCompositionLocalOf { false }

/** Sumber blur tema Dark Glass; null di tema lain. */
val LocalHazeState = staticCompositionLocalOf<HazeState?> { null }

/** Satu jam bersama untuk cahaya ambient, supaya semua latar bergerak serempak; null di tema lain. */
val LocalGlassAmbientPhase = staticCompositionLocalOf<State<Float>?> { null }

/** Bayangan Material dimatikan di tema kaca; kaca yang mengambang punya bayangannya sendiri. */
@Composable
fun glassElevation(elevation: Dp): Dp = if (LocalGlass.current) 0.dp else elevation

/** Tandai konten yang boleh terlihat buram dari balik kaca yang mengambang di atasnya. */
@Composable
fun Modifier.glassSource(): Modifier {
    val state = LocalHazeState.current ?: return this
    return hazeSource(state)
}

/**
 * Kaca cair di atas sebuah permukaan. [blur] untuk permukaan yang mengambang di luar [glassSource]:
 * memburamkan konten di baliknya, berbayangan, dan merespons sentuhan. Tanpa [blur] (permukaan yang
 * ikut di-scroll di dalam sumber) hanya volume dan tepinya yang digambar. Tidak berefek di tema lain.
 */
@Composable
fun Modifier.glass(shape: Shape, blur: Boolean = false): Modifier {
    if (!LocalGlass.current) return this
    val hazeState = if (blur) LocalHazeState.current else null
    return ios27DarkLiquidGlass(
        hazeState = hazeState,
        shape = shape,
        interactive = blur,
        shadowElevation = if (blur) 24.dp else 0.dp,
        // Permukaan di dalam sumber sudah punya warna tembus pandangnya sendiri
        tint = if (blur) com.aicleaner.ui.glass.LiquidGlassTokens.Tint else Color.Transparent,
        // Lensa tepi butuh lapisan offscreen per elemen dan hampir tidak terlihat di pil kecil
        refraction = false
    )
}

/** Latar tema Dark Glass: kanvas gelap dengan cahaya ambient yang bergerak pelan. */
@Composable
fun Modifier.glassBackdrop(): Modifier {
    if (!LocalGlass.current) return this
    return liquidGlassAmbientBackground(LocalGlassAmbientPhase.current)
}
