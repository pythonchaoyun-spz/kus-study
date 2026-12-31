package com.example.einkreader

import android.content.Context
import android.util.Log
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import java.io.File

/**
 * Embedded Kokoro TTS (`kokoro-int8-multi-lang-v1_1`) via sherpa-onnx.
 *
 * Mirrors [PiperTtsBackend]: the real AAR (`app/libs/sherpa-onnx-static-link-onnxruntime-1.13.3.aar`)
 * and model files (`app/src/main/assets/kokoro/`) are fetched at build time by
 * `.github/workflows/build-apk.yml` and are gitignored.
 *
 * When compiled against `app/src/stub/java` (`BuildConfig.REAL_SHERPA_ONNX == false`),
 * [init] always fails explicitly and never pretends the stub is real Kokoro.
 */
class KokoroTtsBackend(
    private val ctx: Context,
    private val numThreads: Int = DEFAULT_NUM_THREADS,
) {
    @Volatile var ready = false; private set
    @Volatile var failure: String = ""; private set
    @Volatile var sampleRate: Int = 0; private set
    @Volatile var numSpeakers: Int = 0; private set

    private var tts: OfflineTts? = null
    private val lock = Any()
    private val converter by lazy { ChineseConverter(ctx.applicationContext) }

    companion object {
        const val ASSET_DIR = "kokoro"
        const val MODEL_FILE = "model.int8.onnx"
        const val VOICES_FILE = "voices.bin"
        const val TOKENS_FILE = "tokens.txt"
        const val LEXICON_EN_FILE = "lexicon-us-en.txt"
        const val LEXICON_ZH_FILE = "lexicon-zh.txt"
        const val DATA_DIR = "espeak-ng-data"
        const val DEFAULT_NUM_THREADS = 2
        private const val VERSION = "kokoro-int8-multi-lang-v1_1-rev1"
        private const val TAG = "KokoroTts"
        private val RULE_FSTS = listOf("phone-zh.fst", "date-zh.fst", "number-zh.fst")

        val isRealRuntime: Boolean get() = BuildConfig.REAL_SHERPA_ONNX

        fun hasBundledModelAssets(ctx: Context): Boolean = runCatching {
            val entries = ctx.assets.list(ASSET_DIR).orEmpty().toSet()
            MODEL_FILE in entries && VOICES_FILE in entries &&
                TOKENS_FILE in entries && LEXICON_ZH_FILE in entries &&
                DATA_DIR in entries
        }.getOrDefault(false)
    }

    fun statusSummary(): String = when {
        !isRealRuntime -> "此建置未含原生 sherpa-onnx AAR（stub 模式，無法執行真實 Kokoro）"
        ready -> "${KokoroVoiceCatalog.MODEL_ID} 就緒（${numSpeakers} 聲線，${sampleRate} Hz，${numThreads} 執行緒）"
        failure.isNotBlank() -> "${KokoroVoiceCatalog.MODEL_ID} 載入失敗：$failure"
        hasBundledModelAssets(ctx) -> "${KokoroVoiceCatalog.MODEL_ID}（${KokoroVoiceCatalog.voices.size} 聲線，尚未載入）"
        else -> "${KokoroVoiceCatalog.MODEL_ID} 模型檔未打包在 assets/$ASSET_DIR"
    }

    /** Blocking; returns true only when the real native Kokoro engine loaded. */
    fun init(): Boolean {
        if (ready) return true
        synchronized(lock) {
            if (ready) return true
            if (!isRealRuntime) {
                failure = "Build compiled without real sherpa-onnx AAR (stub only)"
                return false
            }
            return runCatching {
                val dir = copyAssetsIfNeeded()
                val lexicons = listOfNotNull(
                    File(dir, LEXICON_EN_FILE).takeIf { it.isFile }?.absolutePath,
                    File(dir, LEXICON_ZH_FILE).absolutePath,
                ).joinToString(",")
                val ruleFsts = RULE_FSTS
                    .map { File(dir, it) }
                    .filter { it.isFile }
                    .joinToString(",") { it.absolutePath }
                val config = OfflineTtsConfig(
                    model = OfflineTtsModelConfig(
                        kokoro = OfflineTtsKokoroModelConfig(
                            model = File(dir, MODEL_FILE).absolutePath,
                            voices = File(dir, VOICES_FILE).absolutePath,
                            tokens = File(dir, TOKENS_FILE).absolutePath,
                            dataDir = File(dir, DATA_DIR).absolutePath,
                            lexicon = lexicons,
                        ),
                        numThreads = numThreads.coerceIn(1, 8),
                        debug = false,
                        provider = "cpu",
                    ),
                    ruleFsts = ruleFsts,
                )
                val engine = OfflineTts(assetManager = null, config = config)
                val sr = engine.sampleRate()
                val spk = engine.numSpeakers()
                check(sr > 0 && spk > 0) {
                    "Unexpected Kokoro metadata: sampleRate=$sr numSpeakers=$spk"
                }
                tts = engine
                sampleRate = sr
                numSpeakers = spk
                failure = ""
                ready = true
                Log.i(TAG, "ready model=${KokoroVoiceCatalog.MODEL_ID} sampleRate=$sr speakers=$spk threads=$numThreads")
                true
            }.getOrElse { e ->
                failure = e.message ?: e.javaClass.simpleName
                Log.w(TAG, "init failed", e)
                false
            }
        }
    }

    /** Blocking init that throws with the exact failure reason instead of returning false. */
    fun initOrThrow() {
        if (!init()) error(failure.ifBlank { "Kokoro initialisation failed" })
    }

    /**
     * Blocking synthesis with chunk callback. Text is converted Traditional -> Simplified
     * inside this call so multi-character entries in `lexicon-zh.txt` match properly
     * (e.g. 没有/解开/着) and conversion time is included in benchmark timings.
     *
     * Return false from [onChunk] (or interrupt the calling thread) to stop synthesis early.
     */
    fun generateWithCallback(
        text: String,
        sid: Int,
        speed: Float = 1.0f,
        onChunk: (FloatArray) -> Boolean,
    ) {
        val engine = tts ?: error("Kokoro not initialised")
        val clampedSid = sid.coerceIn(0, (numSpeakers - 1).coerceAtLeast(0))
        val clampedSpeed = speed.coerceIn(0.5f, 2.5f)
        synchronized(lock) {
            val normalized = prepareTextForLexicon(text)
            engine.generateWithCallback(normalized, sid = clampedSid, speed = clampedSpeed) { chunk ->
                if (Thread.currentThread().isInterrupted) {
                    0
                } else if (chunk.isNotEmpty()) {
                    // sherpa-onnx frees native chunk memory right after the callback returns.
                    if (onChunk(chunk.copyOf())) 1 else 0
                } else {
                    1
                }
            }
        }
    }

    /** Convert Traditional Chinese to Simplified so `kokoro-multi-lang-v1_1` hits SC lexicon entries. */
    private fun prepareTextForLexicon(text: String): String =
        runCatching { converter.convert(text, ChineseMode.SIMPLIFIED) }.getOrDefault(text)

    fun release() {
        synchronized(lock) {
            runCatching { tts?.free() }
            tts = null
            ready = false
            sampleRate = 0
            numSpeakers = 0
        }
    }

    private fun copyAssetsIfNeeded(): File {
        val dir = File(ctx.filesDir, KokoroVoiceCatalog.MODEL_ID)
        val marker = File(dir, ".version")
        if (marker.exists() && marker.readText() == VERSION &&
            File(dir, MODEL_FILE).isFile &&
            File(dir, VOICES_FILE).isFile &&
            File(dir, TOKENS_FILE).isFile &&
            File(dir, LEXICON_ZH_FILE).isFile &&
            File(dir, DATA_DIR).isDirectory
        ) {
            return dir
        }
        dir.deleteRecursively()
        dir.mkdirs()
        copyAssetTree(ASSET_DIR, dir)
        check(File(dir, MODEL_FILE).isFile) { "$MODEL_FILE missing from assets/$ASSET_DIR" }
        check(File(dir, VOICES_FILE).isFile) { "$VOICES_FILE missing from assets/$ASSET_DIR" }
        check(File(dir, TOKENS_FILE).isFile) { "$TOKENS_FILE missing from assets/$ASSET_DIR" }
        check(File(dir, LEXICON_ZH_FILE).isFile) { "$LEXICON_ZH_FILE missing from assets/$ASSET_DIR" }
        check(File(dir, DATA_DIR).isDirectory) { "$DATA_DIR missing from assets/$ASSET_DIR" }
        marker.writeText(VERSION)
        return dir
    }

    private fun copyAssetTree(assetPath: String, dest: File) {
        val children = ctx.assets.list(assetPath).orEmpty()
        if (children.isEmpty()) {
            dest.parentFile?.mkdirs()
            ctx.assets.open(assetPath).use { input ->
                dest.outputStream().use { input.copyTo(it) }
            }
            return
        }
        dest.mkdirs()
        for (child in children) copyAssetTree("$assetPath/$child", File(dest, child))
    }
}
