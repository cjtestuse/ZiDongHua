package com.xm.zidonghua.core.detectionmodels.text.data

import java.io.File

/** Reject incomplete packages before passing data to native NCNN. Native loading is checked separately. */
internal fun validateRecognitionFiles(directory: File) {
    val required = setOf(OCR_RECOGNITION_MODEL_FILE, OCR_RECOGNITION_MODEL_PARAMS_FILE, OCR_RECOGNITION_MODEL_DICTIONARY_FILE)
    require(directory.listFiles().orEmpty().filter { it.isFile }.map { it.name }.toSet() in
        setOf(required, required + "model.json")) { "Unexpected model files" }
    require(File(directory, OCR_RECOGNITION_MODEL_FILE).length() in 1..MAX_MODEL_ARCHIVE_BYTES)
    val param = File(directory, OCR_RECOGNITION_MODEL_PARAMS_FILE)
    require(param.length() in 1..2_000_000)
    val lines = param.readLines()
    require(lines.firstOrNull()?.trim() == "7767517")
    val sizes = lines.getOrNull(1)?.trim()?.split(Regex("\\s+"))?.mapNotNull { it.toIntOrNull() }.orEmpty()
    require(sizes.size == 2 && sizes.all { it in 1..100_000 })
    require(lines.drop(2).any { it.trim().split(Regex("\\s+")).contains("in0") })
    require(lines.drop(2).any { it.trim().split(Regex("\\s+")).contains("out0") })
    val dictionary = File(directory, OCR_RECOGNITION_MODEL_DICTIONARY_FILE)
    require(dictionary.length() in 1..2_000_000)
    val decoder = Charsets.UTF_8.newDecoder().onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
    val tokens = decoder.decode(java.nio.ByteBuffer.wrap(dictionary.readBytes())).toString().removePrefix("\uFEFF").lines()
        .let { if (it.lastOrNull() == "") it.dropLast(1) else it }
    require(tokens.size in 1..100_000 && tokens.all { it.isNotEmpty() && it.length <= 64 && '\u0000' !in it })
}
