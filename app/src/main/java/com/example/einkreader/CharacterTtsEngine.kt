package com.example.einkreader

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaDataSource
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Locale
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.roundToInt

enum class Gender(val label: String) { MALE("男"), FEMALE("女"), NEUTRAL("不明") }
enum class Age(val label: String) { CHILD("兒童"), YOUNG("青年"), ADULT("成年"), ELDERLY("老年") }

data class Segment(val start: Int, val end: Int, val text: String, val speaker: String, val dialogue: Boolean, val kai: Boolean = false,
                   /** 心道/心想： narrator reading softly, never a character voice (Ku). */
                   val soft: Boolean = false)

/** One selectable voice for the picker UI: [name] is the engine voice name
 *  to store in CharacterVoice.voiceName, [label] is display text,
 *  [engine] is "Edge" or "Google", [gender] the voice's gender. */
data class VoiceOption(
    val name: String,
    val label: String,
    val engine: String,
    val gender: Gender,
    val locale: String = "",
)

data class CharacterVoice(
    val name: String,
    val gender: Gender,
    val age: Age,
    val voiceName: String? = null,   // manual override
    val pitchMul: Float = 1f,        // manual override
    val locked: Boolean = false,     // true once the user edited it; auto-inference no longer touches it
)

/**
 * Splits a chapter into narration / dialogue sentences and guesses who is
 * speaking from the surrounding narration. The narrator is FIXED (Ku,
 * 2026-12-15): no author-gender check. Boot-up / fallback voice is the
 * system local Taiwan female voice (BOOX "Voice 1", cmn-tw-x-ctc-local);
 * when Edge is healthy the narrator is 曉臻 (zh-TW-HsiaoChenNeural).
 * Edge failure/timeout falls back to Voice 1 immediately for that segment
 * (never a silent gap) while a background probe watches for recovery and
 * switches back at a segment boundary once Edge answers again.
 * Multi-character roleplay casting is deferred to a later major release;
 * the existing character assignment below is left as-is.
 */
class CharacterTtsEngine(private val ctx: Context) {

    var ready by mutableStateOf(false); private set
    var active by mutableStateOf(false)          // TTS bar visible / session open
    var speaking by mutableStateOf(false); private set
    var userRate by mutableFloatStateOf(1f)
    var status by mutableStateOf("")
    var voiceLine by mutableStateOf("本機聲音"); private set
    // Cached OpenCC converter + cast-name variant table (Ku):
    // building a converter per segment reloads the dictionaries
    // and ANR'd the app in build 54.
    private val nameConverter by lazy { ChineseConverter(ctx) }
    private var variantCache: Pair<Set<String>, Map<String, String>>? = null
    private fun castVariants(names: Collection<String>): Map<String, String> {
        val key = names.toSet()
        variantCache?.let { if (it.first == key) return it.second }
        val map = names.flatMap { n -> listOf(n to n,
            nameConverter.convert(n, ChineseMode.SIMPLIFIED) to n,
            nameConverter.convert(n, ChineseMode.TRADITIONAL) to n) }.toMap()
        variantCache = key to map
        return map
    }
    var engineInfo by mutableStateOf("TTS 引擎：尚未初始化"); private set
    /** Voice 1 (local) is the boot-up/fallback voice: zero network latency,
     *  so playback never stalls waiting on Edge. Edge is prefetched/probed
     *  in the background and only used for a segment whose audio is already
     *  cached, so it can never stall playback either. */
    var useEdgeTts by mutableStateOf(true)   // Edge allowed as background upgrade
    var edgeHealthy by mutableStateOf(false); private set
    val characters = mutableStateListOf<CharacterVoice>()
    /** Roles speaking in the CURRENT chapter only, for the 角色語音
     *  list (Ku): narrator + this chapter's speakers, passersby
     *  renumbered 路人1、2、3 for display. The whole-book cast stays
     *  underneath for fixed voices and is never listed wholesale. */
    val currentChapterCharacters = mutableStateListOf<ReaderRules.ChapterCharacter>()
    private var currentSpeakerNames: List<String> = emptyList()
    /** English book: narrator voice for the whole book (Ku). */
    private var narratorOnly = false
    val hasSegments: Boolean get() = segs.isNotEmpty()
    val loadedTextEnd: Int get() = segs.maxOfOrNull { it.end } ?: 0
    var narrator by mutableStateOf(CharacterVoice("說書人", Gender.FEMALE, Age.ADULT)); private set
    /** System voice name chosen as narrator Voice 1 (for the UI label);
     *  null until the TTS engine has reported its voices. */
    var narratorLocalVoiceName by mutableStateOf<String?>(null); private set
    /** Narrator Edge voice for the DISPLAYED script (Ku): 繁體 曉臻,
     *  簡體 曉曉; set on every load from the app's 繁/簡 setting. */
    var narratorEdgeVoice by mutableStateOf(ReaderRules.NARRATOR_EDGE_VOICE); private set
    /** Actual narrator Edge voice: manual pick wins over script
     *  default (Ku set 曉曉, info box must not say 曉臻). */
    fun actualNarratorEdgeVoice(): String = ReaderRules.actualNarratorEdgeVoice(
        narrator.voiceName, narratorEdgeVoice)
    fun unknownDialogueVoice(): String = ReaderRules.unknownDialogueEdgeVoice(
        narratorEdgeVoice, narrator.voiceName)
    /** Persist a manual character edit immediately (ViewModel
     *  writes rolesJson). Without this, manual picks lived only
     *  in memory and vanished on cover-close/reopen (Ku). */
    var onCharacterUpdated: ((CharacterVoice) -> Unit)? = null
    private var loadedText: String = ""
    /** Voice ACTUALLY playing right now (Edge name or system voice
     *  name), tracked at playback so the UI label can never claim
     *  曉臻/Voice 1 while another (e.g. Japanese) voice is speaking. */
    var actualVoiceName by mutableStateOf<String?>(null); private set
    /** True when the current chapter language is Chinese; Edge 曉臻
     *  and Voice 1 only apply then. ja/en chapters stay on the local
     *  voice for that language (ja = Japanese female, Ku). */
    var isChineseLocale by mutableStateOf(true); private set
    /** Auto-assigned system voice for a character in the CURRENT
     *  chapter language (en/ja/zh pool), for the UI label mirror. */
    fun assignedVoiceName(characterName: String): String? = assignedGoogle[characterName]

    /** The character's ONE fixed primary voice (manual pick wins;
     *  narrator = 曉臻 on Edge / Voice 1 local, reserved, nobody else
     *  is auto-assigned either). UI label uses this, not a mirror. */
    fun fixedVoiceName(c: CharacterVoice): String? {
        ReaderRules.sanitizeCharacterVoice(c).voiceName?.let { return it }
        // Narrator label is 曉臻/曉曉 (Ku: she HEARS 曉臻 but the row
        // said Voice 1). Voice 1 is only the offline fallback, so
        // while Edge is allowed the fixed voice shown is the Edge
        // narrator for the displayed script, healthy or probing.
        if (c.name == narrator.name) return if (useEdgeTts && isChineseLocale)
            actualNarratorEdgeVoice() else narratorLocalVoiceName
        if (ReaderRules.isUnknownDialogue(c.name))
            return unknownDialogueVoice()
        return when (assignedEngine[c.name]) {
            "Edge" -> assignedEdge[c.name]
            "Google" -> assignedGoogle[c.name]
            else -> assignedEdge[c.name] ?: assignedGoogle[c.name]
        }
    }

    /** Name of whoever is speaking right now (narrator by default); UI label binds to this. */
    var currentSpeaker by mutableStateOf("說書人"); private set
    /** Display name for the current speaker (passersby show their
     *  current-chapter 路人1/2/3 label, never a legacy whole-book one). */
    fun currentSpeakerDisplayName(): String =
        currentChapterCharacters.firstOrNull { it.character.name == currentSpeaker }?.displayName
            ?: if (ReaderRules.isPasserby(currentSpeaker) ||
                ReaderRules.isUnknownDialogue(currentSpeaker))
                ReaderRules.UNKNOWN_DIALOGUE_NAME
               else currentSpeaker
    var onHighlight: ((Int, Int) -> Unit)? = null
    var onFinished: (() -> Unit)? = null

    private lateinit var tts: TextToSpeech

    private val main = Handler(Looper.getMainLooper())
    private val registry = LinkedHashMap<String, CharacterVoice>()
    private var segs: List<Segment> = emptyList()
    private var kaiRanges: List<IntRange> = emptyList()   // 楷體 char ranges, if caller supplies them
    private var cur = 0
    private var gen = 0
    private var pool: List<Voice> = emptyList()
    private var chinesePool: List<Voice> = emptyList()   // every zh-* system voice, any region
    private var assignedEdge = emptyMap<String, String>()    // character name -> Edge voice name
    private var assignedGoogle = emptyMap<String, String>()  // character name -> system voice name (primary or fallback)
    /** Fixed primary engine per character ("Edge"/"Google"): Google and
     *  Edge voices are MIXED in one pool (Ku), but each character keeps
     *  ONE fixed voice instead of flipping Edge/Google by cache luck. */
    private var assignedEngine = emptyMap<String, String>()
    /** Whole-book cast determined at import / recalibrated online.
     *  When set for the open book, chapter loads reuse it verbatim:
     *  same characters, same voices, every chapter. */
    var bookCast: List<CharacterVoice> = emptyList()
        private set
    private var bookCastId: String = ""
    /** True once a whole-book cast (possibly empty: narrator/passersby
     *  only) has been installed for [bookCastId]. */
    private var bookCastInstalled = false
    private var currentBookId: String = ""
    /** Unnamed/unqualified speakers -> 路人1、路人2、路人3… within
     *  the current chapter (Ku). Same unqualified name in a chapter
     *  always maps to the same label. */
    private val passerbyAlias = HashMap<String, String>()
    private var passerbyCount = 0
    private var locale: Locale = Locale.TRADITIONAL_CHINESE
    private var allowedSpeakers: Set<String>? = null   // null = first pass, collect candidates
    private var edgeFailStreak = 0                     // consecutive Edge failures
    private var edgeRetryAt = 0L                       // cooldown end; Edge retries after this
    private var player: MediaPlayer? = null
    private val synthPool = Executors.newFixedThreadPool(2) { r -> Thread(r, "edge-tts").apply { isDaemon = true } }
    private val kokoro = KokoroTtsBackend(ctx.applicationContext)
    private val kokoroPool = Executors.newSingleThreadExecutor { r -> Thread(r, "kokoro-tts").apply { isDaemon = true } }
    private val kokoroTrackLock = Any()
    @Volatile private var kokoroTrack: AudioTrack? = null
    @Volatile private var kokoroFuture: java.util.concurrent.Future<*>? = null
    private val audioCache = HashMap<String, CompletableFuture<ByteArray>>()
    // Playback generation each cached/prefetching Edge future belongs
    // to. A jump/pause bumps gen; stale-generation prefetches are
    // cancelled and their failures must NOT mark Edge down (that
    // flipped Edge/Voice 1 segment-to-segment for 1-2 min after a
    // read-from-here jump on a bad network, Ku 2026-12-15).
    private val audioCacheGen = HashMap<String, Int>()
    private var googleRetried = -1                     // segment index in voice-fallback retry
    private var googleRetryCount = 0                   // fallback stage for that segment
    private var edgeProbeRunning = false
    private var edgeProbeScheduled = false
    /** Offline/cover-closed session lock (Ku, 2026-12-16): no
     *  network -> every segment reads in a LOCAL voice, manual Edge
     *  picks included, with no per-segment Edge retry/cooldown
     *  clearing. Network back -> [edgeReturnPending] until the
     *  page boundary, then Edge resumes on the next page. */
    private var offlineLocked = false
    private var edgeReturnPending = false
    private var edgePendingSeg = -1        // segment waiting on Edge audio
    private var edgePendingGen = -1
    // Playback watchdog: Edge MediaPlayer onCompletion and Google
    // utterance onDone sometimes never arrive, stalling narration
    // silently on one segment. Armed per playing segment with a
    // length-based timeout (ReaderRules.playbackWatchdogMs);
    // cancelled on completion/error, pause, stop and every jump.
    private var watchdogRunnable: Runnable? = null
    private var watchdogToken = 0
    private var watchdogSeg = -1
    private var watchdogGen = -1
    private var watchdogIsGoogle = false
    private var lastGoogleVoiceName: String? = null
    private var previewText = ""
    private var previewChar: CharacterVoice? = null
    private val aliasMap = HashMap<String, String>()   // 章老師 -> full name, per chapter

    /** Every Chinese voice for the picker list: all Edge zh-TW/zh-CN/zh-HK
     *  voices (Cantonese labelled 粵語) plus every Chinese Google/system
     *  voice installed, whatever the book's detected locale — more variety
     *  for multi-character casting. */
    val voiceOptions: List<VoiceOption>
        get() = EdgeTtsClient.catalog.map {
            VoiceOption(it.name, "Edge ${it.label}", "Edge",
                if (it.female) Gender.FEMALE else Gender.MALE, it.locale)
        } + KokoroVoiceCatalog.pickerOrder.map {
            VoiceOption(it.voiceName, it.label, "Kokoro", it.gender, it.locale)
        } + chinesePool.map { v ->
            val region = when (v.locale.country.uppercase()) {
                "TW" -> "台灣"; "CN" -> "大陸"; "HK" -> "香港·粵語"; else -> v.locale.country
            }
            val net = if (v.isNetworkConnectionRequired) "network" else "local"
            VoiceOption(v.name, "Google ${v.name}（$region·$net）", "Google",
                guessGender(v), v.locale.toLanguageTag())
        }

    /** Voice names for the picker (all Chinese voices, Edge first). */
    val voiceNames: List<String> get() = voiceOptions.map { it.name }

    /** Installed Google/system Chinese voice names (independent of Edge/Kokoro). */
    val googleVoiceNames: List<String> get() = chinesePool.map { it.name }

