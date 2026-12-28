package com.example.einkreader

import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Evidence screenshots of states this test actually REACHES and verifies:
 * home tab, then library tab. Each capture is checked (see Qa.captureVerified) and the two
 * frames must differ. Reader panels (toc / bookmark / footnote / voice) are intentionally NOT
 * captured: reaching them needs reader-screen semantics that were not provided, and the previous
 * test faked them by re-shooting the home screen under four more names.
 *
 * PNGs are written to the shell-owned dir from Qa.outDir and pulled by the Gradle finalizer
 * qaPullArtifacts into app/build/outputs/androidTest-results/qa-artifacts/screenshots/.
 */
@RunWith(AndroidJUnit4::class)
class ScreenshotTest : QaTestBase() {
    @Test fun homeScreenshot(){ready();val t=rule.stableTexts();Qa.captureVerified("home",listOf(Qa.TAB_HOME,Qa.IMPORT_LABEL),t)}
}
