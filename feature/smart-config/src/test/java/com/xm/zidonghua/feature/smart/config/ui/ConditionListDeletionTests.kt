package com.xm.zidonghua.feature.smart.config.ui

import android.app.Application
import android.graphics.Point
import android.graphics.Rect
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.IRepository
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.OR
import com.xm.zidonghua.core.domain.model.action.Action
import com.xm.zidonghua.core.domain.model.action.Click
import com.xm.zidonghua.core.domain.model.condition.Condition
import com.xm.zidonghua.core.domain.model.condition.ScreenCondition
import com.xm.zidonghua.core.domain.model.condition.TriggerCondition
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.domain.model.scenario.Scenario
import com.xm.zidonghua.feature.smart.config.domain.EditionRepository
import com.xm.zidonghua.feature.smart.config.ui.condition.RuleConditionsViewModel
import io.mockk.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [29], application = Application::class)
class ConditionListDeletionTests {
    private val id = Identifier(databaseId = 1)
    private val timer = TriggerCondition.OnTimerReached(Identifier(databaseId = 2), id, "Timer", 1000, true)
    private val color = ScreenCondition.Color(Identifier(databaseId = 3), id, "Color", 5, true, 0, 0, Rect(0, 0, 10, 10))
    private val click = Click(Identifier(databaseId = 4), id, "Click", 0, 1,
        Click.PositionType.ON_DETECTED_CONDITION, clickOnConditionId = color.id, clickOffset = Point())
    private val repository = mockk<IRepository>(relaxed = true)
    private val edition = EditionRepository(repository, mockk(relaxed = true))
    private fun open(conditions: List<Condition>, actions: List<Action> = emptyList(), operator: Int = AND): RuleConditionsViewModel {
        val event = RuleEvent(id, id, "Rule", operator, actions, conditions)
        coEvery { repository.getScenario(1) } returns Scenario(id, "QA", 600)
        coEvery { repository.getRules(1) } returns listOf(event)
        coEvery { repository.getCounters(1) } returns emptyList()
        runBlocking { assertTrue(edition.startEdition(1)) }
        edition.startEventEdition(event)
        return RuleConditionsViewModel(ApplicationProvider.getApplicationContext(), edition, mockk(relaxed = true))
    }

    @Test fun `deleting a trigger preserves screen conditions and normalizes priority`() {
        val model = open(listOf(timer, color))
        model.removeCondition(timer)
        assertEquals(listOf(color), edition.editionState.getEditedEventConditions<Condition>())
        assertEquals(0, (edition.editionState.getEditedEventConditions<Condition>()!!.single() as ScreenCondition).priority)
        assertNull(edition.editionState.getEditedCondition<Condition>())
        coVerify(exactly = 0) { repository.updateScenario(any(), any(), any()) }
    }
    @Test fun `deleting the last condition leaves a valid direct execution draft`() {
        val model = open(listOf(timer))
        model.removeCondition(timer)
        assertTrue(edition.editionState.getEditedEventConditions<Condition>()!!.isEmpty())
        assertNull(edition.editionState.getEditedCondition<Condition>())
    }
    @Test fun `checking delete warning does not start editing or change the draft`() {
        val model = open(listOf(color), listOf(click))
        assertTrue(model.isConditionRelatedToClick(color))
        assertNull(edition.editionState.getEditedCondition<Condition>())
        assertEquals(listOf(color), edition.editionState.getEditedEventConditions<Condition>())
        assertEquals(listOf(click), edition.editionState.getEditedEventActions<Action>())
    }
    @Test fun `confirming screen deletion uses existing reference cleanup`() {
        val model = open(listOf(color, timer), listOf(click))
        model.removeCondition(color)
        assertEquals(listOf(timer), edition.editionState.getEditedEventConditions<Condition>())
        assertTrue(edition.editionState.getEditedEventActions<Action>()!!.isEmpty())
    }
    @Test fun `OR rules retain detected clicks without an unnecessary dependent deletion warning`() {
        val model = open(listOf(color, timer), listOf(click), OR)
        assertFalse(model.isConditionRelatedToClick(color))
        model.removeCondition(color)
        val retained = edition.editionState.getEditedEventActions<Action>()!!.single() as Click
        assertNull(retained.clickOnConditionId)
    }
    @Test fun `stale menu deletion cannot remove or start editing another item`() {
        val model = open(listOf(timer))
        model.removeCondition(color)
        assertEquals(listOf(timer), edition.editionState.getEditedEventConditions<Condition>())
        assertNull(edition.editionState.getEditedCondition<Condition>())
    }
}
