package com.example.einkreader

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val MinTapTarget = 56.dp
private val ShelfCoverHeight = 205.dp
private const val TITLE_TEXT_SP = 22

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun BookTile(
    vm: ReaderViewModel,
    book: LibraryItem,
    modifier: Modifier,
    onOpen: () -> Unit,
    onLongPress: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }

    Column(
        modifier = modifier.sizeIn(minWidth = MinTapTarget, minHeight = MinTapTarget)
            .combinedClickable(
                interactionSource = interactionSource,
                indication = null,
                onLongClick = onLongPress,
                onClick = onOpen,
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        TileCover(
            vm = vm,
            book = book,
            modifier = Modifier.height(ShelfCoverHeight).aspectRatio(3f / 4f),
            titleSizeSp = TITLE_TEXT_SP,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = middleEllipsis(book.title, 10),
                modifier = Modifier.weight(1f),
                color = Ink,
                fontSize = TITLE_TEXT_SP.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                maxLines = 1,
            )
        }
    }
}
