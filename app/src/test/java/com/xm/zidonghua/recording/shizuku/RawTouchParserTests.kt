package com.xm.zidonghua.recording.shizuku

import org.junit.Assert.*
import org.junit.Test

class RawTouchParserTests {
    private val device = RawTouchDevice("/dev/input/event7", RawAxis(100, 0, 999), RawAxis(200, 0, 1999), 0)
    private fun parser(rotation: Int = 0) = RawTouchParser(listOf(device), 1000, 2000, rotation)
    private fun feed(parser: RawTouchParser, code: String, value: String, type: String = "EV_ABS", time: String = "12.345678") =
        parser.process("[ $time] /dev/input/event7: $type $code $value")
    private fun report(parser: RawTouchParser, time: String = "12.345678") = feed(parser, "SYN_REPORT", "00000000", "EV_SYN", time)

    @Test fun `only shell uid is supported`() {
        assertTrue(isAdbShellUid(2000))
        for (uid in listOf(0, 1000, 10001, -1)) assertFalse(isAdbShellUid(uid))
    }

    @Test fun `discovers touch device calibration without hardcoded event number`() {
        val metadata = """
            add device 1: /dev/input/event7
              name: "touchscreen"
              ABS_MT_SLOT : value 0, min 0, max 9
              ABS_MT_POSITION_X : value 100, min 0, max 999
              ABS_MT_POSITION_Y : value 200, min 0, max 1999
              ABS_MT_TRACKING_ID : value -1, min 0, max 65535
            add device 2: /dev/input/event1
              name: "keyboard"
              KEY : KEY_BACK
        """.trimIndent()
        assertEquals(listOf(device), parseTouchDevices(metadata))
        assertTrue(parseTouchDevices("could not open /dev/input/event7, Permission denied").isEmpty())
    }

    @Test fun `repeated taps retain coordinates omitted by the kernel`() {
        val parser = parser()
        repeat(2) {
            feed(parser, "ABS_MT_TRACKING_ID", "00000000")
            val down = report(parser)!!
            assertEquals(RawTouchParser.DOWN, down.action)
            assertEquals(100f, down.x, .01f)
            assertEquals(200f, down.y, .01f)
            assertEquals(12345L, down.timeMs)
            feed(parser, "ABS_MT_TRACKING_ID", "ffffffff")
            assertEquals(RawTouchParser.UP, report(parser)!!.action)
        }
    }

    @Test fun `move reaches observer before finger up with original timestamps`() {
        val parser = parser()
        feed(parser, "ABS_MT_TRACKING_ID", "00000000"); report(parser)
        feed(parser, "ABS_MT_POSITION_X", "000001f4")
        val move = report(parser, "12.400000")!!
        assertEquals(RawTouchParser.MOVE, move.action)
        assertEquals(500f, move.x, .01f)
        assertEquals(12400L, move.timeMs)
        assertNull(report(parser, "12.500000"))
        feed(parser, "ABS_MT_TRACKING_ID", "ffffffff")
        assertEquals(12600L, report(parser, "12.600000")!!.timeMs)
    }

    @Test fun `final up retains coordinates changed in the release packet`() {
        val parser = parser()
        feed(parser, "ABS_MT_TRACKING_ID", "00000000"); report(parser)
        feed(parser, "ABS_MT_POSITION_X", "00000320")
        feed(parser, "ABS_MT_TRACKING_ID", "ffffffff")
        val up = report(parser)!!
        assertEquals(RawTouchParser.UP, up.action)
        assertEquals(800f, up.x, .01f)
        assertEquals(200f, up.y, .01f)
    }

    @Test fun `multi finger emits pointer transitions without cancelling the held finger`() {
        val parser = parser()
        feed(parser, "ABS_MT_TRACKING_ID", "00000000"); report(parser)
        feed(parser, "ABS_MT_SLOT", "00000001")
        feed(parser, "ABS_MT_TRACKING_ID", "00000001")
        assertEquals(RawTouchParser.POINTER_DOWN or (1 shl 8), report(parser)!!.action)
        feed(parser, "ABS_MT_TRACKING_ID", "ffffffff"); assertEquals(RawTouchParser.POINTER_UP or (1 shl 8), report(parser)!!.action)
        feed(parser, "ABS_MT_SLOT", "00000000")
        feed(parser, "ABS_MT_TRACKING_ID", "ffffffff"); assertEquals(RawTouchParser.UP, report(parser)!!.action)
        feed(parser, "ABS_MT_TRACKING_ID", "00000000")
        assertEquals(RawTouchParser.DOWN, report(parser)!!.action)
    }

    @Test fun `rotated displays transform raw axes`() {
        val expected = listOf(100f to 200f, 100f to 1800f, 900f to 1800f, 900f to 200f)
        for (rotation in 0..3) {
            val parser = parser(rotation)
            feed(parser, "ABS_MT_TRACKING_ID", "00000000")
            val frame = report(parser)!!
            assertEquals(expected[rotation].first, frame.x, .01f)
            assertEquals(expected[rotation].second, frame.y, .01f)
        }
    }

    @Test fun `lost input and unrelated input cannot create a completed gesture`() {
        val parser = parser()
        assertNull(parser.process("[12.3] /dev/input/event8: EV_ABS ABS_MT_TRACKING_ID 00000000"))
        assertNull(parser.process("malformed event"))
        feed(parser, "ABS_MT_TRACKING_ID", "00000000"); report(parser)
        assertEquals(RawTouchParser.CANCEL, feed(parser, "SYN_DROPPED", "00000000", "EV_SYN")!!.action)
        assertNull(report(parser))
    }
}
