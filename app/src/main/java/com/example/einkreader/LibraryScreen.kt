package com.example.einkreader

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Dp
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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

/**
 * Bookshelf landing page (Ku): the last-opened book sits centred and
 * LARGEST on the first row (~44% of screen width, cap 360dp); the
 * rest form a 4-column grid of smaller covers. (Build #38 had this
 * inverted: fixed 190dp hero vs ~260dp grid cells on the 10.3" BOOX.) Every cover
 * has a progress bar underneath plus 「第 X 章 · 約 Y%」 (chapter-ratio
 * estimate, not fake word precision). Long-press a cover for the
 * book menu: 純朗誦 / 廣播劇 narration mode (persisted per book)
 * and remove.
 * The hero (currently-read) cover keeps its ORIGINAL aspect ratio
 * (Ku: do not resize/crop it); grid covers are fixed 2:3 so the
 * shelf stays tidy. Greyscale, no animation: E Ink friendly.
 */
// ---- home page layout constants (fractions / spacing; nothing sized for one device) ----
private val BookCoverHeight = 240.dp
private const val HOME_HERO_HEIGHT_FRACTION = 0.30f
private val HOME_SECTION_SPACING = 24.dp
private const val SHELF_COLUMNS = 4
private val SCROLLBAR_GUTTER = 14.dp
private val SCROLLBAR_WIDTH = 8.dp
private val SCROLLBAR_MIN_THUMB = 48.dp
private const val STATS_TODAY_WEIGHT = 1f
private const val STATS_STREAK_WEIGHT = 1.4f

/** Placeholder drawables: Ada adds them under app/src/main/res/drawable-nodpi/ (names below). */
private fun b64Bitmap(b64:String):android.graphics.Bitmap{val d=android.util.Base64.decode(b64,android.util.Base64.DEFAULT);return android.graphics.BitmapFactory.decodeByteArray(d,0,d.size)}

private val VERSION_LABEL_SIZE = 16.sp

