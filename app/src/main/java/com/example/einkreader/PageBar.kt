package com.example.einkreader

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val PageBarSpacing = 8.dp
private val PageNumberButtonSize = 56.dp

@Composable
internal fun PageBar(
    page: Int,
    pageCount: Int,
    onPage: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    if (pageCount <= 1) return

    val pageNumbers = visiblePageNumbers(page, pageCount)

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(PageBarSpacing),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val isFirstPage = page <= 0
        EinkIconButton(
            icon = Icons.Outlined.ChevronLeft,
            contentDescription = "上一頁",
            bordered = !isFirstPage,
        ) {
            if (!isFirstPage) onPage(page - 1)
        }

        pageNumbers.forEach { pageIndex ->
            val selected = pageIndex == page
            Box(
                modifier = Modifier
                    .size(PageNumberButtonSize)
                    .background(if (selected) Ink else Paper)
                    .border(EinkIconDefaults.BorderWidth, Ink)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { onPage(pageIndex) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = (pageIndex + 1).toString(),
                    color = if (selected) Paper else Ink,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                )
            }
        }

        val isLastPage = page >= pageCount - 1
        EinkIconButton(
            icon = Icons.Outlined.ChevronRight,
            contentDescription = "下一頁",
            bordered = !isLastPage,
        ) {
            if (!isLastPage) onPage(page + 1)
        }
    }
}
