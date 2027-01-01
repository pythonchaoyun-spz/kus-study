package com.example.einkreader

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

private val ScreenPadding = 24.dp
private val HeaderItemSpacing = 12.dp
private val SectionSpacing = 8.dp
private val ContentSpacing = 16.dp
private val RoleBarTopSpacing = 4.dp
private val RoleBarHeight = 8.dp
private val RoleBarBorderWidth = 1.dp
private val BorderWidth = 2.dp
private val MinTapTarget = 56.dp

private val DialogOuterPadding = 24.dp
private val DialogPanelPadding = 20.dp
private val DialogContentSpacing = 16.dp
private const val DIALOG_SCRIM_ALPHA = 0.85f

private val ToastBottomPadding = 48.dp
private val ToastHorizontalPadding = 24.dp
private val ToastVerticalPadding = 14.dp
private const val TOAST_DURATION_MS = 2500L

private val HeaderTitleFontSize = 32.sp
// internal: the instrumented font gate measures the rendered date line at this exact size.
internal val DateLineFontSize = 24.sp
private val BodyFontSize = 22.sp
private const val CONTINUE_COVER_TITLE_SP = 12

private const val INITIAL_PAGE = 0
private const val SINGLE_PAGE_COUNT = 1

private const val TITLE_HOME = "首頁"
private const val SETTINGS_CONTENT_DESCRIPTION = "設定"
private const val IMPORT_EPUB_LABEL = "匯入 EPUB"
private const val SCAN_BOOKS_LABEL = "掃描 Books"
private const val BUSY_TEXT = "處理中…"
private const val EMPTY_LIBRARY_TEXT = "尚未匯入書籍，點「匯入 EPUB」開始。"
private const val CLOSE_STATS_LABEL = "關閉"

private const val EPUB_MIME_TYPE = "application/epub+zip"
private const val OCTET_STREAM_MIME_TYPE = "application/octet-stream"

