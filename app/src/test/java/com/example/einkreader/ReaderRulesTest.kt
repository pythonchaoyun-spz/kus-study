package com.example.einkreader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Regression tests for behaviours Ku confirmed on the BOOX, so old
 *  behaviour does not have to be re-checked by hand every build. */
class ReaderRulesTest {
    private fun cv(name: String, voice: String? = null, gender: Gender = Gender.NEUTRAL) =
        CharacterVoice(name, gender, Age.ADULT, voiceName = voice)

    // ---- current-chapter roles --------------------------------------
    @Test fun headingShowsCurrentChapterCount() {
        assertEquals("角色語音（目前章節共 3 名）", ReaderRules.currentChapterHeading(3))
        assertEquals("角色語音（目前章節共 1 名）", ReaderRules.currentChapterHeading(1))
    }

    @Test fun onlyCurrentChapterSpeakersListed() {
        val narrator = cv("說書人")
        val cast = listOf(narrator, cv("石破天"), cv("謝煙客"), cv("花萬紫"), cv("路人甲15"))
        val shown = ReaderRules.currentChapterCharacters(
            narrator, cast, listOf("石破天", "路人甲15", "謝煙客"))
        // 路人N retired (Ku): legacy passersby never listed/displayed.
        assertEquals(listOf("說書人", "石破天", "謝煙客"),
            shown.map { it.displayName })
    }

    @Test fun passersbyRetiredUnknownDialogueOtherNarrator() {
        // Ku: 路人1/2/3/4 unnecessary, gender unguessable; unknown
        // dialogue = other narrator voice, vice versa by script.
        assertEquals("zh-CN-XiaoxiaoNeural",
            ReaderRules.unknownDialogueEdgeVoice("zh-TW-HsiaoChenNeural"))
        assertEquals("zh-TW-HsiaoChenNeural",
            ReaderRules.unknownDialogueEdgeVoice("zh-CN-XiaoxiaoNeural"))
        val narrator = cv("說書人")
        val cast = listOf(narrator, cv("路人乙15"),
            cv(ReaderRules.UNKNOWN_DIALOGUE_NAME))
        val shown = ReaderRules.currentChapterCharacters(
            narrator, cast,
            listOf("路人乙15", ReaderRules.UNKNOWN_DIALOGUE_NAME))
        assertEquals(listOf("說書人"), shown.map { it.displayName })
    }

    @Test fun boundaryCastBlahDaoPattern() {
        // Ku's pattern: boundary + cast name + blah + 道 + ：「」
        val cast = listOf("石破天", "貝海石", "丁璫", "丁當")
        fun sp(text: String) = ReaderRules.boundaryCastSpeaker(
            text, text.indexOf('「'), cast)
        assertEquals("石破天", sp("石破天奇道：「咦？」"))
        assertEquals("貝海石", sp("貝海石勸道：「不可。」"))
        assertEquals("丁璫", sp("。丁璫喜道：「好。」"))
        assertEquals("丁璫", sp("」丁璫哭道：「不好。」"))
        assertEquals("石破天", sp("……石破天眉頭一皺說道：「嗯。」"))
        assertEquals("石破天", sp("\n石破天道：「嗯。」"))
        // Ku 2026-12-16: paragraph-start indent hid the boundary —
        // 段首縮排石破天哭道 became unknown, 段中駭道 worked.
        assertEquals("石破天", sp("作主。」\n　　石破天哭道：「從前……」"))
        assertEquals("石破天", sp("」石破天駭道：「沒人教我。」"))
        assertEquals("石破天", sp("。　石破天哭道：「嗯。」"))
        // Indent after a comma is still mid-sentence: no fire.
        assertNull(sp("他停了停，　石破天哭道：「嗯。」"))
        // Ku counterexample: name at boundary, speaker is 丁當,
        // blah has comma + other cast name, ends 大叫 not 道.
        assertNull(sp("石破天打了丁當一下，惹得後者大叫：「啊！」"))
        // Name merely mentioned mid-sentence: no boundary.
        assertNull(sp("他想起石破天奇道：「咦？」"))
        // No colon = no fire.
        assertNull(sp("石破天奇道「咦？」"))
        // Unknown name not in cast: no fire (unknown fallback).
        assertNull(sp("賣餅老者說道：「拿來！」"))
        // Classification: 奇道 dialogue, 大叫 alone not.
        assertEquals(ReaderRules.QuoteKind.DIALOGUE,
            ReaderRules.classifyQuote("石破天奇道：", '「'))
        assertEquals(ReaderRules.QuoteKind.NARRATION,
            ReaderRules.classifyQuote("惹得後者大叫：", '「'))
    }

