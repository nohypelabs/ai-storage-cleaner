package com.aicleaner.ui.screens

import android.provider.Settings
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.aicleaner.ui.glass.LiquidGlassAmbient
import com.aicleaner.ui.theme.glass
import com.aicleaner.ui.theme.glassElevation
import kotlin.math.cos
import kotlin.math.sin

// Seperempat lebih besar dari tombol di kiri-kanannya, tapi masih di dalam tinggi header
private val HeaderLogoSize = 60.dp

/** Logo di tengah header: lensa kaca berisi kilau Beresin yang terus bergerak pelan. */
@Composable
internal fun HeaderLogo(active: Boolean, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.size(HeaderLogoSize).glass(CircleShape, blur = true),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = glassElevation(3.dp)
    ) {
        BeresinLogo(
            active = active,
            modifier = Modifier
                .fillMaxSize()
                .semantics { contentDescription = if (active) "Beresin, lagi bekerja" else "Beresin" }
        )
    }
}

/**
 * Dua kilau dari ikon aplikasi yang terus digambar ulang: kilau besar bernapas dan bergoyang,
 * kilau kecil berkedip dan mengambang di dekatnya. [active] mempercepat geraknya selagi asisten bekerja.
 * Diam kalau animasi sistem dimatikan, dan berhenti selama layar tidak terlihat atau panel terbuka.
 */
@Composable
internal fun BeresinLogo(
    modifier: Modifier = Modifier,
    active: Boolean = false,
    color: Color = MaterialTheme.colorScheme.onSurface
) {
    val context = LocalContext.current
    val animationsOff = remember(context) {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    val time = remember { mutableFloatStateOf(0f) }
    val speed = animateFloatAsState(if (active) ActiveSpeed else 1f, tween(600), label = "logoSpeed")
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(animationsOff, lifecycleOwner) {
        if (animationsOff) return@LaunchedEffect
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var last = 0L
            while (true) {
                withFrameNanos { now ->
                    // Geraknya pelan, jadi cukup 30 gambar per detik: tiap gambar ulang ikut menggambar
                    // ulang kaca buram di sekitarnya
                    if (now - last >= LogoStepNanos) {
                        if (last != 0L && !LiquidGlassAmbient.paused) {
                            // Jeda panjang (layar baru kembali) tidak boleh membuat logonya melompat
                            time.floatValue += ((now - last) / 1e9f).coerceAtMost(0.05f) * speed.value
                        }
                        last = now
                    }
                }
            }
        }
    }

    val path = remember { Path() }
    // Waktu hanya dibaca di fase gambar, jadi tidak ada komposisi atau layout ulang per frame
    Canvas(modifier) {
        val t = time.floatValue
        // Satuan mengikuti ikon aplikasi: lensa berdiameter 62
        val unit = size.minDimension / 62f
        val breath = sin(t * 2.1f)

        val big = Offset(center.x - 2.5f * unit, center.y + 3.3f * unit)
        rotate(degrees = 7f * sin(t * 0.9f), pivot = big) {
            sparkle(path, big, 18f * unit * (1f + 0.13f * breath), 18f * unit * (1f - 0.13f * breath))
            drawPath(path, color)
        }

        val small = Offset(
            center.x + (13.1f + 1.3f * cos(t * 1.3f)) * unit,
            center.y + (-11.5f + 1.3f * sin(t * 1.7f)) * unit
        )
        val twinkle = 8.2f * unit * (0.74f + 0.26f * sin(t * 2.1f + 2.2f))
        rotate(degrees = -14f * sin(t * 0.9f + 1f), pivot = small) {
            sparkle(path, small, twinkle, twinkle)
            drawPath(path, color)
        }
    }
}

private const val ActiveSpeed = 2.6f
private const val LogoStepNanos = 30_000_000L

// Empat arah ujung kilau: atas, kanan, bawah, kiri
private val TipX = floatArrayOf(0f, 1f, 0f, -1f)
private val TipY = floatArrayOf(-1f, 0f, 1f, 0f)

/** Kilau empat ujung dengan sisi cekung; [vertical] dan [horizontal] panjang ujungnya dari [c]. */
private fun DrawScope.sparkle(path: Path, c: Offset, vertical: Float, horizontal: Float) {
    val pinch = 0.09f * (vertical + horizontal) / 2f
    path.rewind()
    path.moveTo(c.x, c.y - vertical)
    for (i in 0 until 4) {
        val j = (i + 1) % 4
        val from = if (i % 2 == 0) vertical else horizontal
        val to = if (j % 2 == 0) vertical else horizontal
        path.cubicTo(
            c.x + TipX[i] * from * 0.41f + TipX[j] * pinch, c.y + TipY[i] * from * 0.41f + TipY[j] * pinch,
            c.x + TipX[j] * to * 0.41f + TipX[i] * pinch, c.y + TipY[j] * to * 0.41f + TipY[i] * pinch,
            c.x + TipX[j] * to, c.y + TipY[j] * to
        )
    }
    path.close()
}
