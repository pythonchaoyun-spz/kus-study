# Feature: `reader-core` — 閱讀器開啟與翻頁導覽

Entry point: Tapping a book in `ContinueRow` or `ShelfGrid` calls `vm.openBook(book)`, which loads `vm.info` and causes `MainActivity` to render `EinkReaderScreen(vm)` (`app/src/main/java/com/example/einkreader/EinkReaderScreen.kt`).

## Sub-features

- `MAPPED-UNVERIFIED` — Opening an imported EPUB renders chapter content inside WebView via `ReaderHtml.build(...)` and `WebViewAssetLoader`.
- `MAPPED-UNVERIFIED` — Tap-zone page turns (`vm.onTap(x, y)`): left/right zones turn prev/next in horizontal mode and mirror in vertical-rl mode.
- `MAPPED-UNVERIFIED` — Swipe page turns (`vm.onSwipe(right)`): mirrored in vertical-rl mode (swipe right = next, swipe left = previous).
- `MAPPED-UNVERIFIED` — Hardware volume / page-turn key handling (`MainActivity.onKeyDown` -> `vm.isPageKey` / `vm.onHardwareKey`, ignoring hold-to-repeat).
- `MAPPED-UNVERIFIED` — Reader footer tap on `${vm.page + 1}/${vm.total}頁 ${vm.bookPercent}%` opens `PageJumpOverlay` (`跳到第 N / M 頁`, `－`/`＋`, `跳頁`/`取消`); long-press opens `DebugOverlay` (`Debug 資訊`).
- `MAPPED-UNVERIFIED` — Table of contents (`TocOverlay`, `目錄`): opened via footer chapter title tap or top-bar `toc` button; highlights current chapter with `● `.
- `MAPPED-UNVERIFIED` — Full-screen `ImageViewer` for inline figures/images.
- `MAPPED-UNVERIFIED` — Top-bar `refresh` (`vm.fullRefresh()`), `split` single/dual column toggle (disabled in vertical-rl with toast `暫不支援雙開`), and `back_arrow` (`vm.closeBook()`) / system Back (`vm.onBack()`).

## How to get to it (user POV)

1. Tap any book cover on `首頁` (`ContinueRow` or `ShelfGrid`).
2. Read the rendered WebView page; tap left/right margins, swipe, or press volume keys to turn pages.
3. Tap the center area to reveal `TopBar` (`back_arrow`, `toc`, `書籤清單`, `split`, `refresh`, `search`, `gear`) and tap the footer chapter title or page counter for TOC / page jump.

## Driving it with Emulator QA (`emulator-qa.yml`)

Currently **no instrumented test** opens a real EPUB in `EinkReaderScreen` on the emulator. (As noted in `ScreenshotTest.kt`, reader panels are intentionally not captured yet.)

Auxiliary non-Android harness:
- `qa/figure-harness/` runs desktop Blink (`puppeteer-core` + `@sparticuz/chromium`) against HTML extracted from `ReaderHtml.kt` (`extract.py` + `make_stress_epub.py` + `m.mjs`, `fixture.mjs`, `grid.mjs`, `ext.mjs`, `check_figure_results.py`).
- README baseline (2026-12-26): matrix 28/28, fixture >= 57/68, grid 27/27, ext 6/12.
- `qa/figure-harness/` is **not** run in GitHub Actions and **cannot** substitute for Android emulator evidence.

## Gotchas

- `SeededHomeFixture` creates catalog records with fake `srcKey` values (`qa-seeded-home/<id>.epub`) and no real EPUB files, so tapping a seeded book cannot verify reader rendering.
- `vertical-rl` mirrors both tap zones and swipe directions, and disables dual-column mode.
- The `TopBar` icons (`back_arrow`, `toc`, `refresh`, `gear`, `split`) are drawn via `PngButton` / `IconButton` Canvas rather than standard text labels, so UI tests may need test tags, coordinates, or accessibility semantics updates if driving them.
- `MainActivity` uses immersive mode (`hideSystemNavBar()`), hiding the system navigation bar and revealing it transiently on edge swipe.
