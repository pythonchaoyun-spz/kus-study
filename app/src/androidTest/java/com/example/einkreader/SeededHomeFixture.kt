package com.example.einkreader

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

/** QA-only home-screen catalogue. The records describe public-domain works; covers are original
 * grayscale display fixtures generated at runtime because this repository has no cover/EPUB assets. */
internal object SeededHomeFixture {
    private const val BASE_OPENED_AT = 1_760_000_000_000L
    private const val COVER_PREFIX = "qa-seeded-home-v1-"
    private const val COVER_WIDTH = 600
    private const val COVER_HEIGHT = 900
    private const val LRC_TITLE_KEY = "lrc_title"
    private const val LRC_CONTENT_KEY = "lrc_content"
    internal const val HOME_LRC_STATUS = "上次讀到這裡。"

    internal enum class CoverLayout { VERTICAL, BAND, FRAMED, RIBBON }

    internal data class BookSpec(
        val id: String,
        val title: String,
        val author: String,
        val layout: CoverLayout,
        val current: Boolean = false,
        val squareCover: Boolean = false,
    )

    // One currently-reading work followed by a deliberately shuffled shelf order. Each four-book
    // shelf row cycles through four different title treatments; the two 紅樓夢 editions are apart.
    val books: List<BookSpec> = listOf(
        BookSpec("sanguo-current", "三國演義", "羅貫中", CoverLayout.VERTICAL, current = true),
        BookSpec("journey-west", "西遊記", "吳承恩", CoverLayout.BAND, squareCover = true),
        BookSpec("dream-zhiben", "紅樓夢（脂本）", "曹雪芹", CoverLayout.FRAMED),
        BookSpec("investiture", "封神演義", "許仲琳", CoverLayout.RIBBON),
        BookSpec("old-cripple", "老殘遊記", "劉鶚", CoverLayout.VERTICAL),
        BookSpec("water-margin", "水滸傳", "施耐庵", CoverLayout.BAND),
        BookSpec("strange-tales", "聊齋志異", "蒲松齡", CoverLayout.FRAMED),
        BookSpec("dream-chengjia", "紅樓夢（程甲）", "曹雪芹", CoverLayout.RIBBON),
        BookSpec("records-grand-historian", "史記", "司馬遷", CoverLayout.VERTICAL),
        BookSpec("scholars", "儒林外史", "吳敬梓", CoverLayout.BAND),
        BookSpec("flowers-mirror", "鏡花緣", "李汝珍", CoverLayout.FRAMED),
        BookSpec("yue-fei", "說岳全傳", "錢彩", CoverLayout.RIBBON),
        BookSpec("stories-warn-world", "警世通言", "馮夢龍", CoverLayout.VERTICAL),
    )

    val shelfBooks: List<BookSpec> get() = books.filterNot { it.current }

    internal data class RestoreState(
        val library: List<LibraryItem>,
        val sortMode: String,
        val preferences: Map<String, *>,
        val coverFiles: List<File>,
    )

    fun seed(context: Context): RestoreState {
        val appContext = context.applicationContext
        val store = AppStore(appContext)
        val originalLibrary = runBlocking { store.library.first() }
        val originalSort = runBlocking { store.sortMode.first() }
        val prefs = appContext.getSharedPreferences("reading_stats", Context.MODE_PRIVATE)
        val originalPrefs = prefs.all.toMap()
        val coversDir = EpubRepository(appContext).coversDir
        val coverFiles = mutableListOf<File>()

        try {
            val items = books.mapIndexed { index, spec ->
                val cover = File(coversDir, "$COVER_PREFIX${spec.id}.png")
                createCover(cover, spec, index)
                coverFiles += cover

                val openedAt = if (spec.current) {
                    BASE_OPENED_AT + 100_000L
                } else {
                    BASE_OPENED_AT - (index * 1_000L)
                }
                val chapterCount = 80 + (index % 7) * 8
                val chapter = if (spec.current) 31 else 4 + (index % 9)
                LibraryItem(
                    id = "qa-${spec.id}",
                    title = spec.title,
                    author = spec.author,
                    language = "zh-Hant",
                    fileName = "qa-seeded-home-${spec.id}.epub",
                    chapter = chapter,
                    offset = chapter * 140,
                    srcKey = "qa-seeded-home/${spec.id}.epub",
                    totalChapters = chapterCount,
                    coverFile = cover.name,
                    lastOpenedAt = openedAt,
                    addedAt = BASE_OPENED_AT - (books.size - index) * 86_400_000L,
                )
            }

            // Avoid import work and seed the LRC status shown by the home hero.
            check(prefs.edit()
                .putBoolean(PREF_COVER_POLICY_DONE, true)
                .putString(LRC_TITLE_KEY, HOME_LRC_STATUS)
                .putString(LRC_CONTENT_KEY, "")
                .commit()) { "Could not seed the home LRC status" }
            runBlocking {
                store.setSortMode("recent")
                store.updateLibrary { items }
            }
            return RestoreState(originalLibrary, originalSort, originalPrefs, coverFiles.toList())
        } catch (t: Throwable) {
            coverFiles.forEach { it.delete() }
            throw t
        }
    }

