package com.xm.zidonghua.core.ui.utils

import android.app.Application
import android.graphics.Rect
import android.view.View
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class)
class EditorListSpacingTests {
    private val context get() = ApplicationProvider.getApplicationContext<Application>()

    private fun offsets(type: Int): Rect {
        val child = mockk<View>()
        val holder = mockk<RecyclerView.ViewHolder>()
        val parent = mockk<RecyclerView>()
        every { holder.itemViewType } returns type
        every { parent.getChildViewHolder(child) } returns holder
        every { parent.getChildAdapterPosition(child) } returns RecyclerView.NO_POSITION
        assertEquals(RecyclerView.NO_POSITION, parent.getChildAdapterPosition(child))
        return Rect().also { EditorListSpacing(context, setOf(HEADER)).getItemOffsets(it, child, parent, mockk()) }
    }

    @Test fun `headers keep zero margins while their adapter position is temporarily unavailable`() {
        assertEquals(Rect(), offsets(HEADER))
    }

    @Test fun `regular cards retain their margins during the same replacement`() {
        val density = context.resources.displayMetrics.density
        val horizontal = (16 * density).toInt()
        val vertical = (4 * density).toInt()
        assertEquals(Rect(horizontal, vertical, horizontal, vertical), offsets(CARD))
    }

    private companion object { const val HEADER = 1; const val CARD = 2 }
}
