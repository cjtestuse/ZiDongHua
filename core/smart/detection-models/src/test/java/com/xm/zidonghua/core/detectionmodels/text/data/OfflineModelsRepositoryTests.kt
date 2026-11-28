package com.xm.zidonghua.core.detectionmodels.text.data

import android.app.Application
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.xm.zidonghua.core.detectionmodels.text.*
import com.xm.zidonghua.core.detectionmodels.text.domain.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class)
class OfflineModelsRepositoryTests {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    @Before fun clean() {
        File(context.filesDir, "models/offline").deleteRecursively()
        File(context.cacheDir, "ocr-imports").deleteRecursively()
    }
    private fun TestScope.repository() = OCRModelsRepositoryImpl(context, StandardTestDispatcher(testScheduler))
    private fun archive(name: String = "chinese_simplified.zip", invalid: Boolean = false): Uri {
        val file = File(context.cacheDir, name)
        file.parentFile!!.mkdirs()
        ZipOutputStream(file.outputStream()).use { zip ->
            for (entry in listOf("rec.ncnn.param", "rec.ncnn.bin", "dict.txt")) {
                zip.putNextEntry(ZipEntry(entry))
                if (invalid && entry == "rec.ncnn.param") zip.write("invalid param".toByteArray())
                else context.assets.open("models/text/recognize/chinese_simplified/" + entry).use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
        return Uri.fromFile(file)
    }
    private suspend fun expect(reason: ModelFailure, action: suspend () -> Unit) {
        try { action(); fail("Expected " + reason) }
        catch (failure: ModelException) { assertEquals(reason, failure.reason) }
    }
    @Test fun freshInstallationProvidesChineseEnglishAndNumbersOffline() = runTest {
        val repository = repository()
        val models = repository.recognitionModels.first().filter { it.state is OCRModelState.Installed }
        assertEquals(setOf(OCRAlphabet.CHINESE_SIMPLIFIED, OCRAlphabet.LATIN), models.map { it.alphabet }.toSet())
        val path = repository.getRecognitionModelPath(OCRAlphabet.CHINESE_SIMPLIFIED)!!
        val dictionary = File(path, "dict.txt").readLines().toSet()
        assertTrue(('A'..'Z').all { it.toString() in dictionary })
        assertTrue(('a'..'z').all { it.toString() in dictionary })
        assertTrue(('0'..'9').all { it.toString() in dictionary })
        assertTrue(listOf("中", "文", "自", "动", "化").all { it in dictionary })
        assertNotNull(repository.getDetectionModel())
    }
    @Test fun incompatibleImportPreservesModelAndReplacementSurvivesReopening() = runTest {
        val repository = repository()
        val previous = repository.getRecognitionModelPath(OCRAlphabet.CHINESE_SIMPLIFIED)
        val prepared = repository.prepareImport(archive())
        assertEquals(OCRAlphabet.CHINESE_SIMPLIFIED, prepared.alphabet)
        expect(ModelFailure.INCOMPATIBLE) { repository.installImport(prepared, OCRAlphabet.CHINESE_SIMPLIFIED) { _, _, _ -> false } }
        assertEquals(previous, repository.getRecognitionModelPath(OCRAlphabet.CHINESE_SIMPLIFIED))
        repository.installImport(prepared, OCRAlphabet.CHINESE_SIMPLIFIED) { detection, recognition, _ ->
            assertTrue(File(detection, "det.ncnn.bin").isFile)
            assertTrue(File(recognition, "dict.txt").isFile)
            true
        }
        assertTrue((repository.getRecognitionModel(OCRAlphabet.CHINESE_SIMPLIFIED).state as OCRModelState.Installed).imported)
        val reopened = repository()
        assertEquals(repository.getRecognitionModelPath(OCRAlphabet.CHINESE_SIMPLIFIED), reopened.getRecognitionModelPath(OCRAlphabet.CHINESE_SIMPLIFIED))
        reopened.removeImported(OCRAlphabet.CHINESE_SIMPLIFIED) { false }
        assertEquals(previous, reopened.getRecognitionModelPath(OCRAlphabet.CHINESE_SIMPLIFIED))
    }
    @Test fun invalidArchiveCannotBecomeInstalled() = runTest {
        val repository = repository()
        val before = repository.getRecognitionModelPath(OCRAlphabet.CHINESE_SIMPLIFIED)
        expect(ModelFailure.INVALID_ARCHIVE) { repository.prepareImport(archive(invalid = true)) }
        assertEquals(before, repository.getRecognitionModelPath(OCRAlphabet.CHINESE_SIMPLIFIED))
        assertTrue(File(context.cacheDir, "ocr-imports").listFiles().orEmpty().isEmpty())
    }
    @Test fun renamedArchiveRequiresLanguageAndDiscardInvalidatesToken() = runTest {
        val repository = repository()
        val prepared = repository.prepareImport(archive("renamed.zip"))
        assertNull(prepared.alphabet)
        repository.discardImport(prepared)
        expect(ModelFailure.STALE_IMPORT) { repository.installImport(prepared, OCRAlphabet.JAPANESE) { _, _, _ -> true } }
    }
    @Test fun referenceAndActiveExecutionProtectModelMutation() = runTest {
        val repository = repository()
        val prepared = repository.prepareImport(archive("japanese.zip"))
        repository.installImport(prepared, OCRAlphabet.JAPANESE) { _, _, _ -> true }
        expect(ModelFailure.REFERENCED) { repository.removeImported(OCRAlphabet.JAPANESE) { false } }
        val use = repository.acquireModelUsage()
        try {
            expect(ModelFailure.BUSY) { repository.removeImported(OCRAlphabet.JAPANESE) { true } }
            val next = repository.prepareImport(archive("replacement.zip"))
            expect(ModelFailure.BUSY) { repository.installImport(next, OCRAlphabet.JAPANESE) { _, _, _ -> true } }
            repository.discardImport(next)
        } finally { use.close() }
        repository.removeImported(OCRAlphabet.JAPANESE) { true }
        assertTrue(repository.getRecognitionModel(OCRAlphabet.JAPANESE).state is OCRModelState.Unavailable)
    }
    @Test fun cancellingValidationReleasesExecutionLockAndPreservesBuiltin() = runTest {
        val repository = repository()
        val prepared = repository.prepareImport(archive())
        val entered = CompletableDeferred<Unit>()
        val job = launch {
            repository.installImport(prepared, OCRAlphabet.CHINESE_SIMPLIFIED) { _, _, _ -> entered.complete(Unit); awaitCancellation() }
        }
        entered.await(); job.cancelAndJoin()
        val lease = repository.acquireModelUsage(); lease.close()
        assertFalse((repository.getRecognitionModel(OCRAlphabet.CHINESE_SIMPLIFIED).state as OCRModelState.Installed).imported)
        repository.discardImport(prepared)
    }
}
