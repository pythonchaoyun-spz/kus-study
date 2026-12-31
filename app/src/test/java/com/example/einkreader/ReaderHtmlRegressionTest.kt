package com.example.einkreader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Old confirmed rendering behaviours, locked as string-level
 *  regression checks on the generated page (Ku should not have to
 *  re-verify these on the BOOX every build). */
class ReaderHtmlRegressionTest {
    private fun page(lang: String = "zh-TW", vertical: Boolean = true,
                     body: String = "<p>正文。</p>",
                     fonts: ReaderHtml.BundledFonts = ReaderHtml.BundledFonts.Complete,
                     settings: ReaderSettings = ReaderSettings()): String =
        ReaderHtml.build(ProcessedChapter("", body), settings,
            vertical, Restore(), lang, fonts)

    @Test fun englishPageUsesBookerlyWholeBook() {
        val html = page(lang = "en", vertical = false)
        // Font-family declaration, not just the JS font-load string.
        assertTrue(html.contains("font-family:'Bookerly'"))
        assertTrue(html.contains("\"english\":true"))
        // Book CSS font-family on descendants must not override it.
        assertTrue(html.contains("#content *:not(code)"))
        assertTrue(html.contains("font-family:inherit!important"))
    }

    @Test fun chineseJapanesePagesNoBookerly() {
        // The JS always carries the Bookerly font-load string, but it is
        // guarded by C.english; what must not appear on zh/ja pages is
        // Bookerly in a font-family declaration, and C.english is false
        // so the load never runs.
        for (lang in listOf("zh-TW", "ja")) {
            val html = page(lang = lang)
            assertFalse(html.contains("font-family:'Bookerly'"))
            assertTrue(html.contains("\"english\":false"))
            assertTrue(html.contains(
                "if(C.english)fontLoads.push(document.fonts.load('20px Bookerly'"))
        }
        assertTrue(page(lang = "ja").contains("font-family:'EinkSerif'"))
    }

    @Test fun dropCapFloatsInlineStart() {
        val html = page()
        assertTrue(html.contains("span.dropcaps"))
        assertTrue(html.contains("float:inline-start"))
    }

    @Test fun dropCapShortFirstParagraphNextStartsNewColumn() {
        // Short first paragraph: the floated cap must not leak into the
        // second paragraph (which would wrap under the cap). The drop
        // paragraph contains its float (flow-root) and the following
        // sibling clears the inline-start float, so it starts in a new
        // column (vertical) / below the cap (horizontal).
        val html = page(body = "<p class=\"dropcaps\">短。</p><p>第二段。</p>")
        assertTrue(html.contains(
            "#content p.eink-drop{text-indent:0!important;display:flow-root}"))
        assertTrue(html.contains("#content p.eink-drop+*{clear:inline-start}"))
    }

    @Test fun figureCaptionBoundAndMinHalfPageWidth() {
        val html = page()
        assertTrue(html.contains(".hltr.wrapper .hbox"))
        assertTrue(html.contains("Math.max(w,pw/2)"))   // caption >= half page
        assertTrue(html.contains("eink-fig"))           // image+caption one unit
        assertTrue(html.contains("figHint"))            // picture-icon hint
    }

    @Test fun selectionHighlightKeptWhileMenuOpen() {
        // Ku: drag-select highlight vanished when the small menu
        // popped up (unconditional 600ms delete in lpFinish).
        // It must stay until cancel / dict / read / tap elsewhere,
        // which native clears via Reader.clearDictHighlight().
        val html = page()
        assertTrue(html.contains("clearDictHighlight"))
        assertFalse(html.contains(
            "setTimeout(function(){if(window.CSS&&CSS.highlights)CSS.highlights.delete('dict');},600)"))
    }

    @Test fun ttsHighlightGrey() {
        assertTrue(page().contains("::highlight(tts){background-color:#8a8a8a"))
    }

    @Test fun verticalQuotesConvert() {
        val html = page()
        assertTrue(html.contains("convertQuotes"))
        assertTrue(html.contains("「"))
    }

