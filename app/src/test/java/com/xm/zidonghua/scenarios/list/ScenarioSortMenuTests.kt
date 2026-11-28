package com.xm.zidonghua.scenarios.list

import android.view.View
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.MenuItemCompat
import com.google.android.material.button.MaterialButton
import com.xm.zidonghua.R
import com.xm.zidonghua.scenarios.list.sort.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [24, 29])
class ScenarioSortMenuTests {
    private lateinit var activity: ActivityController<AppCompatActivity>
    private lateinit var anchor: MaterialButton

    @Before fun setup() {
        activity = Robolectric.buildActivity(AppCompatActivity::class.java)
        activity.get().setTheme(R.style.AppTheme)
        activity.setup().visible()
        val container = FrameLayout(activity.get())
        anchor = MaterialButton(activity.get())
        container.addView(anchor, FrameLayout.LayoutParams(48, 48))
        activity.get().setContentView(container)
        container.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY))
        container.layout(0, 0, 360, 720)
    }

    @After fun cleanup() { activity.pause().stop().destroy() }

    @Test fun `opening shows all four choices and marks only the current order without applying anything`() {
        var changes = 0
        for (selected in ScenarioSortType.entries) {
            val popup = checkNotNull(anchor.showScenarioSortMenu(selected) { changes++ })
            assertEquals(4, popup.menu.size())
            for ((index, type) in ScenarioSortType.entries.withIndex()) {
                val item = popup.menu.getItem(index)
                assertEquals(activity.get().getString(type.labelRes), item.title)
                assertNotNull(item.icon)
                if (type == selected) assertTrue(item.icon is android.graphics.drawable.VectorDrawable)
                else assertEquals(android.graphics.Color.TRANSPARENT,
                    (item.icon as android.graphics.drawable.GradientDrawable).color!!.defaultColor)
                assertTrue(item.icon!!.intrinsicWidth > 0)
                if (type == selected) assertEquals(activity.get().getString(R.string.scenario_sort_selected,
                    activity.get().getString(type.labelRes)), MenuItemCompat.getContentDescription(item))
            }
            popup.dismiss()
        }
        assertEquals(0, changes)
    }

    @Test fun `selection closes the shared menu before applying once and current selection does not write again`() {
        val changes = mutableListOf<ScenarioSortConfig>()
        fun open(selected: ScenarioSortType) = checkNotNull(anchor.showScenarioSortMenu(selected) {
            assertNull(anchor.getTag(com.xm.zidonghua.core.ui.R.id.tag_overflow_menu))
            changes += it
        })
        open(ScenarioSortType.NAME).menu.performIdentifierAction(1, 0)
        assertTrue(changes.isEmpty())
        open(ScenarioSortType.NAME).menu.performIdentifierAction(2, 0)
        assertEquals(listOf(ScenarioSortConfig(ScenarioSortType.RECENT)), changes)
        open(ScenarioSortType.RECENT).dismiss()
        assertEquals(1, changes.size)
    }
    @Test fun `creation time can be selected directly and only once`() {
        val changes = mutableListOf<ScenarioSortConfig>()
        val popup = checkNotNull(anchor.showScenarioSortMenu(ScenarioSortType.NAME) { changes += it })
        popup.menu.performIdentifierAction(ScenarioSortType.entries.indexOf(ScenarioSortType.CREATED) + 1, 0)
        assertEquals(listOf(ScenarioSortConfig(ScenarioSortType.CREATED)), changes)
        val selected = checkNotNull(anchor.showScenarioSortMenu(ScenarioSortType.CREATED) { changes += it })
        selected.menu.performIdentifierAction(ScenarioSortType.entries.indexOf(ScenarioSortType.CREATED) + 1, 0)
        assertEquals(1, changes.size)
    }

}
