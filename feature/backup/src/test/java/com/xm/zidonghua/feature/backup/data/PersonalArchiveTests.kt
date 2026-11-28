package com.xm.zidonghua.feature.backup.data

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.database.entity.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.zip.*

@RunWith(AndroidJUnit4::class)
@Config(sdk=[29],application=Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PersonalArchiveTests {
    private val context=ApplicationProvider.getApplicationContext<Application>()
    private val engine=BackupEngine(context.filesDir,context.cacheDir,context.contentResolver)
    private val zip=File(context.cacheDir,"unified-backup.zip")
    @After fun cleanup() { zip.delete();context.filesDir.listFiles()?.filter { it.name.startsWith("Condition_") }?.forEach { it.delete() } }
    private fun raw(data:PersonalArchive,extras:Map<String,ByteArray> = emptyMap()) {
        ZipOutputStream(zip.outputStream()).use { out ->
            (mapOf("manifest.json" to Json.encodeToString(data).toByteArray())+extras).forEach { (name,bytes)->
                out.putNextEntry(ZipEntry(name));out.write(bytes);out.closeEntry()
            }
        }
    }
    private fun reject(data:PersonalArchive,extras:Map<String,ByteArray> = emptyMap())=runBlocking {
        raw(data,extras)
        assertTrue(runCatching { engine.loadBackup(Uri.fromFile(zip)).use {} }.isFailure)
        assertTrue(context.cacheDir.listFiles().orEmpty().none { it.name.startsWith("backup_") })
    }
    @Test fun `one current format preserves empty scenes groups and scene calls`()=runBlocking {
        val data=unifiedArchive().copy(scenarios=(unifiedArchive().scenarios+sceneEntity(3)).map { it.copy(scenario=it.scenario.copy(createdAtMs=123456789L+it.scenario.id)) })
        engine.createBackup(Uri.fromFile(zip),data) { _,_-> }
        engine.loadBackup(Uri.fromFile(zip)).use { assertEquals(data,it.data);assertEquals(3,it.data.scenarioCount) }
    }
    @Test fun `ZIP export and import preserve all rule randomization modes`() = runBlocking {
        val source = sceneEntity(1, listOf(pauseEntity(1, 10)))
        val events = listOf<Boolean?>(null, true, false).mapIndexed { index, override ->
            val owner = 10L + index
            source.events.single().copy(event = source.events.single().event.copy(id = owner, priority = index, randomize = override),
                actions = listOf(pauseEntity(20L + index, owner)))
        }
        val data = PersonalArchive(screenWidth = 1280, screenHeight = 2856,
            scenarios = listOf(source.copy(scenario = source.scenario.copy(randomize = true), events = events)))
        engine.createBackup(Uri.fromFile(zip), data) { _, _ -> }
        engine.loadBackup(Uri.fromFile(zip)).use { loaded ->
            assertEquals(data, loaded.data)
            assertEquals(listOf(null, true, false), loaded.data.scenarios.single().events.map { it.event.randomize })
        }
    }
    @Test fun `historical and unknown archive formats are rejected`() {
        reject(unifiedArchive().copy(format="zidonghua-personal",version=2))
        reject(unifiedArchive().copy(version=99))
    }
    @Test fun `duplicate identifiers dangling references and recursive calls are rejected`() {
        val data=unifiedArchive()
        reject(data.copy(scenarios=listOf(data.scenarios.first(),data.scenarios.first())))
        reject(data.copy(scenarios=listOf(data.scenarios.first())))
        val cycle=data.scenarios[1].copy(events=listOf(CompleteEventEntity(EventEntity(20,2,"Cycle",1,0),
            listOf(CompleteActionEntity(ActionEntity(2,20,name="Call",type=ActionType.SCENE,targetScenarioId=1,targetScenarioName="Scene1"),emptyList(),emptyList())),emptyList())))
        reject(data.copy(scenarios=listOf(data.scenarios[0],cycle)))
    }
    @Test fun `path traversal unreferenced files and incomplete actions are rejected`() {
        reject(unifiedArchive(),mapOf("../escape" to byteArrayOf(1)))
        reject(unifiedArchive(),mapOf("assets/00000000-0000-0000-0000-000000000000.png" to byteArrayOf(1)))
        reject(unifiedArchive().copy(scenarios=listOf(sceneEntity(2,listOf(pauseEntity(2,20,-1))))))
    }
    @Test fun `images in wait branch and repetition become portable exact-pixel assets`()=runBlocking {
        val owned=File(context.filesDir,"Condition_-42.png")
        val bitmap=Bitmap.createBitmap(10,10,Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }
        owned.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG,100,it) };bitmap.recycle()
        val image=ConditionEntity(-1,10,"Image",ConditionType.ON_IMAGE_DETECTED,0,true,threshold=80,
            path=owned.name,areaLeft=0,areaTop=0,areaRight=10,areaBottom=10,detectionType=1)
        val set=ConditionSetEntity(listOf(image),1)
        val wait=CompleteActionEntity(ActionEntity(1,10,name="Wait",type=ActionType.WAIT_CONDITION,
            payload=AutomationPayloadCodec.encode(AutomationActionPayload(conditionSet=set))),emptyList(),emptyList())
        val branch=CompleteActionEntity(ActionEntity(2,10,name="Branch",type=ActionType.CONDITIONAL_GROUP,
            payload=AutomationPayloadCodec.encode(AutomationActionPayload(conditionSet=set,
                thenActions=listOf(pauseEntity(-3,10)),elseActions=listOf(pauseEntity(-4,10))))),emptyList(),emptyList())
        val source=sceneEntity(1,listOf(wait,branch)).let { it.copy(events=it.events.map { event->event.copy(event=event.event.copy(
            actionGroupRepetition=AutomationPayloadCodec.encode(ActionGroupRepetitionEntity("UNTIL",endConditions=set)))) }) }
        val data=PersonalArchive(screenWidth=1280,screenHeight=2856,scenarios=listOf(source))
        engine.createBackup(Uri.fromFile(zip),data) { _,_-> }
        engine.loadBackup(Uri.fromFile(zip)).use { loaded ->
            val paths=loaded.data.scenarios.single().events.single().allConditions().mapNotNull { it.path }
            assertEquals(3,paths.size);assertEquals(1,paths.distinct().size)
            assertTrue(paths.all { it.startsWith("assets/") })
            val restored=readBitmap(loaded.asset(paths.first()),10,10)!!
            assertEquals(Color.BLUE,restored.getPixel(3,3));restored.recycle()
        }
    }
    @Test fun `missing or external captures never read arbitrary device files`()=runBlocking {
        val image=ConditionEntity(1,10,"Image",ConditionType.ON_IMAGE_DETECTED,0,true,threshold=80,
            path="../private.png",areaLeft=0,areaTop=0,areaRight=10,areaBottom=10,detectionType=1)
        val data=PersonalArchive(screenWidth=1280,screenHeight=2856,scenarios=listOf(sceneEntity(1,listOf(pauseEntity(1,10)),listOf(image))))
        assertTrue(runCatching { engine.createBackup(Uri.fromFile(zip),data) { _,_-> } }.isFailure)
    }
    @Test fun `nested conditional payloads cannot bypass the single-level protocol`() {
        val set=ConditionSetEntity(listOf(ConditionEntity(-1,10,"Timer",ConditionType.ON_TIMER_REACHED,0,true,timerValueMs=200,restartWhenReached=false)))
        val inner=CompleteActionEntity(ActionEntity(-2,10,name="Inner",type=ActionType.CONDITIONAL_GROUP,
            payload=AutomationPayloadCodec.encode(AutomationActionPayload(conditionSet=set,thenActions=listOf(pauseEntity(-3,10))))),emptyList(),emptyList())
        val outer=CompleteActionEntity(ActionEntity(1,10,name="Outer",type=ActionType.CONDITIONAL_GROUP,
            payload=AutomationPayloadCodec.encode(AutomationActionPayload(conditionSet=set,thenActions=listOf(inner)))),emptyList(),emptyList())
        reject(PersonalArchive(screenWidth=1280,screenHeight=2856,scenarios=listOf(sceneEntity(1,listOf(outer)))))
    }
    @Test fun `call depth limit remains enforced when descendants were validated earlier`() = runBlocking {
        fun chain(length: Int) = PersonalArchive(screenWidth=1280,screenHeight=2856,scenarios=(1..length).map { n ->
            val action = if (n == length) pauseEntity(n.toLong(), n * 10L)
                else CompleteActionEntity(ActionEntity(n.toLong(), n * 10L, name="Call", type=ActionType.SCENE,
                    targetScenarioId=n + 1L, targetScenarioName="Next"), emptyList(), emptyList())
            sceneEntity(n.toLong(), listOf(action))
        }.reversed())
        engine.createBackup(Uri.fromFile(zip),chain(16)) { _,_-> }
        engine.loadBackup(Uri.fromFile(zip)).use { assertEquals(16,it.data.scenarioCount) }
        reject(chain(17))
    }

    @Test fun `device acceptance fixture imports scene counts inline actions captures and child references`() = runBlocking {
        checkNotNull(javaClass.getResourceAsStream("/scene-rounds.zip")).use { input -> zip.outputStream().use { input.copyTo(it) } }
        engine.loadBackup(Uri.fromFile(zip)).use { loaded ->
            assertEquals(12, loaded.data.scenarioCount)
            val scenes=loaded.data.scenarios
            assertEquals(3,scenes.first{it.scenario.name.endsWith("三轮顺序")}.scenario.executionCount)
            assertTrue(scenes.first{it.scenario.name.endsWith("不限循环")}.scenario.isExecutionInfinite)
            assertEquals(2,scenes.first{it.scenario.name.endsWith("父场景")}.scenario.executionCount)
            assertEquals(17,scenes.first{it.scenario.name.endsWith("动作管理")}.events.first().actions.size)
        }
    }

}
