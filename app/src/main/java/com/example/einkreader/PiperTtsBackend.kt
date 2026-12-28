package com.example.einkreader

import android.content.Context
import android.util.Log
import com.k2fsa.sherpa.onnx.GeneratedAudio
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import java.io.File

/**
 * Embedded Piper TTS via sherpa-onnx: no separate TTS app needed on the BOOX.
 *
 * The AAR (app/libs/sherpa-onnx-static-link-onnxruntime-1.13.3.aar) and the
 * vits-piper-zh_CN-huayan-medium model (app/src/main/assets/piper/) are fetched
 * at build time by .github/workflows/build-apk.yml and are gitignored.
 *
 * Model files are copied from assets to internal storage on first use because
 * espeak-ng (dataDir) needs real file paths. Init is blocking (model load +
 * ~70 MB copy first time) — call [init] off the main thread.
 */
class PiperTtsBackend(private val ctx: Context) {

    @Volatile var ready = false; private set
    @Volatile var failure: String = ""; private set

    private var tts: OfflineTts? = null
    private val lock = Any()

    companion object {
        const val MODEL_NAME = "zh_CN-huayan-medium"
        private const val ASSET_DIR = "piper"
        private const val VERSION = "huayan-medium-v1"
    }

    /** Blocking; returns true when Piper is usable. Safe to call repeatedly. */
    fun init(): Boolean {
        if (ready) return true
        synchronized(lock) {
            if (ready) return true
            return runCatching {
                val dir = copyAssetsIfNeeded()
                val config = OfflineTtsConfig(
                    model = OfflineTtsModelConfig(
                        vits = OfflineTtsVitsModelConfig(
                            model = File(dir, "$MODEL_NAME.onnx").absolutePath,
                            tokens = File(dir, "tokens.txt").absolutePath,
                            dataDir = File(dir, "espeak-ng-data").absolutePath,
                        ),
                        numThreads = 2,
                    ),
                )
                tts = OfflineTts(assetManager = null, config = config)
                ready = true
                Log.i("PiperTts", "ready, sampleRate=${tts?.sampleRate()}")
                true
            }.getOrElse { e ->
                failure = e.message ?: e.javaClass.simpleName
                Log.w("PiperTts", "init failed, will fall back to system TTS", e)
                false
            }
        }
    }

    /** Blocking synthesis of one segment. [speed] > 1 is faster. */
    fun generate(text: String, speed: Float): GeneratedAudio {
        val engine = tts ?: error("Piper not initialised")
        return synchronized(lock) {
            engine.generate(text = text, sid = 0, speed = speed.coerceIn(0.5f, 2.5f))
        }
    }

    fun release() {
        synchronized(lock) {
            runCatching { tts?.release() }
            tts = null
            ready = false
        }
    }

    private fun copyAssetsIfNeeded(): File {
        val dir = File(ctx.filesDir, "piper-$MODEL_NAME")
        val marker = File(dir, ".version")
        if (marker.exists() && marker.readText() == VERSION &&
            File(dir, "$MODEL_NAME.onnx").exists() && File(dir, "tokens.txt").exists()
        ) return dir
        dir.deleteRecursively()
        dir.mkdirs()
        copyAssetTree(ASSET_DIR, dir)
        check(File(dir, "$MODEL_NAME.onnx").exists()) { "Piper model missing from assets/$ASSET_DIR" }
        check(File(dir, "tokens.txt").exists()) { "Piper tokens.txt missing from assets/$ASSET_DIR" }
        check(File(dir, "espeak-ng-data").isDirectory) { "espeak-ng-data missing from assets/$ASSET_DIR" }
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
