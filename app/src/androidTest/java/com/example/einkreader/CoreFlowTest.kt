package com.example.einkreader

import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/**
 * Real-UI smoke tests against the launched MainActivity.
 * NOTE: assertions use org.junit.Assert. Kotlin's assert() is compiled to a check that is DISABLED
 * on Android (no -ea), so the previous `assert(...)` lines verified nothing.
 */
@RunWith(AndroidJUnit4::class)
class CoreFlowTest : QaTestBase() {

    @Test
    fun homeStatsVisible() {
        ready()
        val texts = rule.stableTexts()
        assertTrue("home tab label '${Qa.TAB_HOME}' missing from $texts", Qa.TAB_HOME in texts)
        assertTrue("library tab label '${Qa.IMPORT_LABEL}' missing from $texts", Qa.IMPORT_LABEL in texts)
        Qa.assertOnScreen(Qa.TAB_HOME)
        Qa.assertOnScreen(Qa.IMPORT_LABEL)
    }


    @Test
    fun monsterEpubGenerated() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val f = MonsterEpub.create(File(ctx.cacheDir, "monster.epub"))
        assertTrue("monster epub is empty", f.length() > 0)
        ZipFile(f).use { z ->
            val first = z.entries().nextElement()
            assertEquals("mimetype must be the first zip entry", "mimetype", first.name)
            assertEquals("mimetype must be stored, not deflated", ZipEntry.STORED, first.method)
            assertNotNull("c1.xhtml missing", z.getEntry("OEBPS/c1.xhtml"))
            assertNotNull("cover.png missing", z.getEntry("OEBPS/cover.png"))
            val html = z.getInputStream(z.getEntry("OEBPS/c1.xhtml")).readBytes().decodeToString()
            // Simplified/Traditional pairs that differ (两个 vs 兩個 style): assert the traditional forms.
            assertTrue("兩個小傢伙 missing", html.contains("兩個小傢伙"))
            assertTrue("郭靖道 missing", html.contains("郭靖道"))
            assertTrue("黃蓉道 missing", html.contains("黃蓉道"))
            assertFalse("simplified 两个 leaked into the traditional fixture", html.contains("两个"))
        }
    }
}
