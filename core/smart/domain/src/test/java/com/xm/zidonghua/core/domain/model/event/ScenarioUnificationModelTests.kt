package com.xm.zidonghua.core.domain.model.event

import android.graphics.Point
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.action.Click
import com.xm.zidonghua.core.domain.model.action.Swipe
import com.xm.zidonghua.core.domain.model.scenario.Scenario
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk=[29])
class ScenarioUnificationModelTests {
    private val id = Identifier(databaseId=1)
    private fun click() = Click(id,id,"Click",0,1,Click.PositionType.USER_SELECTED,Point(2,3))
    private fun rule() = RuleEvent(id,id,"Direct",AND,actions=listOf(click()))
    @Test fun `direct rule accepts actions without conditions and defaults to once`() {
        assertTrue(rule().isComplete());assertEquals(1,rule().repeatCount);assertFalse(rule().isRepeatInfinite)
    }
    @Test fun `direct rule rejects missing actions and recognition position without a target`() {
        assertFalse(rule().copy(actions=emptyList()).isComplete())
        assertFalse(rule().copy(actions=listOf(click().copy(positionType=Click.PositionType.ON_DETECTED_CONDITION))).isComplete())
    }
    @Test fun `finite rule counts have explicit bounds while infinite execution ignores the stored count`() {
        assertFalse(rule().copy(repeatCount=0).isComplete());assertFalse(rule().copy(repeatCount=100000).isComplete())
        assertTrue(rule().copy(repeatCount=99999).isComplete());assertTrue(rule().copy(repeatCount=0,isRepeatInfinite=true).isComplete())
    }
    @Test fun `gesture repeat count and post action delay are validated`() {
        assertTrue(click().copy(repeatCount=3,repeatDelayMs=120).isComplete())
        assertFalse(click().copy(repeatCount=0).isComplete());assertFalse(click().copy(repeatDelayMs=-1).isComplete())
        assertFalse(click().copy(repeatDelayMs=3600001).isComplete());assertTrue(click().copy(isRepeatInfinite=true).isComplete())
    }
    @Test fun `swipe preserves its repeat settings through copies`() {
        val swipe=Swipe(id,id,"Swipe",0,100,Point(1,2),Point(3,4),7,false,20)
        assertTrue(swipe.isComplete());assertEquals(swipe,swipe.deepCopy());assertFalse(swipe.copy(repeatCount=0).isComplete())
    }
    @Test fun `finite scene duration is between one minute and one day`() {
        val scene=Scenario(id,"Scene",720,isDurationInfinite=false)
        assertTrue(scene.isExecutionLimitValid());assertTrue(scene.copy(maxDurationMin=1440).isExecutionLimitValid())
        assertFalse(scene.copy(maxDurationMin=0).isExecutionLimitValid());assertFalse(scene.copy(maxDurationMin=1441).isExecutionLimitValid())
        assertTrue(scene.copy(maxDurationMin=0,isDurationInfinite=true).isExecutionLimitValid())
    }
    @Test fun `screenless direct and timer rules never request media projection`() {
        val timer=com.xm.zidonghua.core.domain.model.condition.TriggerCondition.OnTimerReached(id,id,"Timer",1,true)
        assertFalse(listOf(rule(),rule().copy(conditions=listOf(timer))).requiresScreenCapture())
    }
    @Test fun `one visual rule or existing macro action makes the whole scene require capture`() {
        val color=com.xm.zidonghua.core.domain.model.condition.ScreenCondition.Color(id,id,"Color",80,true,0,0,android.graphics.Rect(0,0,1,1))
        assertTrue(listOf(rule(),rule().copy(conditions=listOf(color))).requiresScreenCapture())
        val macro=com.xm.zidonghua.core.domain.model.action.RunScene(id,id,"Macro",0,id,"Target")
        assertTrue(listOf(rule().copy(actions=listOf(macro))).requiresScreenCapture())
    }

}
