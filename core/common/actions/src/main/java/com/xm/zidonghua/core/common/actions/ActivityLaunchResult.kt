package com.xm.zidonghua.core.common.actions

import com.xm.zidonghua.core.base.diagnostics.DiagnosticLog
import com.xm.zidonghua.core.base.diagnostics.DiagnosticMetric
import com.xm.zidonghua.core.base.diagnostics.DiagnosticFailure
import com.xm.zidonghua.core.base.diagnostics.DiagnosticReason

/** Fixed diagnostic codes, independent of ordinal and free of configuration content. */
enum class ActivityLaunchStatus(val code: Long) {
    PENDING(0), TARGET_VISIBLE(1), OTHER_WINDOW(2), WINDOW_UNAVAILABLE(3),
    REJECTED(4), SUPERSEDED(5), CANCELLED(6), NO_TARGET_WINDOW(7), WINDOW_CHANGED(8),
}

enum class ActivityLaunchFailure(val code: Long) {
    NONE(0), SERVICE_UNAVAILABLE(1), ACTIVITY_NOT_FOUND(2), SECURITY_DENIED(3),
    INVALID_ARGUMENT(4), ANDROID_RUNTIME(5), OTHER_EXCEPTION(6), MALFORMED_CONFIGURATION(7), TARGET_NOT_OBSERVED(8),
}

data class ActivityLaunchRequest(
    val trace: Long = DiagnosticLog.nextId(),
    val run: Long = DiagnosticLog.nextId(),
    val rule: Int = -1,
    val action: Int = -1,
    /** 0=ordinary, 1=step debug, 2=direct API. */
    val mode: Int = 2,
    val advanced: Boolean? = null,
) {
    fun metrics(): Map<DiagnosticMetric, Long> = mapOf(
        DiagnosticMetric.TRACE to trace, DiagnosticMetric.RUN to run,
        DiagnosticMetric.RULE to rule.toLong(), DiagnosticMetric.ACTION to action.toLong(),
        DiagnosticMetric.MODE to mode.toLong(), DiagnosticMetric.ADVANCED to when (advanced) { true -> 1; false -> 0; null -> -1 },
    )
}

data class ActivityLaunchResult(
    val trace: Long,
    val status: ActivityLaunchStatus,
    val failure: ActivityLaunchFailure = ActivityLaunchFailure.NONE,
) {
    val accepted: Boolean get() = status != ActivityLaunchStatus.REJECTED
    val notice: ActivityLaunchStatus? get() = status.takeIf {
        it != ActivityLaunchStatus.TARGET_VISIBLE && it != ActivityLaunchStatus.REJECTED
    }
    fun failureDescription(): String = when (failure) {
        ActivityLaunchFailure.SERVICE_UNAVAILABLE -> "无障碍服务未连接"
        ActivityLaunchFailure.ACTIVITY_NOT_FOUND -> "系统找不到目标应用入口，请重新选择应用"
        ActivityLaunchFailure.SECURITY_DENIED -> "系统拒绝启动请求，可能涉及权限或入口限制"
        ActivityLaunchFailure.INVALID_ARGUMENT, ActivityLaunchFailure.MALFORMED_CONFIGURATION -> "应用调用配置无效"
        ActivityLaunchFailure.ANDROID_RUNTIME -> "Android 拒绝执行启动请求"
        ActivityLaunchFailure.TARGET_NOT_OBSERVED -> "启动请求已发送，但 15 秒内未确认目标应用窗口，后续动作已停止。请检查系统的后台弹出界面或关联启动限制"
        else -> "应用调用执行失败"
    } + "（诊断编号 $trace，原因码 ${failure.code}）。请在设置导出诊断日志。"
}

/** An expected, user-correctable launch rejection, distinct from unexpected engine defects. */
class ActivityLaunchException(val result: ActivityLaunchResult) : IllegalStateException(result.failureDescription()), DiagnosticFailure {
    override val diagnosticCode get() = result.failure.code
    override val diagnosticReason get() = when (result.failure) {
        ActivityLaunchFailure.SERVICE_UNAVAILABLE -> DiagnosticReason.SERVICE_UNAVAILABLE
        ActivityLaunchFailure.ACTIVITY_NOT_FOUND -> DiagnosticReason.NOT_FOUND
        ActivityLaunchFailure.SECURITY_DENIED -> DiagnosticReason.PERMISSION_DENIED
        ActivityLaunchFailure.INVALID_ARGUMENT, ActivityLaunchFailure.MALFORMED_CONFIGURATION -> DiagnosticReason.INVALID_CONFIGURATION
        ActivityLaunchFailure.TARGET_NOT_OBSERVED -> DiagnosticReason.TARGET_NOT_OBSERVED
        else -> DiagnosticReason.SYSTEM_REJECTED
    }
}
