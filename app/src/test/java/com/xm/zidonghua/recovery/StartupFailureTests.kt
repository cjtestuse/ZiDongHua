package com.xm.zidonghua.recovery

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class)
class StartupFailureTests {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    @Before fun clear() { File(context.noBackupFilesDir, "startup-recovery").deleteRecursively() }

    @Test fun `Room failure is classified without persisting its message filenames or input`() {
        val cause = IllegalStateException("Room cannot verify the data integrity. secret@example.invalid configured input")
        cause.stackTrace = arrayOf(StackTraceElement("com.xm.zidonghua.Store", "read", "private-directory/secret.txt", 42))
        val failure = StartupFailure.capture(RuntimeException("private wrapper", cause))
        assertEquals(StartupFailureReason.DATA_FORMAT, failure.reason)
        assertEquals(listOf("com.xm.zidonghua.Store.read:42"), failure.frames)
        val json = failure.toJson().toString()
        assertFalse(json.contains("secret")); assertFalse(json.contains("private")); assertFalse(json.contains("configured input"))
        assertEquals(failure, StartupFailure.fromJson(failure.toJson()))
    }

    @Test fun `missing database upgrade records only validated version numbers`() {
        val failure = StartupFailure.capture(IllegalStateException(
            "A migration from 1 to 2 was required but not found. SYNTHETIC_PRIVATE_SQL_OR_INPUT"))
        assertEquals(StartupFailureReason.DATA_FORMAT, failure.reason)
        assertEquals(DatabaseUpgradeFailure(1, 2), failure.databaseUpgrade)
        assertFalse(failure.toJson().toString().contains("SYNTHETIC_PRIVATE"))
        assertEquals(failure, StartupFailure.fromJson(failure.toJson()))
        val malformed = failure.toJson().put("databaseUpgrade", org.json.JSONObject()
            .put("fromVersion", "private data").put("toVersion", 99999).put("status", "MISSING_PATH"))
        assertNull(StartupFailure.fromJson(malformed).databaseUpgrade)
    }

    @Test fun `failure survives a new store and retry acknowledges without deleting the report`() {
        val store = StartupFailureStore(context)
        val failure = StartupFailure.capture(IllegalStateException("fixture"))
        assertTrue(store.record(failure))
        assertEquals(failure, StartupFailureStore(context).pending())
        assertTrue(store.acknowledge(failure))
        assertNull(StartupFailureStore(context).pending())
        assertNotNull(store.lastFailure())
        // A new failure in the same millisecond must not be hidden by the previous acknowledgement.
        assertTrue(store.record(failure))
        val new = checkNotNull(store.pending()); assertTrue(new.timestampMs > failure.timestampMs)
        assertFalse(store.acknowledge(failure)); assertNotNull(store.pending())
    }

    @Test fun `corrupt marker opens a generic recovery state rather than throwing`() {
        val file = File(context.noBackupFilesDir, "startup-recovery/failure.json")
        file.parentFile!!.mkdirs(); file.writeText("broken JSON with private contents")
        val failure = checkNotNull(StartupFailureStore(context).pending())
        assertEquals(StartupFailureReason.UNKNOWN, failure.reason)
        assertFalse(failure.toJson().toString().contains("private"))
    }

    @Test fun `unsafe persisted fields are dropped and stack frame counts are bounded`() {
        val json = org.json.JSONObject().put("timestampMs", 1).put("reason", "UNKNOWN")
            .put("errorType", "user@example.invalid\nprivate")
            .put("frames", org.json.JSONArray((1..30).map { "com.example.Reader.read:$it" } + "private/path"))
        val restored = StartupFailure.fromJson(json)
        assertEquals("", restored.errorType); assertEquals(8, restored.frames.size)
    }

    @Test fun `cleared and expired diagnostics do not keep an exception report`() {
        val store = StartupFailureStore(context)
        assertTrue(store.record(StartupFailure.capture(IllegalStateException())))
        assertTrue(store.clear())
        assertNull(store.lastFailure()); assertNull(store.pending())
        clear()
        assertTrue(store.record(StartupFailure.capture(IllegalStateException(),
            System.currentTimeMillis() - 8L * 24 * 60 * 60 * 1000)))
        assertNull(store.lastFailure())
        assertFalse(File(context.noBackupFilesDir, "startup-recovery/failure.json").exists())
    }
}