    @Test fun footnotePageHasNoTitle() {
        val html = ReaderHtml.footnote("<p>1. 註解的說明。</p>", ReaderSettings(), false)
        assertFalse(html.contains("註釋"))
        // Build 65: footnote default serif 宋體, 芫荽體 design overturned.
        assertFalse(html.contains("Iansui"))
        assertTrue(html.contains("EinkSerif"))
    }

    @Test fun longPressNativeMenuOnlyNoJsMenu() {
        val html = page()
        assertFalse(html.contains("showLpMenu"))
        assertFalse(html.contains("lpMenu"))
        assertTrue(html.contains("Bridge.onDict"))
        // Latin long-press (English read-from-here) supported.
        assertTrue(html.contains("isWordCh"))
    }

    @Test fun kaiFontMapping() {
        assertTrue(KaiFontMapper.isKai("DFKai-SB"))
        assertTrue(KaiFontMapper.rewriteCss("p{font-family:KaiTi}")
            .contains("TW-Kai"))
        assertTrue(KaiFontMapper.rewriteCss("p{font-family:Georgia}")
            .contains("inherit"))
        // Monospace/code fonts are left alone.
        assertTrue(KaiFontMapper.rewriteCss("code{font-family:monospace}")
            .contains("monospace"))
    }

    @Test fun tcyPercentRulePresent() {
        val html = page()
        assertTrue(html.contains(".tcy{text-combine-upright:all"))
    }

    @Test fun boatFigurePageDoesNotSliceTextColumn() {
        // Ku debug fs24: pw912, starts 0/151.2/1063.2 (page width
        // exactly pw = hard cut), figure 768 + 144 left, text
        // columns at colRightEdges 924.5/967.7/1010.9/1054.1.
        // Old cut search took the page-start figure unit crossing
        // Bn and hard-cut at B+pw, slicing the 4th column
        // (22-24sp and 30sp cut; 14-21/25-29 only looked OK).
        // Simulated old loop reproduces starts 0/151.2/1063.2;
        // skipping page-start intervals moves Bn to the crossing
        // column start 1044.5, whole column on the next page.
        val html = page()
        assertTrue(html.contains("if(q.s<=B+pitch*.5)continue;"))
        assertFalse(html.contains("oversized interval: hard cut"))
        // Read-only probe so Ku's next debug screenshot can prove
        // no text interval crosses a page boundary.
        assertTrue(html.contains("boundaryIntervals"))
    }

    @Test fun figureAloneCentredWithoutPaginationChange() {
        // Ku: boat figure alone with large blank looks odd unless
        // centred. Centring is a visual transform in xform() only
        // for a one-figure/no-text page; starts/pageWidths and the
        // cut search are untouched, transforms cleared pre-measure.
        val html = page()
        assertTrue(html.contains("figCentres"))
        assertTrue(html.contains("figs.length!==1||texts.length"))
        assertTrue(html.contains("eink-centred"))
        assertTrue(html.contains("figCentred:Object.keys(figCentres)"))
        // Full pw page centre, never variable pageWidths[cp]
        // (754.34 on Ku's boat page gave dx=+7, figure stuck right).
        assertTrue(html.contains("var shift=(starts[cp]+pw/2)-(fq.s+fw/2);"))
        assertFalse(html.contains("w2=pageWidths[cp]"))
        // Actual applied shift in debug for Ku's screenshot check.
        assertTrue(html.contains("figCentreShift"))
        // Centred page vp stays full width so caption is not clipped.
        assertTrue(html.contains("if(figCentres[p]){vp.style.width=pw+'px'"))
        assertTrue(html.contains("build:\"79\""))
    }

    @Test fun captionKaiNotBrushedToSong() {
        // Ku build 63: restoring 全字庫 did not restore captions to
        // 楷體. Root cause: book .caption{font-family:'TW-Kai'} was
        // overridden by the force-inherit rule, which excluded
        // figcaption but not p.caption/.eink-cap.
        val html = page()
        assertTrue(html.contains(
            "#content figcaption,#content .caption,#content .eink-cap,#content .kai{font-family:'TW-Kai'"))
        assertTrue(html.contains(":not(.caption)"))
        assertTrue(html.contains(":not(.eink-cap)"))
    }

