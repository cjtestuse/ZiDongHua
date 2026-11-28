package com.xm.zidonghua.core.bitmaps

import android.graphics.Bitmap
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.nio.Buffer
import java.util.concurrent.Executors

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class BitmapFileFailureTests {
    @get:Rule val folder = TemporaryFolder()

    @Test fun `missing file in a deletion batch does not skip later files`() = runBlocking {
        val a = folder.newFile("a.png")
        val b = folder.newFile("b.png")
        val data = ConditionBitmapsDataSource(Dispatchers.IO, folder.root)
        data.deleteBitmaps(listOf("missing.png", "a.png", "a.png", "b.png"))
        assertFalse(a.exists())
        assertFalse(b.exists())
    }

    @Test fun `image hashing and compression both run on IO instead of the caller thread`() = runBlocking {
        val caller = Thread.currentThread()
        val bitmap = mockk<Bitmap>()
        every { bitmap.byteCount } returns 4
        val threads = mutableListOf<Thread>()
        every { bitmap.copyPixelsToBuffer(any<Buffer>()) } answers { threads += Thread.currentThread() }
        every { bitmap.compress(any(), any(), any()) } answers { threads += Thread.currentThread(); true }
        val io = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        try {
            val data = ConditionBitmapsDataSource(io, folder.root)
            val path = data.saveBitmap(bitmap, "condition_")
            assertTrue(folder.root.resolve(path).exists())
            assertEquals(2, threads.size)
            assertTrue(threads.all { it !== caller })
        } finally { io.close() }
    }

    @Test fun `image operations cannot read or delete files outside the image directory`() = runBlocking {
        val imageDir = folder.newFolder("images")
        val privateFile = folder.newFile("private.png").apply { writeText("private fixture") }
        val data = ConditionBitmapsDataSource(Dispatchers.IO, imageDir)
        val invalid = listOf("../private.png", privateFile.absolutePath, "nested/../../private.png", "..\\private.png")
        invalid.forEach { assertNull(data.loadBitmap(it, 10, 10)) }
        data.deleteBitmaps(invalid)
        assertEquals("private fixture", privateFile.readText())
        java.nio.file.Files.createSymbolicLink(imageDir.resolve("linked.png").toPath(), privateFile.toPath())
        assertNull(data.loadBitmap("linked.png", 10, 10))
        data.deleteBitmaps(listOf("linked.png"))
        assertTrue(privateFile.exists())
    }

    @Test fun `invalid save prefix is rejected before touching bitmap data`() = runBlocking {
        val data = ConditionBitmapsDataSource(Dispatchers.IO, folder.root)
        try {
            data.saveBitmap(mockk(), "../private/")
            fail("Invalid prefix accepted")
        } catch (_: IllegalArgumentException) { }
        assertTrue(folder.root.listFiles().orEmpty().isEmpty())
    }

    @Test
    @Config(sdk = [34])
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `missing corrupt and negative size images safely return null`() = runBlocking {
        folder.newFile("corrupt.png").writeText("not a PNG")
        val data = ConditionBitmapsDataSource(Dispatchers.IO, folder.root)
        assertNull(data.loadBitmap("missing.png", 10, 10))
        assertNull(data.loadBitmap("corrupt.png", 10, 10))
        assertNull(data.loadBitmap("corrupt.png", -1, 10))
        assertNull(data.loadBitmap("corrupt.png", 10, -1))
    }
}
