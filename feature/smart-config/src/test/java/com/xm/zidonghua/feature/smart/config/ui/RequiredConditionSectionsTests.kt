package com.xm.zidonghua.feature.smart.config.ui

import android.app.Application
import android.view.LayoutInflater
import androidx.appcompat.view.ContextThemeWrapper
import androidx.test.core.app.ApplicationProvider
import com.google.android.material.color.MaterialColors
import com.xm.zidonghua.core.domain.model.AND
import com.xm.zidonghua.core.ui.validation.configurationIssues
import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.feature.smart.config.databinding.IncludeConditionSetCardBinding
import com.xm.zidonghua.feature.smart.config.ui.condition.ConditionPurpose
import com.xm.zidonghua.feature.smart.config.ui.condition.ConditionSetCard
import com.xm.zidonghua.feature.smart.config.ui.event.EventChildrenItem
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[29],application=Application::class,qualifiers="zh-rCN-mdpi")
class RequiredConditionSectionsTests {
    private val context=ContextThemeWrapper(ApplicationProvider.getApplicationContext<Application>(),com.xm.zidonghua.core.ui.R.style.AppTheme)
    @Test fun `only start conditions are optional while waiting branching and repeat-end conditions are required`() {
        for(purpose in ConditionPurpose.entries) {
            val b=IncludeConditionSetCardBinding.inflate(LayoutInflater.from(context))
            val card=ConditionSetCard(b,{},{},{},{},purpose)
            card.render(emptyList(),AND)
            val error=MaterialColors.getColor(context,androidx.appcompat.R.attr.colorError,0)
            if(purpose.required) {
                assertTrue(b.conditionsHeader.conditionsTitle.text.toString().contains("必填"))
                assertEquals(error,b.conditionsHeader.conditionsTitle.currentTextColor)
                assertEquals(error,b.root.strokeColor)
                assertEquals(1,b.root.configurationIssues().size)
            } else {
                assertTrue(b.conditionsHeader.conditionsTitle.text.toString().contains("可选"))
                assertFalse(b.conditionsHeader.conditionsTitle.text.toString().contains("必填"))
                assertTrue(b.root.configurationIssues().isEmpty())
            }
        }
    }
    @Test fun `adding and removing a condition updates the missing marker together with the error border`() {
        val b=IncludeConditionSetCardBinding.inflate(LayoutInflater.from(context))
        val card=ConditionSetCard(b,{},{},{},{},ConditionPurpose.WAIT)
        card.render(emptyList(),AND)
        card.render(listOf(EventChildrenItem(R.drawable.ic_wait,false,"计时","1秒")),AND)
        assertEquals(MaterialColors.getColor(context,com.google.android.material.R.attr.colorOnSurface,0),b.conditionsHeader.conditionsTitle.currentTextColor)
        assertEquals(MaterialColors.getColor(context,com.google.android.material.R.attr.colorOutlineVariant,0),b.root.strokeColor)
        assertFalse(b.conditionsHeader.conditionsTitle.text.toString().contains("必填"))
        assertTrue(b.root.configurationIssues().isEmpty())
        card.render(emptyList(),AND)
        assertTrue(b.conditionsHeader.conditionsTitle.text.toString().contains("必填"))
        assertEquals(1,b.root.configurationIssues().size)
    }
}