    @Test fun searchHighlightKeywordLengthOnly() {
        // Anchor carries the preview snippet to find the occurrence;
        // highlight must be the keyword length (謝煙 = 2), not the
        // snippet capped at 20 chars.
        val html = ReaderHtml.build(ProcessedChapter("", "<p>謝煙客來了。</p>"),
            ReaderSettings(), true,
            Restore(anchor = "謝煙客來了。", highlightLength = 2), "zh-TW")
        assertTrue(html.contains("\"highlightLength\":2"))
        assertTrue(html.contains("C.restore.highlightLength>0"))
        assertFalse(html.contains("applyHl(at,at+Math.min(id.length,20)"))
    }

    @Test fun imageOnlyChapterNotSkippedByRelayout() {
        // 卅三劍客圖: image paragraphs carry only nbsp text, so the
        // first text offset is after all images; relayout must
        // preserve the page instead of gotoOffset past the images.
        val html = page()
        assertTrue(html.contains("if(p<=0)return 0;"))
        assertTrue(html.contains("pageOfRect(cr)===p)?off+lo:-1"))
        assertTrue(html.contains("o=searchHl?searchHl[0]:firstOffsetOnPage(p)"))
        assertTrue(html.contains("else setPage(Math.min(p,total-1),false)"))
        assertTrue(html.contains("function gotoOffset(o){if(o<=0){setPage(0,false);return;}"))
    }

    @Test fun cutSearchDoesNotWalkBackColumns() {
        // 白痴 p5: expanded text intervals on offset grids overlap;
        // iterating the cut search walked Bn back 2-3 columns
        // (pageWidths 790.8/830.4 vs pw 912). One adjustment only.
        val html = page()
        assertTrue(html.contains("ONE cut adjustment only"))
        assertTrue(html.contains("if(cut)Bn=cut.s;}"))
        assertFalse(html.contains("for(;;){cut=null;"))
        // Page-start figure skip (boat page) is retained.
        assertTrue(html.contains("if(q.s<=B+pitch*.5)continue;"))
    }

    @Test fun figureOverflowStripShrunkIntoPage() {
        // 【十二】兩塊銅牌: figure unit ending just past the page cut
        // painted a strip on the next page. Small crossings shrink.
        val html = page()
        assertTrue(html.contains("shrinkFigureOverflow"))
        assertTrue(html.contains("newW=Math.floor(boundary-s-2)"))
        assertTrue(html.contains("el.dataset.einkCap=newW"))
    }

    @Test fun footnoteBidirectionalAnchorFallback() {
        val html = page()
        assertTrue(html.contains("Bi-directional anchor fallback"))
        assertTrue(html.contains("footnote|doc-footnote"))
        assertFalse(html.contains("Iansui"))
    }

    @Test fun pageCutSingleAdjustmentKeepsBaichiWidth() {
        // 白痴 p5 mechanism with numbers: offset-grid expanded text
        // intervals overlap; one adjustment lands Bn on the crossing
        // column (width 884.4, blank < 1 pitch), iterating would
        // walk back to 851.9/844 and eat columns.
        val it = listOf(844.0 to 883.6, 851.9 to 891.5, 884.4 to 924.0)
        assertEquals(884.4, ReaderRules.pageCutBn(it, 0.0, 912.0, 39.6), 0.001)
    }

