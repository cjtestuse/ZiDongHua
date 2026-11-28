package com.xm.zidonghua.core.common.overlays.dialog.implementation

import android.app.Application
import android.view.ContextThemeWrapper
import android.widget.FrameLayout
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk=[29],application=Application::class)
class ChoiceAdapterTests {
    private fun exercise(icon:Int?) {
        val context=ContextThemeWrapper(ApplicationProvider.getApplicationContext<Application>(),com.xm.zidonghua.core.ui.R.style.AppTheme)
        val parent=FrameLayout(context);var selections=0
        val adapter=ChoiceAdapter(listOf(DialogChoice(android.R.string.ok,iconId=icon,enabled=false),DialogChoice(android.R.string.ok,iconId=icon,enabled=true)),onChoiceSelected={selections++})
        val holder=adapter.onCreateViewHolder(parent,adapter.getItemViewType(0))
        adapter.onBindViewHolder(holder,0);holder.itemView.performClick();assertFalse(holder.itemView.isEnabled);assertEquals(0,selections)
        adapter.onBindViewHolder(holder,1);holder.itemView.performClick();assertTrue(holder.itemView.isEnabled);assertEquals(1,selections)
        adapter.onBindViewHolder(holder,0);holder.itemView.performClick();assertEquals(1,selections)
        adapter.onViewRecycled(holder)
    }
    @Test fun disabledSmallChoicesDoNotFireAndRecycledEnabledChoicesWork(){exercise(null)}
    @Test fun disabledIconChoicesDoNotFireAndRecycledEnabledChoicesWork(){exercise(android.R.drawable.ic_menu_add)}
    @Test fun sectionHeadingsDoNotSelectAndEveryOptionKeepsItsOwnCallback() {
        val context=ContextThemeWrapper(ApplicationProvider.getApplicationContext<Application>(),com.xm.zidonghua.core.ui.R.style.AppTheme)
        val parent=FrameLayout(context)
        val choices=listOf(DialogChoice(android.R.string.ok),DialogChoice(android.R.string.cancel),DialogChoice(android.R.string.copy))
        val selected=mutableListOf<DialogChoice>()
        val adapter=ChoiceAdapter(choices,sectionForChoice={if(it===choices.last()) android.R.string.copy else android.R.string.ok},onChoiceSelected={selected+=it})
        assertEquals(5,adapter.itemCount)
        for (position in 0 until adapter.itemCount) {
            val holder=adapter.onCreateViewHolder(parent,adapter.getItemViewType(position))
            adapter.onBindViewHolder(holder,position);holder.itemView.performClick()
            if(position==0 || position==3) assertFalse(holder.itemView.isClickable)
        }
        assertEquals(choices,selected)
    }
}
