package com.example.einkreader

import android.util.Log
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.zip.ZipFile

/**
 * Segment 2A: reproduce (or not) the direction-switch blank screen. UI evidence only.
 *
 * Run with: -e bookTitle "<seeded title as shown on the home screen>"
 *
 * NOT_RUN: native-horizontal book, chapter-end, TTS (no fixture/access).
 * BLOCKED: guaranteed native-vertical book. No given way to open MonsterEpub's File in the app.
 * UNKNOWN: writingMode, verticalNow, page, offset, real chapter start, return-to-page-head.
 * BLOCKED: fixture cleanup. RestoreState's restore signature is not given, so seeded data
 * stays on the device. Use a disposable device and clear app data between runs.
 */
@RunWith(AndroidJUnit4::class)
class DirectionSwitchReproQaTest : QaTestBase() {

    private lateinit var title: String

    /** Case A: three taps cycle all three direction states. */
    @Test
    fun caseA_cycleAllStates() {
        openBook("A")
        val start = shootBody("A", "start")
        val results = (1..3).map { switchOnce("A", "switch$it") }
        // Guards against a false pass when the coordinate tap misses the button.
        // Two states may look identical, so only one of the three must differ.
        assertTrue(
            "No state differs from the start frame; direction tap not verified",
            results.any { differs(start.shot, it.shot) }
        )
    }

    /** Case B: turn pages, then cycle (covers vertical->horizontal and horizontal->vertical). */
    @Test
    fun caseB_afterPageTurns() {
        openBook("B")
        turnPage("turn1")
        turnPage("turn2")
        // State names are unreadable; a full cycle contains both directions of change.
        val start = shootBody("B", "turned")
        val results = (1..3).map { switchOnce("B", "switch$it") }
        assertTrue(
            "No state differs from the turned page; direction tap not verified",
            results.any { differs(start.shot, it.shot) }
        )
    }

    /** Case C: five rapid taps; only the final state is required to render. */
    @Test
    fun caseC_rapidSwitching() {
        openBook("C")
        val before = shootBody("C", "before")
        val anchor = requireAnchor("C", "rapid", before.anchor)
        showToolbar("C", "rapid")
        shootToolbar("C", "rapid_before")
        repeat(5) {
            // A tap may hide the toolbar; re-show it without extra screenshots.
            if (!toolbarVisible()) {
                tapCentre()
                rule.awaitText(title, 5_000)
            }
            tapDirection()
            pause(150)
        }
        pause(SETTLE_MS)
        verifyAfter("C", "rapid_final", anchor)
    }

    private class Body(val shot: Qa.Shot, val anchor: String?)

    private fun openBook(case: String) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        SeededHomeFixture.seed(context)
        rule.activityRule.scenario.recreate()
        ready()

