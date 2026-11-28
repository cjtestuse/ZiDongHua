/*
 * Copyright (C) 2024 Kevin Buzeau
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package com.xm.zidonghua.core.display.recorder

import android.graphics.Bitmap
import android.graphics.Point
import android.graphics.Color
import android.media.Image
import android.media.ImageReader
import android.os.Build
import android.view.Surface

import androidx.test.ext.junit.runners.AndroidJUnit4

import com.xm.zidonghua.core.bitmaps.BitmapRepository
import com.xm.zidonghua.core.display.shadows.ShadowImageReader

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

import org.mockito.Mock
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when` as mockWhen
import org.mockito.MockitoAnnotations

import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Test the [ImageReaderProxy] class. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [Build.VERSION_CODES.Q], shadows = [ShadowImageReader::class])
class ImageReaderProxyTests {

    private companion object {
        private const val WIDTH = 1080
        private const val HEIGHT = 1920
        private val SIZE = Point(WIDTH, HEIGHT)

        private const val WIDTH_2 = 720
        private const val HEIGHT_2 = 1280
        private val SIZE_2 = Point(WIDTH_2, HEIGHT_2)
    }

    @Mock private lateinit var mockBitmapRepository: BitmapRepository
    @Mock private lateinit var mockImageReader: ImageReader
    @Mock private lateinit var mockSurface: Surface
    @Mock private lateinit var mockImage: Image
    @Mock private lateinit var mockBitmap: Bitmap

    private lateinit var imageReaderProxy: ImageReaderProxy

    @Before
    fun setUp() {
        MockitoAnnotations.openMocks(this)

        ShadowImageReader.setMockInstance(mockImageReader)
        mockWhen(mockImageReader.surface).thenReturn(mockSurface)

        imageReaderProxy = ImageReaderProxy(mockBitmapRepository)
    }

    @After
    fun tearDown() {
        imageReaderProxy.close()
        ShadowImageReader.reset()
    }

    // ---- resize ----

    @Test
    fun resize_createsNewImageReader() {
        imageReaderProxy.resize(SIZE)

        assertEquals(1, ShadowImageReader.getInstanceCreationCount())
    }

    @Test
    fun resize_surfaceIsFromNewReader() {
        imageReaderProxy.resize(SIZE)

        assertEquals(mockSurface, imageReaderProxy.surface)
    }

    @Test
    fun resize_closesOldReader() {
        imageReaderProxy.resize(SIZE)
        imageReaderProxy.resize(SIZE_2)

        verify(mockImageReader).close()
    }

    @Test
    fun resize_createsSecondReaderAfterFirst() {
        imageReaderProxy.resize(SIZE)
        imageReaderProxy.resize(SIZE_2)

        assertEquals(2, ShadowImageReader.getInstanceCreationCount())
    }

    // ---- close ----

    @Test
    fun close_closesReader() {
        imageReaderProxy.resize(SIZE)
        imageReaderProxy.close()

        verify(mockImageReader).close()
    }

    @Test
    fun close_withoutResize_doesNotCrash() {
        // Should not throw even though no reader was created
        imageReaderProxy.close()

        verify(mockImageReader, never()).close()
    }

    @Test
    fun close_makesGetLastFrameReturnNull() {
        imageReaderProxy.resize(SIZE)
        imageReaderProxy.close()

        assertNull(imageReaderProxy.getLastFrame())
    }

    // ---- getLastFrame ----

    @Test
    fun getLastFrame_withoutResize_returnsNull() {
        assertNull(imageReaderProxy.getLastFrame())
    }

    @Test
    fun getLastFrame_newFrameAvailable_returnsBitmap() {
        setupImageMock(mockImage, WIDTH, HEIGHT)
        mockWhen(mockBitmapRepository.getDisplayRecorderBitmap(WIDTH, HEIGHT)).thenReturn(mockBitmap)
        mockWhen(mockBitmap.width).thenReturn(WIDTH)
        mockWhen(mockBitmap.height).thenReturn(HEIGHT)
        mockWhen(mockImageReader.acquireLatestImage()).thenReturn(mockImage)
        imageReaderProxy.resize(SIZE)

        val result = imageReaderProxy.getLastFrame()

        assertEquals(mockBitmap, result)
    }

    @Test
    fun getLastFrame_noNewFrame_returnsCachedFrame() {
        setupImageMock(mockImage, WIDTH, HEIGHT)
        mockWhen(mockBitmapRepository.getDisplayRecorderBitmap(WIDTH, HEIGHT)).thenReturn(mockBitmap)
        mockWhen(mockBitmap.width).thenReturn(WIDTH)
        mockWhen(mockBitmap.height).thenReturn(HEIGHT)
        // First call returns an image, second returns null
        mockWhen(mockImageReader.acquireLatestImage())
            .thenReturn(mockImage)
            .thenReturn(null)
        imageReaderProxy.resize(SIZE)

        imageReaderProxy.getLastFrame() // primes the cache
        val result = imageReaderProxy.getLastFrame()

        assertEquals(mockBitmap, result)
    }

    @Test
    fun getLastFrame_afterResize_doesNotReturnStaleFrame() {
        setupImageMock(mockImage, WIDTH, HEIGHT)
        mockWhen(mockBitmapRepository.getDisplayRecorderBitmap(WIDTH, HEIGHT)).thenReturn(mockBitmap)
        mockWhen(mockBitmap.width).thenReturn(WIDTH)
        mockWhen(mockBitmap.height).thenReturn(HEIGHT)
        mockWhen(mockImageReader.acquireLatestImage())
            .thenReturn(mockImage) // first resize: frame available
            .thenReturn(null)       // second resize: no new frame yet
        imageReaderProxy.resize(SIZE)
        imageReaderProxy.getLastFrame() // cache a frame from the first reader

        imageReaderProxy.resize(SIZE_2) // resize resets lastFrame

        assertNull(imageReaderProxy.getLastFrame())
    }

    @Test
    fun getLastFrame_runtimeException_throwsScreenCaptureException() {
        mockWhen(mockImageReader.acquireLatestImage()).thenThrow(RuntimeException("gralloc lock failed"))
        imageReaderProxy.resize(SIZE)

        assertThrows(ScreenCaptureException::class.java) {
            imageReaderProxy.getLastFrame()
        }
    }

    @Test
    fun getLastFrame_unsupportedOperationException_returnsNull() {
        mockWhen(mockImageReader.acquireLatestImage()).thenThrow(UnsupportedOperationException("unsupported format"))
        imageReaderProxy.resize(SIZE)

        assertNull(imageReaderProxy.getLastFrame())
    }

    // ---- helpers ----

    @Test
    fun retainLatestFrame_keepsStaticFrameWithoutCopyingUntilRequested() {
        setupImageMock(mockImage, WIDTH, HEIGHT)
        mockWhen(mockBitmapRepository.getDisplayRecorderBitmap(WIDTH, HEIGHT)).thenReturn(mockBitmap)
        mockWhen(mockBitmap.width).thenReturn(WIDTH)
        mockWhen(mockBitmap.height).thenReturn(HEIGHT)
        mockWhen(mockImageReader.acquireLatestImage()).thenReturn(mockImage).thenReturn(null)
        imageReaderProxy.resize(SIZE)

        imageReaderProxy.retainLatestFrame()
        imageReaderProxy.retainLatestFrame() // Static screen: no new buffer.
        verify(mockBitmapRepository, never()).getDisplayRecorderBitmap(WIDTH, HEIGHT)
        verify(mockImage, never()).close()

        assertEquals(mockBitmap, imageReaderProxy.getLastFrame())
        verify(mockImage).close()
        assertEquals(mockBitmap, imageReaderProxy.getLastFrame())
        verify(mockImage).close() // The retained buffer is not closed twice.
    }

    @Test
    fun retainLatestFrame_releasesReplacedBufferAndCloseReleasesNewest() {
        val newerImage = mock(Image::class.java)
        mockWhen(mockImageReader.acquireLatestImage()).thenReturn(mockImage).thenReturn(newerImage)
        imageReaderProxy.resize(SIZE)

        imageReaderProxy.retainLatestFrame()
        imageReaderProxy.retainLatestFrame()
        verify(mockImage).close()
        verify(newerImage, never()).close()
        imageReaderProxy.close()
        verify(newerImage).close()
    }

    @Test
    fun getLastFrame_prefersNewFrameAndClosesPreviouslyRetainedBuffer() {
        val newerImage = mock(Image::class.java)
        setupImageMock(newerImage, WIDTH, HEIGHT)
        mockWhen(mockBitmapRepository.getDisplayRecorderBitmap(WIDTH, HEIGHT)).thenReturn(mockBitmap)
        mockWhen(mockBitmap.width).thenReturn(WIDTH)
        mockWhen(mockBitmap.height).thenReturn(HEIGHT)
        mockWhen(mockImageReader.acquireLatestImage()).thenReturn(mockImage).thenReturn(newerImage)
        imageReaderProxy.resize(SIZE)

        imageReaderProxy.retainLatestFrame()
        assertEquals(mockBitmap, imageReaderProxy.getLastFrame())
        verify(mockImage).close()
        verify(newerImage).close()
    }

    @Test
    fun resize_releasesRetainedFrameAndNeverReturnsItAtNewSize() {
        mockWhen(mockImageReader.acquireLatestImage()).thenReturn(mockImage).thenReturn(null)
        imageReaderProxy.resize(SIZE)
        imageReaderProxy.retainLatestFrame()
        imageReaderProxy.resize(SIZE_2)

        verify(mockImage).close()
        assertNull(imageReaderProxy.getLastFrame())
    }

    @Test
    fun retainLatestFrame_propagatesCaptureFailureForSessionCleanup() {
        mockWhen(mockImageReader.acquireLatestImage()).thenThrow(IllegalStateException("Reader unavailable"))
        imageReaderProxy.resize(SIZE)
        assertThrows(ScreenCaptureException::class.java) { imageReaderProxy.retainLatestFrame() }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun paddedRgbaRows_preserveColorsRegardlessOfBufferByteOrder() {
        for (order in listOf(ByteOrder.BIG_ENDIAN, ByteOrder.LITTLE_ENDIAN)) {
            val bitmap = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
            try {
                val image = mock(Image::class.java)
                val plane = mock(Image.Plane::class.java)
                val buffer = ByteBuffer.allocateDirect(24).order(order)
                for (row in 0..1) {
                    repeat(2) { buffer.put(byteArrayOf(31, 129.toByte(), 223.toByte(), 255.toByte())) }
                    buffer.putInt(0)
                }
                buffer.rewind()
                mockWhen(image.width).thenReturn(2)
                mockWhen(image.height).thenReturn(2)
                mockWhen(image.planes).thenReturn(arrayOf(plane))
                mockWhen(plane.pixelStride).thenReturn(4)
                mockWhen(plane.rowStride).thenReturn(12)
                mockWhen(plane.buffer).thenReturn(buffer)
                mockWhen(mockBitmapRepository.getDisplayRecorderBitmap(2, 2)).thenReturn(bitmap)
                mockWhen(mockImageReader.acquireLatestImage()).thenReturn(image)
                imageReaderProxy.resize(Point(2, 2))
                assertEquals(bitmap, imageReaderProxy.getLastFrame())
                for (x in 0..1) for (y in 0..1)
                    assertEquals("Wrong RGBA conversion with $order at $x,$y", Color.rgb(31, 129, 223), bitmap.getPixel(x, y))
                assertEquals(order, buffer.order())
            } finally { bitmap.recycle() }
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun paddedTallFrames_preserveEveryPixelAcrossTileBoundariesAndBufferReuse() {
        val width = 3
        val height = 137
        val stride = 16
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val image = mock(Image::class.java)
        val plane = mock(Image.Plane::class.java)
        mockWhen(image.width).thenReturn(width)
        mockWhen(image.height).thenReturn(height)
        mockWhen(image.planes).thenReturn(arrayOf(plane))
        mockWhen(plane.pixelStride).thenReturn(4)
        mockWhen(plane.rowStride).thenReturn(stride)
        mockWhen(mockBitmapRepository.getDisplayRecorderBitmap(width, height)).thenReturn(bitmap)
        imageReaderProxy.resize(Point(width, height))
        try {
            for (frame in 0..1) {
                val buffer = ByteBuffer.allocateDirect(stride * height).order(ByteOrder.BIG_ENDIAN)
                for (y in 0 until height) {
                    for (x in 0 until width) buffer.put(byteArrayOf(y.toByte(), (x + frame).toByte(), 223.toByte(), 255.toByte()))
                    buffer.putInt(0x11223344)
                }
                buffer.rewind()
                mockWhen(plane.buffer).thenReturn(buffer)
                mockWhen(mockImageReader.acquireLatestImage()).thenReturn(image)
                assertEquals(bitmap, imageReaderProxy.getLastFrame())
                for (y in 0 until height) for (x in 0 until width)
                    assertEquals("frame=$frame x=$x y=$y", Color.rgb(y, x + frame, 223), bitmap.getPixel(x, y))
                assertEquals(ByteOrder.BIG_ENDIAN, buffer.order())
                assertEquals(0, buffer.position())
            }
        } finally { bitmap.recycle() }
    }

    @Test
    fun paddedFullHdCapture_staysWithinBulkWriteBudget() {
        val stride = WIDTH * 4 + 16
        val plane = mock(Image.Plane::class.java)
        mockWhen(mockImage.width).thenReturn(WIDTH)
        mockWhen(mockImage.height).thenReturn(HEIGHT)
        mockWhen(mockImage.planes).thenReturn(arrayOf(plane))
        mockWhen(plane.pixelStride).thenReturn(4)
        mockWhen(plane.rowStride).thenReturn(stride)
        mockWhen(plane.buffer).thenReturn(ByteBuffer.allocate(stride * HEIGHT))
        mockWhen(mockBitmapRepository.getDisplayRecorderBitmap(WIDTH, HEIGHT)).thenReturn(mockBitmap)
        mockWhen(mockBitmap.width).thenReturn(WIDTH)
        mockWhen(mockBitmap.height).thenReturn(HEIGHT)
        mockWhen(mockImageReader.acquireLatestImage()).thenReturn(mockImage)
        imageReaderProxy.resize(SIZE)
        assertEquals(mockBitmap, imageReaderProxy.getLastFrame())
        val writes = org.mockito.Mockito.mockingDetails(mockBitmap).invocations.filter { it.method.name == "setPixels" }
        org.junit.Assert.assertTrue("Full-HD capture must not cross JNI once per row", writes.size in 1..32)
        assertEquals(HEIGHT, writes.sumOf { it.arguments[6] as Int })
    }

    @Test
    fun frameSequence_changesOnlyForNewPixelsAndDoesNotResetAfterResize() {
        setupImageMock(mockImage, WIDTH, HEIGHT)
        mockWhen(mockBitmapRepository.getDisplayRecorderBitmap(WIDTH, HEIGHT)).thenReturn(mockBitmap)
        mockWhen(mockBitmap.width).thenReturn(WIDTH)
        mockWhen(mockBitmap.height).thenReturn(HEIGHT)
        mockWhen(mockImageReader.acquireLatestImage()).thenReturn(mockImage, null, mockImage)
        imageReaderProxy.resize(SIZE)
        val first = imageReaderProxy.getLatestFrame()!!
        assertEquals(first, imageReaderProxy.getLatestFrame())
        imageReaderProxy.resize(SIZE)
        val next = imageReaderProxy.getLatestFrame()!!
        org.junit.Assert.assertTrue(next.sequence > first.sequence)
        imageReaderProxy.close()
        verify(mockBitmapRepository).releaseDisplayRecorderBitmap()
    }

    @Test
    fun imageCallback_retainsWithoutCopyingAndOldReaderCannotAffectNewSession() {
        val callbacks = org.mockito.ArgumentCaptor.forClass(ImageReader.OnImageAvailableListener::class.java)
        imageReaderProxy.resize(SIZE)
        verify(mockImageReader).setOnImageAvailableListener(callbacks.capture(), org.mockito.ArgumentMatchers.any())
        val listener = callbacks.value
        mockWhen(mockImageReader.acquireLatestImage()).thenReturn(mockImage)
        listener.onImageAvailable(mockImageReader)
        verify(mockBitmapRepository, never()).getDisplayRecorderBitmap(WIDTH, HEIGHT)
        assertEquals(1L, imageReaderProxy.frameAvailable.value)
        imageReaderProxy.close()
        listener.onImageAvailable(mockImageReader)
        verify(mockImageReader).acquireLatestImage()
        verify(mockImage).close()
    }

    @Test
    fun callbackFailure_isReportedWithoutCrashingTheFrameThread() {
        val callbacks = org.mockito.ArgumentCaptor.forClass(ImageReader.OnImageAvailableListener::class.java)
        imageReaderProxy.resize(SIZE)
        verify(mockImageReader).setOnImageAvailableListener(callbacks.capture(), org.mockito.ArgumentMatchers.any())
        mockWhen(mockImageReader.acquireLatestImage()).thenThrow(IllegalStateException("reader abandoned"))
        callbacks.value.onImageAvailable(mockImageReader)
        org.junit.Assert.assertNotNull(imageReaderProxy.captureFailure.value)
        assertThrows(ScreenCaptureException::class.java) { imageReaderProxy.getLatestFrame() }
        imageReaderProxy.close()
        assertNull(imageReaderProxy.captureFailure.value)
    }

    /**
     * Sets up a mock [Image] with the minimal plane/buffer structure needed for [ImageReaderProxy.getLastFrame]
     * to complete the pixel-copy path without crashing.
     *
     * We set rowStride == width * pixelStride so the "no padding" branch is taken, which calls
     * [Bitmap.copyPixelsFromBuffer] — the simplest path with the fewest moving parts.
     */
    private fun setupImageMock(image: Image, width: Int, height: Int) {
        mockWhen(image.width).thenReturn(width)
        mockWhen(image.height).thenReturn(height)

        val pixelStride = 4
        val rowStride = width * pixelStride
        val buffer = ByteBuffer.allocate(rowStride * height)

        val plane = mock(Image.Plane::class.java)
        mockWhen(plane.pixelStride).thenReturn(pixelStride)
        mockWhen(plane.rowStride).thenReturn(rowStride)
        mockWhen(plane.buffer).thenReturn(buffer)
        mockWhen(image.planes).thenReturn(arrayOf(plane))
    }
}
