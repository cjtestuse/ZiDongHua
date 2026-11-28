package com.xm.zidonghua.settings.models

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.xm.zidonghua.core.detectionmodels.text.*
import com.xm.zidonghua.core.detectionmodels.text.domain.*
import com.xm.zidonghua.core.domain.IRepository
import com.xm.zidonghua.core.domain.ext.allConditions
import com.xm.zidonghua.core.domain.model.condition.ScreenCondition
import com.xm.zidonghua.core.processing.domain.SmartProcessingRepository
import com.xm.zidonghua.feature.smart.config.domain.EditionRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import javax.inject.Inject

data class ModelsUiState(
    val busy: Boolean = false,
    val validating: Boolean = false,
    val prepared: PreparedOCRModel? = null,
    val alphabet: OCRAlphabet? = null,
    val error: ModelFailure? = null,
    val success: Boolean = false,
)

@HiltViewModel
class OCRModelsViewModel @Inject constructor(
    private val repository: OCRModelsRepository,
    private val scenarios: IRepository,
    private val edition: EditionRepository,
    private val processing: SmartProcessingRepository,
    private val validator: OCRModelValidator,
) : ViewModel() {
    val models = repository.recognitionModels.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())
    private val mutableState = MutableStateFlow(ModelsUiState())
    val state = mutableState.asStateFlow()
    fun refresh() = repository.refreshOcrModels()
    fun mayChoose(): Boolean {
        if (state.value.busy || state.value.prepared != null) return false
        if (processing.isRunning()) { mutableState.value = ModelsUiState(error = ModelFailure.BUSY); return false }
        return true
    }
    fun selected(uri: Uri?) {
        if (uri == null || !mayChoose()) return
        mutableState.value = ModelsUiState(busy = true)
        viewModelScope.launch {
            try {
                val prepared = repository.prepareImport(uri)
                mutableState.value = ModelsUiState(prepared = prepared, alphabet = prepared.alphabet)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { mutableState.value = ModelsUiState(error = reason(failure)) }
        }
    }
    fun chooseLanguage(alphabet: OCRAlphabet) { mutableState.value = state.value.copy(alphabet = alphabet) }
    fun discard() {
        val prepared = state.value.prepared ?: return
        mutableState.value = ModelsUiState()
        viewModelScope.launch { repository.discardImport(prepared) }
    }
    fun install() {
        val prepared = state.value.prepared ?: return
        val alphabet = state.value.alphabet ?: return
        if (state.value.busy) return
        mutableState.value = state.value.copy(busy = true, validating = true)
        viewModelScope.launch {
            try {
                if (processing.isRunning()) throw ModelException(ModelFailure.BUSY)
                repository.installImport(prepared, alphabet, validator::validate)
                mutableState.value = ModelsUiState(success = true)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { mutableState.value = ModelsUiState(error = reason(failure)) }
            finally { withContext(NonCancellable) { repository.discardImport(prepared) } }
        }
    }
    fun remove(alphabet: OCRAlphabet) {
        if (state.value.busy) return
        mutableState.value = ModelsUiState(busy = true)
        viewModelScope.launch {
            try {
                if (processing.isRunning()) throw ModelException(ModelFailure.BUSY)
                repository.removeImported(alphabet) {
                    val saved = scenarios.allRules.first()
                    val draft = edition.editionState.getAllEditedEvents()
                    (saved + draft).none { rule -> rule.allConditions().any { condition ->
                        (condition is ScreenCondition.Text && condition.alphabet == alphabet) ||
                            (condition is ScreenCondition.Number && alphabet == OCRAlphabet.LATIN)
                    } }
                }
                mutableState.value = ModelsUiState(success = true)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { mutableState.value = ModelsUiState(error = reason(failure)) }
        }
    }
    fun consumed() { mutableState.value = state.value.copy(error = null, success = false) }
    private fun reason(error: Exception) = (error as? ModelException)?.reason ?: ModelFailure.STORAGE
    override fun onCleared() {
        state.value.prepared?.let { prepared -> CoroutineScope(Dispatchers.IO).launch { repository.discardImport(prepared) } }
        super.onCleared()
    }
}
