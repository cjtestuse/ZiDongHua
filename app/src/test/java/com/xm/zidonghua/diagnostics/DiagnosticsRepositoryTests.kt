package com.xm.zidonghua.diagnostics

import android.app.Application
import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.test.core.app.ApplicationProvider
import com.xm.zidonghua.core.base.diagnostics.*
import com.xm.zidonghua.core.common.accessibility.domain.LocalAccessibilityServiceConnection
import com.xm.zidonghua.recording.shizuku.ShizukuRecordingController
import com.xm.zidonghua.recording.shizuku.ShizukuRecordingStatus
import io.mockk.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.*
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.util.zip.ZipInputStream

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class)
class DiagnosticsRepositoryTests {
    private val uri = Uri.parse("content://diagnostics/export.zip")
    private val resolver = mockk<ContentResolver>(relaxed = true)
    private lateinit var repository: DiagnosticsRepository
    private lateinit var context: Context

    @Before fun setup() {
        context = spyk<Context>(ApplicationProvider.getApplicationContext<Application>())
        java.io.File(context.noBackupFilesDir, "startup-recovery").deleteRecursively()
        every { context.contentResolver } returns resolver
        val accessibility = mockk<LocalAccessibilityServiceConnection>(relaxed = true)
        val shizuku = mockk<ShizukuRecordingController>(relaxed = true)
        every { shizuku.status } returns MutableStateFlow(ShizukuRecordingStatus.AUTHORIZED)
        every { shizuku.enabled } returns MutableStateFlow(false)
        every { shizuku.failure } returns MutableStateFlow(null)
        mockkObject(DiagnosticLog)
        every { DiagnosticLog.record(any(), any(), any()) } just Runs
        coEvery { DiagnosticLog.snapshot() } returns listOf(DiagnosticAttachment("events-0.log", "123 | APP_STARTED\n".toByteArray()))
        coEvery { DiagnosticLog.clear() } just Runs
        mockkStatic(DocumentsContract::class)
        every { DocumentsContract.deleteDocument(resolver, uri) } returns true
        repository = DiagnosticsRepository(context, accessibility, shizuku, UnconfinedTestDispatcher())
    }
    @After fun cleanup() { unmockkAll() }

