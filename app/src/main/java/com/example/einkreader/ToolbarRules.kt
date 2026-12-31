package com.example.einkreader

/**
 * Pure rules behind the reader top bar.
 *
 * Kept free of Compose/Material imports on purpose: the top bar renders a Material icon vector for
 * each state, but the *decision* (which glyph, which label) is plain data. Tests can then lock the
 * behaviour for both writing directions without loading any Android class, and the UI file stays a
 * thin key -> [androidx.compose.ui.graphics.vector.ImageVector] lookup.
 */
object ToolbarRules {

    /** Writing-mode glyph key: 直行向下、橫行向右、自動跟隨書籍設定. */
    fun directionKey(pref: WritingModePref): String = when (pref) {
        WritingModePref.VERTICAL -> "direction_vertical"
        WritingModePref.HORIZONTAL -> "direction_horizontal"
        WritingModePref.AUTO -> "direction_auto"
    }

    /** Accessibility/content description naming the current mode, not the icon. */
    fun directionLabel(pref: WritingModePref): String = when (pref) {
        WritingModePref.VERTICAL -> "直行"
        WritingModePref.HORIZONTAL -> "橫行"
        WritingModePref.AUTO -> "自動方向"
    }

    /**
     * Column-layout glyph key.
     *
     * Vertical pages never split into two columns (engine ignores `twoColumn` while vertical, and
     * the toolbar only answers 暫不支援雙開), so the key must not advertise a two-column spread.
     */
    fun layoutKey(vertical: Boolean, twoColumn: Boolean): String =
        if (!vertical && twoColumn) "layout_two_column" else "layout_single_column"
}
