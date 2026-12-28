package com.example.einkreader

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Rule

/**
 * Base for tests that drive the real MainActivity.
 * Rule order matters: diagnostics (order 0) is the OUTER rule so it also reports failures that
 * happen while the activity is being launched.
 */
abstract class QaTestBase {
    @get:Rule(order = 0) val diagnostics = FailureDiagnostics()
    @get:Rule(order = 1) val rule = createAndroidComposeRule<MainActivity>()

    /** App is in the foreground, a Compose root is attached, and both tab labels are composed. */
    protected fun ready() {
        Qa.awaitAppForeground()
        rule.awaitComposeRoot()
        Qa.dismissImmersiveConfirmation()
        Qa.assertForeground()
        rule.awaitText(Qa.TAB_HOME)
        rule.awaitText(Qa.IMPORT_LABEL)
    }
}
