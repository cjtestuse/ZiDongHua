package com.xm.zidonghua.feature.smart.config.ui.action.scene

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.model.action.Action
import com.xm.zidonghua.core.domain.model.action.RunScene
import com.xm.zidonghua.core.domain.IRepository
import com.xm.zidonghua.core.domain.model.scenario.ScenarioSummary
import com.xm.zidonghua.feature.smart.config.domain.EditionRepository
import com.xm.zidonghua.feature.smart.config.domain.model.*
import io.mockk.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk=[29])
class RunSceneViewModelTests {
    private val target=Identifier(databaseId=71)
    private val draft=RunScene(Identifier(tempId=1),Identifier(tempId=2),"Run",0,target,"Reusable")
    private val edited=MutableStateFlow(EditedElementState<Action>(draft,true,true))
    private val owner = MutableStateFlow(EditedElementState(
        com.xm.zidonghua.core.domain.model.scenario.Scenario(Identifier(databaseId=90), "Owner",720),false,true))
    private val state=mockk<IEditionState> {
        every { editedActionState } returns edited
        every { scenarioState } returns owner
    }
    private val edition=mockk<EditionRepository>(relaxed=true) {
        every { editionState } returns state
        every { isEditingAction } returns flowOf(true)
    }
    private val summaries=MutableStateFlow(listOf(summary(target,"Reusable",1)))
    private val repository=mockk<IRepository> { every { scenarioSummaries } returns summaries }
    private fun summary(id:Identifier,name:String,count:Int)=ScenarioSummary(id,name,720,eventCount=count)
    private fun TestScope.model():RunSceneViewModel {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        return RunSceneViewModel(edition,repository)
    }
    @After fun cleanup() { Dispatchers.resetMain() }
    @Test fun `selector exposes only saved nonempty scenes in name order`() = runTest {
        summaries.value=listOf(summary(Identifier(databaseId=2),"Zulu",1),summary(Identifier(databaseId=3),"Empty",0),summary(target,"alpha",2))
        val model=model();runCurrent()
        assertEquals(listOf("alpha","Zulu"),model.getAvailableScenes().map { it.name })
        verify(exactly=0) { repository.scenarios }
    }
    @Test fun `deleting or emptying selected scene immediately disables save`() = runTest {
        val model=model();var valid=false
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { model.isValidAction.collect { valid=it } }
        runCurrent();assertTrue(valid)
        summaries.value=listOf(summary(target,"Reusable",0));runCurrent();assertFalse(valid)
        summaries.value=listOf(summary(target,"Reusable",1));runCurrent();assertTrue(valid)
        summaries.value=emptyList();runCurrent();assertFalse(valid)
    }
    @Test fun `unselected draft cannot save even when scenes exist`() = runTest {
        edited.value=EditedElementState(draft.copy(targetScenarioId=null,targetScenarioName=null),true,false)
        val model=model();runCurrent()
        assertFalse(model.isValidAction.first())
        assertTrue(model.isSceneSelectorEnabled.first())
    }
    @Test fun `current scene cannot select itself and switching owner refreshes availability`() = runTest {
        summaries.value = listOf(summary(target, "Reusable", 1), summary(Identifier(databaseId=90), "Owner", 1))
        val model=model(); runCurrent()
        assertEquals(listOf(target),model.getAvailableScenes().map { it.id })
        owner.value = owner.value.copy(value=owner.value.value!!.copy(id=target))
        runCurrent()
        assertEquals(listOf(Identifier(databaseId=90)),model.getAvailableScenes().map { it.id })
        assertFalse(model.isValidAction.first())
    }

    @Test fun `selected label tracks target renaming without changing the action draft`() = runTest {
        val model = model()
        var label: String? = null
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { model.targetScenarioName.collect { label = it } }
        runCurrent()
        assertEquals("Reusable", label)
        summaries.value = listOf(summary(target, "Renamed target", 0))
        runCurrent()
        assertEquals("Renamed target", label)
        assertEquals("Reusable", (edited.value.value as RunScene).targetScenarioName)
        verify(exactly = 0) { edition.updateEditedAction(any()) }
    }

}
