package com.example.einkreader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch-1 follow-up (2026-12-31), pure half: the shelf must render in the real Wenkai/楷體 file, so
 * the resolution order and the identity check live in [EinkFonts] and are locked here on a plain JVM.
 * The on-device proof that the composed homepage actually drew with that face is
 * `HomeFontScreenshotTest` (instrumented).
 */
class HomeFontTest {

    // ---------------- resolution order ----------------

    @Test fun bundledKaiAssetIsChosenWhenPresent() {
        val source = EinkFonts.resolveKaiSource(
            userKaiFontFile = null,
            assetListing = listOf(".gitkeep", "NotoSerifCJKtc-Regular.otf", "TW-Kai-98_1.ttf"),
        )
        assertEquals(EinkFonts.Source.Asset("fonts/TW-Kai-98_1.ttf"), source)
    }

    /** The reader accepts either file name (build-apk writes TW-Kai-98_1.ttf, README mentions TW-Kai.ttf). */
    @Test fun kaiAssetAliasAlsoResolves() {
        assertEquals(
            EinkFonts.Source.Asset("fonts/TW-Kai.ttf"),
            EinkFonts.resolveKaiSource(null, listOf(".gitkeep", "TW-Kai.ttf")),
        )
    }

    /** An imported 楷體 is the reader's own override and must win over the bundled asset. */
    @Test fun importedKaiFileBeatsBundledAsset() {
        assertEquals(
            EinkFonts.Source.UserFile("kai_我的文楷.ttf"),
            EinkFonts.resolveKaiSource("kai_我的文楷.ttf", listOf("TW-Kai-98_1.ttf")),
        )
    }

    @Test fun blankImportedNameIsIgnoredNotTreatedAsAFile() {
        assertEquals(
            EinkFonts.Source.Asset("fonts/TW-Kai-98_1.ttf"),
            EinkFonts.resolveKaiSource("   ", listOf("TW-Kai-98_1.ttf")),
        )
        assertEquals(EinkFonts.Source.PlatformFallback, EinkFonts.resolveKaiSource("   ", emptyList()))
    }

    /** A checkout without the CI fetch step has only .gitkeep: honest fallback, no fake success. */
    @Test fun missingAssetFallsBackInsteadOfClaimingKai() {
        val source = EinkFonts.resolveKaiSource(null, listOf(".gitkeep", "NotoSerifCJKtc-Regular.otf"))
        assertEquals(EinkFonts.Source.PlatformFallback, source)
        // ...and the serif must not be mistaken for the 楷體 slot.
        assertFalse(EinkFonts.looksLikeKai("Noto Serif CJK TC"))
    }

    // ---------------- identity check ----------------

    @Test fun kaiNameMatcherAcceptsTheRealFaceNames() {
        // Real name-table id 1 strings, including versioned and suffixed ones: the matcher must be
        // a substring test, because Regex.matches would reject every one of these except "TW-Kai".
        for (name in listOf(
            "TW-Kai", "TW-Kai-98_1", "TW-Kai-98_1 (TrueType)", "全字庫正楷體",
            "全字庫正楷體 (TrueType)", "LXGW WenKai", "霞鶩文楷", "KaiTi", "楷体_GB2312",
        )) {
            assertTrue("'$name' should count as a 楷體 face", EinkFonts.looksLikeKai(name))
        }
    }

    @Test fun kaiNameMatcherRejectsOtherFamilies() {
        for (name in listOf("serif", "SansSerif", "Noto Serif CJK TC", "思源宋體", "TW-Sung", null)) {
            assertFalse("'$name' is not a 楷體 face", EinkFonts.looksLikeKai(name))
        }
    }

    /**
     * The whole point of the follow-up: the native UI and the reader WebView must load the *same*
     * file, or 首頁 and 內文 drift apart again. Pinned against the WebView's own asset list.
     */
    @Test fun nativeAndWebviewUseTheSameKaiFiles() {
        val nativeBasenames = EinkFonts.KAI_ASSET_PATHS.map { it.substringAfterLast('/') }
        assertEquals(ReaderHtml.KAI_ASSETS, nativeBasenames)
        assertTrue("paths must be asset-relative, not absolute",
            EinkFonts.KAI_ASSET_PATHS.all { it.startsWith("fonts/") && !it.startsWith("/") })
    }

    // ---------------- font name table parsing ----------------

    /**
     * Parsing must be total and must never validate garbage as our face: the loader relies on
     * [EinkFonts.looksLikeKai] to reject anything that is not a 楷體 name table.
     */
    @Test fun fontNameParsingNeverAcceptsGarbageAsKai() {
        val candidates = listOf(
            ByteArray(0),
            "not a font file at all".toByteArray(),
            ByteArray(4096) { (it % 251).toByte() },
            ByteArray(65536) { (it % 7).toByte() },
        )
        for (bytes in candidates) {
            val name = FontName.family(bytes) // must not throw
            assertFalse("garbage bytes reported 楷體 name '$name'", EinkFonts.looksLikeKai(name))
        }
    }
}
