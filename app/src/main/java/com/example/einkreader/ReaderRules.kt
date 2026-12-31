package com.example.einkreader

import kotlin.math.abs

/**
 * Pure, Android-free rules shared by the reader/TTS code and the JVM
 * regression tests. Keeping these decisions here means a behaviour Ku
 * confirmed on the BOOX can be locked down in GitHub Actions instead of
 * being re-checked by hand every build.
 */
object ReaderRules {
    const val NARRATOR_NAME = "說書人"
    const val NARRATOR_EDGE_VOICE = "zh-TW-HsiaoChenNeural"   // 曉臻 (traditional)
    const val NARRATOR_EDGE_VOICE_SIMPLIFIED = "zh-CN-XiaoxiaoNeural" // 曉曉 (simplified)

    /** Narrator follows the DISPLAYED script (Ku): 繁體 display ->
     *  曉臻 (Taiwan female), 簡體 display -> 曉曉 (mainland female).
     *  Switching 繁/簡 in the app switches the narrator with it.
     *  ORIGINAL display falls back to the book's language tag
     *  (zh-CN/zh-Hans -> 曉曉, otherwise 曉臻). */
    fun narratorEdgeVoice(mode: ChineseMode, language: String?): String = when (mode) {
        ChineseMode.SIMPLIFIED -> NARRATOR_EDGE_VOICE_SIMPLIFIED
        ChineseMode.TRADITIONAL -> NARRATOR_EDGE_VOICE
        ChineseMode.ORIGINAL -> {
            val lang = language?.trim()?.lowercase().orEmpty()
            if (lang.startsWith("zh-cn") || lang.startsWith("zh-hans"))
                NARRATOR_EDGE_VOICE_SIMPLIFIED else NARRATOR_EDGE_VOICE
        }
    }

    fun narratorEdgeVoiceLabel(voice: String): String =
        if (voice == NARRATOR_EDGE_VOICE_SIMPLIFIED) "曉曉" else "曉臻"

    /** Actual narrator Edge voice (Ku, 2026-12-16): a manual Edge
     *  pick wins over the script default everywhere — playback,
     *  info-box label and voice assignment must agree. She set
     *  曉曉 manually and heard 曉曉 while the info box still said
     *  曉臻 because it read the script default. No manual pick (or
     *  a manual Google pick) -> script default （繁曉臻/簡曉曉）. */
    fun actualNarratorEdgeVoice(manualVoice: String?, scriptDefault: String): String =
        manualVoice?.takeIf {
            it == NARRATOR_EDGE_VOICE || it == NARRATOR_EDGE_VOICE_SIMPLIFIED
        } ?: scriptDefault

    /** Ku's hard-coded default voices (her taste, 2026-12-16:
     *  「我自己喜歡怎樣就怎樣」): auto-assignment gives these
     *  directly; a manual pick still overrides. Voice exceptions
     *  may be hard-coded; layout logic may not. */
    val defaultCharacterVoices: Map<String, String> = mapOf(
        "石破天" to "zh-CN-YunxiaNeural",          // 雲夏
        "閔柔" to "zh-CN-shaanxi-XiaoniNeural",    // 陝西腔曉妮
        "石清" to "zh-CN-YunjianNeural",           // 雲健
    )

    fun defaultVoiceFor(name: String): String? = defaultCharacterVoices[name]

    /** Paragraph boundary between narration segments (Ku: network
     *  back -> switch to Edge at the next PARAGRAPH, not page).
     *  A new paragraph starts when the raw text between the
     *  previous segment's end and this segment's start contains a
     *  newline. Sentences inside one paragraph have no newline in
     *  the gap; a dialogue quote's gap is just 「. */
    fun isParagraphStart(text: String, prevEnd: Int, start: Int): Boolean {
        if (prevEnd < 0 || start < prevEnd || start > text.length) return false
        if (text.substring(prevEnd, start).contains('\n')) return true
        // Segments often end AT the next segment start with the
        // paragraph newline inside the previous segment (single \n
        // is not a sentence cut): a newline after the previous
        // segment's last sentence punctuation means this segment
        // opens a new paragraph (Ku: Edge switchback never fired).
        var i = prevEnd - 1
        while (i >= 0 && text[i] !in "。！？!?；;") {
            if (text[i] == '\n') return true
            i--
        }
        return false
    }

