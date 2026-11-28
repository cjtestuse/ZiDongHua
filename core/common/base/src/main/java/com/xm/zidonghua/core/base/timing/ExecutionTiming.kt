package com.xm.zidonghua.core.base.timing

/** Existing runtime timing contracts shared by input dispatch and configuration checks. */
object ExecutionTiming {
    const val ACTIVITY_START_BUFFER_MS = 1_000L
    const val BROADCAST_BUFFER_MS = 100L
    const val DURATION_RANDOMIZATION_OFFSET_MS = 5L
    const val MAX_SCENE_CALL_DEPTH = 16
}
