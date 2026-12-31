package com.example.einkreader

import java.util.Locale
import kotlin.math.roundToLong

/** Number of columns in the shelf grid. */
const val GRID_COLUMNS = 4

/** Number of rows in the shelf grid. */
const val GRID_ROWS = 3

/** Books shown on one shelf page. */
const val GRID_PAGE_SIZE = GRID_COLUMNS * GRID_ROWS

/** Maximum number of numbered page buttons shown at once. */
const val MAX_PAGE_BUTTONS = 7

/** The only implemented sort mode: most recently opened first. */
private const val SORT_RECENT = "recent"

/** Badge text for a book that was never read. Shared by the shelf progress label and the cover badge. */
internal const val LABEL_NEW = "NEW"

/** Factor converting a 0..1 fraction to a percentage. */
private const val PERCENT_FACTOR = 100

/** Bytes in one kibibyte. */
private const val BYTES_PER_KB = 1024L

/** Bytes in one mebibyte. */
private const val BYTES_PER_MB = BYTES_PER_KB * BYTES_PER_KB

/** Bytes in one gibibyte. */
private const val BYTES_PER_GB = BYTES_PER_MB * BYTES_PER_KB

/** Lowest valid page index and lowest valid page count. */
private const val FIRST_PAGE = 0

/** Ordering: lastOpenedAt desc, then chapter desc, then offset desc. */
private val recentOrder: Comparator<LibraryItem> =
    compareByDescending<LibraryItem> { it.lastOpenedAt }
        .thenByDescending { it.chapter }
        .thenByDescending { it.offset }

/** Returns the comparator for a sort mode; unknown modes fall back to "recent". */
private fun comparatorFor(sortMode: String): Comparator<LibraryItem> =
    when (sortMode) {
        SORT_RECENT -> recentOrder
        else -> recentOrder
    }

/** The current book is the first in recent order that was ever opened, or null. */
fun currentBook(books: List<LibraryItem>): LibraryItem? =
    books.filter { it.lastOpenedAt > 0L }.sortedWith(recentOrder).firstOrNull()

/** books minus the current book, filtered by query, ordered. sortMode "recent" is the only implemented mode; any other value falls back to "recent". */
fun arrangeShelf(
    books: List<LibraryItem>,
    currentId: String?,
    query: String,
    sortMode: String
): List<LibraryItem> {
    val needle = query.trim()
    return books
        .filter { it.id != currentId }
        .filter {
            needle.isEmpty() ||
                it.title.contains(needle, ignoreCase = true) ||
                it.author.contains(needle, ignoreCase = true) ||
                it.fileName.contains(needle, ignoreCase = true)
        }
        .sortedWith(comparatorFor(sortMode))
}

/** Number of pages for the given item count; always at least 1. */
fun pageCount(itemCount: Int): Int =
    ((itemCount + GRID_PAGE_SIZE - 1) / GRID_PAGE_SIZE).coerceAtLeast(FIRST_PAGE + 1)

/** Clamps a requested page index into 0..pageCount-1. */
fun clampPage(requestedPage: Int, itemCount: Int): Int =
    requestedPage.coerceIn(FIRST_PAGE, pageCount(itemCount) - 1)

/** Items of one page (at most GRID_PAGE_SIZE); the page is clamped internally. */
fun <T> pageItems(items: List<T>, page: Int): List<T> {
    val safePage = clampPage(page, items.size)
    return items.drop(safePage * GRID_PAGE_SIZE).take(GRID_PAGE_SIZE)
}

/** 0-based page indexes, at most maxButtons consecutive, window containing `page` and kept inside 0..pageCount-1. */
fun visiblePageNumbers(
    page: Int,
    pageCount: Int,
    maxButtons: Int = MAX_PAGE_BUTTONS
): List<Int> {
    val total = pageCount.coerceAtLeast(FIRST_PAGE + 1)
    val size = maxButtons.coerceIn(FIRST_PAGE + 1, total)
    val current = page.coerceIn(FIRST_PAGE, total - 1)
    val start = (current - size / 2).coerceIn(FIRST_PAGE, total - size)
    return List(size) { start + it }
}

/** Progress badge text: NEW for unread, a percentage when chapters are known, else empty. */
fun progressLabel(unread: Boolean, chapter: Int, totalChapters: Int): String =
    when {
        unread -> LABEL_NEW
        totalChapters > 0 ->
            "${((chapter + 1).toFloat() / totalChapters * PERCENT_FACTOR).toInt()}%"
        else -> ""
    }

/** < 1024: "N B"; < 1 MiB: "N KB" (rounded); < 1 GiB: "x.y MB"; else "x.y GB". */
fun formatFileSize(bytes: Long): String =
    when {
        bytes < BYTES_PER_KB -> "$bytes B"
        bytes < BYTES_PER_MB -> "${(bytes.toDouble() / BYTES_PER_KB).roundToLong()} KB"
        bytes < BYTES_PER_GB ->
            String.format(Locale.US, "%.1f MB", bytes.toDouble() / BYTES_PER_MB)
        else -> String.format(Locale.US, "%.1f GB", bytes.toDouble() / BYTES_PER_GB)
    }

/** Version line for a book. LibraryItem has no size field, so this is only the source file name. */
fun versionLine(book: LibraryItem): String = ImportPolicy.sourceFileName(book)

/**
 * Compact a single-line label around its middle. A trailing volume marker is kept intact
 * so editions such as 第十二卷 remain distinguishable on the narrow four-column shelf.
 */
fun middleEllipsis(text: String, maxChars: Int): String {
    if (maxChars <= 0) return ""
    if (text.length <= maxChars) return text
    val volume = Regex("""(?:第\s*[0-9零一二三四五六七八九十百千]+\s*卷|卷\s*[0-9零一二三四五六七八九十百千]+|Vol\.?\s*\d+)$""", RegexOption.IGNORE_CASE)
        .find(text)?.value
    if (volume != null && volume.length < maxChars) {
        val prefixBudget = maxChars - volume.length - 1
        return text.take(prefixBudget) + "…" + volume
    }
    val remaining = maxChars - 1
    val left = (remaining + 1) / 2
    val right = remaining - left
    return text.take(left) + "…" + if (right == 0) "" else text.takeLast(right)
}
