package com.xm.zidonghua.core.database

import android.database.Cursor
import android.database.CursorWindow
import android.database.sqlite.SQLiteCursor
import android.os.CancellationSignal
import android.os.Build
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.SupportSQLiteQuery
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory

/** Recorded touch timelines can exceed the platform's default cursor window in a single row. */
internal class AutomationSQLiteOpenHelperFactory : SupportSQLiteOpenHelper.Factory {
    override fun create(configuration: SupportSQLiteOpenHelper.Configuration): SupportSQLiteOpenHelper {
        val helper = FrameworkSQLiteOpenHelperFactory().create(configuration)
        return object : SupportSQLiteOpenHelper by helper {
            override val readableDatabase: SupportSQLiteDatabase
                get() = AutomationDatabase(helper.readableDatabase)
            override val writableDatabase: SupportSQLiteDatabase
                get() = AutomationDatabase(helper.writableDatabase)
        }
    }
}

private class AutomationDatabase(private val database: SupportSQLiteDatabase) : SupportSQLiteDatabase by database {
    override fun query(query: String): Cursor = query(SimpleSQLiteQuery(query))
    override fun query(query: String, bindArgs: Array<out Any?>): Cursor = query(SimpleSQLiteQuery(query, bindArgs))
    override fun query(query: SupportSQLiteQuery): Cursor = prepare(database.query(query), query.sql)
    override fun query(query: SupportSQLiteQuery, cancellationSignal: CancellationSignal?): Cursor =
        prepare(database.query(query, cancellationSignal), query.sql)

    private fun prepare(cursor: Cursor, sql: String): Cursor {
        // Both tables own inline automation JSON. Other queries keep their default window.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P || cursor !is SQLiteCursor ||
            (!sql.contains(ACTION_TABLE, true) && !sql.contains(EVENT_TABLE, true))) return cursor
        try {
            // This is a capacity bound, not a permanent allocation: Android allocates rows on demand.
            // Covers the 16MiB archive manifest limit plus row metadata; closes with the cursor.
            cursor.window = CursorWindow("ZiDongHuaAutomation", 32L * 1024 * 1024)
            return cursor
        } catch (failure: Throwable) {
            cursor.close()
            throw failure
        }
    }
}
