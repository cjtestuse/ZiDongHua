package com.xm.zidonghua.feature.smart.config.ui.condition

import android.app.Application
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.feature.smart.config.databinding.IncludeConditionSetCardBinding
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [29], application = Application::class, qualifiers = "zh-rCN")
class ConditionPurposeTests {
    private val app = ApplicationProvider.getApplicationContext<Application>().apply {
        setTheme(com.xm.zidonghua.core.ui.R.style.AppTheme)
    }
    private fun View.texts(): List<String> = when (this) {
        is ViewGroup -> (0 until childCount).flatMap { getChildAt(it).texts() }
        is TextView -> listOf(text.toString())
        else -> emptyList()
    }

    @Test fun `empty start is optional but wait branch and end require their own conditions`() {
        val labels = mutableSetOf<String>()
        for (purpose in ConditionPurpose.entries) {
            val binding = IncludeConditionSetCardBinding.inflate(LayoutInflater.from(app))
            var additions = 0
            val card = ConditionSetCard(binding, { additions++ }, {}, {}, {}, purpose)
            card.render(emptyList(), AND)
            val text = binding.root.texts()
            assertTrue(text.contains(app.getString(purpose.emptyTitle)))
            assertTrue(text.contains(app.getString(purpose.emptyDescription)))
            assertEquals(View.VISIBLE, binding.fieldEmptyConditionsSelector.root.visibility)
            assertEquals(View.GONE, binding.fieldTriggerConditionsSelector.root.visibility)
            assertEquals(View.GONE, binding.fieldConditionsOperator.root.visibility)
            assertEquals(purpose != ConditionPurpose.START, purpose.required)
            labels += app.getString(purpose.title)
            if (purpose.required) assertFalse(text.contains(app.getString(R.string.ux_direct_start)))
            binding.conditionsHeader.buttonAddConditions.performClick()
            assertEquals(1, additions)
        }
        assertEquals(4, labels.size)
    }

    @Test fun `leaf editor titles identify the condition purpose without changing condition type`() {
        for (purpose in ConditionPurpose.entries) {
            val title = purpose.editorTitle(app, R.string.item_image_condition_title)
            assertTrue(title.contains(app.getString(purpose.title)))
            assertTrue(title.startsWith(app.getString(R.string.item_image_condition_title)))
        }
        assertNotEquals(app.getString(ConditionPurpose.START.outcome), app.getString(ConditionPurpose.END.outcome))
        assertTrue(app.getString(ConditionPurpose.END.outcome).contains("本组"))
    }
}
