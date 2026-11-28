/*
 * Copyright (C) 2024 Kevin Buzeau
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package com.xm.zidonghua.scenarios.creation

import android.content.Context

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope

import com.xm.zidonghua.R
import com.xm.zidonghua.core.base.identifier.DATABASE_ID_INSERTION
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.display.config.DisplayConfigManager
import com.xm.zidonghua.core.domain.IRepository
import com.xm.zidonghua.core.domain.model.scenario.Scenario
import com.xm.zidonghua.core.processing.domain.DETECTION_QUALITY_MIN
import com.xm.zidonghua.scenarios.groups.ScenarioGroupFilter
import com.xm.zidonghua.scenarios.groups.ScenarioGroupTarget
import com.xm.zidonghua.scenarios.groups.ScenarioGroupingRepository

import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlin.math.floor
import kotlin.math.max

@HiltViewModel
class ScenarioCreationViewModel @Inject constructor(
    @ApplicationContext context: Context,
    private val smartRepository: IRepository,
    private val displayConfigManager: DisplayConfigManager,
    private val groupingRepository: ScenarioGroupingRepository,
) : ViewModel() {
    private val defaultGroupName = context.getString(R.string.default_group_name)
    private var saveMode: ScenarioSaveMode = ScenarioSaveMode.Create

    private val _name: MutableStateFlow<String?> =
        MutableStateFlow(context.getString(R.string.default_scenario_name))
    val name: Flow<String> = _name
        .map { it ?: "" }
        .take(1)
    val nameError: Flow<Boolean> = _name
        .map { it.isNullOrBlank() }

    val availableGroups: StateFlow<List<String>> =
        groupingRepository.groups
            .map { groups -> (groups + defaultGroupName).distinctBy { it.lowercase() } }
            .stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(5_000),
                emptyList(),
            )

    private val _selectedGroupName = MutableStateFlow<String?>(null)
    val selectedGroupName: Flow<String> = _selectedGroupName.map { it ?: defaultGroupName }
    private val currentGroupName: String get() = _selectedGroupName.value ?: defaultGroupName
    private var initialGroupNameOverride: String? = null

    private val canBeCreated: Flow<Boolean> = _name.map { name -> !name.isNullOrBlank() }
    private val _creationState: MutableStateFlow<CreationState> =
        MutableStateFlow(CreationState.CONFIGURING)
    val creationState: Flow<CreationState> = _creationState.combine(canBeCreated) { state, valid ->
        if (state == CreationState.CONFIGURING && !valid) CreationState.CONFIGURING_INVALID
        else state
    }

    init {
        viewModelScope.launch {
            val groups = availableGroups.first { it.isNotEmpty() }
            val storedGroup = (groupingRepository.selectedFilter.first() as? ScenarioGroupFilter.Group)?.name
            // A selection made by the caller or the user always wins over this asynchronous read.
            _selectedGroupName.compareAndSet(null, groups.firstOrNull { it == storedGroup } ?: defaultGroupName)
        }

        viewModelScope.launch {
            availableGroups.collect { groups ->
                if (groups.isEmpty()) return@collect
                val selected = _selectedGroupName.value ?: return@collect
                if (groups.none { it.equals(selected, ignoreCase = true) }) {
                    _selectedGroupName.compareAndSet(selected, defaultGroupName)
                }
            }
        }
    }

    fun setName(newName: String?) {
        _name.value = newName
    }


    fun setEditionScenario(
        scenarioId: Long,
        scenarioName: String,
        groupName: String?,
    ) {
        saveMode = ScenarioSaveMode.Edit(
            scenarioId = scenarioId,
        )
        _name.value = scenarioName
        groupName?.let(::setInitialGroup)
    }

    fun setInitialGroup(groupName: String) {
        initialGroupNameOverride = groupName
        _selectedGroupName.value = groupName
    }

    fun setSelectedGroup(groupName: String) {
        initialGroupNameOverride = null
        _selectedGroupName.value = groupName
    }

    val saveErrors = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    fun saveScenario() {
        if (isInvalidForCreation() || _creationState.value != CreationState.CONFIGURING) return

        _creationState.value = CreationState.CREATING
        viewModelScope.launch(Dispatchers.IO) {
            val saveSuccess = try { when (val mode = saveMode) {
                ScenarioSaveMode.Create -> createSmartScenario()
                is ScenarioSaveMode.Edit -> updateSmartScenario(mode.scenarioId)
            }

            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                false
            }

            if (saveSuccess) {
                groupingRepository.selectFilter(ScenarioGroupFilter.Group(currentGroupName))
                _creationState.value = CreationState.SAVED
            } else {
                _creationState.value = CreationState.CONFIGURING
                saveErrors.tryEmit(Unit)
            }
        }
    }

    private suspend fun createSmartScenario(): Boolean {
        val scenarioId = smartRepository.addScenario(
            Scenario(
                id = Identifier(databaseId = DATABASE_ID_INSERTION, tempId = 0L),
                name = _name.value!!.trim(),
                detectionQuality = getDefaultDetectionQuality(),
                randomize = false,
                createdAtMs = System.currentTimeMillis(),
            )
        )
        check(scenarioId > 0)
        groupingRepository.assignGroup(
            ScenarioGroupTarget(scenarioId = scenarioId),
            currentGroupName,
        )
        return true
    }



    private suspend fun updateSmartScenario(scenarioId: Long): Boolean {
        val scenario = smartRepository.getScenario(scenarioId) ?: return false
        val updateSuccess = smartRepository.updateScenario(
            scenario = scenario.copy(name = _name.value!!.trim()),
            events = smartRepository.getRulesFlow(scenarioId).first(),
            counters = smartRepository.getCounters(scenarioId),
        )
        if (!updateSuccess) return false

        groupingRepository.assignGroup(
            ScenarioGroupTarget(scenarioId = scenarioId),
            currentGroupName,
        )
        return true
    }

    private fun getDefaultDetectionQuality(): Int {
        val displaySize = displayConfigManager.displayConfig.sizePx
        val biggestScreenSideSize: Int = max(displaySize.x, displaySize.y)

        return max(
            DETECTION_QUALITY_MIN.toInt(),
            floor(biggestScreenSideSize / DEFAULT_DETECTION_QUALITY_RATIO).toInt(),
        )
    }

    private fun isInvalidForCreation(): Boolean = _name.value.isNullOrBlank()
}


enum class CreationState {
    CONFIGURING_INVALID,
    CONFIGURING,
    CREATING,
    SAVED,
}

private sealed interface ScenarioSaveMode {
    data object Create : ScenarioSaveMode

    data class Edit(
        val scenarioId: Long,
    ) : ScenarioSaveMode
}

private const val DEFAULT_DETECTION_QUALITY_RATIO = 2.05
