package com.example.kokorobench

import android.annotation.SuppressLint
import android.app.Activity
import android.os.Bundle
import android.os.SystemClock
import android.text.InputType
import android.util.Log
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.example.einkreader.KokoroTtsBackend
import com.example.einkreader.KokoroVoiceCatalog
import java.io.File
import kotlin.concurrent.thread

private const val TAG = "KokoroBench"
private const val ASSET_SENTENCES_PATH = "kokoro-bench/sentences.tsv"

class BenchActivity : Activity() {
    /** Process-wide, so only the first tap after process start is cold for a given engine mode. */
    private companion object {
        var engine: KokoroEngine? = null
        var engineKey: String = ""
        val coldWaits = mutableListOf<Double>()
        val warmWaits = mutableListOf<Double>()
        @Volatile var busy = false
    }

    private lateinit var output: TextView
    private lateinit var statusBanner: TextView
    private val buttons = mutableListOf<Button>()
    private var worker: Thread? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val realReady = KokoroTtsBackend.isRealRuntime && KokoroTtsBackend.hasBundledModelAssets(this)
        statusBanner = TextView(this).apply {
            textSize = 15f
            text = when {
                realReady -> "ENGINE: REAL ${KokoroVoiceCatalog.MODEL_ID} (assets verified)\nDefault speakers: narrator=zf_001 (sid 3), dialogue=zm_009 (sid 58)"
                KokoroTtsBackend.isRealRuntime -> "ENGINE: REAL sherpa-onnx AAR present, but assets/kokoro/ is missing"
                else -> "ENGINE: STUB BUILD (no real sherpa-onnx AAR) — real Kokoro unavailable here"
            }
            setPadding(0, 0, 0, 16)
        }

        val depthInput = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            hint = "live prefetch depth (>= 1)"
            setText("3")
        }
        val threadsInput = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            hint = "sherpa-onnx CPU threads (1-8)"
            setText(KokoroTtsBackend.DEFAULT_NUM_THREADS.toString())
        }
        output = TextView(this).apply { setTextIsSelectable(true) }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 32, 32, 32)
            addView(statusBanner)
            addView(TextView(this@BenchActivity).apply { text = "Live prefetch depth (>= 1):" })
            addView(depthInput)
            addView(TextView(this@BenchActivity).apply { text = "CPU threads (real Kokoro, 1-8):" })
            addView(threadsInput)
            addView(tapButton("First sentence wait (REAL Kokoro)") { tapNs ->
                val threads = threadsInput.text.toString().toIntOrNull()?.coerceIn(1, 8)
                    ?: KokoroTtsBackend.DEFAULT_NUM_THREADS
                start(tapNs, 1, firstOnly = true, threads = threads, forceFake = false)
            })
            addView(tapButton("Full playback (REAL Kokoro)") { tapNs ->
                val depth = depthInput.text.toString().toIntOrNull()?.coerceAtLeast(1) ?: 3
                val threads = threadsInput.text.toString().toIntOrNull()?.coerceIn(1, 8)
                    ?: KokoroTtsBackend.DEFAULT_NUM_THREADS
                start(tapNs, depth, firstOnly = false, threads = threads, forceFake = false)
            })
            addView(tapButton("Fake engine check (harness only, NOT Kokoro)") { tapNs ->
                val depth = depthInput.text.toString().toIntOrNull()?.coerceAtLeast(1) ?: 3
                start(tapNs, depth, firstOnly = false, threads = 1, forceFake = true)
            })
            addView(Button(this@BenchActivity).apply {
                text = "Close"
                setOnClickListener { finish() }
                buttons += this
            })
            addView(output)
        }
        setContentView(ScrollView(this).apply { addView(root) })
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun tapButton(label: String, action: (Long) -> Unit) = Button(this).apply {
        text = label
        var upMs = 0L
        setOnTouchListener { _, e ->
            if (e.actionMasked == MotionEvent.ACTION_UP) upMs = e.eventTime
            false
        }
        setOnClickListener {
            // Same monotonic base as System.nanoTime().
            val ms = if (upMs != 0L) upMs else SystemClock.uptimeMillis()
            upMs = 0L
            action(ms * 1_000_000)
        }
        buttons += this
    }

    private fun start(tapNs: Long, depth: Int, firstOnly: Boolean, threads: Int, forceFake: Boolean) {
        if (busy) return
        busy = true
        buttons.forEach { it.isEnabled = false }
        // No further UI updates until the run ends: E Ink refreshes would disturb timing.
        output.text = "Running..."
        worker = thread(name = "bench") {
            val report = try {
                bench(tapNs, depth, firstOnly, threads, forceFake)
            } catch (e: Throwable) {
                Log.e(TAG, "run failed", e)
                "FAILED: $e"
            } finally {
                busy = false
            }
            runOnUiThread {
                output.text = report
                buttons.forEach { it.isEnabled = true }
            }
        }
    }

    private fun bench(tapNs: Long, depth: Int, firstOnly: Boolean, threads: Int, forceFake: Boolean): String {
        val dir = getExternalFilesDir(null) ?: filesDir
        val custom = File(dir, "sentences.tsv")
        val all = parseSentences(
            if (custom.exists()) custom.readText()
            else assets.open(ASSET_SENTENCES_PATH).bufferedReader().use { it.readText() }
        )
        val requestedKey = if (forceFake) "fake" else "real:$threads"
        val cold = engine == null || engineKey != requestedKey
        val e = if (!cold) {
            engine!!
        } else {
            engine?.close()
            engine = null
            coldWaits.clear()
            warmWaits.clear()
            EngineProvider.create(applicationContext, numThreads = threads, forceFake = forceFake).also {
                engine = it
                engineKey = requestedKey
            }
        }
        val r = BenchRunner(e).run(if (firstOnly) all.take(1) else all, depth, tapNs)

        val waits = if (cold) coldWaits else warmWaits
        if (!r.tapToAudibleMs.isNaN()) waits += r.tapToAudibleMs

        val report = buildString {
            if (e.isFake) appendLine("*** FAKE ENGINE: numbers are not Kokoro measurements ***")
            appendLine("engine=${e.engineLabel}")
            appendLine("${if (cold) "COLD (includes model load)" else "WARM"} tap->first PCM=%.0fms tap->audible=%.0fms (%s) underruns=%d"
                .format(r.tapToFirstPcmMs, r.tapToAudibleMs, r.audibleMethod, r.underruns))
            appendLine("median tap->audible: cold=%.0fms (n=%d) warm=%.0fms (n=%d)"
                .format(median(coldWaits), coldWaits.size, median(warmWaits), warmWaits.size))
            appendLine()
            appendLine("idx speaker  chars synthMs firstMs audioMs RTF gapMs ready leadMs")
            r.timings.forEach {
                appendLine("%3d %-8s %5d %7.0f %7.0f %7.0f %.2f %5.0f %5d %6.0f".format(
                    it.index, it.speaker.name.lowercase(), it.chars, it.synthMs, it.firstChunkMs,
                    it.audioMs, it.rtf, it.gapMs, it.readyAhead, it.leadMs))
            }
            if (!firstOnly) {
                appendLine()
                append(summarize(r.timings, depth))
            }
        }

        val stamp = System.currentTimeMillis()
        File(dir, "timing-$stamp.log").writeText(report)
        report.lineSequence().forEach { Log.i(TAG, it) }
        return report + "\nSaved: ${dir.absolutePath}/timing-$stamp.log"
    }

    override fun onDestroy() {
        worker?.interrupt()
        if (isFinishing && !busy) {
            engine?.close()
            engine = null
            engineKey = ""
        }
        super.onDestroy()
    }
}