    /** Unknown/unnamed dialogue (Ku, 2026-12-15): no 路人1/2/3/4.
     *  Passerby gender is unguessable and a wrong-gender numbered
     *  voice breaks the scene worse than narration. Unknown dialogue
     *  uses the OTHER narrator voice: 繁體 narrator 曉臻 -> unknown
     *  曉曉, 簡體 narrator 曉曉 -> unknown 曉臻 (vice versa). The two
     *  voices are close enough that the swap marks "someone speaking"
     *  without jarring. Internal speaker name only; never listed. */
    const val UNKNOWN_DIALOGUE_NAME = "未知對話"

    fun unknownDialogueEdgeVoice(narratorVoice: String): String =
        if (narratorVoice == NARRATOR_EDGE_VOICE_SIMPLIFIED)
            NARRATOR_EDGE_VOICE else NARRATOR_EDGE_VOICE_SIMPLIFIED

    /** Unknown dialogue with a manual narrator pick (Ku,
     *  2026-12-16): follows HER setting — she set narrator 曉曉,
     *  unknown dialogue also 曉曉, do not flip. Only with no
     *  manual pick does the script vice-versa apply. */
    fun unknownDialogueEdgeVoice(scriptDefault: String, manualVoice: String?): String =
        if (manualVoice == NARRATOR_EDGE_VOICE ||
            manualVoice == NARRATOR_EDGE_VOICE_SIMPLIFIED) manualVoice
        else unknownDialogueEdgeVoice(scriptDefault)

    fun isUnknownDialogue(name: String): Boolean = name == UNKNOWN_DIALOGUE_NAME

    /** Narrator-only voices: 曉臻/曉曉 on Edge (both reserved, so a
     *  繁/簡 switch can never collide with a character) and Voice 1.
     *  The network twin of Voice 1 is the same voice, so it is reserved
     *  too. No character may ever be assigned, fall back to, preview
     *  with, or manually keep one of these. */
    private val reservedNarratorVoices = setOf(
        NARRATOR_EDGE_VOICE.lowercase(),
        NARRATOR_EDGE_VOICE_SIMPLIFIED.lowercase(),
        "cmn-tw-x-ctc-local",
        "cmn-tw-x-ctc-network",
    )

    fun isReservedNarratorVoice(voiceName: String?): Boolean =
        voiceName?.trim()?.lowercase() in reservedNarratorVoices

    /** Strip a reserved narrator voice from a character (legacy manual
     *  picks included); the narrator's own pick is left alone. */
    fun sanitizeCharacterVoice(c: CharacterVoice): CharacterVoice =
        if (c.name != NARRATOR_NAME && isReservedNarratorVoice(c.voiceName))
            c.copy(voiceName = null) else c

    /** Merge one manual character edit into the persisted cast
     *  (Ku: manual picks must survive reopen). Replaces the same
     *  name, appends a new one; narrator included. */
    fun mergeManualCharacter(
        existing: List<CharacterVoice>, updated: CharacterVoice,
    ): List<CharacterVoice> =
        if (existing.any { it.name == updated.name })
            existing.map { if (it.name == updated.name) updated else it }
        else existing + updated

    /** Whole-book analysis/calibration must never delete a manual
     *  (locked) pick: locked entries replace same-name entries in
     *  the new cast and are appended when absent (narrator too). */
    fun preserveLockedCharacters(
        newCast: List<CharacterVoice>, existing: List<CharacterVoice>,
    ): List<CharacterVoice> {
        var out = newCast
        for (c in existing.filter { it.locked }) out = mergeManualCharacter(out, c)
        return out
    }

    fun isPasserby(name: String): Boolean = name.startsWith("路人")

    /** Passerby labels are plain numbers: 路人1、路人2、路人3… (Ku). */
    fun passerbyName(index: Int): String = "路人${index + 1}"

    data class ChapterCharacter(val character: CharacterVoice, val displayName: String)

    /**
     * Roles shown for the CURRENT chapter only (Ku): the narrator plus
     * the speakers who actually speak in this chapter, in first-speech
     * order. The whole-book cast still exists underneath for fixed
     * voices, but hundreds of whole-book passersby are never listed.
     * 路人N is retired (Ku): legacy passerby speakers and the
     * unknown-dialogue fallback are never listed or displayed.
     */
    fun currentChapterCharacters(
        narrator: CharacterVoice,
        available: List<CharacterVoice>,
        speakerNamesInOrder: List<String>,
    ): List<ChapterCharacter> {
        val byName = available.associateBy { it.name }
        val out = ArrayList<ChapterCharacter>()
        out.add(ChapterCharacter(sanitizeCharacterVoice(narrator), narrator.name))
        for (name in speakerNamesInOrder.distinct()) {
            if (name.isBlank() || name == narrator.name ||
                isPasserby(name) || isUnknownDialogue(name)) continue
            val c = byName[name] ?: continue
            out.add(ChapterCharacter(sanitizeCharacterVoice(c), name))
        }
        return out
    }

