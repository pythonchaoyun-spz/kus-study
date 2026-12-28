package com.k2fsa.sherpa.onnx
import android.content.res.AssetManager
class OfflineTtsVitsModelConfig(var model: String = "", var tokens: String = "", var dataDir: String = "")
class OfflineTtsModelConfig(var vits: OfflineTtsVitsModelConfig = OfflineTtsVitsModelConfig(), var numThreads: Int = 1, var debug: Boolean = false, var provider: String = "cpu")
class OfflineTtsConfig(var model: OfflineTtsModelConfig = OfflineTtsModelConfig())
class GeneratedAudio(val samples: FloatArray, val sampleRate: Int)
class OfflineTts(assetManager: AssetManager? = null, config: OfflineTtsConfig) {
    fun sampleRate(): Int = 22050
    fun generate(text: String, sid: Int = 0, speed: Float = 1.0f): GeneratedAudio = GeneratedAudio(FloatArray(0), 22050)
    fun release() {}
}
