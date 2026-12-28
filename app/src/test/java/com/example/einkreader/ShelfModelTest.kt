package com.example.einkreader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShelfModelTest {

    /** Item count that fills exactly two pages. */
    private val twoPagesCount = GRID_PAGE_SIZE * 2

    /** Item count that spills one item onto a second page. */
    private val oneOverCount = GRID_PAGE_SIZE + 1

    /** Page count used for window tests that exceed the button limit. */
    private val manyPages = 20

    /** Bytes in one kibibyte for size tests. */
    private val kb = 1024L

    /** Bytes in one mebibyte for size tests. */
    private val mb = kb * kb

    /** Bytes in one gibibyte for size tests. */
    private val gb = mb * kb

    private fun item(
        id: String,
        title: String = "T$id",
        author: String = "A$id",
        chapter: Int = 0,
        offset: Int = 0,
        lastOpenedAt: Long = 0L,
        srcKey: String = ""
    ) = LibraryItem(
        id = id,
        title = title,
        author = author,
        language = "en",
        fileName = "$id.epub",
        chapter = chapter,
        offset = offset,
        srcKey = srcKey,
        lastOpenedAt = lastOpenedAt
    )

    // currentBook

    @Test
    fun currentBook_nullWhenNeverOpened() {
        assertNull(currentBook(listOf(item("a"), item("b"))))
    }

    @Test
    fun currentBook_nullWhenEmpty() {
        assertNull(currentBook(emptyList()))
    }

    @Test
    fun currentBook_mostRecentWins() {
        val books = listOf(item("a", lastOpenedAt = 5), item("b", lastOpenedAt = 9))
        assertEquals("b", currentBook(books)?.id)
    }

    @Test
    fun currentBook_tieBrokenByChapterThenOffset() {
        val byChapter = listOf(
            item("a", lastOpenedAt = 5, chapter = 1),
            item("b", lastOpenedAt = 5, chapter = 2)
        )
        assertEquals("b", currentBook(byChapter)?.id)
        val byOffset = listOf(
            item("a", lastOpenedAt = 5, chapter = 2, offset = 10),
            item("b", lastOpenedAt = 5, chapter = 2, offset = 20)
        )
        assertEquals("b", currentBook(byOffset)?.id)
    }

    @Test
    fun currentBook_ignoresUnopenedEvenWithProgress() {
        val books = listOf(
            item("a", lastOpenedAt = 0, chapter = 9, offset = 9),
            item("b", lastOpenedAt = 1)
        )
        assertEquals("b", currentBook(books)?.id)
    }

    // arrangeShelf

    @Test
    fun arrangeShelf_removesCurrentBook() {
        val books = listOf(item("a", lastOpenedAt = 1), item("b", lastOpenedAt = 2))
        val result = arrangeShelf(books, "b", "", "recent")
        assertEquals(listOf("a"), result.map { it.id })
    }

    @Test
    fun arrangeShelf_nullCurrentKeepsAll() {
        val books = listOf(item("a"), item("b"))
        assertEquals(2, arrangeShelf(books, null, "", "recent").size)
    }

    @Test
    fun arrangeShelf_ordersRecentThenChapterThenOffset() {
        val books = listOf(
            item("a", lastOpenedAt = 1),
            item("b", lastOpenedAt = 3, chapter = 1),
            item("c", lastOpenedAt = 3, chapter = 2),
            item("d", lastOpenedAt = 3, chapter = 2, offset = 5)
        )
        val result = arrangeShelf(books, null, "", "recent")
        assertEquals(listOf("d", "c", "b", "a"), result.map { it.id })
    }

    @Test
    fun arrangeShelf_unknownSortModeFallsBackToRecent() {
        val books = listOf(item("a", lastOpenedAt = 1), item("b", lastOpenedAt = 2))
        val recent = arrangeShelf(books, null, "", "recent").map { it.id }
        assertEquals(recent, arrangeShelf(books, null, "", "title").map { it.id })
        assertEquals(recent, arrangeShelf(books, null, "", "").map { it.id })
    }

    @Test
    fun arrangeShelf_filtersByQueryCaseInsensitive() {
        val books = listOf(
            item("a", title = "Dune"),
            item("b", title = "Emma", author = "Jane Austen")
        )
        assertEquals(listOf("a"), arrangeShelf(books, null, "dUNe", "recent").map { it.id })
        assertEquals(listOf("b"), arrangeShelf(books, null, "austen", "recent").map { it.id })
        assertTrue(arrangeShelf(books, null, "zzz", "recent").isEmpty())
    }

    @Test
    fun arrangeShelf_blankQueryKeepsAll() {
        val books = listOf(item("a"), item("b"))
        assertEquals(2, arrangeShelf(books, null, "   ", "recent").size)
    }

    // paging

    @Test
    fun gridConstants() {
        assertEquals(12, GRID_PAGE_SIZE)
    }

    @Test
    fun pageCount_atLeastOne() {
        assertEquals(1, pageCount(0))
        assertEquals(1, pageCount(1))
        assertEquals(1, pageCount(GRID_PAGE_SIZE))
        assertEquals(2, pageCount(oneOverCount))
        assertEquals(2, pageCount(twoPagesCount))
    }

    @Test
    fun clampPage_staysInRange() {
        assertEquals(0, clampPage(-3, twoPagesCount))
        assertEquals(1, clampPage(99, twoPagesCount))
        assertEquals(0, clampPage(5, 0))
        assertEquals(1, clampPage(1, twoPagesCount))
    }

    @Test
    fun pageItems_slicesAndClamps() {
        val items = (0 until oneOverCount).toList()
        assertEquals((0 until GRID_PAGE_SIZE).toList(), pageItems(items, 0))
        assertEquals(listOf(GRID_PAGE_SIZE), pageItems(items, 1))
        assertEquals(listOf(GRID_PAGE_SIZE), pageItems(items, 50))
        assertEquals((0 until GRID_PAGE_SIZE).toList(), pageItems(items, -1))
        assertTrue(pageItems(emptyList<Int>(), 3).isEmpty())
    }

    @Test
    fun visiblePageNumbers_fewPagesShowsAll() {
        assertEquals(listOf(0), visiblePageNumbers(0, 1))
        assertEquals(listOf(0, 1, 2), visiblePageNumbers(1, 3))
    }

    @Test
    fun visiblePageNumbers_windowContainsPageAndStaysInside() {
        for (page in 0 until manyPages) {
            val window = visiblePageNumbers(page, manyPages)
            assertEquals(MAX_PAGE_BUTTONS, window.size)
            assertTrue(page in window)
            assertTrue(window.first() >= 0)
            assertTrue(window.last() <= manyPages - 1)
            assertEquals(window, (window.first()..window.last()).toList())
        }
    }

    @Test
    fun visiblePageNumbers_edgesAndCustomMax() {
        assertEquals((0 until MAX_PAGE_BUTTONS).toList(), visiblePageNumbers(0, manyPages))
        assertEquals(
            ((manyPages - MAX_PAGE_BUTTONS) until manyPages).toList(),
            visiblePageNumbers(manyPages - 1, manyPages)
        )
        assertEquals(listOf(4, 5, 6), visiblePageNumbers(5, manyPages, 3))
    }

    @Test
    fun visiblePageNumbers_outOfRangePageIsClamped() {
        assertEquals((0 until MAX_PAGE_BUTTONS).toList(), visiblePageNumbers(-4, manyPages))
        assertEquals(
            ((manyPages - MAX_PAGE_BUTTONS) until manyPages).toList(),
            visiblePageNumbers(500, manyPages)
        )
    }

    // progressLabel

    @Test
    fun progressLabel_newWhenUnread() {
        assertEquals("NEW", progressLabel(true, 0, 10))
        assertEquals("NEW", progressLabel(true, 0, 0))
    }

    @Test
    fun progressLabel_percentWhenChaptersKnown() {
        assertEquals("10%", progressLabel(false, 0, 10))
        assertEquals("50%", progressLabel(false, 4, 10))
        assertEquals("100%", progressLabel(false, 9, 10))
        assertEquals("33%", progressLabel(false, 0, 3))
    }

    @Test
    fun progressLabel_emptyWithoutTotal() {
        assertEquals("", progressLabel(false, 3, 0))
        assertEquals("", progressLabel(false, 3, -1))
    }

    // formatFileSize

    @Test
    fun formatFileSize_bytes() {
        assertEquals("0 B", formatFileSize(0))
        assertEquals("1023 B", formatFileSize(kb - 1))
    }

    @Test
    fun formatFileSize_kilobytesRounded() {
        assertEquals("1 KB", formatFileSize(kb))
        assertEquals("2 KB", formatFileSize(kb + kb / 2))
        assertEquals("1 KB", formatFileSize(kb + kb / 2 - 1))
    }

    @Test
    fun formatFileSize_megabytesOneDecimal() {
        assertEquals("1.0 MB", formatFileSize(mb))
        assertEquals("1.5 MB", formatFileSize(mb + mb / 2))
    }

    @Test
    fun formatFileSize_gigabytesOneDecimal() {
        assertEquals("1.0 GB", formatFileSize(gb))
        assertEquals("2.5 GB", formatFileSize(gb * 2 + gb / 2))
    }

    // versionLine

    @Test
    fun versionLine_isSourceFileNameOnly() {
        val book = item("a", srcKey = "novel.epub|12345")
        assertEquals("novel.epub", versionLine(book))
    }
    // middleEllipsis

    @Test
    fun middleEllipsis_keepsVolumeNumberSuffix() {
        assertEquals("這是一個非…第十二卷", middleEllipsis("這是一個非常非常長的小說標題第十二卷", 10))
        assertEquals("A long…Vol. 12", middleEllipsis("A long novel edition Vol. 12", 14))
    }

    @Test
    fun middleEllipsis_isStableForShortAndSmallLimits() {
        assertEquals("短標題", middleEllipsis("短標題", 10))
        assertEquals("", middleEllipsis("任何標題", 0))
        assertEquals("…", middleEllipsis("長標題", 1))
    }

}