    /** First-line heading of the role list (Ku): current chapter only. */
    fun currentChapterHeading(count: Int): String = "角色語音（目前章節共 $count 名）"

    enum class ReadFromHere { JUMP, RELOAD_THEN_JUMP, INVALID }

    /** 從這裡朗讀： jump directly only when segments for this chapter
     *  are loaded and cover the offset; otherwise reload the chapter
     *  text first (stale/empty segments made the jump look ignored). */
    fun readFromHereDecision(offset: Int, hasSegments: Boolean, loadedTextEnd: Int): ReadFromHere =
        when {
            offset < 0 -> ReadFromHere.INVALID
            hasSegments && offset <= loadedTextEnd -> ReadFromHere.JUMP
            else -> ReadFromHere.RELOAD_THEN_JUMP
        }

    /** 純朗誦 = narrator only. English books stay narrator-only
     *  even in 廣播劇 mode (Ku's settled English rule), so the
     *  effective narrator-only flag is mode OR English. */
    fun isNarratorOnly(mode: NarrationMode, language: String?): Boolean =
        mode == NarrationMode.PURE || isEnglishLanguage(language)

    fun narrationModeLabel(mode: NarrationMode): String = when (mode) {
        NarrationMode.PURE -> "純朗誦"
        NarrationMode.RADIO -> "廣播劇"
    }

    fun isEnglishLanguage(language: String?): Boolean =
        language?.trim()?.lowercase()?.let { it == "en" || it.startsWith("en-") || it.startsWith("en_") } == true

    /** Body font stack. English books use the Bookerly installed in the
     *  BOOX system (Ku), whole book; Chinese/Japanese keep 思源宋體
     *  (CJK). An explicit custom font still wins over both. */
    fun fontStack(customFontFile: String?, language: String?): String =
        (if (customFontFile != null) "'ReaderFont'," else "") +
            (if (isEnglishLanguage(language)) "'Bookerly'," else "") +
            "'EinkSerif','Noto Serif CJK TC','Source Han Serif TC','Noto Serif TC','Noto Serif',serif"

    /** Hero (currently-reading) cover keeps its original aspect ratio;
     *  grid covers stay a fixed 2:3 so the shelf does not look ragged. */
    fun coverAspectRatio(preserveOriginal: Boolean, bitmapWidth: Int, bitmapHeight: Int): Float =
        if (preserveOriginal && bitmapWidth > 0 && bitmapHeight > 0)
            bitmapWidth.toFloat() / bitmapHeight.toFloat() else 2f / 3f

    /** Unread book (Ku): never opened -> NEW label on the shelf,
     *  not 2%/0% (the chapter-ratio fraction reads 2% at chapter 1
     *  of 38 before a single page is read). lastOpenedAt is stamped
     *  only by openBook, so 0 means truly never opened. */
    fun isUnreadBook(lastOpenedAt: Long): Boolean = lastOpenedAt <= 0L

    /** Horizontal centring shift for a lone figure+caption unit
     *  (Ku boat page, build 50 debug): content coords s = distance
     *  from the right edge, larger = lefter. The page centre must
     *  use the FULL page width [pw], not the variable page width
     *  (starts[next]-starts[page] = 754.34 on the boat page, narrower
     *  than the 769 figure, which gave dx=+7 and left the figure
     *  stuck right with a column of blank on its left). Screen dx
     *  is the negation of the content-coord shift. Ku's numbers:
     *  start 138.6, pw 912, figure s 138.6 width 769 -> dx -72,
     *  leaving ~71.5px each side. Image size never changes; this
     *  mirrors the JS in ReaderHtml vPaginate exactly. */
    fun figureCentreDx(pageStart: Double, pw: Double, figS: Double, figW: Double): Int =
        kotlin.math.round(-((pageStart + pw / 2) - (figS + figW / 2))).toInt()

    /** Page cut Bn (build 64/65 lesson, mirrors ReaderHtml vPaginate):
     *  ONE adjustment only. Iterating the search walked Bn back
     *  column by column on offset-grid text intervals （白痴 p5 blank,
     *  pageWidths 790.8 vs pw 912), but stopping after one adjustment
     *  can leave Bn inside a figure interval whose end sits past the
     *  first body column's start -- the figure then paints a strip
     *  on the next page (build 64 regression, every 768px chapter
     *  figure). The invariant the old loop gave for free -- final Bn
     *  never inside an interval -- must now be restored explicitly
     *  for figures by [figureShrunkWidth], not by re-iterating.
     *  Intervals are (s,e) content coords sorted by s; page-start
     *  intervals (boat figure) are skipped. */
    fun pageCutBn(intervals: List<Pair<Double, Double>>, b: Double,
                  pw: Double, pitch: Double): Double {
        var bn = b + pw
        for ((s, e) in intervals) {
            if (s >= bn - 2) break
            if (s <= b + pitch * .5) continue
            if (e > bn + 2) { bn = s; break }
        }
        return if (bn <= b) b + pw else bn
    }

