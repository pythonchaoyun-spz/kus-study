package com.example.einkreader

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private const val LRC_FONT_ASSET = "fonts/NotoSerifCJKtc-Regular.otf"
private val HeroCoverSize = Modifier.size(width = 234.dp, height = 312.dp)

/** Fixed order: Ginny left, the cover centered, and horizontal LRC on the right. */
@Composable
internal fun LrcHomeHero(
    vm: ReaderViewModel,
    book: LibraryItem?,
    lrc: Lrc,
    onOpenBook: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val coverFont = rememberHeroFont()
    Row(modifier.fillMaxWidth().fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
            GinnyPortrait(vm, Modifier.fillMaxSize())
        }
        if (book != null) {
            Box(HeroCoverSize.clickable(onClick = onOpenBook)) {
                TileCover(vm, book, Modifier.fillMaxSize(), titleSizeSp = 12)
            }
        } else {
            Box(
                HeroCoverSize.drawBehind {
                    drawRect(Color.Gray, style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 6.dp.toPx()))))
                },
                contentAlignment = Alignment.Center,
            ) { Text("還沒開始讀", fontFamily = coverFont, color = Ink, fontSize = 22.sp) }
        }
        LrcPanel(lrc, Modifier.weight(1f).fillMaxHeight().padding(start = 18.dp), coverFont)
    }
}

@Composable
private fun LrcPanel(lrc: Lrc, modifier: Modifier, font: FontFamily) {
    Column(modifier, verticalArrangement = Arrangement.Center) {
        if (lrc.title.isNotBlank()) {
            Text(lrc.title, fontSize = 15.sp, fontFamily = font, color = Ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (lrc.content.isNotBlank()) {
            Text(lrc.content, fontSize = 22.sp, lineHeight = 30.sp, fontFamily = font, color = Ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun rememberHeroFont(): FontFamily {
    val context = LocalContext.current
    return remember(context) {
        runCatching {
            FontFamily(android.graphics.Typeface.createFromAsset(context.assets, LRC_FONT_ASSET))
        }.getOrDefault(FontFamily.Default)
    }
}
