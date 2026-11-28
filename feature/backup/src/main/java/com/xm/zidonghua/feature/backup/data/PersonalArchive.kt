/* Copyright (C) 2026 Kevin Buzeau. Licensed under GPL-3.0-or-later. */
package com.xm.zidonghua.feature.backup.data

import com.xm.zidonghua.core.database.entity.CompleteScenario
import kotlinx.serialization.Serializable

/** Only the current personal archive format is accepted. Paths refer to ZIP assets, never device files. */
@Serializable
internal data class PersonalArchive(
    val format: String = "zidonghua-scenes",
    val version: Int = 1,
    val screenWidth: Int,
    val screenHeight: Int,
    val scenarios: List<CompleteScenario> = emptyList(),
    val groups: BackupGroups = BackupGroups(),
) {
    val scenarioCount: Int get() = scenarios.size
    fun scenarioKeys(): Set<String> =
        scenarios.map { "scene:${it.scenario.id}" }.toSet()
}

@Serializable
data class BackupGroups(val names: List<String> = emptyList(), val assignments: Map<String, String> = emptyMap())

/** App-owned grouping preferences are supplied without a dependency from this feature to the app. */
interface BackupGroupsStore {
    suspend fun snapshot(): BackupGroups
    suspend fun restore(groups: BackupGroups, restoredKeys: Map<String, String>)
}