    fun restore(context: Context, state: RestoreState) {
        val appContext = context.applicationContext
        val store = AppStore(appContext)
        runBlocking {
            store.updateLibrary { state.library }
            store.setSortMode(state.sortMode)
        }
        restorePreferences(
            appContext.getSharedPreferences("reading_stats", Context.MODE_PRIVATE),
            state.preferences,
        )
        state.coverFiles.forEach { it.delete() }
    }

    private fun restorePreferences(prefs: SharedPreferences, original: Map<String, *>) {
        val editor = prefs.edit().clear()
        for ((key, value) in original) {
            when (value) {
                is String -> editor.putString(key, value)
                is Boolean -> editor.putBoolean(key, value)
                is Int -> editor.putInt(key, value)
                is Long -> editor.putLong(key, value)
                is Float -> editor.putFloat(key, value)
                is Set<*> -> editor.putStringSet(key, value.filterIsInstance<String>().toSet())
            }
        }
        check(editor.commit()) { "Could not restore the original QA preferences" }
    }

    private fun createCover(file: File, spec: BookSpec, index: Int) {
        val coverHeight = if (spec.squareCover) COVER_WIDTH else COVER_HEIGHT
        val bitmap = Bitmap.createBitmap(COVER_WIDTH, coverHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        if (spec.squareCover) canvas.scale(1f, COVER_WIDTH.toFloat() / COVER_HEIGHT)
        val gray = intArrayOf(244, 220, 236, 208, 248, 224, 232, 214, 242, 216, 238, 206, 230)[index]
        val paper = Color.rgb(gray, gray, gray)
        val inkGray = 32
        val ink = Color.rgb(inkGray, inkGray, inkGray)
        canvas.drawColor(paper)

        val frame = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ink
            style = Paint.Style.STROKE
            strokeWidth = 7f
        }
        canvas.drawRect(RectF(28f, 28f, 572f, 872f), frame)
        canvas.drawLine(56f, 102f, 544f, 102f, frame)
        canvas.drawLine(56f, 798f, 544f, 798f, frame)

        val title = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ink
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create("serif", Typeface.BOLD)
        }
        val author = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ink
            textAlign = Paint.Align.CENTER
            textSize = 38f
            typeface = Typeface.create("serif", Typeface.NORMAL)
        }

        when (spec.layout) {
            CoverLayout.VERTICAL -> {
                title.textSize = 58f
                val chars = spec.title.toList()
                val step = 62f
                val start = 440f - (chars.size - 1) * step / 2f
                chars.forEachIndexed { i, char -> canvas.drawText(char.toString(), 300f, start + i * step, title) }
                canvas.drawText(spec.author, 300f, 755f, author)
            }
            CoverLayout.BAND -> {
                val band = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink }
                canvas.drawRect(56f, 292f, 544f, 512f, band)
                title.color = paper
                title.textSize = minOf(58f, 430f / spec.title.length.coerceAtLeast(1))
                canvas.drawText(spec.title, 300f, 425f, title)
                author.color = ink
                canvas.drawText(spec.author, 300f, 690f, author)
            }
            CoverLayout.FRAMED -> {
                val inner = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = ink
                    style = Paint.Style.STROKE
                    strokeWidth = 4f
                }
                canvas.drawRoundRect(RectF(84f, 218f, 516f, 674f), 24f, 24f, inner)
                title.textSize = minOf(54f, 344f / spec.title.length.coerceAtLeast(1))
                canvas.drawText(spec.title, 300f, 455f, title)
                canvas.drawText("古典名著", 300f, 548f, author)
                canvas.drawText(spec.author, 300f, 728f, author)
            }
            CoverLayout.RIBBON -> {
                val ribbon = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink }
                canvas.drawRect(104f, 182f, 258f, 716f, ribbon)
                title.color = paper
                title.textSize = 52f
                val chars = spec.title.toList()
                val step = 56f
                val start = 448f - (chars.size - 1) * step / 2f
                chars.forEachIndexed { i, char -> canvas.drawText(char.toString(), 181f, start + i * step, title) }
                author.color = ink
                canvas.drawText("古典名著", 389f, 404f, author)
                canvas.drawText(spec.author, 389f, 482f, author)
            }
        }

        file.parentFile?.mkdirs()
        FileOutputStream(file).use { output ->
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) { "Could not encode ${file.name}" }
        }
        bitmap.recycle()
    }
}
