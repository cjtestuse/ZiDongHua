package com.xm.zidonghua.core.domain.model.event

import android.graphics.Point
import android.graphics.Rect
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.detectionmodels.text.domain.OCRAlphabet
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.database.entity.CompleteEventEntity
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.OR
import com.xm.zidonghua.core.domain.model.WHOLE_SCREEN
import com.xm.zidonghua.core.domain.model.action.ActionTestsData
import com.xm.zidonghua.core.domain.model.action.Click
import com.xm.zidonghua.core.domain.model.condition.*
import com.xm.zidonghua.core.domain.model.counter.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [29])
class UnifiedRuleTests {
    private val eventId = Identifier(databaseId = 10)
    private fun id(value: Long) = Identifier(databaseId = value)
    private fun conditions(): List<Condition> = listOf(
        ScreenCondition.Image(id(1),eventId,"Image",80,true,0,"image.png",Rect(0,0,20,20),WHOLE_SCREEN),
        TriggerCondition.OnTimerReached(id(2),eventId,"Timer",500,true),
        ScreenCondition.Color(id(3),eventId,"Color",80,true,2,0xFF000000.toInt(),Rect(0,0,1,1)),
        TriggerCondition.OnCounterCountReached(id(4),eventId,"Counter","count",ComparisonOperation.GREATER_OR_EQUALS,CounterOperationValue.Number(3.0)),
        ScreenCondition.Text(id(5),eventId,"Text",80,true,4,"Ready",Rect(0,0,20,20),OCRAlphabet.LATIN),
        TriggerCondition.OnBroadcastReceived(id(6),eventId,"Broadcast","test.RULE"),
        ScreenCondition.Number(id(7),eventId,"Number",80,true,6,Rect(0,0,20,20),ComparisonOperation.GREATER,CounterOperationValue.Number(0.0)),
    )
    private fun rule(conditions: List<Condition> = conditions(), operator: Int = AND) = RuleEvent(
        eventId,id(20),"Rule",operator,
        actions=listOf(ActionTestsData.getNewPause(eventId=10)),conditions=conditions,cooldownMs=1200)

    @Test fun `all seven condition kinds survive persistence in the configured order`() {
        val rule = rule()
        val entity = CompleteEventEntity(rule.toEntity(),
            listOf(ActionTestsData.getNewPauseEntity(eventId=10)),
            rule.conditions.mapIndexed { index, condition -> condition.toEntity().copy(priority=index) })
        val restored = entity.toDomain()
        assertEquals(rule.conditions,restored.conditions)
        assertEquals(1200,restored.cooldownMs)
        assertTrue(restored.isComplete())
    }
    @Test fun `mixed AND and OR rules accept ordinary actions`() {
        assertTrue(rule().isComplete())
        assertTrue(rule(operator=OR).isComplete())
    }
    @Test fun `AND can click a positively detected condition alongside time and counter guards`() {
        val click=Click(id(9),eventId,"Click",0,1,Click.PositionType.ON_DETECTED_CONDITION,
            clickOnConditionId=id(1))
        assertTrue(rule().copy(actions=listOf(click)).isComplete())
    }
    @Test fun `OR cannot click a recognition position when a nonvisual branch can fire`() {
        val click=Click(id(9),eventId,"Click",0,1,Click.PositionType.ON_DETECTED_CONDITION)
        assertFalse(rule(operator=OR).copy(actions=listOf(click)).isComplete())
        assertTrue(rule(operator=OR).copy(actions=listOf(click.copy(positionType=Click.PositionType.USER_SELECTED,position=Point(10,10)))).isComplete())
    }
    @Test fun `missing or negative recognition target is rejected`() {
        val click=Click(id(9),eventId,"Click",0,1,Click.PositionType.ON_DETECTED_CONDITION,clickOnConditionId=id(99))
        assertFalse(rule().copy(actions=listOf(click)).isComplete())
        val negative=(conditions()[0] as ScreenCondition.Image).copy(shouldBeDetected=false)
        assertFalse(rule(listOf(negative)).copy(actions=listOf(click.copy(clickOnConditionId=id(1)))).isComplete())
    }
}
