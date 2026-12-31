package com.example.einkreader

/**
 * Pure rules for the native (Compose) UI typeface: deliberately free of Compose and Android
 * classes, so the resolution order and the "is this really a 楷體 face" test run on a plain JVM
 * (see HomeFontTest). The byte -> Typeface -> FontFamily work lives in [HomeTypography], which
 * also owns the platform fallback family.
 *
 * ## Why this exists
 * Batch 1 set the shelf to [FontFamily.Serif] because no font file is committed (the CJK faces are
 * CI-fetched and gitignored). That is still only a *fallback*: `Serif` maps to whatever the device
 * registers as its serif family, so Ku's homepage could not show the 楷體 she reads books in. The
 * follow-up requirement is to load the real Wenkai/楷體 file into Compose, so the resolution below
 * names the actual asset the reader already uses and only falls back when that file is genuinely
 * absent from the APK (see [HomeTypography.load]).
 *
 * "Wenkai" here = the repo's 楷體 slot, 全字庫正楷體 (`TW-Kai-98_1.ttf`), the same file the reader
 * declares as `@font-face 'TW-Kai'` for 引文／圖說. Loading the *same* file natively is the point:
 * shelf and page stop looking like two different typefaces.
 */
object EinkFonts {

    /** Asset paths probed for the native 楷體 face, in order. Mirrors [ReaderHtml.KAI_ASSETS]. */
    val KAI_ASSET_PATHS: List<String> = listOf("fonts/TW-Kai-98_1.ttf", "fonts/TW-Kai.ttf")

    /**
     * Where the native UI family came from. [Source.PlatformFallback] is the batch-1 behaviour and is
     * what the app must never silently settle for when the file is actually present.
     */
    sealed interface Source {
        /** A font Ku imported through the settings panel (`filesDir/fonts/<fileName>`). */
        data class UserFile(val fileName: String) : Source
        /** A face bundled under `assets/` (`assetPath` is the full asset path). */
        data class Asset(val assetPath: String) : Source
        /** Nothing loadable: the platform family in [HomeTypography] stays in effect. */
        data object PlatformFallback : Source
    }

    /**
     * Resolution order: an imported 楷體 wins (it is the reader's own override), then the bundled
     * asset, then [Source.PlatformFallback] (whose family is [HomeTypography.PlatformFallback]). Pure so
     * the priority is locked by a
     * test, not by review.
     *
     * @param userKaiFontFile `ReaderSettings.customKaiFontFile` (file name inside `filesDir/fonts`).
     * @param assetListing file names inside `assets/fonts` (as `AssetManager.list("fonts")` returns).
     */
    fun resolveKaiSource(userKaiFontFile: String?, assetListing: List<String>): Source {
        userKaiFontFile?.takeIf { it.isNotBlank() }?.let { return Source.UserFile(it) }
        val present = assetListing.map { it.substringAfterLast('/') }
        return KAI_ASSET_PATHS
            .firstOrNull { it.substringAfterLast('/') in present }
            ?.let { Source.Asset(it) }
            ?: Source.PlatformFallback
    }

    /**
     * True when a font name table actually describes a 楷體/Wenkai face.
     *
     * A `createFromAsset` call that fails on Android can hand back a usable-but-not-our-font
     * typeface, so loading must be *verified* by the name the file reports rather than trusted.
     *
     * Substring, not full-match, on purpose: name-table id 1 carries display strings such as
     * `TW-Kai-98_1`, `LXGW WenKai` or `全字庫正楷體 (TrueType)`, none of which equal the pattern.
     */
    fun looksLikeKai(familyName: String?): Boolean =
        familyName != null && KAI_NAME.containsMatchIn(familyName)

    /** 全字庫正楷體 / 霞鶩文楷 / Windows KaiTi. Deliberately excludes 宋體/Sung and serif aliases. */
    private val KAI_NAME = Regex("TW.?Kai|WenKai|Wen Kai|文楷|正楷|楷體|楷体|KaiTi|Kaiti", RegexOption.IGNORE_CASE)

    /**
     * Whether a settings card has to admit it is showing the platform fallback: the bundled face is
     * absent and the user imported nothing, so the named file is not what is on screen.
     */
    fun reportsFallback(customFontSelected: Boolean, builtInPresent: Boolean): Boolean =
        !customFontSelected && !builtInPresent
}
