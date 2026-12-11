package com.aicleaner.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.group
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import com.aicleaner.scanner.FileCategory
import com.aicleaner.scanner.FindingType
import com.aicleaner.scanner.SafetyLevel
import com.aicleaner.scanner.Suggestion
import com.aicleaner.ui.theme.AccentGreen
import com.aicleaner.ui.theme.AccentRed
import com.aicleaner.ui.theme.Clay

// Satu sumber ikon garis (Material Outlined) untuk data scanner, pengganti emoji.

val FileCategory.icon: ImageVector
    get() = when (this) {
        FileCategory.IMAGES -> Icons.Outlined.Image
        FileCategory.VIDEOS -> Icons.Outlined.Videocam
        FileCategory.DOCUMENTS -> Icons.Outlined.Description
        FileCategory.APK_FILES -> Icons.Outlined.Inventory2
        FileCategory.TRASH -> Icons.Outlined.Delete
        FileCategory.OTHERS -> Icons.Outlined.Folder
    }

val FindingType.icon: ImageVector
    get() = when (this) {
        FindingType.DUPLICATE -> Icons.Outlined.ContentCopy
        FindingType.OLD_FILE -> Icons.Outlined.History
        FindingType.LARGE_FILE -> Icons.Outlined.Straighten
        FindingType.UNUSED_FILE -> Icons.Outlined.Bedtime
        FindingType.SCREENSHOT -> Icons.Outlined.Screenshot
        FindingType.CLUTTER -> Icons.Outlined.Delete
    }

val Suggestion.icon: ImageVector
    get() = when (id) {
        "clean_trash" -> Icons.Outlined.Delete
        "review_apks" -> Icons.Outlined.Inventory2
        "organize_screenshots" -> Icons.Outlined.Screenshot
        "organize_downloads" -> Icons.Outlined.Download
        "remove_duplicates" -> Icons.Outlined.ContentCopy
        else -> Icons.AutoMirrored.Outlined.InsertDriveFile
    }

val SafetyLevel.color: Color
    get() = when (this) {
        SafetyLevel.SAFE -> AccentGreen
        SafetyLevel.MODERATE -> Clay
        SafetyLevel.CAREFUL -> AccentRed
    }

@Composable
fun AppIcon(icon: ImageVector, size: Dp, tint: Color = LocalContentColor.current) {
    Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(size))
}

@Composable
fun SafetyDot(level: SafetyLevel, size: Dp) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(level.color)
    )
}

private fun sketch(name: String, block: ImageVector.Builder.() -> Unit): ImageVector =
    ImageVector.Builder(name, 48.dp, 48.dp, 48f, 48f).apply(block).build()

private fun ImageVector.Builder.stroke(width: Float = 1.5f, block: androidx.compose.ui.graphics.vector.PathBuilder.() -> Unit) =
    path(
        stroke = SolidColor(Color.Black),
        strokeLineWidth = width,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
        pathBuilder = block
    )

/** Sapu bersandar dengan debu yang beterbangan: ilustrasi garis di atas sapaan pembuka. */
internal val BroomSketch: ImageVector by lazy {
    sketch("Broom") {
        group(rotate = 32f, pivotX = 24f, pivotY = 24f) {
            // Gagang
            stroke { moveTo(24f, 1.5f); verticalLineTo(21f) }
            // Ikatan
            stroke {
                moveTo(18.5f, 21f); horizontalLineTo(29.5f)
                curveTo(30.6f, 21f, 31.5f, 21.9f, 31.5f, 23f)
                verticalLineTo(25.5f); horizontalLineTo(16.5f); verticalLineTo(23f)
                curveTo(16.5f, 21.9f, 17.4f, 21f, 18.5f, 21f)
                close()
            }
            // Ijuk yang melebar ke bawah
            stroke {
                moveTo(16.5f, 25.5f)
                curveTo(15.6f, 30.5f, 13.6f, 35.5f, 11.5f, 40f)
                curveTo(19.5f, 42.6f, 28.5f, 42.6f, 36.5f, 40f)
                curveTo(34.4f, 35.5f, 32.4f, 30.5f, 31.5f, 25.5f)
            }
            stroke(1.2f) {
                moveTo(20.6f, 29.5f); curveTo(20.2f, 33.5f, 19.4f, 37f, 18.2f, 40.6f)
                moveTo(24f, 29.5f); verticalLineTo(41f)
                moveTo(27.4f, 29.5f); curveTo(27.8f, 33.5f, 28.6f, 37f, 29.8f, 40.6f)
            }
        }
        // Lantai
        stroke { moveTo(3f, 45.5f); curveTo(14f, 44.6f, 30f, 46.2f, 45f, 45.2f) }
        // Kilau bekas disapu
        stroke(1.3f) {
            moveTo(37.5f, 31f); verticalLineTo(37f)
            moveTo(34.5f, 34f); horizontalLineTo(40.5f)
            moveTo(43.5f, 39f); verticalLineTo(42f)
            moveTo(42f, 40.5f); horizontalLineTo(45f)
        }
    }
}

/** Lonceng kecil yang bergetar: ilustrasi di atas pengingat yang dikirim asisten tanpa diminta. */
internal val NudgeSketch: ImageVector by lazy {
    sketch("Nudge") {
        group(rotate = -10f, pivotX = 24f, pivotY = 24f) {
            stroke {
                moveTo(24f, 8f)
                curveTo(17.4f, 8f, 13f, 13f, 13f, 20f)
                verticalLineTo(28f)
                curveTo(13f, 31f, 11.5f, 33f, 9.5f, 35.5f)
                horizontalLineTo(38.5f)
                curveTo(36.5f, 33f, 35f, 31f, 35f, 28f)
                verticalLineTo(20f)
                curveTo(35f, 13f, 30.6f, 8f, 24f, 8f)
                close()
            }
            stroke { moveTo(24f, 4.5f); verticalLineTo(8f) }
            stroke { moveTo(20f, 39f); curveTo(21f, 42.3f, 27f, 42.3f, 28f, 39f) }
        }
        // Getar
        stroke(1.3f) {
            moveTo(5.5f, 15f); curveTo(4f, 18f, 4f, 22f, 5f, 25f)
            moveTo(42.5f, 9f); curveTo(44.6f, 12f, 45f, 16f, 44.2f, 19.5f)
        }
    }
}
