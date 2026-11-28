package com.xm.zidonghua.core.ui.bindings

import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import com.xm.zidonghua.core.ui.R
import com.xm.zidonghua.core.ui.bindings.dropdown.DropdownItem
import com.xm.zidonghua.core.ui.bindings.dropdown.setItems
import com.xm.zidonghua.core.ui.databinding.IncludeInputFieldDropdownBinding
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[29])
@LooperMode(LooperMode.Mode.LEGACY)
class DropdownPopupTests {
    private lateinit var activity: ActivityController<AppCompatActivity>
    private lateinit var binding: IncludeInputFieldDropdownBinding
    @Before fun setup() {
        activity=Robolectric.buildActivity(AppCompatActivity::class.java)
        activity.get().setTheme(R.style.AppTheme)
        activity.setup().visible()
        binding=IncludeInputFieldDropdownBinding.inflate(LayoutInflater.from(activity.get()))
        val container=FrameLayout(activity.get()).apply { addView(binding.root) }
        activity.get().setContentView(container)
        container.measure(View.MeasureSpec.makeMeasureSpec(360,View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(720,View.MeasureSpec.EXACTLY))
        container.layout(0,0,360,720)
        binding.setItems(listOf(DropdownItem(android.R.string.copy),DropdownItem(android.R.string.cancel)), {})
        binding.textField.threshold=0
        binding.textField.requestFocus()
    }
    @After fun cleanup() { activity.pause().stop().destroy() }
    @Test fun `asynchronous selector filtering does not dismiss the open popup`() {
        binding.textField.setText("Copy")
        binding.textField.showDropDown()
        Robolectric.flushBackgroundThreadScheduler()
        Robolectric.flushForegroundThreadScheduler()
        assertEquals(2,binding.textField.adapter.count)
        assertTrue(binding.textField.isPopupShowing)
    }
    @Test fun `raw selector keeps all choices open and supports item and keyboard selection`() {
        val choices = listOf(DropdownItem(android.R.string.copy), DropdownItem(android.R.string.cancel))
        var selected: DropdownItem? = null
        binding.textField.setItems(choices, { selected = it })
        binding.textField.setText("unmatched previous selection")
        binding.textField.showDropDown()
        Robolectric.flushBackgroundThreadScheduler()
        Robolectric.flushForegroundThreadScheduler()
        assertEquals(2, binding.textField.adapter.count)
        assertTrue(binding.textField.isPopupShowing)
        binding.textField.adapter.getView(1, null, FrameLayout(activity.get())).performClick()
        assertSame(choices[1], selected)
        assertEquals(activity.get().getString(android.R.string.cancel), binding.textField.text.toString())
        assertFalse(binding.textField.isPopupShowing)
        binding.textField.onItemClickListener!!.onItemClick(null, null, 0, 0)
        assertSame(choices[0], selected)
    }
}
