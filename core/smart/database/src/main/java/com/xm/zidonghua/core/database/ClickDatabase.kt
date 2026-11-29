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
package com.xm.zidonghua.core.database

import androidx.room.Database
import androidx.room.AutoMigration

import com.xm.zidonghua.core.database.entity.ActionEntity
import com.xm.zidonghua.core.database.entity.ConditionEntity
import com.xm.zidonghua.core.database.entity.CountersEntity
import com.xm.zidonghua.core.database.entity.EventEntity
import com.xm.zidonghua.core.database.entity.EventToggleEntity
import com.xm.zidonghua.core.database.entity.IntentExtraEntity
import com.xm.zidonghua.core.database.entity.ScenarioEntity
import com.xm.zidonghua.core.database.entity.ScenarioStatsEntity

import javax.inject.Singleton

@Singleton
@Database(
    entities = [
        ActionEntity::class,
        EventEntity::class,
        ScenarioEntity::class,
        ConditionEntity::class,
        IntentExtraEntity::class,
        EventToggleEntity::class,
        ScenarioStatsEntity::class,
        CountersEntity::class,
    ],
    version = DATABASE_VERSION,
    // Modified 2026-11-28: add scene execution defaults without discarding configured rules.
    autoMigrations = [AutoMigration(from = 1, to = 2)],
    exportSchema = true,
)
abstract class ClickDatabase : ScenarioDatabase()
