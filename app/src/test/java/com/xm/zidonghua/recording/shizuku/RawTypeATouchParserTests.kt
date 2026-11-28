package com.xm.zidonghua.recording.shizuku

import org.junit.Assert.*
import org.junit.Test

class RawTypeATouchParserTests {
    private val device = RawTouchDevice("/dev/input/event7", RawAxis(0,0,999), RawAxis(0,0,1999),0,RawTouchProtocol.TYPE_A)
    private fun parser(held: Boolean = false, known: Boolean = true, rotation: Int = 0, device: RawTouchDevice = this.device) =
        RawTouchParser(listOf(device),1000,2000,rotation,mapOf(device.path to
            RawTouchState(0,listOf(RawTouchSlot(0,0,if (held) 0 else -1)),RawTouchProtocol.TYPE_A,known)))
    private fun feed(parser: RawTouchParser, code: String, value: Int = 0, type: String = "EV_ABS", time: String = "12.345678") =
        parser.process("[ $time] ${device.path}: $type $code ${value.toUInt().toString(16).padStart(8,'0')}")
    private fun contact(parser: RawTouchParser, x: Int = 100, y: Int = 200, id: Int? = 1, separated: Boolean = true) {
        if (id != null) feed(parser,"ABS_MT_TRACKING_ID",id)
        feed(parser,"ABS_MT_POSITION_X",x); feed(parser,"ABS_MT_POSITION_Y",y)
        if (separated) feed(parser,"SYN_MT_REPORT",type="EV_SYN")
    }
    private fun report(parser: RawTouchParser, time: String = "12.345678") = feed(parser,"SYN_REPORT",type="EV_SYN",time=time)
    private fun release(parser: RawTouchParser): RawTouchFrame? {
        feed(parser,"SYN_MT_REPORT",type="EV_SYN")
        return report(parser)
    }

    @Test fun `discovers no-slot device as type A`() {
        val metadata = """
            add device 1: /dev/input/event7
              KEY : BTN_TOUCH
              ABS_MT_POSITION_X : value 0, min 0, max 999
              ABS_MT_POSITION_Y : value 0, min 0, max 1999
              ABS_MT_TRACKING_ID : value 0, min 0, max 65535
        """.trimIndent()
        assertEquals(listOf(device),parseTouchDevices(metadata))
        assertEquals(listOf(device.copy(hasTrackingId=false)),parseTouchDevices(metadata.substringBefore("  ABS_MT_TRACKING_ID")))
        assertTrue(parseTouchDevices(metadata+"\nINPUT_PROP_POINTER").isEmpty())
    }

    @Test fun `repeated taps read full type A packets and finish on empty contact report`() {
        val parser = parser()
        repeat(2) {
            contact(parser,id=it+1)
            val down = report(parser)!!
            assertEquals(RawTouchFrame(12345,RawTouchParser.DOWN,100f,200f),down)
            assertEquals(down.copy(action=RawTouchParser.UP),release(parser))
        }
    }

    @Test fun `swipe frames arrive before release and preserve timestamps`() {
        val parser = parser()
        contact(parser);report(parser)
        contact(parser,500,600)
        assertEquals(RawTouchFrame(12400,RawTouchParser.MOVE,500f,600f),report(parser,"12.400000"))
        contact(parser,500,600);assertNull(report(parser))
        feed(parser,"SYN_MT_REPORT",type="EV_SYN")
        assertEquals(RawTouchFrame(12600,RawTouchParser.UP,500f,600f),report(parser,"12.600000"))
    }

    @Test fun `BTN_TOUCH release may omit final SYN_MT_REPORT`() {
        val parser = parser()
        feed(parser,"BTN_TOUCH",1,"EV_KEY");contact(parser);report(parser)
        feed(parser,"BTN_TOUCH",0,"EV_KEY")
        assertEquals(RawTouchParser.UP,report(parser)!!.action)
        feed(parser,"BTN_TOUCH",1,"EV_KEY");contact(parser,id=2)
        assertEquals(RawTouchParser.DOWN,report(parser)!!.action)
    }

    @Test fun `pressure release also supports no empty MT delimiter`() {
        val parser = parser()
        feed(parser,"ABS_PRESSURE",20);contact(parser);report(parser)
        feed(parser,"ABS_PRESSURE",0)
        assertEquals(RawTouchParser.UP,report(parser)!!.action)
    }

    @Test fun `last contact packet can end directly with SYN_REPORT`() {
        val parser = parser()
        contact(parser,separated=false)
        assertEquals(RawTouchParser.DOWN,report(parser)!!.action)
        feed(parser,"BTN_TOUCH",0,"EV_KEY")
        assertEquals(RawTouchParser.UP,report(parser)!!.action)
    }