    /** Figure width after shrinking a boundary-crossing unit into
     *  its page (build 65, mirrors shrinkFigureOverflow): shrink by
     *  the excess past [boundary] + 2, keeping at least half a page
     *  wide; a unit that would shrink below that belongs whole on
     *  the next page via the normal cut, so its width is unchanged. */
    fun figureShrunkWidth(figS: Double, figW: Double, boundary: Double,
                          pw: Double): Double {
        val e = figS + figW
        if (e <= boundary + 2) return figW
        var newW = kotlin.math.floor(figW - (kotlin.math.ceil(e - boundary) + 2))
        if (newW >= figW) newW = kotlin.math.floor(boundary - figS - 2)
        return newW
    }

    /** Caption-content-aware shrink (build 66, mirrors
     *  shrinkFigureOverflow): the caption line-box can be wider
     *  than the unit box (centred overflow, 關東四大門派「不」溢到
     *  下一頁）, so the crossing excess is measured from
     *  max(unit end, caption content end), not the unit alone. */
    fun figureShrunkWidth(figS: Double, figW: Double, captionContentE: Double,
                          boundary: Double, pw: Double): Double {
        val e = maxOf(figS + figW, captionContentE)
        if (e <= boundary + 2) return figW
        var newW = kotlin.math.floor(figW - (kotlin.math.ceil(e - boundary) + 2))
        if (newW >= figW) newW = kotlin.math.floor(boundary - figS - 2)
        return newW
    }

    /** Spoken-text-only normalisation (Ku): display text is never
     *  touched, only what is sent to Edge/Google TTS. Traditional
     *  麼 is read 墨 (mò) instead of neutral me in 什麼/怎麼/這麼,
     *  and 沒 is read 墨 instead of méi in 沒有/沒關係; the
     *  simplified forms 么/没 carry the right reading in the TTS
     *  lexicon. 沒 is a polyphone: 沉沒/淹沒/沒落 (and kin) really
     *  are mò, so those words keep 沒 untouched. */
    fun spokenText(text: String): String {
        var out = text
        // 了 read liǎo (Ku: 武功了得): homophone swap, display untouched.
        for (w in listOf("了得","了不起","了解","明了","瞭望")) out = out.replace(w, w.replace('了','瞭'))
        for (w in listOf("睡覺","午覺")) out = out.replace(w, w.replace('覺','叫'))
        for (w in listOf("乾淨","乾脆","乾杯","乾爽")) out = out.replace(w, w.replace('乾','干'))
        for (w in listOf("聽著","看著","走著","坐著","站著","拿著","笑著","哭著","說著","想著")) out = out.replace(w, w.replace('著','者'))
        out = out.replace('麼', '么')
        val keepMo = listOf(
            "沉沒", "淹沒", "沒落", "埋沒", "湮沒", "泯沒", "出沒",
            "鬼沒", "沒收", "沒藥", "沒頂", "覆沒", "陷沒",
        )
        val placeholder = '\uE000'
        for (w in keepMo) out = out.replace(w, w.replace('沒', placeholder))
        out = out.replace('沒', '没').replace(placeholder, '沒')
        return out
    }

    enum class EdgePlayback { TRY_EDGE, LOCAL_LOCKED, LOCAL_WAIT_PAGE }

    /** Offline/cover-closed radio drama (Ku, 2026-12-16): with no
     *  network the whole session locks to local voices -- a manual
     *  Edge pick （石破天雲夏） must not retry Edge (and clear the
     *  cooldown) on every segment, which stalled each line on a
     *  timeout before falling back. When the network returns, the
     *  current page finishes in local voices and Edge resumes on
     *  the NEXT page, never interrupting mid-page. Online, a manual
     *  Edge pick is still really tried. */
    fun edgePlaybackDecision(
        hasNetwork: Boolean,
        offlineLocked: Boolean,
    ): EdgePlayback = when {
        !hasNetwork -> EdgePlayback.LOCAL_LOCKED
        offlineLocked -> EdgePlayback.LOCAL_WAIT_PAGE
        else -> EdgePlayback.TRY_EDGE
    }

