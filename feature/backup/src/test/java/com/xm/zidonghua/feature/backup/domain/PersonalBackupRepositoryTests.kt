package com.xm.zidonghua.feature.backup.domain

import android.app.Application
import android.graphics.Point
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.database.ClickDatabase
import com.xm.zidonghua.core.database.entity.*
import com.xm.zidonghua.core.domain.IRepository
import com.xm.zidonghua.core.domain.model.action.RunScene
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.feature.backup.data.*
import io.mockk.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.toList
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

@RunWith(AndroidJUnit4::class)
@Config(sdk=[29],application=Application::class)
class PersonalBackupRepositoryTests {
    private val context=ApplicationProvider.getApplicationContext<Application>()
    private val database=mockk<ClickDatabase>(relaxed=true)
    private val scenes=mockk<IRepository>(relaxed=true)
    private val groups=mockk<BackupGroupsStore>(relaxed=true)
    private val repository=BackupRepository(context,database,scenes,groups)
    private val file=File(context.cacheDir,"repo-unified.zip")
    private val data=unifiedArchive()
    @After fun cleanup() {file.delete()}
    private suspend fun import(size:Point=Point(1280,2856)):List<Backup> {
        BackupEngine(context.filesDir,context.cacheDir,context.contentResolver).createBackup(Uri.fromFile(file),data) { _,_-> }
        return repository.restoreScenarioBackup(Uri.fromFile(file),size).toList()
    }
    private fun succeed() {
        coEvery { scenes.addScenario(any()) } returnsMany listOf(40L,50L)
        coEvery { scenes.updateScenario(any(),any(),any()) } returns true
    }
    @Test fun `all scene IDs are allocated before content and referenced scenes use remapped IDs`()=runBlocking {
        succeed()
        val saved=mutableListOf<List<RuleEvent>>()
        coEvery { scenes.updateScenario(any(),capture(saved),any()) } returns true
        assertEquals(Backup.Completed(2,0,false),import().last())
        assertEquals(50L,(saved.first().single().actions.single() as RunScene).targetScenarioId!!.databaseId)
        coVerify { groups.restore(data.groups,mapOf("scene:1" to "scene:40","scene:2" to "scene:50")) }
        coVerifyOrder {scenes.addScenario(any());scenes.addScenario(any());scenes.updateScenario(any(),any(),any())}
    }
    @Test fun `content save failure rolls back all allocated scenes without publishing groups`()=runBlocking {
        succeed();coEvery {scenes.updateScenario(any(),any(),any())} returns false
        assertEquals(Backup.Error,import().last())
        coVerify(exactly=1) {scenes.deleteScenario(Identifier(databaseId=40))}
        coVerify(exactly=1) {scenes.deleteScenario(Identifier(databaseId=50))}
        coVerify(exactly=0) {groups.restore(any(),any())}
    }
    @Test fun `cancellation propagates and rolls back allocated scenes`()=runBlocking {
        succeed();coEvery {scenes.updateScenario(any(),any(),any())} throws CancellationException("Synthetic cancellation")
        assertTrue(runCatching {import()}.exceptionOrNull() is CancellationException)
        coVerify(exactly=1) {scenes.deleteScenario(Identifier(databaseId=40))}
        coVerify(exactly=1) {scenes.deleteScenario(Identifier(databaseId=50))}
    }
    @Test fun `group publication failure attempts every row cleanup even if one deletion fails`()=runBlocking {
        succeed();coEvery {groups.restore(any(),any())} throws IllegalStateException("Synthetic storage error")
        coEvery {scenes.deleteScenario(Identifier(databaseId=50))} throws IllegalStateException("Synthetic deletion error")
        assertEquals(Backup.Error,import().last())
        coVerify(exactly=1) {scenes.deleteScenario(Identifier(databaseId=40))}
        coVerify(exactly=1) {scenes.deleteScenario(Identifier(databaseId=50))}
    }
    @Test fun `screen size warning preserves a usable import`()=runBlocking {
        succeed();assertEquals(Backup.Completed(2,0,true),import(Point(720,1280)).last())
    }
    @Test fun `selected export includes transitive scene calls and only associated groups`()=runBlocking {
        coEvery {database.scenarioDao().getCompleteScenario(1)} returns data.scenarios[0]
        coEvery {database.scenarioDao().getCompleteScenario(2)} returns data.scenarios[1]
        coEvery {groups.snapshot()} returns BackupGroups(listOf("Group","Unrelated"),mapOf("scene:1" to "Group","scene:99" to "Unrelated"))
        assertEquals(Backup.Completed(2,0,false),repository.createScenarioBackup(Uri.fromFile(file),listOf(1),Point(1280,2856)).toList().last())
        BackupEngine(context.filesDir,context.cacheDir,context.contentResolver).loadBackup(Uri.fromFile(file)).use {
            assertEquals(setOf(1L,2L),it.data.scenarios.map { scene->scene.scenario.id }.toSet())
            assertEquals(listOf("Group"),it.data.groups.names)
            assertEquals(mapOf("scene:1" to "Group"),it.data.groups.assignments)
        }
    }
}
