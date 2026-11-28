package com.xm.zidonghua.recording.shizuku

import android.app.Application
import android.content.Context
import android.os.Binder
import android.os.Process
import androidx.test.core.app.ApplicationProvider
import io.mockk.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class RecordingInputServiceTests {
    private lateinit var context: Context
    private val device = RawTouchDevice("/dev/input/event7", RawAxis(0,0,999), RawAxis(0,0,1999),0)
    private val metadata = """
        add device 1: /dev/input/event7
          ABS_MT_SLOT : value 0, min 0, max 9
          ABS_MT_POSITION_X : value 0, min 0, max 999
          ABS_MT_POSITION_Y : value 0, min 0, max 1999
          ABS_MT_TRACKING_ID : value -1, min 0, max 65535
    """.trimIndent()

    @Before fun setup() {
        context = ApplicationProvider.getApplicationContext()
        mockkStatic(Binder::class, Process::class)
        every { Binder.getCallingUid() } returns context.applicationInfo.uid
        every { Process.myUid() } returns 2000
        every { Process.is64Bit() } returns true
        mockkConstructor(ProcessBuilder::class)
        mockkObject(RawTouchStateReader)
    }
    @After fun cleanup() { unmockkAll() }

    private fun output(text: String) {
        val process = mockk<java.lang.Process>()
        every { process.inputStream } returns text.byteInputStream()
        every { process.destroy() } just Runs
        every { anyConstructed<ProcessBuilder>().redirectErrorStream(true) } answers { self as ProcessBuilder }
        every { anyConstructed<ProcessBuilder>().start() } returns process
    }

    @Test fun `permission denied by getevent is returned as a concrete failure`() {
        output("could not open /dev/input/event7, Permission denied")
        val service = RecordingInputService(context)
        assertFalse(service.probe())
        assertEquals(RecordingInputFailure.INPUT_PERMISSION.name, service.failureReason)
        verify(exactly=0) { RawTouchStateReader.read(any(), any()) }
    }

    @Test fun `unrecognized touch driver is not mislabeled as denied permission`() {
        output("add device 1: /dev/input/event1\n  KEY_BACK")
        val service = RecordingInputService(context)
        assertFalse(service.probe())
        assertEquals(RecordingInputFailure.NO_TOUCH_DEVICE.name, service.failureReason)
    }

    @Test fun `native loader failure is preserved across IPC diagnostic query`() {
        output(metadata)
        every { RawTouchStateReader.read(context, device.path) } throws InputProbeException(RecordingInputFailure.NATIVE_LIBRARY)
        val service = RecordingInputService(context)
        assertFalse(service.probe())
        assertEquals(RecordingInputFailure.NATIVE_LIBRARY.name, service.failureReason)
    }

    @Test fun `denied ioctl is preserved even though device metadata is readable`() {
        output(metadata)
        every { RawTouchStateReader.read(context, device.path) } throws InputProbeException(RecordingInputFailure.INPUT_PERMISSION,"INPUT_PERMISSION:MT_QUERY:13")
        val service = RecordingInputService(context)
        assertFalse(service.probe())
        assertEquals(RecordingInputFailure.INPUT_PERMISSION.name, service.failureReason)
        assertTrue(service.probeDetails.contains("INPUT_PERMISSION:MT_QUERY:13"))
    }

    @Test fun `a successful retry clears previous service failure`() {
        output(metadata)
        every { RawTouchStateReader.read(context, device.path) } throws InputProbeException(RecordingInputFailure.INPUT_STATE)
        val service = RecordingInputService(context)
        assertFalse(service.probe())
        output(metadata)
        every { RawTouchStateReader.read(context, device.path) } returns RawTouchState(0,listOf(RawTouchSlot(12,34,-1)))
        assertTrue(service.probe())
        assertEquals("", service.failureReason)
    }

    @Test fun `no slot touchscreen is available when type A held state can be read`() {
        output(metadata.lines().filterNot { it.contains("ABS_MT_SLOT") }.joinToString("\n"))
        every { RawTouchStateReader.read(context, device.path) } returns
            RawTouchState(0,listOf(RawTouchSlot(0,0,-1)),RawTouchProtocol.TYPE_A)
        val service = RecordingInputService(context)
        assertTrue(service.probe())
        assertEquals("",service.failureReason)
        assertTrue(service.probeDetails.contains("protocols=TYPE_A;contactsKnown=true"))
    }

    @Test fun `metadata and native state protocol disagreement is not silently accepted`() {
        output(metadata)
        every { RawTouchStateReader.read(context, device.path) } returns
            RawTouchState(0,listOf(RawTouchSlot(0,0,-1)),RawTouchProtocol.TYPE_A)
        val service = RecordingInputService(context)
        assertFalse(service.probe())
        assertEquals(RecordingInputFailure.INPUT_STATE.name,service.failureReason)
        assertTrue(service.probeDetails.contains("PROTOCOL_MISMATCH"))
    }

    @Test fun `diagnostic query rejects both root workers and other applications`() {
        val service = RecordingInputService(context)
        every { Process.myUid() } returns 0
        assertThrows(IllegalStateException::class.java) { service.failureReason }
        every { Process.myUid() } returns 2000
        every { Binder.getCallingUid() } returns context.applicationInfo.uid+1
        assertThrows(IllegalStateException::class.java) { service.failureReason }
    }
}
