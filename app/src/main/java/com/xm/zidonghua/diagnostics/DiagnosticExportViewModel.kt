package com.xm.zidonghua.diagnostics

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class DiagnosticExportOperation { IDLE, CHOOSING, EXPORTING, CLEARING }
enum class DiagnosticResult { EXPORTED, CLEARED, EXPORT_FAILED, CLEAR_FAILED }
data class DiagnosticUiState(val operation: DiagnosticExportOperation = DiagnosticExportOperation.IDLE, val result: DiagnosticResult? = null)

@HiltViewModel
class DiagnosticExportViewModel @Inject constructor(private val repository: DiagnosticsRepository) : ViewModel() {
    private val mutableState = MutableStateFlow(DiagnosticUiState())
    val state = mutableState.asStateFlow()

    fun beginFileSelection(): Boolean {
        if (state.value.operation != DiagnosticExportOperation.IDLE) return false
        mutableState.value = DiagnosticUiState(DiagnosticExportOperation.CHOOSING)
        return true
    }

    fun fileSelectionFailed() { mutableState.value = DiagnosticUiState(result = DiagnosticResult.EXPORT_FAILED) }

    fun onFileSelected(uri: Uri?) {
        if (state.value.operation in setOf(DiagnosticExportOperation.EXPORTING, DiagnosticExportOperation.CLEARING)) return
        if (uri == null) { mutableState.value = DiagnosticUiState(); return }
        mutableState.value = DiagnosticUiState(DiagnosticExportOperation.EXPORTING)
        viewModelScope.launch {
            try {
                repository.export(uri)
                mutableState.value = DiagnosticUiState(result = DiagnosticResult.EXPORTED)
            } catch (cancelled: CancellationException) {
                mutableState.value = DiagnosticUiState()
                throw cancelled
            } catch (_: Exception) {
                mutableState.value = DiagnosticUiState(result = DiagnosticResult.EXPORT_FAILED)
            }
        }
    }

    fun clear() {
        if (state.value.operation != DiagnosticExportOperation.IDLE) return
        mutableState.value = DiagnosticUiState(DiagnosticExportOperation.CLEARING)
        viewModelScope.launch {
            try {
                repository.clear()
                mutableState.value = DiagnosticUiState(result = DiagnosticResult.CLEARED)
            } catch (cancelled: CancellationException) {
                mutableState.value = DiagnosticUiState()
                throw cancelled
            } catch (_: Exception) {
                mutableState.value = DiagnosticUiState(result = DiagnosticResult.CLEAR_FAILED)
            }
        }
    }

    fun consumeResult(result: DiagnosticResult) {
        if (state.value.result == result) mutableState.value = state.value.copy(result = null)
    }
}