@Composable
fun LibraryHomeScreen(vm: ReaderViewModel) {
    val pickBooks = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { vm.importUris(it) }
    val pickTree = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { it?.let(vm::scanFolder) }

    var deleteTarget by remember { mutableStateOf<LibraryItem?>(null) }
    var showStats by remember { mutableStateOf(false) }
    // A side is chosen once for this landing-screen entry and survives recomposition/process restore.
    val ginnyOnLeft by rememberSaveable { mutableStateOf(kotlin.random.Random.nextBoolean()) }

    LaunchedEffect(Unit) { vm.refreshStats() }
    LaunchedEffect(vm.messageToken) {
        if (vm.message != null && vm.messageTransient) {
            delay(TOAST_DURATION_MS)
            vm.message = null
        }
    }

    val current = currentBook(vm.library)
    val query = ""
    val shelf = arrangeShelf(vm.library, current?.id, query, vm.sortMode)
    var requestedPage by rememberSaveable(query, vm.sortMode) { mutableIntStateOf(INITIAL_PAGE) }
    val page = clampPage(requestedPage, shelf.size)
    val totalPages = pageCount(shelf.size)

    Box(
        modifier = Modifier.fillMaxSize().background(Paper),
    ) {
        Column(
            modifier = Modifier.fillMaxSize().systemBarsPadding().padding(ScreenPadding),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(HeaderItemSpacing),
            ) {
                Text(
                    text = TITLE_HOME,
                    modifier = Modifier.weight(1f),
                    color = Ink,
                    fontSize = HeaderTitleFontSize,
                    fontWeight = FontWeight.Bold,
                    fontFamily = HomeTypography.family,
                )
                EinkIconButton(
                    icon = Icons.Outlined.Settings,
                    contentDescription = SETTINGS_CONTENT_DESCRIPTION,
                ) { vm.showGlobalSettings = true }
                EinkButton(text = IMPORT_EPUB_LABEL) {
                    pickBooks.launch(arrayOf(EPUB_MIME_TYPE, OCTET_STREAM_MIME_TYPE))
                }
                EinkButton(text = SCAN_BOOKS_LABEL) {
                    pickTree.launch(null)
                }
            }

            if (vm.busy) {
                Text(
                    text = BUSY_TEXT,
                    color = Ink,
                    modifier = Modifier.padding(top = SectionSpacing),
                    fontSize = BodyFontSize,
                    fontFamily = HomeTypography.family,
                )
            }

            vm.roleProgress?.let { roleProgressText ->
                Spacer(Modifier.height(SectionSpacing))
                Text(
                    text = roleProgressText,
                    color = Ink,
                    fontSize = BodyFontSize,
                    fontFamily = HomeTypography.family,
                )
                Spacer(Modifier.height(RoleBarTopSpacing))
                Box(
                    modifier = Modifier.fillMaxWidth().height(RoleBarHeight)
                        .border(RoleBarBorderWidth, Ink),
                ) {
                    if (vm.roleFraction > 0f) {
                        Box(
                            modifier = Modifier.fillMaxWidth(vm.roleFraction.coerceIn(0f, 1f))
                                .fillMaxHeight().background(Ink),
                        )
                    }
                }
            }

            Spacer(Modifier.height(SectionSpacing))
            Text(
                text = homeDateLine(),
                color = Ink,
                fontSize = DateLineFontSize,
                fontWeight = FontWeight.Bold,
                fontFamily = HomeTypography.family,
            )
            // Locked minimum breathing room above the protagonist row.
            Spacer(Modifier.height(ContentSpacing))

            if (current != null) {
                ContinueRow(
                    cover = { coverModifier ->
                        TileCover(
                            vm = vm,
                            book = current,
                            modifier = coverModifier,
                            titleSizeSp = CONTINUE_COVER_TITLE_SP,
                        )
                    },
                    nudge = { nudgeModifier ->
                        GinnyPortrait(vm = vm, modifier = nudgeModifier)
                    },
                    onOpen = { vm.openBook(current) },
                    onNudgeClick = { showStats = true },
                    ginnyOnLeft = ginnyOnLeft,
                    modifier = Modifier.fillMaxWidth(),
                )
                // Locked minimum breathing room below the protagonist row.
                Spacer(Modifier.height(ContentSpacing))
            }

            if (vm.library.isEmpty()) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    Text(
                        text = EMPTY_LIBRARY_TEXT,
                        color = Ink,
                        fontSize = BodyFontSize,
                        fontFamily = HomeTypography.family,
                    )
                }
            } else {
                ShelfGrid(
                    items = pageItems(shelf, page),
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                ) { book, tileModifier ->
                    BookTile(
                        vm = vm,
                        book = book,
                        modifier = tileModifier,
                        onOpen = { vm.openBook(book) },
                        onLongPress = { deleteTarget = book },
                    )
                }
            }

            if (totalPages > SINGLE_PAGE_COUNT) Spacer(Modifier.height(ContentSpacing))
            PageBar(
                page = page,
                pageCount = totalPages,
                onPage = { requestedPage = it },
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
        }

        deleteTarget?.let { book ->
            DeleteBookDialog(
                book = book,
                onConfirm = {
                    if (deleteTarget === book) {
                        deleteTarget = null
                        vm.removeBook(book)
                    }
                },
                onCancel = { deleteTarget = null },
            )
        }

        if (showStats) StatsDialog(vm = vm, onDismiss = { showStats = false })

        vm.message?.let { message ->
            Box(
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = ToastBottomPadding)
                    .sizeIn(minWidth = MinTapTarget, minHeight = MinTapTarget)
                    .background(Paper).border(BorderWidth, Ink)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { vm.message = null },
                    )
                    .padding(horizontal = ToastHorizontalPadding, vertical = ToastVerticalPadding),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = message,
                    color = Ink,
                    fontSize = BodyFontSize,
                    fontWeight = FontWeight.Bold,
                    fontFamily = HomeTypography.family,
                )
            }
        }
    }
}

@Composable
private fun StatsDialog(vm: ReaderViewModel, onDismiss: () -> Unit) {
    BackHandler(onBack = onDismiss)
    Box(
        modifier = Modifier.fillMaxSize().background(Paper.copy(alpha = DIALOG_SCRIM_ALPHA))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(DialogOuterPadding).background(Paper)
                .border(BorderWidth, Ink)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                )
                .padding(DialogPanelPadding),
            verticalArrangement = Arrangement.spacedBy(DialogContentSpacing),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            HomeStatsRow(vm)
            EinkButton(text = CLOSE_STATS_LABEL, modifier = Modifier.fillMaxWidth(), onClick = onDismiss)
        }
    }
}
