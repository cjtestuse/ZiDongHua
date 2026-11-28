package com.xm.zidonghua.core.domain.model.event

import com.xm.zidonghua.core.domain.model.action.RunScene
import com.xm.zidonghua.core.domain.ext.allConditions
import com.xm.zidonghua.core.domain.ext.allActions
import com.xm.zidonghua.core.domain.model.condition.ScreenCondition

/** Called scenes may require captured frames in the shared execution environment. */
fun List<RuleEvent>.requiresScreenCapture(): Boolean = any { rule ->
    rule.allConditions().any { it is ScreenCondition } || rule.allActions().any { it is RunScene }
}
