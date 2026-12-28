package com.example.einkreader

import java.text.Normalizer

/** Reading goal that counts a day as done (home page quota + streak). Single source of truth. */
const val DAILY_GOAL_MINUTES = 15

/** Number of days shown as hearts in the streak row. */
const val STREAK_DISPLAY_DAYS = 7

/**
 * NOT WIRED in alpha (Ku, 2026-12-22): different editions of one book must coexist, and nothing is
 * auto-deleted. Kept for the beta title+author cleanup, which needs Ku's confirmed deletion list first.
 *
 * Collapses duplicate library entries of the same book.
 *
 * Identity is the normalised (title, author) pair: re-exporting an EPUB changes its SHA-1 id, so the
 * id cannot detect duplicates. Among duplicates the entry with the most advanced reading position wins
 * (chapter, then offset, then most recently opened). The first-seen order of the winners is preserved.
 */
object LibraryDedup {
    data class Result(val kept: List<LibraryItem>, val dropped: List<LibraryItem>)

    private val progressOrder: Comparator<LibraryItem> =
        compareBy<LibraryItem>({ it.chapter }, { it.offset }, { it.lastOpenedAt })

    private val whitespaceRun = Regex("\\s+")

    private fun normalise(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFKC).trim().lowercase().replace(whitespaceRun, " ")

    fun key(item: LibraryItem): String = normalise(item.title) + "\u0000" + normalise(item.author)

    fun merge(items: List<LibraryItem>): Result {
        val best = LinkedHashMap<String, LibraryItem>()
        for (item in items) {
            val k = key(item)
            val current = best[k]
            if (current == null || progressOrder.compare(item, current) > 0) best[k] = item
        }
        val kept = best.values.toList()
        val keptIds = kept.map { it.id }.toHashSet()
        return Result(kept, items.filter { it.id !in keptIds })
    }
}