    @Test fun manualNarratorVoiceWinsAndUnknownFollowsHer() {
        // Ku set narrator 曉曉 manually: label/assignment/playback
        // all 曉曉, unknown dialogue also 曉曉 (do not flip).
        assertEquals("zh-CN-XiaoxiaoNeural", ReaderRules.actualNarratorEdgeVoice(
            "zh-CN-XiaoxiaoNeural", "zh-TW-HsiaoChenNeural"))
        assertEquals("zh-CN-XiaoxiaoNeural", ReaderRules.unknownDialogueEdgeVoice(
            "zh-TW-HsiaoChenNeural", "zh-CN-XiaoxiaoNeural"))
        // No manual pick: script default + vice versa.
        assertEquals("zh-TW-HsiaoChenNeural", ReaderRules.actualNarratorEdgeVoice(
            null, "zh-TW-HsiaoChenNeural"))
        assertEquals("zh-CN-XiaoxiaoNeural", ReaderRules.actualNarratorEdgeVoice(
            null, "zh-CN-XiaoxiaoNeural"))
        assertEquals("zh-CN-XiaoxiaoNeural", ReaderRules.unknownDialogueEdgeVoice(
            "zh-TW-HsiaoChenNeural", null))
        assertEquals("zh-TW-HsiaoChenNeural", ReaderRules.unknownDialogueEdgeVoice(
            "zh-CN-XiaoxiaoNeural", null))
    }

    @Test fun hardCodedDefaultVoices() {
        // Ku's taste; manual override still allowed in engine.
        assertEquals("zh-CN-YunxiaNeural", ReaderRules.defaultVoiceFor("石破天"))
        assertEquals("zh-CN-shaanxi-XiaoniNeural", ReaderRules.defaultVoiceFor("閔柔"))
        assertEquals("zh-CN-YunjianNeural", ReaderRules.defaultVoiceFor("石清"))
        assertNull(ReaderRules.defaultVoiceFor("謝煙客"))
    }

    @Test fun paragraphStartDetection() {
        val text = "第一段第一句。第二句。\n　　第二段開始。「對話。」\n第三段。"
        val s2 = text.indexOf("第二句")
        assertFalse(ReaderRules.isParagraphStart(text, 6, s2))
        val p2 = text.indexOf("第二段")
        assertTrue(ReaderRules.isParagraphStart(text, s2 + 4, p2))
        val dlg = text.indexOf("對話")
        assertFalse(ReaderRules.isParagraphStart(text, dlg - 1, dlg))
        val p3 = text.indexOf("第三段")
        assertTrue(ReaderRules.isParagraphStart(text, dlg + 4, p3))
    }

    @Test fun manualPicksPersistAndSurviveCalibration() {
        val shi = cv("石破天", "zh-CN-YunxiaNeural").copy(locked = true)
        val narrator = cv("說書人", "zh-CN-XiaoxiaoNeural").copy(locked = true)
        var cast = ReaderRules.mergeManualCharacter(listOf(cv("石破天")), shi)
        cast = ReaderRules.mergeManualCharacter(cast, narrator)
        assertEquals("zh-CN-YunxiaNeural",
            cast.first { it.name == "石破天" }.voiceName)
        assertEquals("zh-CN-XiaoxiaoNeural",
            cast.first { it.name == "說書人" }.voiceName)
        // Calibration returning a fresh cast must not wash them out.
        val calibrated = ReaderRules.preserveLockedCharacters(
            listOf(cv("石破天"), cv("丁璫")), cast)
        assertEquals("zh-CN-YunxiaNeural",
            calibrated.first { it.name == "石破天" }.voiceName)
        assertTrue(calibrated.any { it.name == "說書人" && it.locked })
    }

    // ---- narrator voice reserved ------------------------------------
    @Test fun narratorVoicesReserved() {
        assertTrue(ReaderRules.isReservedNarratorVoice("zh-TW-HsiaoChenNeural"))
        assertTrue(ReaderRules.isReservedNarratorVoice("cmn-tw-x-ctc-local"))
        assertTrue(ReaderRules.isReservedNarratorVoice("cmn-tw-x-ctc-network"))
        assertFalse(ReaderRules.isReservedNarratorVoice("zh-TW-YunJheNeural"))
        assertFalse(ReaderRules.isReservedNarratorVoice(null))
    }

