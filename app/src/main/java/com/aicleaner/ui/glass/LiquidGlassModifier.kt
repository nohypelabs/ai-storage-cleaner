package com.aicleaner.ui.glass

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import android.os.SystemClock
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dev.chrisbanes.haze.ExperimentalHazeApi
import dev.chrisbanes.haze.HazeInputScale
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import android.provider.Settings
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

private val RimBrush = Brush.linearGradient(
    listOf(
        Color.White.copy(alpha = 0.48f),
        Color.White.copy(alpha = 0.10f),
        Color.White.copy(alpha = 0.02f),
        Color.White.copy(alpha = 0.22f)
    )
)

/**
 * Kaca cair gelap. Lapisannya dari belakang ke depan: bayangan jatuh, latar yang diburamkan dan
 * diberi tint, volume cembung (pendar atas dan pantulan bawah), lalu tepi yang menyala tidak simetris.
 * Di Android 13+ tepi kaca juga menekuk gambar di baliknya seperti lensa.
 *
 * [hazeState] harus milik `hazeSource` yang BUKAN leluhur elemen ini. Untuk kaca yang berada di dalam
 * sumbernya sendiri (misalnya kartu di daftar yang di-scroll) isi null: kaca hanya diberi [tint].
 * [interactionSource] dipakai kalau elemen sudah punya; tanpa itu sentuhan dipantau sendiri tanpa
 * mengambil event dari anak-anaknya.
 */
@OptIn(ExperimentalHazeApi::class)
@Composable
fun Modifier.ios27DarkLiquidGlass(
    hazeState: HazeState?,
    shape: Shape = LiquidGlassTokens.CardShape,
    interactionSource: InteractionSource? = null,
    interactive: Boolean = true,
    shadowElevation: Dp = 24.dp,
    tint: Color = LiquidGlassTokens.Tint,
    blurRadius: Dp = LiquidGlassTokens.BlurRadius,
    refraction: Boolean = true
): Modifier {
    val selfPressed = remember { mutableStateOf(false) }
    val pressed = when {
        !interactive -> false
        interactionSource != null -> interactionSource.collectIsPressedAsState().value
        else -> selfPressed.value
    }
    val press = animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = LiquidGlassTokens.pressSpring(),
        label = "glassPress"
    )

    val pressTracker = if (interactive && interactionSource == null) {
        Modifier.pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                selfPressed.value = true
                try {
                    waitForUpOrCancellation(pass = PointerEventPass.Initial)
                } finally {
                    selfPressed.value = false
                }
            }
        }
    } else Modifier

    val surface = if (hazeState != null) {
        Modifier.hazeEffect(
            state = hazeState,
            style = HazeStyle(
                backgroundColor = LiquidGlassTokens.Canvas,
                tints = listOf(HazeTint(tint)),
                blurRadius = blurRadius,
                noiseFactor = LiquidGlassTokens.NoiseFactor
            )
        ) {
            // Buram dihitung di resolusi lebih rendah; hasilnya toh diburamkan, bedanya tidak terlihat
            inputScale = HazeInputScale.Auto
        }
    } else Modifier

    val pressScale = if (interactive) {
        Modifier.graphicsLayer {
            val scale = 1f - 0.03f * press.value
            scaleX = scale
            scaleY = scale
        }
    } else Modifier

    // Kaca di dalam sumber (kartu daftar): tanpa buram, jadi tidak perlu lapisan potong sendiri.
    // Bentuknya digambar langsung supaya daftar panjang tetap ringan saat di-scroll.
    if (hazeState == null) {
        return this
            .then(pressTracker)
            .then(pressScale)
            .border(width = 1.dp, brush = RimBrush, shape = shape)
            .drawWithCache {
                val outline = shape.createOutline(size, layoutDirection, this)
                val volume = volumeBrush()
                val glow = glowBrush()
                onDrawWithContent {
                    if (tint.alpha > 0f) drawOutline(outline, tint)
                    drawOutline(outline, volume)
                    drawContent()
                    val p = press.value
                    if (p > 0.001f) drawOutline(outline, glow, alpha = (0.10f * p).coerceIn(0f, 1f))
                }
            }
    }

    return this
        .then(pressTracker)
        .then(pressScale)
        .shadow(
            elevation = shadowElevation,
            shape = shape,
            clip = false,
            ambientColor = Color.Black.copy(alpha = 0.75f),
            spotColor = Color.Black.copy(alpha = 0.85f)
        )
        // Tepi digambar di luar lapisan lensa supaya garisnya sendiri tidak ikut tertekuk
        .border(width = 1.dp, brush = RimBrush, shape = shape)
        .edgeRefraction(shape, enabled = refraction)
        .clip(shape)
        .then(surface)
        .drawWithCache {
            val volume = volumeBrush()
            val glow = glowBrush()
            onDrawWithContent {
                // Volume ada di bawah konten supaya teks tidak ikut memudar
                drawRect(volume)
                drawContent()
                val p = press.value
                if (p > 0.001f) drawRect(glow, alpha = (0.10f * p).coerceIn(0f, 1f))
            }
        }
}

