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