    @Test fun characterManualReservedVoiceStripped() {
        assertNull(ReaderRules.sanitizeCharacterVoice(
            cv("花萬紫", "zh-TW-HsiaoChenNeural")).voiceName)
        assertNull(ReaderRules.sanitizeCharacterVoice(
            cv("路人1", "cmn-tw-x-ctc-network")).voiceName)
        assertEquals("zh-TW-YunJheNeural", ReaderRules.sanitizeCharacterVoice(
            cv("謝煙客", "zh-TW-YunJheNeural")).voiceName)
    }

    @Test fun voiceChoiceNeverReservedEvenWhenPoolExhausted() {
        val pool = listOf(
            ReaderRules.VoiceCandidate("Edge", "zh-TW-HsiaoChenNeural", Gender.FEMALE),
            ReaderRules.VoiceCandidate("Google", "cmn-tw-x-ctc-local", Gender.FEMALE),
            ReaderRules.VoiceCandidate("Edge", "zh-TW-HsiaoYuNeural", Gender.FEMALE),
        )
        val used = setOf("Edge:zh-TW-HsiaoYuNeural")
        assertNull(ReaderRules.chooseVoice(pool, used, Gender.FEMALE, "花萬紫"))
        val reuse = ReaderRules.chooseReusableVoice(pool, emptyList(), Gender.FEMALE, "花萬紫")
        assertEquals("zh-TW-HsiaoYuNeural", reuse?.name)
    }

    @Test fun cantoneseLastResort() {
        val mandarin = listOf(
            ReaderRules.VoiceCandidate("Edge", "zh-TW-YunJheNeural", Gender.MALE))
        val cantonese = listOf(
            ReaderRules.VoiceCandidate("Edge", "zh-HK-WanLungNeural", Gender.MALE, cantonese = true))
        assertEquals("zh-TW-YunJheNeural",
            ReaderRules.chooseReusableVoice(mandarin, cantonese, Gender.MALE, "石破天")?.name)
        assertEquals("zh-HK-WanLungNeural",
            ReaderRules.chooseReusableVoice(emptyList(), cantonese, Gender.MALE, "石破天")?.name)
    }

    @Test fun cantoneseAfterMandarinReuseNotBefore() {
        // Ku regression: 路人1 got 曉曼（粵語） because the whole-book
        // cast had used every Mandarin voice. Reusing a Mandarin
        // voice not heard in this chapter must beat fresh Cantonese.
        val mandarin = listOf(
            ReaderRules.VoiceCandidate("Edge", "zh-TW-HsiaoChenNeural", Gender.FEMALE),
            ReaderRules.VoiceCandidate("Edge", "zh-TW-HsiaoYuNeural", Gender.FEMALE),
            ReaderRules.VoiceCandidate("Google", "cmn-cn-x-ccc-local", Gender.FEMALE),
        )
        val cantonese = listOf(
            ReaderRules.VoiceCandidate("Edge", "zh-HK-HiuMaanNeural", Gender.FEMALE, cantonese = true))
        val used = setOf("Edge:zh-TW-HsiaoYuNeural", "Google:cmn-cn-x-ccc-local")
        // Only HsiaoYu heard in this chapter: reuse the other
        // Mandarin voice, never 曉曼, never reserved 曉臻.
        assertEquals("cmn-cn-x-ccc-local",
            ReaderRules.choosePrimaryVoice(mandarin, cantonese, used,
                Gender.FEMALE, "路人1", avoidReuse = setOf("Edge:zh-TW-HsiaoYuNeural"))?.name)
        // Every Mandarin voice already heard in this chapter:
        // only then does unused Cantonese win.
        assertEquals("zh-HK-HiuMaanNeural",
            ReaderRules.choosePrimaryVoice(mandarin, cantonese, used,
                Gender.FEMALE, "路人1",
                avoidReuse = setOf("Edge:zh-TW-HsiaoYuNeural", "Google:cmn-cn-x-ccc-local"))?.name)
        // Unused Mandarin still beats both reuse and Cantonese.
        assertEquals("cmn-cn-x-ccc-local",
            ReaderRules.choosePrimaryVoice(mandarin, cantonese,
                setOf("Edge:zh-TW-HsiaoYuNeural"), Gender.FEMALE, "路人1")?.name)
    }

