/* Copyright (C) 2026 Kevin Buzeau. Licensed under GPL-3.0-or-later. */
package com.xm.zidonghua.feature.backup.data

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.xm.zidonghua.core.database.entity.*
import com.xm.zidonghua.core.domain.model.scenario.toDomain
import com.xm.zidonghua.core.domain.ext.allActions
import com.xm.zidonghua.core.domain.model.action.RunScene
import com.xm.zidonghua.core.database.entity.ConditionType
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.Closeable
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

internal class LoadedArchive(val data: PersonalArchive, val directory: File) : Closeable {
    fun asset(name: String): File = File(directory, name)
    override fun close() { directory.deleteRecursively() }
}

/** Extracts into a bounded private staging directory. No imported path is used as a device path. */
internal class BackupEngine(
    private val appDataDir: File,
    private val cacheDir: File,
    private val contentResolver: ContentResolver,
) {
    private val json = Json { encodeDefaults = true }

    suspend fun createBackup(uri: Uri, source: PersonalArchive, progress: suspend (Int, Int) -> Unit) {
        val stage = createStage()
        try {
            val assets = mutableMapOf<String, String>()
            fun capture(path: String, width: Int, height: Int): String = assets.getOrPut(path) {
                val name = "assets/${UUID.randomUUID()}.png"
                val bitmap = readBitmap(ownedSmartFile(path), width, height)
                checkNotNull(bitmap) { "Missing or invalid capture" }
                try { File(stage, name).outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) } }
                finally { bitmap.recycle() }
                name
            }
            val prepared = source.copy(scenarios = source.scenarios.map { scenario -> scenario.copy(events = scenario.events.map { event ->
                event.mapConfiguration(condition = { condition ->
                    if (condition.type != ConditionType.ON_IMAGE_DETECTED) condition
                    else condition.copy(path = capture(checkNotNull(condition.path),
                        checkNotNull(condition.areaRight) - checkNotNull(condition.areaLeft),
                        checkNotNull(condition.areaBottom) - checkNotNull(condition.areaTop)))
                })
            }) })
            validate(prepared, stage)
            val manifest = json.encodeToString(prepared).toByteArray(Charsets.UTF_8)
            require(manifest.size <= MAX_MANIFEST_BYTES)
            require(assets.size + 1 <= MAX_ENTRIES)
            require(manifest.size.toLong() + assets.values.sumOf { File(stage, it).length() } <= MAX_TOTAL_BYTES)
            progress(0, prepared.scenarioCount)
            ZipOutputStream(checkNotNull(contentResolver.openOutputStream(uri, "wt"))).use { zip ->
                zip.putNextEntry(ZipEntry(MANIFEST)); zip.write(manifest); zip.closeEntry()
                for (name in assets.values) {
                    currentCoroutineContext().ensureActive()
                    zip.putNextEntry(ZipEntry(name))
                    File(stage, name).inputStream().use { copyBounded(it, zip, MAX_ASSET_BYTES) }
                    zip.closeEntry()
                }
            }
            progress(prepared.scenarioCount, prepared.scenarioCount)
        } finally { stage.deleteRecursively() }
    }

    suspend fun loadBackup(uri: Uri): LoadedArchive {
        val stage = createStage()
        try {
            val names = mutableSetOf<String>()
            var total = 0L
            ZipInputStream(checkNotNull(contentResolver.openInputStream(uri))).use { zip ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val entry = zip.nextEntry ?: break
                    require(!entry.isDirectory && (entry.name == MANIFEST || ASSET.matches(entry.name)))
                    require(names.add(entry.name) && names.size <= MAX_ENTRIES)
                    val limit = if (entry.name == MANIFEST) MAX_MANIFEST_BYTES else MAX_ASSET_BYTES
                    File(stage, entry.name).outputStream().use { total += copyBounded(zip, it, limit) }
                    require(total <= MAX_TOTAL_BYTES)
                    zip.closeEntry()
                }
            }
            require(MANIFEST in names)
            val data = json.decodeFromString<PersonalArchive>(File(stage, MANIFEST).readText())
            validate(data, stage)
            val expected = data.scenarios.flatMap { it.events }.flatMap { it.allConditions() }.mapNotNull { it.path }.toSet() + MANIFEST
            require(names == expected) { "Unreferenced or missing archive entry" }
            return LoadedArchive(data, stage)
        } catch (failure: Throwable) { stage.deleteRecursively(); throw failure }
    }

    private fun createStage(): File = File(cacheDir, "backup_${UUID.randomUUID()}").also {
        check(File(it, "assets").mkdirs())
    }

    private fun ownedSmartFile(path: String): File {
        require(path.matches(Regex("Condition_-?[0-9]+\\.png")))
        return File(appDataDir, path).also { require(it.canonicalFile.parentFile == appDataDir.canonicalFile) }
    }

    private fun validate(data: PersonalArchive, stage: File) {
        require(data.format == "zidonghua-scenes" && data.version == 1)
        require(data.screenWidth in 1..32768 && data.screenHeight in 1..32768 && data.scenarioCount <= MAX_ENTRIES)
        fun ids(ids: List<Long>) { require(ids.all { it > 0 } && ids.distinct().size == ids.size) }
        ids(data.scenarios.map { it.scenario.id })
        var itemCount = 0
        fun image(condition: ConditionEntity) {
            if (condition.type != ConditionType.ON_IMAGE_DETECTED) { require(condition.path == null); return }
            val path = checkNotNull(condition.path)
            require(ASSET.matches(path))
            val bitmap = checkNotNull(readBitmap(File(stage, path), checkNotNull(condition.areaRight) - checkNotNull(condition.areaLeft),
                checkNotNull(condition.areaBottom) - checkNotNull(condition.areaTop))) { "Invalid capture" }
            bitmap.recycle()
        }
        val sceneIds = data.scenarios.map { it.scenario.id }.toSet()
        val graph = linkedMapOf<Long, Set<Long>>()
        for (scenario in data.scenarios) {
            require(scenario.scenario.name.isNotBlank())
            ids(scenario.events.map { it.event.id })
            for (event in scenario.events) {
                require(event.event.scenarioId == scenario.scenario.id)
                ids(event.conditions.map { it.id }); ids(event.actions.map { it.action.id })
                require(event.conditions.all { it.eventId == event.event.id })
                require(event.actions.all { it.action.eventId == event.event.id })
                val conditions = event.allConditions()
                val actions = event.actions.flatMap { it.allActions() }
                itemCount += conditions.size + actions.size + 1
                require(itemCount <= MAX_ENTRIES)
                conditions.forEach(::image)
                actions.filter { it.action.type == ActionType.SCENE }.forEach { require(it.action.targetScenarioId in sceneIds) }
            }
            val (domain, rules, _) = scenario.toDomain()
            require(domain.isExecutionLimitValid() && domain.detectionQuality > 0 && domain.computeRate.isFinite() && domain.computeRate in 0.0..1000.0)
            require(rules.all { it.isComplete() })
            graph[scenario.scenario.id] = rules.flatMap { it.allActions() }.filterIsInstance<RunScene>().map { checkNotNull(it.targetScenarioId).databaseId }.toSet()
        }
        val heights = mutableMapOf<Long, Int>()
        fun height(id: Long, stack: Set<Long>): Int {
            require(id in sceneIds && id !in stack && stack.size < 16) { "Missing or recursive scene call" }
            heights[id]?.let { return it }
            val result = 1 + (graph[id].orEmpty().maxOfOrNull { height(it, stack + id) } ?: 0)
            require(result <= 16) { "Scene call nesting limit" }
            heights[id] = result
            return result
        }
        sceneIds.forEach { height(it, emptySet()) }
        require(data.groups.names.all { it.isNotBlank() && it.length <= 24 })
        require(data.groups.names.distinctBy { it.lowercase() }.size == data.groups.names.size)
        require(data.groups.assignments.all { (key, name) -> key in data.scenarioKeys() && name in data.groups.names })
    }

}

internal fun readBitmap(file: File, width: Int, height: Int): Bitmap? {
    if (width <= 0 || height <= 0 || width.toLong() * height > MAX_IMAGE_PIXELS || !file.isFile) return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    if (bounds.outWidth != width || bounds.outHeight != height) return null
    return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 })
}

private suspend fun copyBounded(input: InputStream, output: OutputStream, limit: Int): Long {
    val buffer = ByteArray(8192)
    var size = 0L
    while (true) {
        currentCoroutineContext().ensureActive()
        val count = input.read(buffer)
        if (count == -1) return size
        size += count
        require(size <= limit)
        output.write(buffer, 0, count)
    }
}
private const val MANIFEST = "manifest.json"
private val ASSET = Regex("assets/[0-9a-f-]{36}\\.png")
private const val MAX_MANIFEST_BYTES = 16 * 1024 * 1024
private const val MAX_ASSET_BYTES = 64 * 1024 * 1024
private const val MAX_TOTAL_BYTES = 256L * 1024 * 1024
private const val MAX_ENTRIES = 10_000

private const val MAX_IMAGE_PIXELS = 32_000_000L
