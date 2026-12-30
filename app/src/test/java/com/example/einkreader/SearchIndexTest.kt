package com.example.einkreader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchIndexTest {
    @Test fun noterefTargetParagraphIsExcludedFromSearchText() {
        val visible = SearchIndex.visibleText(
            """<p>正文<a epub:type="noteref" href="#note-1">註1</a>後續。</p>
                <p id="note-1">這段註解只供彈出視窗閱讀。</p>"""
        )

        assertTrue(visible.contains("正文"))
        assertTrue(visible.contains("後續"))
        assertFalse(visible.contains("這段註解只供彈出視窗閱讀"))
    }

    @Test fun footnoteListsAndTheirPrecedingHeadingOrRuleAreExcluded() {
        val visible = SearchIndex.visibleText(
            """<p>正文<a epub:type="noteref" href="#note-1">[1]</a></p>
                <h2>註釋</h2>
                <ol><li id="note-1">第一個隱藏註解</li><li id="note-2">第二個隱藏註解</li></ol>
                <hr>
                <section epub:type="footnotes"><p>section 中的隱藏註解</p></section>
                <p>章末正文</p>"""
        )

        assertTrue(visible.contains("正文"))
        assertTrue(visible.contains("章末正文"))
        assertFalse(visible.contains("註釋"))
        assertFalse(visible.contains("第一個隱藏註解"))
        assertFalse(visible.contains("第二個隱藏註解"))
        assertFalse(visible.contains("section 中的隱藏註解"))
    }

    @Test fun simplifiedQueryFindsTraditionalTextAndKeepsBookOffset() {
        val traditional = "前言。兩個小傢伙後續。"
        val hits = SearchIndex.search(
            query = "两个小家伙",
            chapterTexts = listOf(traditional),
            titleForChapter = { "第一章" },
            simplify = { text -> text.replace("兩", "两").replace("個", "个").replace("傢", "家") },
        )

        assertEquals(1, hits.size)
        assertEquals("第一章", hits.single().title)
        assertEquals("兩個小傢伙後續。", hits.single().preview)
        assertEquals(5, hits.single().matchLength)
        assertEquals(3, hits.single().normOffset)
    }
}
