package com.example.einkreader

import org.junit.Assert.assertEquals
import org.junit.Test

/** NOTE for Ada: adjust [item] if LibraryItem has required constructor params beyond those named here. */
class LibraryDedupTest {
    private fun item(id: String, title: String, chapter: Int, offset: Int, opened: Long = 1L, author: String = "金庸") =
        LibraryItem(id = id, title = title, author = author, language="zh-TW", fileName=id+".epub", chapter = chapter, offset = offset, lastOpenedAt = opened)

    @Test fun duplicatesKeepHighestProgress() {
        val r = LibraryDedup.merge(listOf(
            item("a", "金庸傳", 2, 10), item("b", "俠客行", 0, 0), item("c", "金庸傳", 7, 300), item("d", "金庸傳", 7, 120)))
        assertEquals(listOf("c", "b"), r.kept.map { it.id })
        assertEquals(setOf("a", "d"), r.dropped.map { it.id }.toSet())
    }

    @Test fun differentBooksAreNeverMerged() {
        val r = LibraryDedup.merge(listOf(item("a", "金庸傳", 1, 1), item("b", "俠客行", 1, 1)))
        assertEquals(2, r.kept.size); assertEquals(0, r.dropped.size)
    }
}
