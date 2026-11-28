package com.xm.zidonghua.core.processing.data.processor

import com.xm.zidonghua.core.base.diagnostics.*

internal class AutomationExecutionException(
    override val diagnosticReason: DiagnosticReason,
    message: String,
) : IllegalStateException(message), DiagnosticFailure {
    override val diagnosticCode get() = diagnosticReason.code
}
