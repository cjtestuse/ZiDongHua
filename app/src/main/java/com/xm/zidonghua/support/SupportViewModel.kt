package com.xm.zidonghua.support

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.xm.zidonghua.core.settings.domain.RecordingAccess
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

internal enum class SupportStage { WELCOME, THANKS, GIFT }
internal data class SupportState(
    val stage: SupportStage,
    val enabled: Boolean,
    val saving: Boolean = false,
    val failed: Boolean = false,
)

@HiltViewModel
internal class SupportViewModel @Inject constructor(
    private val access: RecordingAccess,
    private val saved: SavedStateHandle,
) : ViewModel() {
    private val mutableState = MutableStateFlow(SupportState(
        if (access.enabled.value) SupportStage.GIFT else
            SupportStage.entries.getOrElse(saved.get<Int>(STAGE) ?: 0) { SupportStage.WELCOME },
        access.enabled.value,
    ))
    val state: StateFlow<SupportState> = mutableState.asStateFlow()

    fun continueJourney() {
        val current = mutableState.value
        if (current.enabled || current.saving || current.stage == SupportStage.GIFT) return
        setStage(SupportStage.entries[current.stage.ordinal + 1])
    }

    /** Returns false at the first page, allowing the activity to finish normally. */
    fun back(): Boolean {
        val current = mutableState.value
        if (current.saving) return true
        if (current.enabled || current.stage == SupportStage.WELCOME) return false
        setStage(SupportStage.entries[current.stage.ordinal - 1])
        return true
    }

    fun activate() {
        val current = mutableState.value
        if (current.stage != SupportStage.GIFT || current.enabled || current.saving) return
        mutableState.value = current.copy(saving = true, failed = false)
        viewModelScope.launch {
            val success = try { access.enable() } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) { false }
            mutableState.value = mutableState.value.copy(enabled = success, saving = false, failed = !success)
        }
    }

    private fun setStage(stage: SupportStage) {
        saved[STAGE] = stage.ordinal
        mutableState.value = mutableState.value.copy(stage = stage, failed = false)
    }

    private companion object { const val STAGE = "support_stage" }
}
