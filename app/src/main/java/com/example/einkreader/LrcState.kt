package com.example.einkreader

import org.jsoup.Jsoup

data class LastSession(
    val usedTts: Boolean,
    val lastTtsSentence: String?,
    /** XHTML of the chapter where the session ended. */
    val chapterHtml: String?,
    val tocTitle: String?,
    val finished: Boolean,
)

/** A blank title or content is not drawn. */
data class Lrc(val title: String = "", val content: String = "")

private const val CONTENT_CAP = 24
private const val NOT_CHAPTER = "epigraph|intro|introduction"

/** First heading outside epigraph/intro blocks, else the TOC title, else null. */
fun resolveChapterName(chapterHtml: String?, tocTitle: String?): String? {
    val heading = chapterHtml?.let { html ->
        runCatching {
            val doc = Jsoup.parse(html)
            doc.select("rt, rp, sup").remove()
            doc.select("h1, h2, h3, h4, h5, h6")
                .filterNot { h ->
                    (listOf(h) + h.parents())
                        .filterNot { it.tagName() == "body" || it.tagName() == "html" }
                        .any { el ->
                            "${el.attr("epub:type")} ${el.className()}"
                                .lowercase()
                                .split(Regex("\\s+"))
                                .any { it.matches(Regex(NOT_CHAPTER)) }
                        }
                }
                .map { it.text().trim() }
                .firstOrNull { it.isNotEmpty() }
        }.getOrNull()
    }
    return heading ?: tocTitle?.trim()?.takeIf { it.isNotEmpty() }
}

/** Counts Unicode code points, so a supplementary CJK character is never split. */
fun capContent(text: String): String {
    val t = text.trim()
    if (t.codePointCount(0, t.length) <= CONTENT_CAP) return t
    return t.substring(0, t.offsetByCodePoints(0, CONTENT_CAP)) + "……"
}

/**
 * @param session null when no book has been opened.
 * @param statusSentence wording for a session without a chapter name.
 */
fun buildLrc(session: LastSession?, statusSentence: String): Lrc {
    if (session == null) return Lrc(content = "挑一本書，我陪妳讀哦")
    if (session.finished) return Lrc(content = "本書看完啦，可以看看其他的書哦")

    val chapter = resolveChapterName(session.chapterHtml, session.tocTitle)
    val title = when {
        chapter == null -> statusSentence
        session.usedTts -> "上次誦讀至『$chapter』："
        else -> "上次你看到：$chapter"
    }
    val content = if (session.usedTts) capContent(session.lastTtsSentence.orEmpty()) else ""
    return Lrc(title, content)
}
