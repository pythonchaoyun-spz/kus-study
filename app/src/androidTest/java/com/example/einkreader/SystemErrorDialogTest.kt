package com.example.einkreader

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Harness self-test: no activity, no UI. Pins the classifier and the foreground policy on real evidence. */
@RunWith(AndroidJUnit4::class)
class SystemErrorDialogTest {
    private val app = "com.example.einkreader"
    private val launcher = "com.google.android.apps.nexuslauncher"

    // Verbatim from the Emulator #38 logcat (11:26:51).
    private val launcherAnrFocus =
        "mCurrentFocus=Window{e8d07a9 u0 Application Not Responding: $launcher}"

    // Verbatim from the Emulator #39 failure diagnostics ("focused window" section): TWO mCurrentFocus
    // lines, the stale ANR window FIRST, the launcher activity second.
    private val ghostWindowDump = """
        mCurrentFocus=Window{250a12a u0 Application Not Responding: $launcher}
        mFocusedWindow=Window{250a12a u0 Application Not Responding: $launcher}
        mCurrentFocus=Window{d1b4e4d u0 $launcher/$launcher.NexusLauncherActivity}
        mFocusedWindow=Window{d1b4e4d u0 $launcher/$launcher.NexusLauncherActivity}
    """.trimIndent()

    // Verbatim from the same diagnostics ("resumed activity" section): the launcher was resumed.
    private val launcherResumedDump = """
        topResumedActivity=ActivityRecord{86db7b3 u0 $launcher/.NexusLauncherActivity t7}
        ResumedActivity: ActivityRecord{86db7b3 u0 $launcher/.NexusLauncherActivity t7}
        mFocusedApp=ActivityRecord{86db7b3 u0 $launcher/.NexusLauncherActivity t7}
    """.trimIndent()

    private val appResumedDump = """
        topResumedActivity=ActivityRecord{1a2b3c4 u0 $app/.MainActivity t12}
        ResumedActivity: ActivityRecord{1a2b3c4 u0 $app/.MainActivity t12}
        mFocusedApp=ActivityRecord{1a2b3c4 u0 $app/.MainActivity t12}
    """.trimIndent()

    // ---------------- classifier (Emulator #38) ----------------
    @Test fun launcherAnrDialogIsRecognisedAndIsNotTheApp() {
        val d = SystemErrorDialog.parse(launcherAnrFocus)
        assertNotNull(d)
        assertEquals(SystemErrorDialog.Kind.ANR, d!!.kind)
        assertEquals(launcher, d.process)
        assertFalse(d.isFor(app))
    }

    @Test fun ownAppAnrIsRecognisedAsOurs() {
        val d = SystemErrorDialog.parse("mFocusedWindow=Window{1a2b3c u0 Application Not Responding: $app}")
        assertTrue(d!!.isFor(app))
        assertTrue("service process of the app counts as the app", SystemErrorDialog(SystemErrorDialog.Kind.ANR, "$app:tts").isFor(app))
        assertFalse("a package that merely starts with ours is not ours",
            SystemErrorDialog(SystemErrorDialog.Kind.ANR, "${app}x").isFor(app))
    }

    @Test fun crashDialogTitleIsRecognised() {
        // Title format per AOSP AppErrorDialog; not seen in this evidence.
        val d = SystemErrorDialog.parse("mCurrentFocus=Window{9f u0 Application Error: $app}")
        assertEquals(SystemErrorDialog.Kind.CRASH, d!!.kind)
        assertTrue(d.isFor(app))
    }

    @Test fun ordinaryFocusedWindowsAreNotDialogs() {
        assertNull(SystemErrorDialog.parse("mCurrentFocus=Window{c0ffee u0 $app/$app.MainActivity}"))
        assertNull(SystemErrorDialog.parse("mCurrentFocus=null"))
    }

