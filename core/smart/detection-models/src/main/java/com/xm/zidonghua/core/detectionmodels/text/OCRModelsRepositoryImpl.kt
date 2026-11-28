package com.xm.zidonghua.core.detectionmodels.text

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.AtomicFile
import com.xm.zidonghua.core.base.di.Dispatcher
import com.xm.zidonghua.core.base.di.HiltCoroutineDispatchers.IO
import com.xm.zidonghua.core.base.diagnostics.*
import com.xm.zidonghua.core.detectionmodels.text.data.*
import com.xm.zidonghua.core.detectionmodels.text.domain.*
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.Closeable
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
internal class OCRModelsRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    @Dispatcher(IO) private val io: CoroutineDispatcher,
) : OCRModelsRepository {
    private val scope = CoroutineScope(SupervisorJob() + io)
    private val initialization = Mutex()
    private val usage = Mutex()
    private var initialized = false
    private val root = File(context.filesDir, "models/offline")
    private val bundled = File(root, "bundled")
    private val imported = File(root, "imported")
    private val staging = File(context.cacheDir, "ocr-imports")
    private val installed = MutableStateFlow<Set<OCRModel.Recognition>>(emptySet())
    private val builtins = setOf(OCRAlphabet.CHINESE_SIMPLIFIED, OCRAlphabet.LATIN)

    override val recognitionModels: Flow<Set<OCRModel.Recognition>> = flow {
        ready()
        emitAll(installed)
    }
    override fun refreshOcrModels() { scope.launch { ready(); publish() } }

    private suspend fun ready() = withContext(io) {
        initialization.withLock {
            if (initialized) return@withLock
            root.mkdirs(); bundled.mkdirs(); imported.mkdirs(); staging.mkdirs()
            staging.listFiles().orEmpty().filter { it.lastModified() < System.currentTimeMillis() - 86_400_000 }
                .forEach { it.deleteRecursively() }
            extractBuiltin("detect", File(bundled, "detect"), setOf("det.ncnn.bin", "det.ncnn.param"))
            for (alphabet in builtins) {
                extractBuiltin("recognize/" + alphabet.name.lowercase(), File(bundled, alphabet.name),
                    setOf("rec.ncnn.bin", "rec.ncnn.param", "dict.txt"))
            }
            initialized = true
            publish()
        }
    }

    private fun extractBuiltin(asset: String, destination: File, names: Set<String>) {
        if (names.all { File(destination, it).length() > 0 }) return
        val candidate = File(bundled, ".extract-" + UUID.randomUUID())
        try {
            check(candidate.mkdirs())
            for (name in names) context.assets.open("models/text/" + asset + "/" + name).use { input ->
                File(candidate, name).outputStream().use(input::copyTo)
            }
            destination.deleteRecursively()
            check(candidate.renameTo(destination))
        } finally { candidate.deleteRecursively() }
    }

    private fun pointer(alphabet: OCRAlphabet) = AtomicFile(File(imported, alphabet.name + ".active"))
    private fun importedDirectory(alphabet: OCRAlphabet): File? = runCatching {
        val name = pointer(alphabet).openRead().bufferedReader().use { it.readText() }.trim()
        require(UUID.fromString(name).toString() == name)
        File(imported, name).takeIf { directory -> listOf("rec.ncnn.bin", "rec.ncnn.param", "dict.txt").all { File(directory, it).length() > 0 } }
    }.getOrNull()

    private fun model(alphabet: OCRAlphabet): OCRModel.Recognition {
        val custom = importedDirectory(alphabet)
        val directory = custom ?: File(bundled, alphabet.name).takeIf { alphabet in builtins }
        return OCRModel.Recognition(
            state = if (directory != null) OCRModelState.Installed(directory.path, custom != null,
                directory.listFiles().orEmpty().sumOf { it.length() }) else OCRModelState.Unavailable,
            alphabet = alphabet,
        )
    }
    private fun publish() { installed.value = OCRAlphabet.entries.map(::model).toSet() }
    override suspend fun getDetectionModel(): OCRModel.Detection = withContext(io) {
        ready(); OCRModel.Detection(OCRModelState.Installed(File(bundled, "detect").path))
    }
    override suspend fun getRecognitionModel(alphabet: OCRAlphabet): OCRModel.Recognition = withContext(io) { ready(); model(alphabet) }
    override suspend fun getRecognitionModelPath(alphabet: OCRAlphabet): String? =
        (getRecognitionModel(alphabet).state as? OCRModelState.Installed)?.path

    override suspend fun acquireModelUsage(): Closeable {
        val owner = Any()
        usage.lock(owner)
        return Closeable { usage.unlock(owner) }
    }

    override suspend fun prepareImport(uri: Uri): PreparedOCRModel = DiagnosticLog.trace(DiagnosticOperation.MODEL_PREPARE, sampled = false) { withContext(io) {
        ready()
        val token = UUID.randomUUID().toString()
        val directory = File(staging, token)
        val archive = File(staging, token + ".zip")
        try {
            check(directory.mkdirs())
            context.contentResolver.openInputStream(uri)?.use { input ->
                archive.outputStream().use { output ->
                    val buffer = ByteArray(8192); var total = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = input.read(buffer); if (count < 0) break
                        total += count; require(total <= MAX_MODEL_ARCHIVE_BYTES)
                        output.write(buffer, 0, count)
                    }
                }
            } ?: throw ModelException(ModelFailure.STORAGE)
            extractRecognitionModel(archive, directory)
            validateRecognitionFiles(directory)
            val metadata = File(directory, "model.json")
            val declared = if (metadata.exists()) {
                require(metadata.length() <= 16_384)
                val data = JSONObject(metadata.readText())
                require(data.getString("format") == "zidonghua-ocr" && data.getInt("version") == 1)
                OCRAlphabet.valueOf(data.getString("alphabet"))
            } else null
            val displayName = runCatching { context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            } }.getOrNull() ?: uri.lastPathSegment.orEmpty()
            val inferred = runCatching { OCRAlphabet.valueOf(displayName.substringAfterLast('/').substringBeforeLast('.').uppercase()) }.getOrNull()
            PreparedOCRModel(token, declared ?: inferred, directory.listFiles().orEmpty().sumOf { it.length() })
        } catch (cancelled: CancellationException) { directory.deleteRecursively(); throw cancelled }
        catch (failure: Exception) {
            directory.deleteRecursively()
            throw if (failure is ModelException) failure else ModelException(ModelFailure.INVALID_ARCHIVE, failure)
        } finally { archive.delete() }
    } }

    private fun preparedDirectory(prepared: PreparedOCRModel): File {
        require(UUID.fromString(prepared.token).toString() == prepared.token)
        return File(staging, prepared.token).also {
            if (!it.isDirectory) throw ModelException(ModelFailure.STALE_IMPORT)
        }
    }
    override suspend fun discardImport(prepared: PreparedOCRModel) = withContext(io) {
        runCatching { preparedDirectory(prepared).deleteRecursively() }; Unit
    }

    override suspend fun installImport(prepared: PreparedOCRModel, alphabet: OCRAlphabet,
        validate: suspend (String, String, OCRAlphabet) -> Boolean) = withContext(io) {
        ready()
        if (!usage.tryLock()) throw ModelException(ModelFailure.BUSY)
        try {
            DiagnosticLog.trace(DiagnosticOperation.MODEL_IMPORT, mapOf(DiagnosticMetric.KIND to alphabet.ordinal.toLong()), sampled = false) {
                val candidate = preparedDirectory(prepared)
                require(prepared.alphabet == null || prepared.alphabet == alphabet)
                validateRecognitionFiles(candidate)
                if (!validate(File(bundled, "detect").path, candidate.path, alphabet)) throw ModelException(ModelFailure.INCOMPATIBLE)
                currentCoroutineContext().ensureActive()
                val previous = importedDirectory(alphabet)
                val destination = File(imported, UUID.randomUUID().toString())
                check(candidate.renameTo(destination))
                try {
                    val file = pointer(alphabet); val output = file.startWrite()
                    try { output.write(destination.name.toByteArray()); file.finishWrite(output) }
                    catch (failure: Throwable) { file.failWrite(output); throw failure }
                } catch (failure: Throwable) { destination.deleteRecursively(); throw failure }
                previous?.deleteRecursively()
                publish()
            }
        } finally { usage.unlock() }
    }

    override suspend fun removeImported(alphabet: OCRAlphabet, mayRemove: suspend () -> Boolean) = withContext(io) {
        ready()
        if (!usage.tryLock()) throw ModelException(ModelFailure.BUSY)
        try {
            DiagnosticLog.trace(DiagnosticOperation.MODEL_REMOVE, mapOf(DiagnosticMetric.KIND to alphabet.ordinal.toLong()), sampled = false) {
                val directory = importedDirectory(alphabet) ?: return@trace
                if (alphabet !in builtins && !mayRemove()) throw ModelException(ModelFailure.REFERENCED)
                pointer(alphabet).delete()
                directory.deleteRecursively()
                publish()
            }
        } finally { usage.unlock() }
    }
}