        val homeTexts = rule.stableTexts()
        val requested = InstrumentationRegistry.getArguments().getString("bookTitle")
        val found = requested != null &&
            rule.onAllNodesWithText(requested).fetchSemanticsNodes().isNotEmpty()
        if (!found) {
            Qa.captureVerified("dir_${case}_blocked_home", listOf("首頁"), homeTexts)
            fail(
                "BLOCKED case $case: seeded title not available. bookTitle=$requested, " +
                    "visible=$homeTexts. Pass -e bookTitle. No title was guessed."
            )
        }
        title = requested!!
        prepareSeededEpubs(case)
        rule.onAllNodesWithText(title)[0].performClick()
        rule.waitUntil(15_000) {
            rule.onAllNodesWithText("匯入 EPUB").fetchSemanticsNodes().isEmpty()
        }
        pause(SETTLE_MS)
        assertTraditionalText(case)
    }

    /** 2B entry fix: seed() writes metadata and covers only, so create the real epub files. */
    private fun prepareSeededEpubs(case: String) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val booksDir = File(context.filesDir, "books")
        booksDir.mkdirs()
        val files = SeededHomeFixture.books.map { spec ->
            File(booksDir, "qa-seeded-home-${spec.id}.epub")
        }
        files.forEach { file ->
            if (file.exists() && !file.delete()) {
                fail("seeded epub delete failed: fileName=${file.name} length=${file.length()}")
            }
            MonsterEpub.create(file)
        }
        val isReady = files.isNotEmpty() && files.all { it.exists() && it.length() > 0 }
        Log.i(
            "DirectionRepro",
            "DIRECTION_REPRO_ENTRY case=${case.ifBlank { "UNKNOWN" }} phase=before_click " +
                "fileName=${files.joinToString(",") { it.name }} " +
                "exists=${files.joinToString(",") { it.exists().toString() }} " +
                "length=${files.joinToString(",") { it.length().toString() }} " +
                "result=${if (isReady) "READY" else "FAIL"}"
        )
        files.forEach {
            assertTrue(
                "seeded epub missing or empty: fileName=${it.name} length=${it.length()}",
                it.exists() && it.length() > 0
            )
        }
        assertTrue("seeded epub missing or empty: fileName=NONE length=0", files.isNotEmpty())
    }

    /**
     * Pass -e isMonsterFixture true only if the opened book is the MonsterEpub fixture.
     * The other path checks the generated file only: it is NOT rendering evidence.
     */
    private fun assertTraditionalText(case: String) {
        val isFixture =
            InstrumentationRegistry.getArguments().getString("isMonsterFixture") == "true"
        if (isFixture) {
            Log.i("DirectionRepro", "case=$case step=traditional path=rendered_fixture")
            // Body text is inside a WebView, not Compose semantics. Traditional evidence is the
            // toolbar/footer text; the body screenshot and luma are kept for the rendering check.
            showToolbar(case, "traditional")
            shootToolbar(case, "traditional")
            val texts = rule.stableTexts()
            val pageLabel = texts.firstOrNull {
                Regex("""\d+\s*/\s*\d+\s*頁""").containsMatchIn(it)
            }
            Log.i(
                "DirectionRepro",
                "case=$case step=traditional evidence=semantics pageLabel=${pageLabel ?: "NONE"} " +
                    "書=${texts.any { "書" in it }} 獸=${texts.any { "獸" in it }}"
            )
            assertTrue(
                "$case traditional: page label with 頁 not found, texts=$texts",
                pageLabel != null
            )
            shootBody(case, "traditional")
        } else {
            Log.i("DirectionRepro", "case=$case step=traditional path=fixture_file_content")
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val epub = MonsterEpub.create(File(context.cacheDir, "direction_repro_monster.epub"))
            val found = ZipFile(epub).use { zip ->
                zip.entries().asSequence().any { entry ->
                    zip.getInputStream(entry).bufferedReader(Charsets.UTF_8)
                        .use { it.readText() }
                        .contains("兩個")
                }
            }
            assertTrue("$case traditional: 兩個 missing from MonsterEpub content", found)
        }
    }

    /** Fails closed: an anchor must exist before any switch. */
    private fun requireAnchor(case: String, step: String, anchor: String?): String {
        assertTrue(
            "$case $step: no anchor text before switching (blank body or text not exposed)",
            !anchor.isNullOrBlank()
        )
        return anchor!!
    }

    private fun rootSize() = rule.onRoot().fetchSemanticsNode().size

    /** Toolbar title node: the title text within the top quarter of the screen. */
    private fun toolbarTitle() =
        rule.onAllNodesWithText(title, useUnmergedTree = true)
            .fetchSemanticsNodes()
            .firstOrNull { it.boundsInRoot.center.y < rootSize().height * 0.25f }

    private fun toolbarVisible() = toolbarTitle() != null

    private fun tap(x: Float, y: Float) {
        rule.onRoot().performTouchInput { click(Offset(x, y)) }
    }

    private fun tapCentre() {
        val size = rootSize()
        tap(size.width / 2f, size.height / 2f)
    }

    private fun pause(ms: Long) {
        Thread.sleep(ms)
        rule.waitForIdle()
    }

    private fun showToolbar(case: String, step: String) {
        if (!toolbarVisible()) {
            tapCentre()
            pause(SETTLE_MS)
            rule.awaitText(title, 5_000)
        }
        assertTrue("BLOCKED case $case $step: toolbar title not found", toolbarVisible())
    }

    private fun hideToolbar(case: String, step: String) {
        if (toolbarVisible()) {
            tapCentre()
            pause(SETTLE_MS)
        }
        assertTrue(
            "BLOCKED case $case $step: toolbar not hidden, body luma would be invalid",
            !toolbarVisible()
        )
    }

    /** Direction centre: 328dp from the right edge, on the toolbar title's row. */
    private fun tapDirection() {
        val node = toolbarTitle()
        assertTrue("Toolbar not visible before direction tap", node != null)
        val fromRight = with(rule.density) { 328.dp.toPx() }
        tap(rootSize().width - fromRight, node!!.boundsInRoot.center.y)
    }

    private fun anchorOf(texts: Set<String>): String? =
        texts.firstOrNull { t ->
            t.isNotBlank() && t != title && t.any { Character.isIdeographic(it.code) }
        }

    /** Toolbar-visible screenshot, with the title as the traditional string to verify. */
    private fun shootToolbar(case: String, step: String): Qa.Shot {
        val texts = rule.stableTexts()
        assertTrue("$case $step: no visible texts", texts.isNotEmpty())
        val name = "dir_${case}_${step}_toolbar"
        val shot = Qa.captureVerified(name, listOf(title), texts)
        log(case, step, anchorOf(texts), "n/a", shot, name)
        return shot
    }

    /**
     * Toolbar-hidden screenshot, so toolbar pixels cannot mask a blank page.
     * If the body exposes no Compose text, the anchor is null (UNKNOWN).
     */
    private fun shootBody(
        case: String,
        step: String,
        previousAnchor: String? = null
    ): Body {
        hideToolbar(case, step)
        val texts = rule.stableTexts()
        val anchor = anchorOf(texts)
        val name = "dir_${case}_${step}_body"
        val shot = Qa.captureVerified(name, listOfNotNull(anchor), texts)
        val visibleAfter = previousAnchor?.let { (it in texts).toString() } ?: "UNKNOWN"
        log(case, step, previousAnchor ?: anchor, visibleAfter, shot, name)
        assertRendered(case, step, shot)
        return Body(shot, anchor)
    }

    private fun log(
        case: String,
        step: String,
        anchor: String?,
        visibleAfter: String,
        shot: Qa.Shot,
        name: String
    ) {
        Log.i(
            "DirectionRepro",
            "case=$case step=$step anchorText=${anchor ?: "UNKNOWN"} " +
                "visibleAfter=$visibleAfter luma=${Qa.lumaRange(shot)} screenshot=$name"
        )
    }

    private fun assertRendered(case: String, step: String, shot: Qa.Shot) {
        val luma = Qa.lumaRange(shot)
        assertTrue(
            "$case $step: blank screen, luma=$luma",
            luma > Qa.MIN_LUMA_RANGE.toFloat()
        )
    }

    private fun verifyAfter(case: String, step: String, anchor: String): Body {
        showToolbar(case, step)
        assertRendered(case, step, shootToolbar(case, step))
        // Screenshots and logs are written before the assertions, so failures keep evidence.
        val after = shootBody(case, step, anchor)
        val texts = rule.stableTexts()
        // anchorOf drops the toolbar title, blanks and non-CJK labels such as page numbers.
        assertTrue(
            "$case $step: no body text beyond toolbar/title labels, texts=$texts",
            anchorOf(texts) != null
        )
        val visibleAfter = anchor in texts
        assertTrue("$case $step: visibleAfter=false, anchorText=$anchor", visibleAfter)
        return after
    }

    private fun switchOnce(case: String, step: String): Body {
        val before = shootBody(case, "${step}_before")
        val anchor = requireAnchor(case, step, before.anchor)
        showToolbar(case, step)
        shootToolbar(case, "${step}_before")
        tapDirection()
        pause(SETTLE_MS)
        return verifyAfter(case, "${step}_after", anchor)
    }

    private fun differs(a: Qa.Shot, b: Qa.Shot): Boolean =
        try {
            Qa.assertDistinctFrames(a, b)
            true
        } catch (e: AssertionError) {
            false
        }

    /** Tries the left zone, then the right zone, and requires a visible frame change. */
    private fun turnPage(step: String) {
        val before = shootBody("B", "${step}_before")
        for ((index, fraction) in listOf(0.1f, 0.9f).withIndex()) {
            val size = rootSize()
            tap(size.width * fraction, size.height / 2f)
            pause(SETTLE_MS)
            val after = shootBody("B", "${step}_zone$index", before.anchor)
            if (differs(before.shot, after.shot)) return
        }
        fail("BLOCKED case B $step: neither page-turn zone changed the frame")
    }

    private companion object {
        const val SETTLE_MS = 1_500L
    }
}