    enum class SettingsTapAction { CLOSE_WITHOUT_PAGE_TURN, NORMAL_TAP }

    /** Modeless settings: tapping outside closes the panel and that tap
     *  must never also turn the page (Ku). */
    fun settingsTapAction(settingsOpen: Boolean): SettingsTapAction =
        if (settingsOpen) SettingsTapAction.CLOSE_WITHOUT_PAGE_TURN
        else SettingsTapAction.NORMAL_TAP

    enum class LongPressMenuAction { RESUME_ORIGINAL, STAY_PAUSED, JUMP_AND_RESUME }

    /** Long-press pauses narration while choosing. Cancel resumes the
     *  original segment (only if it was speaking); dictionary lookup
     *  stays paused under the popup; 從這裡朗讀 jumps and resumes. */
    fun longPressCancelAction(wasSpeaking: Boolean): LongPressMenuAction =
        if (wasSpeaking) LongPressMenuAction.RESUME_ORIGINAL
        else LongPressMenuAction.STAY_PAUSED

    fun longPressReadFromHereAction(offset: Int): LongPressMenuAction =
        if (offset >= 0) LongPressMenuAction.JUMP_AND_RESUME
        else LongPressMenuAction.STAY_PAUSED

    /** Classical / well-known speakers whose names the surname /
     *  suffix heuristics reject （紂王： 紂 is no surname; 妲己；
     *  謝煙客's gender is not in the name). Without this they fell
     *  back to passerby labels, vanished from the named-only
     *  current-chapter list (Ku: 封神演義沒有角色）, and could get
     *  a wrong-gender voice. 曰 itself was never the problem:
     *  classifyQuote already treats 紂王曰： as dialogue. */
    val knownSpeakerGender: Map<String, Gender> = mapOf(
        "紂王" to Gender.MALE, "妲己" to Gender.FEMALE,
        "姚中" to Gender.MALE, "黃飛虎" to Gender.MALE,
        "賈氏" to Gender.FEMALE, "蘇護" to Gender.MALE,
        "姬昌" to Gender.MALE, "姬發" to Gender.MALE,
        "周武王" to Gender.MALE, "姜子牙" to Gender.MALE,
        "謝煙客" to Gender.MALE, "花萬紫" to Gender.FEMALE,
        "石破天" to Gender.MALE, "石中玉" to Gender.MALE,
        "丁璫" to Gender.FEMALE, "侍劍" to Gender.FEMALE,
        "白自在" to Gender.MALE, "史小翠" to Gender.FEMALE,
        "貝海石" to Gender.MALE, "梅芳姑" to Gender.FEMALE,
        "閔柔" to Gender.FEMALE, "石清" to Gender.MALE,
    )

    // ---- dialogue classification -------------------------------------------

    enum class QuoteKind { NARRATION, DIALOGUE, THOUGHT }

    /** Speech verb immediately before the quote WITH a colon:
     *  說道：「…」/笑道：「…」/驚呼：「…」 — the only pattern that
     *  earns a character voice (Ku). No colon = narrator.
     *  Ku's blah-blah pattern: the emotion word before 道 is
     *  unbounded （喜道/哭道/奇道/勸道 whatever), so any short
     *  CJK run ending in 道 + colon classifies as dialogue; WHO
     *  spoke is resolved by [boundaryCastSpeaker] / attribution,
     *  with the unknown-dialogue fallback, never a guessed name.
     *  大叫：「…」 has no 道 and does not classify on this alone. */
    val speechVerbColon = Regex(
        "(?:說道|说道|問道|问道|答道|笑道|嘆道|叹道|歎道|喊道|叫道|罵道|骂道|喝道|怒道|驚呼|惊呼|" +
        "沉聲道|低聲道|低語|低语|喃喃道?|說著|勸道|劝道|勸說|劝说|應道|应道|回道|接道|續道|续道|補充道|补充道|答曰|對曰|对曰|奏曰|諫曰|谏曰|歎曰|嘆曰|叹曰|笑曰|怒曰|喝曰|" +
        "[說说道問问答曰罵骂喝勸劝]|[\\u4e00-\\u9fff]{1,4}道)\\s*[：:]\\s*$")

