package com.xm.zidonghua.scenarios.export

import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.PopupMenu
import com.xm.zidonghua.R
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.model.scenario.ScenarioSummary
import com.xm.zidonghua.databinding.ItemEmptyScenarioBinding
import com.xm.zidonghua.databinding.ItemSmartScenarioBinding
import com.xm.zidonghua.scenarios.list.adapter.*
import com.xm.zidonghua.scenarios.list.model.ScenarioListUiState
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[24,29])
class SceneCardExportTests {
    private fun attached(test: (AppCompatActivity,FrameLayout) -> Unit) {
        val controller=Robolectric.buildActivity(AppCompatActivity::class.java)
        controller.get().setTheme(R.style.AppTheme);controller.setup().visible()
        try {
            val container=FrameLayout(controller.get());controller.get().setContentView(container)
            test(controller.get(),container)
        } finally {controller.pause().stop().destroy()}
    }
    private fun export(anchor: View) {
        anchor.performClick()
        val popup=anchor.getTag(com.xm.zidonghua.core.ui.R.id.tag_overflow_menu) as PopupMenu
        val item=(0 until popup.menu.size()).map {popup.menu.getItem(it)}.single {it.title.toString()==anchor.context.getString(R.string.product_export)}
        popup.menu.performIdentifierAction(item.itemId,0)
        assertNull(anchor.getTag(com.xm.zidonghua.core.ui.R.id.tag_overflow_menu))
    }
    private fun layout(container: FrameLayout) {
        container.measure(View.MeasureSpec.makeMeasureSpec(1000,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(1600,View.MeasureSpec.EXACTLY))
        container.layout(0,0,1000,1600)
    }
    @Test fun `configured scene export sends only the bound scene and rebind never uses the previous ID`()=attached { activity,container ->
        val binding=ItemSmartScenarioBinding.inflate(LayoutInflater.from(activity));container.addView(binding.root)
        val exported=mutableListOf<Long>()
        val holder=SmartScenarioViewHolder(binding,{fail("Unexpected configuration")},{fail("Unexpected edit")},
            {fail("Unexpected copy")},{fail("Unexpected delete")},{exported+=it.scenarioId})
        fun item(id:Long)=ScenarioListUiState.Item.ScenarioItem.Valid.Scene(ScenarioSummary(Identifier(databaseId=id),"Scene$id",640,eventCount=1),null,0,0)
        holder.onBind(item(18));layout(container);export(binding.buttonMore)
        holder.onBind(item(19));export(binding.buttonMore)
        assertEquals(listOf(18L,19L),exported)
    }
    @Test fun `empty scene has export with the same interaction and no configuration requirement`()=attached { activity,container ->
        val binding=ItemEmptyScenarioBinding.inflate(LayoutInflater.from(activity));container.addView(binding.root)
        var exported:Long?=null
        val holder=EmptyScenarioHolder(binding,{fail("Unexpected configuration")},{fail("Unexpected edit")},
            {fail("Unexpected delete")},{exported=it.scenarioId})
        holder.onBind(ScenarioListUiState.Item.ScenarioItem.Empty.Scene(ScenarioSummary(Identifier(databaseId=28),"Empty",640),null,0,0))
        layout(container);export(binding.buttonMore);assertEquals(28L,exported)
    }
}
