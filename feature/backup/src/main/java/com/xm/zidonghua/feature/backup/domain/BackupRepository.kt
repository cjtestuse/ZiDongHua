/* Copyright (C) 2026 Kevin Buzeau. Licensed under GPL-3.0-or-later. */
package com.xm.zidonghua.feature.backup.domain

import android.content.Context
import android.graphics.Point
import android.net.Uri
import com.xm.zidonghua.core.base.diagnostics.*
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.database.ClickDatabase
import com.xm.zidonghua.core.database.entity.*
import com.xm.zidonghua.core.domain.IRepository
import com.xm.zidonghua.core.domain.model.scenario.toDomain
import com.xm.zidonghua.feature.backup.data.*
import com.xm.zidonghua.feature.backup.data.smart.hasDifferentScreenSize
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class BackupRepository @Inject constructor(
    @ApplicationContext context: Context,
    private val database: ClickDatabase,
    private val repository: IRepository,
    private val groupsStore: BackupGroupsStore,
) {
    private val filesDir = context.filesDir
    private val engine = BackupEngine(filesDir, context.cacheDir, context.contentResolver)
    private val mutex = Mutex()

    fun createScenarioBackup(zipFileUri: Uri, scenarios: List<Long>, screenSize: Point, exportAll: Boolean = false) = channelFlow {
        mutex.withLock {
            DiagnosticLog.trace(DiagnosticOperation.BACKUP_EXPORT, sampled = false) { diagnostic ->
                DiagnosticLog.record(DiagnosticEvent.BACKUP_EXPORT_STARTED)
                try {
                    val selected = if (exportAll) repository.scenarioSummaries.first().map { it.id.databaseId } else scenarios
                    val included = linkedMapOf<Long, CompleteScenario>()
                    val pending = java.util.ArrayDeque(selected.distinct())
                    while (pending.isNotEmpty()) {
                        currentCoroutineContext().ensureActive()
                        val id = pending.removeFirst()
                        if (id in included) continue
                        require(included.size < 10_000)
                        val scene = checkNotNull(database.scenarioDao().getCompleteScenario(id)) { "Referenced scene no longer exists" }
                        included[id] = scene
                        scene.events.flatMap { it.actions }.flatMap { it.allActions() }.filter { it.action.type == ActionType.SCENE }
                            .forEach { pending.addLast(checkNotNull(it.action.targetScenarioId)) }
                    }
                    val data = PersonalArchive(screenWidth = screenSize.x, screenHeight = screenSize.y, scenarios = included.values.toList())
                    val groups = groupsStore.snapshot().let { snapshot ->
                        val assignments = snapshot.assignments.filterKeys { it in data.scenarioKeys() }
                        snapshot.copy(names = if (exportAll) snapshot.names else assignments.values.distinct().sorted(), assignments = assignments)
                    }
                    engine.createBackup(zipFileUri, data.copy(groups = groups)) { current, max -> send(Backup.Loading(current, max)) }
                    DiagnosticLog.record(DiagnosticEvent.BACKUP_COMPLETED, mapOf(DiagnosticMetric.COUNT to data.scenarioCount.toLong()))
                    send(Backup.Completed(data.scenarioCount, 0, false))
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (failure: Exception) {
                    diagnostic.finish(DiagnosticOutcome.FAILED, DiagnosticReason.EXCEPTION, failure)
                    DiagnosticLog.record(DiagnosticEvent.BACKUP_FAILED, failure = failure); send(Backup.Error)
                }
            }
        }
    }

    fun restoreScenarioBackup(zipFileUri: Uri, screenSize: Point) = channelFlow {
        mutex.withLock {
            DiagnosticLog.trace(DiagnosticOperation.BACKUP_IMPORT, sampled = false) { diagnostic ->
                DiagnosticLog.record(DiagnosticEvent.BACKUP_IMPORT_STARTED)
                try {
                    send(Backup.Loading(0, null))
                    engine.loadBackup(zipFileUri).use { archive ->
                        send(Backup.Verification)
                        restoreArchive(archive) { current, max -> send(Backup.Loading(current, max)) }
                        DiagnosticLog.record(DiagnosticEvent.BACKUP_COMPLETED, mapOf(DiagnosticMetric.COUNT to archive.data.scenarioCount.toLong()))
                        send(Backup.Completed(archive.data.scenarioCount, 0, hasDifferentScreenSize(
                            archive.data.screenWidth, archive.data.screenHeight, screenSize.x, screenSize.y)))
                    }
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (failure: Exception) {
                    diagnostic.finish(DiagnosticOutcome.FAILED, DiagnosticReason.EXCEPTION, failure)
                    DiagnosticLog.record(DiagnosticEvent.BACKUP_FAILED, failure = failure); send(Backup.Error)
                }
            }
        }
    }

    /** Allocate scene IDs first, then save remapped content. Failed imports remove only their own rows/files. */
    private suspend fun restoreArchive(archive: LoadedArchive, progress: suspend (Int, Int) -> Unit) {
        val restored = linkedMapOf<Long, Long>()
        val files = mutableListOf<File>()
        val paths = mutableMapOf<String, String>()
        var committed = false
        try {
            for (source in archive.data.scenarios) {
                currentCoroutineContext().ensureActive()
                val scene = source.toDomain(cleanIds = true).first
                withContext(NonCancellable) {
                    val id = repository.addScenario(scene.copy(eventCount = 0, stats = null))
                    check(id > 0); restored[source.scenario.id] = id
                }
            }
            var completed = 0
            for (source in archive.data.scenarios) {
                val prepared = source.copy(events = source.events.map { event -> event.mapConfiguration(
                    condition = { condition -> condition.path?.let { asset ->
                        condition.copy(path = paths.getOrPut(asset) {
                            val file = File(filesDir, "Condition_${UUID.randomUUID().mostSignificantBits}.png")
                            files += file
                            archive.asset(asset).inputStream().use { input -> file.outputStream().use { input.copyTo(it) } }
                            file.name
                        })
                    } ?: condition },
                    transformAction = { action -> if (action.type == ActionType.SCENE)
                        action.copy(targetScenarioId = checkNotNull(restored[action.targetScenarioId])) else action },
                ) })
                val (scene, rules, counters) = prepared.toDomain(cleanIds = true)
                check(repository.updateScenario(scene.copy(id = Identifier(databaseId = checkNotNull(restored[source.scenario.id]))), rules, counters))
                progress(++completed, archive.data.scenarioCount)
            }
            withContext(NonCancellable) {
                groupsStore.restore(archive.data.groups, restored.mapKeys { "scene:${it.key}" }.mapValues { "scene:${it.value}" })
                committed = true
            }
        } finally {
            if (!committed) withContext(NonCancellable) {
                var cleanupFailure: Exception? = null
                restored.values.toList().asReversed().forEach { id ->
                    try { repository.deleteScenario(Identifier(databaseId = id)) }
                    catch (failure: Exception) { if (cleanupFailure == null) cleanupFailure = failure else cleanupFailure.addSuppressed(failure) }
                }
                if (cleanupFailure == null) files.forEach { it.delete() }
                cleanupFailure?.let { throw it }
            }
        }
    }
}