    /**
     * Ku's speaker pattern (2026-12-15, not in the AI lookup
     * designs): boundary + cast name + blah-blah emotion words +
     * 道/說道/曰 + ：「」 = that character speaking. All four
     * conditions required:
     *  - boundary: paragraph start, 」/』/” quote end, 。！？； or
     *    …… immediately before the name (a name merely mentioned
     *    mid-sentence is not the speaker);
     *  - name: in the cast list;
     *  - blah: up to 8 CJK chars, no punctuation, containing no
     *    other cast name, ending 道/說道/说道/曰;
     *  - colon right before the quote at [quoteIndex].
     * Counterexample (Ku): 石破天打了丁當一下，惹得後者大叫：「」
     * must NOT fire — 石破天 is at a boundary but the blah contains
     * a comma + 丁當 and ends 大叫， not 道. Uncertain cases return
     * null and fall back to the unknown-dialogue voice.
     */
    fun boundaryCastSpeaker(
        text: String,
        quoteIndex: Int,
        castNames: Collection<String>,
    ): String? {
        if (quoteIndex <= 0 || quoteIndex > text.length) return null
        val before = text.substring(0, quoteIndex)
        if (!Regex("[：:]\\s*$").containsMatchIn(before)) return null
        val names = castNames.filter {
            it.length >= 2 && !isPasserby(it) && !isUnknownDialogue(it) &&
                it != NARRATOR_NAME
        }.distinct()
        var best: Pair<String, Int>? = null
        for (name in names) {
            var from = maxOf(0, quoteIndex - 80)
            while (true) {
                val k = text.indexOf(name, from)
                if (k < 0 || k >= quoteIndex) break
                from = k + 1
                // Boundary before the name, skipping paragraph
                // indent whitespace (Ku, 2026-12-16: 段首縮排
                // 「　　石破天哭道」became unknown dialogue while
                // mid-paragraph 「」石破天駭道」worked — the indent
                // spaces hid the paragraph start). A comma or
                // other text before the indent still blocks it.
                var p = k - 1
                while (p >= 0 && text[p] in " \t　 ") p--
                val prev = if (p < 0) null else text[p]
                val boundary = prev == null || prev in "\n。！？!?；;…」』”\""
                if (!boundary) continue
                val blah = text.substring(k + name.length, quoteIndex)
                    .trim().removeSuffix("：").removeSuffix(":").trim()
                if (blah.length > 40) continue
                if (!Regex("^[\\u4e00-\\u9fff，,、]{0,40}?(?:說道|说道|喝道|道|曰)$")
                        .matches(blah)) continue
                if (blah.length <= 9 && names.any { it != name && blah.contains(it) }) continue
                if (best == null || k > best!!.second ||
                    (k == best!!.second && name.length > best!!.first.length))
                    best = name to k
            }
        }
        return best?.first
    }

    /** Thought verbs + colon: 心道：「…」/心想：「…」 = narrator, soft. */
    val thoughtVerbColon = Regex("(?:心道|心想|暗想|默想|想道)\\s*[：:]\\s*$")

    fun classifyQuote(
        before: String,
        quote: Char,
        narratorOnly: Boolean = false,
        attributed: Boolean = false,
        sentenceLike: Boolean = false,
        innerLength: Int = 0,
        exchange: Boolean = false,
    ): QuoteKind {
        // English books: narrator voice for the whole book, no
        // character switching at all (Ku).
        if (narratorOnly) return QuoteKind.NARRATION
        // Speech/thought verb + colon earns its kind whatever quote
        // mark the epub uses (「『“＂"). This used to apply only to
        // 「『: with “…” the engine fell back to subject parsing, so
        // 那高個兒又一聲冷笑，說道：“拿來！” (subject clause split by
        // the comma, short quote, no exchange) was read by the
        // narrator 曉臻 instead of a passerby/named voice. The verb+
        // colon pattern itself is the attribution; who exactly spoke
        // is resolved later, with a passerby fallback.
        if (thoughtVerbColon.containsMatchIn(before)) return QuoteKind.THOUGHT
        if (speechVerbColon.containsMatchIn(before)) return QuoteKind.DIALOGUE
        val cjkQuote = quote == '「' || quote == '『'
        if (cjkQuote) return QuoteKind.NARRATION
        return if (attributed || (sentenceLike && (innerLength >= 16 || exchange)))
            QuoteKind.DIALOGUE else QuoteKind.NARRATION
    }

    // ---- sentence splitting --------------------------------------------------

    private val abbreviations = setOf("mr", "mrs", "ms", "dr", "st", "prof", "sr", "jr",
        "vs", "etc", "e.g", "i.e", "a.m", "p.m", "u.s", "u.k", "no", "vol", "fig",
        "capt", "lt", "gen", "rev", "hon")

