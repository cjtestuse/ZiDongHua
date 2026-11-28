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
package com.xm.zidonghua.scenarios.list.copy

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope

import com.xm.zidonghua.core.base.di.Dispatcher
import com.xm.zidonghua.core.base.di.HiltCoroutineDispatchers.IO
import com.xm.zidonghua.core.base.di.HiltCoroutineDispatchers.Main
import com.xm.zidonghua.core.domain.IRepository

import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

@HiltViewModel
class ScenarioCopyViewModel @Inject constructor(
    @param:Dispatcher(Main) private val mainDispatcher: CoroutineDispatcher,
    @param:Dispatcher(IO) private val ioDispatcher: CoroutineDispatcher,
    private val smartRepository: IRepository,
    private val groupingRepository: com.xm.zidonghua.scenarios.groups.ScenarioGroupingRepository,
) : ViewModel() {

    private val copyName: MutableStateFlow<String?> = MutableStateFlow(null)
    val copyNameError: Flow<Boolean> = copyName
        .map { it.isNullOrBlank() }

    fun setCopyName(name: String) {
        copyName.value = name
    }

    private val _isCopying = MutableStateFlow(false)
    val isCopying = _isCopying.asStateFlow()
    val copyErrors = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    fun copyScenario(scenarioId: Long, onCompleted: () -> Unit) {
        val name = copyName.value?.trim()
        if (name.isNullOrBlank() || _isCopying.value) return
        _isCopying.value = true

        viewModelScope.launch(ioDispatcher) {
            try {
            val copiedId = smartRepository.addScenarioCopy(scenarioId, name)

            checkNotNull(copiedId) { "Source scene is missing" }
            val original = com.xm.zidonghua.scenarios.groups.ScenarioGroupTarget(scenarioId)
            val group = groupingRepository.assignments.first()[original.toStorageKey()]
            groupingRepository.assignGroup(original.copy(scenarioId = copiedId), group)
            withContext(mainDispatcher) {
                onCompleted()
            }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                copyErrors.tryEmit(Unit)
            } finally {
                _isCopying.value = false
            }
        }
    }
}
