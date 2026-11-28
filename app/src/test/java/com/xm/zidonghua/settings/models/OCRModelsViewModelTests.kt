package com.xm.zidonghua.settings.models

import android.net.Uri
import com.xm.zidonghua.core.detectionmodels.text.*
import com.xm.zidonghua.core.detectionmodels.text.domain.OCRAlphabet
import com.xm.zidonghua.core.domain.IRepository
import com.xm.zidonghua.core.processing.domain.SmartProcessingRepository
import com.xm.zidonghua.feature.smart.config.domain.EditionRepository
import io.mockk.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.*
import org.junit.*
import org.junit.Assert.*

@OptIn(ExperimentalCoroutinesApi::class)
class OCRModelsViewModelTests {
    private val repository = mockk<OCRModelsRepository>(relaxed = true) {
        every { recognitionModels } returns flowOf(emptySet())
    }
    private val processing = mockk<SmartProcessingRepository>(relaxed = true)
    private val validator = mockk<OCRModelValidator>(relaxed = true)
    private val scenarios = mockk<IRepository>(relaxed = true)
    private val edition = mockk<EditionRepository>(relaxed = true)
    private val prepared = PreparedOCRModel("token", OCRAlphabet.CHINESE_SIMPLIFIED, 100)
    @Before fun setup() { Dispatchers.setMain(StandardTestDispatcher()) }
    @After fun cleanup() { Dispatchers.resetMain() }
    private fun model() = OCRModelsViewModel(repository, scenarios, edition, processing, validator)
    @Test fun activeExecutionDoesNotOpenPickerOrAttemptInstallation() = runTest {
        every { processing.isRunning() } returns true
        val model = model()
        assertFalse(model.mayChoose())
        assertEquals(ModelFailure.BUSY, model.state.value.error)
        coVerify(exactly = 0) { repository.prepareImport(any()) }
    }
    @Test fun failedNativeValidationNeverReportsSuccessfulImportAndDiscardsStage() = runTest {
        val model = model()
        coEvery { repository.prepareImport(any()) } returns prepared
        coEvery { repository.installImport(any(), any(), any()) } throws ModelException(ModelFailure.INCOMPATIBLE)
        model.selected(mockk<Uri>()); runCurrent()
        assertEquals(prepared, model.state.value.prepared)
        model.install(); runCurrent()
        assertEquals(ModelFailure.INCOMPATIBLE, model.state.value.error)
        assertFalse(model.state.value.success); assertFalse(model.state.value.busy)
        coVerify { repository.discardImport(prepared) }
    }
    @Test fun beginningExecutionAfterFileSelectionBlocksCommitAndLeavesNoStage() = runTest {
        val model = model()
        coEvery { repository.prepareImport(any()) } returns prepared
        model.selected(mockk<Uri>()); runCurrent()
        every { processing.isRunning() } returns true
        model.install(); runCurrent()
        assertEquals(ModelFailure.BUSY, model.state.value.error)
        coVerify(exactly = 0) { repository.installImport(any(), any(), any()) }
        coVerify { repository.discardImport(prepared) }
    }
    @Test fun cancellingConfirmationDiscardsCandidateWithoutChangingModels() = runTest {
        val model = model()
        coEvery { repository.prepareImport(any()) } returns prepared
        model.selected(mockk<Uri>()); runCurrent(); model.discard(); runCurrent()
        assertNull(model.state.value.prepared)
        coVerify { repository.discardImport(prepared) }
        coVerify(exactly = 0) { repository.installImport(any(), any(), any()) }
    }
}
