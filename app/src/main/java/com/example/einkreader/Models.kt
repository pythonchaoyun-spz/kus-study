package com.example.einkreader

enum class WritingModePref { AUTO, VERTICAL, HORIZONTAL }
enum class ChineseMode { ORIGINAL, TRADITIONAL, SIMPLIFIED }

/** Per-book narration (Ku): PURE = 純朗誦， narrator voice only;
 *  RADIO = 廣播劇， character voices for dialogue. Chosen from the
 *  bookshelf long-press menu and persisted per book. */
enum class NarrationMode { PURE, RADIO }

data class ReaderSettings(
    val fontSizeSp: Float = 22f,          // 14..42
    val lineHeight: Float = 1.8f,
    val letterSpacingEm: Float = 0f,
    val writingMode: WritingModePref = WritingModePref.AUTO,
    val chineseMode: ChineseMode = ChineseMode.ORIGINAL,
    val twoColumn: Boolean = false,       // horizontal-tb only
    val marginDp: Int = 40,
    val tapZonePercent: Int = 30,
    val fullRefreshEvery: Int = 10,       // 0 = off
    val useBookCss: Boolean = true,
    val customFontFile: String? = null,
    val customKaiFontFile: String? = null,   // file name inside filesDir/fonts
    val ttsRate: Float = 1f,
)

data class TocEntry(
    val title: String,
    val path: String,
    val fragment: String?,
    val spineIndex: Int,
    val depth: Int,
)

data class BookInfo(
    val id: String,
    val title: String,
    val author: String,
    val language: String,
    val spine: List<String>,
    val toc: List<TocEntry>,
    val prefersVertical: Boolean,
    val coverPath: String? = null,
)

data class LibraryItem(
    val id: String,
    val title: String,
    val author: String,
    val language: String,
    val fileName: String,
    val chapter: Int = 0,
    val offset: Int = 0,
    val srcKey: String = "",
    val totalChapters: Int = 0,
    val coverFile: String = "",
    val lastOpenedAt: Long = 0L,
    /** Whole-book cast determined at import (JSON array of
     *  name/gender/age/voice/pitch/locked), so voices stay fixed
     *  across chapters instead of being re-judged per chapter. */
    val rolesJson: String = "",
    val rolesReady: Boolean = false,
    /** 純朗誦 / 廣播劇 for this book. Default RADIO preserves the
     *  behaviour of books imported before this setting existed;
     *  English books are narrator-only either way (Ku). */
    val narrationMode: NarrationMode = NarrationMode.PURE,
    val settingsJson: String = "", val addedAt: Long = 0L,
)

data class Restore(val offset: Int = 0, val atEnd: Boolean = false, val anchor: String? = null,
                   /** Search jump: highlight exactly this many chars at the
                    *  anchor (the matched keyword), not the whole preview
                    *  snippet the anchor carries for disambiguation. */
                   val highlightLength: Int = 0, val anchorOffset: Int = -1)

/** One search hit: [preview] starts at the match (so the anchor can
 *  find this occurrence), [matchLength] is the matched variant's
 *  length in the book text (簡繁 variant may differ from the query). */
data class SearchResult(val chapter: Int, val title: String,
                        val preview: String, val matchLength: Int, val normOffset: Int = -1)

data class PageLoad(val html: String, val baseUrl: String, val token: Int, val vertical: Boolean, val language: String = "")

/** Footnote bubble font (build 65): default serif 宋體 slot; only an
 *  epub CSS font-family explicitly specifying cursive/楷 switches to
 *  the 楷體 slot; other specified families are respected as-is. */
enum class FootnoteFont { SERIF, KAI, SANS, MONO, BOOK }

data class FootnoteCard(val html: String, val vertical: Boolean, val token: Int,
                        val font: FootnoteFont = FootnoteFont.SERIF,
                        val bookFamily: String? = null)

data class JsCmd(val script: String, val callback: ((String?) -> Unit)? = null)
