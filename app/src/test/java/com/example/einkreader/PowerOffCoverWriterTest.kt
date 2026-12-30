package com.example.einkreader

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PowerOffCoverWriterTest {
    @Test fun repeatedTriggersOverwriteTheSameUriAndKeepOneLatestFile() {
        val dir = createTempDir(prefix = "power-cover-")
        try {
            val media = FakeMedia()
            val source = File(dir, "cover.png")
            source.writeBytes(byteArrayOf(1, 2, 3))
            val first = PowerOffCoverWriter.write(source, media)

            source.writeBytes(byteArrayOf(9, 8, 7, 6))
            val second = PowerOffCoverWriter.write(source, media)

            assertEquals(first.uri, second.uri)
            assertEquals(1, media.entries.size)
            assertArrayEquals(byteArrayOf(9, 8, 7, 6), media.entries.single().bytes.toByteArray())
            assertEquals(listOf("wt", "wt"), media.modes)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun numberedDuplicatesAreRemovedAndDeleteCountIsReported() {
        val dir = createTempDir(prefix = "power-cover-")
        try {
            val media = FakeMedia().apply {
                add("power-off-cover.png", "content://covers/1", byteArrayOf(0))
                add("power-off-cover (1).png", "content://covers/2", byteArrayOf(1))
                add("power-off-cover-2.png", "content://covers/3", byteArrayOf(2))
            }
            val source = File(dir, "cover.png").apply { writeBytes(byteArrayOf(4, 5)) }
            val result = PowerOffCoverWriter.write(source, media)

            assertEquals(2, result.deleted)
            assertEquals(2, media.deleted)
            assertEquals(listOf("power-off-cover.png"), media.entries.map { it.name })
            assertTrue(media.modes.contains("wt"))
        } finally {
            dir.deleteRecursively()
        }
    }

    private class FakeMedia : PowerOffCoverMedia {
        data class Stored(val name: String, val uri: String, val bytes: ByteArrayOutputStream)
        val entries = mutableListOf<Stored>()
        val modes = mutableListOf<String>()
        var deleted = 0

        fun add(name: String, uri: String, bytes: ByteArray) {
            entries += Stored(name, uri, ByteArrayOutputStream().apply { write(bytes) })
        }

        override fun findEntries() = entries.map { PowerOffCoverEntry(it.name, it.uri) }

        override fun insertBase(): String = "content://covers/new".also { uri ->
            entries += Stored(PowerOffCoverWriter.FILE_NAME, uri, ByteArrayOutputStream())
        }

        override fun delete(uri: String): Int {
            val removed = entries.removeAll { it.uri == uri }
            if (removed) deleted++
            return if (removed) 1 else 0
        }

        override fun openOutputStream(uri: String, mode: String): OutputStream? {
            modes += mode
            val item = entries.firstOrNull { it.uri == uri } ?: return null
            item.bytes.reset()
            return item.bytes
        }
    }
}
