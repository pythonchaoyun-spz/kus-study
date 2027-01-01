package com.example.einkreader

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val CoverBorderWidth = 2.dp
private val PlaceholderHorizontalPadding = 8.dp
private val PlaceholderVerticalPadding = 20.dp
private val PlaceholderAuthorSpacing = 8.dp
private val ProgressHeight = 9.dp
private val ProgressTrackGray = Color(0xFFAAAAAA)
private val BadgeInset = 5.dp
private val BadgePaddingH = 6.dp
private val BadgePaddingV = 2.dp
private const val BADGE_TEXT_SP = 13
private const val PLACEHOLDER_TITLE_MAX_LINES = 5
private const val PLACEHOLDER_AUTHOR_MAX_LINES = 2
private const val PLACEHOLDER_AUTHOR_SCALE = 0.75f
private const val LINE_HEIGHT_RATIO = 1.2f

@Composable
internal fun TileCover(vm: ReaderViewModel, book: LibraryItem, modifier: Modifier, titleSizeSp: Int) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        key(book.id, book.coverFile) {
            val bmp by produceState<android.graphics.Bitmap?>(null, book.id, book.coverFile) {
                value = withContext(Dispatchers.IO) {
                    vm.repo.coverFile(book)?.let { f ->
                        runCatching { BitmapFactory.decodeFile(f.absolutePath) }.getOrNull()
                    }
                }
            }
            val bitmap = bmp
            val total = book.totalChapters
            val fraction = if (total > 0 && !ReaderRules.isUnreadBook(book.lastOpenedAt)) {
                ((book.chapter + 1).toFloat() / total).coerceIn(0f, 1f).coerceAtLeast(0.015f)
            } else 0f
            val unread = ReaderRules.isUnreadBook(book.lastOpenedAt)
            if (book.coverFile.isEmpty() || bitmap == null) {
                Box(Modifier.fillMaxSize()) {
                    CoverPlaceholder(book, titleSizeSp)
                    ShelfProgress(fraction, Modifier.align(Alignment.BottomCenter))
                    if (unread) NewBadge(Modifier.align(Alignment.TopStart))
                }
            } else {
                val image = remember(bitmap) { bitmap.asImageBitmap() }
                Box(
                    modifier = Modifier.fillMaxSize(),
                ) {
                    Image(
                        bitmap = image,
                        contentDescription = book.title,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Fit,
                    )
                    ShelfProgress(fraction, Modifier.align(Alignment.BottomCenter))
                    if (unread) NewBadge(Modifier.align(Alignment.TopStart))
                }
            }
        }
    }
}

/**
 * "尚未讀過" marker: a flat, small solid-ink block pinned to the cover's top-left corner.
 *
 * Deliberately not a diagonal corner ribbon: a rotated 120dp band is cropped by the tile bounds
 * on the 1860x2481 E Ink panel, smears on a 1-bit refresh, and covers the top of the cover art.
 * No rotation, no translucency, no shadow.
 */
@Composable
private fun NewBadge(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .padding(BadgeInset)
            .background(Ink)
            .padding(horizontal = BadgePaddingH, vertical = BadgePaddingV),
    ) {
        Text(
            text = LABEL_NEW,
            color = Paper,
            fontSize = BADGE_TEXT_SP.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = HomeTypography.family,
            lineHeight = (BADGE_TEXT_SP * LINE_HEIGHT_RATIO).sp,
            maxLines = 1,
        )
    }
}

@Composable
private fun ShelfProgress(fraction: Float, modifier: Modifier) {
    Box(
        modifier = modifier.fillMaxWidth().height(ProgressHeight).background(ProgressTrackGray),
    ) {
        if (fraction > 0f) {
            Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(Ink))
        }
    }
}

@Composable
private fun CoverPlaceholder(book: LibraryItem, titleSizeSp: Int) {
    val authorSizeSp = titleSizeSp * PLACEHOLDER_AUTHOR_SCALE
    Column(
        modifier = Modifier.fillMaxSize().background(Paper).border(CoverBorderWidth, Ink)
            .padding(horizontal = PlaceholderHorizontalPadding, vertical = PlaceholderVerticalPadding),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = book.title,
            color = Ink,
            fontSize = titleSizeSp.sp,
            lineHeight = (titleSizeSp * LINE_HEIGHT_RATIO).sp,
            fontWeight = FontWeight.Bold,
            fontFamily = HomeTypography.family,
            textAlign = TextAlign.Center,
            maxLines = PLACEHOLDER_TITLE_MAX_LINES,
            overflow = TextOverflow.Ellipsis,
        )
        if (book.author.isNotBlank()) {
            Text(
                text = book.author,
                modifier = Modifier.padding(top = PlaceholderAuthorSpacing),
                color = Ink,
                fontSize = authorSizeSp.sp,
                lineHeight = (authorSizeSp * LINE_HEIGHT_RATIO).sp,
                fontFamily = HomeTypography.family,
                textAlign = TextAlign.Center,
                maxLines = PLACEHOLDER_AUTHOR_MAX_LINES,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
