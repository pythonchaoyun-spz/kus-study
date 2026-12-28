package com.example.einkreader

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser
import java.io.Closeable
import java.io.File
import java.io.InputStream
import java.net.URLDecoder
import java.text.Normalizer
import java.security.MessageDigest
import java.util.zip.ZipFile

/** Resolve [href] (may contain ../ and %-escapes, fragment dropped) against [baseDir] inside the zip. */
fun resolvePath(baseDir: String, href: String): String {
    val clean = runCatching {
        URLDecoder.decode(href.substringBefore('#').replace("+", "%2B"), "UTF-8")
    }.getOrDefault(href.substringBefore('#'))
    val parts = kotlin.collections.ArrayDeque<String>()
    if (!clean.startsWith("/")) baseDir.split('/').filter { it.isNotEmpty() }.forEach { parts.addLast(it) }
    clean.split('/').forEach {
        when (it) {
            "", "." -> {}
            ".." -> if (parts.isNotEmpty()) parts.removeLast()
            else -> parts.addLast(it)
        }
    }
    return parts.joinToString("/")
}

/** An opened EPUB (random-access ZipFile on the private copy of the book). */
class EpubBook(val file: File, val info: BookInfo) : Closeable {
    private val zip = ZipFile(file)

    private fun entry(path: String) = zip.getEntry(path)
        ?: runCatching { zip.getEntry(URLDecoder.decode(path.replace("+", "%2B"), "UTF-8")) }.getOrNull()

    fun stream(path: String): InputStream? = entry(path)?.let { zip.getInputStream(it) }
    fun readBytes(path: String): ByteArray? = stream(path)?.use { it.readBytes() }
    fun readText(path: String): String? =
        readBytes(path)?.toString(Charsets.UTF_8)?.removePrefix("\uFEFF")

    fun mime(path: String): String {
        return when (val ext = path.substringAfterLast('.', "").lowercase()) {
            "xhtml", "html", "htm" -> "text/html"
            "css" -> "text/css"
            "svg" -> "image/svg+xml"
            "js" -> "text/javascript"
            "otf" -> "font/otf"
            "ttf" -> "font/ttf"
            "woff" -> "font/woff"
            "woff2" -> "font/woff2"
            else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
        }
    }

    /** Inner HTML of a footnote target (aside epub:type="footnote" /
     *  role="doc-footnote", li, p, span...; bi-directional-anchor
     *  targets resolve the same way by fragment) plus the font-family
     *  the epub CSS explicitly specifies for it, or null when the
     *  book specifies none (build 65: default serif then). Back-links
     *  removed. */
    fun footnoteHtml(path: String, fragment: String?): Pair<String, String?>? {
        if (fragment.isNullOrEmpty()) return null
        val raw = readText(path) ?: return null
        val doc = Jsoup.parse(raw, "", Parser.xmlParser())
        val target = doc.getElementById(fragment) ?: return null
        val specified = specifiedFontFamily(doc, target, path)
        val copy = target.clone()
        copy.select("a").filter {
            it.attr("epub:type").contains("backlink") || it.attr("role") == "doc-backlink" ||
                it.text().trim() in setOf("↩", "↩︎", "↑", "⏎", "返回")
        }.forEach { it.remove() }
        val html = copy.html().ifBlank { copy.text() }.ifBlank { null } ?: return null
        return html to specified
    }

    /** font-family explicitly specified for [target]: inline style /
     *  <font face> first, then matching rules from the chapter's
     *  linked + inline CSS (simple selectors, specificity then order),
     *  then nearest ancestor inline style. Null = book specifies none. */
    private fun specifiedFontFamily(doc: org.jsoup.nodes.Document, target: Element, path: String): String? {
        fun familyOf(style: String): String? =
            Regex("font-family\\s*:\\s*([^;}]+)", RegexOption.IGNORE_CASE)
                .find(style)?.groupValues?.get(1)?.trim()
        familyOf(target.attr("style"))?.let { return it }
        target.selectFirst("font[face]")?.attr("face")?.takeIf { it.isNotBlank() }?.let { return it }
        val dir = path.substringBeforeLast('/', "")
        val cssTexts = doc.select("style").map { it.data() } +
            doc.select("link[rel~=(?i)stylesheet]").mapNotNull {
                readText(resolvePath(dir, it.attr("href"))) }
        var best: String? = null; var bestSpec = -1
        for (css in cssTexts) {
            val clean = css.replace(Regex("/\\*[\\s\\S]*?\\*/"), "")
            for (m in Regex("([^{}]+)\\{([^{}]+)\\}").findAll(clean)) {
                val fam = familyOf(m.groupValues[2]) ?: continue
                for (sel in m.groupValues[1].split(',')) {
                    val spec = selectorSpecificity(sel.trim(), target) ?: continue
                    if (spec >= bestSpec) { bestSpec = spec; best = fam }
                }
            }
        }
        if (best != null) return best
        var anc = target.parent()
        while (anc != null) {
            familyOf(anc.attr("style"))?.let { return it }
            anc = anc.parent()
        }
        return null
    }

