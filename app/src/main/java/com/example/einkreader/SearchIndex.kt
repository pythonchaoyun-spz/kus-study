package com.example.einkreader

import java.net.URLDecoder
import java.util.Locale
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.select.NodeTraversor
import org.jsoup.select.NodeVisitor

/** Search text and hits follow the reader's visible-text rules. */
internal object SearchIndex {
    private val footnoteTypes = setOf("footnote", "footnotes", "endnotes")
    private val footnoteRoles = setOf("doc-footnote", "doc-footnotes", "doc-endnotes")
    private val noteTargetTags = setOf("li", "p", "div", "aside", "section", "span")
    private val noteHeading = Regex("註|注釋|footnotes|endnotes", RegexOption.IGNORE_CASE)
    private val noteMarker = Regex(
        """^[\[\(（［【]?\s*\d{1,3}\s*[\]\)）］】]?$|^[\u2460-\u2473\u24EA\u3251-\u325F\u32B1-\u32BF\u2776-\u277F]$|^[註注]\s*\d+$|^\*+$"""
    )

    /** Extracts text after applying the same footnote and endnote hiding rules as ReaderHtml. */
    fun visibleText(bodyHtml: String): String {
        val fragment = Jsoup.parseBodyFragment(bodyHtml)
        val body = fragment.body()
        val hidden = LinkedHashSet<Element>()
        fun hide(element: Element?) {
            if (element != null && element !== body) hidden.add(element)
        }

        for (element in fragment.getAllElements()) {
            val tag = element.normalName()
            val role = element.attr("role").lowercase(Locale.ROOT)
            val epubTypes = element.attr("epub:type")
                .split(Regex("\\s+"))
                .map { it.lowercase(Locale.ROOT) }
            val classAndId = (element.className() + " " + element.id()).lowercase(Locale.ROOT)
            if (tag == "script" || tag == "style" || role in footnoteRoles ||
                epubTypes.any { it in footnoteTypes } ||
                (tag in setOf("section", "aside", "div", "ol", "ul") &&
                    (classAndId.contains("footnote") || classAndId.contains("endnote")))) {
                hide(element)
            }
        }

        // Mirror ReaderHtml.isNote() and hideFootnoteLists(): follow note-reference
        // anchors to their targets, and hide the whole ordered/unordered list when
        // nearly all direct children are referenced notes.
        val targets = LinkedHashSet<String>()
        for (anchor in fragment.select("a[href]")) {
            if (!isNoteReference(anchor, fragment)) continue
            val href = anchor.attr("href")
            val hash = href.indexOf('#')
            if (hash < 0 || hash == href.lastIndex) continue
            val encodedId = href.substring(hash + 1)
            val id = runCatching {
                URLDecoder.decode(encodedId.replace("+", "%2B"), "UTF-8")
            }.getOrDefault(encodedId)
            if (id.isNotEmpty()) targets.add(id)
        }

        for (id in targets) {
            val element = fragment.getElementById(id) ?: continue
            var ancestor: Element? = element
            var alreadyHidden = false
            while (ancestor != null && ancestor !== body) {
                if (ancestor in hidden) {
                    alreadyHidden = true
                    break
                }
                ancestor = ancestor.parent()
            }
            if (alreadyHidden) continue

            val parent = element.parent()
            if (parent != null && (parent.normalName() == "ol" || parent.normalName() == "ul")) {
                val children = parent.children()
                val targetChildren = children.count { it.id().isNotEmpty() && it.id() in targets }
                if (targetChildren >= maxOf(1, children.size - 1)) {
                    hide(parent)
                    continue
                }
            }
            if (element.normalName() in noteTargetTags) hide(element)
        }

        // The heading or horizontal rule directly before a hidden list is also
        // hidden by the renderer, so omit those adjacent elements from search.
        for (element in hidden.toList()) {
            val previous = element.previousElementSibling() ?: continue
            val tag = previous.normalName()
            if (tag == "hr" ||
                (tag in setOf("h1", "h2", "h3", "h4") && noteHeading.containsMatchIn(previous.text()))) {
                hide(previous)
            }
        }
        hidden.forEach { it.remove() }

        val text = StringBuilder()
        NodeTraversor.traverse(object : NodeVisitor {
            override fun head(node: Node, depth: Int) {
                if (node is TextNode) text.append(node.wholeText)
            }

            override fun tail(node: Node, depth: Int) = Unit
        }, body)
        return text.toString()
    }

    /** Exact search first; only if the whole book has no exact hit, retry after simplification. */
    fun search(
        query: String,
        chapterTexts: List<String>,
        titleForChapter: (Int) -> String,
        simplify: (String) -> String,
        maxResults: Int = 100,
    ): List<SearchResult> {
        if (query.isBlank() || maxResults <= 0) return emptyList()

        fun collect(simplified: Boolean): List<SearchResult> {
            val hits = mutableListOf<SearchResult>()
            val needle = if (simplified) simplify(query) else query
            if (needle.isEmpty()) return hits
            chapterTexts.forEachIndexed { index, text ->
                val haystack = if (simplified) simplify(text) else text
                var position = haystack.indexOf(needle)
                while (position >= 0 && hits.size < maxResults) {
                    val normOffset = text.substring(0, position).count {
                        !(it.isWhitespace() || it == '\u00A0' || it == '\uFEFF')
                    }
                    hits += SearchResult(
                        chapter = index,
                        title = titleForChapter(index),
                        preview = text.substring(position, minOf(text.length, position + needle.length + 50)),
                        matchLength = needle.length,
                        normOffset = normOffset,
                    )
                    position = haystack.indexOf(needle, position + needle.length.coerceAtLeast(1))
                }
            }
            return hits
        }

        val exact = collect(simplified = false)
        return if (exact.isNotEmpty()) exact else collect(simplified = true)
    }

    private fun isNoteReference(anchor: Element, fragment: org.jsoup.nodes.Document): Boolean {
        val markerKinds = (anchor.attr("epub:type") + " " + anchor.attr("role") + " " + anchor.className())
            .lowercase(Locale.ROOT)
        if (markerKinds.contains("noteref") || markerKinds.contains("doc-noteref")) return true
        val href = anchor.attr("href")
        val hash = href.indexOf('#')
        if (hash < 0) return false
        if (noteMarker.matches(anchor.text().trim())) return true

        val encodedId = href.substring(hash + 1)
        val id = runCatching {
            URLDecoder.decode(encodedId.replace("+", "%2B"), "UTF-8")
        }.getOrDefault(encodedId)
        if (id.isEmpty()) return false
        val target = fragment.getElementById(id) ?: return false
        val targetKinds = (target.attr("epub:type") + " " + target.attr("role"))
            .lowercase(Locale.ROOT)
        if (targetKinds.contains("footnote") || targetKinds.contains("doc-footnote")) return true

        val markerId = anchor.id().ifEmpty { anchor.attr("name") }
        if (markerId.isEmpty()) return false
        return target.select("a[href]").any { backReference ->
            val backHref = backReference.attr("href")
            val backHash = backHref.indexOf('#')
            backHash >= 0 && backHref.substring(backHash + 1) == markerId
        }
    }
}
