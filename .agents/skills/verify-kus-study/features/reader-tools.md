# Feature: `reader-tools` — 書籤、全文搜尋、詞典與註腳

Entry points: Inside `EinkReaderScreen(vm)` (requires an open real EPUB).

## Sub-features

- `MAPPED-UNVERIFIED` — Quick bookmark toggle via top-right bookmark icon (`contentDescription = "書籤"`, `vm.toggleBookmark()`): solid icon when `isBookmarkedHere()` matches current chapter/page offset span, hollow otherwise; shows transient toast `已加書籤` / `已移除書籤`.
- `MAPPED-UNVERIFIED` — Bookmarks list overlay (`書籤清單` icon in `TopBar` -> `vm.showBookmarks`): shows `書籤`, `加書籤` button, empty state `尚無書籤`, saved entries (title, preview, date, percent), jump on tap (`vm.jumpBookmark`), delete icon (`contentDescription = "刪除書籤"`).
- `MAPPED-UNVERIFIED` — Live in-book search (`search` icon in `TopBar` -> `SearchPanel`): debounced 300 ms live search (`vm.searchBook`), keyword input (`關鍵字`), `清除`, `關閉`, status (`搜尋中…` / `查無資料` / `共找到 N 筆`), recent search history (`最近搜尋`), Simplified/Traditional cross-matching, and jump-with-highlight to result.
- `MAPPED-UNVERIFIED` — Offline MOE dictionary lookup (`DictRepository`, ~165k entries loaded from `app/src/main/assets/dict/moedict.b64.part00..11`): long-press text with TTS off goes straight to `DictPopover` (`查詞中…` / `查無此詞` / pinyin + parsed senses); with TTS active it opens `LongPressMenuOverlay` (`從這裡朗讀` / `查詞典` / `取消`).
- `MAPPED-UNVERIFIED` — Footnote popover (`FootnotePopover`): triggered via JS bridge `onFootnote`, renders with build 65 font-slot rule (`SERIF` / `KAI` / `SANS` / `MONO` / `BOOK`).

## How to get to it (user POV)

1. Open a real EPUB in `EinkReaderScreen`.
2. Tap the top-right bookmark icon to toggle a bookmark, or open `TopBar` -> `書籤清單`.
3. Open `TopBar` -> `search` icon and type a Traditional or Simplified keyword.
4. Long-press a word inside the WebView to open `DictPopover` (or `LongPressMenuOverlay` during narration).
5. Tap a footnote marker in an EPUB chapter to open `FootnotePopover`.

## Driving it with Emulator QA (`emulator-qa.yml`)

Currently **no instrumented test** exercises bookmarks, search, dictionary lookup, or footnotes on the Android emulator.

To verify in a future PR:
- Import or load a real EPUB containing footnotes and known Traditional/Simplified terms.
- For bookmarks, verify persistence by closing/reopening the book or reading `bm_<bookId>` in SharedPreferences as a read-only side-effect check.
- For search, verify result count and post-jump highlighted offset.
- For dictionary, confirm first lookup completes off the main thread without ANR and renders real definitions (not `查無此詞`) for a known MOE entry.

## Gotchas

- Opening `SearchPanel` automatically stops TTS (`vm.stopTts()`).
- Pressing system Back while `SearchPanel` is open first hides the IME if open, and only closes `SearchPanel` on the next Back.
- Bookmarks are keyed by `normOffset` (first text offset of the page) in `bm_<bookId>` SharedPreferences; `pageStartOffset` / `pageEndOffset` start at `-1` until JS reports the laid-out page.
- `DictRepository` streams 12 Base64-encoded gzipped TSV parts (`part00`..`part11`); cold-start preload runs on `Dispatchers.IO`.
- Note: `ReaderViewModel.kt` stops/clears selection highlights on tap elsewhere or dismiss; verify highlights are cleared after closing `DictPopover` / `LongPressMenuOverlay`.