    // ---- playback watchdog -------------------------------------------
    @Test fun watchdogTimeoutBySegmentLength() {
        // Short segment: minimum grace, never an instant timeout.
        assertEquals(12_000L, ReaderRules.playbackWatchdogMs("拿來！"))
        // Long segment gets proportionally longer; faster rate less.
        val long = "石".repeat(200)
        assertTrue(ReaderRules.playbackWatchdogMs(long) > 60_000L)
        assertTrue(ReaderRules.playbackWatchdogMs(long, 2f) <
            ReaderRules.playbackWatchdogMs(long, 1f))
        assertTrue(ReaderRules.playbackWatchdogMs(long, 0.5f) >
            ReaderRules.playbackWatchdogMs(long, 1f))
        // MediaPlayer duration is truth + grace; unknown duration
        // falls back to the text estimate.
        assertEquals(11_000L, ReaderRules.mediaPlaybackWatchdogMs(5_000, "拿來！"))
        assertEquals(10_000L, ReaderRules.mediaPlaybackWatchdogMs(1_000, "拿來！"))
        assertEquals(ReaderRules.playbackWatchdogMs(long),
            ReaderRules.mediaPlaybackWatchdogMs(-1, long))
    }

    // ---- dialogue rules ---------------------------------------------
    @Test fun characterVoiceOnlySpeechVerbColonQuote() {
        assertEquals(ReaderRules.QuoteKind.DIALOGUE,
            ReaderRules.classifyQuote("石破天說道：", '「'))
        assertEquals(ReaderRules.QuoteKind.DIALOGUE,
            ReaderRules.classifyQuote("她笑道：", '「'))
        assertEquals(ReaderRules.QuoteKind.DIALOGUE,
            ReaderRules.classifyQuote("眾人驚呼：", '「'))
        // No colon before the quote = narrator.
        assertEquals(ReaderRules.QuoteKind.NARRATION,
            ReaderRules.classifyQuote("他說", '「'))
        assertEquals(ReaderRules.QuoteKind.NARRATION,
            ReaderRules.classifyQuote("只聽見一聲", '「'))
    }

    @Test fun speechVerbColonDialogueWhateverQuoteMark() {
        // Ku regression: both lines were read by narrator 曉臻.
        // 賣餅老者 is a descriptive/unqualified speaker and
        // 那高個兒又一聲冷笑，說道： splits the subject clause at
        // the comma, so subject parsing finds nobody; the verb+
        // colon pattern alone must classify dialogue (passerby
        // fallback then gives it a non-narrator voice), for “…”
        // epubs as well as 「…」.
        for (quote in listOf('「', '“', '＂')) {
            assertEquals(ReaderRules.QuoteKind.DIALOGUE,
                ReaderRules.classifyQuote("賣餅老者說道：", quote))
            assertEquals(ReaderRules.QuoteKind.DIALOGUE,
                ReaderRules.classifyQuote("那高個兒又一聲冷笑，說道：", quote,
                    sentenceLike = true, innerLength = 3))
        }
        // No colon still narrator, whatever the quote mark.
        assertEquals(ReaderRules.QuoteKind.NARRATION,
            ReaderRules.classifyQuote("那高個兒又一聲冷笑，說道", '“',
                sentenceLike = true, innerLength = 3))
        // Thought verb + colon stays narrator-soft with curly quotes.
        assertEquals(ReaderRules.QuoteKind.THOUGHT,
            ReaderRules.classifyQuote("他心道：", '“'))
    }

    @Test fun classicalYueDialogueAndKnownSpeakers() {
        // Ku: 封神演義第三十回 showed no characters; 曰 looks like
        // 日 in the serif font but the text/TTS say 曰 (yue).
        // Classification was already right — 紂王/妲己 were rejected
        // as implausible names and became unlisted passersby.
        for (before in listOf("紂王曰：", "姚中曰：", "妲己曰：", "妲己問曰：")) {
            assertEquals(ReaderRules.QuoteKind.DIALOGUE,
                ReaderRules.classifyQuote(before, '「'))
            assertEquals(ReaderRules.QuoteKind.DIALOGUE,
                ReaderRules.classifyQuote(before, '“'))
        }
        assertEquals(Gender.MALE, ReaderRules.knownSpeakerGender["紂王"])
        assertEquals(Gender.FEMALE, ReaderRules.knownSpeakerGender["妲己"])
        assertEquals(Gender.MALE, ReaderRules.knownSpeakerGender["姚中"])
        // Gender for voice matching where the name gives no clue.
        assertEquals(Gender.MALE, ReaderRules.knownSpeakerGender["謝煙客"])
        assertEquals(Gender.FEMALE, ReaderRules.knownSpeakerGender["花萬紫"])
    }

