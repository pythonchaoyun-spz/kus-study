package com.example.einkreader

/** Outcome of importing one EPUB into the library (alpha policy, Ku 2026-12-22). */
sealed interface ImportDecision {
    /** Identical SHA-1 content is already in the library: nothing changes, nothing is re-imported. */
    object Blocked : ImportDecision

    /** Same source file name as [old], different content: the new file replaces [old] and inherits its reading state. */
    data class Supersede(val old: LibraryItem) : ImportDecision

    /** A different file name (a different edition) or a new book: it coexists with everything else. */
    object AddNew : ImportDecision
}

/**
 * Alpha import rules. Nothing here ever deletes a book because of its title or author: different
 * versions of the same book are kept on purpose so bugs can be captured per edition.
 *
 *  1. Same SHA-1 id as an entry already in the library          -> [ImportDecision.Blocked].
 *  2. Same source file name as an entry (different content)      -> [ImportDecision.Supersede]
 *     (that entry is replaced; its progress and per-book settings are kept).
 *  3. Anything else, including the same title and author under a different file name
 *                                                                -> [ImportDecision.AddNew].
 * "Same source file name" is the exact file name stored in [LibraryItem.srcKey] (`name|size`).
 */
object ImportPolicy {
    data class Result(val library: List<LibraryItem>, val decision: ImportDecision)

    /** The file name this entry was imported from (the part of `srcKey` before the last `|`). */
    fun sourceFileName(item: LibraryItem): String = item.srcKey.substringBeforeLast('|')

    fun decide(library: List<LibraryItem>, incoming: LibraryItem): ImportDecision {
        if (library.any { it.id == incoming.id }) return ImportDecision.Blocked
        val name = sourceFileName(incoming)
        val old = library.filter { sourceFileName(it) == name }.maxByOrNull { it.lastOpenedAt }
        return if (old != null) ImportDecision.Supersede(old) else ImportDecision.AddNew
    }

    /** The decision and the library after it. Single source of truth: the ViewModel calls exactly this. */
    fun apply(library: List<LibraryItem>, incoming: LibraryItem): Result =
        when (val d = decide(library, incoming)) {
            is ImportDecision.Blocked -> Result(library, d)
            is ImportDecision.AddNew -> Result(library + incoming, d)
            is ImportDecision.Supersede ->
                Result(library.map { if (it.id == d.old.id) supersede(d.old, incoming) else it }, d)
        }

    /**
     * New content, old reading state: progress, last-opened time, per-book settings and the cast stay.
     * If the new edition is shorter than the saved chapter, the position falls back to the start of
     * its last chapter instead of pointing past the end.
     */
    fun supersede(old: LibraryItem, incoming: LibraryItem): LibraryItem {
        val last = (incoming.totalChapters - 1).coerceAtLeast(0)
        val inRange = incoming.totalChapters <= 0 || old.chapter <= last
        return incoming.copy(
            chapter = if (inRange) old.chapter else last,
            offset = if (inRange) old.offset else 0,
            lastOpenedAt = old.lastOpenedAt,
            settingsJson = old.settingsJson,
            rolesJson = old.rolesJson,
            rolesReady = old.rolesReady,
            narrationMode = old.narrationMode,
        )
    }
}
