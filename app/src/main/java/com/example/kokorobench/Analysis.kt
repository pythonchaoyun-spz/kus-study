package com.example.kokorobench

enum class Speaker { NARRATOR, DIALOGUE }

data class Sentence(val speaker: Speaker, val text: String)

data class Timing(
    val index: Int,
    val speaker: Speaker,
    val chars: Int,
    val synthMs: Double,
    val firstChunkMs: Double,
    val audioMs: Double,
    /** Silence before and inside this sentence caused by late synthesis (0 before sentence 0). */
    val gapMs: Double,
    /** Fully synthesized sentences waiting beyond this one when its playback began. */
    val readyAhead: Int,
    val leadMs: Double,
) {
    val rtf get() = if (audioMs > 0) synthMs / audioMs else Double.NaN
}

/** One "speaker<TAB>text" per line. Blank lines and # comments are ignored. */
fun parseSentences(raw: String): List<Sentence> =
    raw.removePrefix("\uFEFF").lineSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("#") }
        .map { line ->
            val parts = line.split('\t', limit = 2)
            require(parts.size == 2 && parts[1].isNotBlank()) { "Expected speaker<TAB>text: $line" }
            Sentence(Speaker.valueOf(parts[0].trim().uppercase()), parts[1].trim())
        }
        .toList()

fun median(values: List<Double>): Double {
    if (values.isEmpty()) return Double.NaN
    val s = values.sorted()
    return (s[(s.size - 1) / 2] + s[s.size / 2]) / 2
}

/**
 * Total stall after playback starts, replaying measured times at a given prefetch depth.
 * Depth = sentences allowed to be ready or in synthesis beyond the one playing.
 */
fun simulateGapMs(synth: List<Double>, audio: List<Double>, depth: Int): Double {
    val start = DoubleArray(synth.size)
    val end = DoubleArray(synth.size)
    var done = 0.0
    var gap = 0.0
    for (i in synth.indices) {
        val gate = when {
            i == 0 -> 0.0
            depth == 0 -> end[i - 1]
            i >= depth -> start[i - depth]
            else -> 0.0
        }
        done = maxOf(done, gate) + synth[i]
        start[i] = if (i == 0) done else maxOf(done, end[i - 1])
        if (i > 0) gap += start[i] - end[i - 1]
        end[i] = start[i] + audio[i]
    }
    return gap
}

/** Smallest depth with stall <= toleranceMs, or null if even unlimited prefetch stalls. */
fun minDepth(synth: List<Double>, audio: List<Double>, toleranceMs: Double = 50.0): Int? =
    synth.indices.firstOrNull { simulateGapMs(synth, audio, it) <= toleranceMs }

/** Extra delay before starting playback that removes all stalls with unlimited prefetch. */
fun headStartMs(synth: List<Double>, audio: List<Double>): Double {
    var produced = 0.0
    var played = 0.0
    var need = 0.0
    for (i in synth.indices) {
        produced += synth[i]
        need = maxOf(need, produced - synth[0] - played)
        played += audio[i]
    }
    return need
}

/** One line per run of consecutive dialogue sentences. */
fun dialogueCatchUp(t: List<Timing>): List<String> {
    val out = mutableListOf<String>()
    var a = 0
    while (a < t.size) {
        if (t[a].speaker != Speaker.DIALOGUE) { a++; continue }
        var b = a
        while (b + 1 < t.size && t[b + 1].speaker == Speaker.DIALOGUE) b++
        val run = t.subList(a, b + 1)
        val before = t[a].readyAhead
        val minReady = t.subList(a, minOf(b + 2, t.size)).minOf { it.readyAhead }
        // The queue drains naturally near the end of the list, so that is not counted as failure.
        val recovered = (b + 1 until t.size).firstOrNull { t[it].readyAhead >= before }
        val recovery = when {
            recovered != null -> "${recovered - b} sentence(s)"
            t.size - 1 - b <= before -> "n/a (end of list)"
            else -> "never"
        }
        out += "dialogue #$a..#$b: n=${run.size} rtf=%.2f gap=%.0fms ready %d->min %d, recovered after %s".format(
            run.sumOf { it.synthMs } / run.sumOf { it.audioMs },
            run.sumOf { it.gapMs }, before, minReady, recovery,
        )
        a = b + 1
    }
    return out
}

fun summarize(t: List<Timing>, liveDepth: Int): String = buildString {
    fun rtfLine(label: String, rows: List<Timing>) {
        if (rows.isNotEmpty()) appendLine(
            "$label n=${rows.size} median RTF=%.3f synth=%.0fms audio=%.0fms".format(
                median(rows.map { it.rtf }),
                median(rows.map { it.synthMs }),
                median(rows.map { it.audioMs }),
            )
        )
    }
    rtfLine("all     ", t)
    rtfLine("narrator", t.filter { it.speaker == Speaker.NARRATOR })
    rtfLine("dialogue", t.filter { it.speaker == Speaker.DIALOGUE })
    appendLine("median gap=%.0fms, total gap=%.0fms at live depth $liveDepth".format(
        median(t.drop(1).map { it.gapMs }), t.sumOf { it.gapMs }))

    val s = t.map { it.synthMs }
    val d = t.map { it.audioMs }
    appendLine("min prefetch depth, whole list (simulated): ${minDepth(s, d) ?: "none is enough"}")
    // Narrator playback: each contiguous narrator stretch, plus whatever follows it in the queue.
    val narratorDepths = t.indices
        .filter { t[it].speaker == Speaker.NARRATOR && (it == 0 || t[it - 1].speaker != Speaker.NARRATOR) }
        .map { from -> minDepth(s.drop(from), d.drop(from)) to from }
    narratorDepths.forEach { (depth, from) ->
        appendLine("  from narrator #$from: depth ${depth ?: "none is enough"}")
    }
    appendLine("head start needed with unlimited prefetch: %.0fms".format(headStartMs(s, d)))
    dialogueCatchUp(t).forEach { appendLine(it) }
}