    @Test fun networkVoicesNeverAutoAssigned() {
        // Ku: 路人 switched to cmn-cn-x-…-network and narration
        // stalled silent; passersby cannot be re-voiced by hand.
        val pool = listOf(
            ReaderRules.VoiceCandidate("Google", "cmn-cn-x-ccc-network",
                Gender.MALE, network = true),
            ReaderRules.VoiceCandidate("Google", "cmn-cn-x-ccd-local",
                Gender.MALE),
        )
        assertEquals("cmn-cn-x-ccd-local",
            ReaderRules.chooseVoice(pool, emptySet(), Gender.MALE, "路人1")?.name)
        // Even when the local voice is used, reuse local — never
        // fall through to the network voice.
        assertNull(ReaderRules.chooseVoice(pool,
            setOf("Google:cmn-cn-x-ccd-local"), Gender.MALE, "路人2"))
        assertEquals("cmn-cn-x-ccd-local",
            ReaderRules.choosePrimaryVoice(pool, emptyList(),
                setOf("Google:cmn-cn-x-ccd-local"), Gender.MALE, "路人2")?.name)
    }

    @Test fun previewRoutesEdgeCharactersThroughEdge() {
        // Ku: 石破天手動選雲夏（Edge），試聽卻播 Google ccc；
        // 自動分配 Edge 的角色（丁不三雲健）試聽也一樣對不上。
        val edge = listOf("zh-CN-YunxiaNeural", "zh-CN-YunjianNeural")
        assertTrue(ReaderRules.previewUsesEdge("zh-CN-YunxiaNeural", "Edge", edge))
        assertTrue(ReaderRules.previewUsesEdge(null, "Edge", edge))
        assertFalse(ReaderRules.previewUsesEdge("cmn-cn-x-ccc-local", "Google", edge))
        assertFalse(ReaderRules.previewUsesEdge(null, "Google", edge))
        assertFalse(ReaderRules.previewUsesEdge(null, null, edge))
    }

    @Test fun genderMatchBeatsUnusedMismatch() {
        // 謝煙客 (male) got a female voice while male voices were
        // only used by whole-book cast not speaking this chapter:
        // reusing a gender-matched Mandarin voice beats taking an
        // unused wrong-gender one. Cantonese still last.
        val mandarin = listOf(
            ReaderRules.VoiceCandidate("Edge", "zh-TW-YunJheNeural", Gender.MALE),
            ReaderRules.VoiceCandidate("Edge", "zh-TW-HsiaoYuNeural", Gender.FEMALE),
        )
        val cantonese = listOf(
            ReaderRules.VoiceCandidate("Edge", "zh-HK-WanLungNeural",
                Gender.MALE, cantonese = true))
        assertEquals("zh-TW-YunJheNeural",
            ReaderRules.choosePrimaryVoice(mandarin, cantonese,
                setOf("Edge:zh-TW-YunJheNeural"), Gender.MALE, "謝煙客")?.name)
        // Unused gender-matched still first choice.
        assertEquals("zh-TW-YunJheNeural",
            ReaderRules.choosePrimaryVoice(mandarin, cantonese,
                emptySet(), Gender.MALE, "謝煙客")?.name)
    }

    @Test fun thoughtIsNarratorSoft() {
        assertEquals(ReaderRules.QuoteKind.THOUGHT,
            ReaderRules.classifyQuote("他心道：", '「'))
        assertEquals(ReaderRules.QuoteKind.THOUGHT,
            ReaderRules.classifyQuote("她心想：", '「'))
    }

