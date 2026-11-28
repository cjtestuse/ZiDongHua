package com.xm.zidonghua.feature.smart.config.ui.copy.condition

import android.app.Application
import android.widget.FrameLayout
import androidx.appcompat.view.ContextThemeWrapper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.android.material.checkbox.MaterialCheckBox
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.model.condition.TriggerCondition
import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.feature.smart.config.ui.common.model.condition.toUiTriggerCondition
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [29], application = Application::class)
class ConditionCopySelectionTests {
    private val context get() = ContextThemeWrapper(ApplicationProvider.getApplicationContext<Application>(), R.style.AppTheme)
    private val timer = TriggerCondition.OnTimerReached(Identifier(databaseId=2), Identifier(databaseId=1), "Timer", 100, false)
    private fun adapter(checked: Boolean, selected: () -> Unit) = ConditionCopyAdapter({ condition, index ->
        assertEquals(timer.id, condition.id); assertEquals(0, index); selected()
    }, { _, _ -> null }).apply {
        submitList(listOf(ConditionCopyItem.ConditionItem.Trigger(timer.toUiTriggerCondition(context, false), checked)))
    }

    @Test fun `trigger copy selections are visible and a recycled row clears its old selection`() {
        val checked = adapter(true) { fail("Binding must not change selection") }
        val holder = checked.onCreateViewHolder(FrameLayout(context), checked.getItemViewType(0))
        checked.onBindViewHolder(holder, 0)
        val box = holder.itemView.findViewById<MaterialCheckBox>(R.id.copy_selection)
        assertTrue(box.isChecked)
        val unchecked = adapter(false) { fail("Rebinding must not change selection") }
        unchecked.onBindViewHolder(holder, 0)
        assertFalse(box.isChecked)
        assertEquals("Timer", box.contentDescription)
    }

    @Test fun `tapping the checkbox or the row selects exactly once`() {
        var selected = 0
        val adapter = adapter(false) { selected++ }
        val holder = adapter.onCreateViewHolder(FrameLayout(context), adapter.getItemViewType(0))
        adapter.onBindViewHolder(holder, 0)
        val box = holder.itemView.findViewById<MaterialCheckBox>(R.id.copy_selection)
        box.performClick(); assertTrue(box.isChecked); assertEquals(1, selected)
        holder.itemView.performClick(); assertEquals(2, selected)
    }
}