    @Test fun pageCutInsideFigureShrinksFigureNotCut() {
        // 【十二】兩塊銅牌 mechanism: first body column starts at
        // 884.4, figure unit ends at 904, so the single cut Bn=884.4
        // lies inside the figure -> 19.6px strip on the next page
        // (build 64 regression). Shrinking the figure to 777 ends it
        // at 882 < Bn: no strip, cut unchanged, title+figure+caption
        // stay on the page.
        val it = listOf(105.0 to 904.0, 884.4 to 924.0)
        val bn = ReaderRules.pageCutBn(it, 0.0, 912.0, 39.6)
        assertEquals(884.4, bn, 0.001)
        val w = ReaderRules.figureShrunkWidth(105.0, 799.0, bn, 912.0)
        assertEquals(777.0, w, 0.001)
        assertTrue(105.0 + w < bn)
        // Build 67: a figure starting near the boundary shrinks to
        // fit the remaining page (912-800-2=110), never left
        // overflowing whole (射鵰黑條/caption不 blind zone).
        assertEquals(110.0,
            ReaderRules.figureShrunkWidth(800.0, 768.0, 912.0, 912.0), 0.001)
    }

    @Test fun captionWrapsInsideShrunkFigure() {
        // Ku: captions overflowed with the image. The caption lives
        // inside the same unit box at width:100%, so shrinking the
        // unit re-wraps it inside the new width -- never painted
        // past the boundary, never cut.
        val html = page()
        assertTrue(html.contains(".hltr.wrapper .caption{display:block;width:100%"))
        assertTrue(html.contains("overflow-wrap:anywhere"))
        assertTrue(html.contains(".eink-fig figcaption,.eink-fig .eink-cap{display:block;box-sizing:border-box;width:100%"))
        assertTrue(html.contains("overflow-wrap:break-word;word-break:break-word"))
        assertTrue(html.contains("setUnitWidth(el,newW)"))
    }

    @Test fun captionContentWiderThanUnitShrinksByCaption() {
        // 關東四大門派： unit s=105 w=779 ends at 884 inside
        // Bn=884.4 (no shrink by unit alone), caption content ends
        // at 904 across Bn. Shrink must use caption excess:
        // 779-(ceil(19.6)+2)=757.
        assertEquals(779.0, ReaderRules.figureShrunkWidth(
            105.0, 779.0, 884.4, 912.0), 0.001)
        assertEquals(757.0, ReaderRules.figureShrunkWidth(
            105.0, 779.0, 904.0, 884.4, 912.0), 0.001)
        val html = page()
        assertTrue(html.contains("captionContentE"))
        assertTrue(html.contains("c.scrollWidth-c.clientWidth"))
        assertTrue(html.contains("letter-spacing:normal!important"))
    }

    @Test fun build68NoVertShrinkBoundaryHboxBreak() {
        val html = page()
        assertFalse(html.contains("font-feature-settings"))
        assertTrue(html.contains("break-inside:avoid;page-break-inside:avoid"))
        assertTrue(html.contains("var boundary=(pg+1<starts.length)?starts[pg+1]:starts[pg]+pw"))
        assertFalse(html.contains("if(s<starts[i]-2&&e>starts[i]+2)"))
        // Boundary-start unit: s=884 at boundary 884, caption e=904
        // crossing next boundary 1796? No: page boundary for shrink
        // is the NEXT start; mirror case s=105 caption 904 Bn 884.
        assertEquals(757.0, ReaderRules.figureShrunkWidth(
            105.0, 779.0, 904.0, 884.4, 912.0), 0.001)
        // Unit starting near boundary shrinks to fit remaining page,
        // never left overflowing: s=850 w=200 e=1050 Bn=912 ->
        // newW=max(456,60)=456>=200 -> boundary-s-2=60.
        assertEquals(60.0, ReaderRules.figureShrunkWidth(
            850.0, 200.0, 1050.0, 912.0, 912.0), 0.001)
    }

    @Test fun poemKaiMarkedBeforeForceInherit() {
        // 詩 p.h2 STKaitiTC: computed-style marking, force-inherit
        // injected after and excludes .eink-kai.
        val html = page()
        assertTrue(html.contains("markKaiElements"))
        assertTrue(html.contains("cursive|kai|楷|biaukai"))
        assertTrue(html.contains(":not(.eink-kai)"))
        assertFalse(html.contains(
            "#content *:not(code):not(pre):not(kbd):not(samp):not(.kai):not(figcaption)"))
    }
}