// Volume cembung: pendar di sisi atas dan pantulan tipis di bawah
private fun volumeBrush() = Brush.verticalGradient(
    0f to Color.White.copy(alpha = 0.24f),
    0.32f to Color.Transparent,
    0.86f to Color.Transparent,
    1f to Color.White.copy(alpha = 0.06f)
)

private fun glowBrush() = Brush.verticalGradient(
    0f to Color.White,
    1f to Color.White.copy(alpha = 0.35f)
)

/** Lensa tepi: hanya Android 13+ dan bentuk bersudut bulat; selain itu kaca tetap tampil tanpa tekukan. */
@Composable
private fun Modifier.edgeRefraction(shape: Shape, enabled: Boolean): Modifier {
    if (!enabled || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || shape !is CornerBasedShape) return this
    return this.then(EdgeLens.modifier(shape))
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private object EdgeLens {
    // Di pita sepanjang tepi, tiap piksel mengambil warna dari titik yang lebih ke dalam.
    // Makin dekat tepi makin jauh gesernya, jadi gambar di balik kaca tampak melengkung ke luar.
    private const val SHADER = """
        uniform shader content;
        uniform float2 size;
        uniform float radius;
        uniform float band;
        uniform float strength;

        float sdRoundRect(float2 p, float2 b, float r) {
            float2 q = abs(p) - b + r;
            return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
        }

        half4 main(float2 coord) {
            float2 hs = size * 0.5;
            float2 p = coord - hs;
            float d = -sdRoundRect(p, hs, radius);
            if (d <= 0.0 || d >= band) {
                return content.eval(coord);
            }
            float2 n = float2(
                sdRoundRect(p + float2(1.0, 0.0), hs, radius) - sdRoundRect(p - float2(1.0, 0.0), hs, radius),
                sdRoundRect(p + float2(0.0, 1.0), hs, radius) - sdRoundRect(p - float2(0.0, 1.0), hs, radius)
            );
            float len = length(n);
            if (len < 0.0001) {
                return content.eval(coord);
            }
            float t = 1.0 - d / band;
            return content.eval(coord - (n / len) * (t * t * strength * band));
        }
    """

    @Composable
    fun modifier(shape: CornerBasedShape): Modifier {
        val shader = remember { RuntimeShader(SHADER) }
        return Modifier.graphicsLayer {
            val minSide = size.minDimension
            if (minSide <= 0f) return@graphicsLayer
            // Pita dibatasi supaya label di pil kecil tidak ikut tertekuk
            val band = min(12.dp.toPx(), minSide * 0.18f)
            shader.setFloatUniform("size", size.width, size.height)
            shader.setFloatUniform("radius", min(shape.topStart.toPx(size, this), minSide / 2f))
            shader.setFloatUniform("band", band)
            // Di bawah 0.5 pergeserannya tetap searah, jadi gambar tidak terlipat
            shader.setFloatUniform("strength", 0.45f)
            renderEffect = RenderEffect.createRuntimeShaderEffect(shader, "content").asComposeRenderEffect()
        }
    }
}

/** Saklar cahaya ambient. Hentikan selagi lembar atau dialog menutupi layar supaya animasinya tidak berebut frame. */
object LiquidGlassAmbient {
    @Volatile var paused = false
}

private const val AmbientPeriodMs = 36_000L
// Cahayanya bergeser sangat pelan, jadi cukup digambar ulang beberapa kali per detik
private const val AmbientStepMs = 90L
private const val AmbientDownscale = 8

/**
 * Fase 0..1 untuk gerak cahaya ambient. Bagikan satu fase ke semua latar yang harus bergerak serempak.
 * Diam kalau animasi sistem dimatikan, dan berhenti selama layar tidak terlihat.
 */
@Composable
fun rememberLiquidGlassAmbientPhase(): State<Float> {
    val context = LocalContext.current
    val animationsOff = remember(context) {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    val phase = remember { mutableFloatStateOf(0f) }
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(animationsOff, lifecycleOwner) {
        if (animationsOff) return@LaunchedEffect
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                if (!LiquidGlassAmbient.paused) {
                    phase.floatValue = (SystemClock.uptimeMillis() % AmbientPeriodMs) / AmbientPeriodMs.toFloat()
                }
                delay(AmbientStepMs)
            }
        }
    }
    return phase
}

