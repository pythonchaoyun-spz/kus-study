package com.example.einkreader

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private const val DELETE_DIALOG_SCRIM_ALPHA = 0.85f
private val DeleteDialogBorderWidth = 2.dp
private val DeleteDialogPanelPadding = 20.dp
private val DeleteDialogOuterPadding = 24.dp
private val DeleteDialogContentSpacing = 16.dp
private val DeleteDialogButtonSpacing = 12.dp
private val DeleteDialogTitleFontSize = 24.sp
private val DeleteDialogBodyFontSize = 20.sp
private const val DELETE_DIALOG_MAX_LINES = 2

@Composable
internal fun DeleteBookDialog(
    book: LibraryItem,
    onConfirm: () -> Unit,
    onCancel: () -> Unit
) {
    BackHandler(onBack = onCancel)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Paper.copy(alpha = DELETE_DIALOG_SCRIM_ALPHA))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onCancel,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(DeleteDialogOuterPadding)
                .background(Paper)
                .border(DeleteDialogBorderWidth, Ink)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                )
                .padding(DeleteDialogPanelPadding),
            verticalArrangement = Arrangement.spacedBy(DeleteDialogContentSpacing),
        ) {
            Text(
                text = "《${book.title}》",
                color = Ink,
                fontSize = DeleteDialogTitleFontSize,
                fontWeight = FontWeight.Bold,
                maxLines = DELETE_DIALOG_MAX_LINES,
            )
            Text(
                text = "檔案：${ImportPolicy.sourceFileName(book)}",
                color = Ink,
                fontSize = DeleteDialogBodyFontSize,
                maxLines = DELETE_DIALOG_MAX_LINES,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "將永久刪除此書的檔案與書庫記錄。",
                color = Ink,
                fontSize = DeleteDialogBodyFontSize,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(DeleteDialogButtonSpacing),
            ) {
                EinkButton(
                    text = "刪除",
                    modifier = Modifier.weight(1f),
                    onClick = onConfirm,
                )
                EinkButton(
                    text = "取消",
                    modifier = Modifier.weight(1f),
                    onClick = onCancel,
                )
            }
        }
    }
}
