package com.xm.zidonghua.core.processing.data.processor

import com.xm.zidonghua.core.base.diagnostics.DiagnosticReason
import com.xm.zidonghua.core.domain.IRepository
import com.xm.zidonghua.core.domain.model.action.RunScene
import com.xm.zidonghua.core.domain.model.counter.Counter
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.domain.model.scenario.Scenario
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import javax.inject.Inject

/** Calls another scene through the current engine and its existing capture/injection session. */
class SceneActionExecutor @Inject constructor(private val repository: IRepository) {
    private val stack = mutableListOf<Long>()
    private var runScene: (suspend (Scenario, List<RuleEvent>, List<Counter>) -> Unit)? = null

    /** Nested scenes borrow their caller's Android execution session. */
    internal val isCallingScene: Boolean get() = stack.size > 1

    internal fun configure(rootId: Long, run: suspend (Scenario, List<RuleEvent>, List<Counter>) -> Unit) {
        stack.clear(); stack += rootId; runScene = run
    }

    internal fun clear() { runScene = null; stack.clear() }

    suspend fun execute(action: RunScene) {
        currentCoroutineContext().ensureActive()
        val run = runScene ?: throw AutomationExecutionException(DiagnosticReason.STALE_SESSION, "场景执行环境已关闭")
        val target = action.targetScenarioId?.databaseId?.takeIf { it > 0 }
            ?: throw AutomationExecutionException(DiagnosticReason.INVALID_CONFIGURATION, "请选择要调用的场景")
        if (target in stack || stack.size >= com.xm.zidonghua.core.base.timing.ExecutionTiming.MAX_SCENE_CALL_DEPTH)
            throw AutomationExecutionException(DiagnosticReason.INVALID_CONFIGURATION, "场景存在循环调用或调用层数过多")
        val scene = repository.getScenario(target)
            ?: throw AutomationExecutionException(DiagnosticReason.NOT_FOUND, "要调用的场景已删除")
        val rules = repository.getRules(target)
        if (rules.none { it.enabledOnStart } || rules.any { !it.isComplete() } || !scene.isExecutionLimitValid())
            throw AutomationExecutionException(DiagnosticReason.INVALID_CONFIGURATION, "要调用的场景配置不完整")
        stack += target
        try {
            run(scene, rules.sortedBy { it.priority }, repository.getCounters(target))
            repository.markAsUsed(scene.id)
        } finally { if (stack.lastOrNull() == target) stack.removeAt(stack.lastIndex) }
    }
}
