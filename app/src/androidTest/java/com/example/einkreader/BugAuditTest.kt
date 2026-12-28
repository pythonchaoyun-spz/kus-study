package com.example.einkreader

import android.net.Uri
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.json.JSONTokener
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Emulator-only synthetic probes for the five queued bugs. No user EPUBs are used. */
class BugAuditTest : QaTestBase() {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()

    private fun viewModel(): ReaderViewModel = ViewModelProvider(rule.activity)[ReaderViewModel::class.java]

    private fun openAuditBook(label: String): ReaderViewModel {
        ready()
        val vm = viewModel()
        val ctx = instrumentation.targetContext
        val epub = AuditEpub.create(File(ctx.cacheDir, "$label.epub"), label)
        rule.runOnIdle { vm.importUris(listOf(Uri.fromFile(epub))) }
        rule.waitUntil(60_000L) { !vm.busy && vm.library.any { it.title == "Synthetic Audit $label" } }
        val item = vm.library.first { it.title == "Synthetic Audit $label" }
        val oldToken = vm.pageLoad?.token
        rule.runOnIdle { vm.openBook(item) }
        rule.waitUntil(60_000L) { vm.info?.title == item.title && vm.pageLoad?.token != oldToken }
        awaitReaderJs()
        Qa.awaitAppForeground()
        return vm
    }

    private fun awaitReaderJs() {
        rule.waitUntil(30_000L) {
            runCatching { evaluate("typeof window.Reader === 'object'") == true }.getOrDefault(false)
        }
        SystemClock.sleep(400)
    }

