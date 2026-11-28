package com.xm.zidonghua.core.detectionmodels.text

import android.net.Uri
import com.xm.zidonghua.core.detectionmodels.text.domain.OCRAlphabet
import com.xm.zidonghua.core.detectionmodels.text.domain.OCRModel
import kotlinx.coroutines.flow.Flow
import java.io.Closeable

data class PreparedOCRModel(val token: String, val alphabet: OCRAlphabet?, val sizeBytes: Long)
enum class ModelFailure { INVALID_ARCHIVE, INCOMPATIBLE, BUSY, REFERENCED, STORAGE, STALE_IMPORT }
class ModelException(val reason: ModelFailure, cause: Throwable? = null) : Exception(reason.name, cause),
    com.xm.zidonghua.core.base.diagnostics.DiagnosticFailure {
    override val diagnosticCode: Long get() = reason.ordinal.toLong()
    override val diagnosticReason: com.xm.zidonghua.core.base.diagnostics.DiagnosticReason
        get() = when (reason) {
            ModelFailure.BUSY -> com.xm.zidonghua.core.base.diagnostics.DiagnosticReason.BUSY
            ModelFailure.INVALID_ARCHIVE, ModelFailure.INCOMPATIBLE -> com.xm.zidonghua.core.base.diagnostics.DiagnosticReason.INVALID_CONFIGURATION
            ModelFailure.REFERENCED -> com.xm.zidonghua.core.base.diagnostics.DiagnosticReason.LIMIT_REACHED
            ModelFailure.STALE_IMPORT -> com.xm.zidonghua.core.base.diagnostics.DiagnosticReason.STALE_SESSION
            ModelFailure.STORAGE -> com.xm.zidonghua.core.base.diagnostics.DiagnosticReason.MISSING_RESOURCE
        }
}

interface OCRModelsRepository {
    val recognitionModels: Flow<Set<OCRModel.Recognition>>
    fun refreshOcrModels()
    suspend fun getDetectionModel(): OCRModel.Detection?
    suspend fun getRecognitionModel(alphabet: OCRAlphabet): OCRModel.Recognition?
    suspend fun getRecognitionModelPath(alphabet: OCRAlphabet): String?
    suspend fun prepareImport(uri: Uri): PreparedOCRModel
    suspend fun discardImport(prepared: PreparedOCRModel)
    suspend fun installImport(prepared: PreparedOCRModel, alphabet: OCRAlphabet,
        validate: suspend (detectionPath: String, recognitionPath: String, alphabet: OCRAlphabet) -> Boolean)
    suspend fun removeImported(alphabet: OCRAlphabet, mayRemove: suspend () -> Boolean)
    /** Held by execution, including paused step debugging and nested scene calls. */
    suspend fun acquireModelUsage(): Closeable = Closeable {}
}