    init {
        val listener = TextToSpeech.OnInitListener { st ->
            if (st == TextToSpeech.SUCCESS) ready = true
            status = if (st == TextToSpeech.SUCCESS) "" else "找不到 TTS 引擎（請在系統設定安裝/啟用）"
            if (st == TextToSpeech.SUCCESS) {
                tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(id: String) { if (!id.startsWith("preview_")) handle(id) { i ->
                        cur = i; highlight(i)
                        // Utterance really started: restart its watchdog
                        // from now, so a slow engine start does not eat
                        // into the speaking allowance.
                        val g = id.substringBefore('_').toIntOrNull()
                        if (g != null && watchdogIsGoogle && watchdogSeg == i && watchdogGen == g)
                            armGoogleWatchdog(i, g)
                    } }
                    override fun onDone(id: String) { if (!id.startsWith("preview_")) handle(id) { i -> advance(i) } }
                    @Deprecated("Deprecated in Java")
                    override fun onError(id: String) = previewOrSegmentError(id)
                    override fun onError(id: String, errorCode: Int) = previewOrSegmentError(id)
                })
                configureLocale(locale)
            }
        }
        tts = TextToSpeech(ctx.applicationContext, listener)
    }

    private inline fun handle(id: String, crossinline f: (Int) -> Unit) {
        val p = id.split('_'); if (p.size != 2) return
        val g = p[0].toIntOrNull() ?: return; val i = p[1].toIntOrNull() ?: return
        main.post { if (g == gen) f(i) }
    }

    private fun highlight(i: Int) { segs.getOrNull(i)?.let { onHighlight?.invoke(it.start, it.end) } }

    /** One segment at a time: onDone/onError chains straight to the next.
     *  (The old lookahead queue changed voice/pitch while utterances were
     *  queued, and a network-voice error broke the chain after one sentence.) */
    private fun advance(i: Int) {
        cancelPlaybackWatchdog()   // this segment completed/errored/timed out
        if (!speaking) return
        if (i >= segs.lastIndex) { speaking = false; onFinished?.invoke(); return }
        playSegment(i + 1, gen)
    }

    // ---- playback watchdog -------------------------------------------------

    private fun cancelPlaybackWatchdog() {
        watchdogToken++
        watchdogRunnable?.let { main.removeCallbacks(it) }
        watchdogRunnable = null; watchdogSeg = -1; watchdogGen = -1; watchdogIsGoogle = false
    }

    /** Arm the one-shot watchdog for segment [i] of generation [g].
     *  Fires only if that exact segment is still the playing one;
     *  pause/stop/jump bump gen and cancel, so a stale watchdog can
     *  never advance or re-read a segment the user has left. */
    private fun armPlaybackWatchdog(
        i: Int, g: Int, delayMs: Long, isGoogle: Boolean, action: () -> Unit,
    ) {
        cancelPlaybackWatchdog()
        val token = ++watchdogToken
        watchdogSeg = i; watchdogGen = g; watchdogIsGoogle = isGoogle
        val r = Runnable {
            if (token == watchdogToken && g == gen && speaking && cur == i) {
                watchdogRunnable = null; watchdogSeg = -1; watchdogGen = -1
                action()
            }
        }
        watchdogRunnable = r
        main.postDelayed(r, delayMs)
    }

    /** Google segment watchdog: onDone lost -> stop the utterance
     *  and advance, rather than stalling the chapter forever. */
    private fun armGoogleWatchdog(i: Int, g: Int) {
        val s = segs.getOrNull(i) ?: return
        val rate = (prosody(charOf(s)).second * (if (s.kai) 0.85f else 1f) *
            (if (s.soft) 0.9f else 1f) * userRate).coerceIn(0.3f, 3f)
        armPlaybackWatchdog(i, g, ReaderRules.playbackWatchdogMs(s.text, rate),
            isGoogle = true) {
            if (ready) runCatching { tts.stop() }
            advance(i)
        }
    }

    /** A network Google voice can fail offline: retry the segment once on a
     *  local voice instead of skipping it (or stalling the chain). */
    private fun googleError(i: Int) {
        cancelPlaybackWatchdog()   // error arrived; retry re-arms its own
        if (!speaking) return
        if (googleRetried != i) { googleRetried = i; googleRetryCount = 0 }
        googleRetryCount++
        // Assigned (often network) voice failed: narrator Voice 1 (local)
        // first, then any other local voice, so a character never goes
        // silent mid-chapter and never waits on the network again.
        val segChar = segs.getOrNull(i)?.let { charOf(it) }
        val isNarratorSeg = segChar == null || segChar.name == narrator.name
        val fallback = when (googleRetryCount) {
            // Narrator segment may fall back to Voice 1; a character
            // segment must never use the narrator's reserved voice.
            1 -> if (isNarratorSeg) narratorLocalVoice()
                 else segChar?.let { assignedGoogle[it.name] }
                     ?.takeIf { !ReaderRules.isReservedNarratorVoice(it) }
                     ?.let { n -> (chinesePool + pool).firstOrNull { it.name == n } }
                     ?: (if (isChineseLocale) chinesePool + pool else pool)
                         .distinctBy { it.name }
                         .firstOrNull { !it.isNetworkConnectionRequired && !isCantonese(it) &&
                             !ReaderRules.isReservedNarratorVoice(it.name) }
            2 -> (if (isChineseLocale) chinesePool + pool else pool)
                .distinctBy { it.name }
                .firstOrNull { !it.isNetworkConnectionRequired && !isCantonese(it) &&
                    (isNarratorSeg || !ReaderRules.isReservedNarratorVoice(it.name)) }
            else -> null
        }
        if (fallback != null) speakGoogle(i, gen, fallback) else advance(i)
    }

    private fun previewOrSegmentError(id: String) {
        if (id.startsWith("preview_")) {
            val parts = id.split('_')
            val g = parts.getOrNull(1)?.toIntOrNull() ?: return
            val attempt = parts.getOrNull(2)?.toIntOrNull() ?: return
            main.post { if (g == gen) previewGoogle(g, attempt + 1) }
        } else handle(id) { i -> googleError(i) }
    }

    // ---------------------------------------------------------------- voices

    fun configureLocale(l: Locale) {
        locale = l
        if (!ready) return
        // Fall back through Chinese variants rather than leaving the engine on its
        // default voice (which may be Japanese) when the exact locale is missing.
        // Manifest language wins (en/ja books read in en/ja); Chinese
        // fallbacks only for Chinese books.
        val candidates = (listOf(l, Locale.forLanguageTag(l.language)) +
            if (l.language == "zh" || l.language.isBlank())
                listOf(Locale.TRADITIONAL_CHINESE, Locale.SIMPLIFIED_CHINESE, Locale.CHINESE)
            else emptyList()).distinctBy { it.toLanguageTag() }
        val chosen = candidates.firstOrNull {
            runCatching { tts.isLanguageAvailable(it) >= TextToSpeech.LANG_AVAILABLE }.getOrDefault(false)
        } ?: l
        locale = chosen
        isChineseLocale = chosen.language in setOf("zh", "cmn", "")
        runCatching { tts.setLanguage(chosen) }
        val allVoices = runCatching { tts.voices?.toList().orEmpty() }.getOrDefault(emptyList())
            .filter { !it.features.orEmpty().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) }
        // All Chinese system voices (TW/CN/HK...) for casting variety,
        // Taiwan first, LOCAL before network (Ku: a network voice
        // stalls narration silently; passersby cannot be re-voiced).
        chinesePool = allVoices.filter { it.locale.language == "zh" }
            .sortedWith(compareBy<Voice>(
                { when (it.locale.country.uppercase()) { "TW" -> 0; "CN" -> 1; "HK" -> 2; else -> 3 } },
                { it.isNetworkConnectionRequired }, { -it.quality }, { it.name }))
        pool = allVoices
            .filter { it.locale.language == locale.language }
            // Local voices first (Ku, 2026-12-15): network voices
            // stall mid-chapter with no sound; reliability wins.
            .sortedWith(compareBy<Voice>({ it.locale.country != locale.country }, { it.isNetworkConnectionRequired },
                { -it.quality }, { it.name }))
        status = if (pool.isNotEmpty() || chinesePool.isNotEmpty()) ""
                 else "沒有 ${locale.displayName} 語音，請在系統 TTS 設定下載中文聲音"
        // Boot-up default: narrator Voice 1 (local Taiwan female) is the
        // engine voice from the start, before any chapter loads.
        narratorLocalVoice().also { v -> narratorLocalVoiceName = v?.name }?.let { v ->
            if (runCatching { tts.voice = v }.isSuccess) lastGoogleVoiceName = v.name
        }
        refreshEngineInfo()
    }

    fun refreshEngineInfo() {
        if (!ready) return
        val engines = runCatching { tts.engines }.getOrDefault(emptyList())
        val pkg = runCatching { tts.defaultEngine }.getOrNull()
        val label = engines.firstOrNull { it.name == pkg }?.label ?: pkg ?: "未知"
        val voice = runCatching { tts.voice?.name ?: tts.defaultVoice?.name }.getOrNull() ?: "引擎預設"
        engineInfo = "說書人：${when {
            !isChineseLocale -> "${locale.getDisplayName(Locale.TRADITIONAL_CHINESE)}本機聲音${narratorLocalVoiceName?.let { "（$it）" } ?: ""}"
            useEdgeTts && edgeHealthy -> "${ReaderRules.narratorEdgeVoiceLabel(actualNarratorEdgeVoice())}（Edge，已快取段落）／本機女聲（未快取/斷線即切換）"
            else -> "${ReaderRules.narratorEdgeVoiceLabel(actualNarratorEdgeVoice())}（Edge）／Voice 1 本機女聲備援${if (useEdgeTts) "（Edge 背景探測中）" else ""}"
        }}\nTTS 引擎：$label（${pkg ?: "?"}）\nKokoro 本機：${kokoro.statusSummary()}\n語言：${locale.getDisplayName(Locale.TRADITIONAL_CHINESE)}（${locale.toLanguageTag()}）　目前聲音：$voice\n可用中文聲音：Edge ${EdgeTtsClient.catalog.size} 個＋Kokoro ${KokoroVoiceCatalog.voices.size} 個＋Google ${chinesePool.size} 個" +
            if (chinesePool.isNotEmpty()) "\n" + chinesePool.joinToString("、") { it.name } else ""
    }

    private fun guessGender(v: Voice): Gender {
        val n = (v.name + " " + v.features.orEmpty().joinToString(" ")).lowercase()
        return when {
            Regex("female|woman|[-_]f\\b").containsMatchIn(n) -> Gender.FEMALE
            Regex("\\bmale\\b|[-_]m\\b").containsMatchIn(n) -> Gender.MALE
            else -> Gender.NEUTRAL
        }
    }

    private fun isCantonese(v: Voice): Boolean =
        v.locale.country.equals("HK", true) ||
            Regex("(?i)zh[-_]hk|(^|[-_])yue([-_]|$)").containsMatchIn(v.name)

    private fun isChinese(v: Voice): Boolean =
        v.locale.language in setOf("zh", "cmn") ||
            Regex("(?i)^(cmn|zh)[-_]\\w+[-_]x[-_]").containsMatchIn(v.name)

    /**
     * Narrator Voice 1: the system LOCAL Taiwan female voice. On Google
     * TTS that is cmn-tw-x-ctc-local (ctd/cte are the male voices), which
     * is the "Voice 1" Ku picked in BOOX settings. Deterministic order,
     * never a network voice while a local one exists (network voices were
     * a root cause of the intermittent breaks), never Cantonese:
     * exact ctc-local -> Taiwan local female -> Taiwan local ->
     * Chinese local female -> Chinese local -> any local -> Taiwan any
     * (last resort only, so the narrator is never silent).
     * Non-Chinese books keep their locale voice instead.
     */
    private fun narratorLocalVoice(): Voice? {
        if (locale.language !in setOf("zh", "cmn", "")) {
            // ja chapter -> Japanese FEMALE local voice (Ku); en alike.
            // Female-tagged first, then any local, then network.
            return pool.firstOrNull { !it.isNetworkConnectionRequired && guessGender(it) == Gender.FEMALE }
                ?: pool.firstOrNull { guessGender(it) == Gender.FEMALE }
                ?: pool.firstOrNull { !it.isNetworkConnectionRequired }
                ?: pool.firstOrNull()
        }
        val all = (chinesePool + pool).distinctBy { it.name }
            .filter { isChinese(it) && !isCantonese(it) }
        fun List<Voice>.best(): Voice? =
            sortedWith(compareBy<Voice>({ -it.quality }, { it.name })).firstOrNull()
        val tw = all.filter { it.locale.country.equals("TW", true) ||
            it.name.startsWith("cmn-tw", true) || it.name.startsWith("zh-tw", true) }
        if (narratorEdgeVoice == ReaderRules.NARRATOR_EDGE_VOICE_SIMPLIFIED) {
            // 簡體 display: mainland local female first (never network
            // while a local voice exists), Taiwan Voice 1 as fallback.
            val cn = all.filter { it.locale.country.equals("CN", true) ||
                it.name.startsWith("cmn-cn", true) || it.name.startsWith("zh-cn", true) }
            cn.filter { !it.isNetworkConnectionRequired && guessGender(it) == Gender.FEMALE }.best()
                ?.let { return it }
            cn.filter { !it.isNetworkConnectionRequired }.best()?.let { return it }
        }
        return all.firstOrNull { it.name.equals("cmn-tw-x-ctc-local", true) }
            ?: tw.filter { !it.isNetworkConnectionRequired &&
                (guessGender(it) == Gender.FEMALE || it.name.contains("-ctc", true)) }.best()
            ?: tw.filter { !it.isNetworkConnectionRequired }.best()
            ?: all.filter { !it.isNetworkConnectionRequired && guessGender(it) == Gender.FEMALE }.best()
            ?: all.filter { !it.isNetworkConnectionRequired }.best()
            ?: tw.best()
            ?: all.best()
    }

    private fun pickVoice(c: CharacterVoice?): Voice? {
        val allSrc = if (locale.language == "zh" && chinesePool.isNotEmpty()) chinesePool else pool
        // Offline lock: local voices only, even over a manual/
        // assigned network Google pick, so nothing stalls offline.
        val src = if (offlineLocked)
            allSrc.filter { !it.isNetworkConnectionRequired }.ifEmpty { allSrc }
        else allSrc
        if (c == null || c.name == narrator.name ||
            ReaderRules.isUnknownDialogue(c.name)) {
            // Narrator: manual Google pick wins; otherwise Voice 1 local.
            // (A manual Edge pick falls back to Voice 1 on the Google path.)
            c?.voiceName?.let { n -> src.firstOrNull { it.name == n }?.let { return it } }
            narratorLocalVoice()?.let { return it }
            if (src.isEmpty()) return null
            return src.first()
        }
        if (src.isEmpty()) return null
        // Reserved narrator voices (曉臻 / Voice 1) are never used by
        // a character, manual pick or assignment alike (Ku).
        ReaderRules.sanitizeCharacterVoice(c).voiceName?.let { n ->
            src.firstOrNull { it.name == n }?.let { return it }
        }
        assignedGoogle[c.name]?.takeIf { !ReaderRules.isReservedNarratorVoice(it) }
            ?.let { n -> src.firstOrNull { it.name == n }?.let { return it } }
        // Unassigned (should not happen after assignVoices): gender-
        // matched, Mandarin before Cantonese, never the narrator's
        // Voice 1 while any other voice exists.
        val usable = src.filter {
            it.name != narratorLocalVoiceName && !ReaderRules.isReservedNarratorVoice(it.name)
        }.let { all ->
            // Auto fallback never lands on a network voice while a
            // local one exists (manual picks above stay allowed).
            all.filter { !it.isNetworkConnectionRequired }.ifEmpty { all }
        }
        if (usable.isEmpty()) return null
        // Cantonese absolutely last: any Mandarin voice (even a
        // gender mismatch) beats a Cantonese one. Sorting Cantonese
        // last and then hashing into the whole list could still land
        // on a Cantonese voice while Mandarin voices existed.
        val mandarin = usable.filter { !isCantonese(it) }
        val cantonese = usable.filter { isCantonese(it) }
        fun tier(list: List<Voice>): List<Voice> =
            if (c.gender == Gender.NEUTRAL) list
            else list.filter { guessGender(it) == c.gender }.ifEmpty { list }
        val cand = tier(mandarin).ifEmpty { tier(cantonese) }
        return cand[abs(c.name.hashCode()) % cand.size]
    }

    /** Give every character ONE fixed distinct voice from the MIXED
     *  Google+Edge pool (Ku). Rules:
     *  - Narrator voice is reserved: 曉臻 (Edge) and Voice 1 (Google)
     *    are never auto-assigned to anyone else.
     *  - Mandarin first (Edge + Google interleaved), gender-matched
     *    first; Cantonese （粵語） absolutely last — only after unused
     *    AND reused Mandarin (reusing a non-chapter character's
     *    Mandarin voice beats fresh Cantonese; Ku: 粵語做最後選項）.
     *  - Deterministic by name hash + cast order (whole-book cast
     *    order at import), so a character's voice does not jump
     *    between chapters. Manual overrides are reserved first.
     *  Edge-assigned characters also get a distinct Google fallback
     *  (used only while Edge is down), Google-assigned never flip
     *  to Edge. */
    private fun assignVoices() {
        val cast = listOf(narrator) + characters.filter { it.name != narrator.name } +
            listOf(CharacterVoice(ReaderRules.UNKNOWN_DIALOGUE_NAME, Gender.FEMALE, Age.ADULT))
        val src = if (locale.language == "zh" && chinesePool.isNotEmpty()) chinesePool else pool
        val narratorGoogle = narratorLocalVoice()?.also { narratorLocalVoiceName = it.name }?.name
        val edgeCand = if (isChineseLocale) EdgeTtsClient.catalog.map {
            ReaderRules.VoiceCandidate("Edge", it.name,
                if (it.female) Gender.FEMALE else Gender.MALE, it.locale == "zh-HK")
        } else emptyList()
        val googleCand = src.map {
            ReaderRules.VoiceCandidate("Google", it.name, guessGender(it),
                isCantonese(it), network = it.isNetworkConnectionRequired)
        }
        // Interleave Edge/Google Mandarin so both engines get used.
        fun interleave(
            a: List<ReaderRules.VoiceCandidate>, b: List<ReaderRules.VoiceCandidate>,
        ): List<ReaderRules.VoiceCandidate> {
            val out = ArrayList<ReaderRules.VoiceCandidate>(); var i = 0
            while (i < a.size || i < b.size) {
                if (i < a.size) out.add(a[i]); if (i < b.size) out.add(b[i]); i++
            }
            return out
        }
        val mandarin = interleave(edgeCand.filter { !it.cantonese }, googleCand.filter { !it.cantonese })
        val cantonese = interleave(edgeCand.filter { it.cantonese }, googleCand.filter { it.cantonese })
        val used = HashSet<String>()          // "Engine:name"
        fun key(c: ReaderRules.VoiceCandidate) = c.key
        // Reserve narrator voices + manual picks. A character's manual
        // pick of a reserved narrator voice is ignored (sanitized).
        used.add("Edge:${ReaderRules.NARRATOR_EDGE_VOICE}")
        used.add("Edge:${ReaderRules.NARRATOR_EDGE_VOICE_SIMPLIFIED}")
        used.add("Google:cmn-tw-x-ctc-local"); used.add("Google:cmn-tw-x-ctc-network")
        narratorGoogle?.let { used.add("Google:$it") }
        cast.forEach { c -> (ReaderRules.sanitizeCharacterVoice(c).voiceName
            ?: ReaderRules.defaultVoiceFor(c.name))?.let { n ->
            used.add(if (n in EdgeTtsClient.voices) "Edge:$n" else "Google:$n") } }
        val edgeMap = HashMap<String, String>()
        val googleMap = HashMap<String, String>()
        val engineMap = HashMap<String, String>()
        // Primary voice key per character, so reuse can avoid voices
        // already heard in the CURRENT chapter. Manual picks of
        // chapter speakers count even before their turn in cast order.
        val primaryKey = HashMap<String, String>()
        cast.forEach { c ->
            if (c.name in currentSpeakerNames)
                ReaderRules.sanitizeCharacterVoice(c).voiceName?.let { n ->
                    primaryKey[c.name] = if (n in EdgeTtsClient.voices) "Edge:$n" else "Google:$n"
                }
        }
        fun chapterVoiceKeys(): Set<String> =
            currentSpeakerNames.mapNotNull { primaryKey[it] }.toSet() +
                currentSpeakerNames.mapNotNull { googleMap[it]?.let { n -> "Google:$n" } }
        // Phase 1: every primary voice. Cantonese absolutely last
        // (ReaderRules.choosePrimaryVoice): unused Mandarin, then
        // reused Mandarin not heard in this chapter, then unused
        // Cantonese, then reused Cantonese. The old order handed a
        // fresh Cantonese voice to 路人1 once the whole-book cast
        // (most of whom never speak in this chapter) had used up
        // the Mandarin pool, and each Edge character also consumed
        // a distinct Google fallback in the same pass, exhausting
        // the pool twice as fast. Fallbacks are phase 2 now.
        val needsGoogleFallback = ArrayList<CharacterVoice>()
        for (c in cast) {
            if (c.name == narrator.name) {
                val actual = actualNarratorEdgeVoice()
                edgeMap[c.name] = actual
                narratorGoogle?.let { googleMap[c.name] = it }
                engineMap[c.name] = "Edge"
                primaryKey[c.name] = "Edge:$actual"
                continue
            }
            if (ReaderRules.isUnknownDialogue(c.name)) {
                // Unknown dialogue: script vice versa, or Ku's
                // manual narrator voice when she set one.
                val other = unknownDialogueVoice()
                edgeMap[c.name] = other
                narratorGoogle?.let { googleMap[c.name] = it }
                engineMap[c.name] = "Edge"
                primaryKey[c.name] = "Edge:$other"
                continue
            }
            // Manual pick wins; else Ku's hard-coded default
            // voice for this character, if any （石破天雲夏 etc.).
            val manual = ReaderRules.sanitizeCharacterVoice(c).voiceName
                ?: ReaderRules.defaultVoiceFor(c.name)
            if (manual != null) {
                primaryKey[c.name] =
                    if (manual in EdgeTtsClient.voices) "Edge:$manual" else "Google:$manual"
                if (manual in EdgeTtsClient.voices) {
                    edgeMap[c.name] = manual; engineMap[c.name] = "Edge"
                    needsGoogleFallback.add(c)
                } else {
                    googleMap[c.name] = manual; engineMap[c.name] = "Google"
                }
                continue
            }
            // Reuse must still never hand out a reserved narrator
            // voice: with hundreds of whole-book roles the old reuse
            // path gave 曉臻 to 花萬紫 (Ku).
            val pick = ReaderRules.choosePrimaryVoice(
                mandarin, cantonese, used, c.gender, c.name, chapterVoiceKeys())
            if (pick == null) continue
            used.add(key(pick)); engineMap[c.name] = pick.engine
            primaryKey[c.name] = key(pick)
            if (pick.engine == "Edge") {
                edgeMap[c.name] = pick.name
                needsGoogleFallback.add(c)
            } else googleMap[c.name] = pick.name
        }
        // Phase 2: Google fallbacks for Edge primaries (used only
        // while Edge is down), same Cantonese-last ordering, reusing
        // a Mandarin Google voice not heard in this chapter before
        // ever taking a Cantonese one or Voice 1.
        for (c in needsGoogleFallback) {
            ReaderRules.choosePrimaryVoice(
                googleCand.filter { !it.cantonese },
                googleCand.filter { it.cantonese },
                used, c.gender, c.name, chapterVoiceKeys(),
            )?.let { googleMap[c.name] = it.name; used.add(key(it)) }
        }
        assignedEdge = edgeMap; assignedGoogle = googleMap; assignedEngine = engineMap
    }

    private fun prosody(c: CharacterVoice?): Pair<Float, Float> {
        if (c == null) return 1f to 1f
        // Narrator: natural pitch/rate (Voice 1 / 曉臻 as-is), only the
        // manual pitch multiplier applies. No gender/age prosody.
        if (c.name == narrator.name || ReaderRules.isUnknownDialogue(c.name))
            return c.pitchMul.coerceIn(0.4f, 2.0f) to 1f
        val (p, r) = when (c.age) {
            Age.CHILD -> 1.55f to 1.08f
            Age.YOUNG -> when (c.gender) { Gender.MALE -> 1.05f to 1.08f; Gender.FEMALE -> 1.3f to 1.1f; else -> 1.15f to 1.08f }
            Age.ADULT -> when (c.gender) { Gender.MALE -> 0.85f to 1.0f; Gender.FEMALE -> 1.12f to 1.0f; else -> 1.0f to 1.0f }
            Age.ELDERLY -> when (c.gender) { Gender.MALE -> 0.72f to 0.82f; Gender.FEMALE -> 0.95f to 0.85f; else -> 0.82f to 0.84f }
        }
        return (p * c.pitchMul).coerceIn(0.4f, 2.0f) to r
    }

    // ---------------------------------------------------------------- playback

    /** Rebuild the CURRENT-chapter role list from the speakers in the
     *  loaded chapter. Named roles come from the fixed whole-book
     *  cast; passersby are this chapter's 路人1、2、3. */
    private fun refreshCurrentChapterCharacters() {
        val available = (listOf(narrator) + characters).distinctBy { it.name }
        val shown = ReaderRules.currentChapterCharacters(
            narrator, available, currentSpeakerNames)
        currentChapterCharacters.clear()
        currentChapterCharacters.addAll(shown)
    }

    /** Register [name] if missing and make sure it is in the cast
     *  that assignVoices() sees. Returns true when anything changed.
     *  A dialogue speaker missing from registry/characters used to
     *  fall through charOf() to the narrator （曉臻） — e.g. after
     *  whole-book role analysis replaced the registry, or a cast
     *  installed mid-chapter filtered the speaker out. A named or
     *  passerby speaker must never silently become the narrator. */
    private fun ensureSpeaker(name: String): Boolean {
        if (name.isEmpty() || name == narrator.name || narratorOnly) return false
        if (ReaderRules.isUnknownDialogue(name) || ReaderRules.isPasserby(name)) {
            // Unknown dialogue is registered for voice lookup only:
            // never in characters / role list / speaker names.
            val key = ReaderRules.UNKNOWN_DIALOGUE_NAME
            if (key in registry) return false
            registry[key] = CharacterVoice(key, Gender.FEMALE, Age.ADULT)
            return true
        }
        var changed = false
        if (name !in registry) {
            registry[name] = traits(name).let { CharacterVoice(name, it.first, it.second) }
            changed = true
        }
        if (characters.none { it.name == name }) {
            characters.add(registry[name]!!); changed = true
        }
        if (name !in currentSpeakerNames) {
            currentSpeakerNames = currentSpeakerNames + name; changed = true
        }
        return changed
    }

    private fun ensureSpeakerAndAssign(name: String) {
        if (ensureSpeaker(name)) { assignVoices(); refreshCurrentChapterCharacters() }
    }

    /** Ensure every speaker in the loaded segments is registered
     *  and cast, reassigning voices only when someone was missing
     *  (existing assignments keep cast order, so they do not move). */
    private fun ensureSegmentSpeakers() {
        var changed = false
        for (name in segs.filter { it.dialogue && it.speaker.isNotEmpty() }
            .map { it.speaker }.distinct()) {
            if (ensureSpeaker(name)) changed = true
        }
        if (changed) { assignVoices(); refreshCurrentChapterCharacters() }
    }

    fun load(text: String, l: Locale, author: String = "", kaiRanges: List<IntRange> = emptyList(),
             bookId: String = "", narratorOnly: Boolean = false,
             narratorEdgeVoice: String = ReaderRules.NARRATOR_EDGE_VOICE) {
        cancelPlaybackWatchdog()   // segments are about to be replaced
        loadedText = text
        this.narratorOnly = narratorOnly
        this.narratorEdgeVoice = narratorEdgeVoice
        this.kaiRanges = kaiRanges
        // Author is intentionally unused: narrator voice no longer follows
        // author gender (Ku, 2026-12-15). Parameter kept for call-site compat.
        narrator = narratorDefault()
        // Language comes from the epub manifest (dc:language via caller):
        // zh books in Chinese, en/ja books in English/Japanese.
        configureLocale(l)
        // Ku's rule: a named character must appear at least twice
        // (chapter, or whole book for the fixed cast) AND actually
        // speak to keep their name; unqualified/unnamed speakers
        // become 路人1、2、3 with their own fixed voice, never the
        // narrator. No name trimming/guessing beyond that.
        currentBookId = bookId
        val useBookCast = bookCastInstalled && bookId.isNotEmpty() && bookId == bookCastId
        val locked = registry.values.filter { it.locked }
            .map { ReaderRules.sanitizeCharacterVoice(it) }
        fun resetRegistry() {
            registry.clear(); locked.forEach { registry[it.name] = it }
            if (useBookCast) bookCast.forEach { registry[it.name] = it }
        }
        // Passersby are numbered within the current chapter.
        passerbyAlias.clear(); passerbyCount = 0
        aliasMap.clear()
        // Courtesy names （字號） merge into the full name from the start, so
        // 子牙曰 and 姜子牙曰 are one character shown as 姜子牙, and the
        // >=2-occurrences rule counts both forms together.
        aliasMap.putAll(courtesyAliases)
        if (useBookCast) {
            // Roles were determined for the WHOLE book at import (or
            // recalibrated online): reuse verbatim, voices fixed.
            allowedSpeakers = bookCast.map { it.name }.toSet()
            resetRegistry()
            segs = analyze(text)
            refineGenders(text)
            cancelStalePrefetches(cancelAll = true)
            audioCache.clear(); audioCacheGen.clear()
            edgeFailStreak = 0; edgeRetryAt = 0L; edgeHealthy = false; status = ""
            actualVoiceName = null
            currentSpeakerNames = if (narratorOnly) emptyList() else
                segs.filter { it.dialogue && it.speaker.isNotEmpty() }
                    .map { it.speaker }.distinct()
            characters.clear(); characters.add(narrator)
            if (!narratorOnly) {
                // Fixed named whole-book cast (voice stability) plus
                // this chapter's passersby only — never hundreds of
                // whole-book passersby.
                characters.addAll(bookCast.filter { it.name != narrator.name }
                    .map { registry[it.name] ?: it })
            }
            ensureSegmentSpeakers()
            assignVoices(); refreshCurrentChapterCharacters(); cur = 0
            return
        }
        resetRegistry(); allowedSpeakers = null
        passerbyAlias.clear(); passerbyCount = 0
        val first = analyze(text)
        val speakingNames = first.filter { it.dialogue && it.speaker.isNotEmpty() }.map { it.speaker }.toSet()
        val dialogueCounts = first.filter { it.dialogue && it.speaker.isNotEmpty() }
            .groupingBy { aliasMap[it.speaker] ?: it.speaker }.eachCount()
        allowedSpeakers = speakingNames.map { aliasMap[it] ?: it }.toSet()
            .filter { name ->
                if (ReaderRules.isUnknownDialogue(name)) return@filter false
                val forms = listOf(name) + aliasMap.filterValues { it == name }.keys
                // Appear >=2 in chapter, OR speak >=2 times (each attribution
                // is an appearance; counting both guards against the name
                // being glued to function words in the raw text).
                forms.sumOf { countOccurrences(text, it) } >= 2 ||
                    (dialogueCounts[name] ?: 0) >= 2
            }.toSet()
        // Never let over-rejection wipe the whole cast (Ku: 侯虎/蘇護 all
        // vanished, only narrator left): if people demonstrably spoke but
        // every one was filtered out, keep the speakers.
        if (allowedSpeakers!!.isEmpty() && speakingNames.isNotEmpty()) {
            allowedSpeakers = speakingNames.map { aliasMap[it] ?: it }
                .filter { !ReaderRules.isUnknownDialogue(it) &&
                    !ReaderRules.isPasserby(it) }.toSet()
        }
        resetRegistry()
        // Second pass must reproduce the same 路人1、2、3 labels.
        passerbyAlias.clear(); passerbyCount = 0
        segs = analyze(text)
        refineGenders(text)
        val qualifiedSpeakers = allowedSpeakers ?: emptySet()
        allowedSpeakers = null
        cancelStalePrefetches(cancelAll = true)
        audioCache.clear(); audioCacheGen.clear()
        edgeFailStreak = 0; edgeRetryAt = 0L; edgeHealthy = false; status = ""
        actualVoiceName = null
        // Make sure every qualified speaker is registered and listed, even
        // if second-pass attribution routed their lines to the narrator.
        qualifiedSpeakers.forEach { name ->
            registry.getOrPut(name) { traits(name).let { CharacterVoice(name, it.first, it.second) } }
        }
        currentSpeakerNames = if (narratorOnly) emptyList() else
            segs.filter { it.dialogue && it.speaker.isNotEmpty() }
                .map { it.speaker }.distinct()
        val used = currentSpeakerNames.toSet() + qualifiedSpeakers
        characters.clear(); characters.add(narrator)
        if (!narratorOnly) characters.addAll(
            registry.values.filter { it.name in used && it.name != narrator.name &&
                !ReaderRules.isUnknownDialogue(it.name) &&
                !ReaderRules.isPasserby(it.name) })
        ensureSegmentSpeakers()
        assignVoices(); refreshCurrentChapterCharacters()
        cur = 0
    }

    /** Install the whole-book cast for [bookId] (from import-time
     *  analysis or online recalibration). Chapter loads then reuse
     *  it verbatim instead of re-judging roles per chapter. */
    fun setBookCast(bookId: String, cast: List<CharacterVoice>) {
        if (bookId != bookCastId) { passerbyAlias.clear(); passerbyCount = 0 }
        bookCastId = bookId
        bookCastInstalled = true
        // Persisted narrator manual pick rides in the cast list;
        // restore it so 曉曉 survives reopen (Ku).
        cast.firstOrNull { it.name == ReaderRules.NARRATOR_NAME && it.locked }
            ?.let { narrator = it; registry[it.name] = it }
        // Whole-book cast holds NAMED roles only. Legacy persisted
        // passersby （路人甲15 etc.) are dropped: passersby are
        // generated per chapter as 路人1、2、3. Reserved narrator
        // voices are stripped from characters.
        bookCast = cast.filter {
            it.name != narrator.name && !ReaderRules.isPasserby(it.name) &&
                !ReaderRules.isUnknownDialogue(it.name)
        }.map { ReaderRules.sanitizeCharacterVoice(it) }
        if (currentBookId == bookId) {
            bookCast.forEach { registry[it.name] = it }
            // Cast installed/recalibrated mid-chapter: segment
            // speakers the new cast filtered out (e.g. 賣餅老者） are
            // still named in the loaded segments. Remap them to a
            // passerby label now — leaving them named but uncast
            // gave them no assigned voice and charOf() fell back to
            // the narrator 曉臻.
            if (!narratorOnly && segs.isNotEmpty()) {
                val castNames = bookCast.map { it.name }.toSet()
                segs = segs.map { s ->
                    if (s.dialogue && s.speaker.isNotEmpty() &&
                        s.speaker != narrator.name &&
                        !ReaderRules.isPasserby(s.speaker) &&
                        s.speaker !in castNames &&
                        s.speaker !in ReaderRules.knownSpeakerGender &&
                        ReaderRules.defaultVoiceFor(s.speaker) == null)
                        s.copy(speaker = ReaderRules.UNKNOWN_DIALOGUE_NAME)
                    else s
                }
                currentSpeakerNames = segs
                    .filter { it.dialogue && it.speaker.isNotEmpty() }
                    .map { it.speaker }.distinct()
            }
            characters.clear(); characters.add(narrator)
            if (!narratorOnly) characters.addAll(bookCast)
            ensureSegmentSpeakers()
            assignVoices(); refreshCurrentChapterCharacters()
        }
    }

    fun bookCastFor(bookId: String): List<CharacterVoice> =
        if (bookId == bookCastId) bookCast else emptyList()

    /** Determine roles for the WHOLE book at import time (Ku), in
     *  background with a progress bar in the UI. A named character
     *  must appear >=2 times in the book AND actually speak
     *  (verb+colon+「」). Only NAMED roles are returned/persisted;
     *  unnamed speakers become 路人1、2、3 within each chapter at
     *  load time, so a whole book never accumulates hundreds of
     *  passersby. Must not run while narration is playing. */
    fun analyzeRoles(text: String): List<CharacterVoice> {
        // Background whole-book analysis must not clobber the live
        // chapter state: it used to clear/replace the registry (and
        // passerby numbering) and leave it that way, so resuming
        // the loaded chapter found its speakers missing from the
        // registry and charOf() read them in the narrator voice.
        // Snapshot everything analyze() touches and restore it;
        // the caller installs the result via setBookCast().
        val savedNarratorOnly = narratorOnly; narratorOnly = false
        val savedRegistry = LinkedHashMap(registry)
        val savedPasserbyAlias = HashMap(passerbyAlias)
        val savedPasserbyCount = passerbyCount
        val savedAliasMap = HashMap(aliasMap)
        val savedAllowedSpeakers = allowedSpeakers
        val savedKaiRanges = kaiRanges; kaiRanges = emptyList()
        val savedLastSpeaker = lastSpeaker
        val savedPrevSpeaker = prevSpeaker
        val savedRecent = ArrayList(recent)
        try {
            aliasMap.clear(); aliasMap.putAll(courtesyAliases)
            passerbyAlias.clear(); passerbyCount = 0
            val locked = registry.values.filter { it.locked }
            registry.clear(); locked.forEach { registry[it.name] = it }
            allowedSpeakers = null
            val first = analyze(text)
            val speaking = first.filter { it.dialogue && it.speaker.isNotEmpty() }
            val dialogueCounts = speaking.groupingBy { it.speaker }.eachCount()
            val namedSpeaking = speaking.map { it.speaker }
                .filter { !ReaderRules.isPasserby(it) &&
                    !ReaderRules.isUnknownDialogue(it) }.toSet()
            val qualified = namedSpeaking.filter { name ->
                val forms = listOf(name) + aliasMap.filterValues { it == name }.keys
                forms.sumOf { countOccurrences(text, it) } >= 2 ||
                    (dialogueCounts[name] ?: 0) >= 2
            }.toSet()
            val castNames = if (qualified.isEmpty() && namedSpeaking.isNotEmpty())
                namedSpeaking else qualified
            refineGenders(text)
            // Book order of first speech, so voice assignment is stable.
            val order = speaking.map { it.speaker }.distinct()
            return order.filter { it in castNames }.map { name ->
                ReaderRules.sanitizeCharacterVoice(
                    registry[name] ?: traits(name).let { CharacterVoice(name, it.first, it.second) })
            }
        } finally {
            narratorOnly = savedNarratorOnly
            registry.clear(); registry.putAll(savedRegistry)
            passerbyAlias.clear(); passerbyAlias.putAll(savedPasserbyAlias)
            passerbyCount = savedPasserbyCount
            aliasMap.clear(); aliasMap.putAll(savedAliasMap)
            allowedSpeakers = savedAllowedSpeakers
            kaiRanges = savedKaiRanges
            lastSpeaker = savedLastSpeaker; prevSpeaker = savedPrevSpeaker
            recent.clear(); recent.addAll(savedRecent)
        }
    }

    fun startAt(offset: Int) {
        if (segs.isEmpty()) { onFinished?.invoke(); return }
        val i = segs.indexOfFirst { it.end > offset }.let { if (it < 0) 0 else it }
        playFrom(i)
    }

    fun playFrom(i: Int) {
        if (segs.isEmpty() || (!ready && !useEdgeTts)) return
        gen++
        cancelPlaybackWatchdog()   // jump: old segment's watchdog dies here
        stopPlayback()
        cancelStalePrefetches()
        // Do NOT reset the Edge cooldown on a jump: resetting fired an
        // immediate probe competing with new prefetches on the 2 synth
        // threads. The scheduled probe still checks recovery on time.
        // A user jump/resume is a fresh start, not mid-page: if the
        // network is back, the offline lock ends here.
        if (offlineLocked && hasNetwork()) {
            offlineLocked = false; edgeReturnPending = false
        }
        if (useEdgeTts && isChineseLocale && !edgeHealthy) startEdgeProbe()
        googleRetried = -1; googleRetryCount = 0
        cur = i.coerceIn(0, segs.lastIndex)
        speaking = true
        playSegment(cur, gen)
    }

    /** Narrator is the default voice: narration, unattributed lines and
     *  Kai-font passages (poetry/quotes) are ALWAYS the narrator, never a
     *  character voice switching mid-poem. A segment WITH a speaker
     *  is never the narrator, even if that speaker is missing from
     *  the registry (cast filtering / background analysis used to
     *  drop them, and the old `?: narrator` read 賣餅老者/高個兒
     *  lines in 曉臻）: register them on the spot instead. */
    private fun charOf(s: Segment): CharacterVoice =
        if (s.kai || s.soft || s.speaker.isEmpty()) narrator
        else registry.getOrPut(s.speaker) {
            traits(s.speaker).let { CharacterVoice(s.speaker, it.first, it.second) }
        }

    /** True when the device currently has an internet-capable
     *  network. Cover closed on BOOX drops Wi-Fi, so this is false
     *  in bed even though the home network is up (Ku). */
    private fun hasNetwork(): Boolean = runCatching {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE)
            as? ConnectivityManager ?: return false
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }.getOrDefault(false)

    /** Enter the offline local-voice lock for this session. The
     *  background probe keeps watching (cooldown-paced) so a
     *  network return is noticed without stalling any segment. */
    private fun lockOffline() {
        if (!offlineLocked) {
            offlineLocked = true; edgeReturnPending = false
            edgeHealthy = false
            status = "無網路，先用本機聲音連續朗讀，網路回來下一個段落切回 Edge"
            refreshEngineInfo()
        }
        startEdgeProbe()
    }

    /** Page turned during narration (ViewModel onPage). If the
     *  network already returned while offline-locked, Edge resumes
     *  from this new page -- the page just finished was never
     *  interrupted mid-read (Ku: 播完這一頁再切). */
    fun notifyPageBoundary() {
        // Ku: switch back at the next paragraph, not the page.
        // playSegment owns the unlock; page turns change nothing.
    }

    private fun playSegment(i: Int, g: Int) {
        val s = segs.getOrNull(i) ?: run { speaking = false; onFinished?.invoke(); return }
        // Speaker cast/registered before voice lookup, so a missing
        // speaker gets an assigned (non-narrator) voice, not 曉臻.
        if (s.dialogue) ensureSpeakerAndAssign(s.speaker)
        cur = i; highlight(i)
        currentSpeaker = charOf(s).name
        // Voice 1 / Google main: never wait on Edge. Background-prefetch
        // Edge for upcoming segments; use Edge only if already cached.
        // A manual Google voice pick is honoured consistently (no Edge
        // override on cached segments).
        val c = charOf(s)
        val kokoroVoice = KokoroVoiceCatalog.byVoiceName(c.voiceName)
        if (kokoroVoice != null) {
            playKokoro(i, g, kokoroVoice)
            return
        }
        val manualGoogle = c.voiceName?.let { it !in EdgeTtsClient.voices } == true
        val fixedEdge = !manualGoogle &&
            (c.name == narrator.name || ReaderRules.isUnknownDialogue(c.name) ||
                assignedEngine[c.name] == "Edge" ||
                c.voiceName in EdgeTtsClient.voices ||
                ReaderRules.defaultVoiceFor(c.name) != null)
        // Offline lock (Ku): no network -> local voices for the
        // whole session, manual Edge picks included, no per-segment
        // Edge retry. Network back while locked -> still local
        // until the next paragraph (playSegment unlocks).
        // Paragraph switchback (Ku: 一頁太久）: network back while
        // offline-locked -> finish current paragraph local, Edge
        // resumes at the next new paragraph.
        if (offlineLocked && (edgeReturnPending || hasNetwork()) && i > 0 &&
            ReaderRules.isParagraphStart(loadedText, segs[i - 1].end, s.start)) {
            offlineLocked = false; edgeReturnPending = false
            edgeHealthy = true; edgeFailStreak = 0; edgeRetryAt = 0L
            status = ""; refreshEngineInfo()
        }
        val edgeDecision = ReaderRules.edgePlaybackDecision(
            hasNetwork(), offlineLocked)
        if (useEdgeTts && isChineseLocale &&
            edgeDecision == ReaderRules.EdgePlayback.LOCAL_LOCKED) lockOffline()
        if (useEdgeTts && isChineseLocale && fixedEdge &&
            edgeDecision == ReaderRules.EdgePlayback.TRY_EDGE) {
            if (!edgeHealthy) startEdgeProbe() else prefetchEdge(i)
            val cached = audioCache[edgeAudioKey(i)]
            if (edgeHealthy && cached != null && cached.isDone && !cached.isCompletedExceptionally) {
                playEdge(i, g); return
            }
            // Character fixed on Edge + Edge healthy but audio not
            // cached yet: fetch it (watchdog falls back to their
            // Google voice on timeout) instead of flipping voices
            // segment to segment. Narrator keeps Voice 1 immediately
            // (never stalls), switching to 曉臻 once cached.
            if (edgeHealthy && c.name != narrator.name) { playEdge(i, g); return }
            // Ku: wait for Edge at narration start with a visible
            // toast instead of opening in local voice then switching.
            if (c.name == narrator.name) {
                voiceLine = "Edge 聯網中"; status = "角色聲線聯網中…"
                edgeFailStreak = 0; edgeRetryAt = 0L
                playEdge(i, g); return
            }
            // Manual Edge pick (Ku: 石破天換雲夏，播出來還是 Google):
            // her explicit choice must actually be tried ONLINE, not
            // silently replaced by the Google fallback just because
            // Edge is marked down / in cooldown. Offline this branch
            // never runs (edgeDecision gate above): retrying Edge
            // per segment in bed was the stop-start narration.
            if (c.name != narrator.name &&
                (ReaderRules.sanitizeCharacterVoice(c).voiceName in EdgeTtsClient.voices ||
                    ReaderRules.defaultVoiceFor(c.name) != null)) {
                edgeFailStreak = 0; edgeRetryAt = 0L
                playEdge(i, g); return
            }
        }
        speakGoogle(i, g, null)
    }

    /** Background Edge health probe (Ku's design): while Google covers,
     *  keep checking whether Edge recovered; switch back automatically
     *  for later segments once it answers. */
    private fun startEdgeProbe() {
        // Edge catalogue here is Chinese-only (曉臻 narrator): en/ja
        // chapters stay on their local voice, never probe/play Edge.
        if (edgeProbeRunning || edgeProbeScheduled || !useEdgeTts || !isChineseLocale) return
        // Respect the cooldown: probing every segment (the old behaviour,
        // because playSegment called this unconditionally and the delayed
        // retry's edgeDown guard was already false when it fired) hammered
        // a down endpoint and flipped voices segment to segment. Now one
        // probe at a time, next probe only after the cooldown, Voice 1
        // reads consistently in between.
        val wait = edgeRetryAt - System.currentTimeMillis()
        if (wait > 0) {
            edgeProbeScheduled = true
            main.postDelayed({
                edgeProbeScheduled = false
                if (speaking && useEdgeTts && !edgeHealthy) startEdgeProbe()
            }, wait)
            return
        }
        edgeProbeRunning = true
        val voice = edgeVoiceFor(narrator)   // 曉臻
        CompletableFuture.supplyAsync({ EdgeTtsClient.probe(voice) }, synthPool)
            .whenComplete { ok, _ ->
                main.post {
                    edgeProbeRunning = false
                    if (ok == true) {
                        edgeRetryAt = 0L; edgeFailStreak = 0
                        if (offlineLocked) {
                            // Network returned mid-page (Ku): do not
                            // interrupt; Edge resumes next paragraph via
                            // playSegment paragraph check. Stay local until then.
                            edgeReturnPending = true
                            status = "網路回來了，播完這一段，下一段切回 Edge"
                        } else {
                            edgeHealthy = true
                            status = ""   // clear the "!" warning on recovery
                            refreshEngineInfo()
                            // Switch back at a segment boundary: prefetch
                            // upcoming segments; the one speaking in
                            // Voice 1 finishes uninterrupted.
                            if (speaking) prefetchEdge(cur)
                        }
                    } else if (speaking && useEdgeTts) {
                        edgeHealthy = false
                        edgeRetryAt = System.currentTimeMillis() + 15_000L
                        startEdgeProbe()   // schedules itself after cooldown
                    }
                }
            }
    }

    private fun markEdgeDown(detail: String) {
        // Immediate Voice 1 fallback is the caller's job (speakGoogle on
        // the same segment); here we only record Edge as down, start the
        // cooldown, and let the background probe switch back when Edge
        // answers again. Repeated failures just extend the cooldown.
        val wasHealthy = edgeHealthy
        edgeHealthy = false
        edgeFailStreak++
        edgeRetryAt = System.currentTimeMillis() + 15_000L
        // No network at all (cover closed): lock the session to
        // local voices instead of retrying Edge segment by segment.
        if (!hasNetwork()) { lockOffline(); return }
        if (wasHealthy || status.isBlank()) {
            status = "Edge 語音連不上，先用 Voice 1 本機女聲，背景偵測恢復中（$detail）"
            refreshEngineInfo()
        }
        startEdgeProbe()
    }

    // ---- Edge (online) playback -------------------------------------------

    private fun edgeVoiceFor(c: CharacterVoice): String {
        if (ReaderRules.isUnknownDialogue(c.name))
            return unknownDialogueVoice()
        if (c.name == narrator.name) {
            c.voiceName?.takeIf { it in EdgeTtsClient.voices }?.let { return it }
            return actualNarratorEdgeVoice()
        }
        // Characters never use the reserved narrator voice.
        (ReaderRules.sanitizeCharacterVoice(c).voiceName
            ?: ReaderRules.defaultVoiceFor(c.name))
            ?.takeIf { it in EdgeTtsClient.voices }?.let { return it }
        assignedEdge[c.name]?.takeIf { !ReaderRules.isReservedNarratorVoice(it) }
            ?.let { return it }
        val mandarin = EdgeTtsClient.catalog.filter {
            it.locale != "zh-HK" && !ReaderRules.isReservedNarratorVoice(it.name)
        }
        val cand = mandarin.filter {
            c.gender == Gender.NEUTRAL || (it.female == (c.gender == Gender.FEMALE))
        }.ifEmpty { mandarin }
        return cand[abs(c.name.hashCode()) % cand.size].name
    }

    private fun edgeAudioKey(i: Int): String {
        val s = segs[i]; val c = charOf(s)
        val (pitch, rate) = prosody(c)
        val pitchHz = ((pitch - 1f) * 50f).roundToInt().coerceIn(-50, 100)
        val kaiMul = (if (s.kai) 0.85f else 1f) * (if (s.soft) 0.9f else 1f)   // 楷體 slower; 心道 soft
        val ratePct = ((rate * kaiMul * userRate - 1f) * 100f).roundToInt().coerceIn(-50, 100)
        return "${edgeVoiceFor(c)}|$pitchHz|$ratePct|${s.text}"
    }

    private fun edgeAudio(i: Int): CompletableFuture<ByteArray> {
        val s = segs[i]; val c = charOf(s)
        val (pitch, rate) = prosody(c)
        val pitchHz = ((pitch - 1f) * 50f).roundToInt().coerceIn(-50, 100)
        val kaiMul = (if (s.kai) 0.85f else 1f) * (if (s.soft) 0.9f else 1f)
        val ratePct = ((rate * kaiMul * userRate - 1f) * 100f).roundToInt().coerceIn(-50, 100)
        val voice = edgeVoiceFor(c)
        val key = edgeAudioKey(i)
        return audioCache.getOrPut(key) {
            val createdGen = gen
            audioCacheGen[key] = createdGen
            val f = CompletableFuture.supplyAsync(
                { EdgeTtsClient.synthesize(ReaderRules.spokenText(s.text), voice, pitchHz, ratePct, timeoutMs = 6_000, maxAttempts = 2) },
                synthPool)
            // A failed PREFETCH must mark Edge down. Before, the failed
            // future just sat in the cache, edgeHealthy stayed true, and
            // playback flipped Edge/Voice 1 segment to segment depending
            // on which prefetches happened to succeed — the intermittent
            // vocals Ku reported. Now: evict + down + cooldown probe;
            // Voice 1 reads consistently until Edge proves healthy again.
            f.whenComplete { _, err ->
                if (err != null) main.post {
                    if (audioCache[key] === f) {
                        audioCache.remove(key); audioCacheGen.remove(key)
                    }
                    // Stale generation (prefetched before a jump/pause):
                    // its failure says nothing about Edge NOW, so it
                    // must not mark Edge down or extend the cooldown.
                    if (useEdgeTts && createdGen == gen) markEdgeDown(edgeErrorDetail(err))
                }
            }
            f
        }
    }

    /** Unwrap future wrappers so the status shows the real failure (HTTP status etc.). */
    private fun edgeErrorDetail(err: Throwable?): String {
        var e = err
        while (e?.cause != null && e.cause !== e) e = e.cause
        val msg = e?.message?.takeIf { it.isNotBlank() } ?: e?.javaClass?.simpleName ?: "unknown"
        return msg.take(160)
    }

    /** Cancel queued/incomplete Edge prefetches from an older playback
     *  generation so they stop occupying the 2 synth threads ahead of
     *  the new location's prefetches. Completed audio stays cached
     *  (jumping back reuses it). Running syntheses cannot be
     *  interrupted, but their failures are generation-guarded. */
    private fun cancelStalePrefetches(cancelAll: Boolean = false) {
        val it = audioCache.entries.iterator()
        while (it.hasNext()) {
            val (key, f) = it.next()
            if (!f.isDone && (cancelAll || audioCacheGen[key] != gen)) {
                f.cancel(false)
                it.remove(); audioCacheGen.remove(key)
            }
        }
    }

    /** Background Edge prefetch: upcoming segments + next narrator segment.
     *  Starts at i+1: segment i is already speaking (Voice 1 or cached
     *  Edge), synthesising it again only wastes the two synth threads and
     *  starves the segments that actually need to be ready. */
    private fun prefetchEdge(i: Int) {
        if (!edgeHealthy || !isChineseLocale) return
        for (k in (i + 1)..minOf(segs.lastIndex, i + 3)) {
            if (segs[k].dialogue) ensureSpeakerAndAssign(segs[k].speaker)
            runCatching { edgeAudio(k) }
        }
        val nextNarr = (i + 1..minOf(segs.lastIndex, i + 6))
            .firstOrNull { segs[it].kai || segs[it].speaker.isEmpty() }
        if (nextNarr != null) runCatching { edgeAudio(nextNarr) }
    }

    private fun playEdge(i: Int, g: Int) {
        voiceLine = "Edge"
        // Prefetch next segment AND the next narrator segment, so switching
        // back to the narrator after an NPC line is instant (cached audio).
        if (i + 1 <= segs.lastIndex) runCatching { edgeAudio(i + 1) }
        val nextNarr = (i + 1..minOf(segs.lastIndex, i + 6))
            .firstOrNull { segs[it].kai || segs[it].speaker.isEmpty() }
        if (nextNarr != null && nextNarr != i + 1) runCatching { edgeAudio(nextNarr) }
        actualVoiceName = edgeVoiceFor(charOf(segs[i]))
        edgePendingSeg = i; edgePendingGen = g
        // Watchdog: Edge timeout -> Google IMMEDIATELY for this segment
        // (no silent gap), background probe watches for Edge recovery.
        main.postDelayed({
            if (g == gen && speaking && edgePendingSeg == i && edgePendingGen == g) {
                edgePendingSeg = -1
                audioCache.remove(edgeAudioKey(i)); audioCacheGen.remove(edgeAudioKey(i))
                markEdgeDown("timeout")
                speakGoogle(i, g, null)
            }
        }, 4_000L)
        edgeAudio(i).whenComplete { bytes, err ->
            main.post {
                if (g != gen || !speaking) return@post
                if (edgePendingSeg != i || edgePendingGen != g) return@post  // watchdog already switched
                edgePendingSeg = -1
                if (err != null || bytes == null || bytes.isEmpty()) {
                    audioCache.remove(edgeAudioKey(i)); audioCacheGen.remove(edgeAudioKey(i))
                    markEdgeDown(edgeErrorDetail(err))
                    speakGoogle(i, g, null)
                } else {
                    edgeFailStreak = 0; edgeHealthy = true; status = ""
                    // MP3 decode error: Google for this segment; if that
                    // also fails googleError() skips to the next segment.
                    // Playback watchdog: MediaPlayer onCompletion
                    // sometimes never arrives; after the MP3 duration
                    // (+grace, or a text-length estimate) re-read this
                    // segment on Google instead of stalling silently.
                    // Cancelled by completion/error below and by
                    // pause/stop/jump.
                    playMp3(bytes,
                        onError = {
                            cancelPlaybackWatchdog()
                            if (g == gen && speaking) speakGoogle(i, g, null)
                        },
                        onStarted = { durationMs ->
                            if (g == gen && speaking) armPlaybackWatchdog(
                                i, g,
                                ReaderRules.mediaPlaybackWatchdogMs(
                                    durationMs, segs[i].text, userRate),
                                isGoogle = false,
                            ) {
                                stopPlayer()
                                markEdgeDown("playback timeout")
                                speakGoogle(i, g, null)
                            }
                        }) {
                        cancelPlaybackWatchdog()
                        if (g == gen && speaking) advance(i)
                    }
                }
            }
        }
    }

    private fun playMp3(
        bytes: ByteArray,
        onError: (() -> Unit)? = null,
        onStarted: ((Int) -> Unit)? = null,
        onDone: () -> Unit,
    ) {
        stopPlayer()
        val mp = MediaPlayer()
        player = mp
        runCatching {
            mp.setDataSource(object : MediaDataSource() {
                override fun readAt(pos: Long, buf: ByteArray, off: Int, size: Int): Int {
                    if (pos >= bytes.size) return -1
                    val n = minOf(size, bytes.size - pos.toInt())
                    System.arraycopy(bytes, pos.toInt(), buf, off, n)
                    return n
                }
                override fun getSize(): Long = bytes.size.toLong()
                override fun close() {}
            })
            // Identity guard: a late completion/error from a player
            // the watchdog (or a jump) already stopped must not
            // advance/re-read over the segment now playing.
            mp.setOnCompletionListener { if (player === mp) onDone() }
            mp.setOnErrorListener { _, _, _ ->
                if (player === mp) (onError ?: onDone)(); true
            }
            mp.prepare()
            mp.start()
            onStarted?.invoke(runCatching { mp.duration }.getOrDefault(-1))
        }.onFailure { (onError ?: onDone)() }
    }

    private fun stopPlayer() {
        player?.let { runCatching { it.stop() }; runCatching { it.release() } }
        player = null
    }

    // ---- Kokoro local neural TTS playback ----------------------------------

    private fun buildKokoroTrack(sampleRate: Int): AudioTrack {
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_FLOAT,
        ).coerceAtLeast(sampleRate / 2 * 4)
        return AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(minBuf)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
    }

    private fun stopKokoro() {
        kokoroFuture?.cancel(true)
        kokoroFuture = null
        synchronized(kokoroTrackLock) {
            kokoroTrack?.let {
                runCatching { it.pause() }
                runCatching { it.flush() }
                runCatching { it.stop() }
                runCatching { it.release() }
            }
            kokoroTrack = null
        }
    }

    private fun playKokoro(i: Int, g: Int, voice: KokoroVoice) {
        val s = segs.getOrNull(i) ?: return
        val c = charOf(s)
        val (_, rate) = prosody(c)
        val speed = (rate * (if (s.kai) 0.85f else 1f) * (if (s.soft) 0.9f else 1f) * userRate).coerceIn(0.5f, 2.5f)
        val spoken = ReaderRules.spokenText(s.text)
        voiceLine = "Kokoro 本機"
        actualVoiceName = voice.voiceName
        if (!kokoro.ready) status = "Kokoro 模型載入中（首次較久）…"
        kokoroFuture = kokoroPool.submit {
            var track: AudioTrack? = null
            try {
                if (!kokoro.init()) {
                    val reason = kokoro.failure.ifBlank { "未知錯誤" }
                    main.post {
                        if (g != gen || !speaking) return@post
                        refreshEngineInfo()
                        status = "Kokoro 無法使用（$reason），改用本機 Google 聲音，不是選的 ${voice.id}"
                        speakGoogle(i, g, null)
                    }
                    return@submit
                }
                if (g != gen || !speaking || Thread.currentThread().isInterrupted) return@submit
                main.post {
                    if (g != gen) return@post
                    refreshEngineInfo()
                    if (status.startsWith("Kokoro 模型載入中")) status = ""
                }
                val sr = kokoro.sampleRate
                var wrote = false
                kokoro.generateWithCallback(spoken, sid = voice.sid, speed = speed) { chunk ->
                    if (g != gen || !speaking || Thread.currentThread().isInterrupted) return@generateWithCallback false
                    val t = synchronized(kokoroTrackLock) {
                        if (g != gen || !speaking) return@synchronized null
                        track ?: buildKokoroTrack(sr).also { created ->
                            created.play()
                            track = created
                            kokoroTrack = created
                        }
                    } ?: return@generateWithCallback false
                    val ok = runCatching {
                        t.write(chunk, 0, chunk.size, AudioTrack.WRITE_BLOCKING) >= 0
                    }.getOrDefault(false)
                    if (ok) wrote = true
                    ok
                }
                if (g == gen && speaking && !Thread.currentThread().isInterrupted) {
                    if (!wrote) {
                        main.post {
                            if (g != gen || !speaking) return@post
                            status = "Kokoro 產生音訊為空，改用本機 Google 聲音，不是選的 ${voice.id}"
                            speakGoogle(i, g, null)
                        }
                    } else {
                        main.post { if (g == gen && speaking) advance(i) }
                    }
                }
            } catch (e: Throwable) {
                if (g == gen && speaking && !Thread.currentThread().isInterrupted) {
                    main.post {
                        if (g != gen || !speaking) return@post
                        status = "Kokoro 播放失敗（${e.message ?: e.javaClass.simpleName}），改用本機 Google 聲音，不是選的 ${voice.id}"
                        speakGoogle(i, g, null)
                    }
                }
            } finally {
                synchronized(kokoroTrackLock) {
                    track?.let {
                        runCatching { it.stop() }
                        runCatching { it.release() }
                        if (kokoroTrack === it) kokoroTrack = null
                    }
                }
            }
        }
    }

    private fun previewKokoro(g: Int, text: String, voice: KokoroVoice, c: CharacterVoice) {
        val (_, rate) = prosody(c)
        val speed = (rate * userRate).coerceIn(0.5f, 2.5f)
        voiceLine = "Kokoro 本機"
        actualVoiceName = voice.voiceName
        status = if (kokoro.ready) "Kokoro 試聽合成中：${voice.id}…" else "Kokoro 模型載入中（首次較久）…"
        kokoroFuture = kokoroPool.submit {
            var track: AudioTrack? = null
            try {
                if (!kokoro.init()) {
                    val reason = kokoro.failure.ifBlank { "未知錯誤" }
                    main.post {
                        if (g != gen) return@post
                        refreshEngineInfo()
                        status = "Kokoro 試聽失敗（$reason），改播本機 Google 聲音，不是選的 ${voice.id}"
                        previewGoogle(g, 0)
                    }
                    return@submit
                }
                if (g != gen || Thread.currentThread().isInterrupted) return@submit
                val sr = kokoro.sampleRate
                kokoro.generateWithCallback(text, sid = voice.sid, speed = speed) { chunk ->
                    if (g != gen || Thread.currentThread().isInterrupted) return@generateWithCallback false
                    val t = synchronized(kokoroTrackLock) {
                        if (g != gen) return@synchronized null
                        track ?: buildKokoroTrack(sr).also { created ->
                            created.play()
                            track = created
                            kokoroTrack = created
                        }
                    } ?: return@generateWithCallback false
                    runCatching {
                        t.write(chunk, 0, chunk.size, AudioTrack.WRITE_BLOCKING) >= 0
                    }.getOrDefault(false)
                }
                main.post {
                    if (g != gen) return@post
                    refreshEngineInfo()
                    if (status.startsWith("Kokoro 試聽") || status.startsWith("Kokoro 模型")) status = ""
                }
            } catch (e: Throwable) {
                if (g == gen && !Thread.currentThread().isInterrupted) {
                    main.post {
                        if (g != gen) return@post
                        status = "Kokoro 試聽失敗（${e.message ?: e.javaClass.simpleName}），改播本機 Google 聲音，不是選的 ${voice.id}"
                        previewGoogle(g, 0)
                    }
                }
            } finally {
                synchronized(kokoroTrackLock) {
                    track?.let {
                        runCatching { it.stop() }
                        runCatching { it.release() }
                        if (kokoroTrack === it) kokoroTrack = null
                    }
                }
            }
        }
    }

    // ---- Google / system playback ------------------------------------------

    private fun speakGoogle(i: Int, g: Int, forcedVoice: Voice?) {
        voiceLine = "本機聲音"
        val s = segs.getOrNull(i) ?: return
        if (!ready) { advance(i); return }
        val c = charOf(s)
        (forcedVoice ?: pickVoice(c))?.let { v ->
            actualVoiceName = v.name
            // Narrator voice is the cached default: only touch tts.voice
            // when it actually changes, so NPC -> narrator switch is instant.
            if (v.name != lastGoogleVoiceName) {
                if (runCatching { tts.voice = v }.isSuccess) lastGoogleVoiceName = v.name
            }
        }
        val (pitch, rate) = prosody(c)
        // 心道/心想： narrator, softer + slightly slower.
        tts.setPitch(if (s.soft) pitch * 0.92f else pitch)
        tts.setSpeechRate((rate * (if (s.kai) 0.85f else 1f) *
            (if (s.soft) 0.9f else 1f) * userRate).coerceIn(0.3f, 3f))
        // QUEUE_FLUSH with a single utterance: the onDone chain drives the
        // next segment, so voice/pitch changes never disturb a queued item.
        val r = runCatching { tts.speak(ReaderRules.spokenText(s.text), TextToSpeech.QUEUE_FLUSH, null, "${g}_$i") }.getOrDefault(TextToSpeech.ERROR)
        if (r == TextToSpeech.ERROR) {
            cancelPlaybackWatchdog()
            main.post { if (g == gen && speaking) googleError(i) }
        } else {
            // Watchdog: utterance onDone sometimes never arrives.
            // Length-based timeout -> stop and advance (armGoogleWatchdog);
            // onStart re-arms it, onDone/onError/pause/stop/jump cancel it.
            armGoogleWatchdog(i, g)
        }
    }

    // ---- voice preview -------------------------------------------------------

    /** Audition: speak a sample line with this character's current voice.
     *  Screen hook: call from a 試聽 button next to each character / voice. */
    fun previewCharacter(c: CharacterVoice, displayName: String = c.name) {
        val sample = "你好，我是${displayName.substringBefore("（")}，這是我的聲音。"
        val clean = ReaderRules.sanitizeCharacterVoice(c)
        // Edge-fixed characters preview through Edge, never their
        // Google fallback (Ku: 石破天選了雲夏，試聽卻是 Google ccc).
        preview(sample, clean, forceEdge = ReaderRules.previewUsesEdge(
            clean.voiceName, assignedEngine[c.name], EdgeTtsClient.voices))
    }

    /** Audition a named voice from [voiceOptions]; Edge names preview via
     *  Edge and Google names via Google, whichever engine is selected. */
    fun previewVoice(voiceName: String) {
        val c = narrator.copy(voiceName = voiceName)
        preview("你好，這是試聽的聲音，聽聽看合不合適。", c,
            forceEdge = voiceName in EdgeTtsClient.voices)
    }

    /** Audition a picker entry. */
    fun previewVoice(option: VoiceOption) = previewVoice(option.name)

    private fun preview(text: String, c: CharacterVoice, forceEdge: Boolean? = null) {
        gen++; speaking = false; cancelPlaybackWatchdog()
        stopPlayback(); cancelStalePrefetches()
        val g = gen
        previewText = text; previewChar = c
        val kokoroVoice = KokoroVoiceCatalog.byVoiceName(c.voiceName)
        if (kokoroVoice != null) {
            previewKokoro(g, text, kokoroVoice, c)
            return
        }
        if (forceEdge == true) { edgeFailStreak = 0; edgeRetryAt = 0L }   // explicit Edge audition: retry
        if (forceEdge ?: false) {   // Google main; Edge only for explicit Edge voice audition
            val (pitch, rate) = prosody(c)
            val pitchHz = ((pitch - 1f) * 50f).roundToInt().coerceIn(-50, 100)
            val ratePct = ((rate * userRate - 1f) * 100f).roundToInt().coerceIn(-50, 100)
            val voice = edgeVoiceFor(c)
            CompletableFuture.supplyAsync({ EdgeTtsClient.synthesize(text, voice, pitchHz, ratePct, timeoutMs = 8_000, maxAttempts = 2) }, synthPool)
                .whenComplete { bytes, err ->
                    main.post {
                        if (g != gen) return@post
                        if (err == null && bytes != null && bytes.isNotEmpty())
                            playMp3(bytes, onError = { if (g == gen) previewGoogle(g, 0) }) {}
                        else {
                            // Never leave 試聽 silent: Google now, but do not
                            // disable Edge for the session on one failure.
                            markEdgeDown(edgeErrorDetail(err))
                            status = "Edge 試聽連不上（${edgeErrorDetail(err)}），" +
                                "改播本機 Google 聲音，不是選的那把"
                            previewGoogle(g, 0)
                        }
                    }
                }
        } else previewGoogle(g, 0)
    }

    /** Google preview with a voice fallback chain. A character's assigned
     *  voice may be an unavailable/network voice that errors silently
     *  (narrator audible, characters mute); retry narrator voice, then a
     *  local voice, then the engine default at neutral pitch. */
    private fun previewGoogle(g: Int, attempt: Int) {
        if (g != gen) return
        val c = previewChar ?: narrator
        if (!ready) { status = "TTS 引擎尚未就緒，稍後再試聽"; return }
        val (pitch, rate) = prosody(c)
        val isNarratorPreview = c.name == narrator.name
        val voice: Voice? = when (attempt) {
            // Preview fallback is LOCAL only (Ku: 試聽之後都是
            // network，配對不正確): a network voice can stall
            // silent and never matches the label. A manual Google
            // network pick is the one exception -- that IS the
            // picked voice, previewed as itself.
            0 -> pickVoice(c)?.takeIf {
                !it.isNetworkConnectionRequired ||
                    it.name == ReaderRules.sanitizeCharacterVoice(c).voiceName
            }
            // Voice 1 fallback only when previewing the narrator;
            // characters never preview in the reserved voice.
            1 -> if (isNarratorPreview) narratorLocalVoice()
                 else (if (isChineseLocale) chinesePool + pool else pool)
                     .distinctBy { it.name }
                     .firstOrNull { !it.isNetworkConnectionRequired && !isCantonese(it) &&
                         !ReaderRules.isReservedNarratorVoice(it.name) }
            2 -> (if (isChineseLocale) chinesePool + pool else pool)
                .distinctBy { it.name }
                .firstOrNull { !it.isNetworkConnectionRequired && !isCantonese(it) &&
                    (isNarratorPreview || !ReaderRules.isReservedNarratorVoice(it.name)) }
            else -> null                                                // engine default
        }
        if (attempt > 3) { status = "試聽失敗：沒有可用的中文聲音"; return }
        if (voice != null) {
            val ok = runCatching { tts.voice = voice }.isSuccess
            if (!ok) { previewGoogle(g, attempt + 1); return }
        } else if (attempt == 3) {
            runCatching { tts.voice = tts.defaultVoice }
        } else { previewGoogle(g, attempt + 1); return }
        // Never silently substitute: if an Edge voice was asked for
        // and Google is speaking instead, say so with the actual
        // voice name, so 試聽 never pretends to be the picked voice.
        val wantedEdge = c.voiceName?.takeIf { it in EdgeTtsClient.voices }
            ?: assignedEdge[c.name]?.takeIf { assignedEngine[c.name] == "Edge" }
        if (wantedEdge != null) {
            status = "Edge 試聽連不上，這次聽到的是本機 Google " +
                "${voice?.name ?: "預設聲音"}，不是選的 $wantedEdge"
        }
        tts.setPitch(if (attempt >= 3) 1f else pitch)
        tts.setSpeechRate((rate * userRate).coerceIn(0.3f, 3f))
        val r = runCatching {
            tts.speak(previewText, TextToSpeech.QUEUE_FLUSH, null, "preview_${g}_$attempt")
        }.getOrDefault(TextToSpeech.ERROR)
        if (r == TextToSpeech.ERROR) main.post { previewGoogle(g, attempt + 1) }
    }

    private fun stopPlayback() {
        stopPlayer()
        stopKokoro()
        if (ready) runCatching { tts.stop() }
    }

    fun pause() {
        speaking = false; gen++; edgePendingSeg = -1
        cancelPlaybackWatchdog(); stopPlayback(); cancelStalePrefetches()
    }
    fun resume() { playFrom(cur) }
    fun next() = playFrom(cur + 1)
    fun prev() = playFrom(cur - 1)
    fun restartIfSpeaking() { if (speaking) playFrom(cur) }
    fun stop() {
        speaking = false; active = false; gen++; edgePendingSeg = -1
        cancelPlaybackWatchdog(); stopPlayback(); cancelStalePrefetches()
        actualVoiceName = null
    }
    fun shutdown() {
        stop()
        kokoro.release()
        kokoroPool.shutdownNow()
        if (ready) runCatching { tts.shutdown() }
    }

    fun updateCharacter(c: CharacterVoice) {
        val locked = ReaderRules.sanitizeCharacterVoice(c).copy(locked = true)
        if (c.name == narrator.name) narrator = locked
        registry[c.name] = locked
        val i = characters.indexOfFirst { it.name == c.name }
        if (i >= 0) characters[i] = locked
        bookCast = if (bookCast.any { it.name == c.name })
            bookCast.map { if (it.name == c.name) locked else it }
            else if (c.name == narrator.name) bookCast else bookCast + locked
        // Persist immediately: manual picks must survive reopen.
        onCharacterUpdated?.invoke(locked)
        refreshEngineInfo()
        // A manual Edge pick clears the Edge cooldown: the next
        // preview/segment must try the picked voice, not stay on
        // the Google fallback from an earlier failure (Ku).
        if (locked.voiceName in EdgeTtsClient.voices) {
            edgeFailStreak = 0; edgeRetryAt = 0L
        }
        assignVoices(); refreshCurrentChapterCharacters()
    }

    /** 重設 one character to defaults: clears voice/pitch overrides and
     *  re-infers gender/age (narrator back to Voice 1 / 曉臻 default). */
    fun resetCharacter(name: String) {
        val fresh = if (name == narrator.name) {
            registry.remove(narrator.name)
            CharacterVoice("說書人", Gender.FEMALE, Age.ADULT).also { narrator = it }
        } else {
            traits(name).let { CharacterVoice(name, it.first, it.second) }
        }
        registry[fresh.name] = fresh
        val i = characters.indexOfFirst { it.name == name }
        if (i >= 0) characters[i] = fresh
        bookCast = bookCast.map { if (it.name == name) fresh else it }
        assignVoices(); refreshCurrentChapterCharacters()
        onCharacterUpdated?.invoke(fresh.copy(locked = true))
        refreshEngineInfo()
        status = "已重設 ${fresh.name.substringBefore("（")} 為預設"
    }

    /** 重設 every character (and the narrator) to defaults. */
    fun resetAllCharacters() {
        characters.map { it.name }.forEach { name ->
            if (name != narrator.name) {
                val fresh = traits(name).let { CharacterVoice(name, it.first, it.second) }
                registry[name] = fresh
                val i = characters.indexOfFirst { it.name == name }
                if (i >= 0) characters[i] = fresh
            }
        }
        resetCharacter(narrator.name)
        refreshCurrentChapterCharacters()
        status = "已重設所有角色語音為預設"
    }

    // ---------------------------------------------------------------- narrator

    /** Fixed narrator (Ku, 2026-12-15): always 說書人, Voice 1 local /
     *  曉臻 on Edge. No author-gender check, no author suffix in the name.
     *  A manual (locked) narrator pick is preserved across chapters. */
    private fun narratorDefault(): CharacterVoice {
        registry.values.firstOrNull { it.locked && it.name.startsWith("說書人") }
            ?.let { return it.copy(name = "說書人") }
        return CharacterVoice("說書人", Gender.FEMALE, Age.ADULT)
    }

    // ---------------------------------------------------------------- analysis

    private val quotes = mapOf('「' to '」', '『' to '』', '“' to '”', '"' to '"', '＂' to '＂')

    private var lastSpeaker: String? = null
    private var prevSpeaker: String? = null
    private val recent = ArrayList<String>()   // most-recent-first speaker names

    fun analyze(text: String): List<Segment> {
        val out = ArrayList<Segment>()
        lastSpeaker = null; prevSpeaker = null; recent.clear()
        var i = 0
        var narrStart = 0
        var lastDialogueEnd = -10_000
        while (i < text.length) {
            val closer = quotes[text[i]]
            if (closer != null) {
                val j = text.indexOf(closer, i + 1)
                if (j > i && j - i <= 800) {
                    // Quoted terms/citations are narration, not another person speaking.
                    // Dialogue needs a speech attribution, or a sentence-like quote in an exchange.
                    val inner = text.substring(i + 1, j)
                    val before = text.substring(maxOf(0, i - 40), i)
                        .substringAfterLast('。').substringAfterLast('！').substringAfterLast('？').substringAfterLast('\n')
                    val after = text.substring(j + 1, minOf(text.length, j + 41))
                    // Ku's dialogue rule: character voice ONLY for
                    // speech-verb + colon + 「」 (說道：「…」). No colon
                    // before the quote = narrator reads it, however
                    // sentence-like the quote is. 心道/心想：「…」 is
                    // the narrator, softly. English books are
                    // narrator-only for the whole book.
                    val cjkQuote = text[i] == '「' || text[i] == '『'
                    val attributed = !cjkQuote && !narratorOnly &&
                        (findSubject(before, fromEnd = true) != null ||
                            findSubject(after, fromEnd = false) != null)
                    val sentenceLike = inner.any { it in "。！？!?" }
                    val exchange = i - lastDialogueEnd < 40 && lastSpeaker != null
                    val kind = ReaderRules.classifyQuote(
                        before, text[i], narratorOnly, attributed,
                        sentenceLike, inner.length, exchange)
                    val thought = kind == ReaderRules.QuoteKind.THOUGHT
                    if (kind == ReaderRules.QuoteKind.NARRATION) { i = j + 1; continue }
                    addSentences(out, text, narrStart, i, "", false)
                    if (thought) {
                        addSentences(out, text, i + 1, j, "", false, soft = true)
                        lastDialogueEnd = j; i = j + 1; narrStart = i
                        continue
                    }
                    val sp = attribute(text, i, j, i - lastDialogueEnd)
                    addSentences(out, text, i + 1, j, sp, true)
                    if (sp.isNotEmpty()) {
                        if (sp != lastSpeaker) { prevSpeaker = lastSpeaker; lastSpeaker = sp }
                        recent.remove(sp); recent.add(0, sp)
                    }
                    lastDialogueEnd = j; i = j + 1; narrStart = i
                    continue
                }
            }
            i++
        }
        addSentences(out, text, narrStart, text.length, "", false)
        return mergeShortSegments(out)
    }

    /** English narration was too snappy (Ku): fragments of a few
     *  words each got their own utterance + pause. Merge adjacent
     *  same-speaker segments when either side is under ~8 words
     *  (English only; Chinese segmentation is unchanged). */
    private fun mergeShortSegments(segsIn: List<Segment>): List<Segment> {
        if (segsIn.size < 2) return segsIn
        fun words(t: String) = t.split(Regex("\\s+")).count { it.any { ch -> ch.isLetterOrDigit() } }
        fun english(t: String) = t.any { it in 'a'..'z' || it in 'A'..'Z' }
        val out = ArrayList<Segment>()
        for (seg in segsIn) {
            val prev = out.lastOrNull()
            if (prev != null && prev.speaker == seg.speaker && prev.dialogue == seg.dialogue &&
                prev.kai == seg.kai && prev.soft == seg.soft &&
                english(prev.text + seg.text) &&
                (words(prev.text) < 8 || words(seg.text) < 8) &&
                prev.text.length + seg.text.length <= 320) {
                out[out.lastIndex] = prev.copy(end = seg.end,
                    text = (prev.text + " " + seg.text).replace(Regex("\\s+"), " ").trim())
            } else out.add(seg)
        }
        return out
    }

    private fun addSentences(out: MutableList<Segment>, t: String, from: Int, to: Int, speaker: String, dlg: Boolean, soft: Boolean = false) {
        for (range in ReaderRules.sentenceRanges(t, from, to)) {
            val a = range.first; val b = range.last + 1
            val raw = t.substring(a, b)
            val kai = kaiRanges.any { a <= it.last && b > it.first }
            // Kai/poetry is narrator-only, even if it contains quotes.
            // English-book narrator-only likewise forces the narrator.
            val sp = if (kai || narratorOnly) "" else speaker
            out.add(Segment(a, b, raw.trim().replace(Regex("\\s+"), " "),
                sp, dlg && !kai && !narratorOnly, kai, soft))
        }
    }

    // ---- speaker attribution ---------------------------------------------------------------

    // A speech verb only counts when it directly introduces/closes the quote (說：/說道，/問道。),
    // not inside words like 說明/說話/笑容.
    // 曰 is the classical 說道 (子牙曰：「…」), including compounds 答曰/對曰/奏曰.
    private val zhVerb = Regex("(?:冷笑著?說|苦笑著?說|笑著說|說道|说道|問道|问道|答道|笑道|嘆道|叹道|歎道|喊道|叫道|罵道|骂道|喝道|怒道|驚呼|惊呼|心道|心想|暗想|默想|想道|沉聲道|低聲道|低語|低语|喃喃道?|說著|說完|勸道|劝道|勸說|劝说|應道|应道|問起|答覆|回答|回道|接道|續道|補充道|答曰|對曰|对曰|奏曰|諫曰|谏曰|歎曰|嘆曰|叹曰|笑曰|怒曰|喝曰|[說说道問问答曰喊叫罵骂嚷喝吼勸劝])(?=\\s*[：:「『“\"，。、]|\\s*\$)")
    private val enVerbs = "said|asked|replied|whispered|shouted|muttered|murmured|cried|exclaimed|answered|added|laughed|sighed|called|snapped|growled"
    private val enSubj1 = Regex("([A-Z][a-z]+|[Hh]e|[Ss]he|[Tt]he (?:old |young |little )?[a-z]+)\\s+(?:\\w+ly\\s+)?(?:$enVerbs)\\b")
    private val enSubj2 = Regex("\\b(?:$enVerbs)\\s+([A-Z][a-z]+|he|she|the (?:old |young |little )?[a-z]+)")
    private val splitter = Regex("[，。、：:；;！？!?\\s「」『』“”\"]")

    private fun countOccurrences(text: String, name: String): Int {
        if (name.isEmpty()) return 0
        var n = 0; var from = 0
        while (true) {
            val k = text.indexOf(name, from)
            if (k < 0) return n
            n++; from = k + name.length
        }
    }

    private fun attribute(t: String, i: Int, j: Int, gap: Int): String {
        val before = t.substring(maxOf(0, i - 40), i).let { w ->
            w.substring(w.indexOfLast { it in "。！？!?\n」』”" } + 1)
        }
        val after = t.substring(j + 1, minOf(t.length, j + 41)).let { w ->
            val e = w.indexOfFirst { it in "。！？!?\n「『“" }
            if (e >= 0) w.substring(0, e) else w
        }
        // Ku's pattern first: boundary + cast name + blah + 道 +
        // ：「」 (石破天奇道 / 貝海石勸道). Cast = allowed/registry
        // + known speakers; courtesy aliases count as their full
        // name via resolve().
        // Generic script-variant matching (Ku: 丁璫/丁当): cast
        // names match in either 繁體 or 簡體 display.
        val patternVariants = castVariants(((allowedSpeakers ?: registry.keys) +
            ReaderRules.knownSpeakerGender.keys + aliasMap.keys)
            .filter { it.length >= 2 })
        ReaderRules.boundaryCastSpeaker(t, i, patternVariants.keys)
            ?.let { return resolve(patternVariants[it] ?: it) }
        val subj = findSubject(before, fromEnd = true) ?: findSubject(after, fromEnd = false)
        if (subj != null) return resolve(subj)
        // Segment-to-cast match: a known cast name right before the
        // quote is the speaker even when subject parsing misses it
        // (Ku: 貝海石勸道：「…」 showed 路人26 although 貝海石 was
        // already in the cast list — 勸道 was missing from zhVerb,
        // and the live segment never consulted the cast). Closest
        // name to the quote wins; longer name breaks ties.
        val castVariants = castVariants(((allowedSpeakers ?: registry.keys) +
            ReaderRules.knownSpeakerGender.keys)
            .filter { it.length >= 2 && !it.startsWith("路人") })
        val castHit = castVariants.keys
            .map { it to before.lastIndexOf(it) }
            .filter { it.second >= 0 }
            .maxWithOrNull(compareBy({ it.second + it.first.length }, { it.first.length }))
            ?.first
        if (castHit != null) return resolve(castVariants[castHit] ?: castHit)
        // Verb+colon+「」 but no confident name: unknown dialogue
        // (Ku: 路人1/2/3/4 retired, gender unguessable). Quick
        // exchange may still alternate with a NAMED previous
        // speaker; otherwise the other-narrator-voice fallback.
        if (gap < 40 && prevSpeaker != null &&
            !ReaderRules.isUnknownDialogue(prevSpeaker!!) &&
            !ReaderRules.isPasserby(prevSpeaker!!) &&
            (allowedSpeakers == null || prevSpeaker in allowedSpeakers!!))
            return prevSpeaker!!
        return ReaderRules.UNKNOWN_DIALOGUE_NAME
    }

    private fun passerbyName(n: Int): String = ReaderRules.passerbyName(n)
    private fun nextPasserby(gender: Gender = Gender.NEUTRAL, age: Age = Age.ADULT): String {
        val name = passerbyName(passerbyCount++)
        registry.getOrPut(name) { CharacterVoice(name, gender, age) }
        return name
    }
    /** Same unqualified name always maps to the same passerby label. */
    private fun passerbyFor(key: String, gender: Gender = Gender.NEUTRAL): String =
        passerbyAlias.getOrPut(key) { nextPasserby(gender) }

    private fun findSubject(w: String, fromEnd: Boolean): String? {
        if (w.isBlank()) return null
        val ms = zhVerb.findAll(w).toList().let { if (fromEnd) it.asReversed() else it }
        for (m in ms) {
            val raw = splitter.split(w.substring(0, m.range.first)).lastOrNull().orEmpty()
            val s = plainSubject(raw)
            if (s != null) return s
        }
        enSubj1.find(w)?.let { return it.groupValues[1] }
        enSubj2.find(w)?.let { return it.groupValues[1] }
        return null
    }

    private val surnames = "王李張劉陳楊黃周吳徐孫胡朱高林何郭馬羅梁宋鄭謝韓唐馮于董蕭程曹袁鄧許傅沈曾彭呂蘇盧蔣蔡賈丁魏薛葉閻余潘杜戴夏鍾汪田任姜范方石姚譚廖鄒熊金陸郝孔白崔康毛邱秦江史顧侯邵孟龍萬段雷錢湯尹黎易常武莫賀賴龔文查俞章傅錢孫李周吳鄭王馮陳褚衛蔣沈韓楊朱秦尤許何呂施張孔曹嚴華金魏陶姜戚謝鄒喻柏水竇章雲蘇潘葛奚范彭郎魯韋昌馬苗鳳花方俞任袁柳酆鮑史唐費廉岑薛雷賀倪湯滕殷羅畢郝鄔安常樂于時傅皮卞齊康伍余元卜顧孟平黃和穆蕭尹姚邵湛汪祁毛禹狄米貝明臧計伏成戴談宋茅龐熊紀舒屈項祝董梁杜阮藍閔閩席季麻強賈路婁危江童顏郭梅盛林刁鍾徐邱駱高夏蔡田樊胡凌霍虞萬支柯昝管盧莫經房裘繆干解應宗丁宣賁鄧郁單杭洪包諸左石崔吉鈕龔程嵇邢滑裴陸榮翁荀羊於惠甄麴家封芮羿儲靳汲邴糜松井段富巫烏焦巴弓牧隗山谷車侯宓蓬全郗班仰秋仲伊宮寧仇欒暴甘鈄厲戎祖武符劉景詹束龍葉幸司韶郜黎薊薄印宿白懷蒲邰從鄂索咸籍賴卓藺屠蒙池喬陰鬱胥能蒼雙聞莘黨翟譚貢勞逄姬申扶堵冉宰酈雍郤璩桑桂濮牛壽通邊扈燕冀郟浦尚農溫別莊晏柴瞿閻充慕連茹習宦艾魚容向古易慎戈廖庾終暨居衡步都耿滿弘匡國文寇廣祿闕東歐殳沃利蔚越夔隆師鞏厙聶晁勾敖融冷訾辛闞那簡饒空曾毋沙乜養鞠須豐巢關蒯相查後荊紅游竺權逯蓋益桓公"
    private val roleSuffix = listOf("老師", "先生", "小姐", "姑娘", "夫人", "公子", "少年", "少女", "老人", "老者", "婆婆", "爺爺", "奶奶", "媽媽", "爸爸", "哥哥", "姐姐", "弟弟", "妹妹", "叔叔", "阿姨", "和尚", "道士", "將軍", "皇帝", "公主", "皇后", "校長", "主任", "同學")
    private val notNames = listOf("故意", "忽然", "突然", "大家", "有人", "眾人", "時候", "這時", "此時", "現在", "後來", "然後", "於是", "因為", "所以", "但是", "不過", "雖然", "如果", "已經", "還是", "只是", "真是", "怎麼", "什麼", "為何", "是否", "沒有", "不是", "一個", "這個", "那個", "自己", "別人", "心中", "心裡", "臉上", "眼中", "口中", "手裡", "身邊", "旁邊", "面前", "背後", "故事", "作者", "讀者", "記者", "編者", "譯者", "學生們", "人們", "女子們")
    /** Courtesy names （字號） common in classical novels/biographies, merged
     *  into the full name: 子牙曰 is 姜子牙 speaking. All male. */
    private val courtesyAliases = mapOf(
        "子牙" to "姜子牙", "孔明" to "諸葛亮", "玄德" to "劉備", "孟德" to "曹操",
        "雲長" to "關羽", "翼德" to "張飛", "子龍" to "趙雲", "公瑾" to "周瑜",
        "仲謀" to "孫權", "奉先" to "呂布", "伯約" to "姜維", "士元" to "龐統",
        "孝直" to "法正", "文若" to "荀彧", "仲達" to "司馬懿", "伯符" to "孫策",
        "漢升" to "黃忠", "孟起" to "馬超", "文遠" to "張遼", "公台" to "陳宮",
        "元直" to "徐庶", "子敬" to "魯肅", "子義" to "太史慈", "興霸" to "甘寧",
        "幼平" to "周泰", "子明" to "呂蒙", "伯言" to "陸遜", "太白" to "李白",
        "子美" to "杜甫", "樂天" to "白居易", "退之" to "韓愈", "子厚" to "柳宗元",
        "永叔" to "歐陽修", "子瞻" to "蘇軾", "介甫" to "王安石", "君實" to "司馬光",
    )

    private val femGivenChars = "柔婉婷娜娟妍嫣嬌娇媚嫻娴淑貞贞靜静慧敏莉萍芳芬蘭兰梅菊蓮莲桃杏櫻樱霞艷艳麗丽佳怡欣悅悦夢梦詩诗琴瑤瑶琪琳璇璐瓊琼翠碧紅红紫雅秀香甜蜜"

    private fun plausibleName(s: String): Boolean =
        s.length in 2..4 && !notNames.any { s.contains(it) } &&
            (s in ReaderRules.knownSpeakerGender ||
                // Royal/title subjects: 紂王/武王/王后/貴妃/太子…
                (s.length in 2..3 && s.last() in "王后妃姬帝君侯將帥") ||
                s in courtesyAliases || s in courtesyAliases.values ||
                s.first() in surnames || roleSuffix.any { s.endsWith(it) } ||
                (s.length in 2..3 && s.last() in femGivenChars) ||
                (zhElder + zhChild + zhYoung + zhFemale + zhMale).any { s == it })

    /** Plain speaker detection only: the subject as written must itself be
     *  a plausible name. No trimming of glued function words, no guessing
     *  (glued subjects simply do not qualify; narrator reads those lines).
     *  Robust role identification is deferred to a later design. */
    private fun plainSubject(raw: String): String? {
        val s = raw.trim()
        if (s == "他" || s == "她") return s
        if (s.any { it.code < 128 }) return s.takeIf { it.length in 2..20 }
        return if (plausibleName(s)) s else null
    }

    // ---- traits -------------------------------------------------------------------------------

    private val zhElder = listOf("老者", "老人", "老翁", "老頭", "老头", "老爺", "老爷", "老太", "老嫗", "老妇", "老婆", "婆婆", "爺爺", "爷爷", "奶奶", "長老", "长老", "老夫", "老朽", "祖", "翁", "叟")
    private val zhChild = listOf("孩子", "小孩", "孩童", "童", "娃", "小鬼", "幼", "小朋友", "寶寶", "宝宝", "小女孩", "小男孩")
    private val zhYoung = listOf("少年", "少女", "青年", "年輕", "年轻", "姑娘", "公子", "小夥子", "小伙子", "丫鬟", "丫头", "丫頭")
    private val zhFemale = listOf("少女", "姑娘", "小姐", "女士", "女子", "女孩", "女童", "少婦", "少妇", "婦人", "妇人", "夫人", "媽", "妈", "母親", "母亲", "娘", "姐", "妹", "婆", "嫂", "姬", "妃", "嬸", "婶", "她", "公主", "皇后", "仙子", "尼姑", "嫗", "丫鬟", "丫头", "丫頭", "奶奶", "女")
    private val zhMale = listOf("少年", "公子", "先生", "漢子", "汉子", "男子", "男孩", "大叔", "大漢", "和尚", "道士", "父親", "父亲", "爸", "爹", "哥", "弟", "爺", "爷", "叔", "伯", "兄", "郎", "他", "皇帝", "將軍", "将军", "掌門", "掌门", "老頭", "老头", "翁", "叟", "公", "男")
    private val femSuffix = "娘姐妹婆嫂姬妃嬸婶姑嬤媽妈女"
    private val maleSuffix = "哥弟爺爷叔伯公兄郎翁父爸"
    private val enElder = setOf("old", "elder", "grandpa", "grandma", "grandfather", "grandmother")
    private val enChild = setOf("child", "kid", "little", "baby")
    private val enYoung = setOf("young", "girl", "boy", "lad", "lass")
    private val enFemale = setOf("she", "mrs", "miss", "ms", "lady", "woman", "girl", "mother", "queen", "princess", "grandma", "grandmother", "aunt")
    private val enMale = setOf("he", "mr", "sir", "man", "boy", "father", "king", "prince", "grandpa", "grandfather", "uncle", "lord")

    /** Well-known people whose gender the name alone does not reveal
     *  (查良鏞 is 金庸, the protagonist of his biography). */
    private val knownPersons = mapOf(
        "查良鏞" to Gender.MALE, "金庸" to Gender.MALE,
        "李隆基" to Gender.MALE, "唐玄宗" to Gender.MALE, "玄宗" to Gender.MALE,
        "武則天" to Gender.FEMALE, "太平公主" to Gender.FEMALE,
        "慈禧" to Gender.FEMALE, "慈禧太后" to Gender.FEMALE,
        "諸葛亮" to Gender.MALE, "孔明" to Gender.MALE, "曹操" to Gender.MALE,
        "劉備" to Gender.MALE, "孫權" to Gender.MALE, "關羽" to Gender.MALE,
        "張飛" to Gender.MALE, "趙雲" to Gender.MALE, "呂布" to Gender.MALE,
        "貂蟬" to Gender.FEMALE, "西施" to Gender.FEMALE, "王昭君" to Gender.FEMALE,
        "楊貴妃" to Gender.FEMALE, "楊玉環" to Gender.FEMALE, "花木蘭" to Gender.FEMALE,
        "岳飛" to Gender.MALE, "秦始皇" to Gender.MALE, "嬴政" to Gender.MALE,
        "漢武帝" to Gender.MALE, "劉邦" to Gender.MALE, "項羽" to Gender.MALE,
        "孔子" to Gender.MALE, "孟子" to Gender.MALE, "老子" to Gender.MALE,
        "李白" to Gender.MALE, "杜甫" to Gender.MALE, "蘇軾" to Gender.MALE,
        "蘇東坡" to Gender.MALE, "李清照" to Gender.FEMALE, "白居易" to Gender.MALE,
        "魯迅" to Gender.MALE, "周樹人" to Gender.MALE, "胡適" to Gender.MALE,
        "孫中山" to Gender.MALE, "蔣介石" to Gender.MALE, "毛澤東" to Gender.MALE,
        "周恩來" to Gender.MALE, "宋慶齡" to Gender.FEMALE, "宋美齡" to Gender.FEMALE,
        "張愛玲" to Gender.FEMALE, "林徽因" to Gender.FEMALE, "冰心" to Gender.FEMALE,
        // Full names behind the courtesy-name aliases (all male).
        "姜子牙" to Gender.MALE, "周瑜" to Gender.MALE, "姜維" to Gender.MALE,
        "龐統" to Gender.MALE, "法正" to Gender.MALE, "荀彧" to Gender.MALE,
        "司馬懿" to Gender.MALE, "孫策" to Gender.MALE, "黃忠" to Gender.MALE,
        "馬超" to Gender.MALE, "張遼" to Gender.MALE, "陳宮" to Gender.MALE,
        "徐庶" to Gender.MALE, "魯肅" to Gender.MALE, "太史慈" to Gender.MALE,
        "甘寧" to Gender.MALE, "周泰" to Gender.MALE, "呂蒙" to Gender.MALE,
        "陸遜" to Gender.MALE, "韓愈" to Gender.MALE, "柳宗元" to Gender.MALE,
        "歐陽修" to Gender.MALE, "王安石" to Gender.MALE, "司馬光" to Gender.MALE,
    )

    private fun traits(name: String): Pair<Gender, Age> {
        ReaderRules.knownSpeakerGender[name]?.let { return it to Age.ADULT }
        if (name in courtesyAliases || name in courtesyAliases.values) return Gender.MALE to Age.ADULT
        knownPersons[name]?.let { return it to Age.ADULT }
        val n = name.lowercase()
        val tok = n.split(Regex("[^a-z]+")).toSet()
        val age = when {
            zhElder.any { n.contains(it) } || tok.any { it in enElder } -> Age.ELDERLY
            zhChild.any { n.contains(it) } || tok.any { it in enChild } -> Age.CHILD
            zhYoung.any { n.contains(it) } || tok.any { it in enYoung } -> Age.YOUNG
            else -> Age.ADULT
        }
        val gender = when {
            // 閩柔/婉婷 type names: feminine given-name character wins.
            name.length in 2..3 && name.last() in femGivenChars -> Gender.FEMALE
            zhFemale.any { n.contains(it) } || tok.any { it in enFemale } -> Gender.FEMALE
            zhMale.any { n.contains(it) } || tok.any { it in enMale } -> Gender.MALE
            name.isNotEmpty() && name.last() in femSuffix -> Gender.FEMALE
            name.isNotEmpty() && name.last() in maleSuffix -> Gender.MALE
            else -> Gender.NEUTRAL
        }
        return gender to age
    }

    /** Unnamed people who actually speak: 路人1、2、3, fixed voice. */
    private fun newPasserby(gender: Gender, age: Age): String = nextPasserby(gender, age)

    /** Fill in unknown genders from the chapter text: known persons first,
     *  then 他/她 pronoun counts near the name, then title clues
     *  （查良鏞先生 / 章老師她說...). Locked (user-edited) entries untouched. */
    private fun refineGenders(text: String) {
        for ((name, c) in registry.entries.toList()) {
            if (c.locked) continue
            // Feminine given-name char beats pronoun-based misjudgement （閩柔）.
            if (name.length in 2..3 && name.last() in femGivenChars &&
                knownPersons[name] != Gender.MALE && c.gender != Gender.FEMALE) {
                registry[name] = c.copy(gender = Gender.FEMALE); continue
            }
            if (c.gender != Gender.NEUTRAL) continue
            val forms = listOf(name) + aliasMap.filterValues { it == name }.keys
            var gender = forms.firstNotNullOfOrNull { knownPersons[it] }
            if (gender == null) {
                var male = 0; var female = 0
                for (form in forms) {
                    var from = 0
                    while (true) {
                        val k = text.indexOf(form, from); if (k < 0) break
                        val after = text.substring(k + form.length,
                            minOf(text.length, k + form.length + 40))
                            .substringBefore('。').substringBefore('\n')
                        for (idx in after.indices) {
                            val ch = after[idx]
                            val next = after.getOrNull(idx + 1)
                            val prev = after.getOrNull(idx - 1)
                            if (ch == '他' && next != '們' && prev != '其') male++
                            if (ch == '她' && next != '們') female++
                        }
                        // Title clue right after the name: 查良鏞先生 / 王小明女士
                        val tail = after.take(4)
                        if (tail.startsWith("先生") || tail.startsWith("男士")) male += 3
                        if (tail.startsWith("女士") || tail.startsWith("小姐") ||
                            tail.startsWith("夫人") || tail.startsWith("太太")) female += 3
                        from = k + form.length
                    }
                }
                gender = when {
                    male >= 2 && male >= female * 2 + 1 -> Gender.MALE
                    female >= 2 && female >= male * 2 + 1 -> Gender.FEMALE
                    male >= 3 && male > female -> Gender.MALE
                    female >= 3 && female > male -> Gender.FEMALE
                    else -> null
                }
            }
            if (gender != null) registry[name] = c.copy(gender = gender)
        }
    }

    /** Subject string -> registered character name (creating / upgrading registry entries). */
    private fun resolve(subject: String): String {
        val low = subject.lowercase()
        val pronounGender = when (low) {
            "他", "he" -> Gender.MALE
            "她", "she" -> Gender.FEMALE
            else -> null
        }
        if (pronounGender != null) {
            // most recent speaker of that gender, or an unknown-gender speaker (which we then upgrade)
            val hit = recent.firstOrNull { registry[it]?.gender == pronounGender }
                ?: recent.firstOrNull { registry[it]?.gender == Gender.NEUTRAL && registry[it]?.locked == false }
            if (hit != null) {
                val c = registry[hit]!!
                if (c.gender == Gender.NEUTRAL && !c.locked) registry[hit] = c.copy(gender = pronounGender)
                return hit
            }
            // Pronoun with no named speaker nearby: unknown dialogue.
            return ReaderRules.UNKNOWN_DIALOGUE_NAME
        }
        val name = aliasMap[subject] ?: subject
        if (allowedSpeakers != null && name !in allowedSpeakers!! &&
            !name.startsWith("路人")) {
            // Named but not a qualified whole-book character (or
            // removed by online recalibration): unknown dialogue,
            // never a guessed/numbered voice.
            return ReaderRules.UNKNOWN_DIALOGUE_NAME
        }
        registry.getOrPut(name) { traits(name).let { CharacterVoice(name, it.first, it.second) } }
        return name
    }
}
