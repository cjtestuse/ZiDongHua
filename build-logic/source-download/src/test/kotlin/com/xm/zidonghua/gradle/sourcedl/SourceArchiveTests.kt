/* Copyright (C) 2026 ZiDongHua contributors. SPDX-License-Identifier: GPL-3.0-or-later */
package com.xm.zidonghua.gradle.sourcedl

import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class SourceArchiveTests {
    @Test fun checksumRejectsTamperedOrUnpinnedArchives() {
        val file = Files.createTempFile("source-archive", ".zip").toFile()
        try {
            file.writeText("abc")
            verifySourceArchive(file, "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")
            file.appendText("tampered")
            assertTrue(runCatching { verifySourceArchive(file, "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad") }.isFailure)
            assertTrue(runCatching { verifySourceArchive(file, "") }.isFailure)
        } finally { file.delete() }
    }
    @Test fun extractionRejectsEscapesAndPreservesNestedSources() {
        val root = Files.createTempDirectory("source-extraction").toFile()
        try {
            assertEquals(root.resolve("src/file.cpp").canonicalFile, sourceEntryTarget(root, "src/file.cpp"))
            for (entry in listOf("../escape", "src/../../escape", "/absolute", "C:\\escape", "", "."))
                assertTrue(entry, runCatching { sourceEntryTarget(root, entry) }.isFailure)
        } finally { root.deleteRecursively() }
    }
}
