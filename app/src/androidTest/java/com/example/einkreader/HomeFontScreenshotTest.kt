package com.example.einkreader

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runner.RunWith
import org.junit.runners.model.Statement

/**
 * Batch-1 follow-up, device half: proves the Compose homepage really draws with the bundled
 * Wenkai/楷體 font file — not with the batch-1 `FontFamily.Serif` fallback — on the native
 * 1860x2481 @300dpi geometry, and writes the screenshot plus a machine-readable report as evidence.
 *
 * Gates (keys in `home-wenkai-window.txt`, values `PASS` / `FAIL (…)` / `NOT_RUN (…)`):
 *  1. `gate_asset_in_apk`        the face file is inside the *installed* APK, with byte size + sha256.
 *  2. `gate_family_name_is_kai`  its name-table family string is a 楷體/Wenkai face, not a system alias.
 *  3. `gate_theme_family_applied` the family [EinkTheme] published to the UI is the loaded one.
 *  4. `gate_rendered_uses_wenkai` the on-screen date line's ink coverage matches an offscreen Wenkai
 *     render of the same string at the same size more closely than a platform-serif render.
 *  5. `gate_screenshot_native`   a 1860x2481 PNG was captured, persisted, and is not a blank frame.
 *
 * Reported as `NOT_RUN (reason)` instead of a fabricated PASS:
 *  - `limit_release_apk_digest`: this job installs a debug APK; the release artifact's packaged font
 *    is audited by the Build APK workflow (`apk-asset-manifest.txt`), not here.
 *  - `limit_eink_panel`: an emulator LCD cannot demonstrate 1-bit E Ink refresh/smear behaviour.
 *  - `gate_distinct_from_serif` / `gate_rendered_uses_wenkai`: if the loaded face and the platform
 *    serif measure or render identically on this device, the comparison carries no information.
 */
@RunWith(AndroidJUnit4::class)
class HomeFontScreenshotTest {
    private val composeRule = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val rules: TestRule = RuleChain.outerRule(FailureDiagnostics())
        .around(SeedHomeForFontRule())
        .around(composeRule)

