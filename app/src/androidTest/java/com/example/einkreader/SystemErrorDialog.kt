package com.example.einkreader

/**
 * A system error dialog (ANR / crash) window as WindowManager names it in `dumpsys window`
 * (`Window{<hash> u0 Application Not Responding: <process>}`).
 *
 * Pure Kotlin on purpose: parsing and the foreground decision are unit-tested in
 * [SystemErrorDialogTest] against lines captured verbatim in the Emulator #38 / #39 evidence.
 */
data class SystemErrorDialog(val kind: Kind, val process: String) {

    enum class Kind(val windowTitlePrefix: String) {
        ANR("Application Not Responding"),
        CRASH("Application Error"),
    }

    /** True when the dialog is about [targetPackage] itself (also its `pkg:service` processes). */
    fun isFor(targetPackage: String): Boolean =
        process == targetPackage || process.startsWith("$targetPackage:")

    companion object {
        private val ERROR_WINDOW = Regex(
            """Window\{[0-9a-fA-F]+ u\d+ (${Kind.values().joinToString("|") { Regex.escape(it.windowTitlePrefix) }}): ([^\s}]+)\}"""
        )

        private fun fromMatch(m: MatchResult) = SystemErrorDialog(
            Kind.values().first { it.windowTitlePrefix == m.groupValues[1] }, m.groupValues[2])

        /** Parses one line; null when it does not name an error-dialog window. */
        fun parse(line: String): SystemErrorDialog? = ERROR_WINDOW.find(line)?.let(::fromMatch)

        /**
         * Every distinct error-dialog window named ANYWHERE in [dump], in order of first appearance.
         * Deliberately independent of line order and of which `mCurrentFocus` line comes first: the
         * Emulator #39 dump has two `mCurrentFocus` lines (stale ANR window first, launcher second).
         */
        fun parseAll(dump: String): List<SystemErrorDialog> =
            ERROR_WINDOW.findAll(dump).map(::fromMatch).distinct().toList()
    }
}

/** What the device says about who is in front, parsed from two dumpsys outputs. */
data class ForegroundSnapshot(
    /** Packages of every top-resumed activity line (`topResumedActivity=` / `ResumedActivity:`). */
    val resumedPackages: Set<String>,
    /** Every error-dialog window registered with WindowManager, including stale (ghost) ones. */
    val errorWindows: List<SystemErrorDialog>,
) {
    /** The resumed activity is the app and nothing else. Several packages = ambiguous = not agreeing. */
    fun resumedAgrees(targetPackage: String): Boolean = resumedPackages == setOf(targetPackage)

    fun ownErrorWindows(targetPackage: String): List<SystemErrorDialog> =
        errorWindows.filter { it.isFor(targetPackage) }

    companion object {
        // `(?<![A-Za-z])` keeps `mResumedActivity:` / `mLastResumedActivity:` out: only the two forms
        // seen in the Emulator #39 diagnostics count.
        private val RESUMED = Regex(
            """(?<![A-Za-z])(?:topResumedActivity=|ResumedActivity:\s*)ActivityRecord\{[0-9a-fA-F]+ u\d+ ([\w.]+)/"""
        )

        fun parse(activityDump: String, windowDump: String) = ForegroundSnapshot(
            resumedPackages = RESUMED.findAll(activityDump).map { it.groupValues[1] }.toSet(),
            errorWindows = SystemErrorDialog.parseAll(windowDump),
        )
    }
}

enum class ForegroundVerdict {
    /** The app owns the foreground and no dialog is in the way. */
    FOREGROUND,
    /** An error dialog of the app itself exists: the app failed. Never dismissed. */
    OWN_DIALOG,
    /** A dialog's buttons are reachable but no registered window can be attributed: refuse to click. */
    UNATTRIBUTED_DIALOG,
    /** A dialog of another app is reachable (its buttons are on screen): dismiss it. */
    DISMISS_REACHABLE_DIALOG,
    /** Not foreground. Registered-but-unreachable error windows (ghosts) do not change this. */
    NOT_FOREGROUND,
}

object ForegroundPolicy {
    /**
     * @param reachableDialogButtons an `android:id/aerr_*` button is actually in the accessibility tree
     *        (a ghost window has a null root: not reachable, not focused, not active; Emulator #39).
     * @param appWindowInTree an accessibility window of the app is present.
     *
     * Order matters: our own dialog is checked first and is never dismissed; a registered-but-unreachable
     * error window is NOT blocking; the dumpsys focus lines are never used to decide who is in front.
     */
    fun decide(
        s: ForegroundSnapshot, targetPackage: String,
        reachableDialogButtons: Boolean, appWindowInTree: Boolean,
    ): ForegroundVerdict = when {
        s.ownErrorWindows(targetPackage).isNotEmpty() -> ForegroundVerdict.OWN_DIALOG
        reachableDialogButtons && s.errorWindows.isEmpty() -> ForegroundVerdict.UNATTRIBUTED_DIALOG
        reachableDialogButtons -> ForegroundVerdict.DISMISS_REACHABLE_DIALOG
        s.resumedAgrees(targetPackage) && appWindowInTree -> ForegroundVerdict.FOREGROUND
        else -> ForegroundVerdict.NOT_FOREGROUND
    }
}
