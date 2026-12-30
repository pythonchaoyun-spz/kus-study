package com.example.einkreader

import android.os.Build
import android.util.DisplayMetrics
import android.view.WindowInsets
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.Locale
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.junit.runner.Description
import org.junit.runners.model.Statement

private const val EXPECTED_DISPLAY_WIDTH_PX = 1860
private const val EXPECTED_DISPLAY_HEIGHT_PX = 2481
private const val EXPECTED_DENSITY_DPI = 300
private const val EXPECTED_DENSITY = 1.875
private const val EXPECTED_WINDOW_WIDTH_DP = 992.0
private const val EXPECTED_WINDOW_HEIGHT_DP = 1323.2
private const val PROTAGONIST_HEIGHT_DP = 312.0
private const val SHELF_COVER_HEIGHT_DP = 205.0
private const val PROTAGONIST_LRC_STATUS = SeededHomeFixture.HOME_LRC_STATUS

@RunWith(AndroidJUnit4::class)
class SeededHomeScreenshotTest {
    private val composeRule = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val rules: TestRule = RuleChain.outerRule(FailureDiagnostics())
        .around(SeedBeforeActivityRule())
        .around(composeRule)

    @Test
    fun seededHomeScreenshot() {
        Qa.awaitAppForeground()
        composeRule.awaitComposeRoot()
        composeRule.awaitText(Qa.TAB_HOME)
        composeRule.awaitText(Qa.IMPORT_LABEL)
        val immersivePromptDismissed = Qa.dismissImmersiveConfirmation()
        Qa.assertForeground()
        val texts = composeRule.stableTexts()

        val activity = composeRule.activity
        val displayMetrics = realDisplayMetrics(activity)
        val density = displayMetrics.density
        val densityDpi = displayMetrics.densityDpi
        val resourceDensity = activity.resources.displayMetrics.density
        val resourceDensityDpi = activity.resources.displayMetrics.densityDpi
        val metricsBounds = activity.windowManager.currentWindowMetrics.bounds
        val config = activity.resources.configuration
        val widthDp = metricsBounds.width() / resourceDensity
        val heightDp = metricsBounds.height() / resourceDensity
        val configWidthDp = config.screenWidthDp
        val configHeightDp = config.screenHeightDp
        val insets = activity.window.decorView.rootWindowInsets
        val systemBarsInsets = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && insets != null) {
            insets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars())
        } else null
        val configWidthExpectedDp = (metricsBounds.width() - (systemBarsInsets?.left ?: 0) -
            (systemBarsInsets?.right ?: 0)).toDouble() / resourceDensity.toDouble()
        val configHeightExpectedDp = (metricsBounds.height() - (systemBarsInsets?.top ?: 0) -
            (systemBarsInsets?.bottom ?: 0)).toDouble() / resourceDensity.toDouble()
        val windowEquivalent = displayMetrics.widthPixels == EXPECTED_DISPLAY_WIDTH_PX &&
            displayMetrics.heightPixels == EXPECTED_DISPLAY_HEIGHT_PX &&
            metricsBounds.width() == EXPECTED_DISPLAY_WIDTH_PX &&
            metricsBounds.height() == EXPECTED_DISPLAY_HEIGHT_PX &&
            densityDpi == EXPECTED_DENSITY_DPI &&
            resourceDensityDpi == EXPECTED_DENSITY_DPI &&
            abs(density.toDouble() - EXPECTED_DENSITY) < 0.001 &&
            abs(resourceDensity.toDouble() - EXPECTED_DENSITY) < 0.001 &&
            abs(widthDp.toDouble() - EXPECTED_WINDOW_WIDTH_DP) < 0.1 &&
            abs(heightDp.toDouble() - EXPECTED_WINDOW_HEIGHT_DP) < 0.1 &&
            abs(configWidthDp - configWidthExpectedDp) <= 1.0 &&
            abs(configHeightDp - configHeightExpectedDp) <= 1.0

        val rootBounds = composeRule.onRoot(useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val statusInsetPx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && insets != null) {
            insets.getInsets(WindowInsets.Type.statusBars()).top
        } else 0
        val headerBounds = composeRule.onNodeWithText(Qa.TAB_HOME, useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        val headerOverlay = when {
            statusInsetPx <= 0 -> "NOT_RUN (status-bar inset unavailable)"
            headerBounds.top >= statusInsetPx - 1f -> "PASS"
            else -> "FAIL"
        }

        val heroCover = bestDescriptionBounds(SeededHomeFixture.books.first().title, PROTAGONIST_HEIGHT_DP, density)
        val heroCoverHeightDp = heroCover?.height?.div(density)?.toDouble()
        // The loaded cover image fills LrcHomeHero's frameless 312dp 3:4 slot.
        val expectedHeroCoverHeightDp = PROTAGONIST_HEIGHT_DP
        val heroCoverHeightMatches = heroCoverHeightDp != null &&
            abs(heroCoverHeightDp - expectedHeroCoverHeightDp) < 1.5
        val lrcStatusBounds = composeRule.onNodeWithText(PROTAGONIST_LRC_STATUS, useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        val protagonistRow = if (!windowEquivalent) {
            "NOT_RUN (viewport not equivalent)"
        } else if (heroCover != null && inside(heroCover, rootBounds) && inside(lrcStatusBounds, rootBounds) &&
            heroCoverHeightMatches) {
            "PASS"
        } else "FAIL"

        val itemBounds = SeededHomeFixture.shelfBooks.map { spec ->
            val titleNodes = composeRule.onAllNodesWithText(spec.title, useUnmergedTree = true)
                .fetchSemanticsNodes()
            val titleBounds = titleNodes.singleOrNull()?.boundsInRoot
            val authorTextCount = composeRule.onAllNodesWithText(spec.author, useUnmergedTree = true)
                .fetchSemanticsNodes().size
            val coverBounds = bestDescriptionBounds(spec.title, SHELF_COVER_HEIGHT_DP, density)
            ItemBounds(spec, coverBounds, titleBounds, authorTextCount)
        }
        val shelfTextPresence = itemBounds.all { item ->
            item.spec.title in texts && item.title != null
        }
        val shelfAuthorsAbsent = itemBounds.all { item -> item.authorTextCount == 0 }
        val shelfCoverHeightsDp = itemBounds.mapNotNull { item ->
            item.cover?.height?.div(density)?.toDouble()
        }
        val shelfCoverHeightsMatch = shelfCoverHeightsDp.size == SeededHomeFixture.shelfBooks.size &&
            shelfCoverHeightsDp.all { abs(it - SHELF_COVER_HEIGHT_DP) < 1.5 }
        val rows = itemBounds.filter { it.cover != null }.sortedBy { it.cover!!.top }.chunked(GRID_COLUMNS)
        val rowsPresent = rows.size == GRID_ROWS && rows.all { it.size == GRID_COLUMNS }
        val labelsInsideRoot = itemBounds.all { item ->
            item.title?.let { inside(it, rootBounds) } == true
        }
        val rowLabelsBeforeNextRow = rows.size == GRID_ROWS && rows.zipWithNext().all { (row, next) ->
            val bottom = row.mapNotNull { it.title?.bottom }.maxOrNull() ?: Float.POSITIVE_INFINITY
            val nextTop = next.mapNotNull { it.cover?.top }.minOrNull() ?: Float.NEGATIVE_INFINITY
            bottom <= nextTop
        }
        val shelfRowsTitlesOnly = if (!windowEquivalent) {
            "NOT_RUN (viewport not equivalent)"
        } else if (rowsPresent && shelfTextPresence && shelfAuthorsAbsent && shelfCoverHeightsMatch && labelsInsideRoot &&
            rowLabelsBeforeNextRow) {
            "PASS"
        } else "FAIL"

        val lastRowTitleBottom = rows.lastOrNull()?.mapNotNull { it.title?.bottom }?.maxOrNull()
        val bottomGapDp = lastRowTitleBottom?.let { (rootBounds.bottom - it) / density }
        val bottomGap = when {
            !windowEquivalent -> "NOT_RUN (viewport not equivalent)"
            bottomGapDp == null -> "FAIL (shelf title bounds unavailable)"
            bottomGapDp >= 0.0 -> "PASS"
            else -> "FAIL"
        }

        val fitLines = itemBounds.mapIndexed { i, item ->
            val cover = item.cover?.let { rect(it, density) } ?: "missing"
            val title = item.title?.let { rect(it, density) } ?: "missing"
            "${i + 1}. ${item.spec.title} | cover=$cover | title=$title | author_text_nodes=${item.authorTextCount}"
        }

        assertEquals("QA fixture must contain one current book and twelve shelf books", 13, SeededHomeFixture.books.size)
        assertEquals("QA fixture shelf count", 12, SeededHomeFixture.shelfBooks.size)
        assertEquals("two Red Chamber editions must be separated", 5,
            SeededHomeFixture.books.indexOfFirst { it.id == "dream-chengjia" } -
                SeededHomeFixture.books.indexOfFirst { it.id == "dream-zhiben" })
        assertTrue("home header missing from stable semantics: $texts", Qa.TAB_HOME in texts)
        assertTrue("import action missing from stable semantics: $texts", Qa.IMPORT_LABEL in texts)

        val shot = Qa.captureVerified(
            name = "seeded-home",
            mustShow = listOf(Qa.TAB_HOME, Qa.IMPORT_LABEL, PROTAGONIST_LRC_STATUS),
            composeTexts = texts,
        )
        val evidence = buildString {
            appendLine("display_real_px=${displayMetrics.widthPixels}x${displayMetrics.heightPixels}")
            appendLine("window_bounds_px=${metricsBounds.width()}x${metricsBounds.height()}")
            appendLine("window_bounds_dp=${fmt(widthDp)}x${fmt(heightDp)}")
            appendLine("screenshot_png_px=${shot.width}x${shot.height}")
            appendLine("configuration_screen_dp=${configWidthDp}x${configHeightDp}")
            appendLine("configuration_available_dp=${fmt(configWidthExpectedDp)}x${fmt(configHeightExpectedDp)}")
            appendLine("system_bars_insets_px=${systemBarsInsets?.left ?: 0},${systemBarsInsets?.top ?: 0},${systemBarsInsets?.right ?: 0},${systemBarsInsets?.bottom ?: 0}")
            appendLine("density_dpi=$densityDpi")
            appendLine("resource_density_dpi=$resourceDensityDpi")
            appendLine("density=$density")
            appendLine("resource_density=$resourceDensity")
            appendLine("viewport_equivalent=$windowEquivalent")
            appendLine("status_bar_top_inset_px=$statusInsetPx")
            appendLine("immersive_confirmation_dismissed=$immersivePromptDismissed")
            appendLine("header_overlay=$headerOverlay")
            appendLine("protagonist_row=$protagonistRow")
            appendLine("shelf_rows_titles_only=$shelfRowsTitlesOnly")
            appendLine("shelf_authors_absent=$shelfAuthorsAbsent")
            appendLine("shelf_row_count=${rows.size}")
            appendLine("shelf_cover_heights_dp=${shelfCoverHeightsDp.joinToString(",") { fmt(it) }}")
            appendLine("shelf_cover_heights_match=$shelfCoverHeightsMatch")
            appendLine("bottom_gap=$bottomGap")
            appendLine("bottom_gap_dp=${bottomGapDp?.let(::fmt) ?: "unknown"}")
            appendLine("root_bounds_px=${rect(rootBounds, 1f)}")
            appendLine("header_bounds_px=${rect(headerBounds, 1f)}")
            appendLine("hero_cover_bounds_dp=${heroCover?.let { rect(it, density) } ?: "missing"}")
            appendLine("hero_cover_height_dp=${heroCoverHeightDp?.let(::fmt) ?: "unknown"}")
            appendLine("hero_cover_expected_content_dp=${fmt(expectedHeroCoverHeightDp)}")
            appendLine("lrc_status_bounds_dp=${rect(lrcStatusBounds, density)}")
            appendLine("shelf_items=12")
            fitLines.forEach(::appendLine)
        }
        writeWindowEvidence(evidence)
        android.util.Log.i(Qa.TAG, "SEEDED_HOME_EVIDENCE\n$evidence")
        println("SEEDED_HOME_EVIDENCE\n$evidence")

        assertEquals("runtime display pixel width", EXPECTED_DISPLAY_WIDTH_PX, displayMetrics.widthPixels)
        assertEquals("runtime display pixel height", EXPECTED_DISPLAY_HEIGHT_PX, displayMetrics.heightPixels)
        assertEquals("runtime window pixel width", EXPECTED_DISPLAY_WIDTH_PX, metricsBounds.width())
        assertEquals("runtime window pixel height", EXPECTED_DISPLAY_HEIGHT_PX, metricsBounds.height())
        assertEquals("runtime density dpi", EXPECTED_DENSITY_DPI, densityDpi)
        assertEquals("runtime resource density dpi", EXPECTED_DENSITY_DPI, resourceDensityDpi)
        assertEquals("runtime density", EXPECTED_DENSITY, density.toDouble(), 0.001)
        assertEquals("runtime resource density", EXPECTED_DENSITY, resourceDensity.toDouble(), 0.001)
        assertEquals("screenshot PNG pixel width", EXPECTED_DISPLAY_WIDTH_PX, shot.width)
        assertEquals("screenshot PNG pixel height", EXPECTED_DISPLAY_HEIGHT_PX, shot.height)
        assertEquals("window width dp", EXPECTED_WINDOW_WIDTH_DP, widthDp.toDouble(), 0.1)
        assertEquals("window height dp", EXPECTED_WINDOW_HEIGHT_DP, heightDp.toDouble(), 0.1)
        assertTrue("configuration width dp was $configWidthDp, expected about $configWidthExpectedDp", abs(configWidthDp - configWidthExpectedDp) <= 1.0)
        assertTrue("configuration height dp was $configHeightDp, expected about $configHeightExpectedDp", abs(configHeightDp - configHeightExpectedDp) <= 1.0)
        assertTrue("viewport did not match native 300dpi target: $evidence", windowEquivalent)
        assertEquals("header overlay gate", "PASS", headerOverlay)
        assertEquals("protagonist row gate", "PASS", protagonistRow)
        assertEquals("shelf rows / title-only / 205dp cover gate", "PASS", shelfRowsTitlesOnly)
        assertEquals("bottom gap gate", "PASS", bottomGap)
    }

    private data class ItemBounds(
        val spec: SeededHomeFixture.BookSpec,
        val cover: Rect?,
        val title: Rect?,
        val authorTextCount: Int,
    )

    @Suppress("DEPRECATION")
    private fun realDisplayMetrics(activity: MainActivity): DisplayMetrics {
        val metrics = DisplayMetrics()
        activity.windowManager.defaultDisplay.getRealMetrics(metrics)
        return metrics
    }

    private fun bestDescriptionBounds(title: String, expectedHeightDp: Double, density: Float): Rect? {
        val nodes = composeRule.onAllNodesWithContentDescription(title, useUnmergedTree = true)
            .fetchSemanticsNodes()
        return nodes.map { it.boundsInRoot }.minByOrNull {
            abs(it.height / density - expectedHeightDp)
        }
    }

    private fun inside(inner: Rect, outer: Rect): Boolean =
        inner.width > 0f && inner.height > 0f && inner.left >= outer.left - 1f &&
            inner.top >= outer.top - 1f && inner.right <= outer.right + 1f && inner.bottom <= outer.bottom + 1f

    private fun rect(bounds: Rect, density: Float): String =
        "${fmt(bounds.left / density)},${fmt(bounds.top / density)}-" +
            "${fmt(bounds.right / density)},${fmt(bounds.bottom / density)}"

    private fun fmt(value: Double): String = String.format(Locale.US, "%.2f", value)
    private fun fmt(value: Float): String = String.format(Locale.US, "%.2f", value.toDouble())

    private fun writeWindowEvidence(contents: String) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val stageDir = File(requireNotNull(context.getExternalFilesDir(null)), "qa-stage").apply { mkdirs() }
        val source = File(stageDir, "seeded-home-window.txt")
        source.writeText(contents)
        val destination = "${Qa.outDir}/${Qa.SHOTS_SUBDIR}/seeded-home-window.txt"
        Qa.shell("mkdir -p ${Qa.outDir}/${Qa.SHOTS_SUBDIR}")
        val copyOutput = Qa.shell("cp ${source.absolutePath} $destination").trim()
        val sizeOutput = Qa.shell("stat -c %s $destination").trim()
        val size = sizeOutput.toLongOrNull() ?: 0L
        check(size > 0L) {
            "Could not persist the seeded-home viewport evidence (copy=$copyOutput; stat=$sizeOutput)"
        }
    }
}

private class SeedBeforeActivityRule : TestRule {
    override fun apply(base: Statement, description: Description): Statement = object : Statement() {
        override fun evaluate() {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val restoreState = SeededHomeFixture.seed(context)
            try {
                base.evaluate()
            } finally {
                SeededHomeFixture.restore(context, restoreState)
            }
        }
    }
}
