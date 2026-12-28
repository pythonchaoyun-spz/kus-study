package com.example.einkreader

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.dataStore by preferencesDataStore("eink_reader")

/** Settings + library + reading progress, persisted with DataStore (JSON strings). */
class AppStore(ctx: Context) {
    private val ds = ctx.applicationContext.dataStore
    private val kSettings = stringPreferencesKey("settings")
    private val kLibrary = stringPreferencesKey("library")
    private val kSort = stringPreferencesKey("sort_mode")
    private val kCalibrated = stringPreferencesKey("calibrated_books")

    val settings: Flow<ReaderSettings> = ds.data.map { p -> p[kSettings]?.let(::decodeSettings) ?: ReaderSettings() }
    val library: Flow<List<LibraryItem>> = ds.data.map { p -> p[kLibrary]?.let(::decodeLibrary) ?: emptyList() }

    val sortMode: Flow<String> = ds.data.map { it[kSort] ?: "recent" }
    suspend fun applySortMode(m:String)=ds.edit{it[kSort]=m}
    fun encodeSettingsPublic(s:ReaderSettings)=encodeSettings(s)
    fun decodeSettingsPublic(j:String)=decodeSettings(j)
    suspend fun setSortMode(m:String)=ds.edit{it[stringPreferencesKey("sort_mode")]=m}
    suspend fun saveSettings(s: ReaderSettings) = ds.edit { it[kSettings] = encodeSettings(s) }

    /** Books whose online role calibration already ran (by book id),
     *  persisted so reopening a book after an app restart does not
     *  recalibrate or re-toast (Ku, build 64). */
    suspend fun calibratedBookIds(): Set<String> =
        ds.data.map { p -> p[kCalibrated]?.let { runCatching {
            val a = JSONArray(it); (0 until a.length()).map { i -> a.getString(i) }.toSet()
        }.getOrDefault(emptySet()) } ?: emptySet() }.first()

    suspend fun markCalibrated(bookId: String) = ds.edit { p ->
        val cur = p[kCalibrated]?.let { runCatching {
            val a = JSONArray(it); (0 until a.length()).map { i -> a.getString(i) }.toMutableSet()
        }.getOrDefault(mutableSetOf()) } ?: mutableSetOf()
        cur.add(bookId)
        p[kCalibrated] = JSONArray(cur.toList()).toString()
    }

    suspend fun updateLibrary(f: (List<LibraryItem>) -> List<LibraryItem>) = ds.edit {
        val cur = dedupe(it[kLibrary]?.let(::decodeLibrary) ?: emptyList())
        it[kLibrary] = encodeLibrary(dedupe(f(cur)))
    }

    private fun dedupe(l: List<LibraryItem>): List<LibraryItem> {
        return l.groupBy { it.srcKey.substringAfterLast('/').ifBlank { it.title + "|" + it.author } }
            .values.map { g -> g.maxByOrNull { it.lastOpenedAt }!! }
    }
    private fun encodeSettings(s: ReaderSettings) = JSONObject().apply {
        put("fs", s.fontSizeSp.toDouble()); put("lh", s.lineHeight.toDouble())
        put("ls", s.letterSpacingEm.toDouble()); put("wm", s.writingMode.name)
        put("cm", s.chineseMode.name); put("tc", s.twoColumn); put("mg", s.marginDp)
        put("tz", s.tapZonePercent); put("fr", s.fullRefreshEvery); put("bc", s.useBookCss)
        put("cf", s.customFontFile ?: JSONObject.NULL); put("ck", s.customKaiFontFile ?: JSONObject.NULL); put("tr", s.ttsRate.toDouble())
    }.toString()

    private fun decodeSettings(j: String): ReaderSettings = runCatching {
        val o = JSONObject(j)
        val d = ReaderSettings()
        ReaderSettings(
            fontSizeSp = o.optDouble("fs", d.fontSizeSp.toDouble()).toFloat(),
            lineHeight = o.optDouble("lh", d.lineHeight.toDouble()).toFloat(),
            letterSpacingEm = o.optDouble("ls", 0.0).toFloat(),
            writingMode = runCatching { WritingModePref.valueOf(o.optString("wm")) }.getOrDefault(d.writingMode),
            chineseMode = runCatching { ChineseMode.valueOf(o.optString("cm")) }.getOrDefault(d.chineseMode),
            twoColumn = o.optBoolean("tc", d.twoColumn),
            marginDp = o.optInt("mg", d.marginDp),
            tapZonePercent = o.optInt("tz", d.tapZonePercent),
            fullRefreshEvery = o.optInt("fr", d.fullRefreshEvery),
            useBookCss = o.optBoolean("bc", d.useBookCss),
            customFontFile = if (o.isNull("cf")) null else o.optString("cf"),
            customKaiFontFile = if (o.isNull("ck")) null else o.optString("ck"),
            ttsRate = o.optDouble("tr", 1.0).toFloat(),
        )
    }.getOrDefault(ReaderSettings())

    private fun encodeLibrary(l: List<LibraryItem>) = JSONArray().apply {
        l.forEach {
            put(JSONObject().apply {
                put("id", it.id); put("t", it.title); put("a", it.author); put("l", it.language)
                put("f", it.fileName); put("c", it.chapter); put("o", it.offset); put("k", it.srcKey)
                put("n", it.totalChapters); put("v", it.coverFile); put("lo", it.lastOpenedAt)
                put("sj", it.settingsJson); put("ad", it.addedAt); put("r", it.rolesJson); put("rr", it.rolesReady); put("nm", it.narrationMode.name); put("nm68", true)
            })
        }
    }.toString()

    private fun decodeLibrary(j: String): List<LibraryItem> = runCatching {
        val a = JSONArray(j)
        (0 until a.length()).map {
            val o = a.getJSONObject(it)
            LibraryItem(o.getString("id"), o.optString("t"), o.optString("a"), o.optString("l"),
                o.getString("f"), o.optInt("c"), o.optInt("o"), o.optString("k"),
                o.optInt("n"), o.optString("v"), o.optLong("lo"),
                o.optString("r"), o.optBoolean("rr"),
                // Build 68: all books reset to 純朗讀 once (nm68
                // marker); afterwards per-book choice persists.
                if (!o.optBoolean("nm68")) NarrationMode.PURE else
                runCatching { NarrationMode.valueOf(o.optString("nm")) }
                    .getOrDefault(NarrationMode.PURE), o.optString("sj"), o.optLong("ad"))
        }
    }.getOrDefault(emptyList())
}
