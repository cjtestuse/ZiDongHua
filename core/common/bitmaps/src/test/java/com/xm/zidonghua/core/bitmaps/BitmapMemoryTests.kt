package com.xm.zidonghua.core.bitmaps

import android.content.ComponentCallbacks2
import android.graphics.Bitmap
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class BitmapMemoryTests {
    @Test fun `image cache is bounded on small and large heaps`() {
        assertEquals(8192, bitmapCacheBudgetKiB(64L * 1024 * 1024))
        assertEquals(32768, bitmapCacheBudgetKiB(1024L * 1024 * 1024))
        assertEquals(1, bitmapCacheBudgetKiB(1))
    }
    @Test fun `tiny images consume cache capacity instead of accumulating for free`() {
        val cache = BitmapLRUCache()
        repeat(100) { cache.putImageConditionBitmap("$it", 1, 1, Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)) }
        assertEquals(100, cache.size())
    }
    @Test fun `capture reuses current buffer and rotation retains only the new dimensions`() {
        val repo = BitmapRepositoryImpl(BitmapLRUCache(), mockk())
        val portrait = repo.getDisplayRecorderBitmap(20, 40)
        assertSame(portrait, repo.getDisplayRecorderBitmap(20, 40))
        val landscape = repo.getDisplayRecorderBitmap(40, 20)
        assertNotSame(portrait, landscape)
        assertNotSame(portrait, repo.getDisplayRecorderBitmap(20, 40))
        assertFalse(portrait.isRecycled)
        repo.releaseDisplayRecorderBitmap()
        assertNotSame(landscape, repo.getDisplayRecorderBitmap(40, 20))
    }
    @Test fun `UI backgrounding preserves active recognition but pressure evicts optional images`() = runTest {
        val cache = BitmapLRUCache()
        val repo = BitmapRepositoryImpl(cache, mockk())
        val template = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
        cache.putImageConditionBitmap("image", 2, 2, template)
        val capture = repo.getDisplayRecorderBitmap(20, 40)
        repo.trimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
        assertSame(template, cache.getImageConditionBitmap("image", 2, 2))
        repo.trimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
        assertEquals(0, cache.size())
        assertSame(capture, repo.getDisplayRecorderBitmap(20, 40))
        assertFalse(template.isRecycled)
        cache.putImageConditionBitmap("image", 2, 2, template)
        repo.releaseDisplayRecorderBitmap()
        repo.trimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
        assertEquals(0, cache.size())
    }
}
