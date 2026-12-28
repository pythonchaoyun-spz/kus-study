package com.example.einkreader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** JVM unit tests (src/test) for the alpha import rules; they are the acceptance checks of item 2. */
class AlphaImportPolicyTest {
    /** Positional (id, title, author, language, fileName, chapter, offset, srcKey) as EpubRepository builds it. */
    private fun item(id: String, file: String, size: Long = 100, title: String = "三國演義",
                     chapter: Int = 0, offset: Int = 0, total: Int = 120) =
        LibraryItem(id, title, "羅貫中", "zh", "$id.epub", chapter, offset, "$file|$size").copy(totalChapters = total)

    @Test fun threeSameTitleCopiesAllSurvive_firstLibraryLoad() {
        var lib = emptyList<LibraryItem>()
        for ((id, file) in listOf("a1" to "三國演義.epub", "b2" to "三國演義 v3.epub", "c3" to "三國演義_試用版.epub")) {
            val r = ImportPolicy.apply(lib, item(id, file))
            assertSame(ImportDecision.AddNew, r.decision)
            lib = r.library
        }
        assertEquals(3, lib.size)
        assertEquals(setOf("a1", "b2", "c3"), lib.map { it.id }.toSet())
    }

    @Test fun sha1IdenticalReimportIsBlocked_libraryUntouched() {
        val lib = listOf(item("a1", "三國演義.epub", chapter = 5, offset = 77))
        val r = ImportPolicy.apply(lib, item("a1", "copy of 三國演義.epub"))
        assertSame(ImportDecision.Blocked, r.decision)
        assertEquals(lib, r.library)
    }

    @Test fun blockedWinsOverSameFileName() {
        val lib = listOf(item("a1", "x.epub"))
        assertSame(ImportDecision.Blocked, ImportPolicy.apply(lib, item("a1", "x.epub")).decision)
    }

    @Test fun sameFileNameSupersedes_keepsProgressAndSettings() {
        val old = item("a1", "三國演義.epub", chapter = 7, offset = 300)
            .copy(lastOpenedAt = 1234L, settingsJson = "{\"dir\":\"v\"}", rolesJson = "[1]", rolesReady = true)
        val other = item("z9", "俠客行.epub", title = "俠客行")
        val r = ImportPolicy.apply(listOf(old, other), item("b2", "三國演義.epub", size = 999))
        assertTrue(r.decision is ImportDecision.Supersede)
        assertEquals(listOf("b2", "z9"), r.library.map { it.id })          // old a1 gone, position kept
        val n = r.library.first()
        assertEquals(7, n.chapter); assertEquals(300, n.offset)
        assertEquals(1234L, n.lastOpenedAt)
        assertEquals("{\"dir\":\"v\"}", n.settingsJson)
        assertEquals("[1]", n.rolesJson); assertEquals(true, n.rolesReady)
        assertEquals("b2.epub", n.fileName)                                 // new content
    }

    @Test fun differentFileNameSameTitleAndAuthorCoexists() {
        val lib = listOf(item("a1", "三國演義.epub"))
        val r = ImportPolicy.apply(lib, item("b2", "三國演義(修訂版).epub"))
        assertSame(ImportDecision.AddNew, r.decision)
        assertEquals(2, r.library.size)
    }

    @Test fun supersedePositionIsClampedWhenNewEditionIsShorter() {
        val old = item("a1", "x.epub", chapter = 90, offset = 500)
        val r = ImportPolicy.apply(listOf(old), item("b2", "x.epub", total = 10))
        assertEquals(9, r.library.single().chapter); assertEquals(0, r.library.single().offset)
    }

    @Test fun sourceFileNameKeepsPipesInsideTheName() {
        assertEquals("a|b.epub", ImportPolicy.sourceFileName(item("a1", "a|b.epub", size = 5)))
    }
}
