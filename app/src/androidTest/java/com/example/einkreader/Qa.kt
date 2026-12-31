package com.example.einkreader

import android.graphics.BitmapFactory
import android.content.Intent
import android.graphics.Color
import android.os.SystemClock
import android.util.Log
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import org.junit.Assert.assertTrue
import org.junit.AssumptionViolatedException
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Collections

/**
 * Shared emulator-QA support: readiness waits, verified screenshots, failure diagnostics.
 *
 * Why this exists (see CHANGES.md): the earlier tests queried the Compose tree immediately,
 * asserted with Kotlin `assert()` (a no-op on ART), and "screenshots" were five captures of the
 * same screen written to a directory that Gradle deletes with the app.
 */
object Qa {
    const val TAG = "EinkQA"

    /** Instrumentation argument set in app/build.gradle.kts (single source of truth for the path). */
    const val ARG_OUT_DIR = "qaOutDir"
    const val SHOTS_SUBDIR = "screenshots"
    const val FAILURES_SUBDIR = "failures"
    private const val STAGE_DIR_NAME = "qa-stage"

    // UI strings the tests rely on. UNVERIFIED against LibraryScreen (its source was not provided);
    // they are copied from the pre-existing tests. Change them here only.
    const val TAB_HOME = "首頁"
    const val IMPORT_LABEL = "匯入 EPUB"

    // Cold start of a debug build on a GitHub-hosted x86_64 emulator can take well over 10 s.
    const val UI_READY_TIMEOUT_MS = 30_000L
    // After the app is up, a single text / state change must show within this window.
    const val TEXT_WAIT_TIMEOUT_MS = 15_000L
    // Two identical snapshots this far apart = the UI has stopped changing.
    const val TEXT_STABLE_INTERVAL_MS = 500L
    // A real full-screen PNG is tens of KB; anything below this is empty/truncated.
    const val MIN_PNG_BYTES = 2_000L
    // Relative luminance spread (0..1) a real UI frame must have; a uniform black/white frame has 0.
    const val MIN_LUMA_RANGE = 0.12f
    // Sample every Nth pixel for the luminance check (full frames are ~2.6 M pixels).
    const val LUMA_SAMPLE_STRIDE = 7
    // Two different app states can never be pixel-identical frames.
    const val MIN_STATE_DIFF_PIXELS = 1
    const val DIAG_MAX_CHARS = 6_000
    const val DIAG_MAX_LINES = 12
    // Lines of logcat scanned for ANR / crash evidence in failure diagnostics.
    const val DIAG_LOGCAT_TAIL_LINES = 3_000

    // --- foreground wait vs. system error dialogs of OTHER apps (see awaitAppForeground) ---
    const val FOREGROUND_POLL_MS = 250L
    // More REAL dismissals than this in one wait = the environment is broken. Emulator #39 needed 3
    // (launcher ANR re-appeared); tune only with evidence.
    const val MAX_DIALOG_DISMISSALS = 4
    // After a click the dialog window needs time to go away; Emulator #39 logcat: 0.5-1.1 s.
    const val DIALOG_SETTLE_MS = 1_500L
    // Re-raise our task at most this often while it is not in front (until the wait deadline).
    const val RAISE_INTERVAL_MS = 3_000L
    // Button ids of the AOSP ANR/crash dialog: VERIFIED on the CI image (Emulator #39 logcat).
    private const val RES_PKG_ANDROID = "android"
    private const val RES_WAIT = "aerr_wait"
    private const val RES_CLOSE = "aerr_close"
    // Labels used only in the dismissal record.
    private const val LABEL_WAIT = "Wait"
    private const val LABEL_CLOSE = "Close app"

    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    val device: UiDevice get() = UiDevice.getInstance(instrumentation)
    val targetPackage: String get() = instrumentation.targetContext.packageName

    val outDir: String
        get() = requireNotNull(InstrumentationRegistry.getArguments().getString(ARG_OUT_DIR)) {
            "instrumentation argument '$ARG_OUT_DIR' missing: run via Gradle (app/build.gradle.kts " +
                "defaultConfig.testInstrumentationRunnerArguments sets it)"
        }

    fun shell(cmd: String): String = device.executeShellCommand(cmd)

    fun safe(name: String): String = name.replace(Regex("[^A-Za-z0-9_.-]"), "_")