    private fun findWebView(view: View): WebView? {
        if (view is WebView) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) findWebView(view.getChildAt(i))?.let { return it }
        }
        return null
    }

    private fun onUi(block: () -> Unit) {
        val latch = CountDownLatch(1)
        rule.activity.runOnUiThread {
            try { block() } finally { latch.countDown() }
        }
        assertTrue("UI-thread action timed out", latch.await(10, TimeUnit.SECONDS))
    }

    private fun webView(): WebView {
        var found: WebView? = null
        onUi { found = findWebView(rule.activity.window.decorView) }
        return requireNotNull(found) { "reader WebView was not found in the activity view tree" }
    }

    private fun evaluate(script: String): Any? {
        val latch = CountDownLatch(1)
        var result: String? = null
        rule.activity.runOnUiThread {
            val web = findWebView(rule.activity.window.decorView)
            if (web == null) {
                result = "null"
                latch.countDown()
            } else {
                web.evaluateJavascript(script) { value -> result = value; latch.countDown() }
            }
        }
        assertTrue("WebView JavaScript evaluation timed out", latch.await(10, TimeUnit.SECONDS))
        return JSONTokener(result ?: "null").nextValue()
    }

    private fun objectFromJs(expression: String): JSONObject {
        val json = evaluate("JSON.stringify($expression)") as? String
        assertNotNull("JavaScript probe returned no JSON: $expression", json)
        return JSONObject(requireNotNull(json))
    }

    private fun debug(): JSONObject {
        val raw = evaluate("window.dbg()") as? String
        assertNotNull("ReaderHtml debug payload is unavailable", raw)
        return JSONObject(requireNotNull(raw))
    }

    private fun captureNative(name: String) {
        val shot = Qa.captureVerified(name, emptyList(), rule.stableTexts())
        assertEquals("native QA screenshot width", 1860, shot.width)
        assertEquals("native QA screenshot height", 2481, shot.height)
    }

    private fun saveProbe(name: String, payload: JSONObject) {
        val ctx = instrumentation.targetContext
        val local = File(requireNotNull(ctx.getExternalFilesDir(null)), "audit-probes/$name.json")
        local.parentFile?.mkdirs()
        local.writeText(payload.toString(2))
        val dest = "${Qa.outDir}/probes/$name.json"
        Qa.shell("mkdir -p '${Qa.outDir}/probes' && cp '${local.absolutePath}' '$dest'")
        android.util.Log.i(Qa.TAG, "BUG_AUDIT $name ${payload.toString()}")
    }

    @Test
    fun b1_simplifiedSearchAgainstTraditionalTextAndResizeRelayout() {
        val vm = openAuditBook("b1")
        val query = "两个小家伙"
        rule.runOnIdle { vm.searchBook(query) }
        rule.waitUntil(30_000L) { !vm.searching }
        val result = vm.searchResults.firstOrNull()
        assertNotNull("simplified query did not find the synthetic traditional phrase", result)
        val hit = requireNotNull(result)
        assertTrue("search result preview missed the expected phrase: ${hit.preview}", hit.preview.contains("兩個小傢伙"))
        val oldToken = vm.pageLoad?.token
        rule.runOnIdle {
            vm.goChapter(hit.chapter, Restore(anchorOffset = hit.normOffset, highlightLength = hit.matchLength))
        }
        rule.waitUntil(30_000L) { vm.pageLoad?.token != oldToken }
        awaitReaderJs()
        rule.waitUntil(15_000L) { runCatching { debug().optJSONObject("probe") != null }.getOrDefault(false) }

        val initial = debug()
        val initialHighlight = objectFromJs("(function(){var h=window.CSS&&CSS.highlights&&CSS.highlights.get('tts');return{count:h?h.size:0,text:h?Array.from(h).map(function(r){return r.toString();}).join(''):''};})()")
        captureNative("b1-search-before-resize")
        val web = webView()
        val left = web.left; val top = web.top; val right = web.right; val bottom = web.bottom
        val originalHeight = bottom - top
        val shortBottom = bottom - maxOf(120, originalHeight / 8)
        onUi { web.layout(left, top, right, shortBottom) }
        rule.waitUntil(10_000L) {
            debug().optDouble("innerHeight", 0.0) < initial.optDouble("innerHeight", 0.0) - 30.0
        }
        evaluate("window.dispatchEvent(new Event('resize'))")
        SystemClock.sleep(600)
        val resized = debug()
        onUi { web.layout(left, top, right, bottom) }
        rule.waitUntil(10_000L) {
            debug().optDouble("innerHeight", 0.0) >= initial.optDouble("innerHeight", 0.0) - 5.0
        }
        evaluate("window.dispatchEvent(new Event('resize'))")
        SystemClock.sleep(700)
        val final = debug()
        val finalHighlight = objectFromJs("(function(){var h=window.CSS&&CSS.highlights&&CSS.highlights.get('tts');return{count:h?h.size:0,text:h?Array.from(h).map(function(r){return r.toString();}).join(''):''};})()")
        captureNative("b1-search-after-resize")

        val visible = objectFromJs("(function(){var t=Reader.text(),i=t.indexOf('兩個小傢伙'),n=0;for(var k=0;k<i;k++)if(!/\\s/.test(t[k]))n++;return{targetIndex:i,targetNormOffset:n,textLength:t.length};})()")
        val p0 = initial.optJSONObject("probe") ?: JSONObject()
        val expectedNorm = visible.optInt("targetNormOffset", -1)
        val boxed = finalHighlight.optString("text", "")
        val initialBoxed = p0.optString("boxed", "")
        val offsetAligned = expectedNorm >= 0 && hit.normOffset == expectedNorm
        val targetHighlightedBefore = initialHighlight.optString("text", "").contains("兩個小傢伙")
        val targetHighlightedAfter = boxed.contains("兩個小傢伙")
        val page = final.optInt("page", -1)
        val total = final.optInt("total", -1)
        val offsetDelta = hit.normOffset - expectedNorm
        val highlightEvidenceValid = initialHighlight.optInt("count", 0) > 0 &&
            finalHighlight.optInt("count", 0) > 0 && initialBoxed.isNotBlank() && boxed.isNotBlank()
        val reproduced = expectedNorm >= 0 && kotlin.math.abs(offsetDelta) > 100 && highlightEvidenceValid &&
            !initialBoxed.contains("兩個小傢伙") && !boxed.contains("兩個小傢伙") && page > 0
        saveProbe("b1-search-relayout", JSONObject().apply {
            put("probe", "B1-P1")
            put("status", if (reproduced) "REPRODUCED" else "NOT_REPRODUCED")
            put("highlightEvidenceValid", highlightEvidenceValid)
            if (!highlightEvidenceValid) put("validityNote", "A non-empty actual highlight range was unavailable before or after resize")
            put("query", query)
            put("offsetAligned", offsetAligned)
            put("targetHighlightedBeforeResize", targetHighlightedBefore)
            put("targetHighlightedAfterResize", targetHighlightedAfter)
            put("searchResult", JSONObject().apply {
                put("preview", hit.preview); put("matchLength", hit.matchLength); put("normOffset", hit.normOffset)
            })
            put("visibleTarget", visible)
            put("searchOffsetMinusVisibleTargetOffset", offsetDelta)
            put("beforeResize", JSONObject().apply {
                put("page", initial.optInt("page", -1)); put("total", initial.optInt("total", -1)); put("probe", p0)
                put("highlight", initialHighlight)
            })
            put("duringResize", JSONObject().apply {
                put("innerHeight", resized.optDouble("innerHeight", -1.0)); put("page", resized.optInt("page", -1))
            })
            put("afterResize", JSONObject().apply {
                put("innerHeight", final.optDouble("innerHeight", -1.0)); put("page", page); put("total", total)
                put("highlight", finalHighlight)
            })
        })
        assertTrue("visible search target offset was unavailable", expectedNorm >= 0)
        assertEquals("search hit offset must match the reader's visible text offset", expectedNorm, hit.normOffset)
        assertTrue("search target was not highlighted before resize: ${initialHighlight.optString("text")}", targetHighlightedBefore)
        assertTrue("search target was not highlighted after resize: $boxed", targetHighlightedAfter)
        assertTrue("B1 wrong-offset/relayout behavior is still reproduced", !reproduced)
    }

    @Test
    fun b2_figureAndCaptionStayInsidePageBounds() {
        openAuditBook("b2")
        evaluate("(function(){var t=Reader.text(),i=t.indexOf('B2_FIGURE_CAPTION_START');if(i>=0)Reader.gotoOffset(i);return i;})()")
        rule.waitUntil(10_000L) {
            runCatching {
                objectFromJs("(function(){var f=document.getElementById('auditFigure'),v=document.getElementById('vp'),i=f&&f.querySelector('img'),c=f&&f.querySelector('figcaption');return{ready:!!(f&&v&&i&&c&&i.complete&&i.naturalWidth>0)};})()").optBoolean("ready")
            }.getOrDefault(false)
        }
        val metrics = objectFromJs("(function(){var f=document.getElementById('auditFigure'),v=document.getElementById('vp');if(!f||!v)return{found:false};var im=f.querySelector('img'),c=f.querySelector('figcaption');if(!im||!c||!im.complete||im.naturalWidth<1)return{found:false,imageComplete:!!(im&&im.complete),naturalWidth:im?im.naturalWidth:0,hasCaption:!!c};function b(e){var r=e.getBoundingClientRect();return{left:r.left,top:r.top,right:r.right,bottom:r.bottom,width:r.width,height:r.height};}var vr=b(v),fr=b(f),ir=b(im),cr=b(c);function outside(r){return !!r&&(r.left<vr.left-2||r.top<vr.top-2||r.right>vr.right+2||r.bottom>vr.bottom+2);}return{found:true,viewport:vr,figure:fr,image:ir,caption:cr,figureOutside:outside(fr),imageOutside:outside(ir),captionOutside:outside(cr)};})()")
        assertTrue("synthetic tall figure/caption was not present", metrics.optBoolean("found"))
        val reproduced = metrics.optBoolean("figureOutside") || metrics.optBoolean("imageOutside") || metrics.optBoolean("captionOutside")
        val state = debug()
        captureNative("b2-figure-caption")
        saveProbe("b2-figure-caption", JSONObject().apply {
            put("probe", "B2-P1")
            put("status", if (reproduced) "REPRODUCED" else "NOT_REPRODUCED")
            put("metrics", metrics)
            put("pagination", JSONObject().apply {
                put("page", state.optInt("page", -1)); put("total", state.optInt("total", -1)); put("vertical", state.optBoolean("vertical"))
            })
        })
    }

    @Test
    fun b3_dictionaryLongPressHighlightsThePressedWord() {
        val vm = openAuditBook("b3")
        val point = objectFromJs("(function(){var w=document.createTreeWalker(document.getElementById('content'),NodeFilter.SHOW_TEXT),n;while(n=w.nextNode()){var i=n.nodeValue.indexOf('查詞目標');if(i>=0){var r=document.createRange();r.setStart(n,i+1);r.setEnd(n,i+2);var b=r.getBoundingClientRect();return{x:b.left+b.width/2,y:b.top+b.height/2};}}return{x:-1,y:-1};})()")
        assertTrue("could not find visible dictionary probe text", point.optDouble("x", -1.0) >= 0 && point.optDouble("y", -1.0) >= 0)
        val density = rule.activity.resources.displayMetrics.density
        val x = (point.optDouble("x") * density).toFloat()
        val y = (point.optDouble("y") * density).toFloat()
        val web = webView()
        val attempts = org.json.JSONArray()
        val expectedGlyph = "詞"
        var openedPopup = false
        var missingDuringPress = false

        repeat(5) { index ->
            if (vm.dictPopup != null) rule.runOnIdle { vm.dismissDict() }
            val down = SystemClock.uptimeMillis()
            onUi {
                val event = MotionEvent.obtain(down, down, MotionEvent.ACTION_DOWN, x, y, 0).apply { source = InputDevice.SOURCE_TOUCHSCREEN }
                web.dispatchTouchEvent(event); event.recycle()
            }
            SystemClock.sleep(700)
            val during = objectFromJs("(function(){var h=window.CSS&&CSS.highlights&&CSS.highlights.get('dict');return{count:h?h.size:0,text:h?Array.from(h).map(function(r){return r.toString();}).join(''):''};})()")
            onUi {
                val up = SystemClock.uptimeMillis()
                val event = MotionEvent.obtain(down, up, MotionEvent.ACTION_UP, x, y, 0).apply { source = InputDevice.SOURCE_TOUCHSCREEN }
                web.dispatchTouchEvent(event); event.recycle()
            }
            rule.waitUntil(5_000L) { vm.dictPopup != null }
            openedPopup = openedPopup || vm.dictPopup != null
            val highlightedGlyph = during.optString("text")
            val matchedPressedGlyph = during.optInt("count", 0) > 0 && highlightedGlyph == expectedGlyph
            missingDuringPress = missingDuringPress || !matchedPressedGlyph
            val after = objectFromJs("(function(){var h=window.CSS&&CSS.highlights&&CSS.highlights.get('dict');return{count:h?h.size:0};})()")
            attempts.put(JSONObject().apply {
                put("attempt", index + 1); put("expectedPressedGlyph", expectedGlyph); put("matchedPressedGlyph", matchedPressedGlyph)
                put("duringPress", during); put("afterPopup", after); put("popupOpened", vm.dictPopup != null)
            })
            if (index == 0) captureNative("b3-dictionary-popup")
            rule.runOnIdle { vm.dismissDict() }
            SystemClock.sleep(250)
        }
        assertTrue("long-press probe never opened the dictionary popup", openedPopup)
        saveProbe("b3-dictionary-highlight", JSONObject().apply {
            put("probe", "B3-P1"); put("status", if (missingDuringPress) "REPRODUCED" else "NOT_REPRODUCED")
            put("missingHighlightDuringPress", missingDuringPress); put("attempts", attempts)
            put("expectedPost-popupBehavior", "ReaderViewModel.showDict clears the transient selection highlight")
        })
    }

    @Test
    fun b4_ttsHighlightRangeUsesSentenceSegments() {
        val vm = openAuditBook("b4")
        val text = "First wakes. Second turns. Third sleeps."
        val segments = vm.tts.analyze(text)
        val merged = segments.size == 1 && segments.single().start == 0 && segments.single().end >= text.length
        val result = JSONObject().apply {
            put("probe", "B4-P1")
            put("status", if (merged) "REPRODUCED" else "NOT_REPRODUCED")
            put("input", text)
            put("sentenceCountInInput", 3)
            put("segments", org.json.JSONArray().apply {
                segments.forEach { put(JSONObject().apply { put("start", it.start); put("end", it.end); put("text", it.text) }) }
            })
        }
        saveProbe("b4-tts-segments", result)
    }

    @Test
    fun b5_authoredFootnoteMarkerIsPreserved() {
        openAuditBook("b5")
        val markers = objectFromJs("(function(){var a=document.getElementById('marker-seven'),e=document.getElementById('marker-empty');return{authored:a?a.textContent.trim():'<missing>',emptyFallback:e?e.textContent.trim():'<missing>',zeroMarker:(document.getElementById('marker-seven')&&document.getElementById('marker-seven').textContent.indexOf('[0]')>=0)};})()")
        evaluate("(function(){var t=Reader.text(),i=t.indexOf('[7]');if(i>=0)Reader.gotoOffset(i);return i;})()")
        SystemClock.sleep(400)
        captureNative("b5-footnote-marker")
        val authored = markers.optString("authored")
        val reproduced = markers.optBoolean("zeroMarker") || (authored != "[7]" && authored != "<missing>")
        saveProbe("b5-footnote-marker", JSONObject().apply {
            put("probe", "B5-P1"); put("status", if (reproduced) "REPRODUCED" else "NOT_REPRODUCED")
            put("markers", markers)
        })
        assertTrue("authored footnote marker probe fixture is missing", authored != "<missing>")
    }
}
