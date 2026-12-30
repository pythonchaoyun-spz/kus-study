package com.example.einkreader

import android.content.ContentResolver
import android.content.ContentValues
import android.net.Uri
import android.provider.MediaStore
import java.io.File
import java.io.OutputStream

internal data class PowerOffCoverEntry(val name: String, val uri: String)

internal interface PowerOffCoverMedia {
    fun findEntries(): List<PowerOffCoverEntry>
    fun insertBase(): String?
    fun delete(uri: String): Int
    fun openOutputStream(uri: String, mode: String): OutputStream?
}

internal data class PowerOffCoverWriteResult(val uri: String, val deleted: Int, val bytes: Long)

/** One stable Pictures/EinkReader/power-off-cover.png target; repeated opens replace its contents. */
internal object PowerOffCoverWriter {
    const val FILE_NAME = "power-off-cover.png"
    private val candidateName = Regex("power-off-cover(?:\\s*\\(\\d+\\)|-\\d+)?\\.png", RegexOption.IGNORE_CASE)

    fun write(source: File, media: PowerOffCoverMedia): PowerOffCoverWriteResult {
        require(source.isFile) { "Cover source does not exist: ${source.name}" }
        val candidates = media.findEntries().filter { candidateName.matches(it.name) }
        val existing = candidates.firstOrNull { it.name.equals(FILE_NAME, ignoreCase = true) }
        val target = existing?.uri ?: media.insertBase()
            ?: error("Could not create $FILE_NAME in Pictures/EinkReader")

        var deleted = 0
        candidates.filter { it.uri != target }.forEach { deleted += media.delete(it.uri) }
        val bytes = source.length()
        media.openOutputStream(target, "wt")?.use { output -> source.inputStream().use { it.copyTo(output) } }
            ?: error("Could not open power-off cover output stream")
        return PowerOffCoverWriteResult(target, deleted, bytes)
    }
}

internal class AndroidPowerOffCoverMedia(private val resolver: ContentResolver) : PowerOffCoverMedia {
    private val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI

    override fun findEntries(): List<PowerOffCoverEntry> {
        val projection = arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME)
        val selection = "${MediaStore.Images.Media.DISPLAY_NAME} LIKE ? AND ${MediaStore.Images.Media.RELATIVE_PATH} = ?"
        val args = arrayOf("power-off-cover%", "Pictures/EinkReader/")
        val found = mutableListOf<PowerOffCoverEntry>()
        resolver.query(collection, projection, selection, args, null)?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            val nameColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
            while (cursor.moveToNext()) {
                val id = cursor.getLong(idColumn)
                found += PowerOffCoverEntry(cursor.getString(nameColumn), Uri.withAppendedPath(collection, id.toString()).toString())
            }
        }
        return found
    }

    override fun insertBase(): String? {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, PowerOffCoverWriter.FILE_NAME)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/EinkReader")
        }
        return resolver.insert(collection, values)?.toString()
    }

    override fun delete(uri: String): Int = resolver.delete(Uri.parse(uri), null, null)

    override fun openOutputStream(uri: String, mode: String): OutputStream? = resolver.openOutputStream(Uri.parse(uri), mode)
}