    @Test fun englishBookNarratorOnly() {
        assertEquals(ReaderRules.QuoteKind.NARRATION,
            ReaderRules.classifyQuote("he said:", '"', narratorOnly = true,
                attributed = true, sentenceLike = true, innerLength = 40))
        assertEquals(ReaderRules.QuoteKind.NARRATION,
            ReaderRules.classifyQuote("石破天說道：", '「', narratorOnly = true))
        assertTrue(ReaderRules.isEnglishLanguage("en"))
        assertTrue(ReaderRules.isEnglishLanguage("en-GB"))
        assertFalse(ReaderRules.isEnglishLanguage("zh-TW"))
        assertFalse(ReaderRules.isEnglishLanguage("ja"))
        assertFalse(ReaderRules.isEnglishLanguage(""))
        assertFalse(ReaderRules.isEnglishLanguage(null))
    }

    @Test fun pureRecitationVsRadioDrama() {
        // 純朗誦： narrator only whatever the language.
        assertTrue(ReaderRules.isNarratorOnly(NarrationMode.PURE, "zh-TW"))
        assertTrue(ReaderRules.isNarratorOnly(NarrationMode.PURE, "ja"))
        // 廣播劇： character voices for Chinese/Japanese books.
        assertFalse(ReaderRules.isNarratorOnly(NarrationMode.RADIO, "zh-TW"))
        assertFalse(ReaderRules.isNarratorOnly(NarrationMode.RADIO, "ja"))
        assertFalse(ReaderRules.isNarratorOnly(NarrationMode.RADIO, ""))
        assertFalse(ReaderRules.isNarratorOnly(NarrationMode.RADIO, null))
        // English stays narrator-only even in 廣播劇 mode (Ku).
        assertTrue(ReaderRules.isNarratorOnly(NarrationMode.RADIO, "en"))
        assertTrue(ReaderRules.isNarratorOnly(NarrationMode.RADIO, "en-GB"))
        assertEquals("純朗誦", ReaderRules.narrationModeLabel(NarrationMode.PURE))
        assertEquals("廣播劇", ReaderRules.narrationModeLabel(NarrationMode.RADIO))
        // Dialogue in a pure book classifies as narration end-to-end.
        assertEquals(ReaderRules.QuoteKind.NARRATION,
            ReaderRules.classifyQuote("謝煙客說道：", '「',
                narratorOnly = ReaderRules.isNarratorOnly(NarrationMode.PURE, "zh-TW")))
        assertEquals(ReaderRules.QuoteKind.DIALOGUE,
            ReaderRules.classifyQuote("謝煙客說道：", '「',
                narratorOnly = ReaderRules.isNarratorOnly(NarrationMode.RADIO, "zh-TW")))
    }

    // ---- fonts / covers / settings / long-press ----------------------
    @Test fun englishBookBookerlyChineseJapaneseSerif() {
        assertTrue(ReaderRules.fontStack(null, "en").startsWith("'Bookerly'"))
        assertFalse(ReaderRules.fontStack(null, "zh-TW").contains("Bookerly"))
        assertFalse(ReaderRules.fontStack(null, "ja").contains("Bookerly"))
        assertTrue(ReaderRules.fontStack(null, "ja").contains("EinkSerif"))
        // Explicit custom font still wins.
        assertTrue(ReaderRules.fontStack("mine.ttf", "en").startsWith("'ReaderFont'"))
    }

    @Test fun heroCoverOriginalAspectGridFixed() {
        assertEquals(0.75f, ReaderRules.coverAspectRatio(true, 600, 800), 0.001f)
        assertEquals(1.5f, ReaderRules.coverAspectRatio(true, 900, 600), 0.001f)
        assertEquals(2f / 3f, ReaderRules.coverAspectRatio(false, 900, 600), 0.001f)
        assertEquals(2f / 3f, ReaderRules.coverAspectRatio(true, 0, 0), 0.001f)
    }

    @Test fun settingsOutsideTapClosesWithoutPageTurn() {
        assertEquals(ReaderRules.SettingsTapAction.CLOSE_WITHOUT_PAGE_TURN,
            ReaderRules.settingsTapAction(true))
        assertEquals(ReaderRules.SettingsTapAction.NORMAL_TAP,
            ReaderRules.settingsTapAction(false))
    }

