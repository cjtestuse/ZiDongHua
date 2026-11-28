package com.xm.zidonghua.feature.smart.config.data.base

import android.graphics.Rect
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.model.condition.Condition
import com.xm.zidonghua.core.domain.model.condition.ScreenCondition
import com.xm.zidonghua.core.domain.model.condition.TriggerCondition
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [29])
class MixedConditionListEditorTest {
    private val event = Identifier(databaseId = 10)
    private fun color() = ScreenCondition.Color(Identifier(databaseId = 1), event, "Color", 4, true, 99, -1, Rect(0, 0, 1, 1))
    private fun timer() = TriggerCondition.OnTimerReached(Identifier(databaseId = 2), event, "Timer", 1000, true)
    private fun editor(items: List<Condition>) = ListEditor<Condition, Unit>(parentItem = MutableStateFlow(Unit)).apply { startEdition(items) }

    @Test fun `reordering screen before timer retains all items without a cast failure`() {
        val color = color(); val timer = timer(); val editor = editor(listOf(timer, color))
        editor.updateList(listOf(color, timer))
        assertEquals(listOf(color, timer), editor.editedList.value)
        assertEquals(0, color.priority)
        editor.updateList(listOf(timer, color))
        assertEquals(listOf(timer, color), editor.editedList.value)
        assertEquals(1, color.priority)
    }

    @Test fun `adding a timer to a screen first list preserves mixed ordering`() {
        val color = color(); val timer = timer(); val editor = editor(listOf(color))
        editor.startItemEdition(timer); editor.upsertEditedItem()
        assertEquals(listOf(color, timer), editor.editedList.value)
        assertEquals(0, color.priority)
    }

    @Test fun `deleting a timer renumbers remaining screen conditions`() {
        val color = color(); val timer = timer(); val editor = editor(listOf(timer, color))
        editor.updateList(listOf(timer, color))
        assertEquals(1, color.priority)
        editor.startItemEdition(timer); editor.deleteEditedItem()
        assertEquals(listOf(color), editor.editedList.value)
        assertEquals(0, color.priority)
    }
}
