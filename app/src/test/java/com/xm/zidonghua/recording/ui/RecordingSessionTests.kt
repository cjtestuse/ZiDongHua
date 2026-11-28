package com.xm.zidonghua.recording.ui

import org.junit.Assert.*
import org.junit.Test

class RecordingSessionTests {
    @Test fun `pause survives capture readiness callbacks and ignores late gestures`() {
        val session = RecordingSession()
        session.gestureFinished(100)
        session.pause()
        session.captureReady(200)
        session.gestureFinished(300)
        assertTrue(session.isPaused)
        assertNull(session.gapBefore(900))
    }

    @Test fun `resume excludes editor and screen preparation time`() {
        val session = RecordingSession()
        session.captureReady(0)
        session.gestureFinished(100)
        session.pause()
        session.resume()
        session.captureReady(10_000)
        assertNull(session.gapBefore(20_000))
        session.gestureFinished(20_100)
        assertEquals(250L, session.gapBefore(20_350))
    }

    @Test fun `physical replay overhead is excluded without breaking continuous recording`() {
        val session = RecordingSession()
        session.gestureFinished(100)
        session.captureReady(500)
        assertEquals(200L, session.gapBefore(700))
    }
}
