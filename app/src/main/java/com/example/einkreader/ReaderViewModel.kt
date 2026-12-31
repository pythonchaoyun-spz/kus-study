package com.example.einkreader

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.view.KeyEvent
import android.webkit.JavascriptInterface
import android.webkit.WebResourceResponse
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.webkit.WebViewAssetLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONTokener
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.parser.Parser
import java.io.File
import java.util.Locale

/** Prefs flag: the one-time cover-policy pass (no first-illustration cover) has run. */
const val PREF_COVER_POLICY_DONE = "cover_policy_v2_done"

/** Exclusive page-span end meaning "to the end of the chapter text". JS reads the same value. */
const val PAGE_OFFSET_END = Int.MAX_VALUE

/** Sentinel: bookmark has no page index (text pages are identified by offset span alone). */
const val BOOKMARK_NO_PAGE = -1

/** JS -> Kotlin bridge. Methods are invoked on a WebView thread, so everything hops to the main scope. */
class ReaderBridge(private val vm: ReaderViewModel) {
    @JavascriptInterface fun onReady(total: Int) = vm.post { vm.onReady(total) }
    @JavascriptInterface fun onPage(page: Int, total: Int, offset: Int, endOffset: Int, byUser: Boolean) = vm.post { vm.onPage(page, total, offset, endOffset, byUser) }
    @JavascriptInterface fun onEdge(dir: Int) = vm.post { vm.onEdge(dir) }
    @JavascriptInterface fun onTap(x: Float, y: Float) = vm.post { vm.onTap(x, y) }
    @JavascriptInterface fun onLink(href: String, isNote: Boolean) = vm.post { vm.onLink(href, isNote) }
    /** Footnote marker tapped: rect is the marker's CSS-px rect in the reader WebView. */
    @JavascriptInterface fun onFootnote(html: String, x: Float, y: Float, w: Float, h: Float) =
        vm.post { vm.onFootnote(html, x, y, w, h) }
    @JavascriptInterface fun onImage(src: String) = vm.post { vm.onImage(src) }
    /** Long-press on body text: [text] up to 4 CJK chars from the press point, x/y CSS px. */
    @JavascriptInterface fun onDict(text: String, x: Float, y: Float, offset: Int) =
        vm.post { vm.onDict(text, x, y, offset) }
    /** JS long-press menu 從這裡朗讀: exact char offset in Reader.text(). */
    @JavascriptInterface fun onReadFromHere(offset: Int, x: Float, y: Float) =
        vm.post { vm.readFromHereAt(offset) }
    @JavascriptInterface fun onDebug(json: String) = vm.post { vm.onDebug(json) }
}

/** Dictionary popup state; [entry] null + [loading] false = 查無此詞. x/y CSS px. */
data class DictPopup(val query: String, val entry: DictEntry?, val loading: Boolean,
                     val x: Float, val y: Float, val token: Int)

/** Long-press menu shown ONLY while narration mode is on (Ku): choose
 *  從這裡朗讀 or 查詞典. Narration off = long-press goes straight to dict. */
data class LongPressMenu(val text: String, val x: Float, val y: Float, val offset: Int = -1)

class ReaderViewModel(private val app: Application) : AndroidViewModel(app) {
    val store = AppStore(app)
    val repo = EpubRepository(app)
    val cjk = CjkTextProcessor(app)
    val tts = CharacterTtsEngine(app)
    val dict = DictRepository(app)

    var settings by mutableStateOf(ReaderSettings()); private set
    var library by mutableStateOf<List<LibraryItem>>(emptyList()); private set
    var info by mutableStateOf<BookInfo?>(null); private set
    var chapter by mutableIntStateOf(0); private set
    var page by mutableIntStateOf(0); private set
    var total by mutableIntStateOf(1); private set
    /** Text-offset span [pageStartOffset, pageEndOffset) of the page on screen. Compose state, so
     *  anything derived from it (bookmark icon) recomposes on EVERY page turn. Start -1 = no text
     *  on this page (image-only) or chapter not laid out yet. */
    var pageStartOffset by mutableIntStateOf(-1); private set
    var pageEndOffset by mutableIntStateOf(-1); private set
    var pageLoad by mutableStateOf<PageLoad?>(null); private set
    var verticalNow by mutableStateOf(false); private set
    /** Language declared by the CURRENT chapter XHTML (xml:lang/lang),
     *  falling back to the manifest dc:language when the chapter does
     *  not declare one. Drives TTS voice + the TTS-bar language label:
     *  a ja chapter reads in Japanese even if the manifest differs. */
    var chapterLanguage by mutableStateOf(""); private set
    /** Whole-book language (manifest dc:language). English-book rules
     *  (Bookerly + narrator-only) apply to the WHOLE book (Ku), so
     *  they key off this, falling back to chapter language only when
     *  the manifest leaves it blank. */
    fun bookLanguage(): String =
        info?.language?.trim()?.takeIf { it.isNotBlank() } ?: chapterLanguage
    fun isEnglishBook(): Boolean = ReaderRules.isEnglishLanguage(bookLanguage())

    /** 純朗誦 / 廣播劇 of the open book (bookshelf long-press menu,
     *  persisted per book). Effective narrator-only also covers
     *  English books, which never switch character voices. */
    fun narrationMode(): NarrationMode = item?.narrationMode ?: NarrationMode.RADIO
    fun isNarratorOnly(): Boolean =
        ReaderRules.isNarratorOnly(narrationMode(), bookLanguage())
    var footnote by mutableStateOf<FootnoteCard?>(null); private set
    var dictPopup by mutableStateOf<DictPopup?>(null); private set
    var longPressMenu by mutableStateOf<LongPressMenu?>(null); private set
    var imageViewer by mutableStateOf<Bitmap?>(null); private set
    var flash by mutableIntStateOf(0); private set      // 0 none, 1 black, 2 white
    var busy by mutableStateOf(false); private set
    /** Import-time whole-book role determination progress (Ku):
     *  shown on the bookshelf; folder scans queue books one by one
     *  in background so a big folder never blocks the shelf. */
    var roleProgress by mutableStateOf<String?>(null); private set
    var roleFraction by mutableStateOf(0f); private set
    private var roleJob: Job? = null
    private val roleQueue = ArrayDeque<LibraryItem>()
    private val roleQueuedIds = HashSet<String>()
    var message by mutableStateOf<String?>(null)
    /** True for informational messages (e.g. 已匯入 N 本) that auto-dismiss; errors stay. */
    var messageTransient by mutableStateOf(false); private set
    var messageToken by mutableIntStateOf(0); private set
    fun showMessage(text: String, transient: Boolean = false) {
        // Dismissal timer lives in Compose (LaunchedEffect on messageToken):
        // a VM-side delay raced with recomposition and the toast never showed.
        messageTransient = transient
        message = text
        messageToken++
    }
    /** Marker rect (CSS px == dp) for positioning the footnote bubble; null = centred. */
    var footnoteAnchor by mutableStateOf<android.graphics.RectF?>(null); private set

    // ---- character voice defaults (for 重設) -------------------------------
    // First-seen (auto-inferred, unlocked) gender/age per character, captured
    // before the user edits anything in 角色語音. Reset restores these with
    // pitch x1.0 and voice 自動. NOTE: engine updateCharacter() re-locks the
    // character, so a true unlock/re-infer needs an engine resetCharacter();
    // until then reset values are the captured defaults, held as manual.
    private val characterDefaults = HashMap<String, CharacterVoice>()

    fun captureCharacterDefaults(chars: List<CharacterVoice>) {
        for (c in chars) if (!c.locked && c.name !in characterDefaults) characterDefaults[c.name] = c
    }

    fun resetCharacter(c: CharacterVoice) {
        val d = characterDefaults[c.name]
        tts.updateCharacter(
            c.copy(
                gender = d?.gender ?: if (c.name.startsWith("說書人")) Gender.FEMALE else Gender.NEUTRAL,
                age = d?.age ?: Age.ADULT,
                voiceName = null,
                pitchMul = 1f,
            )
        )
    }

    /** Google/system Chinese voice names. Engine voiceNames returns Edge
     *  names while Edge is on, so fall back to the pool list the engine
     *  already publishes in engineInfo. (Engine should expose this directly.) */
    fun googleVoiceNames(): List<String> {
        if (!tts.useEdgeTts) return tts.voiceNames
        val last = tts.engineInfo.substringAfterLast('\n', "")
        if (!last.contains('、')) return emptyList()
        return last.split('、').map { it.trim() }.filter { it.isNotEmpty() }
    }

    /**
     * Actual voice name in effect for [c]: the manual pick if any, else the
     * auto-assigned one. Mirrors CharacterTtsEngine.assignVoices: narrator
     * fixed (Voice 1 local, 曉臻 when Edge healthy), others distinct
     * gender-matched picks hash-offset into the catalogue. Used so
     * 角色語音 shows the real current voice instead of just 「自動」.
     */
    fun currentVoiceName(c: CharacterVoice): String {
        // Whoever is speaking right now: the voice ACTUALLY playing
        // (engine-tracked), never a mirror guess — a mirror once said
        // 曉臻 while a Japanese voice was reading (Ku).
        if (tts.active && c.name == tts.currentSpeaker) {
            tts.actualVoiceName?.let { return it }
        }
        // Manual pick (reserved narrator voices never count for a
        // character), else the fixed assigned voice. No mirror
        // guessing: when the pool was exhausted the old mirror could
        // display 曉臻/Voice 1 for a character.
        ReaderRules.sanitizeCharacterVoice(c).voiceName?.let { return it }
        tts.fixedVoiceName(c)?.let { return it }
        if (c.name == tts.narrator.name) return tts.narratorLocalVoiceName
            ?: if (tts.isChineseLocale) "Voice 1 本機台灣女聲" else "自動"
        return tts.assignedVoiceName(c.name)
            ?.takeIf { !ReaderRules.isReservedNarratorVoice(it) } ?: "自動"
    }

