package com.xm.zidonghua.core.display

import android.content.Context
import android.graphics.Bitmap
import com.xm.zidonghua.core.display.recorder.*
import io.mockk.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = android.app.Application::class)
class ScreenCaptureValidationTests {
    private val reader = mockk<ImageReaderProxy>()
    private val recorder = DisplayRecorder(mockk<Context>(), mockk<MediaProjectionProxy>(), reader)

    @Test fun `no frame times out as a failure instead of reporting capture ready`() = runTest {
        every { reader.getLastFrame() } returns null
        assertFalse(recorder.validateScreenCapture())
        assertEquals(2000L, currentTime)
    }
    @Test fun `a delayed valid frame succeeds before timeout`() = runTest {
        every { reader.getLastFrame() } returnsMany listOf(null, null, mockk<Bitmap>())
        assertTrue(recorder.validateScreenCapture())
        assertEquals(40L, currentTime)
    }
    @Test fun `capture exception returns failure`() = runTest {
        every { reader.getLastFrame() } throws ScreenCaptureException(IllegalStateException())
        assertFalse(recorder.validateScreenCapture())
    }
    @Test fun `parent cancellation is propagated rather than converted to capture failure`() = runTest {
        every { reader.getLastFrame() } returns null
        var returned = false
        val job = launch { recorder.validateScreenCapture(); returned = true }
        runCurrent(); job.cancelAndJoin()
        assertFalse(returned)
        assertTrue(job.isCancelled)
    }
    @Test fun `snapshot owns its pixels independently of the live capture buffer`() = runTest {
        val live = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.RED) }
        every { reader.getLastFrame() } returns live
        val snapshot = recorder.takeScreenshot()!!
        live.eraseColor(android.graphics.Color.BLUE)
        assertEquals(android.graphics.Color.RED, snapshot.getPixel(0, 0))
        assertFalse(snapshot.isMutable)
    }
    @Test fun `snapshot waits for a frame after hiding capture controls`() = runTest {
        val version = kotlinx.coroutines.flow.MutableStateFlow(5L)
        val live = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        every { reader.frameAvailable } returns version
        every { reader.getLastFrame() } returns live
        var result: Bitmap? = null
        val job = launch { result = recorder.takeScreenshot(5L) }
        runCurrent()
        assertNull(result)
        verify(exactly = 0) { reader.getLastFrame() }
        version.value = 6L
        runCurrent()
        assertNotNull(result)
        job.join()
    }
    @Test fun `stale cached frame does not satisfy a fresh screenshot request`() = runTest {
        every { reader.frameAvailable } returns kotlinx.coroutines.flow.MutableStateFlow(5L)
        assertNull(recorder.takeScreenshot(5L))
        assertEquals(2000L, currentTime)
        verify(exactly = 0) { reader.getLastFrame() }
    }
    @Test fun `screenshot driver failure returns null for retry`() = runTest {
        every { reader.getLastFrame() } throws ScreenCaptureException(IllegalStateException())
        assertNull(recorder.takeScreenshot())
    }

}
