package com.xm.zidonghua.scenarios.list.sort

import android.view.View
import androidx.annotation.StringRes
import androidx.core.view.MenuItemCompat
import com.xm.zidonghua.R
import com.xm.zidonghua.core.ui.menus.OverflowMenuAction
import com.xm.zidonghua.core.ui.menus.showOverflowMenu

@get:StringRes
internal val ScenarioSortType.labelRes: Int
    get() = when (this) {
        ScenarioSortType.NAME -> R.string.scenario_sort_name
        ScenarioSortType.RECENT -> R.string.item_scenario_filter_by_recent
        ScenarioSortType.MOST_USED -> R.string.item_scenario_filter_by_favorite
        ScenarioSortType.CREATED -> R.string.scenario_sort_created
    }

/** Shares the list overflow menu's anchoring, appearance and dismiss-before-selection behavior. */
internal fun View.showScenarioSortMenu(selected: ScenarioSortType, onSelected: (ScenarioSortConfig) -> Unit) =
    showOverflowMenu(ScenarioSortType.entries.map { type ->
        OverflowMenuAction(type.labelRes, icon = if (type == selected) R.drawable.ic_confirm else R.drawable.ic_menu_space) {
            if (type != selected) onSelected(ScenarioSortConfig(type))
        }
    })?.also { popup ->
        val item = popup.menu.getItem(ScenarioSortType.entries.indexOf(selected))
        MenuItemCompat.setContentDescription(item,
            context.getString(R.string.scenario_sort_selected, context.getString(selected.labelRes)))
    }
