package com.example.einkreader

import android.content.Context
import android.util.Log
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Entities
import org.jsoup.nodes.TextNode

/**
 * Offline 簡繁 converter using OpenCC dictionary files placed in assets/opencc/ (see README).
 * Longest-match greedy conversion, exactly how OpenCC's "mmseg" segmentation + dictionary chain behaves
 * for the s2t / t2s / s2tw configurations.
 */
class ChineseConverter(private val ctx: Context) {
    private class Stage(val map: HashMap<String, String>, val maxLen: Int) {
        fun convert(s: String): String {
            val sb = StringBuilder(s.length)
            var i = 0
            while (i < s.length) {
                val ch = s[i]
                if (ch < '\u2E80' && !Character.isSurrogate(ch)) { sb.append(ch); i++; continue }
                var l = minOf(maxLen, s.length - i)
                var hit = false
                while (l > 0) {
                    val v = map[s.substring(i, i + l)]
                    if (v != null) { sb.append(v); i += l; hit = true; break }
                    l--
                }
                if (!hit) { sb.append(ch); i++ }
            }
            return sb.toString()
        }
    }

    private fun load(vararg files: String): Stage? {
        val map = HashMap<String, String>(8192)
        var max = 1
        var any = false
        for (f in files) {
            runCatching {
                ctx.assets.open("opencc/$f").bufferedReader(Charsets.UTF_8).useLines { lines ->
                    for (line in lines) {
                        if (line.isEmpty() || line[0] == '#') continue
                        val tab = line.indexOf('\t'); if (tab <= 0) continue
                        val k = line.substring(0, tab)
                        val v = line.substring(tab + 1).substringBefore(' ').trim()
                        if (v.isEmpty()) continue
                        map[k] = v
                        if (k.length > max) max = k.length
                    }
                }
                any = true
            }.onFailure { Log.w("ChineseConverter", "missing opencc/$f") }
        }
        return if (any) Stage(map, max) else null
    }

    /** s2t (+ Taiwan variants/phrases if their files are present) */
    private val toTraditional: List<Stage> by lazy {
        listOfNotNull(
            load("STPhrases.txt", "STCharacters.txt"),
            load("TWVariants.txt"),
            load("TWPhrasesIT.txt", "TWPhrasesName.txt", "TWPhrasesOther.txt"),
        )
    }
    private val toSimplified: List<Stage> by lazy {
        listOfNotNull(load("TSPhrases.txt", "TSCharacters.txt"))
    }

    val available: Boolean get() = toSimplified.isNotEmpty() && toTraditional.isNotEmpty()

    fun convert(s: String, mode: ChineseMode): String {
        if (mode == ChineseMode.ORIGINAL || s.isEmpty()) return s
        val stages = if (mode == ChineseMode.TRADITIONAL) toTraditional else toSimplified
        var out = s
        for (st in stages) out = st.convert(out)
        if (mode == ChineseMode.TRADITIONAL) {
            // Over-conversion protection (Ku): ancient glyphs and
            // common words OpenCC flips wrongly.
            val fix = mapOf("喫" to "吃","纔" to "才","孃" to "娘",
                "鄰裡" to "鄰里","故裡" to "故里","鄉裡" to "鄉里","千裡" to "千里","萬裡" to "萬里",
                "裡麵" to "裡面","外麵" to "外面","前麵" to "前面","後麵" to "後面","上麵" to "上面","下麵" to "下面",
                "乾杯" to "干杯","鬆樹" to "松樹","鬆鼠" to "松鼠","出髮" to "出發","隻有" to "只有","隻要" to "只要",
                "隻是" to "只是","檯灣" to "台灣","颱灣" to "台灣","檯北" to "台北","電檯" to "電台","舞檯" to "舞台","平檯" to "平台")
            for ((k,v) in fix) out = out.replace(k,v)
        }
        return out
    }
}