class Build68Test {
    @org.junit.Test fun anchorNormalizedAndCenterAndBox() {
        val html = ReaderHtml.build(ProcessedChapter("", "<p>正文。</p>"), ReaderSettings(), true, Restore(), "zh-TW")
        org.junit.Assert.assertTrue(html.contains("findAnchorOffset"))
        org.junit.Assert.assertTrue(html.contains("centerHit"))
        org.junit.Assert.assertTrue(html.contains("eink-hl-box"))
        org.junit.Assert.assertFalse(html.contains("vrt2"))
    }
}

class Build69Test {
    @org.junit.Test fun centerAndBoxSplit() {
        val html = ReaderHtml.build(ProcessedChapter("", "<p>正文。</p>"), ReaderSettings(), true, Restore(), "zh-TW")
        org.junit.Assert.assertTrue(html.contains("hitS=ct.getBoundingClientRect().right-"))
        org.junit.Assert.assertFalse(html.contains("right-(starts[page]"))
        org.junit.Assert.assertTrue(html.contains("applyHl(at,at+hl,false,true)"))
        org.junit.Assert.assertTrue(html.contains("applyHl(s,e,true);"))
    }
}

class Build70Test {
    @org.junit.Test fun normOffsetJump() {
        val html = ReaderHtml.build(ProcessedChapter("", "<p>正文。</p>"), ReaderSettings(), true, Restore(), "zh-TW")
        org.junit.Assert.assertTrue(html.contains("gotoNormOffset"))
        org.junit.Assert.assertTrue(html.contains("anchorOffset"))
    }
}

/**
 * Batch 1 (2026-12-31): the 切直/橫排白屏 fixes and the bundled-font fallback, locked at the
 * generated-page level. Each check runs for BOTH writing directions.
 */
class DirectionSwitchTest {

    private fun page(vertical: Boolean, fonts: ReaderHtml.BundledFonts = ReaderHtml.BundledFonts.Complete) =
        ReaderHtml.build(ProcessedChapter("", "<p>正文。</p>"), ReaderSettings(), vertical,
            Restore(offset = 120), "zh-TW", fonts)

    /** Root cause 1: the horizontal branch used to pin `columnCount` to 1/2. With a definite
     *  height CSS never creates overflow columns, so a chapter collapsed into one page and the
     *  restored page after a direction switch was an empty clipped column. */
    @Test fun horizontalBranchUsesAutoColumnCountWithExplicitWidth() {
        val html = page(vertical = false)
        assertTrue(html.contains("ct.style.columnCount='auto';ct.style.columnWidth=colw+'px'"))
        assertFalse("fixed column-count must not come back", html.contains("ct.style.columnCount=cols"))
    }

    /** The vertical branch must clear the horizontal column width, otherwise a relayout in the
     *  same document keeps a stale horizontal column width. */
    @Test fun verticalBranchClearsColumnWidth() {
        val html = page(vertical = true)
        assertTrue(html.contains("ct.style.columnCount='auto';ct.style.columnWidth='auto'"))
    }

    /** Page pitch has to equal the CSS column advance, or CSS columns drift across page
     *  boundaries in one- and two-column horizontal spreads. */
    @Test fun horizontalPagePitchEqualsCssColumnAdvance() {
        for (cols in 1..2) {
            val pw = 912; val gap = 40
            val colw = (pw - gap * (cols - 1)) / cols
            val stride = pw + gap
            assertEquals("cols=$cols", stride.toDouble(), (cols * (colw + gap)).toDouble(), 0.0001)
        }
    }

    /** 雙開 is a horizontal-only feature, and the toolbar's layout glyph promises the same
     *  thing: the generated config must never claim two columns for a vertical page. */
    @Test fun twoColumnIsNeverEnabledWhileVertical() {
        val s = ReaderSettings(twoColumn = true)
        val v = ReaderHtml.build(ProcessedChapter("", "<p>正文。</p>"), s, true, Restore(), "zh-TW")
        val h = ReaderHtml.build(ProcessedChapter("", "<p>正文。</p>"), s, false, Restore(), "zh-TW")
        assertTrue(v.contains("\"twoColumn\":false"))
        assertTrue(h.contains("\"twoColumn\":true"))
    }

