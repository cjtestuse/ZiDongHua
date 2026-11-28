package com.xm.zidonghua.diagnostics

import android.net.Uri
import androidx.lifecycle.ViewModelStore
import io.mockk.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = android.app.Application::class)
class DiagnosticExportViewModelTests {
    private val repository = mockk<DiagnosticsRepository>(relaxed = true)
    private lateinit var model: DiagnosticExportViewModel
    private val uri = Uri.parse("content://diagnostics/export.zip")
    @Before fun setup() { Dispatchers.setMain(UnconfinedTestDispatcher()); model = DiagnosticExportViewModel(repository) }
    @After fun cleanup() { ViewModelStore().apply { put("diagnostics", model); clear() }; Dispatchers.resetMain() }

    @Test fun `file selection is single and cancelling it writes nothing`() = runTest {
        assertTrue(model.beginFileSelection())
        assertFalse(model.beginFileSelection())
        model.onFileSelected(null)
        assertEquals(DiagnosticUiState(), model.state.value)
        coVerify(exactly = 0) { repository.export(any()) }
    }

    @Test fun `export has one in-flight operation and one consumable result`() = runTest {
        val pending = CompletableDeferred<Unit>()
        coEvery { repository.export(uri) } coAnswers { pending.await() }
        model.onFileSelected(uri); model.onFileSelected(uri); model.clear()
        assertEquals(DiagnosticExportOperation.EXPORTING, model.state.value.operation)
        pending.complete(Unit)
        assertEquals(DiagnosticResult.EXPORTED, model.state.value.result)
        coVerify(exactly = 1) { repository.export(uri) }
        coVerify(exactly = 0) { repository.clear() }
        model.consumeResult(DiagnosticResult.EXPORTED)
        assertEquals(DiagnosticUiState(), model.state.value)
    }

    @Test fun `export failure re-enables actions and permits retry`() = runTest {
        coEvery { repository.export(uri) } throws IOException("Provider unavailable") andThen Unit
        model.onFileSelected(uri)
        assertEquals(DiagnosticResult.EXPORT_FAILED, model.state.value.result)
        assertTrue(model.beginFileSelection())
        model.onFileSelected(uri)
        assertEquals(DiagnosticResult.EXPORTED, model.state.value.result)
    }

    @Test fun `clear excludes simultaneous export and reports failures`() = runTest {
        val pending = CompletableDeferred<Unit>()
        coEvery { repository.clear() } coAnswers { pending.await() }
        model.clear(); model.onFileSelected(uri)
        assertEquals(DiagnosticExportOperation.CLEARING, model.state.value.operation)
        coVerify(exactly = 0) { repository.export(any()) }
        pending.complete(Unit)
        assertEquals(DiagnosticResult.CLEARED, model.state.value.result)
        coEvery { repository.clear() } throws IOException()
        model.clear()
        assertEquals(DiagnosticResult.CLEAR_FAILED, model.state.value.result)
    }

    @Test fun `lifecycle cancellation is not shown as an export failure`() = runTest {
        coEvery { repository.export(uri) } coAnswers { awaitCancellation() }
        model.onFileSelected(uri)
        ViewModelStore().apply { put("diagnostics", model); clear() }
        assertEquals(DiagnosticUiState(), model.state.value)
    }
}
