package com.example.einkreader

import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Build 80 regression tests (pure JVM, no device). */
class BuildEightyTest {

    // ---------------- item 2: bookmark state follows the page, no distance heuristic ----------------
    private val bm = ReaderViewModel.Bookmark(chapter = 3, title = "t", preview = "p", normOffset = 1200)
    private val pageA = Triple(0, 1000, 1500)        // (page index, start, end)
    private val pageB = Triple(1, 1500, 2100)
    private val pageC = Triple(2, 2100, 2700)

    private fun on(b: ReaderViewModel.Bookmark, chapter: Int, p: Triple<Int, Int, Int>) =
        b.isOn(chapter, p.first, p.second, p.third)

    @Test fun bookmarkedPageIsSolid_nextPagesHollow_returnIsSolid() {
        assertTrue(on(bm, 3, pageA))
        assertFalse("next page must be hollow", on(bm, 3, pageB))
        assertFalse("third page must be hollow", on(bm, 3, pageC))
        assertTrue("turning back must be solid again", on(bm, 3, pageA))
    }

    @Test fun otherChapterIsHollow() = assertFalse(on(bm, 4, pageA))

    @Test fun imageOnlyPageMatchesByPageIndexOnly() {
        val img = ReaderViewModel.Bookmark(3, "t", "p", 1200, page = 5)
        assertTrue(img.isOn(3, 5, -1, -1))
        assertFalse(img.isOn(3, 6, -1, -1))
        assertFalse("a text bookmark never matches an image-only page", bm.isOn(3, 5, -1, -1))
    }

    // ---------------- item 5: every chapter reachable from the TOC ----------------
    private fun doc(body: String) = Jsoup.parse("<html><body>$body</body></html>", "", Parser.xmlParser())

    @Test fun missingChapter8IsInsertedBetween7And9() {
        val spine = (1..10).map { "ch$it.xhtml" }
        val toc = spine.mapIndexedNotNull { i, p -> if (i == 7) null else TocEntry("第${i + 1}章", p, null, i, 1) }.toMutableList()
        TocReconciler.addMissingChapters(toc, spine) { i -> if (i == 7) "第八章" else null }
        assertEquals(spine.size, toc.size)
        assertEquals(listOf(6, 7, 8), toc.map { it.spineIndex }.subList(6, 9))
        assertEquals("第八章", toc[7].title)
        assertEquals("depth follows the sibling chapter", 1, toc[7].depth)
    }

    @Test fun continuationFileWithoutHeadingIsNotAdded() {
        val spine = listOf("a.xhtml", "a_2.xhtml")
        val toc = mutableListOf(TocEntry("A", "a.xhtml", null, 0, 0))
        TocReconciler.addMissingChapters(toc, spine) { i -> TocReconciler.openingHeading(doc("<p>continues</p>")) }
        assertEquals(1, toc.size)
    }

    @Test fun openingHeadingSeesThroughWrapper() {
        assertEquals("第八章", TocReconciler.openingHeading(doc("<div><h2>第八章</h2><p>x</p></div>")))
        assertNull(TocReconciler.openingHeading(doc("<p>x</p><h2>later</h2>")))
    }
}
