package com.xm.zidonghua.core.domain.model.action

import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.model.action.toggleevent.EventToggle
import org.junit.Assert.*
import org.junit.Test

class ToggleEventValidationTests {
    private val id = Identifier(databaseId = 1)
    private val draft = ToggleEvent(id, id, "Rule state", 0)

    @Test fun `manual state change needs a target but all-rules mode does not`() {
        assertFalse(draft.isComplete())
        val selected = draft.copy(eventToggles = listOf(EventToggle(id, id, Identifier(databaseId = 2), ToggleEvent.ToggleType.DISABLE)))
        assertTrue(selected.isComplete())
        assertFalse(selected.copy(eventToggles = emptyList()).isComplete())
        for (type in ToggleEvent.ToggleType.entries) {
            assertTrue(draft.copy(toggleAll = true, toggleAllType = type).isComplete())
        }
        assertFalse(draft.copy(toggleAll = true).isComplete())
    }
}
