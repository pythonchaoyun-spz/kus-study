package com.example.einkreader

import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

class MainActivity : ComponentActivity() {
    private val vm: ReaderViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        hideSystemNavBar()
        // The shelf renders in the bundled 楷體 (Wenkai) file, not a generic platform serif.
        vm.startHomeFont()
        setContent {
            EinkTheme {
                if (vm.info == null) LibraryHomeScreen(vm) else EinkReaderScreen(vm)
            }
        }
        handleViewIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleViewIntent(intent)
    }

    /** Double-tapped epub in a file manager, EinkReader chosen: import
     *  it and open it directly (already in library = open the existing
     *  copy, progress preserved). Previously intent.data was never
     *  read, so it just landed on the bookshelf without the book. */
    private fun handleViewIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_VIEW) {
            intent.data?.let { vm.openExternal(it) }
        }
    }

    /** Immersive: hide the Android system navigation/task bar; swipe from
     *  the bottom edge shows it transiently, then it hides itself again.
     *  (The app's own chapter/progress bar stays visible — that is separate.) */
    private fun hideSystemNavBar() {
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = true; isAppearanceLightNavigationBars = true
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.navigationBars())
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemNavBar()
    }

    // Hardware volume / page-turn keys. Hold-to-repeat is ignored to avoid skipping pages on slow refresh.
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (vm.isPageKey(keyCode)) {
            if (event.repeatCount == 0) vm.onHardwareKey(keyCode)
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean =
        if (vm.isPageKey(keyCode)) true else super.onKeyUp(keyCode, event)

    override fun onStop() { vm.onAppStop(); super.onStop() }
}
