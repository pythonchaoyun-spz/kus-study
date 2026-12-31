package com.example.kokorobench

import android.content.Context
import com.example.einkreader.KokoroTtsBackend
import com.example.einkreader.KokoroVoiceCatalog

/** The only seam to the Kokoro integration. */
interface KokoroEngine {
    val sampleRate: Int
    val isFake: Boolean get() = false
    val engineLabel: String get() = "KokoroEngine"

    /**
     * Blocking synthesis of one sentence as mono float PCM in [-1, 1].
     * Call onChunk once (non-streaming) or repeatedly (streaming), on the calling thread.
     * Text-to-phoneme conversion (including TC->SC OpenCC) belongs inside this call so that it is timed.
     */
    fun synthesize(text: String, speaker: Speaker, onChunk: (FloatArray) -> Unit)

    fun close() {}
}

object EngineProvider {
    val isRealRuntimeAvailable: Boolean get() = KokoroTtsBackend.isRealRuntime

    /**
     * Load the engine. Cold-tap timing includes this call.
     *
     * Never silently falls back from real Kokoro to [FakeKokoroEngine]:
     * - [forceFake] = true explicitly runs the harness smoke-test fake engine.
     * - Otherwise, if the build lacks the real sherpa-onnx AAR or model init fails, this throws.
     */
    fun create(
        context: Context,
        numThreads: Int = KokoroTtsBackend.DEFAULT_NUM_THREADS,
        forceFake: Boolean = false,
    ): KokoroEngine {
        if (forceFake) return FakeKokoroEngine()
        if (!KokoroTtsBackend.isRealRuntime) {
            error("Real Kokoro runtime is not bundled in this build (compiled with stub Tts.kt). Use 'Fake engine check' only to verify the harness.")
        }
        return RealKokoroEngine(context.applicationContext, numThreads)
    }
}

/**
 * Real embedded Kokoro TTS adapter (`kokoro-int8-multi-lang-v1_1` via sherpa-onnx).
 * Maps NARRATOR -> zf_001 (sid 3) and DIALOGUE -> zm_009 (sid 58).
 */
class RealKokoroEngine(
    context: Context,
    private val numThreads: Int = KokoroTtsBackend.DEFAULT_NUM_THREADS,
) : KokoroEngine {
    private val backend = KokoroTtsBackend(context.applicationContext, numThreads = numThreads)

    init {
        backend.initOrThrow()
    }

    override val sampleRate: Int get() = backend.sampleRate
    override val isFake: Boolean = false
    override val engineLabel: String
        get() = "REAL ${KokoroVoiceCatalog.MODEL_ID} (${backend.numSpeakers} speakers, ${backend.sampleRate} Hz, $numThreads threads; narrator=zf_001/sid=3, dialogue=zm_009/sid=58)"

    override fun synthesize(text: String, speaker: Speaker, onChunk: (FloatArray) -> Unit) {
        val sid = when (speaker) {
            Speaker.NARRATOR -> KokoroVoiceCatalog.DEFAULT_NARRATOR_SID
            Speaker.DIALOGUE -> KokoroVoiceCatalog.DEFAULT_DIALOGUE_SID
        }
        backend.generateWithCallback(text, sid = sid, speed = 1.0f) { chunk ->
            onChunk(chunk)
            !Thread.currentThread().isInterrupted
        }
    }

    override fun close() {
        backend.release()
    }
}

/** Sleeps and emits a quiet tone. Checks the harness only; its numbers say nothing about Kokoro. */
class FakeKokoroEngine : KokoroEngine {
    override val sampleRate = 24_000
    override val isFake = true
    override val engineLabel = "FAKE sine-tone engine (harness check only, NOT Kokoro)"

    override fun synthesize(text: String, speaker: Speaker, onChunk: (FloatArray) -> Unit) {
        val audioMs = 220L * text.length
        Thread.sleep(150 + audioMs / 2)
        val hz = if (speaker == Speaker.NARRATOR) 220.0 else 330.0
        onChunk(FloatArray((audioMs * sampleRate / 1000).toInt()) {
            (0.05 * kotlin.math.sin(2 * Math.PI * hz * it / sampleRate)).toFloat()
        })
    }
}
