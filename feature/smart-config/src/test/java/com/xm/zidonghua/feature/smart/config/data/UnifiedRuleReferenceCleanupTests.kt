package com.xm.zidonghua.feature.smart.config.data

import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.action.ConditionalActionGroup
import com.xm.zidonghua.core.domain.model.action.ToggleEvent
import com.xm.zidonghua.core.domain.model.action.toggleevent.EventToggle
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.domain.model.scenario.Scenario
import org.junit.Assert.assertEquals
import org.junit.Test

class UnifiedRuleReferenceCleanupTests {
    private fun id(value: Long) = Identifier(databaseId = value)

    @Test fun `deleting a rule clears its toggles in both conditional branches and preserves other targets`() {
        val target = RuleEvent(id(1), id(10), "Target", AND)
        val toggle = ToggleEvent(id(3), id(2), "Toggle", 0, eventToggles = listOf(
            EventToggle(id(4), id(3), target.id, ToggleEvent.ToggleType.ENABLE),
            EventToggle(id(5), id(3), id(6), ToggleEvent.ToggleType.DISABLE),
        ))
        val group = ConditionalActionGroup(id(7), id(2), "Branch", thenActions = listOf(toggle),
            elseActions = listOf(toggle.copy(id = id(8))))
        val remaining = RuleEvent(id(2), id(10), "Remaining", AND, actions = listOf(group))
        val editor = ScenarioEditor()
        editor.startEdition(Scenario(id(10), "Scene", 100), listOf(target, remaining), emptyList())
        editor.startEventEdition(target)
        editor.deleteEditedEvent()

        val savedGroup = editor.getAllEditedEvents().single().actions.single() as ConditionalActionGroup
        for (action in savedGroup.thenActions + savedGroup.elseActions) {
            assertEquals(listOf(id(6)), (action as ToggleEvent).eventToggles.map { it.targetEventId })
        }
    }
}
