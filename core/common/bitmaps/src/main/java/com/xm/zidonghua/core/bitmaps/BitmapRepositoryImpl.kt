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
package com.xm.zidonghua.core.bitmaps

import android.graphics.Bitmap
import android.content.ComponentCallbacks2
import androidx.core.graphics.createBitmap
import com.xm.zidonghua.core.base.addDumpTabulationLvl
import java.io.PrintWriter
import javax.inject.Inject

internal class BitmapRepositoryImpl @Inject constructor(
    private val bitmapLRUCache: BitmapLRUCache,
    private val conditionBitmapsDataSource: ConditionBitmapsDataSource,
) : BitmapRepository {
    private val displayBufferLock = Any()
    private var displayBuffer: Bitmap? = null


    override suspend fun saveImageConditionBitmap(bitmap: Bitmap, prefix: String): String {
        val path = conditionBitmapsDataSource.saveBitmap(bitmap, prefix)
        bitmapLRUCache.putImageConditionBitmap(path, bitmap.width, bitmap.height, bitmap)
        return path
    }

    override suspend fun getImageConditionBitmap(path: String, width: Int, height: Int): Bitmap? =
        bitmapLRUCache.getImageConditionBitmap(path, width, height)
            ?: conditionBitmapsDataSource.loadBitmap(path, width, height)?.also {
                bitmapLRUCache.putImageConditionBitmap(path, width, height, it)
            }

    override fun getDisplayRecorderBitmap(width: Int, height: Int): Bitmap = synchronized(displayBufferLock) {
        displayBuffer?.takeIf { !it.isRecycled && it.width == width && it.height == height }
            ?: createBitmap(width, height).also { displayBuffer = it }
    }

    override fun releaseDisplayRecorderBitmap() = synchronized(displayBufferLock) {
        // Never recycle shared buffers: an in-flight screenshot/UI can still hold one.
        displayBuffer = null
    }

    override fun trimMemory(level: Int) {
        val capturing = synchronized(displayBufferLock) { displayBuffer != null }
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND ||
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
            (level == ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN && !capturing)) clearCache()
    }

    override suspend fun deleteImageConditionBitmaps(paths: List<String>) {
        conditionBitmapsDataSource.deleteBitmaps(paths)
        bitmapLRUCache.removeImageConditionBitmaps(paths)
    }

    override fun clearCache() {
        bitmapLRUCache.evictAll()
    }

    override fun dump(writer: PrintWriter, prefix: CharSequence) {
        val contentPrefix = prefix.addDumpTabulationLvl()

        writer.apply {
            append(prefix).println("* BitmapManager:")
            append(contentPrefix)
                .append("- cacheSize=[${bitmapLRUCache.size()}/${bitmapLRUCache.maxSize()}]; ")
                .append("hit/miss=[${bitmapLRUCache.hitCount()}/${bitmapLRUCache.missCount()}]; ")
                .println()
        }
    }
}