/**
 * Maps `font-family: cursive` and Kai/楷 family names (KaiTi, DFKai-SB, BiauKai, STKaiti, 標楷體, 楷體...)
 * to the bundled 霞鶩文楷 ('EinkKai'). Every other non-monospace font-family is neutralised to `inherit`
 * so the reader's body font (思源宋體 or the user's custom font) wins, but Kai passages keep their own face.
 * Families declared by the book's own @font-face are left alone.
 */
object KaiFontMapper {
    private val ic = RegexOption.IGNORE_CASE
    private val kai = Regex("cursive|kai|楷|biaukai", ic)
    private val mono = Regex("mono|courier|consolas|code", ic)
    private val important = Regex("!\\s*important", ic)
    private val faceBlock = Regex("@font-face\\s*\\{[^}]*\\}", ic)
    private val faceFamily = Regex("font-family\\s*:\\s*([^;}]*)", ic)
    private val declOrFace = Regex("@font-face\\s*\\{[^}]*\\}|font-family\\s*:\\s*([^;}]*)", ic)

    fun isKai(v: String) = kai.containsMatchIn(v)

    fun rewriteCss(css: String): String {
        val own = faceBlock.findAll(css).flatMap { b -> faceFamily.findAll(b.value).map { it.groupValues[1] } }
            .map { it.trim().trim('"', '\'').lowercase() }.filter { it.isNotEmpty() }.toSet()
        return declOrFace.replace(css) { m ->
            if (m.value.startsWith("@")) m.value else fix(m.value, m.groupValues[1], own)
        }
    }

    private fun fix(whole: String, raw: String, own: Set<String>): String {
        val imp = if (raw.contains("important", true)) " !important" else ""
        val v = raw.replace(important, "").trim()
        val low = v.lowercase()
        return when {
            own.any { low.contains(it) } -> whole
            kai.containsMatchIn(v) -> "font-family:'EinkKai','EinkSerif',cursive$imp"
            mono.containsMatchIn(v) -> whole
            else -> "font-family:inherit$imp"
        }
    }
}

data class ProcessedChapter(val headHtml: String, val bodyHtml: String)

class CjkTextProcessor(ctx: Context) {
    val converter = ChineseConverter(ctx)

    fun convertText(s: String, mode: ChineseMode) = converter.convert(s, mode)

    /** Process a parsed chapter: 簡繁, tate-chu-yoko, horizontal figure/caption boxes. */
    fun process(doc: Document, vertical: Boolean, mode: ChineseMode, keepBookCss: Boolean): ProcessedChapter {
        val body = doc.selectFirst("body") ?: doc
        transform(body, vertical, mode)
        // <link> sheets are rewritten on the fly by the /epub/ path handler; inline <style> is rewritten here.
        val head = if (keepBookCss)
            doc.select("head > link[rel~=(?i)stylesheet], head > style").joinToString("\n") {
                if (it.normalName() == "style") "<style>" + KaiFontMapper.rewriteCss(it.data()) + "</style>" else it.outerHtml()
            }
        else ""
        return ProcessedChapter(head, body.html())
    }

    /** Footnote / popover fragments get the same treatment. */
    fun processFragment(html: String, vertical: Boolean, mode: ChineseMode): String {
        val doc = Jsoup.parseBodyFragment(html)
        transform(doc.body(), vertical, mode)
        return doc.body().html()
    }

    private fun transform(body: Element, vertical: Boolean, mode: ChineseMode) {
        normalizeFonts(body)
        if (mode != ChineseMode.ORIGINAL) {
            for (el in body.allElements) {
                if (el.normalName() == "script" || el.normalName() == "style") continue
                for (tn in el.textNodes()) tn.text(converter.convert(tn.wholeText, mode))
                // image alt / title attributes are shown by some accessibility tools; convert too
                if (el.hasAttr("alt")) el.attr("alt", converter.convert(el.attr("alt"), mode))
            }
        }
        if (vertical) {
            wrapTateChuYoko(body)
            wrapFigures(body)
        }
    }

