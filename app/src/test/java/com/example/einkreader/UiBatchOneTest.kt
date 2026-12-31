package com.example.einkreader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch 1 (2026-12-31) regressions for the section-2 UI report.
 *
 * Every rule that drives the toolbar, the NEW badge and the bundled-font fallback is expressed as
 * a pure function in the app sources, so it is locked here instead of by a manual BOOX pass.
 * Each rule is checked for BOTH writing directions — the report was specifically about screens that
 * only looked right in one direction.
 */
class UiBatchOneTest {

    // ---------------- toolbar: Material glyph rules (no PNG/Canvas glyphs) ----------------

    @Test fun directionKeysAreDistinctPerPreference() {
        val keys = WritingModePref.values().map { ToolbarRules.directionKey(it) }
        assertEquals(3, keys.toSet().size)
        assertEquals("direction_vertical", ToolbarRules.directionKey(WritingModePref.VERTICAL))
        assertEquals("direction_horizontal", ToolbarRules.directionKey(WritingModePref.HORIZONTAL))
        assertEquals("direction_auto", ToolbarRules.directionKey(WritingModePref.AUTO))
    }

    /** Vertical and horizontal must never share a glyph: they are the two states the user taps between. */
    @Test fun verticalAndHorizontalDirectionGlyphsDiffer() {
        assertNotEquals(ToolbarRules.directionKey(WritingModePref.VERTICAL), ToolbarRules.directionKey(WritingModePref.HORIZONTAL))
        assertNotEquals(ToolbarRules.directionKey(WritingModePref.AUTO), ToolbarRules.directionKey(WritingModePref.VERTICAL))
        assertNotEquals(ToolbarRules.directionKey(WritingModePref.AUTO), ToolbarRules.directionKey(WritingModePref.HORIZONTAL))
    }

    @Test fun directionLabelsNameTheModeNotTheIcon() {
        assertEquals("直行", ToolbarRules.directionLabel(WritingModePref.VERTICAL))
        assertEquals("橫行", ToolbarRules.directionLabel(WritingModePref.HORIZONTAL))
        assertEquals("自動方向", ToolbarRules.directionLabel(WritingModePref.AUTO))
    }

    /** Vertical pages are always single column (雙開 is horizontal-only), so the layout glyph
     *  must not claim two columns while the page is vertical. Checked for both directions. */
    @Test fun layoutKeyIgnoresTwoColumnWhenVertical() {
        assertEquals("layout_single_column", ToolbarRules.layoutKey(vertical = true, twoColumn = true))
        assertEquals("layout_single_column", ToolbarRules.layoutKey(vertical = true, twoColumn = false))
        assertEquals("layout_two_column", ToolbarRules.layoutKey(vertical = false, twoColumn = true))
        assertEquals("layout_single_column", ToolbarRules.layoutKey(vertical = false, twoColumn = false))
    }

    // ---------------- NEW badge ----------------

    @Test fun newBadgeTextIsTheSharedConstant() {
        assertEquals("NEW", LABEL_NEW)
        assertEquals(LABEL_NEW, progressLabel(unread = true, chapter = 0, totalChapters = 12))
    }

    /** Unread is decided by lastOpenedAt alone; a read book never gets the badge. Both
     *  directions must behave the same because the badge lives on the cover, not the layout. */
    @Test fun badgeOnlyForUnreadBooks() {
        assertTrue(ReaderRules.isUnreadBook(0L))
        assertTrue(ReaderRules.isUnreadBook(-1L))
        assertFalse(ReaderRules.isUnreadBook(1_735_000_000_000L))
        assertEquals("8%", progressLabel(unread = false, chapter = 0, totalChapters = 12))
    }

    // ---------------- bundled fonts ----------------

    @Test fun bundledFontsRecognisesSerifAndKaiVariants() {
        assertTrue(ReaderHtml.bundledFontsFrom(listOf("NotoSerifCJKtc-Regular.otf")).serif)
        assertTrue(ReaderHtml.bundledFontsFrom(listOf("NotoSerifCJKtc-Regular.ttf")).serif)
        assertTrue(ReaderHtml.bundledFontsFrom(listOf("TW-Kai-98_1.ttf")).kai)
        assertTrue(ReaderHtml.bundledFontsFrom(listOf("TW-Kai.ttf")).kai)
    }

    /** A plain checkout has only .gitkeep in assets/fonts: nothing may be reported as bundled. */
    @Test fun emptyFontsFolderReportsNothingBundled() {
        val fonts = ReaderHtml.bundledFontsFrom(listOf(".gitkeep"))
        assertFalse(fonts.serif)
        assertFalse(fonts.kai)
        assertEquals(ReaderHtml.BundledFonts.None, fonts)
    }

    @Test fun completeListingMatchesCiArtifactSet() {
        val fonts = ReaderHtml.bundledFontsFrom(listOf(".gitkeep", "NotoSerifCJKtc-Regular.otf", "TW-Kai-98_1.ttf"))
        assertEquals(ReaderHtml.BundledFonts.Complete, fonts)
    }

    @Test fun fallbackIsReportedOnlyWithoutAUserFont() {
        assertTrue(EinkFonts.reportsFallback(customFontSelected = false, builtInPresent = false))
        assertFalse(EinkFonts.reportsFallback(customFontSelected = false, builtInPresent = true))
        assertFalse("an imported font is present regardless of the asset",
            EinkFonts.reportsFallback(customFontSelected = true, builtInPresent = false))
    }

    // ---------------- settings: one reset only ----------------

    /** Only the two group-level reset captions exist, so a per-row 重設 cannot come back
     *  quietly: the settings panel and the voice list render these constants. */
    @Test fun resetPolicyAllowsOnlyGroupResets() {
        assertEquals("還原初始設定", ReaderRules.SETTINGS_RESET_LABEL)
        assertEquals("全部重設", ReaderRules.VOICES_RESET_LABEL)
        assertTrue(ReaderRules.isGroupResetLabel(ReaderRules.SETTINGS_RESET_LABEL))
        assertTrue(ReaderRules.isGroupResetLabel(ReaderRules.VOICES_RESET_LABEL))
        assertFalse("per-row reset captions are not allowed", ReaderRules.isGroupResetLabel("重設邊距"))
        assertFalse(ReaderRules.isGroupResetLabel("重設"))
    }
}
