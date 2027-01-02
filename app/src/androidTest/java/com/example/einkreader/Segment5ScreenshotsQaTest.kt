package com.example.einkreader

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import android.os.SystemClock
import android.util.DisplayMetrics
import android.util.Log
import android.view.WindowInsets
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.zip.ZipFile
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runner.RunWith
import org.junit.runners.model.Statement

private const val SEG5_EXPECTED_W = 1860
private const val SEG5_EXPECTED_H = 2481
private const val SEG5_EXPECTED_DPI = 300
private const val SEG5_EXPECTED_DENSITY = 1.875
private const val SEG5_EXPECTED_W_DP = 992.0
private const val SEG5_EXPECTED_H_DP = 1323.2

private const val SEG5_BOOK_ID = "qa-seg5-monster"
private const val SEG5_SHELF_TITLE = "QA書架測試書"
private const val SEG5_EPUB_FILE = "qa-seg5-monster.epub"
private const val SEG5_COVER_FILE = "qa-seg5-cover.png"
private const val SEG5_OPENED_AT = 1_760_000_100_000L
private const val SEG5_ADDED_AT = 1_760_000_000_000L
private const val SEG5_BTN_PITCH_DP = 72f // 64dp button + 8dp spacedBy

private val PAGE_INDICATOR_REGEX = Regex("""\d+/\d+頁""")

@RunWith(AndroidJUnit4::class)
class Segment5ScreenshotsQaTest {
    private val composeRule = createAndroidComposeRule<MainActivity>()
    private val seedRule = SeedMonsterBookRule()

    @get:Rule
    val rules: TestRule = RuleChain.outerRule(FailureDiagnostics())
        .around(seedRule)
        .around(composeRule)

    @Test
    fun captureSegment5Screenshots() {
        val dcTitle = seedRule.epubDcTitle
        val expectedTopBarTitle = topBarMiddleEllipsis(dcTitle)
        assertNotEquals("bookshelf label must differ from EPUB dc:title", SEG5_SHELF_TITLE, dcTitle)
        assertNotEquals("TopBar truncated title must differ from full dc:title", dcTitle, expectedTopBarTitle)

        // 1. Wait for Home screen with seeded MonsterEpub book (and pre-seeded cover PNG to skip backfill race)
        Qa.awaitAppForeground()
        composeRule.awaitComposeRoot()
        composeRule.awaitText(Qa.TAB_HOME)
        composeRule.awaitText(Qa.IMPORT_LABEL)
        val homeImmersiveDismissed = Qa.dismissImmersiveConfirmation()
        Qa.awaitAppForeground()

        // Match hero book via either Image(contentDescription) or CoverPlaceholder(Text)
        val bookMatcher = hasContentDescription(SEG5_SHELF_TITLE).or(hasText(SEG5_SHELF_TITLE))
        composeRule.waitUntil(Qa.TEXT_WAIT_TIMEOUT_MS) {
            composeRule.onAllNodes(bookMatcher, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() ||
                composeRule.onAllNodes(bookMatcher, useUnmergedTree = false).fetchSemanticsNodes().isNotEmpty()
        }

        val activity = composeRule.activity
        val dm = realDisplayMetrics(activity)
        val density = dm.density
        val resDensity = activity.resources.displayMetrics.density
        val bounds = activity.windowManager.currentWindowMetrics.bounds
        val config = activity.resources.configuration
        val widthDp = bounds.width() / resDensity
        val heightDp = bounds.height() / resDensity
        val insets = activity.window.decorView.rootWindowInsets
        val bars = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && insets != null) {
            insets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars())
        } else null
        assertEquals("display real width px", SEG5_EXPECTED_W, dm.widthPixels)
        assertEquals("display real height px", SEG5_EXPECTED_H, dm.heightPixels)
        assertEquals("window bounds width px", SEG5_EXPECTED_W, bounds.width())
        assertEquals("window bounds height px", SEG5_EXPECTED_H, bounds.height())
        assertEquals("density dpi", SEG5_EXPECTED_DPI, dm.densityDpi)
        assertEquals("density", SEG5_EXPECTED_DENSITY, density.toDouble(), 0.001)
        assertEquals("window width dp", SEG5_EXPECTED_W_DP, widthDp.toDouble(), 0.1)
        assertEquals("window height dp", SEG5_EXPECTED_H_DP, heightDp.toDouble(), 0.1)

