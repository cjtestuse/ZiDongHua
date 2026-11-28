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
package com.xm.zidonghua.feature.smart.config.domain.usecase.counter

import com.xm.zidonghua.core.domain.model.counter.Counter
import com.xm.zidonghua.feature.smart.config.domain.EditionRepository
import com.xm.zidonghua.core.domain.ext.replaceCounterName
import javax.inject.Inject

class ReplaceCounterUseCase @Inject constructor(private val editionRepository: EditionRepository) {
    operator fun invoke(from: Counter, to: Counter) {
        editionRepository.editionState.getAllEditedEvents().forEach { event ->
            editionRepository.startEventEdition(event.replaceCounterName(from.counterName, to.counterName))
            editionRepository.upsertEditedEvent()
        }
    }
}
