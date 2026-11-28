package com.xm.zidonghua.feature.smart.config.ui

import android.app.Application
import android.view.LayoutInflater
import android.view.View
import androidx.appcompat.view.ContextThemeWrapper
import androidx.test.core.app.ApplicationProvider
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.IRepository
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.action.*
import com.xm.zidonghua.core.domain.model.action.toggleevent.EventToggle
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.domain.model.scenario.Scenario
import com.xm.zidonghua.core.ui.bindings.buttons.EditorListActions
import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.feature.smart.config.databinding.DialogActionsBinding
import com.xm.zidonghua.feature.smart.config.domain.*
import com.xm.zidonghua.feature.smart.config.ui.common.*
import io.mockk.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk=[29], application=Application::class, qualifiers="zh-rCN")
class BatchEditingTests {
    private fun id(n:Long)=Identifier(databaseId=n)
    private val scene=Scenario(id(1),"Scene",720)
    private val actions=(3L..5L).mapIndexed { index,n -> Pause(id(n),id(2),"Pause $n",index,100) }
    private val first=RuleEvent(id(2),scene.id,"First",AND,actions)
    private val toggle=ToggleEvent(id(10),id(6),"Toggle",0,eventToggles=listOf(EventToggle(id(11),id(10),first.id,ToggleEvent.ToggleType.ENABLE)))
    private val second=RuleEvent(id(6),scene.id,"Second",AND,listOf(toggle),priority=1)
    private suspend fun edition(): EditionRepository {
        val repository=mockk<IRepository>(relaxed=true) {
            coEvery {getScenario(1)} returns scene
            coEvery {getRules(1)} returns listOf(first,second)
            coEvery {getCounters(1)} returns emptyList()
        }
        return EditionRepository(repository,mockk(relaxed=true)).also { assertTrue(it.startEdition(1)) }
    }
    @Test fun `batch rule deletion and undo restore references together without resetting dirty baseline`()=runTest {
        val e=edition();e.deleteRules(setOf(first.id))
        assertTrue((e.editionState.getAllEditedEvents().single().actions.single() as ToggleEvent).eventToggles.isEmpty())
        assertTrue(e.editionState.scenarioCompleteState.first().hasChanged)
        assertTrue(e.undoRules());assertEquals(listOf(first,second),e.editionState.getAllEditedEvents())
        assertFalse(e.editionState.scenarioCompleteState.first().hasChanged)
    }
    @Test fun `batch copies get fresh ids and retarget references between copied rules`()=runTest {
        val e=edition();e.copyRules(setOf(first.id,second.id))
        val result=e.editionState.getAllEditedEvents()
        assertEquals(4,result.size);assertEquals(4,result.map {it.id}.distinct().size)
        assertEquals(result[2].id,(result[3].actions.single() as ToggleEvent).eventToggles.single().targetEventId)
        assertTrue(e.undoRules());assertEquals(listOf(first,second),e.editionState.getAllEditedEvents())
    }
    @Test fun `undo actions preserves other unsaved rule settings and original cancel reference`()=runTest {
        val e=edition();e.startEventEdition(first)
        e.updateEditedEvent(first.copy(name="Draft name"));e.deleteActions(setOf(id(3),id(5)))
        assertEquals(listOf(id(4)),e.editionState.getEditedEventActions<Action>()!!.map {it.id})
        assertTrue(e.undoActions());assertEquals(actions,e.editionState.getEditedEventActions<Action>())
        assertEquals("Draft name",e.editionState.getEditedEvent()!!.name)
        assertTrue(e.editionState.editedEventState.first().hasChanged)
        e.stopEventEdition();assertEquals(first,e.editionState.getAllEditedEvents().first())
        assertFalse(e.undoActions())
    }
    @Test fun `ordered multi move handles discontiguous selection and undo cannot be corrupted by normalization`()=runTest {
        val e=edition();e.startEventEdition(first)
        e.updateActionsOrder(moveSelection(actions,setOf(id(3),id(5)),1) {it.id})
        assertEquals(listOf(id(4),id(3),id(5)),e.editionState.getEditedEventActions<Action>()!!.map {it.id})
        assertTrue(e.undoActions());assertEquals(listOf(0,1,2),e.editionState.getEditedEventActions<Action>()!!.map {it.priority})
        e.copyActions(setOf(id(3),id(5)))
        val result=e.editionState.getEditedEventActions<Action>()!!
        assertEquals(5,result.size);assertEquals(5,result.map {it.id}.distinct().size)
        assertTrue(e.undoActions());assertEquals(actions,e.editionState.getEditedEventActions<Action>())
    }
    @Test fun `selection prunes removed ids and back exits selection before closing editor`() {
        val context=ContextThemeWrapper(ApplicationProvider.getApplicationContext<Application>(),com.xm.zidonghua.core.ui.R.style.AppTheme)
        val b=DialogActionsBinding.inflate(LayoutInflater.from(context));val toolbar=EditorListActions(b.layoutTopBar,b.creationButtons)
        val originalBack=b.layoutTopBar.buttonDismiss.contentDescription
        val selection=BatchSelection();var copied=emptySet<Identifier>()
        val controller=BatchEditor(b.batchEditor,selection,toolbar,{copied=it},{},{_,_->}, {false}, {})
        controller.update(actions.map {it.id to it.name.orEmpty()});controller.toggle(id(3));controller.toggle(id(5))
        assertEquals(View.GONE,b.creationButtons.root.visibility)
        assertEquals(context.getString(R.string.productivity_exit_selection),b.layoutTopBar.buttonDismiss.contentDescription)
        val density=context.resources.displayMetrics.density
        b.batchEditor.root.measure(View.MeasureSpec.makeMeasureSpec((360*density).toInt(),View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec((300*density).toInt(),View.MeasureSpec.AT_MOST))
        b.batchEditor.root.layout(0,0,b.batchEditor.root.measuredWidth,b.batchEditor.root.measuredHeight)
        assertTrue("Selection controls must remain compact",b.batchEditor.root.height<=168*density)
        for(button in listOf(b.batchEditor.batchCopy,b.batchEditor.batchMove,b.batchEditor.batchDelete)) {
            assertTrue(button.width>=48*density)
            val rect=android.graphics.Rect(0,0,button.width,button.height)
            b.batchEditor.root.offsetDescendantRectToMyCoords(button,rect)
            assertTrue(rect.right<=b.batchEditor.root.width)
        }
        controller.update(listOf(id(3) to "Remaining"));assertEquals(setOf(id(3)),selection.ids)
        b.batchEditor.batchCopy.performClick();assertEquals(setOf(id(3)),copied);assertFalse(controller.active)
        controller.toggle(id(3));assertTrue(toolbar.consumeSelectionBack());assertFalse(toolbar.consumeSelectionBack())
        assertEquals(originalBack,b.layoutTopBar.buttonDismiss.contentDescription)
    }
    @Test fun `selection exposes exit and all selection as text with reversible state`() {
        val context=ContextThemeWrapper(ApplicationProvider.getApplicationContext<Application>(),com.xm.zidonghua.core.ui.R.style.AppTheme)
        val b=DialogActionsBinding.inflate(LayoutInflater.from(context))
        val toolbar=EditorListActions(b.layoutTopBar,b.creationButtons)
        val state=BatchSelection()
        val controller=BatchEditor(b.batchEditor,state,toolbar,{},{},{_,_->},{false},{})
        controller.update(actions.map {it.id to it.name.orEmpty()})
        b.batchEditor.batchStart.performClick()
        assertEquals(View.VISIBLE,b.batchEditor.batchSelection.visibility)
        assertEquals("退出批量编辑",b.batchEditor.batchClose.text.toString())
        assertEquals("全选",b.batchEditor.batchAll.text.toString())
        assertFalse(b.batchEditor.batchCopy.isEnabled)
        b.batchEditor.batchAll.performClick()
        assertEquals(3,state.ids.size);assertEquals("取消全选",b.batchEditor.batchAll.text.toString())
        assertEquals("已选 3／3 项",b.batchEditor.batchCount.text.toString())
        b.batchEditor.batchAll.performClick()
        assertTrue(state.ids.isEmpty());assertEquals("全选",b.batchEditor.batchAll.text.toString())
        b.batchEditor.batchClose.performClick()
        assertFalse(controller.active);assertEquals(View.VISIBLE,b.batchEditor.batchNormal.visibility)
        assertEquals(View.GONE,b.batchEditor.batchSelection.visibility)
    }
    @Test fun `select all label changes never shift the selection toolbar height`() {
        val app=ApplicationProvider.getApplicationContext<Application>()
        for(width in listOf(320,360,427)) for(scale in listOf(1f,1.3f)) {
            val config=android.content.res.Configuration(app.resources.configuration).apply {fontScale=scale}
            val context=ContextThemeWrapper(app.createConfigurationContext(config),com.xm.zidonghua.core.ui.R.style.AppTheme)
            val b=DialogActionsBinding.inflate(LayoutInflater.from(context))
            val toolbar=EditorListActions(b.layoutTopBar,b.creationButtons)
            val controller=BatchEditor(b.batchEditor,BatchSelection(),toolbar,{},{},{_,_->},{false},{})
            controller.update(actions.map {it.id to it.name.orEmpty()});b.batchEditor.batchStart.performClick()
            fun height():Int {
                b.batchEditor.root.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(400,View.MeasureSpec.AT_MOST))
                b.batchEditor.root.layout(0,0,width,b.batchEditor.root.measuredHeight)
                return b.batchEditor.root.height
            }
            val before=height()
            val commands=listOf(b.batchEditor.batchAll,b.batchEditor.batchCopy,b.batchEditor.batchMove,b.batchEditor.batchDelete)
            assertEquals("Commands must fit one row at $width / $scale",1,commands.map {it.top}.distinct().size)
            for(command in commands) {
                assertTrue("Tap target too small",command.width>=48 && command.height>=48)
                assertEquals("Command name clipped",0,command.layout?.getEllipsisCount(0) ?: 0)
            }
            b.batchEditor.batchAll.performClick()
            assertEquals("Selection reflowed at $width / $scale",before,height())
            b.batchEditor.batchAll.performClick();assertEquals(before,height())
        }
    }
    @Test fun `cancelled recording restores prior undo history even after paused manual edits`()=runTest {
        val e=edition();e.startEventEdition(first);e.copyActions(setOf(id(3)))
        val before=e.editionState.getEditedEventActions<Action>()!!
        val context=ApplicationProvider.getApplicationContext<Application>()
        val recording=e.recordingDraft(context,false,0)
        recording.insert(null) { owner -> Pause(e.editedItemsBuilder.newActionIdentifier(),owner.id,"Recorded",0,10) }
        val manual=Pause(e.editedItemsBuilder.newActionIdentifier(),first.id,"Manual",0,10)
        e.startActionEdition(manual);e.upsertEditedAction()
        recording.cancel()
        assertEquals(before,e.editionState.getEditedEventActions<Action>())
        assertTrue(e.undoActions());assertEquals(actions,e.editionState.getEditedEventActions<Action>())
    }
    @Test fun `history is bounded and cleared on session reset`()=runTest {
        val e=edition();e.startEventEdition(first)
        repeat(15) { n -> e.updateActionsOrder(actions.map {it.copy(pauseDuration=n.toLong()+200)}) }
        var undoCount=0;while(e.undoActions()) undoCount++
        assertEquals(10,undoCount)
        e.stopEdition();assertFalse(e.undoRules());assertFalse(e.undoActions())
    }
}
