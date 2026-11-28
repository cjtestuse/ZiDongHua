package com.xm.zidonghua.core.domain

import com.xm.zidonghua.core.base.gesture.*
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.domain.model.action.*
import com.xm.zidonghua.core.domain.model.condition.*
import com.xm.zidonghua.core.domain.model.event.*
import com.xm.zidonghua.core.domain.recording.*
import org.junit.Assert.*
import org.junit.Test

class RecordingDraftTests {
    private var nextId = 100L
    private fun newId() = Identifier(tempId = ++nextId)
    private val scene = Identifier(databaseId = 1)
    private fun rule(name: String = "Rule") = RuleEvent(newId(), scene, name, AND)
    private fun pause(owner: RuleEvent) = Pause(newId(), owner.id, "Action", 0, 50)

    @Test fun `rule sink creates normal once rules at selected gap with leading ordinary pause`() {
        val a = rule("A"); val b = rule("B")
        var rules = listOf(a, b)
        val draft = RecordingDraft(RecordingDestination.Rules({ rules }, { rules = it }, { rule() }), 1, ::newId, "Wait")
        draft.insert(null, ::pause); draft.insert(75, ::pause)
        assertEquals(listOf("A", "Rule", "Rule", "B"), rules.map { it.name })
        assertEquals(1, rules[1].actions.size)
        assertEquals(75L, (rules[2].actions.first() as Pause).pauseDuration)
        assertTrue(rules.slice(1..2).all { it.conditions.isEmpty() && it.enabledOnStart && !it.isRepeatInfinite && it.repeatCount == 1 && it.isComplete() })
        assertEquals(listOf(0, 1, 2, 3), rules.map { it.priority })
        draft.confirm()
        assertEquals(4, rules.size)
        assertThrows(IllegalStateException::class.java) { draft.insert(null, ::pause) }
    }

    @Test fun `action sink preserves conditions trigger count cooldown name and repetition`() {
        var owner = rule("Configured").let { it.copy(conditions = listOf(TriggerCondition.OnTimerReached(newId(), it.id, "Timer", 3000, true)),
            repeatCount = 12, cooldownMs = 600, actionGroupRepetition = ActionGroupRepetition(ActionGroupRepeatMode.COUNT, 4),
            actions = listOf(pause(it), pause(it))) }
        val before = owner
        val draft = RecordingDraft(RecordingDestination.Actions({ owner }, { owner = owner.copy(actions = it) }), 1, ::newId, "Wait")
        draft.insert(80, ::pause)
        assertEquals(before.copy(actions = owner.actions), owner)
        assertEquals(4, owner.actions.size)
        assertEquals(before.actions.first().id, owner.actions.first().id)
        assertEquals(before.actions.last().id, owner.actions.last().id)
        draft.cancel()
        assertEquals(before, owner)
    }

    @Test fun `cancel restores baseline while confirmation retains newly recorded draft`() {
        var rules = listOf(rule("Existing"))
        val original = rules
        val draft = RecordingDraft(RecordingDestination.Rules({ rules }, { rules = it }, { rule() }), 0, ::newId, "Wait")
        draft.insert(null, ::pause)
        assertEquals("Existing", rules.last().name)
        draft.cancel(); draft.cancel()
        assertEquals(original, rules)
    }

    @Test fun `overlapping fingers and held contact remain one action in one ordinary rule`() {
        var rules = emptyList<RuleEvent>()
        val draft = RecordingDraft(RecordingDestination.Rules({ rules }, { rules = it }, { rule() }), 0, ::newId, "Wait")
        val gesture = TouchGesture(listOf(
            TouchStroke(0, listOf(TouchPoint(0, 20f, 30f), TouchPoint(1000, 40f, 50f))),
            TouchStroke(1, listOf(TouchPoint(100, 80f, 90f), TouchPoint(200, 80f, 90f))),
            TouchStroke(2, listOf(TouchPoint(300, 80f, 90f), TouchPoint(400, 80f, 90f)))))
        draft.insert(null) { Touch(newId(), it.id, "Touch", gesture = gesture) }
        assertEquals(1, rules.size)
        assertEquals(gesture, (rules.single().actions.single() as Touch).gesture)
    }

    @Test fun `deleted or moved anchor preserves gap and first position is directly available`() {
        val a = newId(); val b = newId(); val c = newId()
        var ids = listOf(a, b, c)
        val gap = StableInsertionGap({ ids }, 1)
        assertEquals(1, gap.index())
        ids = listOf(c, a, b); assertEquals(2, gap.index())
        ids = listOf(c, a); assertEquals(2, gap.index())
        gap.select(0); assertEquals(0, gap.index())
        ids = listOf(a); assertEquals(0, gap.index())
        gap.select(1); assertEquals(1, gap.index())
    }

    @Test fun `invalid gesture or negative interval never modifies draft`() {
        var rules = emptyList<RuleEvent>()
        val draft = RecordingDraft(RecordingDestination.Rules({ rules }, { rules = it }, { rule() }), 0, ::newId, "Wait")
        assertThrows(IllegalArgumentException::class.java) { draft.insert(-1, ::pause) }
        assertThrows(IllegalArgumentException::class.java) { draft.insert(null) { Touch(newId(), it.id, "Invalid", gesture = TouchGesture(emptyList())) } }
        assertTrue(rules.isEmpty()); assertEquals(0, draft.insertedOperations)
    }
}
