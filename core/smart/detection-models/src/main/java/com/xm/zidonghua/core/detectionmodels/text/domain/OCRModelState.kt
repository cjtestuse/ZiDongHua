package com.xm.zidonghua.core.detectionmodels.text.domain

sealed class OCRModelState {
    data object Unavailable : OCRModelState()
    data class Installed(
        val path: String,
        val imported: Boolean = false,
        val sizeBytes: Long = 0,
    ) : OCRModelState()
}
