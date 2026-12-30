package com.example.einkreader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LrcStateTest {
    @Test fun resolvesFirstHeadingOutsideIntroAndRemovesRubyAnnotations() {
        val html = """<body><section class="introduction"><h1>前言</h1></section><h2>正文<rt>注音</rt></h2></body>"""
        assertEquals("正文", resolveChapterName(html, "目錄標題"))
    }

    @Test fun fallsBackToTocTitleAndRejectsBlankNames() {
        assertEquals("第二章", resolveChapterName("<p>沒有標題</p>", " 第二章 "))
        assertNull(resolveChapterName(null, "  "))
    }

    @Test fun capsAtTwentyFourUnicodeCodePointsWithoutSplittingSurrogatePair() {
        val capped = capContent("甲".repeat(23) + "𠮷" + "乙丙丁")
        assertTrue(capped.endsWith("……"))
        assertEquals(26, capped.codePointCount(0, capped.length))
        assertEquals("甲".repeat(23) + "𠮷", capped.removeSuffix("……"))
    }

    @Test fun buildsEmptyAndFinishedStates() {
        assertEquals("挑一本書，我陪妳讀哦", buildLrc(null, "暫無章節").content)
        assertEquals("本書看完啦，可以看看其他的書哦", buildLrc(
            LastSession(false, null, null, null, true), "暫無章節").content)
    }
}
