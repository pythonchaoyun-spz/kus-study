package com.example.einkreader

import android.graphics.Bitmap
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Programmatic monster epub for emulator QA (no user books). */
object MonsterEpub {
    fun png(width: Int, height: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(0xFF888888.toInt())
        val output = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
        return output.toByteArray()
    }

    fun create(file: File): File {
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
            put(
                "META-INF/container.xml",
                """<?xml version="1.0"?><container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""".toByteArray(),
            )
            put(
                "OEBPS/content.opf",
                """<?xml version="1.0"?><package xmlns="http://www.idpf.org/2007/opf" unique-identifier="id" version="3.0"><metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:identifier id="id">monster</dc:identifier><dc:title>Monster超長書名測試Monster超長書名測試Monster超長書名測試Monster超長書名測試Monster超長書名測試Monster超長書名測試Monster超長書名測試Monster超長書名測試</dc:title><dc:language>zh-TW</dc:language><meta name="cover" content="cover"/></metadata><manifest><item id="c1" href="c1.xhtml" media-type="application/xhtml+xml"/><item id="cover" href="cover.png" media-type="image/png" properties="cover-image"/><item id="img1" href="img1.png" media-type="image/png"/><item id="img2" href="img2.png" media-type="image/png"/><item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/></manifest><spine page-progression-direction="rtl"><itemref idref="c1"/></spine></package>""".toByteArray(),
            )
            val footnotes = (1..65).joinToString("") {
                "<p><a href=\"#fn$it\">㊿</a></p><aside id=\"fn$it\" epub:type=\"footnote\" xmlns:epub=\"http://www.idpf.org/2007/ops\"><p>腳注$it</p></aside>"
            }
            put(
                "OEBPS/nav.xhtml",
                """<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops"><body><nav epub:type="toc"><ol><li><a href="c1.xhtml">第一章</a></li></ol></nav>$footnotes</body></html>""".toByteArray(),
            )
            val dialogue = (1..3).joinToString("") {
                "<p>郭靖道：「這是第${it}句對白，兩個小傢伙在這裡。」</p><p>黃蓉道：「我也說第${it}句，乾隆與干隆不同。」</p>"
            }
            val figures = """
                <figure id="qa-horizontal-landscape"><img src="img1.png"/><figcaption>QA horizontal landscape caption; complete text END.</figcaption></figure>
                <figure id="qa-vertical-portrait"><img src="img2.png"/><figcaption>QA vertical portrait caption; complete text END.</figcaption></figure>
            """.trimIndent()
            put(
                "OEBPS/c1.xhtml",
                """<html xmlns="http://www.w3.org/1999/xhtml" lang="zh-TW"><head><style>body{writing-mode:vertical-rl}.dropcap{font-size:3em;float:right}.poem{font-family:cursive}</style></head><body><h1>第一章《怪獸》……</h1><p><span class="dropcap">話</span>說兩個小傢伙走進江湖，2026年12月18日。</p>$dialogue$figures<aside epub:type="footnote" xmlns:epub="http://www.idpf.org/2007/ops"><p>註解 aside 內容</p></aside><p class="poem">詩詞 cursive 測試</p>${"<p>超大章節填充文字，搜尋目標兩個小傢伙。﹝小龜甲﹞</p>".repeat(2500)}$footnotes</body></html>""".toByteArray(),
            )
            put("OEBPS/cover.png", png(400, 1200))
            put("OEBPS/img1.png", png(800, 200))
            put("OEBPS/img2.png", png(200, 800))
        }
        return file
    }
}

// Batch A: 60+ char title, 50k chapter, 60+ footnotes, ﹝﹞
