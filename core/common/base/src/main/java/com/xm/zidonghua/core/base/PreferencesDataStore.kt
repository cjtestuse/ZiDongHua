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
package com.xm.zidonghua.core.base

import com.xm.zidonghua.core.base.diagnostics.*

import android.content.Context
import android.util.Log

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataMigration
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory.create
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStoreFile

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch

import java.io.IOException

class PreferencesDataStore(
    context: Context,
    dispatcher: CoroutineDispatcher,
    private val fileName: String,
    migrations: List<DataMigration<Preferences>> = emptyList(),
    onFileCorrupted: (ex: CorruptionException) -> Preferences = { emptyPreferences() },
) {

    private val coroutineScope: CoroutineScope = CoroutineScope(dispatcher + SupervisorJob())

    private val dataStore: DataStore<Preferences> = create(
        scope = coroutineScope,
        produceFile = { context.preferencesDataStoreFile(fileName) },
        migrations = migrations,
        corruptionHandler = ReplaceFileCorruptionHandler { exception ->
            DiagnosticLog.record(DiagnosticEvent.STORAGE_FAILED, failure = exception)
            Log.e(TAG, "Preferences file is corrupted: ${exception.javaClass.simpleName}")
            onFileCorrupted(exception)
        }
    )

    val data: Flow<Preferences> =
        dataStore.data.catch { throwable ->
            if (throwable !is IOException) throw throwable

            DiagnosticLog.record(DiagnosticEvent.STORAGE_FAILED, failure = throwable)
            Log.e(TAG, "Can't read preferences: ${throwable.javaClass.simpleName}")
            emit(emptyPreferences())
        }

    suspend fun edit(transform: suspend (MutablePreferences) -> Unit): Preferences =
        DiagnosticLog.trace(DiagnosticOperation.SETTINGS_CHANGE, sampled = false) { diagnostic -> try {
            dataStore.edit(transform)
        } catch (ioEx: IOException) {
            DiagnosticLog.record(DiagnosticEvent.STORAGE_FAILED, failure = ioEx)
            Log.e(TAG, "Can't write preferences: ${ioEx.javaClass.simpleName}")
            diagnostic.finish(DiagnosticOutcome.FAILED, DiagnosticReason.EXCEPTION, ioEx)
            emptyPreferences()
        } }
}

inline fun <reified T : Enum<T>> Preferences.getEnum(key: Preferences.Key<String>): T? =
    get(key)?.let { stringValue -> enumValues<T>().firstOrNull { it.name == stringValue } }

inline fun <reified T : Enum<T>> MutablePreferences.setEnum(key: Preferences.Key<String>, value: T) =
    set(key, value.name)

private const val TAG = "PreferencesDataSource"
