package com.xm.zidonghua.feature.smart.config.data

import android.graphics.Point
import android.graphics.Rect
import com.xm.zidonghua.core.domain.model.action.*
import com.xm.zidonghua.core.domain.model.condition.*
import com.xm.zidonghua.core.domain.model.event.RuleEvent

/** Copy mutable priorities/geometry, retain immutable recorded point payloads between history entries. */
internal fun Action.draftSnapshot(): Action = when(this) {
    is Click -> copy(position=position?.let(::Point),clickOffset=clickOffset?.let(::Point))
    is Swipe -> copy(from=from?.let(::Point),to=to?.let(::Point))
    is WaitCondition -> copy(conditionSet=conditionSet.draftSnapshot())
    is ConditionalActionGroup -> copy(conditionSet=conditionSet.draftSnapshot(),thenActions=thenActions.map {it.draftSnapshot()},elseActions=elseActions.map {it.draftSnapshot()})
    is Intent -> copy(extras=extras?.toList())
    is ToggleEvent -> copy(eventToggles=eventToggles.toList())
    else -> copyBase()
}
private fun Condition.draftSnapshot(): Condition = when(this) {
    is ScreenCondition.Color -> copy(detectionArea=Rect(detectionArea))
    is ScreenCondition.Image -> copy(area=Rect(area),detectionArea=detectionArea?.let(::Rect))
    is ScreenCondition.Number -> copy(detectionArea=Rect(detectionArea))
    is ScreenCondition.Text -> copy(detectionArea=Rect(detectionArea))
    else -> copyWithNewId(eventId)
}
private fun ConditionSet.draftSnapshot()=copy(conditions=conditions.map {it.draftSnapshot()})
internal fun RuleEvent.draftSnapshot()=copy(actions=actions.map {it.draftSnapshot()},conditions=conditions.map {it.draftSnapshot()},
    actionGroupRepetition=actionGroupRepetition.copy(endConditions=actionGroupRepetition.endConditions.draftSnapshot()))
