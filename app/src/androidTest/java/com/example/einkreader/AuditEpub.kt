package com.example.einkreader

import android.graphics.Bitmap
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Synthetic EPUB fixtures for the five-bug emulator audit; contains no user books or private content. */
object AuditEpub {
    fun create(file: File, label: String): File {
        val title = "Synthetic Audit $label"
        val hiddenAside = "隱藏註腳內容。".repeat(180)
        val longCaption = "Caption overflow probe text. ".repeat(70)
        val filler = "頁面填充文字，供錯誤搜尋偏移映射到其他頁面。".repeat(700)
        val chapter = """
            <html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops" lang="zh-TW">
            <head><title>$title</title><style>body{writing-mode:vertical-rl}</style></head>
            <body>
              <h1>標題語境 Audit $label</h1>
              <figure id="prefaceFigure"><img src="small.png" alt="preface"/><figcaption>B1_CAPTION_START 圖說 caption 測試</figcaption></figure>
              <aside id="hiddenAsideBeforeSearch" epub:type="footnote"><p>$hiddenAside</p></aside>
              <p>混合字樣：簡體字與繁體字同時存在，mixed-script search probe。</p>
              <p id="dictionaryTarget">查詞目標查詞目標，用於長按選詞測試。</p>
              <p id="searchTarget">搜尋目標：兩個小傢伙在這裡。 Search target uses traditional characters.</p>
              <p id="markerLine">腳註錨點 <a id="marker-seven" epub:type="noteref" href="#fn-seven">[7]</a>；空白標記 <a id="marker-empty" epub:type="noteref" href="#fn-empty"></a>。</p>
              <figure id="auditFigure"><img src="tall.png" alt="tall audit figure"/><figcaption id="auditCaption">B2_FIGURE_CAPTION_START $longCaption</figcaption></figure>
              <aside id="fn-seven" epub:type="footnote"><p>腳註七的合成內容。</p><a href="#marker-seven">返回</a></aside>
              <aside id="fn-empty" epub:type="footnote"><p>空白標記的合成內容。</p><a href="#marker-empty">返回</a></aside>
              <p>Mixed forms: 簡體 两個字；繁體 兩個字。</p>
              $filler
            </body></html>
        """.trimIndent()

        ZipOutputStream(BufferedOutputStream(FileOutputStream(file))).use { zip ->
            fun put(name: String, bytes: ByteArray, stored: Boolean = false) {
                val entry = ZipEntry(name)
                if (stored) {
                    entry.method = ZipEntry.STORED
                    entry.size = bytes.size.toLong()
                    entry.crc = CRC32().apply { update(bytes) }.value
                }
                zip.putNextEntry(entry)
                zip.write(bytes)
                zip.closeEntry()
            }
            put("mimetype", "application/epub+zip".toByteArray(), stored = true)
            put("META-INF/container.xml", """
                <?xml version="1.0"?>
                <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
                  <rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles>
                </container>
            """.trimIndent().toByteArray())
            put("OEBPS/content.opf", """
                <?xml version="1.0"?>
                <package xmlns="http://www.idpf.org/2007/opf" xmlns:dcterms="http://purl.org/dc/terms/" unique-identifier="id" version="3.0">
                  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                    <dc:identifier id="id">synthetic-audit-$label</dc:identifier>
                    <dc:title>$title</dc:title><dc:language>zh-TW</dc:language>
                    <meta property="dcterms:modified">2026-12-28T03:00:00Z</meta>
                  </metadata>
                  <manifest>
                    <item id="c1" href="chapter.xhtml" media-type="application/xhtml+xml"/>
                    <item id="small" href="small.png" media-type="image/png"/>
                    <item id="tall" href="tall.png" media-type="image/png"/>
                    <item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>
                  </manifest>
                  <spine page-progression-direction="rtl"><itemref idref="c1"/></spine>
                </package>
            """.trimIndent().toByteArray())
            put("OEBPS/nav.xhtml", """
                <html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops">
                  <head><title>Audit navigation</title></head>
                  <body><nav epub:type="toc"><ol><li><a href="chapter.xhtml">Audit</a></li></ol></nav></body>
                </html>
            """.trimIndent().toByteArray())
            put("OEBPS/chapter.xhtml", chapter.toByteArray())
            put("OEBPS/small.png", image(180, 100))
            put("OEBPS/tall.png", image(800, 3000))
        }
        return file
    }

    private fun image(width: Int, height: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(0xFF888888.toInt())
        return ByteArrayOutputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            bitmap.recycle()
            out.toByteArray()
        }
    }
}