    /** True when the '.' at [dot] ends an abbreviation / initial
     *  (Mr. Dr. e.g. J. R. R.), not a sentence. */
    fun isAbbreviation(t: String, from: Int, dot: Int): Boolean {
        var a = dot
        while (a > from && (t[a - 1].isLetter() || t[a - 1] == '.')) a--
        val word = t.substring(a, dot).lowercase().trim('.')
        if (word.length == 1) return true          // initial: J.
        return word in abbreviations || t.substring(a, dot).lowercase() in abbreviations
    }

    /**
     * Sentence ranges [start, end) in t[from, to). A single newline is
     * NOT a sentence end: Gutenberg-style XHTML is hard-wrapped, and
     * cutting on every \n made English narration read a few words,
     * stop, restart (Ku: too snappy). Only a blank line cuts. Commas
     * are left to the voice engine's own prosody.
     */
    fun sentenceRanges(t: String, from: Int, to: Int): List<IntRange> {
        if (from >= to) return emptyList()
        val out = ArrayList<IntRange>()
        fun emit(a: Int, b: Int) {
            if (t.substring(a, b).any { it.isLetterOrDigit() }) out.add(a until b)
        }
        var s = from; var i = from
        while (i < to) {
            val c = t[i]
            var cut = false
            if (c in "。！？!?；;…") {
                var k = i + 1
                while (k < to && t[k] in "。！？!?…」』”’)）") k++
                i = k; cut = true
            } else if (c == '\n') {
                var k = i + 1
                while (k < to && t[k] in " \t\r") k++
                if (k < to && t[k] == '\n') { i = k + 1; cut = true } else i++
            } else if (c == '.' && (i + 1 >= to || t[i + 1].isWhitespace()) && i > from &&
                !t[i - 1].isDigit() && !isAbbreviation(t, from, i)) {
                i++; cut = true
            } else if ((i - s >= 240 && c in "，,、 ") || i - s >= 360) {
                i++; cut = true
            } else i++
            if (cut) { emit(s, i); s = i }
        }
        emit(s, to)
        return out
    }

    // ---- voice choice ---------------------------------------------------------

    data class VoiceCandidate(
        val engine: String,
        val name: String,
        val gender: Gender,
        val cantonese: Boolean = false,
        /** Google/system network voice (cmn-…-network): auto
         *  assignment must never pick one — it can stall silently
         *  mid-chapter and a passerby cannot be re-voiced by hand
         *  (Ku). Manual picks bypass chooseVoice and stay allowed.
         *  Edge voices are not flagged: Edge has its own watchdog /
         *  Google-local fallback path. */
        val network: Boolean = false,
    ) {
        val key: String get() = "$engine:$name"
    }

    /**
     * Pick an unused, non-reserved voice, gender-matched first,
     * deterministic by character-name hash + pool order. Reserved
     * narrator voices are excluded even if the caller forgot to mark
     * them used — with hundreds of whole-book roles the pool runs out
     * and the old reuse path handed 曉臻 to 花萬紫 (Ku).
     */
    /** 試聽 routing: a character whose fixed voice is Edge (manual
     *  pick like 石破天→雲夏， or auto-assigned Edge like 丁不三→雲健）
     *  must preview through Edge. Previewing them through Google
     *  plays their Google fallback (ccc…) while the label shows the
     *  Edge name, so what Ku hears never matches what she picked. */
    fun previewUsesEdge(
        manualVoiceName: String?,
        assignedEngine: String?,
        edgeVoiceNames: Collection<String>,
    ): Boolean =
        manualVoiceName?.let { it in edgeVoiceNames }
            ?: (assignedEngine == "Edge")

    fun chooseVoice(
        pool: List<VoiceCandidate>,
        used: Set<String>,
        gender: Gender,
        seedName: String,
    ): VoiceCandidate? {
        val usable = pool.filter { !it.network && !isReservedNarratorVoice(it.name) }
        if (usable.isEmpty()) return null
        val start = abs(seedName.hashCode()) % usable.size
        val ordered = (0 until usable.size).map { usable[(start + it) % usable.size] }
        return ordered.firstOrNull { it.gender == gender && it.key !in used }
            ?: ordered.firstOrNull { it.key !in used }
    }

    /** Pool exhausted: reuse a voice, but still never a reserved
     *  narrator voice. Mandarin before Cantonese (Cantonese is the
     *  last resort, Ku), gender-matched first within each tier. */
    fun chooseReusableVoice(
        mandarin: List<VoiceCandidate>,
        cantonese: List<VoiceCandidate>,
        gender: Gender,
        seedName: String,
    ): VoiceCandidate? =
        chooseVoice(mandarin, emptySet(), gender, seedName)
            ?: chooseVoice(cantonese, emptySet(), gender, seedName)

