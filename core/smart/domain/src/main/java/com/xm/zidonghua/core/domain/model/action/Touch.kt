package com.xm.zidonghua.core.domain.model.action

import com.xm.zidonghua.core.base.gesture.TouchGesture
import com.xm.zidonghua.core.base.identifier.Identifier

/** A complete contact operation, including overlapping fingers, recorded or configured. */
data class Touch(
    override val id: Identifier,
    override val eventId: Identifier,
    override val name: String? = null,
    override var priority: Int = 0,
    val gesture: TouchGesture? = null,
    override val repeatCount: Int = 1,
    override val isRepeatInfinite: Boolean = false,
    override val repeatDelayMs: Long = 0,
    val referenceWidth: Int? = null,
    val referenceHeight: Int? = null,
) : Action(), RepeatableGesture {
    override fun isComplete() = super.isComplete() && gesture?.isValid() == true && isRepeatConfigurationValid() &&
        ((referenceWidth == null && referenceHeight == null) || (referenceWidth != null && referenceHeight != null &&
            referenceWidth in 1..32768 && referenceHeight in 1..32768 && gesture.strokes.all { stroke ->
                stroke.points.all { it.x < referenceWidth && it.y < referenceHeight }
            }))
    override fun hashCodeNoIds() = listOf(name, gesture, repeatCount, isRepeatInfinite, repeatDelayMs, referenceWidth, referenceHeight).hashCode()
    override fun deepCopy() = copy(gesture = gesture?.copy(strokes = gesture.strokes.map { it.copy(points = it.points.toList()) }))
}
