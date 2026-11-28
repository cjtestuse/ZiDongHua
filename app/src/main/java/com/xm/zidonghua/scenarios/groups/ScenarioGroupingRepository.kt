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
package com.xm.zidonghua.scenarios.groups

import com.xm.zidonghua.core.base.diagnostics.*
import android.content.Context
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.xm.zidonghua.R
import com.xm.zidonghua.core.base.PreferencesDataStore
import com.xm.zidonghua.core.base.di.Dispatcher
import com.xm.zidonghua.core.base.di.HiltCoroutineDispatchers.IO
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first
import com.xm.zidonghua.feature.backup.data.BackupGroups
import com.xm.zidonghua.feature.backup.data.BackupGroupsStore
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ScenarioGroupingRepository @Inject constructor(
    @ApplicationContext context: Context,
    @param:Dispatcher(IO) ioDispatcher: CoroutineDispatcher,
) : BackupGroupsStore {
    private val defaultGroupName = context.getString(R.string.default_group_name)

    private val dataStore = PreferencesDataStore(
        context = context,
        dispatcher = ioDispatcher,
        fileName = PREFERENCES_FILE_NAME,
        migrations = emptyList(),
    )

    val groups: Flow<List<String>> =
        dataStore.data.map { preferences ->
            preferences[KEY_GROUPS]
                ?.sortedWith(String.CASE_INSENSITIVE_ORDER)
                ?: emptyList()
        }

    val assignments: Flow<Map<String, String>> =
        dataStore.data.map { preferences ->
            preferences[KEY_ASSIGNMENTS]?.toAssignments().orEmpty()
        }

    val selectedFilter: Flow<ScenarioGroupFilter> =
        dataStore.data.map { preferences ->
            preferences[KEY_SELECTED_FILTER].toGroupFilter(defaultGroupName)
        }

    override suspend fun snapshot(): BackupGroups {
        val preferences = dataStore.data.first()
        val assignments = preferences[KEY_ASSIGNMENTS]?.toAssignments().orEmpty()
        return BackupGroups((preferences[KEY_GROUPS].orEmpty() + assignments.values).sorted(), assignments)
    }

    override suspend fun restore(groups: BackupGroups, restoredKeys: Map<String, String>) {
        dataStore.edit { preferences ->
            val names = preferences[KEY_GROUPS].orEmpty().toMutableSet()
            val canonical = groups.names.associateWith { incoming ->
                names.findIgnoreCase(incoming) ?: incoming.also { names.add(it) }
            }
            val assignments = preferences[KEY_ASSIGNMENTS]?.toAssignments().orEmpty().toMutableMap()
            groups.assignments.forEach { (oldKey, name) ->
                val newKey = checkNotNull(restoredKeys[oldKey])
                assignments[newKey] = checkNotNull(canonical[name])
            }
            preferences[KEY_GROUPS] = names
            preferences[KEY_ASSIGNMENTS] = assignments.toJson()
        }
    }

    suspend fun selectFilter(filter: ScenarioGroupFilter) = DiagnosticLog.trace(DiagnosticOperation.GROUP_EDIT, sampled = false) { diagnostic ->
        dataStore.edit { preferences ->
            preferences[KEY_SELECTED_FILTER] = filter.toStorageValue(defaultGroupName)
        }

        Unit
}

    suspend fun createGroup(rawName: String): ScenarioGroupSaveResult = DiagnosticLog.trace(DiagnosticOperation.GROUP_EDIT, sampled = false) { diagnostic ->
        val value = run original@ {
        val normalizedName = normalizeGroupName(rawName) ?: return@original ScenarioGroupSaveResult.EMPTY_NAME
        if (normalizedName.length > MAX_GROUP_NAME_LENGTH) return@original ScenarioGroupSaveResult.TOO_LONG

        var result = ScenarioGroupSaveResult.SUCCESS
        dataStore.edit { preferences ->
            val currentGroups = preferences[KEY_GROUPS].orEmpty()
            if (normalizedName.equals(defaultGroupName, ignoreCase = true) || currentGroups.containsIgnoreCase(normalizedName)) {
                result = ScenarioGroupSaveResult.DUPLICATE_NAME
                return@edit
            }

            preferences[KEY_GROUPS] = currentGroups + normalizedName
        }

        return@original result

        }
        if (value != ScenarioGroupSaveResult.SUCCESS) diagnostic.finish(DiagnosticOutcome.REJECTED, DiagnosticReason.INVALID_CONFIGURATION)
        value
}

    suspend fun renameGroup(oldName: String, rawNewName: String): ScenarioGroupSaveResult = DiagnosticLog.trace(DiagnosticOperation.GROUP_EDIT, sampled = false) { diagnostic ->
        val value = run original@ {
        val normalizedNewName = normalizeGroupName(rawNewName) ?: return@original ScenarioGroupSaveResult.EMPTY_NAME
        if (normalizedNewName.length > MAX_GROUP_NAME_LENGTH) return@original ScenarioGroupSaveResult.TOO_LONG

        var result = ScenarioGroupSaveResult.SUCCESS
        dataStore.edit { preferences ->
            val currentGroups = preferences[KEY_GROUPS].orEmpty()
            val canonicalOldName = currentGroups.findIgnoreCase(oldName) ?: oldName

            if (canonicalOldName.equals(normalizedNewName, ignoreCase = true)) {
                preferences[KEY_GROUPS] = currentGroups - canonicalOldName + normalizedNewName
                preferences.updateAssignments { assignments ->
                    assignments.mapValues { (_, assignedGroup) ->
                        if (assignedGroup.equals(canonicalOldName, ignoreCase = true)) normalizedNewName
                        else assignedGroup
                    }
                }
                if (preferences[KEY_SELECTED_FILTER].toGroupFilter(defaultGroupName) == ScenarioGroupFilter.Group(canonicalOldName)) {
                    preferences[KEY_SELECTED_FILTER] =
                        ScenarioGroupFilter.Group(normalizedNewName).toStorageValue(defaultGroupName)
                }
                return@edit
            }

            if (currentGroups.containsIgnoreCase(normalizedNewName)) {
                result = ScenarioGroupSaveResult.DUPLICATE_NAME
                return@edit
            }

            preferences[KEY_GROUPS] = currentGroups - canonicalOldName + normalizedNewName
            preferences.updateAssignments { assignments ->
                assignments.mapValues { (_, assignedGroup) ->
                    if (assignedGroup.equals(canonicalOldName, ignoreCase = true)) normalizedNewName
                    else assignedGroup
                }
            }
            if (preferences[KEY_SELECTED_FILTER].toGroupFilter(defaultGroupName) == ScenarioGroupFilter.Group(canonicalOldName)) {
                preferences[KEY_SELECTED_FILTER] =
                    ScenarioGroupFilter.Group(normalizedNewName).toStorageValue(defaultGroupName)
            }
        }

        return@original result

        }
        if (value != ScenarioGroupSaveResult.SUCCESS) diagnostic.finish(DiagnosticOutcome.REJECTED, DiagnosticReason.INVALID_CONFIGURATION)
        value
}

    suspend fun deleteGroup(groupName: String) = DiagnosticLog.trace(DiagnosticOperation.GROUP_EDIT, sampled = false) { diagnostic ->
        dataStore.edit { preferences ->
            val currentGroups = preferences[KEY_GROUPS].orEmpty()
            val canonicalGroupName = currentGroups.findIgnoreCase(groupName) ?: groupName
            val remainingGroups = (currentGroups - canonicalGroupName + defaultGroupName).toMutableSet()
            val currentAssignments = preferences[KEY_ASSIGNMENTS]?.toAssignments().orEmpty()
            val fallbackGroupName = remainingGroups.sortedWith(String.CASE_INSENSITIVE_ORDER).firstOrNull() ?: defaultGroupName
            val hasScenarioInDeletedGroup = currentAssignments.values.any {
                it.equals(canonicalGroupName, ignoreCase = true)
            }

            if (hasScenarioInDeletedGroup) remainingGroups.add(fallbackGroupName)
            preferences[KEY_GROUPS] = remainingGroups
            preferences.updateAssignments { assignments ->
                assignments.mapValues { (_, assignedGroup) ->
                    if (assignedGroup.equals(canonicalGroupName, ignoreCase = true)) fallbackGroupName
                    else assignedGroup
                }
            }
            if (preferences[KEY_SELECTED_FILTER].toGroupFilter(defaultGroupName) == ScenarioGroupFilter.Group(canonicalGroupName)) {
                preferences[KEY_SELECTED_FILTER] =
                    ScenarioGroupFilter.Group(defaultGroupName).toStorageValue(defaultGroupName)
            }
        }

        Unit
}

    suspend fun removeAssignment(target: ScenarioGroupTarget) {
        dataStore.edit { preferences ->
            preferences.updateAssignments { it - target.toStorageKey() }
        }
    }

    suspend fun assignGroup(target: ScenarioGroupTarget, groupName: String?) = DiagnosticLog.trace(DiagnosticOperation.GROUP_EDIT, sampled = false) { diagnostic ->
        dataStore.edit { preferences ->
            val assignments = preferences[KEY_ASSIGNMENTS]?.toAssignments()?.toMutableMap() ?: mutableMapOf()
            val normalizedGroupName = groupName?.let(::normalizeGroupName) ?: defaultGroupName
            val storageKey = target.toStorageKey()

            assignments[storageKey] = normalizedGroupName
            preferences[KEY_GROUPS] = preferences[KEY_GROUPS].orEmpty() + normalizedGroupName
            preferences[KEY_ASSIGNMENTS] = assignments.toJson()
        }

        Unit
}
}

