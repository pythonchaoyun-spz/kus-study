package com.example.kokorobench

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AnalysisTest {
    @Test fun parses() {
        assertEquals(
            listOf(Sentence(Speaker.NARRATOR, "天亮了。"), Sentence(Speaker.DIALOGUE, "早。")),
            parseSentences("# c\nnarrator\t天亮了。\n\ndialogue\t早。\n"),
        )
    }

    @Test fun medians() {
        assertEquals(2.5, median(listOf(4.0, 1.0, 3.0, 2.0)), 1e-9)
    }

    @Test fun depthOneHidesFastSynthesis() {
        val s = List(3) { 100.0 }
        val a = List(3) { 1000.0 }
        assertEquals(200.0, simulateGapMs(s, a, 0), 1e-9)
        assertEquals(1, minDepth(s, a))
    }

    @Test fun slowSentenceNeedsHeadStart() {
        val s = listOf(100.0, 1500.0)
        val a = listOf(1000.0, 1000.0)
        assertNull(minDepth(s, a))
        assertEquals(500.0, headStartMs(s, a), 1e-9)
    }
}