    // ------------------------------------------------------------------ screenshots
    class Shot(
        val name: String, val devicePath: String, val bytes: Long,
        val width: Int, val height: Int, val pixels: IntArray,
    )

    private fun stageDir(): File {
        val base = requireNotNull(instrumentation.targetContext.getExternalFilesDir(null)) {
            "external files dir unavailable"
        }
        return File(base, STAGE_DIR_NAME).apply { mkdirs() }
    }

    /** Copy an app-side file to the shell-owned output dir (survives the app being uninstalled). */
    private fun persist(local: File, subdir: String, fileName: String): Pair<String, Long> {
        val dir = "$outDir/$subdir"
        shell("mkdir -p $dir")
        val dest = "$dir/$fileName"
        shell("cp ${local.absolutePath} $dest")
        val size = shell("stat -c %s $dest").trim().toLongOrNull() ?: -1L
        return dest to size
    }

    private fun captureRaw(subdir: String, name: String): Shot {
        val local = File(stageDir(), "${safe(name)}.png")
        check(device.takeScreenshot(local)) { "UiDevice.takeScreenshot failed for '$name'" }
        val bmp = BitmapFactory.decodeFile(local.absolutePath)
            ?: error("screenshot '$name' is not a decodable PNG")
        val w = bmp.width
        val h = bmp.height
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        bmp.recycle()
        val (dest, size) = persist(local, subdir, "${safe(name)}.png")
        return Shot(name, dest, size, w, h, px)
    }

    fun lumaRange(s: Shot): Float {
        var lo = 1f
        var hi = 0f
        var i = 0
        while (i < s.pixels.size) {
            val l = Color.luminance(s.pixels[i])
            if (l < lo) lo = l
            if (l > hi) hi = l
            i += LUMA_SAMPLE_STRIDE
        }
        return hi - lo
    }

    fun diffPixels(a: Shot, b: Shot): Int {
        if (a.width != b.width || a.height != b.height) return Int.MAX_VALUE
        var n = 0
        for (i in a.pixels.indices) if (a.pixels[i] != b.pixels[i]) n++
        return n
    }

    /** A label that is really on screen in the accessibility tree (not only in the Compose tree). */
    fun assertOnScreen(label: String) {
        val ok = device.wait(Until.hasObject(By.textContains(label)), TEXT_WAIT_TIMEOUT_MS)
        assertTrue("'$label' is not visible on screen (foreground=${device.currentPackageName})", ok == true)
    }

    /** Dismiss Android's first-use immersive-mode confirmation before checking visible app text. */
    fun dismissImmersiveConfirmation(): Boolean {
        val button = device.findObject(By.text("Got it"))
        val wasVisible = button != null
        if (button != null) {
            button.click()
            device.waitForIdle()
        }
        val stillVisible = device.hasObject(By.text("Got it"))
        assertTrue("Android fullscreen confirmation remains visible (foreground=${device.currentPackageName})",
            !stillVisible)
        if (wasVisible) Log.i(TAG, "dismissed Android first-use immersive confirmation")
        return wasVisible
    }

    /**
     * Capture the real screen and refuse anything that is not evidence: the app must be in the
     * foreground, every label in [mustShow] visible on screen, the PNG decodable, persisted on the
     * device with a plausible size, and not a uniform frame. A sidecar .txt records the Compose
     * texts at capture time so a reviewer can match PNG <-> state.
     */
    fun captureVerified(name: String, mustShow: List<String>, composeTexts: Set<String>): Shot {
        instrumentation.waitForIdleSync()
        device.waitForIdle()
        assertForeground()
        mustShow.forEach { assertOnScreen(it) }
        val shot = captureRaw(SHOTS_SUBDIR, name)
        assertTrue("screenshot '$name' not persisted (size=${shot.bytes}) at ${shot.devicePath}",
            shot.bytes >= MIN_PNG_BYTES)
        val range = lumaRange(shot)
        assertTrue("screenshot '$name' is a uniform frame (luma range $range < $MIN_LUMA_RANGE)",
            range >= MIN_LUMA_RANGE)
        val side = File(stageDir(), "${safe(name)}.txt")
        side.writeText(
            "state=$name\nforeground=${device.currentPackageName}\nresumed=${snapshot().resumedPackages}\nmustShow=$mustShow\n" +
                "systemDialogsDismissed=${dismissedSummary().replace("\n", "; ")}\n" +
                "composeTexts=\n" + composeTexts.sorted().joinToString("\n") + "\n"
        )
        persist(side, SHOTS_SUBDIR, "${safe(name)}.txt")
        return shot
    }

