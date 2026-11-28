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
import android.graphics.PixelFormat
import android.graphics.Point
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import android.util.Log
import android.view.Surface
import java.nio.ByteOrder
import com.xm.zidonghua.core.bitmaps.BitmapRepository
import javax.inject.Inject


internal class ImageReaderProxy @Inject constructor(
    private val bitmapRepository: BitmapRepository,
) {

    /** Allow access to [Image] rendered into the surface view of the [VirtualDisplay] */
    private var imageReader: ImageReader? = null
    /** One image can be retained while paused, leaving two slots for acquireLatestImage. */
    private var retainedFrame: Image? = null
    /** The last frame received from the active [imageReader]. */
    private var lastFrame: CapturedFrame? = null
    private var sequence = 0L
    private var frameThread: HandlerThread? = null
    private val _captureFailure = MutableStateFlow<ScreenCaptureException?>(null)
    val captureFailure = _captureFailure.asStateFlow()
    private val _frameAvailable = MutableStateFlow(0L)
    val frameAvailable = _frameAvailable.asStateFlow()

    /**
     * A bounded tile of pixel rows used for padded image planes.
     * Kept to avoid instantiating a new array at each image. It is reset at each [resize] call.
     */
    private var copyImageBlock: IntArray? = null

    val surface: Surface
        get() = imageReader!!.surface

    @Synchronized fun resize(size: Point) {
        retainedFrame?.close()
        retainedFrame = null
        lastFrame = null
        // A small reusable tile avoids thousands of Bitmap JNI calls without retaining
        // a second full-screen pixel array on high-resolution phones.
        copyImageBlock = IntArray(size.x * minOf(size.y, PIXEL_COPY_ROWS))
        imageReader?.setOnImageAvailableListener(null, null)
        imageReader?.close()
        _captureFailure.value = null
        val handler = Handler((frameThread ?: HandlerThread("ScreenFrames", Process.THREAD_PRIORITY_BACKGROUND).also {
            it.start()
            frameThread = it
        }).looper)
        imageReader = ImageReader.newInstance(size.x, size.y, PixelFormat.RGBA_8888, 3).also { reader ->
            reader.setOnImageAvailableListener({ source ->
                synchronized(this) {
                    if (source === imageReader) try {
                        retainLatestFrame()
                        _frameAvailable.value++
                    }
                    catch (failure: ScreenCaptureException) { _captureFailure.value = failure }
                }
            }, handler)
        }
    }

    @Synchronized fun close() {
        retainedFrame?.close()
        retainedFrame = null
        imageReader?.setOnImageAvailableListener(null, null)
        imageReader?.close()
        imageReader = null
        frameThread?.quitSafely()
        frameThread = null
        _captureFailure.value = null
        bitmapRepository.releaseDisplayRecorderBitmap()
        lastFrame = null
        copyImageBlock = null
    }

    fun getLastFrame(): Bitmap? = getLatestFrame()?.bitmap

    @Synchronized fun getLatestFrame(): CapturedFrame? {
        _captureFailure.value?.let { throw it }
        val reader = imageReader ?: run {
            Log.e(TAG, "Can't get last frame, ImageReader is null")
            return null
        }

        try {
            val image = reader.acquireLatestImage() ?: retainedFrame.also { retainedFrame = null }
            retainedFrame?.close()
            retainedFrame = null
            return image
                ?.use { image -> CapturedFrame(image.toBitmap(), ++sequence).also { lastFrame = it } }
                ?: lastFrame
        } catch (uoEx: UnsupportedOperationException) {
            Log.e(TAG, "Unsupported screen format: ${uoEx.javaClass.simpleName}")
            return null
        } catch (rtEx: RuntimeException) {
            Log.e(TAG, "Failed to lock image buffer: ${rtEx.javaClass.simpleName}")
            throw ScreenCaptureException(rtEx)
        }
    }

    /** Drain the producer without copying pixels, retaining the newest frame for the next request. */
    @Synchronized fun retainLatestFrame() {
        val reader = imageReader ?: return
        try {
            val latest = reader.acquireLatestImage() ?: return
            retainedFrame?.close()
            retainedFrame = latest
        } catch (failure: RuntimeException) {
            throw ScreenCaptureException(failure)
        }
    }

    private fun Image.toBitmap(): Bitmap {
        val bitmap = bitmapRepository.getDisplayRecorderBitmap(width, height)

        // If the image provided by the device doesn't have padding, use direct pixels copy
        if (!haveRowPadding() && haveSameSize(bitmap)) {
            if (directPixelsCopyTo(bitmap)) return bitmap
        }

        // Copy manually
        pixelsCopyTo(bitmap)

        return bitmap
    }

    private fun Image.haveRowPadding(): Boolean =
        planes[0].rowStride != (width * planes[0].pixelStride)

    private fun Image.haveSameSize(bitmap: Bitmap): Boolean =
        bitmap.width == width && bitmap.height == height

    private fun Image.directPixelsCopyTo(bitmap: Bitmap): Boolean =
        try {
            bitmap.copyPixelsFromBuffer(planes[0].buffer.asReadOnlyBuffer().rewind())
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to direct copy pixels from buffer: ${e.javaClass.simpleName}")
            false
        }

    private fun Image.pixelsCopyTo(bitmap: Bitmap) {
        val block = copyImageBlock ?: return
        // RGBA bytes become ABGR ints on Android's little-endian pixel layout.
        // Image plane buffers may expose BIG_ENDIAN order; using it would rotate
        // all channels in the padded-row path. Do not mutate the producer buffer.
        val srcByteBuffer = planes[0].buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN).asIntBuffer()

        val rowsPerBlock = block.size / width
        for (top in 0 until height step rowsPerBlock) {
            val rows = minOf(rowsPerBlock, height - top)
            for (row in 0 until rows) {
                srcByteBuffer.position(((top + row) * planes[0].rowStride) / 4)
                srcByteBuffer.get(block, row * width, width)
            }

            // ABGR -> ARGB (swap R & B)
            for (i in 0 until rows * width) {
                block[i] = (block[i] and 0xFF00FF00.toInt()) or
                        ((block[i] and 0x00FF0000) ushr 16) or
                        ((block[i] and 0x000000FF) shl 16)
            }
            bitmap.setPixels(block, 0, width, 0, top, width, rows)
        }
    }
}

/** Thrown when the device's gralloc driver can't lock the screen capture buffer for CPU access. */
class ScreenCaptureException(cause: Throwable) : Exception(cause)

private const val TAG = "ImageReaderProxy"
private const val PIXEL_COPY_ROWS = 64

/** The same sequence means the same captured pixels, independent of native bitmap lock/unlock. */
data class CapturedFrame(val bitmap: Bitmap, val sequence: Long)
