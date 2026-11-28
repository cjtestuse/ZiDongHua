package com.xm.zidonghua.core.processing.domain.model

/** A transient single-condition preview, including time spent recognizing it. */
data class ConditionTestResult(
    val result: ProcessedConditionResult.Screen,
    val processingDurationMs: Long = 0,
)
