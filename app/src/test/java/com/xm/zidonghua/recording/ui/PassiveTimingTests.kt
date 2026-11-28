package com.xm.zidonghua.recording.ui

import org.junit.Assert.*
import org.junit.Test

class PassiveTimingTests {
    @Test fun `passive recording retains millisecond gaps without threshold or rounding`() {
        assertEquals(1L, recordedGapDuration(1000, 900, 1001, true))
        assertEquals(143L, recordedGapDuration(1000, 900, 1143, true))
        assertEquals(591L, recordedGapDuration(1000, 900, 1591, true))
        assertNull(recordedGapDuration(1000, 900, 1000, true))
        assertNull(recordedGapDuration(1000, 900, 999, true))
    }
    @Test fun `ordinary capture still excludes its own forwarding delay`() {
        assertEquals(201L, recordedGapDuration(1000, 1500, 1701, true))
        assertEquals(200L, recordedGapDuration(1000, 1500, 1701))
        assertNull(recordedGapDuration(1000, 1500, 1501))
    }
}