private fun MutablePreferences.updateAssignments(transform: (Map<String, String>) -> Map<String, String>) {
    this[KEY_ASSIGNMENTS] = transform(this[KEY_ASSIGNMENTS]?.toAssignments().orEmpty()).toJson()
}

private fun String?.toGroupFilter(defaultGroupName: String): ScenarioGroupFilter =
    when (this) {
        null, FILTER_ALL, FILTER_UNGROUPED -> ScenarioGroupFilter.Group(defaultGroupName)
        else -> ScenarioGroupFilter.Group(this)
    }

private fun ScenarioGroupFilter.toStorageValue(defaultGroupName: String): String =
    when (this) {
        ScenarioGroupFilter.All -> defaultGroupName
        ScenarioGroupFilter.Ungrouped -> defaultGroupName
        is ScenarioGroupFilter.Group -> name
    }

private fun normalizeGroupName(rawName: String): String? =
    rawName.trim().replace("\\s+".toRegex(), " ").takeIf { it.isNotEmpty() }

private fun Set<String>.containsIgnoreCase(value: String): Boolean =
    any { it.equals(value, ignoreCase = true) }

private fun Set<String>.findIgnoreCase(value: String): String? =
    firstOrNull { it.equals(value, ignoreCase = true) }

private fun String.toAssignments(): Map<String, String> {
    val json = runCatching { JSONObject(this) }.getOrNull() ?: return emptyMap()
    val assignments = mutableMapOf<String, String>()
    val keys = json.keys()
    while (keys.hasNext()) {
        val key = keys.next()
        json.optString(key).takeIf { it.isNotBlank() }?.let { assignments[key] = it }
    }
    return assignments
}

private fun Map<String, String>.toJson(): String = JSONObject(this).toString()

private const val PREFERENCES_FILE_NAME = "scenario_grouping"
private const val MAX_GROUP_NAME_LENGTH = 24
private const val FILTER_ALL = ""
private const val FILTER_UNGROUPED = "__ungrouped__"

private val KEY_GROUPS: Preferences.Key<Set<String>> = stringSetPreferencesKey("groups")
private val KEY_ASSIGNMENTS: Preferences.Key<String> = stringPreferencesKey("assignments")
private val KEY_SELECTED_FILTER: Preferences.Key<String> = stringPreferencesKey("selectedFilter")
