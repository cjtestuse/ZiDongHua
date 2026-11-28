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
package com.xm.zidonghua.core.domain.model.scenario

import com.xm.zidonghua.core.base.ScenarioStats
import com.xm.zidonghua.core.base.identifier.Identifier

data class ScenarioSummary(
    val id: Identifier,
    val name: String,
    val detectionQuality: Int,
    val randomize: Boolean = false,
    val keepScreenOn: Boolean = false,
    val computeRate: Double = 0.0,
    val eventCount: Int = 0,
    val stats: ScenarioStats? = null,
    val maxDurationMin: Int = 1,
    val isDurationInfinite: Boolean = true,
    val createdAtMs: Long = 0,
    val executionCount: Int = 1,
    val isExecutionInfinite: Boolean = false,
)