    // ---------------- ghost window, two mCurrentFocus lines (Emulator #39) ----------------
    @Test fun twoMCurrentFocusLines_allErrorWindowsFound_independentOfOrder() {
        val a = SystemErrorDialog.parseAll(ghostWindowDump)
        assertEquals(listOf(SystemErrorDialog(SystemErrorDialog.Kind.ANR, launcher)), a)
        val reversed = ghostWindowDump.lines().reversed().joinToString("\n")
        assertEquals("line order must not matter (first-match bug)", a, SystemErrorDialog.parseAll(reversed))
    }

    @Test fun ghost_launcherResumed_isNotForeground_andNeverDismissedOrOwn() {
        val s = ForegroundSnapshot.parse(launcherResumedDump, ghostWindowDump)
        assertEquals(setOf(launcher), s.resumedPackages)
        assertFalse(s.resumedAgrees(app))
        // The ghost has a null root: buttons are NOT reachable, no app window in the tree.
        assertEquals(ForegroundVerdict.NOT_FOREGROUND,
            ForegroundPolicy.decide(s, app, reachableDialogButtons = false, appWindowInTree = false))
    }

    @Test fun ghost_doesNotBlockWhenAppIsActuallyResumed() {
        val s = ForegroundSnapshot.parse(appResumedDump, ghostWindowDump)
        assertTrue(s.resumedAgrees(app))
        assertEquals("a registered-but-unreachable ANR window must not block",
            ForegroundVerdict.FOREGROUND,
            ForegroundPolicy.decide(s, app, reachableDialogButtons = false, appWindowInTree = true))
    }

    @Test fun appResumedButNoAccessibilityWindowYet_isNotForeground() {
        val s = ForegroundSnapshot.parse(appResumedDump, "")
        assertEquals(ForegroundVerdict.NOT_FOREGROUND,
            ForegroundPolicy.decide(s, app, reachableDialogButtons = false, appWindowInTree = false))
    }

    // ---------------- honest failures / dismissals ----------------
    @Test fun reachableForeignDialogIsDismissedEvenIfAppIsResumedBehindIt() {
        val s = ForegroundSnapshot.parse(appResumedDump, ghostWindowDump)
        assertEquals(ForegroundVerdict.DISMISS_REACHABLE_DIALOG,
            ForegroundPolicy.decide(s, app, reachableDialogButtons = true, appWindowInTree = true))
    }

    @Test fun ownDialogAlwaysFails_evenAsGhost_andIsNeverDismissed() {
        val own = "Window{77 u0 Application Not Responding: $app}"
        val s = ForegroundSnapshot.parse(appResumedDump, ghostWindowDump + "\n" + own)
        for (reachable in listOf(false, true)) {
            assertEquals(ForegroundVerdict.OWN_DIALOG,
                ForegroundPolicy.decide(s, app, reachable, appWindowInTree = true))
        }
    }

    @Test fun reachableDialogWithNoRegisteredOwnerIsNotClicked() {
        val s = ForegroundSnapshot.parse(launcherResumedDump, "mCurrentFocus=null")
        assertEquals(ForegroundVerdict.UNATTRIBUTED_DIALOG,
            ForegroundPolicy.decide(s, app, reachableDialogButtons = true, appWindowInTree = false))
    }

    @Test fun ambiguousResumedPackagesDoNotAgree() {
        val both = appResumedDump + "\n" + launcherResumedDump
        val s = ForegroundSnapshot.parse(both, "")
        assertEquals(setOf(app, launcher), s.resumedPackages)
        assertEquals(ForegroundVerdict.NOT_FOREGROUND,
            ForegroundPolicy.decide(s, app, reachableDialogButtons = false, appWindowInTree = true))
    }

    @Test fun lastResumedStyleLinesAreIgnored() {
        val s = ForegroundSnapshot.parse(
            "mLastResumedActivity: ActivityRecord{5 u0 $launcher/.X t1}\n" +
                "mResumedActivity: ActivityRecord{6 u0 $launcher/.X t1}\n$appResumedDump", "")
        assertEquals(setOf(app), s.resumedPackages)
    }
}
