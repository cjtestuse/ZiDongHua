package com.xm.zidonghua.core.processing.domain

import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.model.action.Action
import com.xm.zidonghua.core.domain.model.action.ConditionalActionGroup
import com.xm.zidonghua.core.domain.model.event.RuleEvent

data class DebugActionLocation(val rootIndex: Int, val thenBranch: Boolean? = null, val childIndex: Int = -1)

fun RuleEvent.locateAction(id: Identifier?): DebugActionLocation? {
    if (id == null) return null
    actions.forEachIndexed { index, action ->
        if (action.id == id) return DebugActionLocation(index)
        if (action is ConditionalActionGroup) {
            action.thenActions.indexOfFirst { it.id == id }.takeIf { it >= 0 }?.let { return DebugActionLocation(index, true, it) }
            action.elseActions.indexOfFirst { it.id == id }.takeIf { it >= 0 }?.let { return DebugActionLocation(index, false, it) }
        }
    }
    return null
}

fun RuleEvent.actionAt(location: DebugActionLocation?): Action? {
    val root = location?.let { actions.getOrNull(it.rootIndex) } ?: return null
    if (location.thenBranch == null) return root
    val group = root as? ConditionalActionGroup ?: return null
    return (if (location.thenBranch) group.thenActions else group.elseActions).getOrNull(location.childIndex)
}
