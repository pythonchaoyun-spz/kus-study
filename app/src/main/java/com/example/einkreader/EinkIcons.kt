package com.example.einkreader

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Icon sizing shared by every reader/library icon button. */
object EinkIconDefaults {
    /** Drawn glyph size. */
    val GlyphSize: Dp = 36.dp
    /** Smallest touch target (Material accessibility minimum for E Ink finger taps). */
    val MinTouchTarget: Dp = 56.dp
    /** Border of bordered buttons: solid, no shadow, no translucency (E Ink). */
    val BorderWidth: Dp = 2.dp
}

/**
 * Material-style icon button: [EinkIconDefaults.GlyphSize] glyph inside a >= 56dp tap target, no ripple
 * and no animation. Requires `androidx.compose.material:material-icons-extended`.
 */
@Composable
fun EinkIconButton(
    icon: ImageVector,
    contentDescription: String,
    modifier: Modifier = Modifier,
    bordered: Boolean = true,
    glyphSize: Dp = EinkIconDefaults.GlyphSize,
    onClick: () -> Unit,
) {
    val box = modifier
        .sizeIn(minWidth = EinkIconDefaults.MinTouchTarget, minHeight = EinkIconDefaults.MinTouchTarget)
        .let { if (bordered) it.border(EinkIconDefaults.BorderWidth, Ink) else it }
        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onClick() }
    Box(box, contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription, Modifier.size(glyphSize), tint = Ink)
    }
}

object EinkIcons {
    /**
     * Bookmark list: Material "bookmark" ribbon with V-notch (left) + three thin text lines (right),
     * on the 24dp Material grid. Outline only, so it stays crisp on 1-bit E Ink.
     */
    val BookmarkList: ImageVector by lazy {
        ImageVector.Builder(
            name = "BookmarkList", defaultWidth = 24.dp, defaultHeight = 24.dp,
            viewportWidth = 24f, viewportHeight = 24f,
        ).apply {
            path(
                fill = null, stroke = SolidColor(Color.Black), strokeLineWidth = 1.5f,
                strokeLineJoin = StrokeJoin.Miter,
            ) {
                moveTo(3f, 3f); lineTo(11f, 3f); lineTo(11f, 21f); lineTo(7f, 17f); lineTo(3f, 21f); close()
            }
            path(
                fill = null, stroke = SolidColor(Color.Black), strokeLineWidth = 1.25f,
                strokeLineCap = StrokeCap.Butt,
            ) {
                for (y in floatArrayOf(7f, 12f, 17f)) { moveTo(14f, y); lineTo(21f, y) }
            }
        }.build()
    }

    /** Bookshelf: two upright spines (middle taller) and a third leaning on them, banded near each top, outline only. */
    val BookshelfSpines: ImageVector by lazy {
        ImageVector.Builder(
            name = "BookshelfSpines", defaultWidth = 24.dp, defaultHeight = 24.dp,
            viewportWidth = 24f, viewportHeight = 24f,
        ).apply {
            path(
                fill = null, stroke = SolidColor(Color.Black), strokeLineWidth = 1.5f,
                strokeLineJoin = StrokeJoin.Miter,
            ) {
                moveTo(3f, 5f); lineTo(7f, 5f); lineTo(7f, 21f); lineTo(3f, 21f); close()
                moveTo(10f, 3f); lineTo(14f, 3f); lineTo(14f, 21f); lineTo(10f, 21f); close()
                moveTo(16.14f, 5.31f); lineTo(19.63f, 5.00f); lineTo(21.00f, 20.69f); lineTo(17.51f, 21.00f); close()
            }
            path(
                fill = null, stroke = SolidColor(Color.Black), strokeLineWidth = 1.25f,
                strokeLineCap = StrokeCap.Butt,
            ) {
                moveTo(3f, 8f); lineTo(7f, 8f)
                moveTo(10f, 6f); lineTo(14f, 6f)
                moveTo(16.40f, 8.29f); lineTo(19.89f, 7.99f)
            }
        }.build()
    }
}
