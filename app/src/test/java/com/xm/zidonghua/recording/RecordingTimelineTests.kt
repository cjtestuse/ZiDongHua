package com.xm.zidonghua.recording

import com.xm.zidonghua.recording.ui.recordedGapDuration
import org.junit.Assert.*
import org.junit.Test

class RecordingTimelineTests {
    @Test fun `first gesture never inserts a startup pause`() { assertNull(recordedGapDuration(null,100,900)) }
    @Test fun `replay overhead and unavailable capture time are excluded`() {
        assertNull(recordedGapDuration(100,400,500))
        assertEquals(200L,recordedGapDuration(100,400,600))
        assertEquals(200L,recordedGapDuration(400,100,600))
    }
    @Test fun `gaps below minimum are ignored and accepted gaps round to fifty milliseconds`() {
        assertNull(recordedGapDuration(100,100,249))
        assertEquals(150L,recordedGapDuration(100,100,250))
        assertEquals(200L,recordedGapDuration(100,100,280))
    }
    @Test fun `long idle pauses stay within supported bounds`() { assertEquals(3_600_000L,recordedGapDuration(1,1,10_000_000)) }
}
