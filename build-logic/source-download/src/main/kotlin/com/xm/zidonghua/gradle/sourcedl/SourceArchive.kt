/* Copyright (C) 2026 ZiDongHua contributors. SPDX-License-Identifier: GPL-3.0-or-later */
package com.xm.zidonghua.gradle.sourcedl

import java.io.File
import java.security.MessageDigest

internal fun verifySourceArchive(file: File, expectedSha256: String) {
    require(expectedSha256.matches(Regex("[0-9a-f]{64}"))) { "Invalid source archive SHA-256" }
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val size = input.read(buffer)
            if (size < 0) break
            digest.update(buffer, 0, size)
        }
    }
    val actual = digest.digest().joinToString("") { "%02x".format(it) }
    check(actual == expectedSha256) { "Source archive checksum mismatch" }
}

internal fun sourceEntryTarget(root: File, entry: String): File {
    val target = File(root, entry).canonicalFile
    val directory = root.canonicalFile
    require(entry.isNotEmpty() && !entry.contains('\\') && !File(entry).isAbsolute &&
        target != directory && target.toPath().startsWith(directory.toPath())) { "Unsafe source archive entry" }
    return target
}
