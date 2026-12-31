package com.example.einkreader

import android.annotation.SuppressLint
import android.content.Context
import android.view.View
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.VolumeMute
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.RestartAlt
import kotlinx.coroutines.delay
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView

private val NoSource = MutableInteractionSource()

@SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
private fun makeWebView(ctx: Context, vm: ReaderViewModel, withBridge: Boolean, onPageFinished: ((WebView) -> Unit)? = null): WebView = WebView(ctx).apply {
    setBackgroundColor(android.graphics.Color.WHITE)
    overScrollMode = View.OVER_SCROLL_NEVER
    isVerticalScrollBarEnabled = false
    isHorizontalScrollBarEnabled = false
    isHapticFeedbackEnabled = false
    setOnLongClickListener { true }
    if (withBridge) {
        // Swipe gestures at the view level: threshold-based, no animation.
        // Small movements fall through untouched, so tap zones, footnote
        // markers and image double-tap (all handled in JS) keep working.
        var downX = 0f; var downY = 0f; var downT = 0L
        setOnTouchListener { v, e ->
            val density = v.resources.displayMetrics.density
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> { downX = e.x; downY = e.y; downT = e.eventTime; false }
                android.view.MotionEvent.ACTION_UP -> {
                    val dx = (e.x - downX) / density; val dy = (e.y - downY) / density
                    val dt = e.eventTime - downT
                    when {
                        // Horizontal swipe: page turn (direction resolved in VM).
                        dt < 800 && kotlin.math.abs(dx) > 64 && kotlin.math.abs(dx) > kotlin.math.abs(dy) * 1.6f -> { vm.onSwipe(dx > 0); true }
                        else -> false
                    }
                }
                else -> false
            }
        }
    }
    settings.apply {
        javaScriptEnabled = true
        allowFileAccess = false
        allowContentAccess = false
        setSupportZoom(false)
        builtInZoomControls = false
        displayZoomControls = false
        textZoom = 100
    }
    if (withBridge) addJavascriptInterface(ReaderBridge(vm), "Bridge")
    webViewClient = object : WebViewClient() {
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
            vm.assetLoader.shouldInterceptRequest(request.url)
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
        override fun onPageFinished(view: WebView, url: String?) { onPageFinished?.invoke(view) }
    }
}

