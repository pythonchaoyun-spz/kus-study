package com.example.einkreader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Toc
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.East
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.South
import androidx.compose.material.icons.outlined.TextFormat
import androidx.compose.material.icons.outlined.ViewWeek
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/** Overlay toolbar. Its caller supplies a Box overlay so it never reserves page space. */
@Composable
internal fun ReaderToolbar(
    isVertical: Boolean,
    onAction: (ToolbarAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(modifier = modifier.fillMaxWidth(), color = Paper, tonalElevation = 3.dp) {
        Row(horizontalArrangement = Arrangement.SpaceEvenly) {
            ToolbarButton(Icons.Outlined.ViewWeek, "書架") { onAction(ToolbarAction.SHELF) }
            ToolbarButton(Icons.AutoMirrored.Outlined.Toc, "目錄", glyphSize = 36.dp) { onAction(ToolbarAction.TOC) }
            ToolbarButton(Icons.Outlined.Bookmarks, "書籤清單", glyphSize = 36.dp) { onAction(ToolbarAction.BOOKMARKS) }
            DirectionButton(isVertical) { onAction(ToolbarAction.DIRECTION) }
            ToolbarButton(Icons.Outlined.Search, "搜尋") { onAction(ToolbarAction.SEARCH) }
            ToolbarButton(Icons.Outlined.Settings, "設定") { onAction(ToolbarAction.SETTINGS) }
        }
    }
}

@Composable
private fun ToolbarButton(icon: ImageVector, description: String, glyphSize: Dp = 32.dp, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(56.dp)) {
        Icon(imageVector = icon, contentDescription = description, tint = Ink, modifier = Modifier.size(glyphSize))
    }
}

@Composable
private fun DirectionButton(isVertical: Boolean, onClick: () -> Unit) {
    val description = if (isVertical) "排版方向：目前直排，切換為橫排" else "排版方向：目前橫排，切換為直排"
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(56.dp).semantics { contentDescription = description },
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Box(Modifier.size(24.dp)) {
                Icon(
                    imageVector = Icons.Outlined.TextFormat,
                    contentDescription = null,
                    modifier = Modifier
                        .offset(x = if (isVertical) (-5).dp else 0.dp, y = if (isVertical) 2.5.dp else (-4).dp)
                        .size(24.dp)
                        .drawWithContent {
                            clipRect(bottom = size.height * 16f / 24f) { this@drawWithContent.drawContent() }
                        },
                    tint = Ink,
                )
                Icon(
                    imageVector = if (isVertical) Icons.Outlined.South else Icons.Outlined.East,
                    contentDescription = null,
                    modifier = Modifier.offset(x = if (isVertical) 11.dp else 5.dp, y = if (isVertical) 5.dp else 11.dp).size(14.dp),
                    tint = Ink,
                )
            }
        }
    }
}