    @Test
    fun homeRendersInWenkaiFile() {
        Qa.awaitAppForeground()
        composeRule.awaitComposeRoot()
        composeRule.awaitText(Qa.TAB_HOME)
        composeRule.awaitText(Qa.IMPORT_LABEL)
        Qa.dismissImmersiveConfirmation()
        Qa.assertForeground()

        val activity = composeRule.activity
        val app = activity.application
        val display = activity.resources.displayMetrics
        @Suppress("DEPRECATION") val sizePx = DateLineFontSize.value * display.scaledDensity

        // The face loads on Dispatchers.IO during the first frames; wait for it to settle.
        val deadline = System.currentTimeMillis() + LOAD_WAIT_MS
        while (HomeTypography.status == null && System.currentTimeMillis() < deadline) Thread.sleep(100)
        val status = HomeTypography.status
        assertNotNull("HomeTypography never reported a font status (apk=${apkSourceOf(app)})", status)

        val source = status!!.requestedSource
        val sourceLabel = when (source) {
            is EinkFonts.Source.Asset -> "asset:${source.assetPath}"
            is EinkFonts.Source.UserFile -> "userFile:${source.fileName}"
            EinkFonts.Source.PlatformFallback -> "platformFallback"
        }
        val assetListing = runCatching { app.assets.list("fonts")?.toList().orEmpty() }.getOrNull()
        val identity = HomeTypography.identify(app)
        val assetPath = HomeTypography.resolvedAssetPath(app)
        val loaded = HomeTypography.typeface

        // ---- gate 1: the font file is packaged in the installed APK
        val inApk = when {
            identity == null || source == EinkFonts.Source.PlatformFallback ->
                "NOT_RUN (no font file resolved; assets/fonts = $assetListing)"
            identity.bytes < MIN_FONT_BYTES -> "FAIL (only ${identity.bytes} bytes at $assetPath)"
            else -> "PASS"
        }

        // ---- gate 2: those bytes are a 楷體 face, verified from the file's own name table
        val nameGate = when {
            identity == null -> "NOT_RUN (font file absent in this build)"
            identity.isKai -> "PASS"
            else -> "FAIL (name table says '${identity.familyName}', not a 楷體/Wenkai face)"
        }

        // ---- gate 3: the loaded family is what the theme hands the UI text style
        val published = NativeThemeEvidence.textStyle
        val applied = when {
            published == null -> "FAIL (EinkTheme never published a text style)"
            !status.loaded -> "FAIL (loader fell back: status=$status)"
            !HomeTypography.usesLoadedFamily(HomeTypography.family) ->
                "FAIL (HomeTypography.family is not the family built from the file)"
            HomeTypography.usesLoadedFamily(published.fontFamily) -> "PASS"
            else -> "FAIL (theme published ${published.fontFamily}, not the loaded family)"
        }

        // ---- distinctness of the two candidate faces (no information => report, don't assert)
        val kaiAdvance = loaded?.let { measure(Typeface.create(it, Typeface.BOLD), PROBE_TEXT, sizePx) }
        val serifAdvance = measure(Typeface.create(Typeface.SERIF, Typeface.BOLD), PROBE_TEXT, sizePx)
        val distinctGate = when {
            kaiAdvance == null -> "NOT_RUN (no typeface loaded)"
            abs(kaiAdvance - serifAdvance) < ADVANCE_SEPARATION_PX ->
                "NOT_RUN (loaded face and platform serif advance identically here: " +
                    "wenkai=$kaiAdvance serif=$serifAdvance)"
            else -> "PASS"
        }

        // ---- gate 5 first: the screenshot is also the pixel source for gate 4
        val texts = composeRule.stableTexts()
        val shot = Qa.captureVerified("home-wenkai", listOf(Qa.TAB_HOME, DATE_PROBE), texts)
        val nativeGate = if (shot.width == NATIVE_WIDTH_PX && shot.height == NATIVE_HEIGHT_PX) "PASS"
            else "FAIL (${shot.width}x${shot.height}, expected ${NATIVE_WIDTH_PX}x${NATIVE_HEIGHT_PX})"

        // ---- gate 4: the rendered date line is Wenkai ink, not platform-serif ink
        val dateNode = composeRule.onAllNodesWithText(DATE_PROBE, substring = true, useUnmergedTree = true)
            .fetchSemanticsNodes().firstOrNull()
        var screenInk = Float.NaN
        var kaiInk = Float.NaN
        var serifInk = Float.NaN
        val rendered = when {
            loaded == null -> "NOT_RUN (no typeface loaded)"
            dateNode == null -> "NOT_RUN (date line with '$DATE_PROBE' not on screen)"
            else -> {
                val bounds = dateNode.boundsInRoot
                // SemanticsProperties.Text holds AnnotatedStrings in Compose 1.7 (see Qa.stableTexts),
                // so the string has to come out of .text, not of the element itself.
                val drawn = dateNode.config[SemanticsProperties.Text].firstOrNull()?.text.orEmpty()
                val w = bounds.width.toInt().coerceAtLeast(1)
                val h = bounds.height.toInt().coerceAtLeast(1)
                screenInk = inkRatioOfCrop(shot, bounds)
                kaiInk = inkRatioOfRender(loaded, drawn, sizePx, w, h)
                serifInk = inkRatioOfRender(Typeface.SERIF, drawn, sizePx, w, h)
                when {
                    drawn.isEmpty() -> "NOT_RUN (date line node carries no text)"
                    abs(kaiInk - serifInk) < INK_SEPARATION ->
                        "NOT_RUN (wenkai and serif renders are not separable by ink coverage: " +
                            "wenkai=$kaiInk serif=$serifInk)"
                    else -> {
                        val dKai = abs(screenInk - kaiInk)
                        val dSerif = abs(screenInk - serifInk)
                        if (dKai <= dSerif) "PASS"
                        else "FAIL (screen ink $screenInk closer to serif $serifInk than to wenkai $kaiInk)"
                    }
                }
            }
        }

        val evidence = buildString {
            appendLine("gate_asset_in_apk=$inApk")
            appendLine("gate_family_name_is_kai=$nameGate")
            appendLine("gate_theme_family_applied=$applied")
            appendLine("gate_distinct_from_serif=$distinctGate")
            appendLine("gate_rendered_uses_wenkai=$rendered")
            appendLine("gate_screenshot_native=$nativeGate")
            appendLine("limit_release_apk_digest=NOT_RUN (this job installs a debug APK; the release artifact's packaged font is audited by the Build APK workflow)")
            appendLine("limit_eink_panel=NOT_RUN (emulator LCD: 1-bit E Ink refresh behaviour cannot be demonstrated)")
            appendLine("font_source=$sourceLabel")
            appendLine("font_asset_path=${assetPath ?: "none"}")
            appendLine("font_family_name=${identity?.familyName ?: "none"}")
            appendLine("font_bytes=${identity?.bytes ?: -1L}")
            appendLine("font_sha256=${identity?.sha256 ?: "none"}")
            appendLine("font_loaded=${status.loaded}")
            appendLine("font_fallback_in_use=${status.fallbackInUse}")
            appendLine("assets_fonts_listing=$assetListing")
            appendLine("theme_family=${published?.fontFamily}")
            appendLine("loaded_family=${HomeTypography.family}")
            appendLine("advance_wenkai=$kaiAdvance")
            appendLine("advance_serif=$serifAdvance")
            appendLine("ink_screen=${fmt(screenInk)}")
            appendLine("ink_wenkai=${fmt(kaiInk)}")
            appendLine("ink_serif=${fmt(serifInk)}")
            appendLine("installed_apk=${apkSourceOf(app)}")
            appendLine("density_dpi=${display.densityDpi}")
            appendLine("density=${display.density}")
            appendLine("date_line_font_size_px=$sizePx")
            appendLine("screenshot_png_px=${shot.width}x${shot.height}")
            appendLine("screenshot_png_bytes=${shot.bytes}")
            appendLine("screenshot_png_path=${shot.devicePath}")
        }
        writeFontEvidence(evidence)
        android.util.Log.i(Qa.TAG, "HOME_FONT_EVIDENCE\n$evidence")
        println("HOME_FONT_EVIDENCE\n$evidence")

        // The four claims CI can and must establish.
        assertEquals("the Wenkai file must be packaged inside the installed APK: $inApk", "PASS", inApk)
        assertEquals("the packaged file must be a 楷體/Wenkai face: $nameGate", "PASS", nameGate)
        assertEquals("the loaded family must be the one the theme publishes: $applied", "PASS", applied)
        assertEquals("screenshot must be native 1860x2481: $nativeGate", "PASS", nativeGate)
        // Gate 4 may be inconclusive on a device whose serif matches Wenkai, but a regression fails.
        assertTrue("rendered-ink gate regressed: $rendered", !rendered.startsWith("FAIL"))
    }

