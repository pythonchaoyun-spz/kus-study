package com.example.einkreader

import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

/**
 * Guarantees that every chapter of the spine is reachable from the table of contents.
 *
 * A spine document counts as a chapter when it OPENS with a heading (h1-h6). Continuation files of a
 * split chapter do not open with a heading and are left out, so the TOC is not flooded with fragments.
 * Missing chapters are inserted in spine order using the heading text as title.
 */
object TocReconciler {
    private val headingTags = setOf("h1", "h2", "h3", "h4", "h5", "h6")

    /** Text of the heading the document opens with, or null when its first content block is not a heading. */
    fun openingHeading(doc: Document): String? {
        val body = doc.selectFirst("body") ?: return null
        var node: Element = body
        // Descend through single wrapper containers (section/div) to the first real block.
        while (true) {
            val first = node.children().firstOrNull() ?: return null
            if (first.normalName() in headingTags) return first.text().trim().takeIf { it.isNotEmpty() }
            if (first.normalName() in wrappers) node = first else return null
        }
    }

    private val wrappers = setOf("div", "section", "article", "header", "main")

    /**
     * Inserts an entry for every spine index not referenced by [toc] for which [headingOf] returns a title.
     * [toc] stays in spine order; an inserted entry takes the depth of the entry that follows it
     * (its sibling chapter), else of the one before it.
     */
    fun addMissingChapters(toc: MutableList<TocEntry>, spine: List<String>, headingOf: (Int) -> String?) {
        val covered = toc.map { it.spineIndex }.toHashSet()
        for (i in spine.indices) {
            if (i in covered) continue
            val title = headingOf(i) ?: continue
            val pos = toc.indexOfFirst { it.spineIndex > i }.let { if (it < 0) toc.size else it }
            val depth = toc.getOrNull(pos)?.depth ?: toc.lastOrNull()?.depth ?: 0
            toc.add(pos, TocEntry(title, spine[i], null, i, depth))
        }
    }
}
