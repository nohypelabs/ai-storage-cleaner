package com.aicleaner.ui.glass

import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Token warna, bentuk, teks, dan pegas untuk kaca cair gelap (mode tinted). */
object LiquidGlassTokens {
    // Kanvas tidak hitam mati: cahaya ambient di atasnya yang membuat kaca terlihat membias
    val Canvas = Color(0xFF060609)
    val AmbientSapphire = Color(0xFF1D4ED8)
    val AmbientViolet = Color(0xFF6D28D9)

    // Sengaja bening: tint tipis dan buram sempit supaya konten di balik kaca masih terbaca sebagai bentuk
    val Tint = Color(0xFF121217).copy(alpha = 0.32f)
    val BlurRadius = 11.dp
    const val NoiseFactor = 0.035f

    val LabelPrimary = Color.White.copy(alpha = 0.94f)
    val LabelSecondary = Color(0xFFEBEBF5).copy(alpha = 0.60f)
    /** Hanya untuk aksi utama dan pil tab yang aktif. */
    val Accent = Color(0xFF0A84FF)

    val CardShape: Shape = RoundedCornerShape(28.dp)
    val PillShape: Shape = CircleShape

    // Bayangan tipis menjaga teks tetap tajam di atas latar yang bergerak
    private val LabelShadow = Shadow(
        color = Color.Black.copy(alpha = 0.45f),
        offset = Offset(0f, 2f),
        blurRadius = 4f
    )

    val Title = TextStyle(
        color = LabelPrimary,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.3).sp,
        shadow = LabelShadow
    )
    val Headline = TextStyle(
        color = LabelPrimary,
        fontSize = 17.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.2).sp,
        shadow = LabelShadow
    )
    val Body = TextStyle(
        color = LabelPrimary,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        shadow = LabelShadow
    )
    val Footnote = TextStyle(
        color = LabelSecondary,
        fontSize = 13.sp,
        lineHeight = 18.sp
    )
    val TabLabel = TextStyle(
        color = LabelPrimary,
        fontSize = 11.sp,
        lineHeight = 13.sp,
        fontWeight = FontWeight.Medium
    )

    /** Pegas untuk respons sentuhan. */
    fun <T> pressSpring(): SpringSpec<T> = spring(dampingRatio = 0.65f, stiffness = 400f)

    /** Pegas untuk perubahan ukuran dan posisi. */
    fun <T> layoutSpring(): SpringSpec<T> = spring(dampingRatio = 0.78f, stiffness = 320f)
}