    // ------------------------------------------------------------------ helpers

    private fun measure(tf: Typeface, text: String, sizePx: Float): Float =
        Paint().apply { typeface = tf; textSize = sizePx }.measureText(text)

    /** Dark-pixel fraction of [text] rendered with [tf] into a w x h box, vertically centred. */
    private fun inkRatioOfRender(tf: Typeface, text: String, sizePx: Float, w: Int, h: Int): Float {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.WHITE)
        val paint = Paint().apply {
            isAntiAlias = true
            typeface = Typeface.create(tf, Typeface.BOLD)
            textSize = sizePx
            color = Color.BLACK
        }
        val m = paint.fontMetrics
        canvas.drawText(text, 0f, h / 2f - (m.ascent + m.descent) / 2f, paint)
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        bmp.recycle()
        return darkFraction(px)
    }

    /** Same measurement, taken from the real captured screen instead of an offscreen render. */
    private fun inkRatioOfCrop(shot: Qa.Shot, bounds: Rect): Float {
        val left = bounds.left.toInt().coerceIn(0, shot.width - 1)
        val top = bounds.top.toInt().coerceIn(0, shot.height - 1)
        val right = bounds.right.toInt().coerceIn(left + 1, shot.width)
        val bottom = bounds.bottom.toInt().coerceIn(top + 1, shot.height)
        val row = right - left
        val px = IntArray(row * (bottom - top))
        var at = 0
        for (y in top until bottom) {
            System.arraycopy(shot.pixels, y * shot.width + left, px, at, row)
            at += row
        }
        return darkFraction(px)
    }

    private fun darkFraction(px: IntArray): Float {
        if (px.isEmpty()) return 0f
        var dark = 0
        for (p in px) if (Color.luminance(p) < INK_LUMINANCE_MAX) dark++
        return dark.toFloat() / px.size
    }

    private fun apkSourceOf(context: Context): String =
        runCatching { context.applicationInfo.sourceDir }.getOrNull() ?: "unknown"

    private fun fmt(value: Float): String =
        if (value.isNaN()) "unavailable" else String.format(java.util.Locale.US, "%.4f", value)

    private fun writeFontEvidence(contents: String) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val stage = File(requireNotNull(context.getExternalFilesDir(null)), "qa-stage").apply { mkdirs() }
        val source = File(stage, "home-wenkai-window.txt")
        source.writeText(contents)
        val dest = "${Qa.outDir}/${Qa.SHOTS_SUBDIR}/home-wenkai-window.txt"
        Qa.shell("mkdir -p ${Qa.outDir}/${Qa.SHOTS_SUBDIR}")
        val copy = Qa.shell("cp ${source.absolutePath} $dest").trim()
        val size = Qa.shell("stat -c %s $dest").trim().toLongOrNull() ?: 0L
        check(size > 0L) { "Could not persist the home font evidence report (cp=$copy)" }
    }

    private companion object {
        /** Unique to the home date line (・農曆干支年); no other widget prints it. */
        const val DATE_PROBE = "農曆"
        const val PROBE_TEXT = "書庫閱讀進度設定"
        const val MIN_FONT_BYTES = 1_000_000L
        const val LOAD_WAIT_MS = 25_000L
        const val NATIVE_WIDTH_PX = 1860
        const val NATIVE_HEIGHT_PX = 2481
        const val INK_LUMINANCE_MAX = 0.5f
        /** Below this dark-fraction gap the two faces cannot be told apart by this metric. */
        const val INK_SEPARATION = 0.002f
        /** Below this advance gap the two faces cannot be told apart by measurement. */
        const val ADVANCE_SEPARATION_PX = 1f
    }
}

private class SeedHomeForFontRule : TestRule {
    override fun apply(base: Statement, description: Description): Statement = object : Statement() {
        override fun evaluate() {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val restore = SeededHomeFixture.seed(context)
            try {
                base.evaluate()
            } finally {
                SeededHomeFixture.restore(context, restore)
            }
        }
    }
}
