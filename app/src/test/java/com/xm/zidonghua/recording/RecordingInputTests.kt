package com.xm.zidonghua.recording

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Application
import android.view.InputDevice
import android.view.MotionEvent
import com.xm.zidonghua.recording.domain.RecordingInput
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class RecordingInputTests {
    private val owner = Any()
    private var info = AccessibilityServiceInfo().apply {
        motionEventSources = InputDevice.SOURCE_MOUSE
        flags = AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
    }
    private val service = mockk<AccessibilityService> {
        every { serviceInfo } answers { info }
        every { serviceInfo = any() } answers { info = firstArg() }
    }
    private val input = RecordingInput().apply { attach(service) }

    @Test fun `stopping capture restores previous sources and other flags`() {
        assertTrue(input.start(owner) {})
        assertEquals(InputDevice.SOURCE_MOUSE or InputDevice.SOURCE_TOUCHSCREEN, info.motionEventSources)
        input.stop(owner)
        assertEquals(InputDevice.SOURCE_MOUSE, info.motionEventSources)
        assertEquals(AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS, info.flags)
    }

    @Test fun `second owner cannot replace or stop active capture`() {
        assertTrue(input.start(owner) {})
        assertFalse(input.start(Any()) {})
        input.stop(Any())
        assertEquals(InputDevice.SOURCE_MOUSE or InputDevice.SOURCE_TOUCHSCREEN, info.motionEventSources)
        input.stop(owner)
        assertEquals(InputDevice.SOURCE_MOUSE, info.motionEventSources)
    }

    @Test fun `repeated start does not overwrite original sources`() {
        assertTrue(input.start(owner) {})
        assertTrue(input.start(owner) {})
        input.stop(owner)
        assertEquals(InputDevice.SOURCE_MOUSE, info.motionEventSources)
    }

    @Test fun `only touch events during active capture reach recorder`() {
        var received = 0
        val event = MotionEvent.obtain(100, 200, MotionEvent.ACTION_DOWN, 10f, 20f, 0)
        try {
            input.start(owner) { received++ }
            event.source = InputDevice.SOURCE_MOUSE
            input.onMotionEvent(event)
            assertEquals(0, received)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            input.onMotionEvent(event)
            assertEquals(1, received)
            input.stop(owner)
            input.onMotionEvent(event)
            assertEquals(1, received)
        } finally { event.recycle() }
    }

    @Test fun `service detach releases capture and prevents further start`() {
        input.start(owner) {}
        input.detach()
        assertEquals(InputDevice.SOURCE_MOUSE, info.motionEventSources)
        assertFalse(input.start(owner) {})
    }

    @Test fun `reattaching service releases capture from old connection`() {
        input.start(owner) {}
        val oldInfo = info
        val newInfo = AccessibilityServiceInfo()
        val replacement = mockk<AccessibilityService> {
            every { serviceInfo } returns newInfo
            every { serviceInfo = any() } answers { Unit }
        }
        input.attach(replacement)
        assertEquals(InputDevice.SOURCE_MOUSE, oldInfo.motionEventSources)
        assertTrue(input.start(owner) {})
        input.stop(owner)
        assertEquals(0, newInfo.motionEventSources)
    }

}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class)
class RecordingInputLegacyTests {
    @Test fun `older android keeps existing overlay input without requesting new API`() {
        assertFalse(RecordingInput().apply { attach(mockk()) }.start(Any()) {})
    }
}