/** Which edition this is: the file name the book was imported from (primary label; import date is not used). */
@Composable
private fun VersionLabel(b: LibraryItem) {
    Text(ImportPolicy.sourceFileName(b), color = Ink, fontSize = VERSION_LABEL_SIZE,
        maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
fun LibraryScreen(vm: ReaderViewModel) {
    val pickBooks = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { vm.importUris(it) }
    val pickTree = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { it?.let(vm::scanFolder) }
    var menuTarget by remember { mutableStateOf<LibraryItem?>(null) }
    var tab by remember { mutableStateOf("home") } // merged single page, no bottom bar
    LaunchedEffect(Unit){ vm.refreshStats() }
    var removeTarget by remember { mutableStateOf<LibraryItem?>(null) }
    LaunchedEffect(vm.messageToken) {
        if (vm.message != null && vm.messageTransient) {
            kotlinx.coroutines.delay(2500)
            vm.message = null
        }
    }
    // Hero is 繼續閱讀 only for a book actually opened (Ku: an
    // unread book shows NEW, not a fake 2% under 繼續閱讀).
    // Build 68: one descending sort by lastOpenedAt, unread (0)
    // sink last labelled NEW; no hero, no sections.
    val sorted = vm.library.sortedWith(compareByDescending<LibraryItem>{it.lastOpenedAt}.thenByDescending{it.chapter}.thenByDescending{it.offset})
    Box(Modifier.fillMaxSize().background(Paper)) {
        Column(Modifier.fillMaxSize().systemBarsPadding().padding(24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if(tab=="home")"首頁" else "書庫", Modifier.weight(1f), fontSize = 32.sp, fontWeight = FontWeight.Bold, color = Ink)
                Spacer(Modifier.width(12.dp))
                EinkButton("匯入 EPUB") { pickBooks.launch(arrayOf("application/epub+zip", "application/octet-stream")) }
                Spacer(Modifier.width(12.dp))
                EinkButton("掃描 Books") { pickTree.launch(null) }
            }
            if (vm.busy) Text("處理中…", color = Ink, modifier = Modifier.padding(top = 8.dp), fontSize = 22.sp)
            // Whole-book role analysis progress (import / folder scan /
            // backfill run in background; shelf stays usable meanwhile).
            vm.roleProgress?.let { rp ->
                Spacer(Modifier.height(8.dp))
                Text(rp, color = Ink, fontSize = 22.sp)
                Spacer(Modifier.height(4.dp))
                Box(Modifier.fillMaxWidth().height(8.dp).border(1.dp, Ink)) {
                    if (vm.roleFraction > 0f) Box(
                        Modifier.fillMaxWidth(vm.roleFraction.coerceIn(0f, 1f))
                            .fillMaxHeight().background(Color(0xFF555555)))
                }
            }
            Spacer(Modifier.height(8.dp))
            if(tab=="home") Text(homeDateLine(),color=Ink,fontSize=24.sp,fontWeight=FontWeight.Bold)
            Spacer(Modifier.height(16.dp))
            val current = sorted.firstOrNull { it.lastOpenedAt > 0 }
            val shelf = sorted.filter { it.id != current?.id }   // grid never repeats the currently-reading book
            if (vm.library.isEmpty()) {
                Text("尚未匯入書籍，點「匯入 EPUB」開始。", color = Ink, fontSize = 22.sp)
            }
            // One scrolling page (hero, stats, shelf). Sizes are fractions of the space actually
            // available, so the layout follows the BOOX viewport instead of fixed dp.
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val heroHeight = (maxHeight * HOME_HERO_HEIGHT_FRACTION).coerceAtLeast(BookCoverHeight)
                val listState = rememberLazyListState()
                LazyColumn(
                    Modifier.fillMaxSize().verticalScrollbar(listState),
                    state = listState,
                    verticalArrangement = Arrangement.spacedBy(HOME_SECTION_SPACING),
                    contentPadding = PaddingValues(end = SCROLLBAR_GUTTER),
                ) {
                    if (current != null) item(key = "hero") { HomeHero(vm, current, heroHeight) }
                    item(key = "stats") { HomeStatsRow(vm) }
                    items(shelf.chunked(SHELF_COLUMNS), key = { row -> row.joinToString(":") { it.id } }) { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            for (b in row) {
                                Column(Modifier.weight(1f)) {
                                    BookCover(vm, b, Modifier.fillMaxWidth(), 22,
                                        onOpen = { vm.openBook(b) }, onLongPress = { menuTarget = b })
                                    Spacer(Modifier.height(6.dp))
                                    Text(b.title, color = Ink, fontSize = 22.sp,
                                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.height(64.dp))
                                    VersionLabel(b)
                                }
                            }
                            repeat(SHELF_COLUMNS - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
        menuTarget?.let { b ->
            // Bookshelf long-press menu (Ku): per-book 純朗誦 /
            // 廣播劇 plus remove. English books are narrator-only
            // either way, so 廣播劇 is disabled for them.
            val english = ReaderRules.isEnglishLanguage(b.language)
            val effective = if (english) NarrationMode.PURE else b.narrationMode
            Box(
                Modifier.fillMaxSize().background(Paper.copy(alpha = 0.85f))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { menuTarget = null },
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    Modifier.background(Paper).border(2.dp, Ink).padding(20.dp)
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("《${b.title}》", color = Ink, fontSize = 24.sp, fontWeight = FontWeight.Bold,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        EinkButton("移除") { removeTarget = b; menuTarget = null }
                        EinkButton("取消") { menuTarget = null }
                    }
                }
            }
        }
        removeTarget?.let { b ->
            Box(
                Modifier.fillMaxSize().background(Paper.copy(alpha = 0.85f))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { removeTarget = null },
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    Modifier.background(Paper).border(2.dp, Ink).padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("移除《${b.title}》？", color = Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        EinkButton("移除") { vm.removeBook(b); removeTarget = null }
                        EinkButton("取消") { removeTarget = null }
                    }
                }
            }
        }
        vm.message?.let { m ->
            Box(
                Modifier.align(Alignment.BottomCenter).padding(bottom = 48.dp)
                    .background(Paper).border(2.dp, Ink)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { vm.message = null }
                    .padding(horizontal = 24.dp, vertical = 14.dp),
            ) { Text(m, color = Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold) }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookCover(
    vm: ReaderViewModel, b: LibraryItem, modifier: Modifier, titleSize: Int,
    preserveAspect: Boolean = false,
    onOpen: () -> Unit, onLongPress: () -> Unit,
) {
    val bmp by produceState<android.graphics.Bitmap?>(null, b.id, b.coverFile) {
        value = withContext(Dispatchers.IO) {
            vm.repo.coverFile(b)?.let { f ->
                runCatching { BitmapFactory.decodeFile(f.absolutePath) }.getOrNull()
            }
        }
    }
    Box(
        modifier.height(BookCoverHeight)
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null, onClick = onOpen, onLongClick = onLongPress,
            ),
        contentAlignment = Alignment.Center,
    ) {
        val cover = bmp
        if (cover != null) {
            // Hero: Fit inside its original-aspect box (no crop, no
            // distortion). Grid: fixed-size Crop, tidy shelf.
            // Fixed 3:4 frame, Fit = contain: never stretch/crop,
            // letterbox white (金庸傳國字臉基準, build 68).
            val ratio = cover.width.toFloat()/cover.height.coerceAtLeast(1)
            Image(cover.asImageBitmap(), contentDescription = b.title,
                modifier = Modifier.height(BookCoverHeight).aspectRatio(ratio).border(2.dp,Ink),
                contentScale = ContentScale.FillBounds)
        } else {
            Column(
                Modifier.fillMaxSize().padding(12.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(b.title, color = Ink, fontSize = titleSize.sp, fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center, maxLines = 5, overflow = TextOverflow.Ellipsis)
                if (b.author.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(b.author, color = Ink, fontSize = (titleSize - 4).sp,
                        textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        val label = if (ReaderRules.isUnreadBook(b.lastOpenedAt)) "NEW"
            else if (b.totalChapters > 0) "${((b.chapter + 1).toFloat() / b.totalChapters * 100).toInt()}%" else ""
        if (label.isNotEmpty()) Box(
            Modifier.align(Alignment.TopStart).background(Paper).border(1.dp, Ink)
                .padding(horizontal = 6.dp, vertical = 2.dp)) {
            Text(label, color = Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun BookProgress(b: LibraryItem, modifier: Modifier, fontSize: Int) {
    val total = b.totalChapters
    val fraction = if (total > 0) ((b.chapter + 1).toFloat() / total).coerceIn(0f, 1f) else 0f
    Column(modifier) {
        Text(b.title, color = Ink, fontSize = fontSize.sp, fontWeight = FontWeight.Bold,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (b.author.isNotBlank()) Text(b.author, color = Ink, fontSize = (fontSize - 2).sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(4.dp))
        if (ReaderRules.isUnreadBook(b.lastOpenedAt)) {
            // Never opened (Ku): NEW label, no progress bar/percent.
            Box(
                Modifier.border(2.dp, Ink).background(Ink)
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            ) {
                Text("NEW", color = Paper, fontSize = (fontSize - 1).sp,
                    fontWeight = FontWeight.Bold)
            }
        } else {
            Box(Modifier.fillMaxWidth().height(6.dp).border(1.dp, Ink)) {
                if (fraction > 0f) Box(
                    Modifier.fillMaxWidth(fraction).fillMaxHeight().background(Color(0xFF555555)))
            }
            Text(
                if (total > 0) "第 ${b.chapter + 1} 章 · 約 ${(fraction * 100).toInt()}%"
                else "第 ${b.chapter + 1} 章",
                color = Ink, fontSize = (fontSize - 1).sp,
            )
        }
    }
}

fun homeDateLine(): String {
    val now = java.time.LocalDate.now()
    val week = listOf("星期一","星期二","星期三","星期四","星期五","星期六","星期日")[now.dayOfWeek.value-1]
    val cal = android.icu.util.ChineseCalendar()
    val ly = cal.get(android.icu.util.Calendar.EXTENDED_YEAR) - 2637
    val stems = "甲乙丙丁戊己庚辛壬癸"; val branches = "子丑寅卯辰巳午未申酉戌亥"
    val animals = listOf("鼠","牛","虎","兔","龍","蛇","馬","羊","猴","雞","狗","豬")
    val gz = "${stems[(ly-4)%10]}${branches[(ly-4)%12]}"
    val lm = cal.get(android.icu.util.Calendar.MONTH)+1; val ld = cal.get(android.icu.util.Calendar.DAY_OF_MONTH)
    val months = listOf("正月","二月","三月","四月","五月","六月","七月","八月","九月","十月","十一月","十二月")
    val days = listOf("初一","初二","初三","初四","初五","初六","初七","初八","初九","初十","十一","十二","十三","十四","十五","十六","十七","十八","十九","二十","廿一","廿二","廿三","廿四","廿五","廿六","廿七","廿八","廿九","三十")
    return "${now.year}年${now.monthValue}月${now.dayOfMonth}日 $week・農曆${gz}年（${animals[(ly-4)%12]}）${months[lm-1]}${days[ld-1]}"
}


/** Currently-reading card: cover + title/continue on the left, Ginny LARGE on the right. */
@Composable
private fun HomeHero(vm: ReaderViewModel, b: LibraryItem, height: Dp) {
    Row(
        Modifier.fillMaxWidth().border(2.dp, Ink).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        BookCover(vm, b, Modifier.weight(1f), 22, onOpen = { vm.openBook(b) }, onLongPress = {})
        Column(Modifier.weight(1.2f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("正在讀", color = Ink, fontSize = 22.sp)
            Text(b.title, color = Ink, fontSize = 28.sp, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
            VersionLabel(b)
            EinkButton("繼續閱讀") { vm.openBook(b) }
        }
        GinnyPortrait(vm, Modifier.weight(1.4f).height(height))
    }
}

/** Goal met: the existing happy Ginny. Goal not met: a random cheering Ginny (one of two). */
@Composable
internal fun GinnyPortrait(vm: ReaderViewModel, modifier: Modifier) {
    val met = vm.todayMinutes >= DAILY_GOAL_MINUTES
    var pose by remember(met) { androidx.compose.runtime.mutableIntStateOf(0) }
    val poseCount = if (met) 3 else 2
    val bitmap = remember(met, pose) {
        runCatching {
            val source = when {
                met && pose == 0 -> GinnyHome.png
                met -> listOf(Build80Assets.cheer1, Build80Assets.cheer2)[(pose - 1) % 2]
                else -> listOf(Build80Assets.cheer1, Build80Assets.cheer2)[pose % 2]
            }
            val bytes = android.util.Base64.decode(source, android.util.Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
        }.getOrNull()
    }
    bitmap?.let {
        Image(it, null, modifier.clickable { pose = (pose + 1) % poseCount }, contentScale = ContentScale.Fit)
    }
}

/** Today (left) and streak (right) as two columns with white space between them. */
@Composable
internal fun HomeStatsRow(vm: ReaderViewModel) {
    val iansui = rememberIansui()
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(HOME_SECTION_SPACING)) {
        // Today: only the minutes still to read + a progress bar toward the daily goal.
        val remaining = (DAILY_GOAL_MINUTES - vm.todayMinutes).coerceAtLeast(0)
        Column(Modifier.weight(STATS_TODAY_WEIGHT).border(2.dp, Ink).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(if (remaining == 0) "今日已達標" else "還差 $remaining 分鐘",
                color = Ink, fontSize = 28.sp, fontWeight = FontWeight.Bold, fontFamily = iansui)
            Box(Modifier.fillMaxWidth().height(14.dp).border(2.dp, Ink)) {
                Box(Modifier.fillMaxWidth((vm.todayMinutes.toFloat() / DAILY_GOAL_MINUTES).coerceIn(0f, 1f)).fillMaxHeight().background(Ink))
            }
        }
        // Streak: one finger heart per day for the last STREAK_DISPLAY_DAYS days (today last);
        // solid = goal reached that day, hollow = not.
        Column(Modifier.weight(STATS_STREAK_WEIGHT).border(2.dp, Ink).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("連續 ${vm.streakDays} 天", color = Ink, fontSize = 28.sp, fontWeight = FontWeight.Bold, fontFamily = iansui)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val met = vm.recentDaysMet.ifEmpty { List(STREAK_DISPLAY_DAYS) { false } }
                for (done in met) Image(
                    b64Bitmap(if(done)Build80Assets.heartSolid else Build80Assets.heartHollow).asImageBitmap(),
                    if (done) "已達標" else "未達標",
                    Modifier.weight(1f).aspectRatio(1f), contentScale = ContentScale.Fit)
            }
        }
    }
}

@Composable
private fun rememberIansui(): FontFamily {
    val ctx = LocalContext.current
    return remember { val f=java.io.File(ctx.cacheDir,"Iansui-Regular.ttf");if(!f.exists())f.writeBytes(android.util.Base64.decode(Build80Assets.iansui,android.util.Base64.DEFAULT));FontFamily(Font(f)) }
}

/**
 * Always-visible scroll indicator (solid track + thumb, no fade animation: E Ink). The thumb position is
 * item-index based, which is accurate enough for a coarse "where am I / is there more" cue.
 */
private fun Modifier.verticalScrollbar(state: LazyListState): Modifier = drawWithContent {
    drawContent()
    val info = state.layoutInfo
    val count = info.totalItemsCount
    val shown = info.visibleItemsInfo
    if (count == 0 || shown.isEmpty() || !(state.canScrollForward || state.canScrollBackward)) return@drawWithContent
    val width = SCROLLBAR_WIDTH.toPx()
    val x = size.width - width
    val first = shown.first()
    val partial = if (first.size > 0) -first.offset.toFloat() / first.size else 0f
    val thumb = (size.height * shown.size / count).coerceAtLeast(SCROLLBAR_MIN_THUMB.toPx()).coerceAtMost(size.height)
    val top = ((first.index + partial) / count * size.height).coerceIn(0f, size.height - thumb)
    drawRect(Ink, Offset(x, 0f), Size(width, size.height), style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.dp.toPx()))
    drawRect(Ink, Offset(x, top), Size(width, thumb))
}