    @Test fun longPressCancelAndReadFromHere() {
        assertEquals(ReaderRules.LongPressMenuAction.RESUME_ORIGINAL,
            ReaderRules.longPressCancelAction(wasSpeaking = true))
        assertEquals(ReaderRules.LongPressMenuAction.STAY_PAUSED,
            ReaderRules.longPressCancelAction(wasSpeaking = false))
        assertEquals(ReaderRules.LongPressMenuAction.JUMP_AND_RESUME,
            ReaderRules.longPressReadFromHereAction(123))
        assertEquals(ReaderRules.ReadFromHere.JUMP,
            ReaderRules.readFromHereDecision(50, hasSegments = true, loadedTextEnd = 100))
        assertEquals(ReaderRules.ReadFromHere.RELOAD_THEN_JUMP,
            ReaderRules.readFromHereDecision(50, hasSegments = false, loadedTextEnd = 0))
        assertEquals(ReaderRules.ReadFromHere.RELOAD_THEN_JUMP,
            ReaderRules.readFromHereDecision(500, hasSegments = true, loadedTextEnd = 100))
        assertEquals(ReaderRules.ReadFromHere.INVALID,
            ReaderRules.readFromHereDecision(-1, hasSegments = true, loadedTextEnd = 100))
    }

    // ---- sentence splitting ------------------------------------------
    @Test fun hardWrappedEnglishStaysWholeSentence() {
        val t = "It was a bright cold day in April, and the clocks\nwere striking thirteen. Winston Smith hurried home."
        val ranges = ReaderRules.sentenceRanges(t, 0, t.length)
        assertEquals(2, ranges.size)
        assertTrue(t.substring(ranges[0]).contains("clocks\nwere striking"))
    }

    @Test fun abbreviationsDoNotCutSentence() {
        val t = "Mr. Smith met Dr. Jones at noon. They talked."
        val ranges = ReaderRules.sentenceRanges(t, 0, t.length)
        assertEquals(2, ranges.size)
        assertTrue(t.substring(ranges[0]).startsWith("Mr. Smith"))
    }

    @Test fun blankLineCutsSingleNewlineDoesNot() {
        val t = "第一行\n第二行。\n\n新段落開始"
        val ranges = ReaderRules.sentenceRanges(t, 0, t.length)
        assertEquals(2, ranges.size)
    }

    @Test fun narratorVoiceFollowsDisplayedScript() {
        // Ku: 繁體 display 曉臻, 簡體 display 曉曉, switching in the
        // app switches the narrator; 原文 follows the book tag.
        assertEquals("zh-TW-HsiaoChenNeural",
            ReaderRules.narratorEdgeVoice(ChineseMode.TRADITIONAL, "zh-CN"))
        assertEquals("zh-CN-XiaoxiaoNeural",
            ReaderRules.narratorEdgeVoice(ChineseMode.SIMPLIFIED, "zh-TW"))
        assertEquals("zh-CN-XiaoxiaoNeural",
            ReaderRules.narratorEdgeVoice(ChineseMode.ORIGINAL, "zh-CN"))
        assertEquals("zh-CN-XiaoxiaoNeural",
            ReaderRules.narratorEdgeVoice(ChineseMode.ORIGINAL, "zh-Hans"))
        assertEquals("zh-TW-HsiaoChenNeural",
            ReaderRules.narratorEdgeVoice(ChineseMode.ORIGINAL, "zh-TW"))
        assertEquals("zh-TW-HsiaoChenNeural",
            ReaderRules.narratorEdgeVoice(ChineseMode.ORIGINAL, null))
        // Both narrator voices reserved: a 繁/簡 switch can never
        // collide with a character assigned the other one.
        assertTrue(ReaderRules.isReservedNarratorVoice("zh-CN-XiaoxiaoNeural"))
        assertNull(ReaderRules.sanitizeCharacterVoice(
            cv("花萬紫", "zh-CN-XiaoxiaoNeural")).voiceName)
    }

    @Test fun quanDaoIsDialogueAndBeiHaishiKnown() {
        // Ku: 貝海石勸道：「…」 showed 路人26 although 貝海石 was
        // in the cast. 勸道 was missing from the speech-verb table,
        // so classification/subject parsing missed him entirely.
        for (quote in listOf('「', '“')) {
            assertEquals(ReaderRules.QuoteKind.DIALOGUE,
                ReaderRules.classifyQuote("貝海石勸道：", quote))
            assertEquals(ReaderRules.QuoteKind.DIALOGUE,
                ReaderRules.classifyQuote("貝海石劝道：", quote))
            assertEquals(ReaderRules.QuoteKind.DIALOGUE,
                ReaderRules.classifyQuote("他應道：", quote))
        }
        assertEquals(Gender.MALE, ReaderRules.knownSpeakerGender["貝海石"])
        // No colon still narrator, even with 勸.
        assertEquals(ReaderRules.QuoteKind.NARRATION,
            ReaderRules.classifyQuote("貝海石勸他", '「'))
    }

