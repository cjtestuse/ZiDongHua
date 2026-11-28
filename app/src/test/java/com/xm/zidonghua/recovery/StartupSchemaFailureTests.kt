package com.xm.zidonghua.recovery

import android.app.Application
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.xm.zidonghua.core.database.ClickDatabase
import com.xm.zidonghua.core.database.DATABASE_VERSION
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class)
class StartupSchemaFailureTests {
    @Test fun `incompatible current-version data is reported and is never destructively replaced`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val name = "schema-recovery-test"
        context.deleteDatabase(name)
        SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath(name).also { it.parentFile!!.mkdirs() }, null).use { legacy ->
            legacy.execSQL("CREATE TABLE room_master_table (id INTEGER PRIMARY KEY, identity_hash TEXT)")
            legacy.execSQL("INSERT INTO room_master_table VALUES (42, 'fixture_previous_structure')")
            legacy.execSQL("CREATE TABLE preserved_fixture (value TEXT)")
            legacy.execSQL("INSERT INTO preserved_fixture VALUES ('keep this data')")
            legacy.version = DATABASE_VERSION
        }
        val database = Room.databaseBuilder(context, ClickDatabase::class.java, name).allowMainThreadQueries().build()
        try {
            val failure = runCatching { database.openHelper.writableDatabase }.exceptionOrNull()
            assertNotNull(failure)
            assertEquals(StartupFailureReason.DATA_FORMAT, StartupFailure.capture(checkNotNull(failure)).reason)
            SQLiteDatabase.openDatabase(context.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READONLY).use { legacy ->
                legacy.rawQuery("SELECT value FROM preserved_fixture", null).use { cursor ->
                    assertTrue(cursor.moveToFirst());assertEquals("keep this data", cursor.getString(0))
                }
            }
        } finally { database.close();context.deleteDatabase(name) }
    }
}
