package com.xm.zidonghua.recording.shizuku

import org.junit.Assert.*
import org.junit.Test

class RawTouchStateTests {
    // Like the emulator, EVIOCGABS reports zero while the MT slot retains the last tap.
    private val device = RawTouchDevice("/dev/input/event7", RawAxis(0, 0, 32767), RawAxis(0, 0, 32767), 0)
    private val state = RawTouchState(0, listOf(RawTouchSlot(7680, 21790, -1)))
    private fun parser(state: RawTouchState = this.state, rotation: Int = 0) =
        RawTouchParser(listOf(device), 1280, 2856, rotation, mapOf(device.path to state))
    private fun feed(parser: RawTouchParser, code: String, value: String, type: String = "EV_ABS") =
        parser.process("[12.345678] ${device.path}: $type $code $value")
    private fun report(parser: RawTouchParser) = feed(parser, "SYN_REPORT", "00000000", "EV_SYN")

    @Test fun `restarting observation keeps both unchanged coordinates`() {
        repeat(3) {
            val parser = parser()
            feed(parser, "ABS_MT_TRACKING_ID", "00000001")
            val down = report(parser)!!
            assertEquals(RawTouchParser.DOWN, down.action)
            assertEquals(300f, down.x, .1f)
            assertEquals(1899.18f, down.y, .1f)
            feed(parser, "ABS_MT_TRACKING_ID", "ffffffff")
            assertEquals(down.copy(action=RawTouchParser.UP), report(parser))
        }
    }

    @Test fun `first resumed tap with only X retains actual Y rather than metadata zero`() {
        val parser = parser()
        feed(parser, "ABS_MT_TRACKING_ID", "00000001")
        feed(parser, "ABS_MT_POSITION_X", "00002000")
        val frame = report(parser)!!
        assertEquals(320f, frame.x, .01f)
        assertEquals(1899.18f, frame.y, .1f)
    }

    @Test fun `each slot restores its own retained coordinates`() {
        val parser = parser(RawTouchState(1, listOf(RawTouchSlot(7680,21790,-1),RawTouchSlot(16384,16384,-1))))
        feed(parser, "ABS_MT_TRACKING_ID", "00000001")
        val frame = report(parser)!!
        assertEquals(640f, frame.x, .01f)
        assertEquals(1428f, frame.y, .01f)
    }

    @Test fun `contacts already down when observation starts are ignored until all are up`() {
        val parser = parser(RawTouchState(0, listOf(RawTouchSlot(7680,21790,1),RawTouchSlot(16384,16384,2))))
        assertNull(report(parser))
        feed(parser, "ABS_MT_TRACKING_ID", "ffffffff"); assertNull(report(parser))
        feed(parser, "ABS_MT_SLOT", "00000001")
        feed(parser, "ABS_MT_TRACKING_ID", "ffffffff"); assertNull(report(parser))
        feed(parser, "ABS_MT_TRACKING_ID", "00000003")
        assertEquals(RawTouchParser.DOWN, report(parser)!!.action)
    }

    @Test fun `snapshot coordinates use the current screen rotation`() {
        val frame = parser(rotation=2).let { feed(it,"ABS_MT_TRACKING_ID","00000001"); report(it)!! }
        assertEquals(980f,frame.x,.1f)
        assertEquals(956.82f,frame.y,.1f)
    }

    @Test fun `native snapshot decoding rejects truncated or unsupported slot data`() {
        assertEquals(state, decodeRawTouchState(intArrayOf(1,0,1,1,7680,21790,-1)))
        for (value in listOf(intArrayOf(),intArrayOf(1),intArrayOf(1,0,0,1),intArrayOf(1,0,33,1),
            intArrayOf(1,1,1,1,0,0,-1),intArrayOf(1,-1,1,1,0,0,-1),intArrayOf(1,0,1,1,0,0),
            intArrayOf(2,0,1,1,0,0,-1),intArrayOf(1,0,1,0,0,0,-1),intArrayOf(0,0,2,1,0,0,-1,0,0,-1),
            intArrayOf(0,0,1,2,0,0,-1))) {
            assertNull(decodeRawTouchState(value))
        }
    }

    @Test fun `type A snapshot distinguishes released held and unknown contact state`() {
        for (known in listOf(false,true)) for (trackingId in listOf(-1,0)) {
            val expected = RawTouchState(0,listOf(RawTouchSlot(0,0,trackingId)),RawTouchProtocol.TYPE_A,known)
            assertEquals(expected,decodeRawTouchState(intArrayOf(0,0,1,if (known) 1 else 0,0,0,trackingId)))
        }
    }
}
