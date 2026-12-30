package com.example.einkreader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

private val SHELF_GRID_GAP = 16.dp

@Composable
internal fun ShelfGrid(
    items: List<LibraryItem>,
    modifier: Modifier,
    tile: @Composable (LibraryItem, Modifier) -> Unit
) {
    if (items.isEmpty()) return
    val pageItems = items.take(GRID_PAGE_SIZE)
    var itemIndex = 0

    Column(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(SHELF_GRID_GAP),
    ) {
        repeat(GRID_ROWS) {
            Row(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(SHELF_GRID_GAP),
            ) {
                repeat(GRID_COLUMNS) {
                    if (itemIndex < pageItems.size) {
                        Box(
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        ) {
                            tile(pageItems[itemIndex], Modifier.fillMaxSize())
                        }
                    } else {
                        Spacer(
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                    }
                    itemIndex++
                }
            }
        }
    }
}
