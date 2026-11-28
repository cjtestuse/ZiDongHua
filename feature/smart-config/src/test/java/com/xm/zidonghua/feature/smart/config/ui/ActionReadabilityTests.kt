package com.xm.zidonghua.feature.smart.config.ui

import android.content.Context
import android.graphics.Point
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.OR
import com.xm.zidonghua.core.domain.model.action.*
import com.xm.zidonghua.core.domain.model.condition.*
import com.xm.zidonghua.feature.smart.config.ui.common.model.action.getActionDescription
import com.xm.zidonghua.feature.smart.config.ui.common.model.condition.brief
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [29], qualifiers = "zh-rCN")
class ActionReadabilityTests {
    private val context=ApplicationProvider.getApplicationContext<Context>()
    private fun id(n:Long)=Identifier(databaseId=n)
    @Test fun `custom-named clicks expose actual coordinates count duration and post delay`() {
        val click=Click(id(1),id(2),"Open Gmail",0,40,Click.PositionType.USER_SELECTED,Point(420,860),repeatCount=2,repeatDelayMs=245)
        val text=click.getActionDescription(context,null,false)
        listOf("双击","420","860","40","2","245").forEach { assertTrue(text,text.contains(it)) }
        assertEquals("Open Gmail",click.name)
    }
    @Test fun `swipes expose both endpoints and infinite repetitions`() {
        val swipe=Swipe(id(1),id(2),"Swipe",0,250,Point(900,500),Point(100,500),isRepeatInfinite=true)
        val text=swipe.getActionDescription(context,null,false)
        listOf("900","100","250","∞").forEach { assertTrue(text,text.contains(it)) }
    }
    @Test fun `condition waits preserve subsecond timeout and identify their actual target`() {
        val wait=WaitCondition(id(1),id(2),"Wait",conditionSet=ConditionSet(listOf(
            TriggerCondition.OnTimerReached(id(3),id(2),"Timer",1234,false))),timeoutMs=500)
        val text=wait.getActionDescription(context,null,false)
        assertTrue(text,text.contains("500"));assertTrue(text,text.contains("234"))
    }
    @Test fun `condition summaries keep all-versus-any semantics and remain bounded`() {
        val conditions=(1L..6).map { TriggerCondition.OnTimerReached(id(it),id(20),"Timer",it*1000,false) }
        val all=ConditionSet(conditions,AND).brief(context);val any=ConditionSet(conditions,OR).brief(context)
        assertNotEquals(all,any);assertTrue(all,all.contains("+4"));assertTrue(all.length<200)
    }
}