    // ---- 2026-12-16 batch: figure centre / NEW / spoken / offline ----
    @Test fun boatFigureCentreDxFromKuDebugNumbers() {
        // Ku debug build 50, 22sp: starts[1]=138.6, pw=912,
        // figure s=138.6 e=907.6 (width 769). Full-pw centre gives
        // dx=-72 (~71.5px each side); the old pageWidths[1]=754.34
        // centre gave +7, figure stuck right, blank column left.
        assertEquals(-72, ReaderRules.figureCentreDx(138.6, 912.0, 138.6, 769.0))
    }

    @Test fun unreadBookShowsNewNotPercent() {
        assertTrue(ReaderRules.isUnreadBook(0L))
        assertFalse(ReaderRules.isUnreadBook(1_700_000_000_000L))
    }

    @Test fun spokenTextMeiMoOnlyForTts() {
        // 麼 -> 么 (neutral me), 沒 -> 没 (méi) word-based;
        // 沉沒/淹沒/沒落 keep 沒 (mò is correct there, Ku).
        assertEquals("什么怎么這么", ReaderRules.spokenText("什麼怎麼這麼"))
        assertEquals("没有没關係没事没想到",
            ReaderRules.spokenText("沒有沒關係沒事沒想到"))
        assertEquals("沉沒淹沒沒落", ReaderRules.spokenText("沉沒淹沒沒落"))
        assertEquals("船沉沒了，没有人", ReaderRules.spokenText("船沉沒了，沒有人"))
        assertEquals("石破天道", ReaderRules.spokenText("石破天道"))
    }

    @Test fun offlineLockDecision() {
        // No network: lock local, manual Edge never retried.
        assertEquals(ReaderRules.EdgePlayback.LOCAL_LOCKED,
            ReaderRules.edgePlaybackDecision(hasNetwork = false, offlineLocked = false))
        assertEquals(ReaderRules.EdgePlayback.LOCAL_LOCKED,
            ReaderRules.edgePlaybackDecision(hasNetwork = false, offlineLocked = true))
        // Network back while locked: local until page boundary.
        assertEquals(ReaderRules.EdgePlayback.LOCAL_WAIT_PAGE,
            ReaderRules.edgePlaybackDecision(hasNetwork = true, offlineLocked = true))
        // Online, not locked: manual 雲夏 really tried.
        assertEquals(ReaderRules.EdgePlayback.TRY_EDGE,
            ReaderRules.edgePlaybackDecision(hasNetwork = true, offlineLocked = false))
    }
    // 依節錄 ReaderRules.fontStack 現行串接順序
    @Test fun fontStackCustomFirstThenBookerlyThenSerif() {
        val tail = "'EinkSerif','Noto Serif CJK TC','Source Han Serif TC','Noto Serif TC','Noto Serif',serif"
        assertEquals("'ReaderFont','Bookerly',$tail", ReaderRules.fontStack("custom_a.ttf", "en"))
        assertEquals("'ReaderFont',$tail", ReaderRules.fontStack("custom_a.ttf", "zh-TW"))
    }

    @Test fun otcFontNameDetection() {
        listOf("a.otc", "a.OTC", "a.OtC", ".OTC").forEach { assertTrue(ReaderRules.isOtcFontName(it)) }
        listOf(null, "", "a.otc.bak").forEach { assertFalse(ReaderRules.isOtcFontName(it)) }
    }

    // 期望值依節錄現行 orig 清理鏈
    @Test fun cleanFontFileNameBoundaries() {
        fun check(raw: String?, want: String) = assertEquals(want, ReaderRules.cleanFontFileName(raw))
        check(null, "font")                              // ?: "font"
        check("", "font")                                // ifBlank
        check("   ", "___")                              // 空格先換 _
        check("a".repeat(50) + ".ttf", "a".repeat(40))   // take(40)
        check("My Font!.ttf", "My_Font_")                // regex
        check("思源 宋體.otf", "思源_宋體")               // \p{L} 保留
        check("primary:Download/abc-1_2.ttf", "abc-1_2") // substringAfterLast('/')
        check("a.b.ttf", "a_b")                          // 只切最後副檔名
        check(".OTC", "font")                            // orig 為空
    }

}