    /** Specificity if [selector] matches [target] (last compound must
     *  match the target, earlier compounds some ancestor), else null. */
    private fun selectorSpecificity(selector: String, target: Element): Int? {
        if (selector.isBlank() || selector.startsWith("@")) return null
        val compounds = selector.split(Regex("\\s*[>+~]\\s*|\\s+")).filter { it.isNotBlank() }
        if (compounds.isEmpty()) return null
        fun compoundSpec(el: Element, c: String): Int? {
            var spec = 0; var rest = c
            Regex("^([a-zA-Z][\\w-]*|\\*)").find(rest)?.let {
                if (it.value != "*" && !el.normalName().equals(it.value, true)) return null
                if (it.value != "*") spec += 1
                rest = rest.substring(it.value.length)
            }
            while (rest.isNotEmpty()) {
                val m = Regex("^([.#])([\\w-]+)|^\\[([^\\]=~*^$|]+)(?:([~*^$|]?=)\\s*['\\\"]?([^'\\\"]*)['\\\"]?)?\\]")
                    .find(rest) ?: return null
                when {
                    m.groupValues[1] == "." -> {
                        if (!el.hasClass(m.groupValues[2])) return null; spec += 10 }
                    m.groupValues[1] == "#" -> {
                        if (el.id() != m.groupValues[2]) return null; spec += 100 }
                    else -> {
                        val attr = m.groupValues[3].trim(); val op = m.groupValues[4]
                        val want = m.groupValues[5].trim(); val have = el.attr(attr)
                        val ok = when (op) {
                            "" -> el.hasAttr(attr)
                            "=" -> have == want
                            "~=" -> want in have.split(Regex("\\s+"))
                            "*=" -> have.contains(want)
                            else -> have == want
                        }
                        if (!ok) return null; spec += 10
                    }
                }
                rest = rest.substring(m.value.length)
            }
            return spec
        }
        var total = compoundSpec(target, compounds.last()) ?: return null
        val ancestors = generateSequence(target.parent()) { it.parent() }.toList()
        for (c in compounds.dropLast(1)) {
            val sp = ancestors.firstNotNullOfOrNull { compoundSpec(it, c) } ?: return null
            total += sp
        }
        return total
    }

    override fun close() = zip.close()
}

class EpubRepository(private val ctx: Context) {
    private val booksDir = File(ctx.filesDir, "books").apply { mkdirs() }
    val coversDir = File(ctx.filesDir, "covers-v2").apply { mkdirs() }
    fun coverFile(item: LibraryItem): File? =
        item.coverFile.takeIf { it.isNotBlank() }?.let { File(coversDir, it) }?.takeIf { it.exists() }