@Composable
fun EinkReaderScreen(vm: ReaderViewModel) {
    var webView by remember { mutableStateOf<WebView?>(null) }
    val s = vm.settings

    BackHandler { vm.onBack() }

    LaunchedEffect(Unit) {
        vm.jsCommands.collect { c -> webView?.evaluateJavascript(c.script) { r -> c.callback?.invoke(r) } }
    }
    LaunchedEffect(webView, vm.pageLoad?.token) {
        val pl = vm.pageLoad; val wv = webView
        if (pl != null && wv != null) wv.loadDataWithBaseURL(pl.baseUrl, pl.html, "text/html", "UTF-8", null)
    }

    // Transient toast (已匯入 N 本): show ~2.5s, then auto-dismiss.
    LaunchedEffect(vm.messageToken) {
        if (vm.message != null && vm.messageTransient) {
            delay(2500)
            vm.message = null
        }
    }
    Box(Modifier.fillMaxSize().background(Paper).statusBarsPadding()) {
        Column(Modifier.fillMaxSize()) {
            AndroidView(
                factory = { ctx -> makeWebView(ctx, vm, true).also { webView = it } },
                onRelease = { it.destroy() },
                modifier = Modifier.fillMaxWidth().weight(1f),
            )
            // App bottom bar (chapter + progress): ALWAYS visible.
            // Only the Android system task bar is hidden (immersive, MainActivity).
            Box(Modifier.fillMaxWidth().height(56.dp).background(Paper).padding(horizontal = 16.dp)) {
                val inf = vm.info
                val chapterTitle = inf?.toc?.lastOrNull { it.spineIndex <= vm.chapter }?.title.orEmpty()
                Text(inf?.title.orEmpty(), Modifier.align(Alignment.CenterStart), fontSize = 22.sp, color = Ink, maxLines = 1)
                Text(vm.middleEllipsis(vm.footerHeading.ifBlank{vm.tocTitle(chapterTitle)}), Modifier.align(Alignment.Center).clickable(interactionSource = NoSource, indication = null) { vm.showToc = true }.padding(vertical = 6.dp), fontSize = 22.sp, color = Ink, maxLines = 1)
                Row(Modifier.align(Alignment.CenterEnd),verticalAlignment=Alignment.CenterVertically){
                Text("${vm.page + 1}/${vm.total}頁 ${vm.bookPercent}%", Modifier.pointerInput(Unit) { detectTapGestures(onTap={vm.showPageJump=true},onLongPress = { vm.openDebug() }) }.padding(horizontal = 8.dp, vertical = 4.dp), fontSize = 22.sp, color = Ink)
                EinkIconButton(if(vm.tts.active) Icons.Filled.VolumeUp else Icons.Filled.VolumeMute,
                    if(vm.tts.active) "停止朗讀" else "開始朗讀", bordered=false) { vm.toggleTts() } }
            Text("", Modifier.align(Alignment.CenterEnd).pointerInput(Unit) { detectTapGestures(onTap={vm.showPageJump=true},onLongPress = { vm.openDebug() }) }.padding(horizontal = 8.dp, vertical = 4.dp), fontSize = 22.sp, color = Ink)
            }
        }

        Box(Modifier.align(Alignment.TopEnd).padding(end=12.dp).size(width=EinkIconDefaults.MinTouchTarget,height=64.dp)
            .clickable(interactionSource=NoSource,indication=null){vm.toggleBookmark()},contentAlignment=Alignment.TopCenter){
            Icon(if(vm.isBookmarkedHere()) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,"書籤",Modifier.size(EinkIconDefaults.GlyphSize),tint=Ink) }
        val activity = androidx.compose.ui.platform.LocalContext.current as? android.app.Activity
        LaunchedEffect(vm.tts.active) { if(vm.tts.active) activity?.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else activity?.window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
        if (vm.showBars) TopBar(vm, Modifier.align(Alignment.TopCenter))
        if (vm.tts.active) TtsBar(vm, Modifier.align(Alignment.BottomCenter).padding(bottom = 36.dp))
        vm.footnote?.let { FootnotePopover(vm, it, Modifier.fillMaxSize()) }
        vm.dictPopup?.let { DictPopover(vm, it, Modifier.fillMaxSize()) }
        vm.longPressMenu?.let { LongPressMenuOverlay(vm, it, Modifier.fillMaxSize()) }
        vm.imageViewer?.let { ImageViewer(vm, it) }
        if (vm.showToc) TocOverlay(vm)
        if (vm.showSettings) {
            // Modeless settings (Ku): transparent scrim eats the
            // outside tap, closes the panel, never turns the page.
            Box(Modifier.fillMaxSize()
                .clickable(interactionSource = NoSource, indication = null) {
                    vm.showSettings = false
                })
            SettingsPanel(vm, Modifier.align(Alignment.CenterEnd))
        }
        if (vm.showVoices) VoicesOverlay(vm)
        if (vm.showDebug) DebugOverlay(vm)
        if (vm.showPageJump) PageJumpOverlay(vm)
        if (vm.showBookmarks) {
            Box(Modifier.fillMaxSize().background(Paper.copy(alpha=0.9f)).clickable(interactionSource=NoSource,indication=null){vm.showBookmarks=false}) {
                Column(Modifier.align(Alignment.CenterEnd).fillMaxHeight().fillMaxWidth(0.7f).background(Paper).border(2.dp,Ink).padding(16.dp)) {
                    Row { Text("書籤",Modifier.weight(1f),color=Ink,fontSize=28.sp,fontWeight=FontWeight.Bold); EinkButton("加書籤"){vm.addBookmark()} }
                    if(vm.bookmarks.isEmpty()) Text("尚無書籤",color=Ink,fontSize=22.sp)
                    LazyColumn { items(vm.bookmarks) { b ->
                        Column(Modifier.fillMaxWidth().border(1.dp,Ink).clickable(interactionSource=NoSource,indication=null){vm.jumpBookmark(b)}.padding(12.dp)) {
                            Text(b.title,color=Ink,fontSize=22.sp,fontWeight=FontWeight.Bold); Text(b.preview,color=Ink,fontSize=22.sp,maxLines=2); Text("${b.date} · ${b.percent}%",color=Ink,fontSize=22.sp); EinkIconButton(Icons.Outlined.Delete,"刪除書籤"){vm.deleteBookmark(b)} } } }
                } } }
        if (vm.showSearch) {
            // Two-stage outside tap (build 66, Ku): keyboard open ->
            // first outside tap only hides the keyboard, panel stays;
            // keyboard closed -> outside tap closes the panel. Never
            // turns the page either way.
            val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
            val imeOpen = WindowInsets.ime.getBottom(
                androidx.compose.ui.platform.LocalDensity.current) > 0
            Box(Modifier.fillMaxSize()
                .clickable(interactionSource = NoSource, indication = null) {
                    if (imeOpen) keyboard?.hide() else vm.showSearch = false
                })
            SearchPanel(vm, Modifier.align(Alignment.CenterEnd))
        }
        vm.message?.let { m ->
            Box(Modifier.align(Alignment.Center).background(Paper).border(2.dp, Ink)
                .clickable(interactionSource = NoSource, indication = null) { vm.message = null }.padding(20.dp)) {
                Text(m, color = Ink, fontSize = 22.sp)
            }
        }
        // Full-screen refresh flash (閃刷): black frame then white frame, no animation.
        if (vm.flash == 1) Box(Modifier.fillMaxSize().background(Ink))
        if (vm.flash == 2) Box(Modifier.fillMaxSize().background(Paper))
    }
}

private fun middleEllipsis(t: String): String =
    if (t.length <= 28) t else t.take(13) + "…" + t.takeLast(13)

@Composable
private fun PngButton(name: String, big: Boolean = false, small: Boolean = false, onClick: () -> Unit) {
    val bmp = remember(name) { Icons59.map[name]?.let { b ->
        val bytes = android.util.Base64.decode(b, android.util.Base64.DEFAULT)
        android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() } }
    Box(Modifier.size(64.dp).border(2.dp, Ink).background(Paper)
        .clickable(interactionSource = NoSource, indication = null) { onClick() }, contentAlignment = Alignment.Center) {
        if (bmp != null) androidx.compose.foundation.Image(bmp, null, Modifier.size(if (big) 58.dp else if (small) 41.dp else 50.dp), contentScale = androidx.compose.ui.layout.ContentScale.Fit)
    }
}

@Composable
private fun TopBar(vm: ReaderViewModel, modifier: Modifier) {
    Row(
        modifier.fillMaxWidth().background(Paper).border(2.dp, Ink).padding(8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        PngButton("back_arrow", small = true) { vm.closeBook() }
        Text(middleEllipsis(vm.info?.title.orEmpty()), Modifier.weight(1f).clickable(interactionSource = NoSource, indication = null) { vm.showMessage(vm.info?.title.orEmpty()) }, color = Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 2)
        // Build 68 order (Ku): 目錄、方向、split、refresh、搜尋、齒輪、耳機
        PngButton("toc") { vm.showToc = true; vm.showBars = false }
        EinkIconButton(EinkIcons.BookmarkList,"書籤清單") { vm.loadBookmarks(); vm.showBookmarks=true; vm.showBars=false }
        PngButton(when(vm.settings.writingMode){WritingModePref.VERTICAL->"dir_zhi";WritingModePref.HORIZONTAL->"dir_heng";WritingModePref.AUTO->"dir_yuan"}, big = true) { vm.cycleDirection() }
        PngButton(when { vm.verticalNow -> "split_single_v"; vm.settings.twoColumn -> "split_dual"; else -> "split_single" }) {
            if (vm.verticalNow) vm.showMessage("暫不支援雙開", transient = true)
            else vm.updateSettings { it.copy(twoColumn = !it.twoColumn) }
        }
        PngButton("refresh") { vm.showBars = false; vm.fullRefresh() }
        IconButton("search") { vm.stopTts(); vm.showSearch = true; vm.showBars = false }
        PngButton("gear") { vm.showSettings = true; vm.showBars = false }
    }
}

/** 朗讀 button: headphone glyph drawn with Canvas (no emoji font risk on BOOX),
 *  stays in the top bar next to 目錄/設定. */
@Composable
private fun IconButton(kind: String, selected: Boolean = false, onClick: () -> Unit) {
    Box(Modifier.size(64.dp).border(2.dp, Ink).background(if (selected) Ink else Paper)
        .clickable(interactionSource = NoSource, indication = null) { onClick() }, contentAlignment = Alignment.Center) {
        androidx.compose.foundation.Canvas(Modifier.size(44.dp)) {
            val c = if (selected) Paper else Ink; val st = 4.dp.toPx(); val w = size.width; val h = size.height
            when (kind) {
                "bookmark_list","bookmark_filled","bookmark" -> { val path=androidx.compose.ui.graphics.Path().apply{moveTo(w*.25f,h*.1f);lineTo(w*.75f,h*.1f);lineTo(w*.75f,h*.9f);lineTo(w*.5f,h*.68f);lineTo(w*.25f,h*.9f);close()}
                    if(kind=="bookmark_filled")drawPath(path,c) else drawPath(path,c,style=androidx.compose.ui.graphics.drawscope.Stroke(st*0.55f));drawLine(c,androidx.compose.ui.geometry.Offset(w*.38f,h*.32f),androidx.compose.ui.geometry.Offset(w*.62f,h*.32f),st) }
                "toc" -> for (i in 0..2) drawLine(c, androidx.compose.ui.geometry.Offset(w*.12f,h*(.28f+i*.22f)), androidx.compose.ui.geometry.Offset(w*.88f,h*(.28f+i*.22f)), st)
                "gear" -> { drawCircle(c, w*.28f, center, style = androidx.compose.ui.graphics.drawscope.Stroke(st))
                    for (a in 0 until 8) { val r = a*Math.PI/4; drawLine(c,
                        androidx.compose.ui.geometry.Offset(center.x+(Math.cos(r)*w*.34).toFloat(), center.y+(Math.sin(r)*h*.34).toFloat()),
                        androidx.compose.ui.geometry.Offset(center.x+(Math.cos(r)*w*.46).toFloat(), center.y+(Math.sin(r)*h*.46).toFloat()), st) } }
                "refresh" -> { drawArc(c, -40f, 300f, false, androidx.compose.ui.geometry.Offset(w*.14f,h*.14f),
                    androidx.compose.ui.geometry.Size(w*.72f,h*.72f), style = androidx.compose.ui.graphics.drawscope.Stroke(st))
                    drawLine(c, androidx.compose.ui.geometry.Offset(w*.86f,h*.30f), androidx.compose.ui.geometry.Offset(w*.86f,h*.10f), st)
                    drawLine(c, androidx.compose.ui.geometry.Offset(w*.86f,h*.30f), androidx.compose.ui.geometry.Offset(w*.66f,h*.30f), st) }
                "single" -> drawRect(c, androidx.compose.ui.geometry.Offset(w*.28f,h*.10f), androidx.compose.ui.geometry.Size(w*.44f,h*.80f), style = androidx.compose.ui.graphics.drawscope.Stroke(st))
                "split" -> { drawRect(c, androidx.compose.ui.geometry.Offset(w*.06f,h*.10f), androidx.compose.ui.geometry.Size(w*.40f,h*.80f), style = androidx.compose.ui.graphics.drawscope.Stroke(st))
                    drawRect(c, androidx.compose.ui.geometry.Offset(w*.54f,h*.10f), androidx.compose.ui.geometry.Size(w*.40f,h*.80f), style = androidx.compose.ui.graphics.drawscope.Stroke(st)) }
                "search" -> { drawCircle(c, w*.30f, androidx.compose.ui.geometry.Offset(w*.42f,h*.42f), style = androidx.compose.ui.graphics.drawscope.Stroke(st))
                    drawLine(c, androidx.compose.ui.geometry.Offset(w*.64f,h*.64f), androidx.compose.ui.geometry.Offset(w*.90f,h*.90f), st) }
            }
        }
    }
}

@Composable
private fun HeadphoneButton(onClick: () -> Unit) {
    Box(
        Modifier.border(2.dp, Ink).background(Paper)
            .clickable(interactionSource = NoSource, indication = null) { onClick() }
            .padding(horizontal = 18.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        androidx.compose.foundation.Canvas(Modifier.size(36.dp)) {
            val stroke = 2.2.dp.toPx()
            // Headband arc
            drawArc(
                color = Ink, startAngle = 180f, sweepAngle = 180f, useCenter = false,
                topLeft = androidx.compose.ui.geometry.Offset(this.size.width * 0.14f, this.size.height * 0.10f),
                size = androidx.compose.ui.geometry.Size(this.size.width * 0.72f, this.size.height * 0.72f),
                style = androidx.compose.ui.graphics.drawscope.Stroke(stroke),
            )
            // Ear pads
            val padW = this.size.width * 0.20f; val padH = this.size.height * 0.34f
            drawRoundRect(Ink, topLeft = androidx.compose.ui.geometry.Offset(this.size.width * 0.06f, this.size.height * 0.46f),
                size = androidx.compose.ui.geometry.Size(padW, padH), cornerRadius = androidx.compose.ui.geometry.CornerRadius(padW / 2, padW / 2))
            drawRoundRect(Ink, topLeft = androidx.compose.ui.geometry.Offset(this.size.width * 0.74f, this.size.height * 0.46f),
                size = androidx.compose.ui.geometry.Size(padW, padH), cornerRadius = androidx.compose.ui.geometry.CornerRadius(padW / 2, padW / 2))
            // Mic boom
            drawLine(Ink, androidx.compose.ui.geometry.Offset(this.size.width * 0.84f, this.size.height * 0.80f),
                androidx.compose.ui.geometry.Offset(this.size.width * 0.60f, this.size.height * 0.94f), stroke)
        }
    }
}

@Composable
private fun TtsBar(vm: ReaderViewModel, modifier: Modifier) {
    val t = vm.tts
    Row(
        modifier.fillMaxWidth().background(Paper.copy(alpha = 0.58f)).border(2.dp, Ink).padding(8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        EinkIconButton(Icons.Filled.SkipPrevious, "上一句") { vm.allowTtsBackward(); vm.prevTts() }
        EinkIconButton(if (t.speaking) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (t.speaking) "暫停" else "播放") { if (t.speaking) vm.pauseTts() else vm.resumeTts() }
        EinkIconButton(Icons.Filled.SkipNext, "下一句") { vm.nextTts() }
        EinkButton("−") { vm.setTtsRate((vm.settings.ttsRate - 0.1f).coerceAtLeast(0.5f)) }
        Text("%.1fx".format(vm.settings.ttsRate), color = Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        EinkButton("+") { vm.setTtsRate((vm.settings.ttsRate + 0.1f).coerceAtMost(2.0f)) }
        // Blank middle of the bar: current chapter XHTML language, so
        // a mis-tagged epub (ja for Kindle) is visible (Ku).
        Text(vm.chapterLanguageLabel() + "　·　" + t.voiceLine, Modifier.weight(1f), color = Ink,
            fontSize = 22.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            maxLines = 1)
        // Warning "!" only for actual problems. Recovery/info statuses
        // (Edge 語音已恢復, 已重設…) must clear it (Ku: 恢復後驚嘆號沒去掉).
        val warning = t.status.isNotBlank() &&
            listOf("連不上", "失敗", "尚未", "找不到", "沒有可用").any { t.status.contains(it) }
        if (warning) Text("!", color = Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        LaunchedEffect(t.status) {
            if (t.status.contains("聯網中")) vm.showMessage(t.status, transient = true)
            if (t.status.contains("已恢復")) {
                vm.resyncHighlight()
                delay(2500)
                if (t.status.contains("已恢復")) t.status = ""
            }
        }
        // Live speaker: read currentSpeaker (Compose state) directly so
        // this recomposes on every speaker change; show name + voice so
        // the change is visible, narrator is the default. Name comes
        // from the FULL chapter list, so a speaking passerby still
        // shows as 未知對話 here even though it is not listed in
        // the role panel (Ku).
        val speaker = vm.currentTtsCharacter()
        val speakerName = t.currentSpeakerDisplayName().substringBefore("（")
        EinkButton("角色語音：$speakerName·${currentVoiceLabel(vm, speaker)}") {
            vm.showVoices = true
        }
        EinkButton("關閉") { vm.stopTts() }
    }
}

/** Long-press menu, only while narration mode is on (VM gates it):
 *  從這裡朗讀 / 查詞典. Tap outside dismisses. */
@Composable
private fun LongPressMenuOverlay(vm: ReaderViewModel, menu: LongPressMenu, modifier: Modifier) {
    Box(
        modifier.clickable(interactionSource = NoSource, indication = null) { vm.dismissLongPressMenu() },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.background(Paper).border(2.dp, Ink)
                .clickable(interactionSource = NoSource, indication = null) {}
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(menu.text, color = Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            EinkButton("從這裡朗讀") { vm.readFromHere() }
            EinkButton("查詞典") { vm.dictFromMenu() }
            EinkButton("取消") { vm.dismissLongPressMenu() }
        }
    }
}

/**
* Native footnote bubble: HORIZONTAL compact box, number + explanation
* only (no 「註釋」 title). Font per build 65 rule: serif 宋體 slot by
* default, 楷體 slot only when the epub CSS specifies cursive, other
* specified families respected (see ReaderViewModel.footnoteFont),
* sized to the text, placed just below the marker (above if no room).
* The arrow is only a small tip/notch on the bubble edge (per Ku's
* reference photo): two short slanted sides, NO base line, no long sharp
* triangle; the tip lands exactly on the marker centre.
* card.html carries the plain footnote text (see ReaderViewModel.footnoteText).
*/
@Composable
private fun FootnotePopover(vm: ReaderViewModel, card: FootnoteCard, modifier: Modifier) {
val ctx = androidx.compose.ui.platform.LocalContext.current
val density = androidx.compose.ui.platform.LocalDensity.current
val typeface = remember(card.font, card.bookFamily, vm.settings.customFontFile, vm.settings.customKaiFontFile) {
fun slot(file: String?, assets: List<String>): android.graphics.Typeface =
runCatching { vm.fontFile(file)?.let { android.graphics.Typeface.createFromFile(it) }
?: assets.firstNotNullOfOrNull { a -> runCatching {
android.graphics.Typeface.createFromAsset(ctx.assets, a) }.getOrNull() }
?: android.graphics.Typeface.SERIF }.getOrElse { android.graphics.Typeface.SERIF }
when (card.font) {
FootnoteFont.SERIF -> slot(vm.settings.customFontFile, listOf("fonts/NotoSerifCJKtc-Regular.otf"))
FootnoteFont.KAI -> slot(vm.settings.customKaiFontFile, listOf("fonts/TW-Kai-98_1.ttf", "fonts/TW-Kai.ttf"))
FootnoteFont.SANS -> android.graphics.Typeface.SANS_SERIF
FootnoteFont.MONO -> android.graphics.Typeface.MONOSPACE
FootnoteFont.BOOK -> card.bookFamily?.let {
android.graphics.Typeface.create(it, android.graphics.Typeface.NORMAL) }
?: android.graphics.Typeface.SERIF
}
}
val text = card.html
BoxWithConstraints(
modifier.clickable(interactionSource = NoSource, indication = null) { vm.dismissFootnote()},
) {
val margin = 12f
val pad = 14f
val closeW = 24f // right strip for ✕
val maxBoxW = minOf(maxWidth.value * 0.9f, 640f)
val maxBoxH = maxHeight.value * 0.8f
// Wrap the text with the real typeface; shrink font until it fits
// (never scroll, never cut). Width hugs the longest line: compact.
var fontDp = 24f
var lines: List<String> = listOf(text)
var boxW = maxBoxW
var boxH = 60f
while (true) {
val paint = android.graphics.Paint().apply {
isAntiAlias = true
this.typeface = typeface
textSize = with(density) { fontDp.dp.toPx()}
}
val availPx = with(density) { (maxBoxW - pad * 2 - closeW).dp.toPx()}
val wrapped = mutableListOf<String>()
var line = StringBuilder()
for (ch in text) {
if (ch == '\n') { wrapped.add(line.toString()); line = StringBuilder(); continue}
val trial = line.toString() + ch
// Keep closing punctuation with its line instead of orphaning it.
if (line.isNotEmpty() && paint.measureText(trial) > availPx &&
ch!in "，。、；：！？）」』…·") {
wrapped.add(line.toString()); line = StringBuilder().append(ch)
} else line.append(ch)
}
if (line.isNotEmpty() || wrapped.isEmpty()) wrapped.add(line.toString())
lines = wrapped
val longestPx = lines.maxOfOrNull { paint.measureText(it)}?: 0f
boxW = minOf(maxBoxW, with(density) { longestPx.toDp().value} + pad * 2 + closeW)
boxH = lines.size * fontDp * 1.45f + pad * 2
if (boxH <= maxBoxH || fontDp <= 22f) break
fontDp -= 1f
}
// Place below the marker if it fits, else above; x centred on the
// marker, clamped to the screen. Tip height = the gap, so the tip
// touches the marker.
val a = vm.footnoteAnchor
val tipH = 7f
val below: Boolean
val x: Float
val y: Float
if (a == null) {
below = true
x = (maxWidth.value - boxW) / 2
y = (maxHeight.value - boxH) / 2
} else {
below = a.bottom + tipH + boxH <= maxHeight.value - margin ||
a.top - tipH - boxH < margin
x = ((a.left + a.right) / 2 - boxW / 2)
.coerceIn(margin, (maxWidth.value - margin - boxW).coerceAtLeast(margin))
y = if (below) (a.bottom + tipH).coerceAtMost((maxHeight.value - margin - boxH).coerceAtLeast(margin))
else (a.top - tipH - boxH).coerceAtLeast(margin)
}
val tipX = if (a == null) boxW / 2 else (a.left + a.right) / 2 - x // exactly marker centre
Box(Modifier.offset(x = x.dp, y = y.dp).width(boxW.dp).height(boxH.dp)) {
// Small tip notch behind the bubble: filled Paper, only the two
// short slanted sides stroked — no base line.
if (a!= null) {
androidx.compose.foundation.Canvas(
Modifier.offset(x = (tipX - 7f).dp, y = (if (below) -tipH else boxH).dp)
.size(width = 14.dp, height = tipH.dp),
) {
val w = this.size.width; val h = this.size.height
val tip = androidx.compose.ui.geometry.Offset(w / 2, if (below) 0f else h)
val baseY = if (below) h else 0f
val path = androidx.compose.ui.graphics.Path().apply {
moveTo(0f, baseY); lineTo(tip.x, tip.y); lineTo(w, baseY); close()
}
drawPath(path, Paper)
val grey = Color(0xFF777777); val stroke = 1.dp.toPx()
drawLine(grey, androidx.compose.ui.geometry.Offset(0f, baseY), tip, stroke)
drawLine(grey, tip, androidx.compose.ui.geometry.Offset(w, baseY), stroke)
}
}
Box(
Modifier.fillMaxSize()
.background(Paper, RoundedCornerShape(10.dp))
.border(1.dp, Color(0xFF777777), RoundedCornerShape(10.dp))
.clickable(interactionSource = NoSource, indication = null) {},
) {
// Horizontal lines drawn with the footnote typeface.
androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
val paint = android.graphics.Paint().apply {
isAntiAlias = true
this.typeface = typeface
textSize = fontDp.dp.toPx()
color = android.graphics.Color.BLACK
}
val padPx = pad.dp.toPx()
val lineHPx = (fontDp * 1.45f).dp.toPx()
lines.forEachIndexed { i, ln ->
val baseline = padPx + lineHPx * i + fontDp.dp.toPx() * 0.92f
drawContext.canvas.nativeCanvas.drawText(ln, padPx, baseline, paint)
}
}
}
// Erase the bubble border segment under the notch so the tip
// opens into the bubble (no base line across it).
if (a!= null) {
androidx.compose.foundation.Canvas(
Modifier.offset(x = (tipX - 6f).dp, y = (if (below) -1f else boxH - 1f).dp)
.size(width = 12.dp, height = 2.dp),
) {
drawLine(Paper, androidx.compose.ui.geometry.Offset(0f, this.size.height / 2),
androidx.compose.ui.geometry.Offset(this.size.width, this.size.height / 2), 2.dp.toPx())
}
}
}
}
}

/** One dictionary item: a reading header () or one sense, split into
* the definition proper and its examples/citations (shown indented). */
private data class DictItem(val header: Boolean, val main: String, val example: String)

/**
* Split an MOE definition wall of text into bullet items: reading headers
* and numbered senses (1. … 2. …). Within a sense,
* the example tail (如：「…」/《…》 citations) is split off for indenting.
*/
private fun dictItems(definition: String): List<DictItem> {
val text = definition.trim()
if (text.isEmpty()) return emptyList()
// Tokenise: headers and numbered senses start new items.
val starts = mutableListOf(0)
// NOTE: no empty alternative here — a leading "|" matches at every
// position and split 浙江 into one char per bullet. Numbered senses
// need not be followed by 【…】 (浙江: "1. 河川名。… 2. 省名。…").
val marker = Regex("""【[A-Za-zÀ-ɏ' -]+】|(?<=[\s】])\d{1,2}\.\s*(?=[【㐀-鿿])""")
for (m in marker.findAll(text)) if (m.range.first > 0) starts.add(m.range.first)
val chunks = starts.distinct().sorted().mapIndexed { i, from ->
text.substring(from, if (i + 1 < starts.size) starts[i + 1] else text.length).trim()
}.filter { it.isNotEmpty()}
val exampleMark = Regex("""如：|《|參見「""")
return chunks.map { chunk ->
if (chunk.startsWith("【") && chunk.length <= 24 &&!chunk.contains('。')) {
DictItem(header = true, main = chunk, example = "")
} else {
val m = exampleMark.find(chunk)
if (m == null || m.range.first == 0) DictItem(false, chunk, "")
else DictItem(false, chunk.substring(0, m.range.first).trim(),
chunk.substring(m.range.first).trim())
}
}
}

/**
* Dictionary popup (long-press lookup): horizontal text, word + pinyin +
* definition as a bullet list — one bullet per sense, a blank space
* between items, examples indented under their sense. Scrollable when
* long. Placed near the press point (below if room, else above), clamped
* to the screen. Tap outside / ✕ closes. 查無此詞 when no entry.
*/
@Composable
private fun DictPopover(vm: ReaderViewModel, pop: DictPopup, modifier: Modifier) {
BoxWithConstraints(
modifier.clickable(interactionSource = NoSource, indication = null) { vm.dismissDict()},
) {
val margin = 12.dp
val boxW = minOf(440.dp, maxWidth * 0.88f)
val maxBoxH = maxHeight * 0.58f
val x = (pop.x.dp - boxW / 2).coerceIn(margin, (maxWidth - margin - boxW).coerceAtLeast(margin))
// Below the press point if the lower half is free, else above it.
val below = pop.y < maxHeight.value * 0.45f
val y = if (below) (pop.y.dp + 28.dp).coerceAtMost((maxHeight - margin - 120.dp).coerceAtLeast(margin))
else (pop.y.dp - maxBoxH - 28.dp).coerceAtLeast(margin)
Box(
Modifier.offset(x = x, y = y).width(boxW).heightIn(max = maxBoxH)
.background(Paper, RoundedCornerShape(12.dp))
.border(1.dp, Color(0xFF777777), RoundedCornerShape(12.dp))
.clickable(interactionSource = NoSource, indication = null) {}
.padding(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 16.dp),
) {
Column {
Row(verticalAlignment = Alignment.CenterVertically) {
Text(
pop.entry?.word?: pop.query,
fontSize = 28.sp, fontWeight = FontWeight.Bold, color = Ink,
)
val py = pop.entry?.pinyin.orEmpty()
if (py.isNotEmpty()) Text("　$py", fontSize = 22.sp, color = Ink)
Spacer(Modifier.weight(1f))
Text(
"關閉",
Modifier.clickable(interactionSource = NoSource, indication = null) { vm.dismissDict()}
.padding(6.dp),
color = Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold,
)
}
Spacer(Modifier.height(8.dp))
Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0xFF999999)))
Spacer(Modifier.height(10.dp))
when {
pop.loading -> Text("查詞中…", fontSize = 22.sp, color = Ink)
pop.entry == null -> Text("查無此詞", fontSize = 22.sp, color = Ink)
else -> Column(Modifier.verticalScroll(rememberScrollState())) {
val items = dictItems(pop.entry.definition)
items.forEachIndexed { i, item ->
if (i > 0) Spacer(Modifier.height(14.dp)) // blank space between items
if (item.header) {
Text(item.main, fontSize = 22.sp, color = Ink,
fontWeight = FontWeight.Bold)
} else {
Row {
Text("•", fontSize = 22.sp, lineHeight = 29.sp, color = Ink,
modifier = Modifier.padding(end = 8.dp))
Column(Modifier.weight(1f)) {
Text(item.main, fontSize = 22.sp, lineHeight = 29.sp, color = Ink)
if (item.example.isNotEmpty()) {
Spacer(Modifier.height(4.dp))
Text(item.example, fontSize = 22.sp, lineHeight = 26.sp,
color = Ink, modifier = Modifier.padding(start = 16.dp))
}
}
}
}
}
}
}
}
}
}
}

@Composable
private fun ImageViewer(vm: ReaderViewModel, bitmap: android.graphics.Bitmap) {
    var scale by remember(bitmap) { mutableFloatStateOf(1f) }
    var offset by remember(bitmap) { mutableStateOf(Offset.Zero) }
    Box(
        Modifier.fillMaxSize().background(Paper)
            .pointerInput(bitmap) {
                detectTapGestures(
                    onDoubleTap = {
                        if (scale > 1.05f) { scale = 1f; offset = Offset.Zero } else scale = 2.5f
                    },
                    onTap = { if (scale <= 1.05f) vm.dismissImage() },
                )
            }
            .pointerInput(bitmap) {
                detectTransformGestures { _, pan, zoom, _ ->
                    scale = (scale * zoom).coerceIn(1f, 6f)
                    offset = if (scale <= 1.05f) Offset.Zero else offset + pan
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize().padding(16.dp).graphicsLayer(
                scaleX = scale, scaleY = scale,
                translationX = offset.x, translationY = offset.y,
            ),
        )
        Text(
            "關閉",
            Modifier.align(Alignment.TopEnd)
                .clickable(interactionSource = NoSource, indication = null) { vm.dismissImage() }
                .padding(20.dp),
            color = Ink, fontSize = 26.sp, fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun OverlayScrim(content: @Composable BoxScope.() -> Unit) {
    Box(Modifier.fillMaxSize().background(Paper).clickable(interactionSource = NoSource, indication = null) {}, content = content)
}

@Composable
private fun SearchPanel(vm: ReaderViewModel, modifier: Modifier) {
    // Reopening selects the whole previous query (build 64) so typing
    // replaces it; the clear button empties box+results, history kept.
    var q by remember { mutableStateOf(
        TextFieldValue(vm.searchQuery, TextRange(0, vm.searchQuery.length))) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    LaunchedEffect(q.text) {
        if (q.text.isNotBlank()) { kotlinx.coroutines.delay(300); vm.searchBook(q.text) }
    }
    Column(modifier.fillMaxHeight().fillMaxWidth(0.55f).background(Paper).border(2.dp, Ink)
        .clickable(interactionSource = NoSource, indication = null) {}.padding(16.dp)) {
        Row { Text("搜尋", Modifier.weight(1f), color = Ink, fontSize = 28.sp, fontWeight = FontWeight.Bold)
            EinkButton("關閉", fontSize = 22, minHeight = 56) { vm.showSearch = false } }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.material3.OutlinedTextField(q, { q = it },
                Modifier.weight(1f).focusRequester(focus), singleLine = true,
                textStyle = androidx.compose.ui.text.TextStyle(fontSize = 24.sp),
                label = { Text("關鍵字", fontSize = 22.sp) })
            Spacer(Modifier.width(8.dp))
            EinkButton("清除", enabled = q.text.isNotEmpty(), fontSize = 22, minHeight = 56) {
                q = TextFieldValue(""); vm.clearSearch()
            }
        }
        // No 搜尋 button (build 65): live preview runs the search.
        if (q.text.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(when {
                vm.searching -> "搜尋中…"
                vm.searchResults.isEmpty() -> "查無資料"
                else -> "共找到 ${vm.searchResults.size} 筆"
            }, color = Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(10.dp))
        Column(Modifier.verticalScroll(rememberScrollState())) {
            if (q.text.isBlank() && vm.searchHistory.isNotEmpty()) {
                Text("最近搜尋", color = Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                vm.searchHistory.forEach { h ->
                    Text(h, Modifier.fillMaxWidth()
                        .clickable(interactionSource = NoSource, indication = null) {
                            q = TextFieldValue(h, TextRange(h.length))
                        }.padding(vertical = 8.dp), color = Ink, fontSize = 22.sp)
                    Box(Modifier.fillMaxWidth().height(1.dp).background(Ink))
                }
            }
            vm.searchResults.forEach { r ->
                Column(Modifier.fillMaxWidth().clickable(interactionSource = NoSource, indication = null) {
                    vm.showSearch = false
                    // Anchor = preview snippet (finds THIS occurrence);
                    // highlight only the matched keyword (build 64).
                    vm.goChapter(r.chapter, Restore(anchor = r.preview, anchorOffset = r.normOffset,
                        highlightLength = r.matchLength))
                }.padding(vertical = 8.dp)) {
                    Text(r.title, color = Ink, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    // Preview starts at the match: grey exactly the
                    // matched variant length (簡繁-safe), nothing else.
                    Text(androidx.compose.ui.text.buildAnnotatedString {
                        append(r.preview)
                        val n = r.matchLength.coerceIn(0, r.preview.length)
                        if (n > 0) addStyle(
                            androidx.compose.ui.text.SpanStyle(
                                background = androidx.compose.ui.graphics.Color.LightGray), 0, n)
                    }, color = Ink, fontSize = 24.sp, maxLines = 3)
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(Ink))
            }
        }
    }
}

@Composable
private fun PageJumpOverlay(vm: ReaderViewModel) {
    // Repeat curve: wait 500ms, 5 pages/s (200ms), then 10/s (100ms).
    var target by remember { mutableStateOf(vm.page + 1) }
    OverlayScrim {
        Column(Modifier.align(Alignment.Center).background(Paper).border(2.dp, Ink).padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Text("跳到第 $target / ${vm.total} 頁", color = Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment=Alignment.CenterVertically) {
                listOf(-1,1).forEach { dir ->
                    if(dir<0) Text("$target / ${vm.total}",color=Ink,fontSize=28.sp,fontWeight=FontWeight.Bold)
                    val scope = rememberCoroutineScope()
                    Box(Modifier.border(2.dp,Ink).padding(horizontal=24.dp,vertical=16.dp)
                        .pointerInput(dir){awaitPointerEventScope{while(true){val down=awaitPointerEvent();if(down.changes.any{it.pressed}){
                            val job=scope.launch{target=(target+dir).coerceIn(1,vm.total.coerceAtLeast(1));kotlinx.coroutines.delay(500);var interval=200L;while(true){target=(target+dir).coerceIn(1,vm.total.coerceAtLeast(1));kotlinx.coroutines.delay(interval);if(interval>100L)interval-=20L}}
                            while(awaitPointerEvent().changes.any{it.pressed}){};job.cancel()}}}})
                        {Text(if(dir<0)"－" else "＋",color=Ink,fontSize=28.sp)}
                }
            }
            // Long-press acceleration handled by repeated taps in
            // overlay; fixed 5/s then 10/s via LaunchedEffect below.
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                EinkButton("取消") { vm.showPageJump = false }
                EinkButton("跳頁") { vm.showPageJump = false; vm.turn(target - 1 - vm.page) }
            }
        }
    }
}

@Composable
private fun TocOverlay(vm: ReaderViewModel) {
    val toc = vm.info?.toc.orEmpty()
    OverlayScrim {
        Column(Modifier.fillMaxSize().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("目錄", Modifier.weight(1f), color = Ink, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                EinkButton("關閉") { vm.showToc = false }
            }
            Spacer(Modifier.height(8.dp))
            LazyColumn(Modifier.fillMaxSize().border(2.dp, Ink)) {
                items(toc) { e ->
                    val cur = e.spineIndex == vm.chapter
                    Text(
                        (if (cur) "● " else "") + vm.tocTitle(e.title),
                        Modifier.fillMaxWidth()
                            .border(1.dp, Ink)
                            .clickable(interactionSource = NoSource, indication = null) {
                                vm.showToc = false
                                vm.goChapter(e.spineIndex, if (e.fragment.isNullOrBlank()) Restore(offset = 0) else Restore(anchor = e.fragment))
                            }
                            .padding(start = (14 + e.depth * 22).dp, top = 14.dp, bottom = 14.dp, end = 12.dp),
                        color = Ink, fontSize = 24.sp, fontWeight = if (cur) FontWeight.Bold else FontWeight.Normal,
                    )
                }
            }
        }
    }
}

/** A settings row: the stepper plus ONE small reset glyph at its end (no separate reset buttons). */
@Composable
private fun ResettableStepper(
    label: String, value: Float, range: ClosedFloatingPointRange<Float>, step: Float,
    format: (Float) -> String, onReset: () -> Unit, onChange: (Float) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { LabeledStepper(label, value, range, step, format, onChange) }
        EinkIconButton(Icons.Outlined.RestartAlt, "重設$label", bordered = false, glyphSize = EinkIconDefaults.GlyphSize / 2) { onReset() }
    }
}

@Composable
private fun SettingsPanel(vm: ReaderViewModel, modifier: Modifier) {
    val s = vm.settings
    val initial = remember { vm.settings }
    var confirmReset by remember { mutableStateOf(false) }
    val pickFont = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let { u -> vm.importFont(u) } }
    val pickKaiFont = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let { u -> vm.importFont(u, kai = true) } }
    Framed(modifier.fillMaxHeight().fillMaxWidth(0.62f)
        .clickable(interactionSource = NoSource, indication = null) {}) {
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("閱讀設定", Modifier.weight(1f), color = Ink, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                EinkButton("取消", fontSize = 22, minHeight = 56) { vm.updateSettings { initial }; vm.showSettings = false }
                Spacer(Modifier.width(8.dp))
                EinkButton("完成", fontSize = 22, minHeight = 56) { vm.showSettings = false }
            }
            // Factory defaults come from ReaderSettings itself (single source of truth, no literals here).
            val factory = remember { ReaderSettings() }
            ResettableStepper("字體大小", s.fontSizeSp, 14f..42f, 1f, { "${it.toInt()}sp" },
                onReset = { vm.updateSettings { it.copy(fontSizeSp = factory.fontSizeSp) } }) { v -> vm.updateSettings { it.copy(fontSizeSp = v) } }
            ResettableStepper("行距", s.lineHeight, 1.2f..2.6f, 0.05f, { "%.2f".format(it) },
                onReset = { vm.updateSettings { it.copy(lineHeight = factory.lineHeight) } }) { v -> vm.updateSettings { it.copy(lineHeight = v) } }
            ResettableStepper("字距", s.letterSpacingEm, 0f..0.3f, 0.01f, { "%.2f em".format(it) },
                onReset = { vm.updateSettings { it.copy(letterSpacingEm = factory.letterSpacingEm) } }) { v -> vm.updateSettings { it.copy(letterSpacingEm = v) } }
            ResettableStepper("邊距", s.marginDp.toFloat(), 16f..110f, 2f, { "${it.toInt()}dp" },
                onReset = { vm.updateSettings { it.copy(marginDp = factory.marginDp) } }) { v -> vm.updateSettings { it.copy(marginDp = v.toInt()) } }
            LabeledStepper("點擊翻頁區寬度", s.tapZonePercent.toFloat(), 15f..45f, 1f, { "${it.toInt()}%" }) { v -> vm.updateSettings(rerender = false) { it.copy(tapZonePercent = v.toInt()) } }

            Text("朗讀方式", Modifier.padding(top = 6.dp, bottom = 2.dp), color = Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            vm.item?.let { book ->
                val english = ReaderRules.isEnglishLanguage(book.language)
                val effective = if (english) NarrationMode.PURE else book.narrationMode
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    EinkButton("純朗讀", selected = effective==NarrationMode.PURE, fontSize=22, minHeight=56) { vm.setNarrationMode(book, NarrationMode.PURE); if(vm.tts.active) vm.reloadTtsFromHere() }
                    EinkButton("廣播劇", selected = effective==NarrationMode.RADIO, enabled=!english, fontSize=22, minHeight=56) { vm.setNarrationMode(book, NarrationMode.RADIO); if(vm.tts.active) vm.reloadTtsFromHere() }
                    EinkButton("角色分配", enabled = effective==NarrationMode.RADIO, fontSize=22, minHeight=56) { vm.showSettings=false; vm.showVoices=true }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment=Alignment.CenterVertically) {
                    Text("護眼提醒", color=Ink, fontSize=22.sp, fontWeight=FontWeight.Bold)
                    EinkButton(if(vm.eyeEnabled)"開" else "關", selected=vm.eyeEnabled, fontSize=22, minHeight=56){ vm.eyeEnabled=!vm.eyeEnabled }
                }
            }
            Text("書寫方向", Modifier.padding(top = 6.dp, bottom = 2.dp), color = Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                EinkButton("自動", selected = s.writingMode == WritingModePref.AUTO, fontSize = 22, minHeight = 56) { vm.updateSettings { it.copy(writingMode = WritingModePref.AUTO) } }
                EinkButton("直排", selected = s.writingMode == WritingModePref.VERTICAL, fontSize = 22, minHeight = 56) { vm.updateSettings { it.copy(writingMode = WritingModePref.VERTICAL) } }
                EinkButton("橫排", selected = s.writingMode == WritingModePref.HORIZONTAL, fontSize = 22, minHeight = 56) { vm.updateSettings { it.copy(writingMode = WritingModePref.HORIZONTAL) } }
            }
            Text("簡繁轉換", Modifier.padding(top = 6.dp, bottom = 2.dp), color = Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                EinkButton("原文", selected = s.chineseMode == ChineseMode.ORIGINAL, fontSize = 22, minHeight = 56) { vm.updateSettings { it.copy(chineseMode = ChineseMode.ORIGINAL) } }
                EinkButton("繁體", selected = s.chineseMode == ChineseMode.TRADITIONAL, fontSize = 22, minHeight = 56) { vm.updateSettings { it.copy(chineseMode = ChineseMode.TRADITIONAL) } }
                EinkButton("簡體", selected = s.chineseMode == ChineseMode.SIMPLIFIED, fontSize = 22, minHeight = 56) { vm.updateSettings { it.copy(chineseMode = ChineseMode.SIMPLIFIED) } }
            }
            // 橫排雙欄 only applies to horizontal text (build 64):
            // grey the whole group out while vertical (AUTO follows
            // the book's actual direction via effectiveVertical()).
            val twoColEnabled = !vm.effectiveVertical()
            Text("橫排雙欄（對開）", Modifier.padding(top = 6.dp, bottom = 2.dp),
                color = if (twoColEnabled) Ink else Color(0xFFAAAAAA),
                fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                EinkButton("單欄", selected = twoColEnabled && !s.twoColumn,
                    enabled = twoColEnabled, fontSize = 22, minHeight = 56) { vm.updateSettings { it.copy(twoColumn = false) } }
                EinkButton("雙欄", selected = twoColEnabled && s.twoColumn,
                    enabled = twoColEnabled, fontSize = 22, minHeight = 56) { vm.updateSettings { it.copy(twoColumn = true) } }
            }
            Text("自動閃刷（每 N 頁）", Modifier.padding(top = 6.dp, bottom = 2.dp), color = Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0 to "關", 5 to "5", 10 to "10", 20 to "20").forEach { (n, l) ->
                    EinkButton(l, selected = s.fullRefreshEvery == n, fontSize = 22, minHeight = 56) { vm.updateSettings(rerender = false) { it.copy(fullRefreshEvery = n) } }
                }
            }
            Text("書本內建 CSS", Modifier.padding(top = 6.dp, bottom = 2.dp), color = Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                EinkButton("使用", selected = s.useBookCss, fontSize = 22, minHeight = 56) { vm.updateSettings { it.copy(useBookCss = true) } }
                EinkButton("忽略", selected = !s.useBookCss, fontSize = 22, minHeight = 56) { vm.updateSettings { it.copy(useBookCss = false) } }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FontCard(
                    modifier = Modifier.weight(1f),
                    title = "宋體（正文）",
                    familyName = s.customFontFile?.let {
                        vm.fontFamily(it) ?: it.substringBeforeLast('.') } ?: "思源宋體",
                    fileName = s.customFontFile ?: "NotoSerifCJKtc-Regular.otf",
                    fontFile = vm.fontFile(s.customFontFile),
                    assetFonts = listOf("fonts/NotoSerifCJKtc-Regular.otf"),
                    onImport = { pickFont.launch(arrayOf("*/*")) },
                    onReset = { vm.clearFont() },
                )
                FontCard(
                    modifier = Modifier.weight(1f),
                    title = "楷體（引文／圖說）",
                    familyName = s.customKaiFontFile?.let {
                        vm.fontFamily(it) ?: it.substringBeforeLast('.') } ?: "全字庫正楷體",
                    fileName = s.customKaiFontFile ?: "TW-Kai-98_1.ttf",
                    fontFile = vm.fontFile(s.customKaiFontFile),
                    assetFonts = listOf("fonts/TW-Kai-98_1.ttf", "fonts/TW-Kai.ttf"),
                    onImport = { pickKaiFont.launch(arrayOf("*/*")) },
                    onReset = { vm.clearFont(kai = true) },
                )
            }
            if (confirmReset) {
                Text("還原全部閱讀設定為初始值？書、進度和角色聲音不受影響。", color = Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    EinkButton("確定還原", fontSize = 22, minHeight = 56) { vm.updateSettings { ReaderSettings() }; confirmReset = false }
                    EinkButton("不要", fontSize = 22, minHeight = 56) { confirmReset = false }
                }
            } else {
                EinkButton("還原初始設定", fontSize = 22, minHeight = 56) { confirmReset = true }
            }
        }
    }
}

/** Font slot card (build 64): family name rendered in the font
 *  itself (NeoReader style, no 永和九年 preview line), file name in
 *  small type for reference, 匯入/重設 buttons equal full width with
 *  vertical spacing. Both cards share this composable, so 宋體/楷體
 *  can never drift apart in layout again. */
@Composable
private fun FontCard(modifier: Modifier, title: String, familyName: String,
                     fileName: String, fontFile: java.io.File?,
                     assetFonts: List<String>,
                     onImport: () -> Unit, onReset: () -> Unit) {
    Column(modifier.border(1.dp, Ink).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, color = Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        FontNameText(familyName, fontFile, assetFonts)
        Text(fileName, color = Color(0xFF666666), fontSize = 22.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            EinkButton("匯入", Modifier.weight(1f), fontSize = 22, minHeight = 56) { onImport() }
            EinkButton("重設", Modifier.weight(1f), fontSize = 22, minHeight = 56) { onReset() }
        }
    }
}

@Composable
private fun FontNameText(text: String, fontFile: java.io.File?,
                         assetFonts: List<String>) {
    AndroidView(
        factory = { ctx -> android.widget.TextView(ctx).apply {
            textSize = 24f; setTextColor(android.graphics.Color.BLACK)
            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
        } },
        update = { tv ->
            tv.text = text
            tv.typeface = runCatching {
                if (fontFile != null) android.graphics.Typeface.createFromFile(fontFile)
                else assetFonts.firstNotNullOfOrNull { a ->
                    runCatching { android.graphics.Typeface.createFromAsset(tv.context.assets, a) }
                        .getOrNull() } ?: android.graphics.Typeface.DEFAULT
            }.getOrDefault(android.graphics.Typeface.DEFAULT)
        },
    )
}

/** Edge Chinese voice catalogue for the picker: (voiceName, label).
 *  zh-HK voices speak Cantonese — labelled 粵語 so Ku knows.
 *  NOTE: EdgeTtsClient.voices / engine edgeVoiceFor must accept every name
 *  here, and a manually picked Google voice must route to Google playback,
 *  otherwise picks outside the old short list fall back to the narrator. */
private val EdgeVoiceCatalogue: List<Pair<String, List<Pair<String, String>>>> = listOf(
    "Edge · 台灣" to listOf(
        "zh-TW-HsiaoChenNeural" to "曉臻（女）",
        "zh-TW-HsiaoYuNeural" to "曉雨（女）",
        "zh-TW-YunJheNeural" to "雲哲（男）",
    ),
    "Edge · 大陸" to listOf(
        "zh-CN-XiaoxiaoNeural" to "曉曉（女）",
        "zh-CN-XiaoyiNeural" to "曉伊（女）",
        "zh-CN-YunxiNeural" to "雲希（男）",
        "zh-CN-YunjianNeural" to "雲健（男）",
        "zh-CN-YunyangNeural" to "雲揚（男）",
        "zh-CN-YunxiaNeural" to "雲夏（男）",
        "zh-CN-liaoning-XiaobeiNeural" to "曉北（女·東北腔）",
        "zh-CN-shaanxi-XiaoniNeural" to "曉妮（女·陝西腔）",
    ),
    "Edge · 香港（粵語）" to listOf(
        "zh-HK-HiuGaaiNeural" to "曉佳（女·粵語）",
        "zh-HK-HiuMaanNeural" to "曉曼（女·粵語）",
        "zh-HK-WanLungNeural" to "雲龍（男·粵語）",
    ),
)

private fun voiceLabel(name: String?, gender: Gender = Gender.NEUTRAL): String = when {
    name == null -> "自動"
    name.equals("cmn-tw-x-ctc-local", true) -> "Voice 1 本機台灣女聲"
    KokoroVoiceCatalog.isKokoroVoice(name) -> KokoroVoiceCatalog.displayLabel(name) ?: name
    // Japanese system voice (ja-jp-x-…): label what is actually
    // heard, never 台灣女聲/曉臻 (Ku). Narrator is female by design.
    Regex("(?i)^(ja[-_]|.*[-_]ja[-_]jp)").containsMatchIn(name) -> when (gender) {
        Gender.MALE -> "日語男聲"
        Gender.FEMALE -> "日語女聲"
        Gender.NEUTRAL -> "日語聲音"
    }
    Regex("(?i)^(en[-_])").containsMatchIn(name) -> when (gender) {
        Gender.MALE -> "英語男聲"
        Gender.FEMALE -> "英語女聲"
        Gender.NEUTRAL -> "英語聲音"
    }
    else -> EdgeVoiceCatalogue.firstNotNullOfOrNull { (_, vs) -> vs.firstOrNull { it.first == name }?.second }
        // Manual Google Cantonese pick (zh-hk-… / yue-…): say so, like Edge.
        ?: if (Regex("(?i)zh[-_]hk|(^|[-_])yue([-_]|$)").containsMatchIn(name)) "$name（粵語）" else name
}

/** Voice actually in effect (manual pick, else auto-assigned), for display
 *  on the 角色語音 button and each character's 聲音 button. */
private fun humanVoiceLabel(n:String):String = when { n.contains("cte") -> "台灣男聲"; n.contains("ctc") -> "台灣女聲"; n.contains("cmn") -> "中文聲音"; else -> n }
private fun currentVoiceLabel(vm: ReaderViewModel, c: CharacterVoice): String {
    val label = humanVoiceLabel(voiceLabel(vm.currentVoiceName(c), c.gender))
    return if (c.voiceName == null && !c.locked) "$label（自動）" else label
}

@Composable
private fun VoicePickerDialog(vm: ReaderViewModel, c: CharacterVoice,
                              displayName: String = c.name, onClose: () -> Unit) {
    val t = vm.tts
    val isNarrator = c.name == t.narrator.name
    // Reserved narrator voices （曉臻 / Voice 1) are not offered to
    // characters at all (Ku).
    val google = vm.googleVoiceNames().filter {
        isNarrator || !ReaderRules.isReservedNarratorVoice(it)
    }
    Box(
        Modifier.fillMaxSize().background(Paper)
            .clickable(interactionSource = NoSource, indication = null) { onClose() },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.fillMaxWidth(0.86f).fillMaxHeight(0.9f).background(Paper).border(2.dp, Ink)
                .clickable(interactionSource = NoSource, indication = null) {}.padding(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("選聲音 — $displayName", Modifier.weight(1f), color = Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                EinkButton("完成") { onClose() }
            }
            Text("點選即試聽並選定。", color = Ink, fontSize = 22.sp)
            Spacer(Modifier.height(8.dp))
            LazyColumn(Modifier.fillMaxSize().border(2.dp, Ink)) {
                item {
                    VoiceRow("自動（依性別年齡分配）", c.voiceName == null) {
                        t.updateCharacter(c.copy(voiceName = null))
                        t.previewCharacter(c.copy(voiceName = null), displayName)
                    }
                }
                for ((section, allVoices) in EdgeVoiceCatalogue) {
                    val voices = allVoices.filter {
                        isNarrator || !ReaderRules.isReservedNarratorVoice(it.first)
                    }
                    if (voices.isEmpty()) continue
                    item { VoiceSectionHeader(section) }
                    items(voices, key = { it.first }) { (name, label) ->
                        VoiceRow("$label　$name", c.voiceName == name) {
                            t.updateCharacter(c.copy(voiceName = name))
                            t.previewVoice(name)
                        }
                    }
                }
                item {
                    VoiceSectionHeader(
                        if (KokoroTtsBackend.isRealRuntime)
                            "Kokoro 本機（中英·int8 v1.1，${KokoroVoiceCatalog.voices.size} 聲線）"
                        else
                            "Kokoro 本機（此建置未含原生 AAR，點選會顯示錯誤並改播 Google）"
                    )
                }
                items(KokoroVoiceCatalog.pickerOrder, key = { it.voiceName }) { kv ->
                    VoiceRow("${kv.label}　${kv.voiceName}", c.voiceName == kv.voiceName) {
                        t.updateCharacter(c.copy(voiceName = kv.voiceName))
                        t.previewVoice(kv.voiceName)
                    }
                }
                item { VoiceSectionHeader("Google / 系統中文聲音") }
                if (google.isEmpty()) {
                    item { Text("（沒有偵測到系統中文聲音）", Modifier.padding(14.dp), color = Ink, fontSize = 22.sp) }
                } else {
                    items(google, key = { "g:$it" }) { name ->
                        // Cantonese stays manually selectable, labelled 粵語;
                        // it is only excluded from auto-assignment (Ku).
                        val label = if (Regex("(?i)zh[-_]hk|(^|[-_])yue([-_]|$)").containsMatchIn(name))
                            "$name（粵語）" else name
                        VoiceRow(label, c.voiceName == name) {
                            t.updateCharacter(c.copy(voiceName = name))
                            t.previewVoice(name)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VoiceSectionHeader(text: String) {
    Text(text, Modifier.fillMaxWidth().background(Paper).border(1.dp, Ink).padding(12.dp),
        color = Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
}

@Composable
private fun VoiceRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        (if (selected) "● " else "　") + label,
        Modifier.fillMaxWidth().border(1.dp, Ink)
            .clickable(interactionSource = NoSource, indication = null) { onClick() }
            .padding(horizontal = 14.dp, vertical = 14.dp),
        color = Ink, fontSize = 22.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
    )
}

@Composable
private fun VoicesOverlay(vm: ReaderViewModel) {
    val t = vm.tts
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var pickingFor by remember { mutableStateOf<String?>(null) }
    // Listed roles (Ku): narrator + this chapter's named speakers
    // only; passersby are NOT in this list (the bottom TTS bar still
    // shows 未知對話 while it speaks). Heading count and the overview
    // line both reflect exactly this listed set.
    val listedAll = vm.listedChapterCharacters()
    val effectiveMode = vm.item?.let { if (ReaderRules.isEnglishLanguage(it.language)) NarrationMode.PURE else it.narrationMode } ?: NarrationMode.PURE
    val listed = if (effectiveMode==NarrationMode.PURE) listedAll.filter{it.character.name==vm.tts.narrator.name}.ifEmpty{listedAll.take(1)} else listedAll
    // Capture auto-inferred defaults before any edit, for 重設.
    LaunchedEffect(t.currentChapterCharacters.toList()) {
        vm.captureCharacterDefaults(listed.map { it.character })
    }
    OverlayScrim {
        // Pale bg (build 69): pure=single, radio=group, English pure.
        val bgMode = vm.item?.let { if (ReaderRules.isEnglishLanguage(it.language)) NarrationMode.PURE else it.narrationMode } ?: NarrationMode.PURE
        val bgBmp = remember(bgMode) { runCatching {
            val bytes = android.util.Base64.decode(
                if (bgMode == NarrationMode.RADIO) BgImages.radio else BgImages.pure,
                android.util.Base64.DEFAULT)
            android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
        }.getOrNull() }
        if (bgBmp != null) androidx.compose.foundation.Image(bgBmp, null,
            Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
        Column(Modifier.fillMaxSize().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(ReaderRules.currentChapterHeading(listed.size), Modifier.weight(1f), color = Ink, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                EinkButton("Kokoro 測試") {
                    ctx.startActivity(android.content.Intent(ctx, com.example.kokorobench.BenchActivity::class.java))
                }
                Spacer(Modifier.width(8.dp))
                // Close via VM: restores the narration highlight on
                // the current segment (panel open/close loses it).
                EinkButton("完成") { vm.closeVoicesPanel(restartIfSpeaking = true) }
            }
            // Build 68: narration mode toggle at top of 耳機設定,
            // per book; long-press shelf menu removed.
            vm.item?.let { book ->
                val english = ReaderRules.isEnglishLanguage(book.language)
                val effective = if (english) NarrationMode.PURE else book.narrationMode
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
            Text("朗讀方式", color = Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    EinkButton("純朗讀", selected = effective == NarrationMode.PURE) {
                        vm.setNarrationMode(book, NarrationMode.PURE) }
                    EinkButton("廣播劇", selected = effective == NarrationMode.RADIO,
                        enabled = !english) {
                        vm.setNarrationMode(book, NarrationMode.RADIO) }
                }
                if (english) Text("英文書固定純朗讀", color = Ink, fontSize = 22.sp)
            }
            // Overview （總覽）: who appears in this chapter, at a glance.
            Text(
                "此章節出現的角色為：" +
                    listed.joinToString("、") { it.displayName }.ifEmpty { "（尚無）" },
                color = Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(vertical = 6.dp),
            )
            if (t.status.isNotBlank()) Text(t.status, color = Ink, fontSize = 22.sp, modifier = Modifier.padding(vertical = 6.dp))
            Text(t.engineInfo, color = Ink, fontSize = 22.sp, modifier = Modifier.border(1.dp, Ink).padding(10.dp))
            Text("只列目前章節真的說過話的有名角色與說書人；不確定是誰的對話用另一把說書人聲音（繁體曉曉／簡體曉臻），不列入此清單。說書人聲音保留，角色不會用到。以下可手動覆寫。", color = Ink, fontSize = 22.sp)
            Spacer(Modifier.height(8.dp))
            LazyColumn(Modifier.fillMaxSize().border(2.dp, Ink)) {
                items(listed,
                    key = { it.character.name }) { entry ->
                    val c = entry.character
                    Column(Modifier.fillMaxWidth().border(1.dp, Ink).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(entry.displayName + if (c.locked) "　（手動）" else "", color = Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            EinkButton("性別：${c.gender.label}") {
                                val n = Gender.values()[(c.gender.ordinal + 1) % Gender.values().size]
                                t.updateCharacter(c.copy(gender = n))
                            }
                            EinkButton("年齡：${c.age.label}") {
                                val n = Age.values()[(c.age.ordinal + 1) % Age.values().size]
                                t.updateCharacter(c.copy(age = n))
                            }
                            EinkButton("音高 −") { t.updateCharacter(c.copy(pitchMul = (c.pitchMul - 0.1f).coerceAtLeast(0.5f))) }
                            Text("×%.1f".format(c.pitchMul), color = Ink, fontSize = 22.sp)
                            EinkButton("＋") { t.updateCharacter(c.copy(pitchMul = (c.pitchMul + 0.1f).coerceAtMost(1.8f))) }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            EinkButton("聲音：${currentVoiceLabel(vm, c)}") { pickingFor = c.name }
                            EinkButton("試聽") { t.previewCharacter(c, entry.displayName) }
                            EinkButton("重設") { vm.resetCharacter(c) }
                        }
                    }
                }
            }
        }
        pickingFor?.let { name ->
            listed.firstOrNull { it.character.name == name }
                ?.let { entry ->
                    VoicePickerDialog(vm, entry.character, entry.displayName) {
                        pickingFor = null
                    }
                }
        }
    }
}

@Composable
private fun DebugOverlay(vm: ReaderViewModel) {
    OverlayScrim {
        Column(Modifier.fillMaxSize().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Debug 資訊", Modifier.weight(1f), color = Ink, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                EinkButton("關閉") { vm.showDebug = false }
            }
            Spacer(Modifier.height(8.dp))
            // page/total always from live VM state: the JSON snapshot
            // dates from layout() and its page field goes stale after
            // page turns (build 64). openDebug() also re-measures.
            val debugText = vm.debugJson
                ?.replace(Regex("\"page\":\\d+"), "\"page\":" + vm.page)
                ?.replace(Regex("\"total\":\\d+"), "\"total\":" + vm.total)
            Text(
                vm.debugPowerOff + "\n" + (debugText ?: "尚無量測資料（翻一頁或重開章節後再看）"),
                Modifier.weight(1f).fillMaxWidth().border(2.dp, Ink)
                    .verticalScroll(rememberScrollState()).padding(12.dp),
                color = Ink, fontSize = 22.sp, fontFamily = FontFamily.Monospace,
            )
        }
    }
}