        val homeTexts = composeRule.stableTexts()
        val hasHomeBookNode = composeRule.onAllNodes(bookMatcher, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        Log.i(Qa.TAG, "SEG5_HOME_READY texts=$homeTexts hasBookNode=$hasHomeBookNode")
        assertTrue("hero book node missing on Home", hasHomeBookNode)
        assertFalse("EPUB dc:title should not be on Home screen", dcTitle in homeTexts)

        // 2. Open book from Home screen
        Qa.awaitAppForeground()
        clickHeroBook(bookMatcher)
        composeRule.waitUntil(Qa.UI_READY_TIMEOUT_MS) {
            val texts = runCatching { composeRule.visibleTexts() }.getOrDefault(emptySet())
            Qa.IMPORT_LABEL !in texts && texts.any { PAGE_INDICATOR_REGEX.containsMatchIn(it) }
        }
        val readerImmersiveDismissed = Qa.dismissImmersiveConfirmation()
        Qa.awaitAppForeground()

        val initialBodyStats = awaitRenderedReaderBody(
            label = "initial-open",
            differentFrom = null,
            timeoutMs = 20_000L,
        )

        // 3. Shot 1: TopBar (6 buttons + truncated EPUB dc:title)
        Qa.awaitAppForeground()
        openTopBar(bounds.width(), bounds.height())
        composeRule.awaitText(expectedTopBarTitle)
        val toolbarTexts = settleReaderTexts()
        val bookshelfNode = composeRule.onNodeWithContentDescription("書架", useUnmergedTree = true)
            .fetchSemanticsNode()
        val bookmarkDrawerNode = composeRule.onNodeWithContentDescription("書籤抽屜", useUnmergedTree = true)
            .fetchSemanticsNode()
        val rootBounds = composeRule.onRoot(useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val topBarTitleBounds = composeRule.onNodeWithText(expectedTopBarTitle, useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot

        val gearFromBookmarkX = bookmarkDrawerNode.boundsInRoot.center.x + (3f * SEG5_BTN_PITCH_DP * density)
        val gearFromRightEdgeX = rootBounds.right - (40f * density)
        val gearY = bookmarkDrawerNode.boundsInRoot.center.y
        Qa.awaitAppForeground()
        val toolbarShot = Qa.captureVerified(
            name = "seg5-01-toolbar",
            mustShow = listOf(expectedTopBarTitle),
            composeTexts = toolbarTexts,
        )
        assertTrue("TopBar truncated title missing: $toolbarTexts", expectedTopBarTitle in toolbarTexts)
        assertFalse("bookshelf title must not appear in reader TopBar", SEG5_SHELF_TITLE in toolbarTexts)
        assertTrue("bookshelf button must be inside root", inside(bookshelfNode.boundsInRoot, rootBounds))
        assertTrue("bookmark drawer button must be inside root", inside(bookmarkDrawerNode.boundsInRoot, rootBounds))
        assertEquals("shot1 width", SEG5_EXPECTED_W, toolbarShot.width)
        assertEquals("shot1 height", SEG5_EXPECTED_H, toolbarShot.height)

        // 4. Shot 2: Settings panel showing 「立即全屏刷新」 row
        Qa.awaitAppForeground()
        openSettingsFromTopBar(gearFromBookmarkX, gearFromRightEdgeX, gearY)
        composeRule.awaitText("立即全屏刷新")
        composeRule.awaitText("完成")
        composeRule.awaitText("直排")
        composeRule.awaitText("橫排")
        val settingsTexts = settleReaderTexts()
        val refreshBounds = composeRule.onNodeWithText("立即全屏刷新", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        val refreshInsideRoot = inside(refreshBounds, rootBounds)
        Qa.awaitAppForeground()
        val settingsShot = Qa.captureVerified(
            name = "seg5-02-settings-refresh",
            mustShow = listOf("閱讀設定", "立即全屏刷新", "完成"),
            composeTexts = settingsTexts,
        )
        assertEquals("shot2 width", SEG5_EXPECTED_W, settingsShot.width)
        assertEquals("shot2 height", SEG5_EXPECTED_H, settingsShot.height)

        // 5. Shot 3: Vertical reading mode (直排閱讀)
        Qa.awaitAppForeground()
        composeRule.onNodeWithText("直排").performClick()
        SystemClock.sleep(400L)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("完成").performClick()
        awaitOverlaysHidden()
        val verticalBodyStats = awaitRenderedReaderBody(
            label = "vertical",
            differentFrom = null,
            timeoutMs = 20_000L,
        )
        val verticalTexts = settleReaderTexts()
        Qa.awaitAppForeground()
        val verticalShot = Qa.captureVerified(
            name = "seg5-03-reading-vertical",
            mustShow = listOf("頁"),
            composeTexts = verticalTexts,
        )
        assertEquals("shot3 width", SEG5_EXPECTED_W, verticalShot.width)
        assertEquals("shot3 height", SEG5_EXPECTED_H, verticalShot.height)

        // 6. Shot 4: Horizontal reading mode (橫排閱讀)
        Qa.awaitAppForeground()
        openTopBar(bounds.width(), bounds.height())
        val bookmarkNode2 = composeRule.onNodeWithContentDescription("書籤抽屜", useUnmergedTree = true)
            .fetchSemanticsNode()
        val gear2FromBookmarkX = bookmarkNode2.boundsInRoot.center.x + (3f * SEG5_BTN_PITCH_DP * density)
        val gear2Y = bookmarkNode2.boundsInRoot.center.y
        openSettingsFromTopBar(gear2FromBookmarkX, gearFromRightEdgeX, gear2Y)
        composeRule.awaitText("橫排")
        composeRule.onNodeWithText("橫排").performClick()
        SystemClock.sleep(400L)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("完成").performClick()
        awaitOverlaysHidden()
        val horizontalBodyStats = awaitRenderedReaderBody(
            label = "horizontal",
            differentFrom = verticalShot,
            timeoutMs = 20_000L,
        )
        val horizontalTexts = settleReaderTexts()
        Qa.awaitAppForeground()
        val horizontalShot = Qa.captureVerified(
            name = "seg5-04-reading-horizontal",
            mustShow = listOf("頁"),
            composeTexts = horizontalTexts,
        )
        assertEquals("shot4 width", SEG5_EXPECTED_W, horizontalShot.width)
        assertEquals("shot4 height", SEG5_EXPECTED_H, horizontalShot.height)

        val bodyDiffPixels = diffBodyPixels(verticalShot, horizontalShot)
        val totalBodyPixels = bodyRegionPixelCount(verticalShot.width, verticalShot.height)

        val evidence = buildString {
            appendLine("display_real_px=${dm.widthPixels}x${dm.heightPixels}")
            appendLine("window_bounds_px=${bounds.width()}x${bounds.height()}")
            appendLine("window_bounds_dp=${fmt(widthDp)}x${fmt(heightDp)}")
            appendLine("configuration_screen_dp=${config.screenWidthDp}x${config.screenHeightDp}")
            appendLine("system_bars_insets_px=${bars?.left ?: 0},${bars?.top ?: 0},${bars?.right ?: 0},${bars?.bottom ?: 0}")
            appendLine("density_dpi=${dm.densityDpi}")
            appendLine("density=$density")
            appendLine("resource_density=$resDensity")
            appendLine("home_immersive_dismissed=$homeImmersiveDismissed")
            appendLine("reader_immersive_dismissed=$readerImmersiveDismissed")
            appendLine("shelf_title=$SEG5_SHELF_TITLE")
            appendLine("epub_dc_title=$dcTitle")
            appendLine("epub_dc_title_len=${dcTitle.length}")
            appendLine("epub_h1=${seedRule.epubH1}")
            appendLine("topbar_truncated_title=$expectedTopBarTitle")
            appendLine("topbar_truncated_title_len=${expectedTopBarTitle.length}")
            appendLine("root_bounds_px=${rect(rootBounds, 1f)}")
            appendLine("bookshelf_btn_px=${rect(bookshelfNode.boundsInRoot, 1f)}")
            appendLine("bookmark_drawer_btn_px=${rect(bookmarkDrawerNode.boundsInRoot, 1f)}")
            appendLine("topbar_title_bounds_px=${rect(topBarTitleBounds, 1f)}")
            appendLine("gear_tap_from_bookmark_px=${fmt(gearFromBookmarkX)},${fmt(gearY)}")
            appendLine("gear_tap_from_right_edge_px=${fmt(gearFromRightEdgeX)},${fmt(gearY)}")
            appendLine("refresh_btn_bounds_px=${rect(refreshBounds, 1f)}")
            appendLine("refresh_btn_bounds_dp=${rect(refreshBounds, density)}")
            appendLine("refresh_btn_inside_root=$refreshInsideRoot")
            appendLine("initial_body=$initialBodyStats")
            appendLine("vertical_body=$verticalBodyStats")
            appendLine("horizontal_body=$horizontalBodyStats")
            appendLine("vertical_vs_horizontal_total_diff_px=${Qa.diffPixels(verticalShot, horizontalShot)}")
            appendLine("vertical_vs_horizontal_body_diff_px=$bodyDiffPixels")
            appendLine("vertical_vs_horizontal_body_total_px=$totalBodyPixels")
            appendLine("shot1=seg5-01-toolbar.png (${toolbarShot.width}x${toolbarShot.height}, ${toolbarShot.bytes} bytes)")
            appendLine("shot2=seg5-02-settings-refresh.png (${settingsShot.width}x${settingsShot.height}, ${settingsShot.bytes} bytes)")
            appendLine("shot3=seg5-03-reading-vertical.png (${verticalShot.width}x${verticalShot.height}, ${verticalShot.bytes} bytes)")
            appendLine("shot4=seg5-04-reading-horizontal.png (${horizontalShot.width}x${horizontalShot.height}, ${horizontalShot.bytes} bytes)")
            appendLine("vertical_page_indicator=${verticalTexts.filter { PAGE_INDICATOR_REGEX.containsMatchIn(it) }}")
            appendLine("horizontal_page_indicator=${horizontalTexts.filter { PAGE_INDICATOR_REGEX.containsMatchIn(it) }}")
        }
        writeEvidence(evidence)
        Log.i(Qa.TAG, "SEG5_SCREENSHOTS_EVIDENCE\n$evidence")
        println("SEG5_SCREENSHOTS_EVIDENCE\n$evidence")

        // Post-capture assertions so all 4 screenshots are always preserved as evidence
        assertTrue("立即全屏刷新 must be fully inside root bounds ($refreshBounds vs $rootBounds)", refreshInsideRoot)
        assertTrue("page indicator missing in vertical mode: $verticalTexts", verticalTexts.any { PAGE_INDICATOR_REGEX.containsMatchIn(it) })
        assertTrue("page indicator missing in horizontal mode: $horizontalTexts", horizontalTexts.any { PAGE_INDICATOR_REGEX.containsMatchIn(it) })
        Qa.assertDistinctFrames(toolbarShot, settingsShot)
        Qa.assertDistinctFrames(toolbarShot, verticalShot)
        Qa.assertDistinctFrames(verticalShot, horizontalShot)
        assertTrue(
            "vertical vs horizontal body pixels barely changed ($bodyDiffPixels / $totalBodyPixels)",
            bodyDiffPixels >= 20_000,
        )
    }

    private fun clickHeroBook(bookMatcher: androidx.compose.ui.test.SemanticsMatcher) {
        val merged = composeRule.onAllNodes(bookMatcher, useUnmergedTree = false)
        if (merged.fetchSemanticsNodes().isNotEmpty()) {
            merged[0].performClick()
            return
        }
        val unmerged = composeRule.onAllNodes(bookMatcher, useUnmergedTree = true)
        assertTrue("hero book node not clickable/visible", unmerged.fetchSemanticsNodes().isNotEmpty())
        val center = unmerged[0].fetchSemanticsNode().boundsInRoot.center
        Qa.device.click(center.x.roundToInt(), center.y.roundToInt())
    }

    private fun openTopBar(widthPx: Int, heightPx: Int) {
        val candidates = listOf(0.45f, 0.30f, 0.60f, 0.50f)
        for (yFrac in candidates) {
            if (isTopBarVisible()) return
            Qa.awaitAppForeground()
            Qa.device.click((widthPx * 0.5f).roundToInt(), (heightPx * yFrac).roundToInt())
            val deadline = SystemClock.uptimeMillis() + 3_000L
            while (SystemClock.uptimeMillis() < deadline) {
                composeRule.waitForIdle()
                if (isTopBarVisible()) return
                SystemClock.sleep(200L)
            }
        }
        throw AssertionError("TopBar did not open after tapping center candidates $candidates")
    }

    private fun openSettingsFromTopBar(primaryX: Float, fallbackX: Float, y: Float) {
        for (x in listOf(primaryX, fallbackX)) {
            Qa.awaitAppForeground()
            Qa.device.click(x.roundToInt(), y.roundToInt())
            val deadline = SystemClock.uptimeMillis() + 5_000L
            while (SystemClock.uptimeMillis() < deadline) {
                composeRule.waitForIdle()
                val texts = runCatching { composeRule.visibleTexts() }.getOrDefault(emptySet())
                if ("閱讀設定" in texts) return
                SystemClock.sleep(200L)
            }
        }
        throw AssertionError("SettingsPanel ('閱讀設定') did not open after tapping gear at x=$primaryX/$fallbackX, y=$y")
    }

    private fun isTopBarVisible(): Boolean =
        runCatching {
            composeRule.onAllNodesWithContentDescription("書籤抽屜", useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        }.getOrDefault(false)

    private fun awaitOverlaysHidden(timeoutMs: Long = 10_000L) {
        composeRule.waitUntil(timeoutMs) {
            val texts = runCatching { composeRule.visibleTexts() }.getOrDefault(emptySet())
            "閱讀設定" !in texts && !isTopBarVisible()
        }
    }

    private fun settleReaderTexts(): Set<String> {
        composeRule.waitForIdle()
        SystemClock.sleep(500L)
        composeRule.waitForIdle()
        return composeRule.visibleTexts()
    }

    private fun awaitRenderedReaderBody(
        label: String,
        differentFrom: Qa.Shot?,
        timeoutMs: Long,
    ): String {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val probe = File(requireNotNull(context.getExternalFilesDir(null)), "qa-stage/probe-$label.png")
        probe.parentFile?.mkdirs()
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        var lastStats = "none"
        while (SystemClock.uptimeMillis() < deadline) {
            Qa.awaitAppForeground()
            composeRule.waitForIdle()
            Qa.device.waitForIdle()
            if (Qa.device.takeScreenshot(probe)) {
                val bmp = BitmapFactory.decodeFile(probe.absolutePath)
                if (bmp != null) {
                    val w = bmp.width
                    val h = bmp.height
                    val px = IntArray(w * h)
                    bmp.getPixels(px, 0, w, 0, 0, w, h)
                    bmp.recycle()
                    val x0 = (w * 0.10f).roundToInt()
                    val x1 = (w * 0.90f).roundToInt()
                    val y0 = (h * 0.12f).roundToInt()
                    val y1 = (h * 0.88f).roundToInt()
                    var lo = 1f
                    var hi = 0f
                    var dark = 0
                    var sampled = 0
                    var y = y0
                    while (y < y1) {
                        var x = x0
                        while (x < x1) {
                            val l = Color.luminance(px[y * w + x])
                            if (l < lo) lo = l
                            if (l > hi) hi = l
                            if (l < 0.5f) dark++
                            sampled++
                            x += 6
                        }
                        y += 6
                    }
                    val darkRatio = if (sampled > 0) dark.toFloat() / sampled else 0f
                    val range = hi - lo
                    val diffVsPrev = if (differentFrom != null && differentFrom.width == w && differentFrom.height == h) {
                        var d = 0
                        var yy = y0
                        while (yy < y1) {
                            var xx = x0
                            while (xx < x1) {
                                val idx = yy * w + xx
                                if (px[idx] != differentFrom.pixels[idx]) d++
                                xx += 4
                            }
                            yy += 4
                        }
                        d
                    } else -1
                    lastStats = "range=${fmt(range)} darkRatio=${String.format(Locale.US, "%.4f", darkRatio)} diffVsPrevSampled=$diffVsPrev"
                    val distinctOk = differentFrom == null || diffVsPrev >= 1_500
                    if (range >= Qa.MIN_LUMA_RANGE && darkRatio >= 0.002f && distinctOk) {
                        SystemClock.sleep(1_200L)
                        composeRule.waitForIdle()
                        probe.delete()
                        return lastStats
                    }
                }
            }
            SystemClock.sleep(800L)
        }
        probe.delete()
        throw AssertionError("Reader body '$label' did not render expected non-blank content within ${timeoutMs}ms ($lastStats)")
    }

    private fun bodyRegionPixelCount(w: Int, h: Int): Int {
        val x0 = (w * 0.10f).roundToInt()
        val x1 = (w * 0.90f).roundToInt()
        val y0 = (h * 0.12f).roundToInt()
        val y1 = (h * 0.88f).roundToInt()
        return (x1 - x0) * (y1 - y0)
    }

    private fun diffBodyPixels(a: Qa.Shot, b: Qa.Shot): Int {
        if (a.width != b.width || a.height != b.height) return Int.MAX_VALUE
        val w = a.width
        val h = a.height
        val x0 = (w * 0.10f).roundToInt()
        val x1 = (w * 0.90f).roundToInt()
        val y0 = (h * 0.12f).roundToInt()
        val y1 = (h * 0.88f).roundToInt()
        var diff = 0
        for (y in y0 until y1) {
            val row = y * w
            for (x in x0 until x1) {
                if (a.pixels[row + x] != b.pixels[row + x]) diff++
            }
        }
        return diff
    }

    private fun topBarMiddleEllipsis(t: String): String =
        if (t.length <= 28) t else t.take(13) + "…" + t.takeLast(13)

    @Suppress("DEPRECATION")
    private fun realDisplayMetrics(activity: MainActivity): DisplayMetrics {
        val dm = DisplayMetrics()
        activity.windowManager.defaultDisplay.getRealMetrics(dm)
        return dm
    }

    private fun inside(inner: Rect, outer: Rect): Boolean =
        inner.width > 0f && inner.height > 0f &&
            inner.left >= outer.left - 1f &&
            inner.top >= outer.top - 1f &&
            inner.right <= outer.right + 1f &&
            inner.bottom <= outer.bottom + 1f

    private fun rect(bounds: Rect, density: Float): String =
        "${fmt(bounds.left / density)},${fmt(bounds.top / density)}-" +
            "${fmt(bounds.right / density)},${fmt(bounds.bottom / density)}"

    private fun fmt(v: Double): String = String.format(Locale.US, "%.2f", v)
    private fun fmt(v: Float): String = String.format(Locale.US, "%.2f", v.toDouble())

    private fun writeEvidence(contents: String) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val stageDir = File(requireNotNull(context.getExternalFilesDir(null)), "qa-stage").apply { mkdirs() }
        val source = File(stageDir, "seg5-screenshots-evidence.txt")
        source.writeText(contents)
        val destination = "${Qa.outDir}/${Qa.SHOTS_SUBDIR}/seg5-screenshots-evidence.txt"
        Qa.shell("mkdir -p ${Qa.outDir}/${Qa.SHOTS_SUBDIR}")
        val copyOut = Qa.shell("cp ${source.absolutePath} $destination").trim()
        val size = Qa.shell("stat -c %s $destination").trim().toLongOrNull() ?: 0L
        check(size > 0L) { "Could not persist seg5 evidence (copy=$copyOut)" }
    }
}

private class SeedMonsterBookRule : TestRule {
    @Volatile
    var epubDcTitle: String = ""
        private set

    @Volatile
    var epubH1: String = ""
        private set

    override fun apply(base: Statement, description: Description): Statement = object : Statement() {
        override fun evaluate() {
            val ctx = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext
            val store = AppStore(ctx)
            val originalLibrary = runBlocking { store.library.first() }
            val originalSort = runBlocking { store.sortMode.first() }
            val originalSettings = runBlocking { store.settings.first() }
            val prefs = ctx.getSharedPreferences("reading_stats", android.content.Context.MODE_PRIVATE)
            val originalPrefs = prefs.all.toMap()

            val booksDir = File(ctx.filesDir, "books").apply { mkdirs() }
            val epubFile = File(booksDir, SEG5_EPUB_FILE)
            MonsterEpub.create(epubFile)
            val (dcTitle, h1) = readEpubStrings(epubFile)
            epubDcTitle = dcTitle
            epubH1 = h1

            val coversDir = EpubRepository(ctx).coversDir.apply { mkdirs() }
            val coverFile = File(coversDir, SEG5_COVER_FILE)
            createCoverPng(coverFile, SEG5_SHELF_TITLE)

            val item = LibraryItem(
                id = SEG5_BOOK_ID,
                title = SEG5_SHELF_TITLE,
                author = "QA",
                language = "zh-Hant",
                fileName = SEG5_EPUB_FILE,
                chapter = 0,
                offset = 0,
                srcKey = "qa-seg5/$SEG5_EPUB_FILE",
                totalChapters = 1,
                coverFile = SEG5_COVER_FILE,
                lastOpenedAt = SEG5_OPENED_AT,
                addedAt = SEG5_ADDED_AT,
            )

            prefs.edit().putBoolean(PREF_COVER_POLICY_DONE, true).commit()
            runBlocking {
                store.setSortMode("recent")
                store.saveSettings(ReaderSettings())
                store.updateLibrary { listOf(item) }
            }

            try {
                base.evaluate()
            } finally {
                runBlocking {
                    store.updateLibrary { originalLibrary }
                    store.setSortMode(originalSort)
                    store.saveSettings(originalSettings)
                }
                val editor = prefs.edit().clear()
                for ((k, v) in originalPrefs) {
                    when (v) {
                        is String -> editor.putString(k, v)
                        is Boolean -> editor.putBoolean(k, v)
                        is Int -> editor.putInt(k, v)
                        is Long -> editor.putLong(k, v)
                        is Float -> editor.putFloat(k, v)
                        is Set<*> -> editor.putStringSet(k, v.filterIsInstance<String>().toSet())
                    }
                }
                editor.commit()
                epubFile.delete()
                coverFile.delete()
            }
        }
    }

    private fun createCoverPng(file: File, label: String) {
        val bmp = Bitmap.createBitmap(600, 900, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.rgb(240, 240, 240))
        val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            style = Paint.Style.STROKE
            strokeWidth = 8f
        }
        canvas.drawRect(24f, 24f, 576f, 876f, border)
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 54f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create("serif", Typeface.BOLD)
        }
        canvas.drawText(label, 300f, 460f, text)
        FileOutputStream(file).use { out ->
            check(bmp.compress(Bitmap.CompressFormat.PNG, 100, out)) { "Failed to write QA cover" }
        }
        bmp.recycle()
    }

    private fun readEpubStrings(file: File): Pair<String, String> {
        ZipFile(file).use { zip ->
            val opfEntry = zip.getEntry("OEBPS/content.opf")
                ?: error("Missing OEBPS/content.opf in ${file.name}")
            val opf = zip.getInputStream(opfEntry).bufferedReader(Charsets.UTF_8).readText()
            val titleMatch = Regex("""<dc:title[^>]*>(.*?)</dc:title>""", RegexOption.DOT_MATCHES_ALL).find(opf)
                ?: error("Missing <dc:title> in OEBPS/content.opf")
            val chEntry = zip.getEntry("OEBPS/c1.xhtml")
                ?: error("Missing OEBPS/c1.xhtml in ${file.name}")
            val ch = zip.getInputStream(chEntry).bufferedReader(Charsets.UTF_8).readText()
            val h1 = Regex("""<h1[^>]*>(.*?)</h1>""", RegexOption.DOT_MATCHES_ALL).find(ch)
                ?.groupValues?.get(1)?.replace(Regex("<[^>]+>"), "")?.trim().orEmpty()
            return titleMatch.groupValues[1].trim() to h1
        }
    }
}
