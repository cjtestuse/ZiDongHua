/*
 * Copyright (C) 2025 Kevin Buzeau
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
package com.xm.zidonghua.scenarios.list.sort

data class ScenarioSortConfig(
    val type: ScenarioSortType,
) {
    companion object {
        val DEFAULT = ScenarioSortConfig(ScenarioSortType.CREATED)
    }
}

enum class ScenarioSortType {
    NAME,
    RECENT,
    MOST_USED,
    CREATED,
}
