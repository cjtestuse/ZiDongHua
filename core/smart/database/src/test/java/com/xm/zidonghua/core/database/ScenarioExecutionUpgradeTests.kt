/* Copyright (C) 2026 ZiDongHua contributors. SPDX-License-Identifier: GPL-3.0-or-later */
package com.xm.zidonghua.core.database

import android.app.Application
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.xm.zidonghua.core.database.di.SmartDatabaseModule
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Exercise the production Room builder against a real, populated previous schema. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [24, 29], application = Application::class)
class ScenarioExecutionUpgradeTests {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val name = "unified_automation"

    @Test fun `adding scene execution settings preserves all prior rows and settings across reopening`() = runBlocking {
        context.deleteDatabase(name)
        val previous = createPreviousDatabase()
        var database = SmartDatabaseModule.providesClickDatabase(context)
        try {
            val connection = database.openHelper.writableDatabase
            assertEquals(DATABASE_VERSION, connection.version)
            // Verify every preexisting column in every table, not just the new default values.
            previous.forEach { (table, snapshot) ->
                connection.query("SELECT ${snapshot.first.joinToString(",") { "`$it`" }} FROM `$table` ORDER BY rowid").use { cursor ->
                    val rows = buildList {
                        while (cursor.moveToNext()) add(snapshot.first.indices.map { if (cursor.isNull(it)) null else cursor.getString(it) })
                    }
                    assertEquals(table, snapshot.second, rows)
                }
            }
            connection.query("PRAGMA foreign_key_check").use { assertFalse(it.moveToFirst()) }
            val scene = checkNotNull(database.scenarioDao().getCompleteScenario(1))
            assertEquals(1, scene.scenario.executionCount)
            assertFalse(scene.scenario.isExecutionInfinite)
            assertEquals(2, scene.events.size)
            assertEquals(2, scene.events.sumOf { it.actions.size })
            assertEquals(1, scene.events.sumOf { it.conditions.size })
            assertEquals(1, scene.counters.size)
            database.scenarioDao().update(scene.scenario.copy(executionCount = 3, isExecutionInfinite = false))
            database.close()
            database = SmartDatabaseModule.providesClickDatabase(context)
            val reopened = checkNotNull(database.scenarioDao().getCompleteScenario(1))
            assertEquals(3, reopened.scenario.executionCount)
            assertFalse(reopened.scenario.isExecutionInfinite)
            assertEquals(scene.events, reopened.events)
            assertEquals(scene.counters, reopened.counters)
            database.scenarioDao().update(reopened.scenario.copy(isExecutionInfinite = true))
            database.close()
            database = SmartDatabaseModule.providesClickDatabase(context)
            assertTrue(checkNotNull(database.scenarioDao().getScenario(1)).scenario.isExecutionInfinite)
        } finally { database.close(); context.deleteDatabase(name) }
    }

    @Test fun `an unrelated version-one schema is rejected without deleting its data`() {
        context.deleteDatabase(name)
        val file = context.getDatabasePath(name).also { it.parentFile!!.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use {
            it.execSQL("CREATE TABLE preserved_fixture (value TEXT)")
            it.execSQL("INSERT INTO preserved_fixture VALUES ('retain synthetic data')")
            it.version = 1
        }
        val database = SmartDatabaseModule.providesClickDatabase(context)
        try {
            assertNotNull(runCatching { database.openHelper.writableDatabase }.exceptionOrNull())
            SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { original ->
                assertEquals(1, original.version)
                original.rawQuery("SELECT value FROM preserved_fixture", null).use {
                    assertTrue(it.moveToFirst()); assertEquals("retain synthetic data", it.getString(0))
                }
            }
        } finally { database.close(); context.deleteDatabase(name) }
    }

    private fun createPreviousDatabase(): Map<String, Pair<List<String>, List<List<String?>>>> {
        val schema = context.assets.open("com.xm.zidonghua.core.database.ClickDatabase/1.json")
            .bufferedReader().use { JSONObject(it.readText()).getJSONObject("database") }
        val entities = schema.getJSONArray("entities")
        return SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath(name).also { it.parentFile!!.mkdirs() }, null).use { database ->
            for (i in 0 until entities.length()) {
                val entity = entities.getJSONObject(i)
                database.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", entity.getString("tableName")))
                val indices = entity.optJSONArray("indices") ?: org.json.JSONArray()
                for (j in 0 until indices.length()) database.execSQL(indices.getJSONObject(j).getString("createSql")
                    .replace("\${TABLE_NAME}", entity.getString("tableName")))
            }
            val setup = schema.getJSONArray("setupQueries")
            for (i in 0 until setup.length()) database.execSQL(setup.getString(i))
            database.execSQL("INSERT INTO scenario_table (id,name,detection_quality,compute_rate,randomize,max_duration_minutes,duration_infinite,created_at_ms) VALUES (1,'Upgrade fixture',720,0.5,1,17,0,1000)")
            database.execSQL("INSERT INTO event_table (id,scenario_id,name,operator,priority,repeat_count) VALUES (1,1,'Recorded rule',0,0,2),(2,1,'Manual rule',0,1,1)")
            database.execSQL("INSERT INTO condition_table (id,eventId,name,type,priority,timer_value_ms,timer_restart_when_reached) VALUES (1,1,'Timer','ON_TIMER_REACHED',0,500,0)")
            database.execSQL("INSERT INTO action_table (id,eventId,name,type,priority,pauseDuration) VALUES (1,1,'Recorded wait','PAUSE',0,500),(2,2,'Manual wait','PAUSE',0,1000)")
            database.execSQL("INSERT INTO counters_table (counterName,scenarioId,startingValue) VALUES ('Counter',1,7)")
            database.version = 1
            buildMap {
                for (i in 0 until entities.length()) {
                    val table = entities.getJSONObject(i).getString("tableName")
                    database.rawQuery("SELECT * FROM `$table` ORDER BY rowid", null).use { cursor ->
                        val columns = cursor.columnNames.toList()
                        put(table, columns to buildList {
                            while (cursor.moveToNext()) add(columns.indices.map { if (cursor.isNull(it)) null else cursor.getString(it) })
                        })
                    }
                }
            }
        }
    }
}
