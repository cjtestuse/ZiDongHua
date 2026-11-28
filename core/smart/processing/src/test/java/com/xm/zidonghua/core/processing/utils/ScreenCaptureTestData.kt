package com.xm.zidonghua.core.processing.utils

import android.graphics.Rect
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.action.Pause
import com.xm.zidonghua.core.domain.model.condition.ScreenCondition
import com.xm.zidonghua.core.domain.model.event.RuleEvent

object ScreenCaptureTestData {
    private val id=Identifier(databaseId=1)
    val rule=RuleEvent(id,id,"Screen",AND,
        actions=listOf(Pause(Identifier(databaseId=3),id,"Wait",0,1)),
        conditions=listOf(ScreenCondition.Color(Identifier(databaseId=2),id,"Color",4,true,0,0,Rect(0,0,1,1))),
        isRepeatInfinite=true)
}