    fun assertDistinctFrames(a: Shot, b: Shot) {
        val d = diffPixels(a, b)
        assertTrue("'${a.name}' and '${b.name}' are the same frame ($d differing pixels): " +
            "the state change did not render", d >= MIN_STATE_DIFF_PIXELS)
    }

    // ------------------------------------------------------------------ readiness
    /**
     * A system error dialog the harness dismissed (never hidden: reported in diagnostics).
     * [registeredWindows] = every error window WindowManager listed at click time; the click itself
     * cannot tell which one it hit, so no single owner is claimed (Emulator #39: three clicks, and the
     * windows disposed afterwards were `system`, the launcher, and `system` again).
     */
    class Dismissed(val atMs: Long, val registeredWindows: List<SystemErrorDialog>, val button: String)

    private val dismissed: MutableList<Dismissed> = Collections.synchronizedList(mutableListOf())

    /** Human-readable record of every dialog dismissed in this process; "none" when nothing was. */
    fun dismissedSummary(): String = synchronized(dismissed) {
        if (dismissed.isEmpty()) "none"
        else dismissed.joinToString("\n") {
            "'${it.button}' at uptime ${it.atMs} ms; registered error windows: " +
                it.registeredWindows.joinToString { w -> "${w.kind} ${w.process}" }
        }
    }

    /** One look at the device: resumed activities (`dumpsys activity`) + error windows (`dumpsys window`). */
    fun snapshot(): ForegroundSnapshot =
        ForegroundSnapshot.parse(shell("dumpsys activity activities"), shell("dumpsys window"))

    private class Look(val snapshot: ForegroundSnapshot, val wait: UiObject2?, val close: UiObject2?, val verdict: ForegroundVerdict)

    /**
     * Foreground verdict. "Reachable" = a dialog button is really in the accessibility tree; a ghost
     * window (Emulator #39: focused=false, active=false, null root, absent from the PNG) has none.
     */
    private fun look(): Look {
        val s = snapshot()
        val wait = device.findObject(By.res(RES_PKG_ANDROID, RES_WAIT))
        val close = device.findObject(By.res(RES_PKG_ANDROID, RES_CLOSE))
        val appWindow = device.hasObject(By.pkg(targetPackage).depth(0))
        return Look(s, wait, close, ForegroundPolicy.decide(s, targetPackage, wait != null || close != null, appWindow))
    }

    /** Fails unless the app owns the foreground right now (no waiting, no raising). Used before screenshots. */
    fun assertForeground() {
        val l = look()
        assertTrue("app is not in the foreground: verdict=${l.verdict}; resumed=${l.snapshot.resumedPackages}; " +
            "registered error windows=${l.snapshot.errorWindows}", l.verdict == ForegroundVerdict.FOREGROUND)
    }

    /**
     * Click a REACHABLE dialog of another app (own-app dialogs never get here). First click of a wait:
     * "Wait" (no side effects); later clicks: "Close app", because the launcher ANR re-appears.
     */
    private fun dismiss(l: Look, firstClick: Boolean) {
        val useWait = firstClick && l.wait != null
        val button = (if (useWait) l.wait else (l.close ?: l.wait)) ?: return
        val label = if (button === l.wait) LABEL_WAIT else LABEL_CLOSE
        button.click()
        dismissed.add(Dismissed(SystemClock.uptimeMillis(), l.snapshot.errorWindows, label))
        Log.w(TAG, "dismissed system dialog of another app via '$label'; registered: ${l.snapshot.errorWindows}")
        device.waitForIdle()
        SystemClock.sleep(DIALOG_SETTLE_MS)
    }