    @Test fun `held touch when starting or resuming is ignored until all contacts release`() {
        val parser = parser(held=true)
        contact(parser);assertNull(report(parser))
        contact(parser,400,500);assertNull(report(parser))
        assertNull(release(parser))
        contact(parser,100,200,id=2)
        assertEquals(RawTouchFrame(12345,RawTouchParser.DOWN,100f,200f),report(parser))
    }

    @Test fun `unknown retained state waits for a release boundary`() {
        val parser = parser(known=false)
        contact(parser);assertNull(report(parser))
        assertNull(release(parser))
        contact(parser,id=2)
        assertEquals(RawTouchParser.DOWN,report(parser)!!.action)
    }

    @Test fun `type A preserves both contacts when the first finger lifts`() {
        val parser = parser()
        contact(parser);report(parser)
        contact(parser);contact(parser,600,700,id=2)
        assertEquals(RawTouchParser.POINTER_DOWN or (1 shl 8),report(parser)!!.action)
        contact(parser,id=2);assertEquals(RawTouchParser.POINTER_UP,report(parser)!!.action)
        assertEquals(RawTouchParser.UP,release(parser)!!.action)
        contact(parser,id=3)
        assertEquals(RawTouchParser.DOWN,report(parser)!!.action)
    }

    @Test fun `replacement tracking ID cannot stitch different fingers into one gesture`() {
        val parser = parser()
        contact(parser);report(parser)
        contact(parser,700,800,id=2)
        assertEquals(RawTouchParser.UP,report(parser)!!.action)
        contact(parser,id=2);assertEquals(RawTouchParser.MOVE,report(parser)!!.action);assertEquals(RawTouchParser.UP,release(parser)!!.action)
        contact(parser,id=3);assertEquals(RawTouchParser.DOWN,report(parser)!!.action)
    }

    @Test fun `type A without tracking IDs still records single contact gestures`() {
        val parser = parser(device=device.copy(hasTrackingId=false))
        contact(parser,id=null);assertEquals(RawTouchParser.DOWN,report(parser)!!.action)
        contact(parser,300,400,id=null);assertEquals(RawTouchParser.MOVE,report(parser)!!.action)
        assertEquals(RawTouchParser.UP,release(parser)!!.action)
    }

    @Test fun `invalid contact cannot borrow coordinates from another finger or prior frame`() {
        val parser = parser()
        contact(parser);report(parser)
        feed(parser,"ABS_MT_TRACKING_ID",1);feed(parser,"ABS_MT_POSITION_X",800)
        feed(parser,"SYN_MT_REPORT",type="EV_SYN")
        assertEquals(RawTouchParser.CANCEL,report(parser)!!.action)
        assertNull(release(parser));contact(parser,600,700,id=2)
        assertEquals(RawTouchFrame(12345,RawTouchParser.DOWN,600f,700f),report(parser))
    }

    @Test fun `dropped stream cancels and waits for release before accepting new taps`() {
        val parser = parser()
        contact(parser);report(parser)
        assertEquals(RawTouchParser.CANCEL,feed(parser,"SYN_DROPPED",type="EV_SYN")!!.action)
        contact(parser);assertNull(report(parser));assertNull(release(parser))
        contact(parser,id=2);assertEquals(RawTouchParser.DOWN,report(parser)!!.action)
    }

    @Test fun `touch key arriving before coordinates does not create a zero-coordinate DOWN`() {
        val parser = parser(held=true)
        feed(parser,"BTN_TOUCH",1,"EV_KEY");assertNull(report(parser))
        contact(parser);assertNull(report(parser))
        feed(parser,"BTN_TOUCH",0,"EV_KEY");assertNull(report(parser))
        feed(parser,"BTN_TOUCH",1,"EV_KEY");contact(parser,id=2)
        assertEquals(100f,report(parser)!!.x,.01f)
    }

    @Test fun `release tracking ID packet needs no coordinates`() {
        val parser = parser()
        contact(parser);report(parser)
        feed(parser,"ABS_MT_TRACKING_ID",-1);feed(parser,"SYN_MT_REPORT",type="EV_SYN")
        assertEquals(RawTouchFrame(12345,RawTouchParser.UP,100f,200f),report(parser))
    }

    @Test fun `all screen rotations apply to type A full coordinates`() {
        val expected = listOf(100f to 200f,100f to 1800f,900f to 1800f,900f to 200f)
        for (rotation in 0..3) {
            val parser = parser(rotation=rotation);contact(parser)
            val frame = report(parser)!!
            assertEquals(expected[rotation].first,frame.x,.01f)
            assertEquals(expected[rotation].second,frame.y,.01f)
        }
    }
}
