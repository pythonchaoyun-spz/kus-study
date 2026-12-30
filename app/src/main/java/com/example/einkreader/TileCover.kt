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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private val CoverBorderWidth = 2.dp
private val PlaceholderHorizontalPadding = 8.dp
private val PlaceholderVerticalPadding = 20.dp
private val PlaceholderAuthorSpacing = 8.dp
private val LabelStripHeight = 30.dp
private val NewRibbonBlack = Color.Black.copy(alpha = 0.55f)
private val PercentStripWhite = Color.White.copy(alpha = 0.65f)
private const val PLACEHOLDER_TITLE_MAX_LINES = 5
private const val PLACEHOLDER_AUTHOR_MAX_LINES = 2
private const val PLACEHOLDER_AUTHOR_SCALE = 0.75f
private const val LINE_HEIGHT_RATIO = 1.2f

@Composable
internal fun TileCover(vm: ReaderViewModel, book: LibraryItem, modifier: Modifier, titleSizeSp: Int) {
    val unread = ReaderRules.isUnreadBook(book.lastOpenedAt)
    val percent = if (!unread && book.totalChapters > 0) {
        (((book.chapter + 1).toFloat() / book.totalChapters) * 100f).roundToInt().coerceIn(0, 100)
    } else null

    Box(modifier = modifier.clipToBounds(), contentAlignment = Alignment.Center) {
        key(book.id, book.coverFile) {
            val bmp by produceState<android.graphics.Bitmap?>(null, book.id, book.coverFile) {
                value = withContext(Dispatchers.IO) {
                    vm.repo.coverFile(book)?.let { file ->
                        runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
                    }
                }
            }
            val bitmap = bmp
            if (book.coverFile.isEmpty() || bitmap == null) {
                CoverPlaceholder(book, titleSizeSp)
            } else {
                Image(
                    bitmap = remember(bitmap) { bitmap.asImageBitmap() },
                    contentDescription = book.title,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit,
                )
            }
        }

        if (unread) NewRibbon(Modifier.align(Alignment.TopStart))
        else if (percent != null) PercentStrip(percent, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
private fun NewRibbon(modifier: Modifier) {
    Box(
        modifier = modifier
            .offset(x = (-8).dp, y = 39.dp)
            .rotate(45f)
            .width(120.dp)
            .height(LabelStripHeight)
            .background(NewRibbonBlack, RectangleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text("NEW", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
private fun PercentStrip(percent: Int, modifier: Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(LabelStripHeight)
            .background(PercentStripWhite),
        contentAlignment = Alignment.Center,
    ) {
        Text("$percent%", color = Color.Black, fontSize = 18.sp, fontWeight = FontWeight.Bold)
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
                textAlign = TextAlign.Center,
                maxLines = PLACEHOLDER_AUTHOR_MAX_LINES,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