    /**
     * Put our task back on top. Two independent mechanisms, alternated (both UNVERIFIED on this image):
     * an in-process startActivity, and `am start` as shell (exempt from background-launch limits).
     */
    private fun bringTargetToFront(attempt: Int) {
        val ctx = instrumentation.targetContext
        runCatching {
            if (attempt % 2 == 0) {
                ctx.startActivity(
                    Intent(ctx, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                )
            } else {
                shell("am start --activity-reorder-to-front -n $targetPackage/${MainActivity::class.java.name}")
            }
        }.onFailure { Log.w(TAG, "bringTargetToFront($attempt) failed: $it") }
    }

    /**
     * Waits until the app under test OWNS the foreground: the resumed activity is the app (never the
     * first `mCurrentFocus` line), the app has an accessibility window, and no dialog is reachable.
     *
     *  - A REACHABLE dialog of another app is dismissed and recorded (never ignored).
     *  - A registered-but-unreachable error window (ghost) is non-blocking: ignored for the decision,
     *    listed in the failure message.
     *  - While the app is not in front our task is re-raised every [RAISE_INTERVAL_MS], until the deadline.
     * It FAILS, with the existing diagnostics rule, when: any error dialog of the app itself exists (never
     * dismissed); a dialog is reachable but unattributable; real dismissals exceed [MAX_DIALOG_DISMISSALS];
     * or the app is still not foreground after [UI_READY_TIMEOUT_MS]. `captureVerified` is unchanged
     * in strictness: it re-checks the same verdict before any screenshot.
     */
    fun awaitAppForeground() {
        val start = SystemClock.uptimeMillis()
        val deadline = start + UI_READY_TIMEOUT_MS
        var dismissedHere = 0
        var raised = 0
        // Do not leave the launcher in front while its ANR dialog is recurring; later raises remain bounded.
        var nextRaiseAt = start
        var last: Look? = null
        while (true) {
            val l = look()
            last = l
            when (l.verdict) {
                ForegroundVerdict.FOREGROUND -> return
                ForegroundVerdict.OWN_DIALOG -> throw AssertionError(
                    "an error dialog of the app itself is registered: ${l.snapshot.ownErrorWindows(targetPackage)}; " +
                        "not dismissed: this is the app failing, not the environment")
                ForegroundVerdict.UNATTRIBUTED_DIALOG -> throw AssertionError(
                    "a system error dialog is reachable but WindowManager lists no error window for it; " +
                        "refusing to click an unattributed dialog (it could be the app's own)")
                ForegroundVerdict.DISMISS_REACHABLE_DIALOG -> {
                    if (dismissedHere >= MAX_DIALOG_DISMISSALS) throw AssertionError(
                        "more than $MAX_DIALOG_DISMISSALS reachable system dialogs of other apps; " +
                            "dismissed so far:\n${dismissedSummary()}")
                    dismiss(l, firstClick = dismissedHere == 0)
                    dismissedHere++
                    nextRaiseAt = SystemClock.uptimeMillis() // "Close app" can restart the launcher on top of us
                    continue
                }
                ForegroundVerdict.NOT_FOREGROUND -> {
                    val now = SystemClock.uptimeMillis()
                    if (now >= nextRaiseAt) {
                        bringTargetToFront(raised++)
                        nextRaiseAt = now + RAISE_INTERVAL_MS
                    }
                }
            }
            if (SystemClock.uptimeMillis() >= deadline) break
            SystemClock.sleep(FOREGROUND_POLL_MS)
        }
        val s = last?.snapshot
        throw AssertionError("$targetPackage never reached the foreground within ${UI_READY_TIMEOUT_MS} ms; " +
            "resumed activity packages=${s?.resumedPackages}; registered error windows (ghosts are " +
            "non-blocking)=${s?.errorWindows}; last verdict=${last?.verdict}; times raised to front: $raised; " +
            "system dialogs dismissed: ${dismissedSummary()}")
    }

    // ------------------------------------------------------------------ diagnostics
    private fun keepLines(text: String, vararg needles: String): String =
        text.lineSequence().filter { l -> needles.any { l.contains(it) } }
            .map { it.trim() }.take(DIAG_MAX_LINES).joinToString("\n")

    /** Newest matching lines (the old ones are usually boot noise). */
    private fun keepLastLines(text: String, vararg needles: String): String =
        text.lineSequence().filter { l -> needles.any { l.contains(it) } }
            .map { it.trim() }.toList().takeLast(DIAG_MAX_LINES).joinToString("\n")

    fun collectDiagnostics(d: Description): String {
        val sb = StringBuilder()
        fun section(title: String, body: () -> String) {
            sb.append("## ").append(title).append('\n')
            sb.append(runCatching(body).getOrElse { "(failed: $it)" }).append("\n\n")
        }
        section("foreground package") { device.currentPackageName.toString() }
        section("resumed activity") {
            keepLines(shell("dumpsys activity activities"), "ResumedActivity", "mFocusedApp")
        }
        section("focused window") { keepLines(shell("dumpsys window"), "mCurrentFocus", "mFocusedWindow") }
        section("accessibility window hierarchy (truncated)") {
            val os = ByteArrayOutputStream()
            device.dumpWindowHierarchy(os)
            os.toString("UTF-8").take(DIAG_MAX_CHARS)
        }
        section("system error dialogs dismissed by the harness") { dismissedSummary() }
        section("foreground snapshot now") {
            val sn = snapshot()
            "resumed activity packages=${sn.resumedPackages}\nregistered error windows=${sn.errorWindows}"
        }
        section("dialog buttons reachable now") {
            "aerr_wait=${device.findObject(By.res(RES_PKG_ANDROID, RES_WAIT)) != null} " +
                "aerr_close=${device.findObject(By.res(RES_PKG_ANDROID, RES_CLOSE)) != null}"
        }
        section("target process") { shell("pidof $targetPackage").trim().ifEmpty { "not running" } }
        section("recent ANR / crash lines in logcat") {
            keepLastLines(shell("logcat -d -t $DIAG_LOGCAT_TAIL_LINES"),
                "ANR in", "FATAL EXCEPTION", "Process: $targetPackage", "Application Not Responding")
        }
        section("failure screenshot") {
            val s = captureRaw(FAILURES_SUBDIR, safe(d.displayName))
            "${s.devicePath} (${s.bytes} bytes)"
        }
        return sb.toString()
    }
}

/** Wraps any failure with device diagnostics so the JUnit XML itself explains *why* the UI was not there. */
class FailureDiagnostics : TestRule {
    override fun apply(base: Statement, description: Description): Statement = object : Statement() {
        override fun evaluate() {
            try {
                base.evaluate()
            } catch (e: AssumptionViolatedException) {
                throw e
            } catch (t: Throwable) {
                val diag = runCatching { Qa.collectDiagnostics(description) }
                    .getOrElse { "diagnostics failed: $it" }
                Log.e(Qa.TAG, "FAILED ${description.displayName}\n$diag", t)
                throw AssertionError(
                    "${t.javaClass.simpleName}: ${t.message}\n--- EinkQA diagnostics ---\n$diag", t
                )
            }
        }
    }
}

// ---------------------------------------------------------------------- Compose helpers
fun ComposeTestRule.composeRootPresent(): Boolean = try {
    onAllNodes(isRoot()).fetchSemanticsNodes(atLeastOneRootRequired = true).isNotEmpty()
} catch (e: IllegalStateException) {
    false // "No compose hierarchies found": keep polling until the timeout, then fail with diagnostics
}

fun ComposeTestRule.awaitComposeRoot(timeoutMs: Long = Qa.UI_READY_TIMEOUT_MS) =
    waitUntil(timeoutMs) { composeRootPresent() }

fun ComposeTestRule.awaitText(text: String, timeoutMs: Long = Qa.TEXT_WAIT_TIMEOUT_MS) =
    waitUntil(timeoutMs) { onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }

fun ComposeTestRule.visibleTexts(): Set<String> =
    onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text))
        .fetchSemanticsNodes()
        .flatMap { node -> node.config[SemanticsProperties.Text].map { it.text } }
        .toSet()

/** Snapshot of the on-screen texts once they stop changing (async loads settled). */
fun ComposeTestRule.stableTexts(): Set<String> {
    val deadline = System.currentTimeMillis() + Qa.TEXT_WAIT_TIMEOUT_MS
    var prev = visibleTexts()
    while (System.currentTimeMillis() < deadline) {
        Thread.sleep(Qa.TEXT_STABLE_INTERVAL_MS)
        waitForIdle()
        val cur = visibleTexts()
        if (cur == prev) return cur
        prev = cur
    }
    throw AssertionError("UI texts never stabilised within ${Qa.TEXT_WAIT_TIMEOUT_MS} ms: $prev")
}

/** The clickable node labelled [label]; falls back to the first text match if nothing is clickable. */
fun ComposeTestRule.tab(label: String): SemanticsNodeInteraction {
    val clickable = onAllNodes(hasText(label).and(hasClickAction()))
    return when (val n = clickable.fetchSemanticsNodes().size) {
        1 -> clickable[0]
        0 -> onAllNodes(hasText(label))[0]
        else -> throw AssertionError("expected one clickable '$label' node but found $n")
    }
}
