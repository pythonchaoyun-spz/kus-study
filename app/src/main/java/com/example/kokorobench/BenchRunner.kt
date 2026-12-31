package com.example.kokorobench

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTimestamp
import android.media.AudioTrack
import android.os.Build
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.Semaphore
import kotlin.concurrent.thread

private sealed interface Msg {
    class Chunk(val index: Int, val pcm: FloatArray) : Msg
    class End(val index: Int) : Msg
    class Failure(val cause: Throwable) : Msg
}

data class RunResult(
    val timings: List<Timing>,
    val tapToFirstPcmMs: Double,
    val tapToAudibleMs: Double,
    /** "timestamp", "head" (less accurate) or "none". */
    val audibleMethod: String,
    val underruns: Int,
)

/** Plays the list through one AudioTrack while a producer thread prefetches. Call off the main thread. */
class BenchRunner(private val engine: KokoroEngine) {

    fun run(sentences: List<Sentence>, depth: Int, tapNs: Long): RunResult {
        require(sentences.isNotEmpty()) { "No sentences" }
        require(depth >= 1) { "Live depth must be >= 1" }

        val n = sentences.size
        val queue = LinkedBlockingQueue<Msg>()
        val permits = Semaphore(depth)
        val synthMs = DoubleArray(n)
        val firstChunkMs = DoubleArray(n)
        val audioMs = DoubleArray(n)
        val gapMs = DoubleArray(n)
        val readyAhead = IntArray(n)
        val leadMs = DoubleArray(n)
        val done = BooleanArray(n)
        val lock = Any()
        var firstPcmNs = 0L
        val rate = engine.sampleRate

        val producer = thread(name = "kokoro-synth") {
            try {
                sentences.forEachIndexed { i, s ->
                    if (i > 0) permits.acquire()
                    val t0 = System.nanoTime()
                    var samples = 0L
                    engine.synthesize(s.text, s.speaker) { chunk ->
                        if (chunk.isNotEmpty()) {
                            if (samples == 0L) {
                                val now = System.nanoTime()
                                firstChunkMs[i] = (now - t0) / 1e6
                                if (i == 0) firstPcmNs = now
                            }
                            samples += chunk.size
                            queue.put(Msg.Chunk(i, chunk.copyOf()))
                        }
                    }
                    check(samples > 0) { "Engine returned no audio for sentence $i" }
                    synchronized(lock) {
                        synthMs[i] = (System.nanoTime() - t0) / 1e6
                        audioMs[i] = samples * 1000.0 / rate
                        done[i] = true
                    }
                    queue.put(Msg.End(i))
                }
            } catch (_: InterruptedException) {
                // cancelled by the consumer
            } catch (e: Throwable) {
                queue.put(Msg.Failure(e))
            }
        }

        var track: AudioTrack? = null
        var watcher: Thread? = null
        var audibleNs = 0L
        var method = "none"
        try {
            val t = createTrack(rate).also { track = it }
            t.play()
            var written = 0L
            var expectedEndNs = 0L
            var current = -1
            var finished = 0

            while (finished < n) {
                when (val m = queue.take()) {
                    is Msg.Failure -> throw m.cause
                    is Msg.End -> finished++
                    is Msg.Chunk -> {
                        val now = System.nanoTime()
                        if (expectedEndNs != 0L) gapMs[m.index] += maxOf(0L, now - expectedEndNs) / 1e6
                        if (m.index != current) {
                            current = m.index
                            synchronized(lock) {
                                var j = current + 1
                                while (j < n && done[j]) {
                                    readyAhead[current]++
                                    leadMs[current] += audioMs[j]
                                    j++
                                }
                            }
                            if (current > 0) permits.release()
                        }
                        expectedEndNs = maxOf(now, expectedEndNs) + m.pcm.size * 1_000_000_000L / rate
                        if (watcher == null) {
                            watcher = thread(name = "first-audio") {
                                val ts = AudioTimestamp()
                                val deadline = System.nanoTime() + 3_000_000_000L
                                var headNs = 0L
                                try {
                                    while (System.nanoTime() < deadline) {
                                        if (headNs == 0L && t.playbackHeadPosition > 0) headNs = System.nanoTime()
                                        if (t.getTimestamp(ts) && ts.framePosition > 0) {
                                            audibleNs = ts.nanoTime - ts.framePosition * 1_000_000_000L / rate
                                            method = "timestamp"
                                            return@thread
                                        }
                                        Thread.sleep(2)
                                    }
                                } catch (_: InterruptedException) {
                                }
                                if (headNs != 0L) {
                                    audibleNs = headNs
                                    method = "head"
                                }
                            }
                        }
                        var off = 0
                        while (off < m.pcm.size) {
                            val w = t.write(m.pcm, off, m.pcm.size - off, AudioTrack.WRITE_BLOCKING)
                            check(w > 0) { "AudioTrack.write failed: $w" }
                            off += w
                        }
                        written += off
                    }
                }
            }
            // Drain before stopping so the watcher and the last sentence are not cut off.
            val drainDeadline = expectedEndNs + 2_000_000_000L
            while (t.playbackHeadPosition < written && System.nanoTime() < drainDeadline) Thread.sleep(10)
            watcher?.join()
            val underruns = t.underrunCount
            t.stop()

            val timings = sentences.mapIndexed { i, s ->
                Timing(i, s.speaker, s.text.length, synthMs[i], firstChunkMs[i], audioMs[i],
                    gapMs[i], readyAhead[i], leadMs[i])
            }
            return RunResult(
                timings,
                (firstPcmNs - tapNs) / 1e6,
                if (audibleNs != 0L) (audibleNs - tapNs) / 1e6 else Double.NaN,
                method,
                underruns,
            )
        } finally {
            producer.interrupt()
            producer.join() // the engine is not assumed to be thread safe across runs
            watcher?.interrupt()
            watcher?.join()
            track?.release()
        }
    }

    private fun createTrack(rate: Int): AudioTrack {
        val encoding = AudioFormat.ENCODING_PCM_FLOAT
        val min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, encoding)
        check(min > 0) { "Unsupported sample rate $rate" }
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(encoding)
                    .setSampleRate(rate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(min)
            .build()
        if (Build.VERSION.SDK_INT >= 31) track.setStartThresholdInFrames(1)
        return track
    }
}
