package com.example.einkreader

import android.app.Application
import android.content.res.AssetManager
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.font.FontFamily
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Loads the real Wenkai/楷體 font file into the native (Compose) UI — the shelf, hero row, dialogs
 * and reader chrome — instead of asking the platform for a generic serif.
 *
 * The face comes from the same file the reader WebView declares as `@font-face 'TW-Kai'`
 * (`assets/fonts/TW-Kai-98_1.ttf`, CI-fetched, gitignored) or, when Ku imported one through the
 * settings panel, from that file. Loading happens once per process on [Dispatchers.IO]: a CJK face
 * is ~20 MB and `Typeface.createFromAsset` must not run on the UI thread. Because
 * `androidResources.noCompress` keeps `ttf`/`otf` stored in the APK, the platform mmaps the entry
 * rather than copying it, so this costs no extra resident memory beyond the WebView's own mapping.
 *
 * Until (and unless) a face loads, [family] stays [PlatformFallback] so the UI is never
 * left without a typeface. [status] records what actually happened; the instrumented gate in
 * HomeFontScreenshotTest reads it to prove the homepage is not running on the fallback.
 */
object HomeTypography {

    /**
     * Family in effect until (or unless) a real face file loads: the platform serif, i.e. the
     * batch-1 behaviour. Nothing should treat this as the intended end state.
     */
    val PlatformFallback: FontFamily = FontFamily.Serif

    /** Family every native surface should use. Compose state: recomposes when the face finishes loading. */
    var family by mutableStateOf<FontFamily>(PlatformFallback)
        private set

    var status by mutableStateOf<HomeFontStatus?>(null)
        private set

    /** The typeface behind [family]; null while falling back. Used for offscreen measurement. */
    var typeface: Typeface? = null
        private set

    private var loadedFamily: FontFamily? = null
    private var lastRequested: EinkFonts.Source? = null

    /** What the loader established. Field names double as QA evidence keys. */
    data class HomeFontStatus(
        val requestedSource: EinkFonts.Source,
        val loaded: Boolean,
        /** Advance of a CJK probe string, used to show the face is not a platform alias. */
        val probeAdvancePx: Float,
        val serifProbeAdvancePx: Float,
        val fallbackInUse: Boolean,
    )

    /** Idempotent: a second call with the same resolved source does nothing. */
    fun load(app: Application, scope: CoroutineScope, userKaiFontFile: String?) {
        val listing = runCatching { app.assets.list(ASSET_DIR)?.toList().orEmpty() }.getOrNull()
            .orEmpty()
        val source = EinkFonts.resolveKaiSource(userKaiFontFile, listing)
        if (source == lastRequested) return
        lastRequested = source
        if (source == EinkFonts.Source.PlatformFallback) {
            family = PlatformFallback
            loadedFamily = null
            typeface = null
            status = HomeFontStatus(source, loaded = false, 0f, 0f, fallbackInUse = true)
            return
        }
        scope.launch {
            val face = withContext(Dispatchers.IO) { runCatching { loadFace(app, source) }.getOrNull() }
            if (face == null) {
                // The file is listed but unreadable: keep the fallback and say so instead of
                // pretending the requested face is active.
                family = PlatformFallback
                loadedFamily = null
                typeface = null
                status = HomeFontStatus(source, loaded = false, 0f, serifAdvance(), fallbackInUse = true)
                return@launch
            }
            val built = fontFamilyOf(face)
            typeface = face
            loadedFamily = built
            family = built
            status = HomeFontStatus(
                requestedSource = source,
                loaded = true,
                probeAdvancePx = advance(face, PROBE),
                serifProbeAdvancePx = serifAdvance(),
                fallbackInUse = false,
            )
        }
    }

    /** True when [candidate] is the family built from the loaded file (identity, not equality). */
    fun usesLoadedFamily(candidate: FontFamily?): Boolean =
        candidate != null && loadedFamily === candidate

