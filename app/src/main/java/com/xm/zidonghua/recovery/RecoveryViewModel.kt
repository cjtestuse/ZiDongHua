package com.xm.zidonghua.recovery

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.xm.zidonghua.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class RecoveryOperation { IDLE, CHOOSING, EXPORTING, RETRYING, RESETTING }
internal data class RecoveryUiState(val loading: Boolean = true, val failure: StartupFailure? = null,
    val goMain: Boolean = false, val operation: RecoveryOperation = RecoveryOperation.IDLE, val message: Int? = null)

/** Deliberately has no Hilt/Room/settings dependencies, including for exporting across rotation. */
internal class RecoveryViewModel(application: Application) : AndroidViewModel(application) {
    private val store = StartupFailureStore(application)
    private val mutable = MutableStateFlow(RecoveryUiState())
    val state = mutable.asStateFlow()
    private var initialized = false

    fun initialize(manual: Boolean, fallback: StartupFailureReason?) {
        if (initialized) return
        initialized = true
        viewModelScope.launch {
            val failure = withContext(Dispatchers.IO) { store.recoverSystemExit(getApplication()) }
                ?: fallback?.let { StartupFailure(System.currentTimeMillis(), it) }
            mutable.value = RecoveryUiState(loading = false, failure = failure,
                goMain = !manual && fallback == null && failure == null)
        }
    }

    fun reload(manual: Boolean, fallback: StartupFailureReason?) {
        if (state.value.operation != RecoveryOperation.IDLE) return
        initialized = false
        initialize(manual, fallback)
    }

    fun retry() {
        if (state.value.operation != RecoveryOperation.IDLE) return
        mutable.value = state.value.copy(operation = RecoveryOperation.RETRYING, message = null)
        viewModelScope.launch {
            val acknowledged = withContext(Dispatchers.IO) {
                val pending = store.pending()
                if (pending != null && pending.timestampMs != state.value.failure?.timestampMs) false
                else store.acknowledge(pending)
            }
            mutable.value = if (acknowledged) state.value.copy(goMain = true, operation = RecoveryOperation.IDLE)
                else state.value.copy(operation = RecoveryOperation.IDLE, message = R.string.recovery_retry_failed)
        }
    }

    fun beginChoosing(): Boolean {
        if (state.value.operation != RecoveryOperation.IDLE) return false
        mutable.value = state.value.copy(operation = RecoveryOperation.CHOOSING, message = null)
        return true
    }
    fun fileSelectionFailed() { mutable.value = state.value.copy(operation = RecoveryOperation.IDLE, message = R.string.diagnostics_export_failed) }
    fun fileSelected(uri: Uri?) {
        // After process recreation, SAF may return before the asynchronous failure check finishes.
        // Wait for that check so it cannot replace an active export's state or its failure details.
        if (state.value.loading) {
            viewModelScope.launch { state.first { !it.loading }; fileSelected(uri) }
            return
        }
        if (state.value.operation in setOf(RecoveryOperation.EXPORTING, RecoveryOperation.RESETTING, RecoveryOperation.RETRYING)) return
        if (uri == null) { mutable.value = state.value.copy(operation = RecoveryOperation.IDLE); return }
        mutable.value = state.value.copy(operation = RecoveryOperation.EXPORTING, message = null)
        viewModelScope.launch {
            try {
                RecoveryDiagnosticsExporter(getApplication()).export(uri, state.value.failure)
                mutable.value = state.value.copy(operation = RecoveryOperation.IDLE, message = R.string.diagnostics_exported)
            } catch (cancelled: CancellationException) { throw cancelled }
              catch (_: Exception) { fileSelectionFailed() }
        }
    }
    fun beginReset(): Boolean {
        if (state.value.operation != RecoveryOperation.IDLE) return false
        mutable.value = state.value.copy(operation = RecoveryOperation.RESETTING, message = null)
        return true
    }
    fun resetFailed() { mutable.value = state.value.copy(operation = RecoveryOperation.IDLE, message = R.string.recovery_reset_failed) }
    fun launchFailed() { mutable.value = state.value.copy(goMain = false, message = R.string.recovery_retry_failed) }
}
