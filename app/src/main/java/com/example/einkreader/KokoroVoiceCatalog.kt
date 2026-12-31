package com.example.einkreader

/**
 * Official speaker catalog for k2-fsa/sherpa-onnx `kokoro-multi-lang-v1_1`
 * (source: https://k2-fsa.github.io/sherpa/onnx/tts/all/Chinese-English/kokoro-multi-lang-v1_1.html).
 *
 * Stored in `CharacterVoice.voiceName` with prefix `kokoro:` so names never
 * collide with Edge (`zh-TW-...`) or system (`cmn-tw-...`) voice identifiers.
 */
data class KokoroVoice(
    val id: String,
    val sid: Int,
    val gender: Gender,
    val locale: String,
    val note: String,
) {
    val voiceName: String get() = "${KokoroVoiceCatalog.PREFIX}$id"
    val label: String get() = "Kokoro $id（${gender.label}·$note）"
}

object KokoroVoiceCatalog {
    const val PREFIX = "kokoro:"
    const val MODEL_ID = "kokoro-int8-multi-lang-v1_1"
    const val SAMPLE_RATE = 24_000
    const val DEFAULT_NARRATOR_SID = 3   // zf_001 (Chinese female)
    const val DEFAULT_DIALOGUE_SID = 58  // zm_009 (Chinese male)

    private val chineseFemaleIds = listOf(
        "zf_001", "zf_002", "zf_003", "zf_004", "zf_005", "zf_006", "zf_007", "zf_008",
        "zf_017", "zf_018", "zf_019", "zf_021", "zf_022", "zf_023", "zf_024", "zf_026",
        "zf_027", "zf_028", "zf_032", "zf_036", "zf_038", "zf_039", "zf_040", "zf_042",
        "zf_043", "zf_044", "zf_046", "zf_047", "zf_048", "zf_049", "zf_051", "zf_059",
        "zf_060", "zf_067", "zf_070", "zf_071", "zf_072", "zf_073", "zf_074", "zf_075",
        "zf_076", "zf_077", "zf_078", "zf_079", "zf_083", "zf_084", "zf_085", "zf_086",
        "zf_087", "zf_088", "zf_090", "zf_092", "zf_093", "zf_094", "zf_099",
    )

    private val chineseMaleIds = listOf(
        "zm_009", "zm_010", "zm_011", "zm_012", "zm_013", "zm_014", "zm_015", "zm_016",
        "zm_020", "zm_025", "zm_029", "zm_030", "zm_031", "zm_033", "zm_034", "zm_035",
        "zm_037", "zm_041", "zm_045", "zm_050", "zm_052", "zm_053", "zm_054", "zm_055",
        "zm_056", "zm_057", "zm_058", "zm_061", "zm_062", "zm_063", "zm_064", "zm_065",
        "zm_066", "zm_068", "zm_069", "zm_080", "zm_081", "zm_082", "zm_089", "zm_091",
        "zm_095", "zm_096", "zm_097", "zm_098", "zm_100",
    )

    val voices: List<KokoroVoice> = buildList {
        add(KokoroVoice("af_maple", 0, Gender.FEMALE, "en-US", "美英"))
        add(KokoroVoice("af_sol", 1, Gender.FEMALE, "en-US", "美英"))
        add(KokoroVoice("bf_vale", 2, Gender.FEMALE, "en-GB", "英音"))
        chineseFemaleIds.forEachIndexed { idx, id ->
            add(KokoroVoice(id, 3 + idx, Gender.FEMALE, "zh-CN", "中英"))
        }
        chineseMaleIds.forEachIndexed { idx, id ->
            add(KokoroVoice(id, 58 + idx, Gender.MALE, "zh-CN", "中英"))
        }
    }

    /** Chinese voices first (default narrator/dialogue at the top), English voices last. */
    val pickerOrder: List<KokoroVoice> =
        voices.filter { it.sid in 3..102 } + voices.filter { it.sid in 0..2 }

    private val byNameMap: Map<String, KokoroVoice> = voices.associateBy { it.voiceName }
    private val bySidMap: Map<Int, KokoroVoice> = voices.associateBy { it.sid }

    fun isKokoroVoice(voiceName: String?): Boolean =
        voiceName != null && voiceName.startsWith(PREFIX)

    fun byVoiceName(voiceName: String?): KokoroVoice? =
        if (voiceName == null) null else byNameMap[voiceName]

    fun bySid(sid: Int): KokoroVoice? = bySidMap[sid]

    fun displayLabel(voiceName: String?): String? = byVoiceName(voiceName)?.label
}
