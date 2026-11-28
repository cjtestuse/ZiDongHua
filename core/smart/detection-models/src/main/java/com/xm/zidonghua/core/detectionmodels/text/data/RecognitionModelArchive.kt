package com.xm.zidonghua.core.detectionmodels.text.data

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream

internal const val MAX_MODEL_ARCHIVE_BYTES = 128L * 1024 * 1024

/** Enforce limits on bytes actually expanded, including ZIP entries with no declared size. */
internal suspend fun extractRecognitionModel(
    archive: File,
    directory: File,
    maxBytes: Long = 256L * 1024 * 1024,
    maxEntries: Int = 32,
    onProgress: (Int) -> Unit = {},
) {
    val totalEntries = ZipFile(archive).use { it.size() }
    require(totalEntries in 1..maxEntries) { "Invalid model entry count" }
    var processed = 0
    var expanded = 0L
    val names = mutableSetOf<String>()
    ZipInputStream(archive.inputStream().buffered()).use { zip ->
        while (true) {
            currentCoroutineContext().ensureActive()
            val entry = zip.nextEntry ?: break
            require(++processed <= maxEntries)
            require(entry.name.split('/').none { it == ".." } && !entry.name.startsWith('/') && '\\' !in entry.name)
            if (entry.isDirectory) {
                // closeEntry() drains the entry. A forged directory payload must not bypass
                // the expanded-byte limit while draining gigabytes of compressed padding.
                require(zip.read() == -1) { "Model directory contains unexpected data" }
            } else {
                val name = entry.name.substringAfterLast('/')
                require(name.matches(Regex("[A-Za-z0-9_.-]+")) && name != "." && names.add(name))
                require(entry.size <= maxBytes - expanded)
                File(directory, name).outputStream().use { output ->
                    val buffer = ByteArray(8192)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = zip.read(buffer)
                        if (count < 0) break
                        expanded += count
                        require(expanded <= maxBytes) { "Model extraction exceeds limit" }
                        output.write(buffer, 0, count)
                    }
                }
            }
            zip.closeEntry()
            onProgress((processed * 100 / totalEntries).coerceAtMost(100))
        }
    }
    require(processed == totalEntries)
}
