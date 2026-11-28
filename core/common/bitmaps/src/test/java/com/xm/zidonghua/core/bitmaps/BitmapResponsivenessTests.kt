package com.xm.zidonghua.core.bitmaps

import android.graphics.Bitmap
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class BitmapResponsivenessTests {
    @Test fun `slow image load suspends the caller and leaves its UI executor responsive`() = runBlocking {
        val data = mockk<ConditionBitmapsDataSource>()
        val entered = CountDownLatch(1)
        val release = CompletableDeferred<Unit>()
        val bitmap = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
        coEvery { data.loadBitmap("slow.png", 2, 2) } coAnswers {
            entered.countDown()
            release.await()
            bitmap
        }
        val ui = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        val scope = CoroutineScope(SupervisorJob() + ui)
        val repository = BitmapRepositoryImpl(BitmapLRUCache(), data)
        val load = scope.async { repository.getImageConditionBitmap("slow.png", 2, 2) }
        try {
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            val heartbeat = CountDownLatch(1)
            scope.launch { heartbeat.countDown() }
            assertTrue("Image loading blocked the UI executor", heartbeat.await(2, TimeUnit.SECONDS))
            assertFalse(load.isCompleted)
            release.complete(Unit)
            assertSame(bitmap, load.await())
        } finally {
            release.complete(Unit)
            load.join()
            scope.cancel()
            ui.close()
        }
    }

    @Test fun `cancelled load stops waiting and does not fill the cache`() = runBlocking {
        val data = mockk<ConditionBitmapsDataSource>()
        val entered = CompletableDeferred<Unit>()
        val bitmap = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
        coEvery { data.loadBitmap("image.png", 2, 2) } coAnswers {
            entered.complete(Unit)
            awaitCancellation()
        }
        val repository = BitmapRepositoryImpl(BitmapLRUCache(), data)
        val load = launch { repository.getImageConditionBitmap("image.png", 2, 2) }
        entered.await()
        load.cancelAndJoin()
        coEvery { data.loadBitmap("image.png", 2, 2) } returns bitmap
        assertSame(bitmap, repository.getImageConditionBitmap("image.png", 2, 2))
        assertSame(bitmap, repository.getImageConditionBitmap("image.png", 2, 2))
        coVerify(exactly = 2) { data.loadBitmap("image.png", 2, 2) }
    }

    @Test fun `deleted image cannot be returned from a previous cached size`() = runBlocking {
        val data = mockk<ConditionBitmapsDataSource>()
        val bitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
        coEvery { data.loadBitmap("image.png", any(), any()) } returns bitmap
        coEvery { data.deleteBitmaps(listOf("image.png")) } returns Unit
        val repository = BitmapRepositoryImpl(BitmapLRUCache(), data)
        repository.getImageConditionBitmap("image.png", 4, 4)
        repository.getImageConditionBitmap("image.png", 2, 2)
        repository.deleteImageConditionBitmaps(listOf("image.png"))
        coEvery { data.loadBitmap("image.png", any(), any()) } returns null
        assertNull(repository.getImageConditionBitmap("image.png", 4, 4))
        assertNull(repository.getImageConditionBitmap("image.png", 2, 2))
    }
}
