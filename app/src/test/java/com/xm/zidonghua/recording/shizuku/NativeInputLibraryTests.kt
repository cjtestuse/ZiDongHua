package com.xm.zidonghua.recording.shizuku

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class NativeInputLibraryTests {
    @get:Rule val temp = TemporaryFolder()

    private fun apk(name: String, vararg abis: String): String = temp.newFile(name).apply {
        ZipOutputStream(outputStream()).use { zip -> for (abi in abis) {
            zip.putNextEntry(ZipEntry("lib/$abi/librecording_input.so")); zip.write(byteArrayOf(1)); zip.closeEntry()
        } }
    }.absolutePath

    @Test fun `split APK library is found when the base APK has no native code`() {
        val base = apk("base.apk")
        val split = apk("split.apk", "arm64-v8a", "armeabi-v7a")
        assertEquals(listOf("$split!/lib/arm64-v8a/librecording_input.so"), nativeLibraryCandidates(null, listOf(base, split), listOf("arm64-v8a")))
    }

    @Test fun `unreadable native directory falls back to the owning APK`() {
        val directory = temp.newFolder("native")
        File(directory, "librecording_input.so").writeBytes(byteArrayOf(1))
        val base = apk("base.apk", "arm64-v8a")
        val candidates = nativeLibraryCandidates(directory.path, listOf(base), listOf("arm64-v8a"))
        val attempts = mutableListOf<String>()
        assertTrue(tryNativeLibraryCandidates(candidates) { path ->
            attempts += path
            if (attempts.size == 1) throw UnsatisfiedLinkError("denied")
        })
        assertEquals(2, attempts.size)
        assertEquals("$base!/lib/arm64-v8a/librecording_input.so", attempts.last())
    }

    @Test fun `wrong architecture does not load a mismatched library`() {
        val base = apk("base.apk", "armeabi-v7a")
        assertTrue(nativeLibraryCandidates(null, listOf(base), listOf("arm64-v8a")).isEmpty())
        assertFalse(tryNativeLibraryCandidates(emptyList()) { fail("No compatible native library") })
    }

    @Test fun `all library load failures leave probe unavailable`() {
        assertFalse(tryNativeLibraryCandidates(listOf("native", "apk")) { throw UnsatisfiedLinkError() })
    }
}
