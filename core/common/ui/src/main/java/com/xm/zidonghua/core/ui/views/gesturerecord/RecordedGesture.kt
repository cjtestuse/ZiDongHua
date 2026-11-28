/*
 * Copyright (C) 2024 Kevin Buzeau
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package com.xm.zidonghua.core.ui.views.gesturerecord

import android.graphics.PointF


sealed class RecordedGesture {
    abstract val startTimeMs: Long
    abstract val endTimeMs: Long

    open val durationMs: Long
        get() = (endTimeMs - startTimeMs).coerceIn(1L, 59_999L)

    data class Touch(
        val gesture: com.xm.zidonghua.core.base.gesture.TouchGesture,
        override val startTimeMs: Long,
        override val endTimeMs: Long,
    ) : RecordedGesture() { override val durationMs get() = gesture.durationMs }

    data class Click(
        val position: PointF,
        override val startTimeMs: Long,
        override val endTimeMs: Long,
    ) : RecordedGesture()

    data class Swipe(
        val from: PointF,
        val to: PointF,
        override val startTimeMs: Long,
        override val endTimeMs: Long,
    ) : RecordedGesture()
}