    var showBars by mutableStateOf(false)
    var showToc by mutableStateOf(false)
    var showPageJump by mutableStateOf(false)
    var showSearch by mutableStateOf(false)
    var debugPowerOff by mutableStateOf("")
    var spineChars by mutableStateOf<List<Int>>(emptyList())
    var searchQuery by mutableStateOf("")
    var searchHistory by mutableStateOf<List<String>>(emptyList())
    val bookPercent: Int get() { val tot = spineChars.sum(); if (tot<=0) return 0; val before = spineChars.take(chapter).sum(); val cur = spineChars.getOrElse(chapter){0}; val frac = if (total>0) page.toFloat()/total else 0f; return kotlin.math.round((before + cur*frac) * 100f / tot).toInt().coerceIn(0,100) }
    private val calibratedBooks = HashSet<String>()
    var searchResults by mutableStateOf<List<SearchResult>>(emptyList())
    var searching by mutableStateOf(false); private set
    private var searchCache: Pair<String,List<String>>? = null
    private var searchJob: kotlinx.coroutines.Job? = null
    var showSettings by mutableStateOf(false)
    var showVoices by mutableStateOf(false)
    var debugJson by mutableStateOf<String?>(null); private set
    var showDebug by mutableStateOf(false)
    var showBookmarks by mutableStateOf(false)
    var sortMode by mutableStateOf("recent")
    var showGlobalSettings by mutableStateOf(false)
    var showJumpPage by mutableStateOf(false)
    var footerHeading by mutableStateOf("")
    fun middleEllipsis(t:String,max:Int=24)=if(t.length<=max)t else t.take(max/2)+"…"+t.takeLast(max/2-1)
    fun applySortMode(m:String){sortMode=m;viewModelScope.launch{store.setSortMode(m)}}
    var eyeEnabled by mutableStateOf(true)
    fun reloadTtsFromHere(){ val o=lastOffset; stopTts(); startTts(fromStart=false) }
    /** [normOffset] = first text offset of the bookmarked page. [page] is only set for an image-only
     *  page (no text offset exists); text pages use [BOOKMARK_NO_PAGE]. */
    data class Bookmark(val chapter:Int,val title:String,val preview:String,val normOffset:Int,val date:String="",val percent:Int=0,val page:Int=BOOKMARK_NO_PAGE) {
        /** Exact page identity, no distance heuristics: the bookmarked offset lies inside the page's text span. */
        fun isOn(chapter:Int,page:Int,pageStart:Int,pageEnd:Int):Boolean =
            this.chapter==chapter&&(if(pageStart>=0) normOffset in pageStart until pageEnd else this.page==page)
    }
    var bookmarks by mutableStateOf<List<Bookmark>>(emptyList())
    var todayMinutes by mutableIntStateOf(0)
    var streakDays by mutableIntStateOf(0)
    private val prefs get()=app.getSharedPreferences("reading_stats",0)
    private fun bookmarkKey(bookId: String) = "bm_$bookId"
    private var sessionStart=0L; private var sessionTriggered=false; private var eyeMinutes=0
    /** Oldest -> newest (today last): whether each of the last [STREAK_DISPLAY_DAYS] days reached [DAILY_GOAL_MINUTES]. */
    var recentDaysMet by mutableStateOf<List<Boolean>>(emptyList())
    fun refreshStats(){val today=java.time.LocalDate.now();todayMinutes=prefs.getInt("min_$today",0)
      var d=today;var n=0;while(prefs.getInt("min_$d",0)>=DAILY_GOAL_MINUTES){n++;d=d.minusDays(1)};streakDays=n
      recentDaysMet=(STREAK_DISPLAY_DAYS-1 downTo 0).map{prefs.getInt("min_${today.minusDays(it.toLong())}",0)>=DAILY_GOAL_MINUTES}}
    fun addReadingMinute(){val today=java.time.LocalDate.now().toString();prefs.edit().putInt("min_$today",prefs.getInt("min_$today",0)+1).apply();refreshStats()
      eyeMinutes++;if(eyeMinutes>=20&&eyeEnabled&&!tts.active){eyeMinutes=0;eyeReminder()}}
    fun eyeReminder(){viewModelScope.launch(Dispatchers.Default){runCatching{
      withContext(Dispatchers.Main){showMessage("休息一下，看看遠方",transient=true)
        runCatching{val tts=android.speech.tts.TextToSpeech(app){};tts.language=java.util.Locale.TAIWAN;tts.speak("休息一下，看看遠方",android.speech.tts.TextToSpeech.QUEUE_FLUSH,null,"eye")}}
      val sr=22050; val dur=20; val buf=ShortArray(sr*dur)
      for(i in buf.indices){val t=i.toDouble()/sr; val env=kotlin.math.min(1.0,kotlin.math.min(t,20-t)/2)
        buf[i]=((kotlin.math.sin(2*Math.PI*261.6*t)+kotlin.math.sin(2*Math.PI*329.6*t)+kotlin.math.sin(2*Math.PI*392*t))/3*12000*env).toInt().toShort()}
      val track=android.media.AudioTrack.Builder().setAudioAttributes(android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_MEDIA).build())
        .setAudioFormat(android.media.AudioFormat.Builder().setSampleRate(sr).setEncoding(android.media.AudioFormat.ENCODING_PCM_16BIT).setChannelMask(android.media.AudioFormat.CHANNEL_OUT_MONO).build())
        .setBufferSizeInBytes(buf.size*2).build()
      track.play(); track.write(buf,0,buf.size); track.stop(); track.release()}}}
    private fun encodeBookmarks()=bookmarks.joinToString("\n"){"${it.chapter}\t${it.title}\t${it.preview}\t${it.normOffset}\t${it.date}\t${it.percent}\t${it.page}"}
    fun loadBookmarks(){val id=item?.id?:return;val raw=prefs.getString(bookmarkKey(id),"")?:""
      bookmarks=raw.split("\n").filter{it.isNotBlank()}.mapNotNull{val a=it.split("\t");if(a.size>=4)Bookmark(a[0].toIntOrNull()?:0,a[1],a[2],a[3].toIntOrNull()?:0,a.getOrElse(4){""},a.getOrElse(5){"0"}.toIntOrNull()?:0,a.getOrElse(6){""}.toIntOrNull()?:BOOKMARK_NO_PAGE)else null}}
    fun saveBookmarks(){val id=item?.id?:return;prefs.edit().putString(bookmarkKey(id),encodeBookmarks()).apply()}
    fun addBookmark(){if(item==null)return;val title=info?.toc?.lastOrNull{it.spineIndex<=chapter}?.title?:"第 ${chapter+1} 章"
      val textPage=pageStartOffset>=0
      bookmarks=bookmarks+Bookmark(chapter,title,"第 ${page+1} 頁",lastOffset,java.time.LocalDate.now().toString(),bookPercent,if(textPage)BOOKMARK_NO_PAGE else page)
      saveBookmarks();showMessage("已加書籤",transient=true)}
    /** Opens the bookmarked page: the stored offset is that page's first text offset, so layout lands on the same page. */
    fun jumpBookmark(b:Bookmark){showBookmarks=false;goChapter(b.chapter,Restore(offset=b.normOffset))}
    /** Pure read of Compose state (no I/O, no state writes): solid exactly on a bookmarked page, hollow on every other page. */
    fun isBookmarkedHere():Boolean=bookmarks.any{it.isOn(chapter,page,pageStartOffset,pageEndOffset)}
    fun toggleBookmark(){val here=bookmarks.firstOrNull{it.isOn(chapter,page,pageStartOffset,pageEndOffset)}
      if(here!=null){bookmarks=bookmarks-here;saveBookmarks();showMessage("已移除書籤",transient=true)}else addBookmark()}
    fun deleteBookmark(b:Bookmark){bookmarks=bookmarks-b;saveBookmarks()}

    fun onDebug(json: String) { debugJson = json }

    /** Open debug with a FRESH measurement at the current page.
     *  debugJson otherwise dates from layout() (page 0), so its page
     *  field/probe positions were stale after page turns (build 64). */
    fun openDebug() {
        showDebug = true
        js("try{Bridge.onDebug(window.dbg())}catch(e){}")
    }

    /** Writing direction actually in effect, honouring a just-changed
     *  直排/橫排/自動 setting before the rerender lands (AUTO follows
     *  the book's native direction). */
    fun effectiveVertical(): Boolean = info?.let { isVertical(it) } ?: verticalNow

    val jsCommands = MutableSharedFlow<JsCmd>(extraBufferCapacity = 64)

    private var book: EpubBook? = null
    // Compose state (build 69): narration toggle must recompose
    // VoicesOverlay immediately, not just toast+persist.
    private var itemState by mutableStateOf<LibraryItem?>(null)
    var item: LibraryItem?
        get() = itemState
        private set(v) { itemState = v }
    private var lastOffset = 0
    private var renderJob: Job? = null
    private var token = 0
    private var turnsSinceRefresh = 0
    private var ttsAutoContinue = false
    private var ttsMaxHighlightStart = -1
    private var ttsAllowBackward = false
    // Page floor during TTS: once playback reaches a page, highlight must
    // never pull the reader to an earlier page (Ku: 朗讀翻頁不要回頭).
    // A sentence starting on the previous page but spoken while the reader
    // already shows the next one is clamped to the floor offset, so JS
    // pageOfRect() stays on the current page instead of jumping back.
    private var ttsFloorPage = -1
    private var ttsFloorOffset = -1
    // Last highlight actually sent + token, for resync: after an Edge
    // disconnect/recovery the grey block froze while audio kept going
    // (Ku), so each highlight is re-sent once shortly after, and again
    // on recovery via resyncHighlight(). Re-sending is idempotent in JS.
    private var lastHlStart = -1
    private var lastHlEnd = -1
    private var hlToken = 0
    private var ttsChapterText = ""
    // Long-press during narration pauses playback while the menu is open
    // (Ku); true only if it was actually speaking, so cancel resumes the
    // original segment but a manually-paused session stays paused.
    private var resumeAfterLongPressMenu = false
    /** Character speaking right now, for the live 角色語音 label.
     *  Engine currentSpeaker is Compose state, so the label recomposes
     *  on every speaker change; narrator is the default. Searches the
     *  FULL chapter list (passersby included) so the bottom TTS bar
     *  shows 未知對話 while unknown dialogue is speaking, even though
     *  passersby are not listed in the role panel (Ku). */
    fun currentTtsCharacter(): CharacterVoice =
        tts.currentChapterCharacters.firstOrNull { it.character.name == tts.currentSpeaker }
            ?.character
            ?: tts.characters.firstOrNull { it.name == tts.currentSpeaker }
            ?: if (ReaderRules.isUnknownDialogue(tts.currentSpeaker) ||
                ReaderRules.isPasserby(tts.currentSpeaker))
                CharacterVoice(ReaderRules.UNKNOWN_DIALOGUE_NAME, Gender.FEMALE, Age.ADULT)
               else tts.narrator

    /** Roles listed in the 角色語音 panel (Ku): the narrator plus this
     *  chapter's NAMED speakers only — unknown dialogue is NOT listed.
     *  The engine's currentChapterCharacters is left untouched, so the
     *  bottom TTS bar (currentSpeakerDisplayName/currentTtsCharacter)
     *  shows 未知對話 for unknown dialogue. Heading count and the
     *  overview line both count/name exactly this listed set. */
    fun listedChapterCharacters(): List<ReaderRules.ChapterCharacter> {
        val cur = tts.currentChapterCharacters.filter {
            !ReaderRules.isPasserby(it.character.name) &&
                !ReaderRules.isPasserby(it.displayName) &&
                !ReaderRules.isUnknownDialogue(it.character.name)
        }
        if (cur.isNotEmpty()) return cur
        // First switch to radio before TTS loaded chapter: show
        // narrator + saved cast immediately, not blank.
        val cast = listOf(tts.narrator) + tts.bookCast.filter { it.name != tts.narrator.name }
        return cast.map { ReaderRules.ChapterCharacter(it, it.name) }
    }

    /** User pressed ⏮: permit the next highlight to move backward once. */
    fun allowTtsBackward() { ttsAllowBackward = true }

    private val fontsDir = File(app.filesDir, "fonts").apply { mkdirs() }

    /**
     * Which bundled CJK faces are really inside `assets/fonts/`.
     *
     * The reader ships 思源宋體 (NotoSerifCJKtc-Regular.otf) and 全字庫正楷體 (TW-Kai-98_1.ttf),
     * but CI downloads both and `.gitignore` keeps them out of the repo, so a debug build made
     * straight from a checkout has an empty `assets/fonts/`. [ReaderHtml] must then skip those
     * `@font-face` rules (a dead rule + `font-display:block` = invisible body text) and the settings
     * panel must say so instead of pretending the face is active.
     */
    val bundledFonts: ReaderHtml.BundledFonts by lazy {
        ReaderHtml.bundledFontsFrom(
            runCatching { app.assets.list("fonts")?.toList().orEmpty() }.getOrNull() ?: emptyList()
        )
    }

    /**
     * Load the native UI 楷體 (Wenkai) face for the Compose surfaces.
     *
     * Called from `MainActivity.onCreate` and again whenever the 楷體 slot changes, so the shelf
     * follows the same file the reader WebView is using. Asynchronous and idempotent; falls back to
     * `EinkFonts.Source.PlatformFallback` when the file is not in the APK (see [HomeTypography]).
     */
    fun startHomeFont() {
        // At the library the current settings ARE the library defaults (closeBook re-applies
        // them); while a book is open the shelf must keep following the library-level slot,
        // never one book's private 楷體 override.
        val kai = if (info == null) settings.customKaiFontFile else globalSettings.customKaiFontFile
        HomeTypography.load(app, viewModelScope, kai)
    }

    /** Non-null when a built-in face is absent: shown in the settings panel above the font cards. */
    fun missingFontHint(): String? {
        val f = bundledFonts
        return when {
            f.serif && f.kai -> null
            !f.serif && !f.kai -> "缺少內建字型（assets/fonts/ 為空）：請依 README 執行 CI 的 Fetch fonts 步驟，目前改用系統字型"
            !f.serif -> "缺少內建宋體 NotoSerifCJKtc-Regular.otf：正文改用系統字型"
            else -> "缺少內建楷體 TW-Kai-98_1.ttf：引文／圖說改用系統字型"
        }
    }

    val assetLoader: WebViewAssetLoader = WebViewAssetLoader.Builder()
        .setDomain("appassets.androidplatform.net")
        .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(app))
        .addPathHandler("/userfonts/", WebViewAssetLoader.InternalStoragePathHandler(app, fontsDir))
        .addPathHandler("/epub/") { path ->
            val b = book ?: return@addPathHandler null
            if (path.endsWith(".css", ignoreCase = true)) {
                val css = b.readText(path) ?: return@addPathHandler null
                return@addPathHandler WebResourceResponse("text/css", "utf-8", KaiFontMapper.rewriteCss(css).byteInputStream())
            }
            val s = b.stream(path) ?: return@addPathHandler null
            WebResourceResponse(b.mime(path), null, s)
        }
        .build()

    private var settingsLoaded = false
    /** Library-level defaults (last value saved while no book is open). A book without its own
     *  saved settings starts from these; they are never overwritten by a book's own changes. */
    private var globalSettings = ReaderSettings()
    private val backfillTried = HashSet<String>()

    init {
        // Manual voice picks persist immediately (Ku: 石破天雲夏 /
        // narrator 曉曉 must survive cover-close and reopen).
        tts.onCharacterUpdated = { c -> persistCharacter(c) }
        viewModelScope.launch { store.sortMode.collect{sortMode=it}; store.settings.collect { globalSettings = it; if (!settingsLoaded) { settings = it; settingsLoaded = true; tts.userRate = it.ttsRate } } }
        viewModelScope.launch {
            store.library.collect { items ->
                library = items
                // Alpha: NO title+author cleanup and NO automatic deletion; different editions of one
                // book coexist on purpose (see ImportPolicy). LibraryDedup stays unwired until beta.
                // Bookshelf backfill: old imports have no total chapters
                // / cover yet. Fill once in background, no re-import.
                // Pure-recitation books need no cast; analysis is
                // queued if/when the book is switched to 廣播劇.
                items.filter { !it.rolesReady && it.narrationMode == NarrationMode.RADIO }
                    .forEach { queueRoleAnalysis(it) }
                // One-time cover-policy pass (build 80, no-cover fallback removed): every book is
                // re-checked once so a cached first-illustration cover from the old fallback is dropped.
                val coverPolicyPending = !prefs.getBoolean(PREF_COVER_POLICY_DONE, false)
                val todo = items.filter {
                    (coverPolicyPending || it.totalChapters == 0 || repo.coverFile(it) == null) && it.id !in backfillTried
                }
                if (todo.isNotEmpty()) viewModelScope.launch(Dispatchers.IO) {
                    for (b in todo) {
                        backfillTried.add(b.id)
                        val updated = repo.backfill(b) ?: continue
                        store.updateLibrary { l ->
                            l.map { x -> if (x.id == b.id)
                                x.copy(totalChapters = updated.totalChapters,
                                    coverFile = updated.coverFile) else x }
                        }
                    }
                    if (coverPolicyPending) prefs.edit().putBoolean(PREF_COVER_POLICY_DONE, true).apply()
                }
            }
        }
        // Monotonic TTS paging: highlight offsets only move forward during
        // playback, so a sentence whose rect maps to the previous page can
        // never yank the reader back a page and then forward again (Ku:
        // 朗讀翻頁不要回頭). The ⏮ button explicitly re-arms one backward
        // jump via allowTtsBackward().
        tts.onHighlight = { s, e ->
            if (ttsAllowBackward) {
                // Explicit ⏮: one backward jump, floors reset to there.
                ttsAllowBackward = false
                ttsMaxHighlightStart = s
                ttsFloorPage = -1; ttsFloorOffset = s
                sendHighlight(s, e)
            } else if (e > ttsFloorOffset && e > ttsMaxHighlightStart) {
                // Accept any sentence reaching past the furthest point so
                // far (not only s >= max): after a disconnect the engine
                // may replay/overlap a sentence, and requiring s >= max
                // dropped its highlight, freezing the grey block.
                ttsMaxHighlightStart = maxOf(ttsMaxHighlightStart, s)
                // Clamp a sentence that began on an earlier page to the
                // current page floor: highlight only its on-page part.
                val from = maxOf(s, ttsFloorOffset)
                if (from < e) sendHighlight(from, e)
            }
            // else: entirely before the floor — spoken, but page stays put.
        }
        tts.onFinished = { onTtsFinished() }
    }

    private fun resetTtsPaging() {
        ttsMaxHighlightStart = -1; ttsAllowBackward = false
        ttsFloorPage = -1; ttsFloorOffset = -1
        lastHlStart = -1; lastHlEnd = -1; hlToken++
    }

    private fun sendHighlight(s: Int, e: Int) {
        lastHlStart = s; lastHlEnd = e
        val tk = ++hlToken
        js("Reader.highlight($s,$e)")
        // Resync re-send: if the first JS call landed during a disconnect
        // hiccup / relayout and never painted, this reapplies it. Skipped
        // if a newer sentence already superseded it.
        viewModelScope.launch {
            delay(900)
            if (tk == hlToken && tts.active && tts.speaking && lastHlStart >= 0)
                js("Reader.highlight($lastHlStart,$lastHlEnd)")
        }
    }

    /** Re-apply the current segment's highlight: Edge recovered
     *  (status 已恢復), or the role panel just closed (opening/closing
     *  it loses the grey block while narration continues behind the
     *  full-screen overlay, Ku). Immediate send plus one delayed
     *  re-send, so the highlight is repainted after the overlay is
     *  actually gone; skipped if a newer segment superseded it (that
     *  segment's own highlight + resend covers it) or the panel was
     *  reopened meanwhile (its close resyncs again). Works while
     *  paused-but-active too: the current segment stays highlighted. */
    fun resyncHighlight() {
        if (!tts.active || lastHlStart < 0 || lastHlEnd <= lastHlStart) return
        val s = lastHlStart; val e = lastHlEnd; val tk = hlToken
        js("Reader.highlight($s,$e)")
        viewModelScope.launch {
            delay(400)
            if (tts.active && tk == hlToken && lastHlStart == s &&
                lastHlEnd == e && !showVoices)
                js("Reader.highlight($s,$e)")
        }
    }

    /** Close the 角色語音 panel and restore the narration highlight
     *  on the current segment (Ku). [restartIfSpeaking] preserves the
     *  完成 button's restart (voice edits/preview take effect); the
     *  back-button close keeps its old no-restart behaviour. Resync
     *  runs AFTER any restart: if the restart's highlight is dropped
     *  by the monotonic paging gate, lastHl still holds the current
     *  segment and the resync repaints it. */
    fun closeVoicesPanel(restartIfSpeaking: Boolean) {
        showVoices = false
        if (restartIfSpeaking) tts.restartIfSpeaking()
        resyncHighlight()
    }

    fun post(f: () -> Unit) { viewModelScope.launch { f() } }
    private fun js(script: String, cb: ((String?) -> Unit)? = null) { jsCommands.tryEmit(JsCmd(script, cb)) }

    // ------------------------------------------------------------------ library

    fun importUris(uris: List<Uri>) = viewModelScope.launch {
        busy = true
        var added = 0
        val fresh = ArrayList<LibraryItem>()
        var replaced = 0
        for (u in uris) {
            val key = repo.srcKey(u)
            // Same file name AND same size as an entry we hold = unchanged file: skipped without re-reading it.
            // (A same-name, same-size file with different content would be missed; accepted for alpha.)
            if (library.any { it.srcKey == key }) continue
            val incoming = repo.importUri(u) ?: continue
            when (commitImport(incoming)) {
                is ImportDecision.AddNew -> { fresh.add(incoming); added++ }
                is ImportDecision.Supersede -> replaced++
                is ImportDecision.Blocked -> Unit
            }
        }
        busy = false
        showMessage(
            when {
                added > 0 && replaced > 0 -> "已匯入 $added 本，更新 $replaced 本"
                added > 0 -> "已匯入 $added 本"
                replaced > 0 -> "已更新 $replaced 本（保留進度與設定）"
                else -> "沒有新的 EPUB 可匯入"
            }, transient = true)
        // Whole-book roles at import, background + progress bar.
        fresh.forEach { queueRoleAnalysis(it) }
    }

    /**
     * Applies [ImportPolicy] to the stored library atomically and returns what it decided. On a supersede
     * the replaced entry's files are removed AFTER the new entry is stored, and its bookmarks move to the
     * new id so reading state is not lost.
     */
    private suspend fun commitImport(incoming: LibraryItem): ImportDecision {
        var decision: ImportDecision = ImportDecision.AddNew
        store.updateLibrary { l ->
            val r = ImportPolicy.apply(l, incoming)
            decision = r.decision
            r.library
        }
        val d = decision
        if (d is ImportDecision.Supersede) {
            prefs.getString(bookmarkKey(d.old.id), null)?.let { raw ->
                prefs.edit().putString(bookmarkKey(incoming.id), raw).remove(bookmarkKey(d.old.id)).apply()
            }
            runCatching { repo.delete(d.old) }
        }
        return d
    }

    fun scanFolder(tree: Uri) = viewModelScope.launch {
        busy = true
        val found = repo.scanTree(tree)
        busy = false
        importUris(found)
    }

    /** External VIEW intent (double-tapped epub): import + open
     *  directly. Already in library (same SHA-1 id or source key)
     *  = open the existing copy, reading progress preserved. */
    fun openExternal(uri: Uri) = viewModelScope.launch {
        busy = true
        val current = runCatching { store.library.first() }.getOrDefault(library)
        val key = repo.srcKey(uri)
        current.firstOrNull { it.srcKey == key }?.let {
            busy = false; openBook(it); return@launch
        }
        val imported = repo.importUri(uri)
        if (imported == null) {
            busy = false; showMessage("無法開啟這個 EPUB"); return@launch
        }
        val decision = commitImport(imported)
        val stored = runCatching { store.library.first() }.getOrDefault(library)
            .firstOrNull { it.id == imported.id } ?: imported
        busy = false
        if (decision is ImportDecision.AddNew) queueRoleAnalysis(stored)
        openBook(stored)
    }

    // ---- whole-book roles ------------------------------------------------

    private fun encodeRoles(cast: List<CharacterVoice>): String = JSONArray().apply {
        // Named roles only; passersby are per-chapter 路人1、2、3 and
        // are never persisted whole-book.
        cast.filter { !ReaderRules.isPasserby(it.name) }
            .map { ReaderRules.sanitizeCharacterVoice(it) }
            .forEach { c -> put(org.json.JSONObject().apply {
            put("n", c.name); put("g", c.gender.name); put("a", c.age.name)
            put("v", c.voiceName ?: org.json.JSONObject.NULL)
            put("p", c.pitchMul.toDouble()); put("l", c.locked)
        }) }
    }.toString()

    private fun decodeRoles(json: String): List<CharacterVoice> = runCatching {
        val a = JSONArray(json)
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            CharacterVoice(
                name = o.getString("n"),
                gender = runCatching { Gender.valueOf(o.optString("g")) }.getOrDefault(Gender.NEUTRAL),
                age = runCatching { Age.valueOf(o.optString("a")) }.getOrDefault(Age.ADULT),
                voiceName = if (o.isNull("v")) null else o.optString("v").ifBlank { null },
                pitchMul = o.optDouble("p", 1.0).toFloat(),
                locked = o.optBoolean("l"),
            )
        }.filter { !ReaderRules.isPasserby(it.name) }
            .map { ReaderRules.sanitizeCharacterVoice(it) }
    }.getOrDefault(emptyList())

    /** Write one manual character edit into the open book's
     *  rolesJson right away (narrator included). */
    private fun persistCharacter(c: CharacterVoice) {
        val bookItem = item ?: return
        val merged = ReaderRules.mergeManualCharacter(
            decodeRoles(bookItem.rolesJson), c)
        val json = encodeRoles(merged)
        item = bookItem.copy(rolesJson = json)
        viewModelScope.launch {
            store.updateLibrary { l -> l.map { x ->
                if (x.id == bookItem.id) x.copy(rolesJson = json) else x } }
        }
    }

    /** Queue background whole-book role analysis. One book at a
     *  time (folder may hold many); progress bar on the bookshelf. */
    fun queueRoleAnalysis(item: LibraryItem) {
        if (item.rolesReady || item.id in roleQueuedIds) return
        // 純朗誦： no character cast needed. Leave rolesReady false
        // so switching back to 廣播劇 queues the analysis then.
        if (item.narrationMode == NarrationMode.PURE &&
            !ReaderRules.isEnglishLanguage(item.language)) return
        // English book: narrator only, no character roles at all (Ku).
        // Mark ready with an empty cast so it is never re-analysed.
        // (Language is read when the book opens; see openBook.)
        if (ReaderRules.isEnglishLanguage(item.language)) {
            viewModelScope.launch {
                store.updateLibrary { l -> l.map { x ->
                    if (x.id == item.id) x.copy(rolesJson = "[]", rolesReady = true) else x } }
                if (this@ReaderViewModel.item?.id == item.id) tts.setBookCast(item.id, emptyList())
            }
            return
        }
        roleQueuedIds.add(item.id); roleQueue.addLast(item)
        if (roleJob?.isActive == true) return
        roleJob = viewModelScope.launch(Dispatchers.Default) {
            while (roleQueue.isNotEmpty()) {
                val bookItem = roleQueue.removeFirst()
                roleQueuedIds.remove(bookItem.id)
                // Switched to 純朗誦 while queued: no cast needed.
                // (Checked against the live library, not the stale
                // queued snapshot.)
                val liveMode = withContext(Dispatchers.Main) {
                    library.firstOrNull { it.id == bookItem.id }?.narrationMode
                }
                if (liveMode == NarrationMode.PURE &&
                    !ReaderRules.isEnglishLanguage(bookItem.language)) continue
                if (tts.speaking) { delay(3000) }   // never disturb playback
                withContext(Dispatchers.Main) {
                    roleProgress = "判斷角色中：《${bookItem.title}》"; roleFraction = 0f
                }
                val text = repo.bookText(bookItem) { done, total ->
                    viewModelScope.launch(Dispatchers.Main) {
                        roleFraction = if (total > 0) done.toFloat() / total else 0f
                        roleProgress = "判斷角色中：《${bookItem.title}》 $done/$total 章"
                    }
                }
                if (text != null) {
                    while (tts.speaking) delay(2000)
                    val analysed = runCatching { tts.analyzeRoles(text) }.getOrDefault(emptyList())
                    val existing = library.firstOrNull { it.id == bookItem.id }
                        ?.let { decodeRoles(it.rolesJson) }.orEmpty()
                    val cast = ReaderRules.preserveLockedCharacters(analysed, existing)
                    val json = encodeRoles(cast)
                    store.updateLibrary { l -> l.map { x ->
                        if (x.id == bookItem.id) x.copy(rolesJson = json, rolesReady = true) else x } }
                    withContext(Dispatchers.Main) {
                        if (item?.id == bookItem.id) tts.setBookCast(bookItem.id, cast)
                    }
                }
            }
            withContext(Dispatchers.Main) { roleProgress = null; roleFraction = 0f }
        }
    }

    /** Bookshelf long-press: set this book's 純朗誦 / 廣播劇 mode.
     *  Persisted on the library item. Switching to 廣播劇 queues
     *  whole-book role analysis if the cast was never determined
     *  (e.g. the book was pure since import); switching to 純朗誦
     *  keeps the saved cast so switching back is instant. */
    fun setNarrationMode(book: LibraryItem, mode: NarrationMode) {
        if (book.narrationMode == mode) return
        val updated = book.copy(narrationMode = mode)
        if (item?.id == book.id) item = item?.copy(narrationMode = mode)
        viewModelScope.launch {
            store.updateLibrary { l -> l.map { x ->
                if (x.id == book.id) x.copy(narrationMode = mode) else x } }
        }
        showMessage("《${book.title}》：${ReaderRules.narrationModeLabel(mode)}",
            transient = true)
        if (mode == NarrationMode.RADIO) queueRoleAnalysis(updated)
    }

    fun removeBook(it: LibraryItem) = viewModelScope.launch {
        repo.delete(it)
        store.updateLibrary { l -> l.filter { x -> x.id != it.id } }
    }

    fun openBook(it: LibraryItem) = viewModelScope.launch {
        runCatching { it.coverFile?.let { cf -> val src = java.io.File(repo.coversDir, cf); if (src.exists()) {
            val values = android.content.ContentValues().apply {
                put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, "power-off-cover.png")
                put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, "Pictures/EinkReader") }
            app.contentResolver.delete(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, android.provider.MediaStore.Images.Media.DISPLAY_NAME + "=?", arrayOf("power-off-cover.png"))
            val uri = app.contentResolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            var wrote=false; if (uri != null) { val os=app.contentResolver.openOutputStream(uri); if(os!=null){ os.use { out -> src.inputStream().use { inp -> inp.copyTo(out) } }; wrote=true } }
            debugPowerOff = if (uri != null && wrote) "Pictures/EinkReader/power-off-cover.png uri=$uri" else "power-off write failed: uri null" } } }
            .onFailure { debugPowerOff = "power-off write failed: ${it.message}" }
        busy = true
        runCatching { repo.open(it) }.onSuccess { b ->
            book?.close()
            book = b; item = it
            // Per-book settings (direction, 繁簡, native CSS, split ...) load on EVERY open. A book
            // with none saved starts from the global defaults -- it must not inherit whatever the
            // previously opened book left in memory (build 79: 金庸傳 horizontal leaked to 俠客行).
            val savedJson = runCatching { store.library.first() }.getOrDefault(library)
                .firstOrNull { x -> x.id == it.id }?.settingsJson ?: it.settingsJson
            settings = savedJson.takeIf { j -> j.isNotEmpty() }?.let { j -> store.decodeSettingsPublic(j) } ?: globalSettings
            tts.userRate = settings.ttsRate
            loadBookmarks()
            info = b.info
            // Bookshelf: last-opened book sits centred on the first row.
            val now = System.currentTimeMillis()
            item = it.copy(lastOpenedAt = now,
                totalChapters = b.info.spine.size)
            viewModelScope.launch {
                store.updateLibrary { l -> l.map { x -> if (x.id == it.id)
                    x.copy(lastOpenedAt = now, totalChapters = b.info.spine.size) else x } }
            }
            showBars = false
            searchBook("的", warm=true)
            // Whole-book cast: reuse persisted roles verbatim (fixed
            // voices every chapter); analyse in background if absent.
            val cast = decodeRoles(it.rolesJson)
            when {
                // English book: narrator only; install empty cast.
                ReaderRules.isEnglishLanguage(b.info.language) -> {
                    tts.setBookCast(it.id, emptyList())
                    if (!it.rolesReady) queueRoleAnalysis(
                        it.copy(language = b.info.language))
                }
                cast.isNotEmpty() || it.rolesReady -> tts.setBookCast(it.id, cast)
                // 純朗誦 needs no cast; do not analyse until the
                // book is switched to 廣播劇 on the bookshelf.
                it.narrationMode == NarrationMode.PURE -> Unit
                else -> queueRoleAnalysis(it)
            }
            // Calibration is fully automatic (Ku): no button. Persisted
            // per book id (build 64): a book calibrated in an earlier
            // app session must not recalibrate or re-toast on reopen.
            // Books already opened before build 64 (lastOpenedAt set)
            // are seeded as calibrated: they ran it under the old
            // in-memory cache, and Ku does not want the toast again.
            if (canRecalibrateRoles() && calibratedBooks.add(it.id)) {
                val bookId = it.id; val openedBefore = it.lastOpenedAt > 0
                viewModelScope.launch {
                    when {
                        bookId in store.calibratedBookIds() -> Unit
                        openedBefore -> store.markCalibrated(bookId)
                        else -> recalibrateRolesFromInternet()
                    }
                }
            }
            // Warm the dictionary in background so first long-press is instant.
            viewModelScope.launch(Dispatchers.IO) { dict.preload() }
            viewModelScope.launch(Dispatchers.Default) { spineChars = b.info.spine.map { p -> org.jsoup.Jsoup.parse(b.readText(p) ?: "").text().length } }
            goChapter(it.chapter.coerceIn(0, (b.info.spine.size - 1).coerceAtLeast(0)), Restore(offset = it.offset))
        }.onFailure { message = "無法開啟：${it.message}" }
        busy = false
    }

    fun closeBook() {
        stopTts()
        saveProgress()
        renderJob?.cancel()
        pageLoad = null; footnote = null; imageViewer = null; dictPopup = null; longPressMenu = null
        showToc = false; showSettings = false; showVoices = false
        info = null
        book?.close(); book = null; item = null
        // Back at the library: edits there target the global defaults again, never the closed book.
        settings = globalSettings
        startHomeFont() // and the shelf font follows the library-level 楷體 slot again
        bookmarks = emptyList()
    }

    fun onBack() {
        when {
            showDebug -> showDebug = false
            imageViewer != null -> imageViewer = null
            longPressMenu != null -> dismissLongPressMenu()
            dictPopup != null -> dictPopup = null
            footnote != null -> footnote = null
            showVoices -> closeVoicesPanel(restartIfSpeaking = false)
            showSettings -> showSettings = false
            showToc -> showToc = false
            showBars -> showBars = false
            else -> closeBook()
        }
    }

    fun onAppStop() = saveProgress()

    private fun saveProgress() {
        val it = item ?: return
        val c = chapter; val o = lastOffset
        viewModelScope.launch {
            store.updateLibrary { l -> l.map { x -> if (x.id == it.id) x.copy(chapter = c, offset = o) else x } }
        }
    }

    // ------------------------------------------------------------------ rendering

    private fun isVertical(inf: BookInfo) = when (settings.writingMode) {
        WritingModePref.VERTICAL -> true
        WritingModePref.HORIZONTAL -> false
        WritingModePref.AUTO -> inf.prefersVertical
    }

    fun searchBook(q: String, warm: Boolean=false) { if(!warm) searchQuery=q; if(q.isNotBlank()) searchHistory=(listOf(q)+searchHistory.filter{it!=q}).take(100)
        val inf = info ?: return; val b = book ?: return
        if (q.isBlank()) { searchResults = emptyList(); searching = false; return }
        searching = true
        searchJob?.cancel(); searchJob = viewModelScope.launch(Dispatchers.Default) {
            // Chapter texts once (document-order, JS nodes rule).
            val texts = searchCache?.takeIf{it.first==inf.title}?.second ?: inf.spine.map { path ->
                val raw = b.readText(path) ?: return@map ""
                val doc0 = org.jsoup.Jsoup.parse(raw, "", org.jsoup.parser.Parser.xmlParser())
                val processed = cjk.process(doc0, isVertical(inf), settings.chineseMode, settings.useBookCss)
                val frag = org.jsoup.Jsoup.parseBodyFragment(processed.bodyHtml)
                frag.select("script, style, [role=doc-footnotes], [role=doc-endnotes], [role=doc-footnote]").remove()
                frag.allElements.filter { el ->
                    val cls = (el.className() + " " + el.id()).lowercase()
                    el.normalName() in setOf("section","aside","div","ol","ul") &&
                        (cls.contains("footnote") || cls.contains("endnote"))
                }.forEach { it.remove() }
                val sb = StringBuilder()
                org.jsoup.select.NodeTraversor.traverse(object : org.jsoup.select.NodeVisitor {
                    override fun head(node: org.jsoup.nodes.Node, depth: Int) {
                        if (node is org.jsoup.nodes.TextNode) sb.append(node.wholeText)
                    }
                    override fun tail(node: org.jsoup.nodes.Node, depth: Int) {}
                }, frag.body())
                sb.toString()
            }
            // Ku spec: exact input first (乾隆 only 乾隆); only if
            // no exact hit in the whole book, convert both keyword
            // and text to Simplified and search again (两个小傢伙
            // finds 兩個小傢伙). Conversion 1-1, pos maps back.
            searchCache = inf.title to texts
            fun collect(simplified: Boolean): List<SearchResult> {
                val out = mutableListOf<SearchResult>()
                val needle = if (simplified)
                    runCatching { cjk.convertText(q, ChineseMode.SIMPLIFIED) }.getOrDefault(q) else q
                texts.forEachIndexed { idx, text ->
                    val hay = if (simplified)
                        runCatching { cjk.convertText(text, ChineseMode.SIMPLIFIED) }.getOrDefault(text) else text
                    var pos = hay.indexOf(needle)
                    while (pos >= 0 && out.size < 100) {
                        val title = inf.toc.lastOrNull { it.spineIndex <= idx }?.title ?: "第 ${idx+1} 章"
                        val normOff = text.substring(0, pos).count { !(it.isWhitespace() || it == '\u00A0' || it == '\uFEFF') }
                        out += SearchResult(idx, title,
                            text.substring(pos, minOf(text.length, pos + needle.length + 50)), needle.length, normOff)
                        pos = hay.indexOf(needle, pos + needle.length.coerceAtLeast(1))
                    }
                }
                return out
            }
            val exact = collect(false)
            val out = if (exact.isNotEmpty()) exact else collect(true)
            withContext(Dispatchers.Main) { if(!warm) searchResults = out; searching = false }
        }
    }

    /** Clear the search box/results; history is kept (build 64). */
    fun clearSearch() { searchQuery = ""; searchResults = emptyList(); searching = false }

    fun goChapter(i: Int, restore: Restore = Restore()) {
        val inf = info ?: return
        if (i !in inf.spine.indices) return
        resetTtsPaging()
        chapter = i
        pageStartOffset = -1; pageEndOffset = -1  // new chapter not laid out yet: nothing is bookmarked until JS reports the page
        resumeAfterLongPressMenu = false
        footnote = null; dictPopup = null; longPressMenu = null
        renderJob?.cancel()
        renderJob = viewModelScope.launch {
            val load = withContext(Dispatchers.Default) { buildPage(i, restore) } ?: return@launch
            verticalNow = load.vertical
            chapterLanguage = load.language
            pageLoad = load
        }
    }

    private fun buildPage(i: Int, r: Restore): PageLoad? {
        val b = book ?: return null
        val inf = info ?: return null
        val s = settings
        val path = inf.spine[i]
        val raw = b.readText(path) ?: "<html><body><p>（找不到章節檔案 $path）</p></body></html>"
        val doc = Jsoup.parse(raw, "", Parser.xmlParser())
        // Chapter XHTML language wins over the manifest: <html xml:lang>
        // / lang, then <body> lang. Blank = fall back to dc:language.
        val chapterLang = listOf("html", "body").firstNotNullOfOrNull { tag ->
            doc.selectFirst(tag)?.let { el ->
                el.attr("xml:lang").ifBlank { el.attr("lang") }
            }?.trim()?.takeIf { it.isNotBlank() }
        } ?: inf.language
        doc.outputSettings().syntax(Document.OutputSettings.Syntax.html).prettyPrint(false)
        val vertical = isVertical(inf)
        footerHeading = doc.selectFirst("h1,h2,h3")?.text()?.trim().orEmpty()
        val processed = cjk.process(doc, vertical, s.chineseMode, s.useBookCss)
        // Custom CSS import removed in build 64 (Ku not using it):
        // no applying path remains, so no hidden state can take effect.
        val html = ReaderHtml.build(processed, s, vertical, r, inf.language, bundledFonts)
        val dir = path.substringBeforeLast('/', "")
        val base = ReaderHtml.ORIGIN + "/epub/" + if (dir.isEmpty()) "" else "$dir/"
        return PageLoad(html, base, ++token, vertical, chapterLang)
    }

    private fun rerender() { goChapter(chapter, Restore(offset = lastOffset)) }

    // ------------------------------------------------------------------ callbacks from JS

    fun onReady(totalPages: Int) {
        total = totalPages
        if (ttsAutoContinue) { ttsAutoContinue = false; startTts(fromStart = true) }
    }

    fun onPage(p: Int, t: Int, offset: Int, endOffset: Int, byUser: Boolean) {
        if(byUser&&!sessionTriggered){sessionTriggered=true;addReadingMinute()}
        // Narration page boundary: offline-locked local voices may
        // hand back to Edge from this new page if network returned
        // (Ku: finish the current page first, never interrupt).
        if (tts.active && tts.speaking && p > page) tts.notifyPageBoundary()
        if (tts.active && tts.speaking && !ttsAllowBackward) {
            if (p > ttsFloorPage) {
                ttsFloorPage = p
                if (!byUser) ttsFloorOffset = maxOf(ttsFloorOffset, offset)
            } else if (p < ttsFloorPage) {
                // Something (highlight rect, relayout) pulled us back:
                // return to the floor page; playback never goes backward.
                js("Reader.turn(${ttsFloorPage - p})")
                return
            }
        }
        page = p; total = t
        pageStartOffset = offset; pageEndOffset = endOffset
        // offset -1 = image-only page with no text (JS firstOffsetOnPage):
        // keep the last text offset for rerender/progress instead of
        // overwriting it with a value that would jump to chapter start.
        if (offset >= 0) lastOffset = offset
        if (byUser) {
            footnote = null; dictPopup = null
            val n = settings.fullRefreshEvery
            if (n > 0 && ++turnsSinceRefresh >= n) { turnsSinceRefresh = 0; fullRefresh() }
        }
        saveProgress()
    }

    fun onEdge(dir: Int) {
        val inf = info ?: return
        if (dir > 0 && chapter < inf.spine.lastIndex) goChapter(chapter + 1)
        else if (dir < 0 && chapter > 0) goChapter(chapter - 1, Restore(atEnd = true))
    }

    /** Tap zones: horizontal-tb = left prev / right next; vertical-rl is mirrored (reading runs right -> left). */
    fun onTap(x: Float, @Suppress("UNUSED_PARAMETER") y: Float) {
        // Tap anywhere else clears the selection highlight (Ku;
        // already worked via the old timer, now explicit).
        clearSelectionHighlight()
        // Settings panel is modeless (Ku): a tap outside closes it
        // and must NOT be misread as a page turn.
        if (ReaderRules.settingsTapAction(showSettings) ==
            ReaderRules.SettingsTapAction.CLOSE_WITHOUT_PAGE_TURN) {
            showSettings = false; return
        }
        if (longPressMenu != null) { dismissLongPressMenu(); return }
        if (dictPopup != null) { dictPopup = null; return }
        if (footnote != null) { footnote = null; return }
        if (showBars) { showBars = false; return }
        val z = settings.tapZonePercent / 100f
        when {
            x < z -> turn(if (verticalNow) 1 else -1)
            x > 1f - z -> turn(if (verticalNow) -1 else 1)
            else -> showBars = true
        }
    }

    fun turn(dir: Int) { footnote=null; footnoteAnchor=null; js("Reader.turn($dir)") }

    /** Swipe page turn: vertical-rl swipe RIGHT = next, LEFT = previous
     *  (Ku corrected); horizontal swipe LEFT = next, RIGHT = previous. */
    fun onSwipe(right: Boolean) {
        if (footnote != null || dictPopup != null || longPressMenu != null || imageViewer != null || showToc || showSettings || showVoices || showDebug) return
        val next = if (verticalNow) right else !right
        turn(if (next) 1 else -1)
    }

    fun onHardwareKey(code: Int): Boolean {
        if (info == null || showToc || showSettings || showVoices) return false
        return when (code) {
            KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_PAGE_DOWN -> { turn(1); true }
            KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_PAGE_UP -> { turn(-1); true }
            else -> false
        }
    }

    fun isPageKey(code: Int) = info != null && code in setOf(
        KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_PAGE_DOWN, KeyEvent.KEYCODE_PAGE_UP)

    fun onLink(href: String, isNote: Boolean, anchor: android.graphics.RectF? = null) {
        val inf = info ?: return; val b = book ?: return
        if (href.startsWith("http", true) || href.startsWith("mailto:", true)) return
        val cur = inf.spine[chapter]
        val target = if (href.startsWith("#")) cur else resolvePath(cur.substringBeforeLast('/', ""), href)
        val frag = href.substringAfter('#', "").ifEmpty { null }
        val idx = inf.spine.indexOf(target)
        viewModelScope.launch {
            if (isNote) {
                val raw = withContext(Dispatchers.Default) { b.footnoteHtml(target, frag) }
                if (raw != null) {
                    val html = withContext(Dispatchers.Default) { cjk.processFragment(raw.first, verticalNow, settings.chineseMode) }
                    footnoteAnchor = anchor
                    val (font, family) = footnoteFont(raw.second)
                    footnote = FootnoteCard(footnoteText(html), verticalNow, ++token, font, family)
                    return@launch
                }
            }
            if (idx >= 0) goChapter(idx, Restore(anchor = frag))
        }
    }

    fun dismissFootnote() { footnote = null; footnoteAnchor = null }

    /**
     * Bridge.onFootnote: [html] is either the footnote fragment itself or, if it
     * contains no markup, the note href to resolve like onLink. Rect is CSS px.
     */
    fun onFootnote(html: String, x: Float, y: Float, w: Float, h: Float) {
        val anchor = android.graphics.RectF(x, y, x + w, y + h)
        if (!html.contains('<')) { onLink(html, true, anchor); return }
        viewModelScope.launch {
            val specified = Regex("font-family\\s*:\\s*([^;}\"]+)", RegexOption.IGNORE_CASE)
                .find(html)?.groupValues?.get(1)?.trim()
            val frag = withContext(Dispatchers.Default) { cjk.processFragment(html, verticalNow, settings.chineseMode) }
            footnoteAnchor = anchor
            val (font, family) = footnoteFont(specified)
            footnote = FootnoteCard(footnoteText(frag), verticalNow, ++token, font, family)
        }
    }

    /**
     * Footnote plain text for the native bubble: number + explanation only,
     * no 「註釋」 title. (FootnoteCard.html now carries this plain text; the
     * bubble is rendered natively, no WebView measurement.)
     */
    /** Footnote font rule (build 65, Ku): no font specified in the
     *  epub CSS -> serif 宋體 slot. Explicit cursive/楷 -> 楷體 slot.
     *  Any other specified family is respected (generic sans/mono map
     *  to system faces, named families pass through). The old
     *  芫荽體-for-footnotes design is overturned. */
    private fun footnoteFont(specified: String?): Pair<FootnoteFont, String?> {
        val v = specified?.trim()?.trimEnd(';')?.trim().orEmpty()
        if (v.isEmpty()) return FootnoteFont.SERIF to null
        val first = v.split(',').first().trim().trim('"', '\'')
        val low = first.lowercase()
        return when {
            KaiFontMapper.isKai(first) -> FootnoteFont.KAI to null
            low == "serif" || "song" in low || "宋" in first || "明體" in first ->
                FootnoteFont.SERIF to null
            low == "sans-serif" || "hei" in low || "黑" in first -> FootnoteFont.SANS to null
            low == "monospace" || "mono" in low -> FootnoteFont.MONO to null
            else -> FootnoteFont.BOOK to first
        }
    }

    private fun footnoteText(bodyHtml: String): String {
        var t = Jsoup.parse(bodyHtml).text().replace(Regex("\\s+"), " ").trim()
        t = t.removePrefix("註釋").removePrefix("注釋").trimStart(' ', ':', '：')
        return t
    }

    /** Double-tapped illustration: decode it from the epub zip for the zoom viewer. */
    fun onImage(src: String) {
        val b = book ?: return
        val path = src.substringAfter("/epub/", "").substringBefore('#').substringBefore('?')
        if (path.isBlank()) return
        viewModelScope.launch {
            val bmp = withContext(Dispatchers.Default) {
                val bytes = b.readBytes(path) ?: return@withContext null
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                var sample = 1
                while (bounds.outWidth / sample > 4096 || bounds.outHeight / sample > 4096) sample *= 2
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size,
                    BitmapFactory.Options().apply { inSampleSize = sample })
            }
            if (bmp != null) imageViewer = bmp else message = "這張圖無法放大顯示"
        }
    }

    fun dismissImage() { imageViewer = null }

    /** Long-press: narration ON -> small menu （從這裡朗讀 / 查詞典）;
     *  narration OFF -> straight to dictionary, no menu (Ku). */
    fun onDict(text: String, x: Float, y: Float, offset: Int = -1) {
        val q = text.trim()
        if (q.isEmpty()) return
        if (tts.active) {
            footnote = null; dictPopup = null
            // Long-press = pause while choosing (Ku); cancel resumes the
            // original segment, 從這裡朗讀 jumps and resumes there.
            resumeAfterLongPressMenu = tts.speaking
            if (tts.speaking) tts.pause()
            longPressMenu = LongPressMenu(q, x, y, offset); return
        }
        showDict(q, x, y)
    }

    /** Selection highlight lives while the long-press menu is open;
     *  cleared on cancel / dict / read-from-here / tap elsewhere. */
    private fun clearSelectionHighlight() { js("Reader.clearDictHighlight()") }

    /** Cancel (button / tap outside / back): resume original position. */
    fun dismissLongPressMenu() {
        clearSelectionHighlight()
        longPressMenu = null
        if (resumeAfterLongPressMenu) {
            resumeAfterLongPressMenu = false
            if (tts.active && !tts.speaking) { NarrationService.start(app); tts.resume() }
        }
    }

    fun dictFromMenu() {
        val m = longPressMenu ?: return
        clearSelectionHighlight()
        longPressMenu = null
        // Deliberate lookup: stay paused, do not auto-resume under popup.
        resumeAfterLongPressMenu = false
        NarrationService.stop(app)
        showDict(m.text, m.x, m.y)
    }

    /** 從這裡朗讀 at an exact char offset (JS globalOff of the pressed
     *  glyph). Previously only the selected text crossed the bridge and
     *  the occurrence nearest the page start was guessed, which often
     *  landed on the segment already playing, so it looked ignored. */
    fun readFromHereAt(offset: Int) {
        clearSelectionHighlight()
        longPressMenu = null
        dictPopup = null
        resumeAfterLongPressMenu = false
        if (offset < 0) return
        resetTtsPaging()
        tts.active = true
        NarrationService.start(app)
        when (ReaderRules.readFromHereDecision(offset, tts.hasSegments, tts.loadedTextEnd)) {
            ReaderRules.ReadFromHere.JUMP -> tts.startAt(offset)
            // Segments empty/stale or offset beyond the loaded text:
            // reload the chapter text first, then jump. Starting at a
            // stale segment is what made the jump look ignored.
            ReaderRules.ReadFromHere.RELOAD_THEN_JUMP -> reloadChapterTextThenStart(offset)
            ReaderRules.ReadFromHere.INVALID -> Unit
        }
    }

    /** Re-fetch the current chapter text + Kai ranges, reload TTS,
     *  then start narration at [offset] (read-from-here). */
    private fun reloadChapterTextThenStart(offset: Int) {
        js("Reader.text()") { r ->
            val text = runCatching { JSONTokener(r ?: "null").nextValue() as? String }.getOrNull()
            if (text.isNullOrEmpty()) { tts.active = false; NarrationService.stop(app); return@js }
            js("Reader.kaiRanges()") { kr ->
                val kai = runCatching {
                    val inner = JSONTokener(kr ?: "null").nextValue() as? String ?: "[]"
                    val arr = JSONArray(inner)
                    (0 until arr.length()).mapNotNull { i ->
                        val p = arr.optJSONArray(i) ?: return@mapNotNull null
                        val s0 = p.optInt(0, -1); val e0 = p.optInt(1, -1)
                        if (s0 >= 0 && e0 > s0) s0 until e0 else null
                    }
                }.getOrDefault(emptyList())
                if (!tts.active) return@js
                tts.userRate = settings.ttsRate
                ttsChapterText = text
                tts.load(text, ttsLocale(), info?.author.orEmpty(), kai,
                    item?.id.orEmpty(), narratorOnly = isNarratorOnly(),
                    narratorEdgeVoice = narratorEdgeVoice())
                tts.startAt(offset.coerceIn(0, text.length))
            }
        }
    }

    fun readFromHere() {
        clearSelectionHighlight()
        val m = longPressMenu ?: return
        if (m.offset >= 0) { readFromHereAt(m.offset); return }
        longPressMenu = null
        dictPopup = null
        val text = ttsChapterText
        var best = -1; var bestDist = Int.MAX_VALUE; var idx = text.indexOf(m.text)
        while (idx >= 0) {
            val d = kotlin.math.abs(idx - lastOffset)
            if (d < bestDist) { bestDist = d; best = idx }
            idx = text.indexOf(m.text, idx + 1)
        }
        resumeAfterLongPressMenu = false
        resetTtsPaging()
        if (best >= 0) {
            tts.active = true
            NarrationService.start(app)
            when (ReaderRules.readFromHereDecision(best, tts.hasSegments, tts.loadedTextEnd)) {
                ReaderRules.ReadFromHere.JUMP -> tts.startAt(best)
                ReaderRules.ReadFromHere.RELOAD_THEN_JUMP -> reloadChapterTextThenStart(best)
                ReaderRules.ReadFromHere.INVALID -> Unit
            }
            return
        }
        // No stored text / not found: reload chapter text and start there.
        startTts(fromStart = false)
    }

    /** Long-press lookup: show 查詞中… immediately, fill in when loaded. */
    private fun showDict(q: String, x: Float, y: Float) {
        clearSelectionHighlight()
        footnote = null
        val tk = ++token
        dictPopup = DictPopup(q, null, loading = !dict.loaded, x = x, y = y, token = tk)
        viewModelScope.launch {
            val entry = withContext(Dispatchers.IO) { dict.lookup(q) }
            if (dictPopup?.token == tk) dictPopup = DictPopup(q, entry, loading = false, x = x, y = y, token = tk)
        }
    }

    fun dismissDict() { clearSelectionHighlight(); dictPopup = null }

    fun tocTitle(t: String) = cjk.convertText(t, settings.chineseMode)

    // ---- online role recalibration （經典名著） -------------------------
    // Menu item is enabled only for well-known works with online
    // character data; greyed out otherwise (Ku). Sync fetches the
    // zh-Wikipedia article for the title, keeps cast members that
    // match the synced character list (built-in main cast for the
    // classics below + names present in the article), adds missing
    // main characters, and REMOVES non-matching roles (Ku).
    private val classicCast: Map<String, List<String>> = mapOf(
        "紅樓夢" to listOf("賈寶玉","林黛玉","薛寶釵","王熙鳳","賈母","賈政","王夫人","賈璉","史湘雲","妙玉","賈探春","賈迎春","賈惜春","李紈","秦可卿","襲人","晴雯","平兒","鴛鴦","劉姥姥","賈雨村","甄士隱"),
        "西遊記" to listOf("孫悟空","唐僧","唐三藏","豬八戒","沙僧","沙和尚","白龍馬","菩提祖師","如來佛祖","觀音菩薩","玉皇大帝","太上老君","牛魔王","鐵扇公主","紅孩兒","白骨精","女兒國國王"),
        "三國演義" to listOf("劉備","關羽","張飛","諸葛亮","曹操","孫權","周瑜","趙雲","呂布","董卓","袁紹","司馬懿","黃忠","馬超","姜維","龐統","法正","荀彧","魯肅","陸遜","貂蟬","劉禪"),
        "水滸傳" to listOf("宋江","盧俊義","吳用","公孫勝","關勝","林沖","秦明","呼延灼","花榮","柴進","李應","朱仝","魯智深","武松","董平","張清","楊志","徐寧","索超","戴宗","劉唐","李逵","史進","穆弘","雷橫","李俊","阮小二","張橫","阮小五","張順","阮小七","楊雄","石秀","解珍","解寶","燕青","時遷","孫二娘","顧大嫂","扈三娘"),
        "封神演義" to listOf("姜子牙","哪吒","楊戩","李靖","黃飛虎","紂王","妲己","申公豹","聞仲","姬昌","姬發","周武王","土行孫","鄧嬋玉","雷震子","韋護","金吒","木吒","陳仲琳"),
        "射鵰英雄傳" to listOf("郭靖","黃蓉","楊康","穆念慈","洪七公","黃藥師","歐陽鋒","段智興","王重陽","周伯通","丘處機","梅超風","陳玄風","柯鎮惡","朱聰","韓寶駒","南希仁","張阿生","全金發","韓小瑩","歐陽克","完顏洪烈","鐵木真"),
        "神鵰俠侶" to listOf("楊過","小龍女","郭靖","黃蓉","郭芙","郭襄","李莫愁","金輪法王","周伯通","洪七公","歐陽鋒","黃藥師","一燈大師","裘千仞","公孫止","程英","陸無雙","完顏萍","耶律齊"),
        "倚天屠龍記" to listOf("張無忌","趙敏","周芷若","小昭","殷離","張翠山","殷素素","謝遜","張三丰","宋遠橋","俞蓮舟","俞岱巖","張松溪","殷梨亭","莫聲谷","滅絕師太","楊逍","范遙","韋一笑","殷天正","黛綺絲"),
        "天龍八部" to listOf("蕭峰","喬峰","段譽","虛竹","王語嫣","阿朱","阿紫","木婉清","鍾靈","慕容復","鳩摩智","段正淳","刀白鳳","康敏","全冠清","游坦之","天山童姥","李秋水","無崖子","丁春秋"),
        "笑傲江湖" to listOf("令狐沖","任盈盈","岳靈珊","林平之","岳不群","寧中則","任我行","東方不敗","向問天","儀琳","田伯光","左冷禪","莫大","劉正風","曲洋","風清揚","藍鳳凰"),
        "鹿鼎記" to listOf("韋小寶","康熙","鰲拜","陳近南","建寧公主","阿珂","蘇荃","方怡","沐劍屏","曾柔","雙兒","海大富","索額圖","吳三桂","九難","洪安通"),
        "俠客行" to listOf("石破天","石中玉","謝煙客","丁璫","侍劍","白自在","史小翠","貝海石","丁不三","丁不四","梅芳姑","閔柔","石清","耿萬鍾","封萬里","白萬劍","花萬紫"),
        "金庸傳" to listOf("金庸","查良鏞","傅國涌"),
        "聊齋誌異" to listOf("蒲松齡","聶小倩","寧采臣","嬰寧","青鳳","畫皮"),
        "儒林外史" to listOf("范進","周進","王冕","嚴監生","匡超人"),
        "老殘遊記" to listOf("老殘","鐵英"),
        "鏡花緣" to listOf("唐敖","多九公","林之洋","唐小山"),
    )
    private val classicAuthors = listOf("金庸","曹雪芹","羅貫中","施耐庵","吳承恩","蒲松齡","吳敬梓","許仲琳","劉鶚","李汝珍")

    /** True when the open book looks like a classic with online
     *  character data; otherwise the menu item stays greyed out. */
    fun canRecalibrateRoles(): Boolean {
        val inf = info ?: return false
        if (isNarratorOnly()) return false   // 純朗誦 / English: no roles
        return classicCast.keys.any { inf.title.contains(it) } ||
            classicAuthors.any { inf.author.contains(it) }
    }

    var recalibrating by mutableStateOf(false); private set

    fun recalibrateRolesFromInternet() {
        val inf = info ?: return
        val bookItem = item ?: return
        if (!canRecalibrateRoles() || recalibrating) return
        recalibrating = true
        viewModelScope.launch(Dispatchers.IO) {
            val extract = fetchWikipediaExtract(inf.title)
            withContext(Dispatchers.Main) {
                recalibrating = false
                if (extract == null) {
                    Unit
                    return@withContext
                }
                val builtIn = classicCast.entries
                    .firstOrNull { inf.title.contains(it.key) }?.value.orEmpty()
                // Synced list: built-in main cast confirmed present in
                // the article (or all of it if the article is thin),
                // plus current cast names the article mentions.
                val synced = LinkedHashSet<String>()
                builtIn.forEach { n -> if (extract.contains(n) || extract.length < 800) synced.add(n) }
                val current = tts.bookCastFor(bookItem.id)
                    .ifEmpty { decodeRoles(bookItem.rolesJson) }
                    .ifEmpty { tts.characters.filter { it.name != tts.narrator.name } }
                current.forEach { c ->
                    // Passersby are per-chapter now, never synced/kept.
                    if (!ReaderRules.isPasserby(c.name) &&
                        (extract.contains(c.name) || c.name in builtIn))
                        synced.add(c.name)
                }
                if (synced.isEmpty()) {
                    return@withContext
                }
                val kept = current.filter { it.name in synced }
                    .map { ReaderRules.sanitizeCharacterVoice(it) }
                val removed = current.size - kept.size
                val added = synced.filter { n -> current.none { it.name == n } }
                    .map { n -> CharacterVoice(n, Gender.NEUTRAL, Age.ADULT) }
                val newCast = ReaderRules.preserveLockedCharacters(
                    kept + added, decodeRoles(bookItem.rolesJson))
                tts.setBookCast(bookItem.id, newCast)
                val json = encodeRoles(newCast)
                item = bookItem.copy(rolesJson = json, rolesReady = true)
                viewModelScope.launch {
                    store.updateLibrary { l -> l.map { x ->
                        if (x.id == bookItem.id) x.copy(rolesJson = json, rolesReady = true) else x } }
                }
                // Persist only on success: a failed fetch (extract
                // null above) stays unmarked and may retry next open.
                viewModelScope.launch { store.markCalibrated(bookItem.id) }
                showMessage("角色校準完成：保留 ${kept.size} 位、剔除 $removed 位、新增 ${added.size} 位",
                    transient = true)
            }
        }
    }

    /** zh-Wikipedia plain-text extract for [title] (search fallback).
     *  Null on any network/parse failure or missing article. */
    private fun fetchWikipediaExtract(title: String): String? {
        fun get(url: String): String? = runCatching {
            val conn = java.net.URL(url).openConnection() as java.net.HttpURLConnection
            conn.connectTimeout = 8000; conn.readTimeout = 12000
            conn.setRequestProperty("User-Agent", "EinkReader/1.0 (personal epub reader)")
            conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        }.getOrNull()
        fun extractFor(t: String): String? {
            val enc = java.net.URLEncoder.encode(t, "UTF-8")
            val body = get("https://zh.wikipedia.org/w/api.php?action=query&prop=extracts" +
                "&explaintext=1&redirects=1&format=json&titles=$enc") ?: return null
            return runCatching {
                val pages = org.json.JSONObject(body).getJSONObject("query").getJSONObject("pages")
                val key = pages.keys().next()
                if (key == "-1") null
                else pages.getJSONObject(key).optString("extract").takeIf { it.length > 200 }
            }.getOrNull()
        }
        extractFor(title)?.let { return it }
        // Search fallback: first hit for the title.
        val enc = java.net.URLEncoder.encode(title, "UTF-8")
        val body = get("https://zh.wikipedia.org/w/api.php?action=query&list=search" +
            "&format=json&srlimit=1&srsearch=$enc") ?: return null
        val hit = runCatching {
            org.json.JSONObject(body).getJSONObject("query").getJSONArray("search")
                .optJSONObject(0)?.optString("title")
        }.getOrNull() ?: return null
        return extractFor(hit)
    }

    // ------------------------------------------------------------------ settings

    fun updateSettings(rerender: Boolean = true, f: (ReaderSettings) -> ReaderSettings) {
        settings = f(settings)
        viewModelScope.launch { val b=item; if(b!=null){val sj=store.encodeSettingsPublic(settings); store.updateLibrary{lib->lib.map{if(it.id==b.id)it.copy(settingsJson=sj) else it}}} else store.saveSettings(settings) }
        if (rerender && info != null) {
            runCatching { if (tts.active) stopTts(); rerender() }
        }
    }

    fun cycleDirection() {
        val nativeVertical = info?.prefersVertical ?: false
        val next = when (settings.writingMode) {
            WritingModePref.AUTO -> if (nativeVertical) WritingModePref.HORIZONTAL else WritingModePref.VERTICAL
            WritingModePref.VERTICAL -> if (nativeVertical) WritingModePref.AUTO else WritingModePref.HORIZONTAL
            WritingModePref.HORIZONTAL -> if (nativeVertical) WritingModePref.VERTICAL else WritingModePref.AUTO
        }
        updateSettings { it.copy(writingMode = next) }
    }

    fun toggleChineseMode() = updateSettings {
        it.copy(chineseMode = when (it.chineseMode) {
            ChineseMode.ORIGINAL -> ChineseMode.TRADITIONAL
            ChineseMode.TRADITIONAL -> ChineseMode.SIMPLIFIED
            ChineseMode.SIMPLIFIED -> ChineseMode.ORIGINAL
        })
    }.also {
        if (!cjk.converter.available) message = "缺少 OpenCC 字典（assets/opencc/*.txt），請見 README"
    }

    fun fontFamily(name:String?):String? = name?.let{ FontName.family(java.io.File(fontsDir,it)) }
    /** Imported font file, for rendering its family name in its own
     *  face on the settings card (NeoReader style, build 64). */
    fun fontFile(name: String?): java.io.File? =
        name?.let { java.io.File(fontsDir, it).takeIf { f -> f.exists() } }
    fun importFont(uri: Uri, kai: Boolean = false) = viewModelScope.launch(Dispatchers.IO) {
        if (uri.lastPathSegment?.endsWith(".otc", true) == true) {
            withContext(Dispatchers.Main) { showMessage("OTC 是字體合集，請先拆出單套 TTF/OTF 再匯入") }
            return@launch
        }
        val orig = uri.lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.')?.replace(Regex("[^\\p{L}\\p{N}_-]"), "_")?.take(40)?.ifBlank { "font" } ?: "font"
        val name = (if (kai) "kai_" else "custom_") + orig + "." + (uri.lastPathSegment?.substringAfterLast('.', "ttf")?.takeIf { it.length <= 5 } ?: "ttf")
        runCatching {
            fontsDir.listFiles()?.filter { it.name.startsWith(if (kai) "kai_" else "custom_") }?.forEach { it.delete() }
            app.contentResolver.openInputStream(uri)!!.use { i -> File(fontsDir, name).outputStream().use { o -> i.copyTo(o) } }
        }.onSuccess { withContext(Dispatchers.Main) { updateSettings { if (kai) it.copy(customKaiFontFile = name) else it.copy(customFontFile = name) }; startHomeFont() } }
            .onFailure { message = "字體匯入失敗" }
    }

    fun clearFont(kai: Boolean = false) { fontsDir.listFiles()?.filter { it.name.startsWith(if (kai) "kai_" else "custom_") }?.forEach { it.delete() }; updateSettings { if (kai) it.copy(customKaiFontFile = null) else it.copy(customFontFile = null) }; startHomeFont() }


    // ------------------------------------------------------------------ E Ink full refresh

    fun fullRefresh() {
        viewModelScope.launch { flash = 1; delay(140); flash = 2; delay(140); flash = 0 }
    }

    // ------------------------------------------------------------------ TTS

    /** TTS language from the current chapter XHTML, falling back to
     *  the manifest dc:language. Chinese-mode setting only refines
     *  zh/blank books; en/ja chapters are honoured (ja chapter =
     *  Japanese female voice, Ku). */
    private fun ttsLocale(): Locale {
        val lang = chapterLanguage.ifBlank { info?.language.orEmpty() }
            .lowercase().trim()
        return when {
            lang.startsWith("zh-cn") || lang.startsWith("zh-hans") -> Locale.SIMPLIFIED_CHINESE
            lang.startsWith("zh-tw") || lang.startsWith("zh-hk") || lang.startsWith("zh-hant") ->
                Locale.TRADITIONAL_CHINESE
            lang.startsWith("zh") -> when (settings.chineseMode) {
                ChineseMode.SIMPLIFIED -> Locale.SIMPLIFIED_CHINESE
                else -> Locale.TRADITIONAL_CHINESE
            }
            lang.startsWith("ja") -> Locale.JAPAN
            lang.isBlank() -> when (settings.chineseMode) {
                ChineseMode.SIMPLIFIED -> Locale.SIMPLIFIED_CHINESE
                else -> Locale.TRADITIONAL_CHINESE
            }
            else -> Locale.forLanguageTag(lang)
        }
    }

    /** Human label for the TTS bar blank area: current chapter
     *  language, e.g. 「日語（ja）」/「繁體中文（zh-TW）」, so a
     *  mis-tagged epub is visible at a glance (Ku). */
    fun chapterLanguageLabel(): String {
        val lang = chapterLanguage.ifBlank { info?.language.orEmpty() }.trim()
        if (lang.isBlank()) return "語言未標示"
        val name = when {
            lang.startsWith("ja", true) -> "日語"
            lang.startsWith("zh-tw", true) || lang.startsWith("zh-hant", true) ||
                lang.startsWith("zh-hk", true) -> "繁體中文"
            lang.startsWith("zh-cn", true) || lang.startsWith("zh-hans", true) -> "簡體中文"
            lang.startsWith("zh", true) -> "中文"
            lang.startsWith("en", true) -> "英語"
            else -> Locale.forLanguageTag(lang)
                .getDisplayName(Locale.TRADITIONAL_CHINESE).ifBlank { lang }
        }
        return "$name（$lang）"
    }

    /** Narrator Edge voice follows the DISPLAYED script (Ku):
     *  繁體 曉臻 / 簡體 曉曉, switching with the app's 繁/簡 setting;
     *  原文 falls back to the book/chapter language tag. */
    private fun narratorEdgeVoice(): String = ReaderRules.narratorEdgeVoice(
        settings.chineseMode, chapterLanguage.ifBlank { info?.language })

    fun toggleTts() { if (tts.active) stopTts() else startTts(fromStart = false) }

    fun startTts(fromStart: Boolean) {
        if (!tts.ready) { message = tts.status.ifBlank { "TTS 尚未就緒" }; return }
        tts.active = true
        NarrationService.start(app)
        resetTtsPaging()
        showBars = false
        js("Reader.text()") { r ->
            val text = runCatching { JSONTokener(r ?: "null").nextValue() as? String }.getOrNull()
            if (text.isNullOrEmpty()) { tts.active = false; NarrationService.stop(app); return@js }
            // Kai-font (楷體, poetry/quotes) char ranges so TTS slows down there.
            // Reader.kaiRanges() returns a JSON string "[[start,end),...]";
            // any failure (old page, parse error) falls back to empty = normal speed.
            js("Reader.kaiRanges()") { kr ->
                val kai = runCatching {
                    val inner = JSONTokener(kr ?: "null").nextValue() as? String ?: "[]"
                    val arr = JSONArray(inner)
                    (0 until arr.length()).mapNotNull { i ->
                        val p = arr.optJSONArray(i) ?: return@mapNotNull null
                        val s = p.optInt(0, -1); val e = p.optInt(1, -1)
                        if (s >= 0 && e > s) s until e else null
                    }
                }.getOrDefault(emptyList())
                if (!tts.active) return@js
                tts.userRate = settings.ttsRate
                ttsChapterText = text
                tts.load(text, ttsLocale(), info?.author.orEmpty(), kai,
                    item?.id.orEmpty(), narratorOnly = isNarratorOnly(),
                    narratorEdgeVoice = narratorEdgeVoice())
                tts.startAt(if (fromStart) 0 else lastOffset)
            }
        }
    }

    fun stopTts() {
        resumeAfterLongPressMenu = false
        tts.stop(); resetTtsPaging()
        NarrationService.stop(app)
        js("Reader.clearHl()")
    }

    /** TTS bar pause/play: service + wake lock only while speaking. */
    fun pauseTts() { tts.pause(); NarrationService.stop(app) }
    fun resumeTts() { NarrationService.start(app); tts.resume() }
    fun nextTts() { NarrationService.start(app); tts.next() }
    fun prevTts() { NarrationService.start(app); tts.prev() }

    fun setTtsRate(r: Float) {
        tts.userRate = r
        updateSettings(rerender = false) { it.copy(ttsRate = r) }
        tts.restartIfSpeaking()
    }

    private fun onTtsFinished() {
        val inf = info ?: return
        // Cover closed / screen off: finish this chapter then stop, do
        // not auto-continue reading all night (Ku). Awake: next chapter.
        val pm = app.getSystemService(android.content.Context.POWER_SERVICE)
            as android.os.PowerManager
        if (!pm.isInteractive) { stopTts(); return }
        if (chapter < inf.spine.lastIndex) { ttsAutoContinue = true; goChapter(chapter + 1) }
        else stopTts()
    }

    override fun onCleared() {
        NarrationService.stop(app)
        tts.shutdown(); book?.close(); super.onCleared()
    }
}
