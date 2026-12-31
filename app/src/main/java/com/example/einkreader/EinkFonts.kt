package com.example.einkreader

import androidx.compose.ui.text.font.FontFamily

/**
 * Font family used by every native (Compose) surface: the home shelf, the hero row, dialogs and
 * the reader's own chrome.
 *
 * The book text itself is rendered in a WebView from the bundled `@font-face` faces (思源宋體
 * `NotoSerifCJKtc-Regular.otf`, 全字庫正楷體 `TW-Kai-98_1.ttf`). The native UI cannot reuse those
 * files: a Compose [FontFamily] needs either a `res/font` entry, which would mean committing a
 * multi-megabyte font that `.gitignore` deliberately keeps out of the repo and CI downloads at
 * build time, or a runtime `Typeface`, which Compose only accepts through an internal API.
 *
 * So the native surfaces ask the platform for a *serif* face. Leaving the default (no
 * `fontFamily`) instead resolved to whatever the device shipped as its default UI font —
 * 標楷體/宋體-ish on Ku's BOOX and sans-serif on stock Android — which is why the homepage looked
 * like a different typeface from the book text. `FontFamily.Serif` maps to Noto Serif CJK on
 * Android 7+, i.e. the same typeface family as the bundled Source Han Serif subset the reader
 * uses, so shelf and page finally match and the choice no longer depends on the device default.
 */
object EinkFonts {
    /** Native UI family. Kept as one val so no screen can drift back to the platform default. */
    val Shelf: FontFamily = FontFamily.Serif

    /**
     * Cursive slot (楷體 passages) for native surfaces: [FontFamily.Cursive] resolves to a
     * casual/handwritten face on stock Android and is the closest platform equivalent of the
     * reader's TW-Kai. Used only for preview text, never for layout-critical labels.
     */
    val ShelfKai: FontFamily = FontFamily.Cursive

    /**
     * Whether the reader can actually show the face its settings card names.
     *
     * Pure, so the fallback rule is unit-testable: a card that points at a bundled asset which is
     * not in the APK (fonts are CI-fetched) must be reported as falling back to the system serif.
     */
    fun reportsFallback(customFontSelected: Boolean, builtInPresent: Boolean): Boolean =
        !customFontSelected && !builtInPresent
}