/**
 * Kanvas di balik kaca: gelap dengan aurora (safir, ungu, sian, magenta) dan pita cahaya miring yang
 * bergeser pelan. Pita memberi kaca garis terang untuk "ditangkap": dibanding bola cahaya saja, tepi
 * dan isi kartu jadi lebih kontras terhadap latar tanpa menurunkan keterbacaan teks. Pasang di elemen
 * yang juga menjadi `hazeSource`.
 *
 * Gradiennya digambar ke bitmap kecil lalu diregangkan: gradien selayar penuh terlalu mahal untuk
 * digambar ulang tiap frame saat daftar di-scroll.
 */
@Composable
fun Modifier.liquidGlassAmbientBackground(phase: State<Float>? = null): Modifier {
    val clock = phase ?: rememberLiquidGlassAmbientPhase()
    return drawWithCache {
        val width = (size.width / AmbientDownscale).roundToInt()
        val height = (size.height / AmbientDownscale).roundToInt()
        if (width <= 0 || height <= 0) return@drawWithCache onDrawBehind { drawRect(LiquidGlassTokens.Canvas) }

        val bitmap = ImageBitmap(width, height)
        val canvas = Canvas(bitmap)
        val scope = CanvasDrawScope()
        val bitmapSize = Size(width.toFloat(), height.toFloat())
        val screenSize = IntSize(size.width.roundToInt(), size.height.roundToInt())
        var drawnPhase = Float.NaN

        onDrawBehind {
            val now = clock.value
            if (now != drawnPhase) {
                scope.draw(this, layoutDirection, canvas, bitmapSize) { drawAmbient(now) }
                drawnPhase = now
            }
            drawImage(bitmap, dstSize = screenSize, filterQuality = FilterQuality.Low)
        }
    }
}

private val AmbientCyan = Color(0xFF0891B2)
private val AmbientMagenta = Color(0xFFBE185D)
private val AmbientSky = Color(0xFF60A5FA)
private val AmbientLilac = Color(0xFFA78BFA)

private fun DrawScope.drawAmbient(phase: Float) {
    drawRect(LiquidGlassTokens.Canvas)
    val angle = phase * 2f * PI.toFloat()

    fun orb(color: Color, x: Float, y: Float, radius: Float, driftX: Float, driftY: Float, turns: Float, offset: Float) {
        val center = Offset(
            size.width * (x + driftX * cos(angle * turns + offset)),
            size.height * (y + driftY * sin(angle * turns + offset))
        )
        drawRect(
            Brush.radialGradient(
                colors = listOf(color, Color.Transparent),
                center = center,
                radius = size.width * radius
            )
        )
    }

    // Pita cahaya miring: garis tengahnya lewat (x, y) dan naik-turun pelan; width = setengah lebar pita
    fun ribbon(color: Color, x: Float, y: Float, tilt: Float, width: Float, drift: Float, turns: Float, offset: Float) {
        val cx = size.width * x
        val cy = size.height * (y + drift * sin(angle * turns + offset))
        val nx = -sin(tilt)
        val ny = cos(tilt)
        val half = size.width * width
        drawRect(
            Brush.linearGradient(
                0f to Color.Transparent, 0.5f to color, 1f to Color.Transparent,
                start = Offset(cx - nx * half, cy - ny * half),
                end = Offset(cx + nx * half, cy + ny * half)
            )
        )
    }

    orb(LiquidGlassTokens.AmbientSapphire.copy(alpha = 0.34f), 0.86f, 0.12f, 0.80f, 0.10f, 0.06f, 1f, 0f)
    orb(LiquidGlassTokens.AmbientViolet.copy(alpha = 0.28f), 0.08f, 0.55f, 0.75f, 0.08f, 0.09f, 2f, 1.7f)
    orb(AmbientCyan.copy(alpha = 0.18f), 0.85f, 0.90f, 0.70f, 0.10f, 0.05f, 1f, 3.4f)
    orb(AmbientMagenta.copy(alpha = 0.12f), 0.12f, 0.98f, 0.55f, 0.08f, 0.04f, 2f, 0.6f)
    ribbon(AmbientSky.copy(alpha = 0.28f), 0.5f, 0.30f, -0.45f, 0.15f, 0.05f, 1f, 0.4f)
    ribbon(AmbientLilac.copy(alpha = 0.22f), 0.5f, 0.68f, -0.30f, 0.11f, 0.06f, 2f, 2.1f)
    ribbon(AmbientSky.copy(alpha = 0.12f), 0.5f, 0.95f, -0.55f, 0.10f, 0.04f, 1f, 4.0f)
}
