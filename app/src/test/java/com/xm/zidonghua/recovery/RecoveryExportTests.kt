package com.xm.zidonghua.recovery

import android.app.Application
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.zip.ZipFile

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class)
class RecoveryExportTests {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val diagnosticDir = File(context.filesDir, "diagnostics")
    private val archive = File(context.cacheDir, "recovery-test.zip")
    @After fun cleanup() { diagnosticDir.deleteRecursively();archive.delete();context.deleteDatabase("unified_automation") }

    @Test fun `export works with broken database and preferences and excludes private payloads`() = runBlocking {
        val secret = "SYNTHETIC_PRIVATE_PAYLOAD"
        val database = context.getDatabasePath("unified_automation")
        database.parentFile!!.mkdirs(); database.writeText("broken database $secret")
        context.getSharedPreferences("interface_display", 0).edit().putInt("portrait_text_size", 3).commit()
        diagnosticDir.mkdirs()
        val now = System.currentTimeMillis()
        File(diagnosticDir, "events-0.log").writeText("$now | APP_STARTED | PROCESS=7\n$now | APP_STARTED | input=$secret\n")
        File(diagnosticDir, "events-1.log").writeText("1 | APP_STARTED | PROCESS=8\n")
        val failure = StartupFailure.capture(IllegalStateException("Room cannot verify the data integrity $secret"))
        RecoveryDiagnosticsExporter(context).export(Uri.fromFile(archive), failure)
        ZipFile(archive).use { zip ->
            val names = zip.entries().asSequence().map { it.name }.toSet()
            assertTrue(names.containsAll(listOf("failure.json", "device.json", "catalog.json", "README.txt")))
            assertFalse(names.any { it.contains("database") || it.contains("sharedpref") || it.endsWith(".png") })
            zip.entries().asSequence().forEach { assertFalse(zip.getInputStream(it).reader().readText().contains(secret)) }
            val metadata = JSONObject(zip.getInputStream(zip.getEntry("device.json")).reader().readText())
            assertTrue(metadata.getBoolean("recoveryMode"));assertEquals(2, metadata.getInt("omittedLogLines"))
            assertTrue(zip.getInputStream(zip.getEntry("logs/events-0.log")).reader().readText().contains("PROCESS=7"))
        }
        assertEquals("broken database $secret", database.readText())
    }

    @Test fun `oversized log does not prevent exporting failure and remaining bounded logs`() = runBlocking {
        diagnosticDir.mkdirs()
        File(diagnosticDir, "events-0.log").writeBytes(ByteArray(256 * 1024 + 1))
        val store = StartupFailureStore(context)
        store.record(StartupFailure.capture(IllegalArgumentException("synthetic message")))
        assertTrue(store.acknowledge(store.pending()))
        RecoveryDiagnosticsExporter(context).export(Uri.fromFile(archive), null)
        ZipFile(archive).use { zip ->
            assertNull(zip.getEntry("logs/events-0.log"));assertNotNull(zip.getEntry("failure.json"))
            assertEquals("java.lang.IllegalArgumentException",
                JSONObject(zip.getInputStream(zip.getEntry("failure.json")).reader().readText()).getString("errorType"))
        }
    }
}