    /**
     * Primary voice for one character, Cantonese absolutely last:
     * unused Mandarin -> REUSED Mandarin -> unused Cantonese ->
     * reused Cantonese. Reusing a Mandarin voice already given to a
     * whole-book character who is not speaking in this chapter beats
     * a fresh Cantonese voice (路人1 was given 曉曼粵語 while the
     * Mandarin pool was only exhausted by non-speaking cast).
     * [avoidReuse] holds voice keys already heard in the current
     * chapter: reuse avoids those first, and only when every
     * Mandarin voice is already heard in this chapter does an
     * unused Cantonese voice win. Reserved narrator voices are
     * excluded by [chooseVoice] in every tier.
     */
    fun choosePrimaryVoice(
        mandarin: List<VoiceCandidate>,
        cantonese: List<VoiceCandidate>,
        used: Set<String>,
        gender: Gender,
        seedName: String,
        avoidReuse: Set<String> = emptySet(),
    ): VoiceCandidate? {
        // Gender match beats freshness within Mandarin (謝煙客 was
        // given a female voice while male voices were merely
        // already-used by non-chapter cast): unused gender-matched
        // -> reused gender-matched not heard this chapter -> unused
        // any -> reused any. Cantonese still absolutely last, same
        // gender ordering inside it. NEUTRAL keeps the old order.
        fun tier(pool: List<VoiceCandidate>): VoiceCandidate? {
            if (gender == Gender.NEUTRAL)
                return chooseVoice(pool, used, gender, seedName)
                    ?: chooseVoice(pool, avoidReuse, gender, seedName)
            // Never opposite gender (Ku build78: 周伯通 male got
            // 曉伊 female). Reuse matched/neutral only.
            val matched = pool.filter { it.gender == gender || it.gender == Gender.NEUTRAL }
            return chooseVoice(matched, used, gender, seedName)
                ?: chooseVoice(matched, avoidReuse, gender, seedName)
                ?: matched.firstOrNull{it.key !in avoidReuse && it.key in used}
        }
        return tier(mandarin) ?: tier(cantonese)
            ?: chooseReusableVoice(mandarin, cantonese, gender, seedName)
    }

    // ---- playback watchdog ----------------------------------------------------

    /**
     * How long one segment may play before its completion callback
     * is treated as lost (Edge MediaPlayer onCompletion / Google
     * utterance onDone sometimes never arrive, stalling narration
     * silently). Generous per-character allowance at the effective
     * speech rate so a long segment is never cut early: CJK reads
     * far slower per character than English. Minimum 12s even for
     * 「拿來！」, so a merely slow engine start is not a timeout.
     */
    fun playbackWatchdogMs(text: String, effectiveRate: Float = 1f): Long {
        var estimateMs = 8_000.0
        for (ch in text) estimateMs += when {
            ch.code in 0x4E00..0x9FFF || ch.code in 0x3400..0x4DBF ||
                ch.code in 0x3040..0x30FF || ch.code in 0xAC00..0xD7AF -> 450.0
            ch.isDigit() -> 400.0
            ch.isLetter() -> 120.0
            else -> 0.0
        }
        val rate = effectiveRate.coerceIn(0.3f, 3f).toDouble()
        return (estimateMs / rate).toLong().coerceIn(12_000L, 240_000L)
    }

    /** MediaPlayer watchdog: the MP3 duration is the truth when the
     *  player reports one (synthesis rate is already baked in);
     *  otherwise fall back to the text-length estimate. */
    fun mediaPlaybackWatchdogMs(durationMs: Int, text: String, effectiveRate: Float = 1f): Long =
        if (durationMs > 0) maxOf(10_000L, durationMs.toLong() + 6_000L)
        else playbackWatchdogMs(text, effectiveRate)

    /**
     * Reset policy (batch 1, 2026-12-31). Ku: 每項都要一個重設太累 — restore everything in one
     * press instead. The settings panel therefore has exactly one reset (還原初始設定 ->
     * [ReaderSettings]); the font cards and every stepper lost theirs. The voice list is a separate
     * surface that 還原初始設定 deliberately does not touch (books, progress and character voices
     * survive it), so it owns the only other reset, and it too is one group-level button.
     *
     * The captions live here so a UI file cannot quietly reintroduce a per-row 重設 button:
     * [isGroupResetLabel] is what the buttons render from.
     */
    const val SETTINGS_RESET_LABEL = "還原初始設定"
    const val VOICES_RESET_LABEL = "全部重設"

    /** True only for the two group-level reset captions. */
    fun isGroupResetLabel(label: String): Boolean =
        label == SETTINGS_RESET_LABEL || label == VOICES_RESET_LABEL
}
