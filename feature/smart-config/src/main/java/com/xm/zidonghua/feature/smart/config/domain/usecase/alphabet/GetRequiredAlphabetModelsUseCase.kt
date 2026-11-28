/*
 * Copyright (C) 2026 Kevin Buzeau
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
package com.xm.zidonghua.feature.smart.config.domain.usecase.alphabet

import com.xm.zidonghua.core.detectionmodels.text.OCRModelsRepository
import com.xm.zidonghua.core.detectionmodels.text.domain.OCRAlphabet
import com.xm.zidonghua.core.detectionmodels.text.domain.OCRModel
import com.xm.zidonghua.core.domain.IRepository
import com.xm.zidonghua.core.domain.ext.getAllOCRAlphabets
import com.xm.zidonghua.core.detectionmodels.text.domain.OCRModelState
import com.xm.zidonghua.core.domain.model.condition.ScreenCondition
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import javax.inject.Inject

class GetRequiredAlphabetModelsUseCase @Inject constructor(
    private val smartRepository: IRepository,
    private val ocrModelsRepository: OCRModelsRepository,
) {

    operator fun invoke(scenarioId: Long): Flow<List<OCRModel.Recognition>> = smartRepository
        .getRulesFlow(scenarioId)
        .mapRequiredAlphabets()
        .mapModels(ocrModelsRepository.recognitionModels)

    private fun Flow<List<RuleEvent>>.mapRequiredAlphabets(): Flow<Set<OCRAlphabet>> =
        map { events -> events.getAllOCRAlphabets() }

    private fun Flow<Set<OCRAlphabet>>.mapModels(models: Flow<Set<OCRModel.Recognition>>): Flow<List<OCRModel.Recognition>> =
        combine(models) { requiredSet, modelList ->
            buildList {
                requiredSet.forEach { required ->
                    add(modelList.find { model -> model.alphabet == required }
                        ?: OCRModel.Recognition(OCRModelState.Unavailable, required))
                }
            }
        }
}