    /** Path of the asset the loader resolved, for the artifact-evidence gate. */
    fun resolvedAssetPath(app: Application): String? =
        (lastRequested as? EinkFonts.Source.Asset)?.assetPath
            ?: (lastRequested as? EinkFonts.Source.UserFile)?.let { File(app.filesDir, "fonts/$it.fileName").path }

    /**
     * Deep identity proof of the bytes behind [resolvedAssetPath]: the `name` table's family string,
     * the byte length and a SHA-256. Deliberately not called at startup — it reads the whole face —
     * only by the instrumented gate, so CI can show the packaged file really is 全字庫正楷體 and
     * compare the digest against the release APK's copy.
     */
    fun identify(app: Application): Identity? {
        val source = lastRequested ?: return null
        val bytes = when (source) {
            is EinkFonts.Source.Asset -> runCatching {
                app.assets.open(source.assetPath).use { it.readBytes() }
            }.getOrNull()
            is EinkFonts.Source.UserFile -> runCatching {
                File(app.filesDir, "fonts/${source.fileName}").readBytes()
            }.getOrNull()
            else -> null
        }
        if (bytes == null || bytes.isEmpty()) return null
        val familyName = FontName.family(bytes)
        return Identity(
            source = source,
            bytes = bytes.size.toLong(),
            sha256 = runCatching { MessageDigest.getInstance("SHA-256").digest(bytes).toHex() }.getOrNull(),
            familyName = familyName,
            isKai = EinkFonts.looksLikeKai(familyName),
        )
    }

    data class Identity(
        val source: EinkFonts.Source,
        val bytes: Long,
        val sha256: String?,
        val familyName: String?,
        val isKai: Boolean,
    )

    /** Glyph advance of [text] at the app's base UI size, for the on-screen width gate. */
    fun advanceOfLoaded(text: String, sizePx: Float, bold: Boolean): Float? =
        typeface?.let { advance(Typeface.create(it, if (bold) Typeface.BOLD else Typeface.NORMAL), text, sizePx) }

    fun advanceOfSerif(text: String, sizePx: Float, bold: Boolean): Float =
        advance(Typeface.create(Typeface.SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL), text, sizePx)

    /**
     * Compose family that draws with the loaded face.
     *
     * `FontFamily(typeface)` (androidx.compose.ui.text.font, the `LoadedFontFamily` factory) is the
     * supported route for a runtime-loaded font: `Font(...)` only accepts resource ids / files, and
     * the CJK faces are gitignored, so no `res/font` entry exists to point at. Compose resolves
     * every weight from this one typeface — so a `FontWeight.Bold` 標題 is bold *synthesised from
     * Wenkai* rather than a silent switch back to the platform serif.
     */
    private fun fontFamilyOf(typeface: Typeface): FontFamily = FontFamily(typeface)

    private fun loadFace(app: Application, source: EinkFonts.Source): Typeface? = when (source) {
        is EinkFonts.Source.Asset -> typefaceFromAsset(app.assets, source.assetPath)
        is EinkFonts.Source.UserFile -> {
            val f = File(app.filesDir, "fonts/${source.fileName}")
            if (f.isFile) runCatching { Typeface.createFromFile(f) }.getOrNull() else null
        }
        EinkFonts.Source.PlatformFallback -> null
    }

    private fun typefaceFromAsset(am: AssetManager, path: String): Typeface? =
        runCatching { Typeface.createFromAsset(am, path) }.getOrNull()

    private fun advance(tf: Typeface, text: String, sizePx: Float = PROBE_SIZE_PX): Float =
        Paint().apply { typeface = tf; textSize = sizePx }.measureText(text)

    private fun serifAdvance(): Float = advance(Typeface.SERIF, PROBE)

    /** A glyph string every CJK face has but whose advances differ, so equality is meaningful. */
    internal const val PROBE = "書庫閱讀進度設定"
    private const val PROBE_SIZE_PX = 44f
    private const val ASSET_DIR = "fonts"

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
}