    private fun queryNameSize(uri: Uri): Pair<String, Long> {
        var name = "book.epub"; var size = -1L
        runCatching {
            ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val si = c.getColumnIndex(OpenableColumns.SIZE)
                    if (ni >= 0) name = c.getString(ni) ?: name
                    if (si >= 0) size = c.getLong(si)
                }
            }
        }
        return name to size
    }

    fun srcKey(uri: Uri): String = queryNameSize(uri).let { "${it.first}|${it.second}" }

    /** Copy an SAF document into app-private storage (de-duplicated by SHA-1) and read its metadata. */
    suspend fun importUri(uri: Uri): LibraryItem? = withContext(Dispatchers.IO) {
        val (name, size) = queryNameSize(uri)
        val tmp = File(booksDir, "import_${System.nanoTime()}.tmp")
        val md = MessageDigest.getInstance("SHA-1")
        val ok = runCatching {
            ctx.contentResolver.openInputStream(uri)!!.use { inp ->
                tmp.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = inp.read(buf); if (n < 0) break
                        md.update(buf, 0, n); out.write(buf, 0, n)
                    }
                }
            }
        }.isSuccess
        if (!ok) { tmp.delete(); return@withContext null }
        val id = md.digest().joinToString("") { "%02x".format(it) }.take(16)
        val dest = File(booksDir, "$id.epub")
        if (dest.exists()) tmp.delete() else tmp.renameTo(dest)
        val info = runCatching { parse(dest, id, name) }.getOrNull()
        if (info == null) { dest.delete(); return@withContext null }
        val cover = extractCover(dest, id, info.coverPath)
        LibraryItem(id, info.title, info.author, info.language, dest.name, 0, 0, "$name|$size",
            totalChapters = info.spine.size, coverFile = cover)
    }

    suspend fun scanTree(tree: Uri): List<Uri> = withContext(Dispatchers.IO) {
        val root = DocumentFile.fromTreeUri(ctx, tree) ?: return@withContext emptyList()
        val out = ArrayList<Uri>()
        fun walk(d: DocumentFile, depth: Int) {
            if (depth > 4) return
            for (f in d.listFiles()) {
                if (f.isDirectory) walk(f, depth + 1)
                else if (f.name?.endsWith(".epub", ignoreCase = true) == true) out.add(f.uri)
            }
        }
        walk(root, 0)
        out
    }

    /** Whole-book plain text (spine order) for import-time role
     *  determination. Footnote/endnote blocks are dropped so notes
     *  are not mistaken for dialogue. [onProgress] reports
     *  (chapter done, total chapters) for the import progress bar.
     *  Capped so a huge book cannot exhaust memory; role detection
     *  on the first ~3M chars covers any realistic novel. */
    suspend fun bookText(item: LibraryItem,
                         onProgress: (Int, Int) -> Unit = { _, _ -> }): String? =
        withContext(Dispatchers.IO) {
            val f = File(booksDir, item.fileName)
            if (!f.exists()) return@withContext null
            val info = runCatching { parse(f, item.id, item.fileName) }.getOrNull()
                ?: return@withContext null
            val sb = StringBuilder()
            ZipFile(f).use { zip ->
                info.spine.forEachIndexed { idx, path ->
                    if (sb.length < 3_000_000) {
                        val raw = zip.getEntry(path)?.let {
                            zip.getInputStream(it).use { s ->
                                s.readBytes().toString(Charsets.UTF_8).removePrefix("\uFEFF")
                            }
                        }
                        if (raw != null) {
                            val doc = Jsoup.parse(raw)
                            doc.select("[epub\\:type~=footnote], [epub\\:type~=endnotes], " +
                                "[role=doc-footnote], [role=doc-endnotes]").remove()
                            sb.append(doc.body()?.text().orEmpty()).append("\n\n")
                        }
                    }
                    onProgress(idx + 1, info.spine.size)
                }
            }
            sb.toString().takeIf { it.isNotBlank() }
        }

    suspend fun open(item: LibraryItem): EpubBook = withContext(Dispatchers.IO) {
        val f = File(booksDir, item.fileName)
        EpubBook(f, parse(f, item.id, item.fileName))
    }

    fun delete(item: LibraryItem) {
        File(booksDir, item.fileName).delete()
        if (item.coverFile.isNotBlank()) File(coversDir, item.coverFile).delete()
    }

    /** Backfill total chapters + cover thumbnail for books imported
     *  before the bookshelf existed; no re-import needed (Ku). Returns
     *  the updated item, or null if the epub cannot be parsed. */
    suspend fun backfill(item: LibraryItem): LibraryItem? = withContext(Dispatchers.IO) {
        val f = File(booksDir, item.fileName)
        if (!f.exists()) return@withContext null
        val info = runCatching { parse(f, item.id, item.fileName) }.getOrNull()
            ?: return@withContext null
        val cover = when {
            // No declared cover (alpha cover policy): drop any cached image the old fallback made.
            info.coverPath == null -> { coverFile(item)?.delete(); "" }
            coverFile(item) != null -> item.coverFile
            else -> extractCover(f, item.id, info.coverPath)
        }
        item.copy(totalChapters = info.spine.size, coverFile = cover)
    }

    /** Extract + downscale the cover image to covers/<id>.jpg.
     *  Returns the cache file name, or "" when there is no usable
     *  raster cover (UI then draws a plain title cover). */
    private fun extractCover(file: File, id: String, coverPath: String?): String {
        if (coverPath.isNullOrBlank()) return ""
        return runCatching {
            val bytes = ZipFile(file).use { zip ->
                zip.getEntry(coverPath)?.let { zip.getInputStream(it).use { s -> s.readBytes() } }
            } ?: return ""
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return ""
            var sample = 1
            while (bounds.outWidth / sample > 600 || bounds.outHeight / sample > 900) sample *= 2
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size,
                BitmapFactory.Options().apply { inSampleSize = sample }) ?: return ""
            val out = File(coversDir, "$id.jpg")
            out.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            bmp.recycle()
            if (out.length() > 0) out.name else ""
        }.getOrDefault("")
    }

    // ---------------------------------------------------------------- parsing

    private data class ManItem(val id: String, val path: String, val type: String, val props: List<String>)

    private fun parse(file: File, id: String, fallbackTitle: String): BookInfo {
        ZipFile(file).use { zip ->
            fun text(p: String): String? = zip.getEntry(p)?.let {
                zip.getInputStream(it).use { s -> s.readBytes().toString(Charsets.UTF_8).removePrefix("\uFEFF") }
            }

            val container = Jsoup.parse(text("META-INF/container.xml")!!, "", Parser.xmlParser())
            val opfPath = container.selectFirst("rootfile")!!.attr("full-path")
            val opfDir = opfPath.substringBeforeLast('/', "")
            val opf = Jsoup.parse(text(opfPath)!!, "", Parser.xmlParser())

            val title = opf.getElementsByTag("dc:title").firstOrNull()?.text()?.trim().orEmpty()
                .ifBlank { fallbackTitle.removeSuffix(".epub") }
            val author = opf.getElementsByTag("dc:creator").firstOrNull()?.text()?.trim().orEmpty()
            val lang = opf.getElementsByTag("dc:language").firstOrNull()?.text()?.trim().orEmpty()

            val items = opf.select("manifest > item").map {
                ManItem(it.attr("id"), resolvePath(opfDir, it.attr("href")), it.attr("media-type"),
                    it.attr("properties").split(' ').filter { p -> p.isNotBlank() })
            }
            val byId = items.associateBy { it.id }
            val spineEl = opf.selectFirst("spine")
            val spine = opf.select("spine > itemref").mapNotNull { byId[it.attr("idref")] }
                .filter { it.type.contains("html") || it.path.endsWith("html", true) }
                .map { it.path }
            val rtl = spineEl?.attr("page-progression-direction") == "rtl"
            val cssVertical = items.filter { it.type == "text/css" }.take(12).any {
                text(it.path)?.contains("vertical-rl") == true
            }

            // ---- TOC: EPUB3 nav first, NCX fallback, then reconciled against the spine.
            val toc = ArrayList<TocEntry>()
            // Tolerant spine lookup: exact path first, then Unicode-normalised + case-insensitive, so a
            // nav href that differs from the manifest href only in encoding/case still resolves
            // (an unresolved href silently dropped its chapter from the TOC before build 80).
            fun pathKey(p: String) = Normalizer.normalize(p, Normalizer.Form.NFC).lowercase()
            val spineIndexByKey = HashMap<String, Int>().also { m ->
                spine.forEachIndexed { i, p -> m.putIfAbsent(pathKey(p), i) }
            }
            fun addToc(title: String, href: String, baseDir: String, depth: Int) {
                if (href.isBlank()) return
                val p = resolvePath(baseDir, href)
                val frag = href.substringAfter('#', "").ifEmpty { null }
                val idx = spine.indexOf(p).takeIf { it >= 0 } ?: spineIndexByKey[pathKey(p)] ?: -1
                if (idx >= 0) toc.add(TocEntry(title.trim().ifBlank { "—" }, spine[idx], frag, idx, depth))
            }
            val navItem = items.firstOrNull { "nav" in it.props }
            val ncxItem = items.firstOrNull { it.type == "application/x-dtbncx+xml" }
            if (navItem != null) {
                val nd = Jsoup.parse(text(navItem.path) ?: "", "", Parser.xmlParser())
                val navDir = navItem.path.substringBeforeLast('/', "")
                val nav = nd.select("nav").firstOrNull { it.attr("epub:type").split(' ').contains("toc") }
                    ?: nd.select("nav").firstOrNull()
                fun isList(e: Element) = e.normalName() == "ol" || e.normalName() == "ul"
                fun walk(list: Element, depth: Int) {
                    for (li in list.children().filter { it.normalName() == "li" }) {
                        // The entry link is the li's own <a>, or one wrapped in a non-list child
                        // (<li><p><a>); never a link that belongs to a nested sub-list.
                        val a = li.children().firstOrNull { it.normalName() == "a" }
                            ?: li.children().filterNot(::isList).firstNotNullOfOrNull { c -> c.selectFirst("a[href]") }
                        val label = (a?.text().orEmpty()).ifBlank { a?.attr("title").orEmpty() }
                        if (a != null) addToc(label, a.attr("href"), navDir, depth)
                        li.children().filter(::isList).forEach { walk(it, depth + 1) }
                    }
                }
                // Every top-level list of the toc <nav>: multi-part books may use several <ol>, or wrap
                // them in a <div>. "Top-level" = no list ancestor between the list and the <nav>.
                nav?.select("ol, ul")
                    ?.filter { l -> l.parents().takeWhile { p -> p !== nav }.none(::isList) }
                    ?.forEach { walk(it, 0) }
            }
            if (toc.isEmpty() && ncxItem != null) {
                val nd = Jsoup.parse(text(ncxItem.path) ?: "", "", Parser.xmlParser())
                val ncxDir = ncxItem.path.substringBeforeLast('/', "")
                fun walk(parent: Element, depth: Int) {
                    for (np in parent.children().filter { it.normalName() == "navpoint" }) {
                        val label = np.children().firstOrNull { it.normalName() == "navlabel" }?.text().orEmpty()
                        val src = np.children().firstOrNull { it.normalName() == "content" }?.attr("src").orEmpty()
                        addToc(label, src, ncxDir, depth)
                        walk(np, depth + 1)
                    }
                }
                nd.selectFirst("navMap")?.let { walk(it, 0) }
            }
            // Reconcile: a spine document that opens with a heading is a chapter and must be reachable
            // from the TOC even when the book's own nav/NCX omitted it (build 79: 7 -> 9, chapter 8 gone).
            TocReconciler.addMissingChapters(toc, spine) { i ->
                if (spine[i] == navItem?.path) null
                else text(spine[i])?.let { TocReconciler.openingHeading(Jsoup.parse(it, "", Parser.xmlParser())) }
            }
            if (toc.isEmpty()) spine.forEachIndexed { i, p -> toc.add(TocEntry("第 ${i + 1} 章", p, null, i, 0)) }

            // ---- Cover: EPUB3 cover-image, EPUB2 meta cover, guide reference.
            // A book that declares none gets NO cover image (null): the UI draws a text cover
            // (title + author). The first illustration is never used as a cover.
            fun ManItem.isRaster() = type.startsWith("image/") && !type.contains("svg")
            var coverPath = items.firstOrNull { "cover-image" in it.props && it.isRaster() }?.path
            if (coverPath == null) {
                val metaId = opf.select("metadata > meta").firstOrNull {
                    it.attr("name").equals("cover", true)
                }?.attr("content")
                coverPath = metaId?.let { byId[it] }?.takeIf { it.isRaster() }?.path
            }
            if (coverPath == null) {
                val guideHref = opf.select("guide > reference").firstOrNull {
                    it.attr("type").contains("cover", true)
                }?.attr("href")
                if (!guideHref.isNullOrBlank()) {
                    val p = resolvePath(opfDir, guideHref)
                    coverPath = if (items.any { it.path == p && it.isRaster() }) p else {
                        // Cover page XHTML: first <img>/<image> inside it.
                        val raw = text(p)
                        val img = raw?.let { Jsoup.parse(it, "", Parser.xmlParser()) }
                            ?.selectFirst("img, image")
                        val src = img?.attr("src")?.ifBlank { img.attr("xlink:href") }
                            ?.ifBlank { img.attr("href") }
                        src?.takeIf { it.isNotBlank() }
                            ?.let { resolvePath(p.substringBeforeLast('/', ""), it) }
                    }
                }
            }

            return BookInfo(id, title, author, lang, spine, toc, rtl || cssVertical, coverPath)
        }
    }
}
