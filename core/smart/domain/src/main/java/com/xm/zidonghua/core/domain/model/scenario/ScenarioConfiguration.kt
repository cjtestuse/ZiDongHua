package com.xm.zidonghua.core.domain.model.scenario

import com.xm.zidonghua.core.domain.model.counter.Counter
import com.xm.zidonghua.core.domain.model.event.RuleEvent

/** A complete scene definition; used for snapshots and atomic related-scene edits. */
data class ScenarioConfiguration(val scenario: Scenario, val rules: List<RuleEvent>, val counters: List<Counter> = emptyList())
