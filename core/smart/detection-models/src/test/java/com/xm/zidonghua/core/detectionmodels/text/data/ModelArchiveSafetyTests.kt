package com.xm.zidonghua.core.detectionmodels.text.data

import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ModelArchiveSafetyTests {
    @get:Rule val folder = TemporaryFolder()

    private fun archive(vararg entries: Pair<String, ByteArray>): File = folder.newFile().also { file ->
        ZipOutputStream(file.outputStream()).use { zip ->
            entries.forEach { (name, bytes) ->
                zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry()
            }
        }
    }

    @Test fun `streamed expansion exceeding the byte limit is rejected`() = runTest {
        val zip = archive("model/rec.ncnn.bin" to ByteArray(8192))
        try {
            extractRecognitionModel(zip, folder.newFolder(), maxBytes = 4096)
            fail("Oversized expansion accepted")
        } catch (_: IllegalArgumentException) { }
    }

    @Test fun `duplicate flattened names and traversal names are rejected`() = runTest {
        for (names in listOf(listOf("a/dict.txt", "b/dict.txt"), listOf("../dict.txt"), listOf("/dict.txt"))) {
            val zip = archive(*names.map { it to byteArrayOf(1) }.toTypedArray())
            try {
                extractRecognitionModel(zip, folder.newFolder())
                fail("Invalid archive accepted")
            } catch (_: IllegalArgumentException) { }
        }
    }

    @Test fun `entry limits and cumulative bytes apply across all files`() = runTest {
        val zip = archive("a" to ByteArray(4), "b" to ByteArray(4))
        for ((bytes, entries) in listOf(6L to 4, 100L to 1)) {
            try {
                extractRecognitionModel(zip, folder.newFolder(), maxBytes = bytes, maxEntries = entries)
                fail("Archive limit ignored")
            } catch (_: IllegalArgumentException) { }
        }
        val destination = folder.newFolder()
        extractRecognitionModel(zip, destination, maxBytes = 8, maxEntries = 2)
        assertEquals(8L, destination.listFiles()!!.sumOf { it.length() })
    }

    @Test fun `forged directory data cannot bypass the expansion limit`() = runTest {
        val zip = archive("model/" to ByteArray(8192))
        try {
            extractRecognitionModel(zip, folder.newFolder(), maxBytes = 4)
            fail("Directory payload accepted")
        } catch (_: IllegalArgumentException) { }
        val empty = archive("model/" to ByteArray(0), "model/dict.txt" to byteArrayOf(1))
        val destination = folder.newFolder()
        extractRecognitionModel(empty, destination)
        assertEquals(1L, destination.resolve("dict.txt").length())
    }
}
