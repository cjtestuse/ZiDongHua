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
package com.xm.zidonghua.feature.smart.config.ui.condition.screen

import android.content.Context
import android.graphics.PointF
import android.graphics.Rect
import androidx.annotation.ColorInt
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.xm.zidonghua.core.domain.model.condition.ScreenCondition
import com.xm.zidonghua.core.domain.model.scenario.Scenario
import com.xm.zidonghua.feature.smart.config.domain.EditionRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** Creates screen conditions for the shared rule editor. */
class ScreenConditionCreatorViewModel @Inject constructor(
    private val editionRepository: EditionRepository,
) : ViewModel() {
    fun getEditedScenario(): Scenario? = editionRepository.editionState.getScenario()

    fun createColorCondition(context: Context, position: PointF, @ColorInt color: Int, completed: (ScreenCondition.Color) -> Unit) {
         viewModelScope.launch(Dispatchers.IO) {
             val condition = editionRepository.editedItemsBuilder.createNewColorCondition(
                 context = context,
                 color = color,
                 detectionArea = Rect(
                     position.x.toInt(), position.y.toInt(),
                     position.x.toInt() + 1, position.y.toInt() + 1
                 ),
             )
             withContext(Dispatchers.Main) { completed(condition) }
         }
    }

    fun createTextCondition(context: Context, completed: (ScreenCondition.Text) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            val condition = editionRepository.editedItemsBuilder.createNewTextCondition(context)
            withContext(Dispatchers.Main) { completed(condition) }
        }
    }

    fun createNumberCondition(context: Context, completed: (ScreenCondition.Number) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            val condition = editionRepository.editedItemsBuilder.createNewNumberCondition(context)
            withContext(Dispatchers.Main) { completed(condition) }
        }
    }

}
