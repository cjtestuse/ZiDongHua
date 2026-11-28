/*
 * Copyright (C) 2025 Kevin Buzeau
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
package com.xm.zidonghua.core.bitmaps

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import com.xm.zidonghua.core.base.diagnostics.DiagnosticEvent
import com.xm.zidonghua.core.base.diagnostics.DiagnosticLog

import com.xm.zidonghua.core.base.FILE_EXTENSION_PNG
import com.xm.zidonghua.core.base.di.Dispatcher
import com.xm.zidonghua.core.base.di.HiltCoroutineDispatchers

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import javax.inject.Inject

internal class ConditionBitmapsDataSource @Inject constructor(
    @param:Dispatcher(HiltCoroutineDispatchers.IO) private val ioDispatcher: CoroutineDispatcher,
    private val appDataDir: File,
) {

    suspend fun saveBitmap(bitmap: Bitmap, prefix: String) : String = withContext(ioDispatcher) {
        require(prefix.matches(Regex("[A-Za-z0-9_-]*"))) { "Invalid image prefix" }
        val path = "$prefix${bitmap.getBitmapIdentifier()}${FILE_EXTENSION_PNG}"
        val file = checkNotNull(ownedImageFile(path))

        if (file.exists()) {
            Log.w(TAG, "Bitmap file already exists")
            return@withContext path
        }

        Log.d(TAG, "Saving bitmap")

        try {
            FileOutputStream(file).use { outputStream ->
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, outputStream)) { "Bitmap compression failed" }
            }
        } catch (error: Exception) {
            file.delete()
            throw error
        }

        path
    }

    suspend fun loadBitmap(path: String, targetWidth: Int, targetHeight: Int): Bitmap? = withContext(ioDispatcher) {
        if (targetWidth < 0 || targetHeight < 0) return@withContext null
        val file = ownedImageFile(path) ?: return@withContext null
        if (!file.isFile) {
            Log.e(TAG, "Bitmap file is missing")
            return@withContext null
        }
        try {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, options)
            val fileWidth = options.outWidth
            val fileHeight = options.outHeight
            if (fileWidth <= 0 || fileHeight <= 0) return@withContext null
            options.apply {
                inSampleSize = calculateInSampleSize(fileWidth, fileHeight, targetWidth, targetHeight)
                inJustDecodeBounds = false
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val loadedBitmap = BitmapFactory.decodeFile(file.absolutePath, options) ?: return@withContext null
            Log.d(TAG, "Bitmap loaded: onDisk=[$fileWidth/$fileHeight], " +
                "requested=[$targetWidth/$targetHeight], actual=[${loadedBitmap.width}/${loadedBitmap.height}]")
            loadedBitmap
        } catch (error: Exception) {
            DiagnosticLog.record(DiagnosticEvent.STORAGE_FAILED, failure = error)
            Log.e(TAG, "Can't load image: ${error.javaClass.simpleName}")
            null
        }
    }

    suspend fun deleteBitmaps(paths: List<String>) = withContext(ioDispatcher) {
        paths.forEach { path ->
            val file = ownedImageFile(path) ?: return@forEach
            if (file.exists()) {
                Log.d(TAG, "Deleting bitmap")
                file.delete()
            }
        }
    }

    /** Stored images are basenames; never follow a path or symlink outside our private directory. */
    private fun ownedImageFile(name: String): File? {
        if (!name.matches(Regex("[A-Za-z0-9_-]+\\.png"))) return null
        return try {
            File(appDataDir, name).takeIf { it.canonicalFile.parentFile == appDataDir.canonicalFile }
        } catch (_: java.io.IOException) { null }
          catch (_: SecurityException) { null }
    }

    /**
     * BitmapFactory API allows to decode a bitmap with a scaling ratio that needs to be a power of two.
     *
     * This will almost never produce a bitmap with the exact requested size, leading to not all images having the
     * same actual scaled ratio. With their current format, condition bitmaps won't be directly usable for template
     * matching, and we will need a second scaling pass (during openCv pre processing) to scale to the actual target
     * size.
     *
     * Why scaling twice ? Because this avoids loading the full size bitmap into the java heap, saving lot of RAM.
     * Why not doing it at once in native code ? Open CV doesn't offers an API for reading at a scale and requires a
     * custom implementation.
     */
    private fun calculateInSampleSize(fileWidth: Int, fileHeight: Int, targetWidth: Int, targetHeight: Int): Int {
        if (targetWidth == 0 || targetHeight == 0) return 1 // No target size, load full

        var inSampleSize = 1

        if (fileHeight > targetHeight || fileWidth > targetWidth) {
            val halfHeight: Int = fileHeight / 2
            val halfWidth: Int = fileWidth / 2

            // Calculate the largest inSampleSize value that is a power of 2 and keeps both
            // height and width larger than the requested height and width.
            while (halfHeight / inSampleSize >= targetHeight && halfWidth / inSampleSize >= targetWidth) {
                inSampleSize *= 2
            }
        }

        return inSampleSize
    }

    private fun Bitmap.getBitmapIdentifier(): Int =
        ByteBuffer.allocateDirect(byteCount).let { buffer ->
            copyPixelsToBuffer(buffer)
            buffer.position(0)
            buffer.hashCode()
        }
}

private const val TAG = "ConditionBitmapsDataSource"