    /** Root cause 2: init() only ran from the `load` event, so one hanging subresource request
     *  left the page white forever. There must be a guarded timeout boot as well. */
    @Test fun engineBootsEvenWithoutTheLoadEvent() {
        for (vertical in listOf(true, false)) {
            val html = page(vertical)
            assertTrue(html.contains("var booted=false;"))
            assertTrue(html.contains("function boot(){if(booted)return;booted=true;whenReady();}"))
            assertTrue(html.contains("window.addEventListener('load',boot)"))
            assertTrue(html.contains("setTimeout(boot,"))
        }
    }

    /** The direction switch re-enters through Restore(offset), so the offset restore dispatch has
     *  to stay in place for both directions. */
    @Test fun restoreOffsetDispatchSurvives() {
        val html = page(vertical = true)
        assertTrue(html.contains("else if(R.offset>0)gotoOffset(R.offset)"))
        assertTrue(html.contains("function gotoOffset(o)"))
        assertTrue(html.contains("else setPage(0,false);"))
        assertTrue(html.contains("\"offset\":120"))
    }

    /** 404-ing @font-face + font-display:block is invisible body text: absent faces are not
     *  declared at all, and declared faces use swap. */
    @Test fun missingBundledFontsEmitNoDeadFontFace() {
        val none = page(vertical = true, fonts = ReaderHtml.BundledFonts.None)
        val horizontalNone = page(vertical = false, fonts = ReaderHtml.BundledFonts.None)
        for (html in listOf(none, horizontalNone)) {
            assertFalse(html.contains("@font-face{font-family:'EinkSerif'"))
            assertFalse(html.contains("assets/fonts/TW-Kai"))
            assertFalse("font-display:block hides text while a font 404s", html.contains("font-display:block"))
            // The stack still has to land on a real face.
            assertTrue(html.contains("Noto Serif CJK TC"))
            assertTrue(html.contains(",serif"))
        }
        val complete = page(vertical = true)
        assertTrue(complete.contains("@font-face{font-family:'EinkSerif'"))
        assertTrue(complete.contains("assets/fonts/TW-Kai-98_1.ttf"))
        assertTrue(complete.contains("font-display:swap"))
    }

    /** An imported font is served from /userfonts/ and must survive a missing bundled asset. */
    @Test fun userFontsStillDeclaredWhenBundledAssetsAreMissing() {
        val s = ReaderSettings(customFontFile = "custom_a.ttf", customKaiFontFile = "kai_b.ttf")
        for (vertical in listOf(true, false)) {
            val html = ReaderHtml.build(ProcessedChapter("", "<p>正文。</p>"), s, vertical,
                Restore(), "zh-TW", ReaderHtml.BundledFonts.None)
            assertTrue(html.contains("@font-face{font-family:'ReaderFont';src:url('"))
            assertTrue(html.contains("userfonts/custom_a.ttf"))
            assertTrue(html.contains("@font-face{font-family:'TW-Kai';src:url('"))
            assertTrue(html.contains("userfonts/kai_b.ttf"))
            assertFalse(html.contains("@font-face{font-family:'EinkSerif'"))
        }
    }

    /** The footnote card shares fontFaces(), so it must not declare dead faces either. */
    @Test fun footnoteCardHonoursMissingBundledFonts() {
        val none = ReaderHtml.footnote("<p>1. 註解。</p>", ReaderSettings(), true, ReaderHtml.BundledFonts.None)
        assertFalse(none.contains("@font-face{font-family:'EinkSerif'"))
        assertFalse(none.contains("font-display:block"))
        val h = ReaderHtml.footnote("<p>1. 註解。</p>", ReaderSettings(), false, ReaderHtml.BundledFonts.None)
        assertFalse(h.contains("@font-face{font-family:'EinkSerif'"))
        assertTrue(h.contains("writing-mode:horizontal-tb"))
        assertTrue(ReaderHtml.footnote("<p>x</p>", ReaderSettings(), true).contains("writing-mode:vertical-rl"))
    }
}