    @Test fun `export contains allowlisted logs and a bounded metadata schema`() = runTest {
        val application = ApplicationProvider.getApplicationContext<Application>()
        val packageInfo = application.packageManager.getPackageInfo(application.packageName, 0)
        packageInfo.longVersionCode = 987654321L
        shadowOf(application.packageManager).installPackage(packageInfo)
        val output = ByteArrayOutputStream()
        every { resolver.openOutputStream(uri, "wt") } returns output
        repository.export(uri)
        val entries = buildMap<String, ByteArray> {
            ZipInputStream(output.toByteArray().inputStream()).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) { put(entry.name, zip.readBytes()); entry = zip.nextEntry }
            }
        }
        assertEquals(setOf("device.json", "README.txt", "catalog.json", "failure.json", "logs/events-0.log"), entries.keys)
        assertEquals("123 | APP_STARTED\n", entries.getValue("logs/events-0.log").toString(Charsets.UTF_8))
        val metadata = JSONObject(entries.getValue("device.json").toString(Charsets.UTF_8))
        assertEquals(3, metadata.getInt("formatVersion"))
        assertTrue(metadata.getJSONObject("app").has("apkSha256"))
        assertTrue(metadata.getJSONObject("state").has("backgroundRestricted"))
        assertTrue(metadata.getJSONObject("state").has("batteryOptimizationExempt"))
        assertTrue(metadata.getJSONObject("state").has("accessibilitySystemEnabled"))
        assertTrue(metadata.getJSONObject("state").has("accessibilityListedInSettings"))
        assertTrue(metadata.getJSONObject("state").has("accessibilityEnabledByManager"))
        assertEquals(setOf("format", "formatVersion", "createdAtMs", "app", "device", "state", "recentProcessExits"), metadata.keys().asSequence().toSet())
        assertEquals(setOf("sdk", "android", "manufacturer", "model", "abis", "screenWidthPx", "screenHeightPx", "densityDpi"), metadata.getJSONObject("device").keys().asSequence().toSet())
        val installed = ApplicationProvider.getApplicationContext<Application>().packageManager
            .getPackageInfo(ApplicationProvider.getApplicationContext<Application>().packageName, 0)
        assertEquals(installed.longVersionCode, metadata.getJSONObject("app").getLong("versionCode"))
        assertEquals(0, metadata.getJSONArray("recentProcessExits").length())
        verify(exactly = 0) { DocumentsContract.deleteDocument(any(), any()) }
        verify { DiagnosticLog.record(DiagnosticEvent.DIAGNOSTIC_EXPORT_COMPLETED, any(), any()) }
    }

    @Test fun `optional system state failures do not prevent exporting the available diagnostic evidence`() = runTest {
        every { context.getSystemService(android.os.PowerManager::class.java) } throws SecurityException("private.system.payload")
        val output = ByteArrayOutputStream()
        every { resolver.openOutputStream(uri, "wt") } returns output
        repository.export(uri)
        var metadata: JSONObject? = null
        ZipInputStream(output.toByteArray().inputStream()).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                val bytes = zip.readBytes()
                if (entry.name == "device.json") metadata = JSONObject(bytes.toString(Charsets.UTF_8))
                assertFalse(bytes.toString(Charsets.UTF_8).contains("private.system.payload"))
                entry = zip.nextEntry
            }
        }
        assertTrue(checkNotNull(metadata).getJSONObject("state").isNull("batteryOptimizationExempt"))
        verify { DiagnosticLog.record(DiagnosticEvent.DIAGNOSTIC_EXPORT_COMPLETED, any(), any()) }
    }

    @Test fun `provider returning no stream fails and removes only the chosen incomplete document`() = runTest {
        every { resolver.openOutputStream(uri, "wt") } returns null
        try { repository.export(uri); fail("Expected failure") } catch (_: IOException) { }
        verify(exactly = 1) { DocumentsContract.deleteDocument(resolver, uri) }
        verify { DiagnosticLog.record(DiagnosticEvent.DIAGNOSTIC_EXPORT_FAILED, any(), any()) }
    }

    @Test fun `write failure closes the stream and removes the partial export`() = runTest {
        var closed = false
        every { resolver.openOutputStream(uri, "wt") } returns object : OutputStream() {
            override fun write(b: Int) { throw IOException("Provider failed") }
            override fun close() { closed = true }
        }
        try { repository.export(uri); fail("Expected failure") } catch (_: IOException) { }
        assertTrue(closed)
        verify(exactly = 1) { DocumentsContract.deleteDocument(resolver, uri) }
    }

    @Test fun `cancellation propagates and cleans the chosen document without logging a failure`() = runTest {
        coEvery { DiagnosticLog.snapshot() } throws CancellationException()
        try { repository.export(uri); fail("Expected cancellation") } catch (_: CancellationException) { }
        verify(exactly = 1) { DocumentsContract.deleteDocument(resolver, uri) }
        verify(exactly = 0) { DiagnosticLog.record(DiagnosticEvent.DIAGNOSTIC_EXPORT_FAILED, any(), any()) }
    }

    @Test fun `clear affects diagnostic storage without accessing document providers`() = runTest {
        repository.clear()
        coVerify(exactly = 1) { DiagnosticLog.clear() }
        verify(exactly = 0) { resolver.openOutputStream(any(), any()) }
    }

    @Test fun `ordinary diagnostics include the retained failure and clear removes it`() = runTest {
        val store = com.xm.zidonghua.recovery.StartupFailureStore(context)
        store.record(com.xm.zidonghua.recovery.StartupFailure.capture(IllegalStateException("synthetic private message")))
        assertTrue(store.acknowledge(store.pending()))
        val output = ByteArrayOutputStream()
        every { resolver.openOutputStream(uri, "wt") } returns output
        repository.export(uri)
        var failure: JSONObject? = null
        ZipInputStream(output.toByteArray().inputStream()).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                val bytes = zip.readBytes()
                assertFalse(bytes.toString(Charsets.UTF_8).contains("synthetic private message"))
                if (entry.name == "failure.json") failure = JSONObject(bytes.toString(Charsets.UTF_8))
                entry = zip.nextEntry
            }
        }
        assertEquals("java.lang.IllegalStateException", checkNotNull(failure).getString("errorType"))
        repository.clear()
        assertNull(store.lastFailure())
        coVerify(exactly = 1) { DiagnosticLog.clear() }
    }

    @Test fun `installed APK fingerprint hashes the content without retaining its private path`() {
        val apk = java.io.File.createTempFile("diagnostic-apk-", ".apk")
        try {
            apk.writeText("abc")
            assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", DiagnosticsRepository.installedApkSha256(apk.path))
        } finally { apk.delete() }
        assertNull(DiagnosticsRepository.installedApkSha256(apk.path))
        assertNull(DiagnosticsRepository.installedApkSha256(null))
    }
}
