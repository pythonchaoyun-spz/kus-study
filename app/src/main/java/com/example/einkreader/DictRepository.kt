package com.example.einkreader

import android.content.Context
import android.util.Base64
import android.util.Base64InputStream
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.io.SequenceInputStream
import java.util.zip.GZIPInputStream

/**
 * One 教育部詞典 entry (word\tpinyin\tdefinition) from the gzipped TSV in
 * assets/dict/, shipped as Base64 text parts moedict.b64.part00, part01, ... (2 MB each)
 * (the GitHub connector is text-only) and rejoined + decoded at load.
 */
data class DictEntry(val word: String, val pinyin: String, val definition: String)

/**
* Offline MOE dictionary. The gzipped TSV (~16.5 萬條) is loaded lazily on
* first use into a HashMap; call [preload] from a background dispatcher when
* a book opens so the first long-press lookup is instant. All loading is
* synchronized and idempotent; a missing/corrupt asset yields an empty map
* (lookups then report 查無此詞) rather than crashing.
*/
class DictRepository(private val context: Context) {
@Volatile private var map: Map<String, DictEntry>? = null

val loaded: Boolean get() = map!= null
val size: Int get() = map?.size?: 0

/** Blocking load; call off the main thread. Safe to call repeatedly. */
fun preload() { ensureLoaded()}

/**
* The dictionary gzip stream: moedict.b64.part00, part01, ... opened
* sequentially until a part is missing, then concatenated (plain text
* split, so SequenceInputStream restores the
* original Base64 text, line wraps included), then Base64-decoded.
* Streaming decode (Base64.DEFAULT tolerates the 76-char line wraps)
* avoids holding the ~23 MB Base64 string and ~17 MB decoded bytes in
* memory at once; only the parsed map is retained.
*/
private fun openDictStream(): InputStream {
val parts = ArrayList<InputStream>(12)
var i = 0
while (true) {
try {
parts += context.assets.open("dict/moedict.b64.part%02d".format(i))
} catch (e: IOException) {
if (parts.isEmpty()) throw e // part00 is required
break // first missing part ends the sequence
}
i++
}
val joined = SequenceInputStream(java.util.Collections.enumeration(parts))
return Base64InputStream(joined, Base64.DEFAULT)
}

@Synchronized
private fun ensureLoaded(): Map<String, DictEntry> {
map?.let { return it}
val m = HashMap<String, DictEntry>(200_000)
runCatching {
openDictStream().use { raw ->
BufferedReader(InputStreamReader(GZIPInputStream(raw), Charsets.UTF_8)).use { r ->
var line = r.readLine()
while (line!= null) {
val p1 = line.indexOf('\t')
if (p1 > 0) {
val p2 = line.indexOf('\t', p1 + 1)
if (p2 > p1) {
val word = line.substring(0, p1).trim()
val pinyin = line.substring(p1 + 1, p2).trim()
val def = line.substring(p2 + 1).trim()
if (word.isNotEmpty() && def.isNotEmpty()) {
val old = m[word]
// Same word, another pronunciation/sense:
// keep both, separated, instead of dropping.
m[word] = if (old == null) DictEntry(word, pinyin, def)
else DictEntry(
word, old.pinyin,
old.definition + "\n\n" + def,
)
}
}
}
line = r.readLine()
}
}
}
}
map = m
return m
}

/**
* Longest-prefix match: try 4, 3, 2, then 1 chars of [text].
* Blocking on first call (loads the dictionary); call off main thread.
*/
fun lookup(text: String): DictEntry? {
val t = text.trim()
if (t.isEmpty()) return null
val m = ensureLoaded()
for (len in minOf(4, t.length) downTo 1) {
m[t.substring(0, len)]?.let { return it}
}
return null
}
}
