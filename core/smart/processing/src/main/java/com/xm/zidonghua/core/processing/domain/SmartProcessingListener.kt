package com.xm.zidonghua.core.processing.domain

import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.processing.domain.model.ProcessedConditionResult

/** Optional processing observer used by single-condition previews. */
interface SmartProcessingListener {
    fun onEventProcessingStarted(event: RuleEvent) = Unit
    fun onEventProcessingCompleted(event: RuleEvent, fulfilled: Boolean, results: List<ProcessedConditionResult>) = Unit
    fun onEventActionsExecuted(event: RuleEvent, results: List<ProcessedConditionResult>) = Unit
    fun onScreenConditionProcessingCompleted(result: ProcessedConditionResult.Screen) = Unit
}