    // ---------------------------------------------------------------- 楷體 -> EinkKai (inline styles + <font face>)
    private fun normalizeFonts(root: Element) {
        for (el in root.allElements) {
            if (el.normalName() == "font" && el.hasAttr("face")) {
                val f = el.attr("face")
                val css = if (KaiFontMapper.isKai(f)) "font-family:'EinkKai','EinkSerif',cursive" else "font-family:inherit"
                el.attr("style", css + ";" + el.attr("style"))
            }
            if (el.hasAttr("style") && el.attr("style").contains("font-family", true)) {
                el.attr("style", KaiFontMapper.rewriteCss(el.attr("style")))
            }
        }
    }

    // ---------------------------------------------------------------- 縦中横
    // 1–4 contiguous alphanumerics (3.14 allowed), percent with its digits
    // (20% / 12.5% / 100％: % must stay horizontal with the number, Ku),
    // or a 1–2 char !? cluster -> upright combined glyph.
    private val tcyRegex = Regex("[A-Za-z0-9Ａ-Ｚａ-ｚ０-９]+(?:\\.[0-9０-９]+)?[%％]?|[!?！？]+")
    private val tcySkip = setOf("script", "style", "rt", "rp", "code", "pre")

    private fun wrapTateChuYoko(root: Element) {
        for (el in root.allElements) {
            if (el.normalName() in tcySkip || el.hasClass("tcy")) continue
            for (tn in el.textNodes()) {
                val t = tn.wholeText
                if (t.isBlank()) continue
                val hits = tcyRegex.findAll(t).filter { it.value.length <= 4 || ((it.value.endsWith('%') || it.value.endsWith('％')) && it.value.length <= 6) }.toList()
                if (hits.isEmpty()) continue
                val sb = StringBuilder()
                var last = 0
                for (m in hits) {
                    sb.append(Entities.escape(t.substring(last, m.range.first)))
                    sb.append("<span class=\"tcy\">").append(Entities.escape(m.value)).append("</span>")
                    last = m.range.last + 1
                }
                sb.append(Entities.escape(t.substring(last)))
                tn.before(sb.toString())
                tn.remove()
            }
        }
    }

    // ---------------------------------------------------------------- image + horizontal caption
    private val captionClass = Regex("(?i)cap|legend|img_?te?xt|pic_?te?xt|photo_?te?xt|figcaption")
    private val holderChildren = setOf("img", "br", "a", "span", "svg", "image")

    private fun hbox(): Element = Element("div").addClass("hbox")

    private fun wrapFigures(body: Element) {
        // <figure> ... </figure>  ->  <figure class="hfig"><div class="hbox"> ... </div></figure>
        for (fig in body.select("figure")) {
            if (fig.hasClass("hfig")) continue
            fig.addClass("hfig")
            val box = hbox()
            for (n in fig.childNodes().toList()) box.appendChild(n)
            fig.appendChild(box)
        }
        // bare image paragraph (+ optional caption paragraph) -> same structure
        for (img in body.select("img")) {
            if (img.parents().any { it.hasClass("hfig") || it.hasClass("hbox") }) continue
            val holder = img.parent() ?: continue
            if (holder.normalName() !in setOf("p", "div")) continue
            if (!holder.children().all { it.normalName() in holderChildren }) continue
            if (holder.ownText().isNotBlank() || holder.select("img").size != 1) continue
            val next = holder.nextElementSibling()
            val cap = next?.takeIf { n ->
                (n.normalName() == "p" || n.normalName() == "div") &&
                    n.select("img").isEmpty() && n.text().length <= 120 &&
                    captionClass.containsMatchIn(n.className())
            }
            val wrap = Element("div").addClass("hfig")
            val box = hbox()
            holder.before(wrap)
            wrap.appendChild(box)
            box.appendChild(holder)
            if (cap != null) box.appendChild(cap)
        }
    }
}
