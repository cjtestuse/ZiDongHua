/*
 * Copyright (C) 2024 Kevin Buzeau
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package com.xm.zidonghua.scenarios.list

import androidx.activity.OnBackPressedCallback
import androidx.core.widget.doAfterTextChanged
import com.xm.zidonghua.core.ui.validation.setRequiredField
import com.xm.zidonghua.core.ui.validation.validationError
import android.content.DialogInterface
import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.view.LayoutInflater
import com.xm.zidonghua.feature.smart.config.ui.common.showRecentRunResult
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager

import androidx.annotation.StringRes
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.SearchView
import androidx.appcompat.widget.TooltipCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle

import com.xm.zidonghua.R
import com.xm.zidonghua.core.ui.utils.applySafeDrawingInsets
import androidx.core.view.children
import androidx.appcompat.widget.ActionMenuView
import com.xm.zidonghua.databinding.DialogGroupNameBinding
import com.xm.zidonghua.databinding.DialogManageGroupsBinding
import com.xm.zidonghua.databinding.FragmentScenariosBinding
import com.xm.zidonghua.scenarios.creation.ScenarioCreationDialog
import com.xm.zidonghua.scenarios.groups.ScenarioGroupFilter
import com.xm.zidonghua.scenarios.groups.ScenarioGroupSaveResult
import com.xm.zidonghua.scenarios.groups.ScenarioGroupUiState
import com.xm.zidonghua.scenarios.list.adapter.ScenarioAdapter
import com.xm.zidonghua.scenarios.list.copy.ScenarioCopyDialog
import com.xm.zidonghua.scenarios.export.exportScenes
import com.xm.zidonghua.scenarios.list.copy.ScenarioCopyDialog.Companion.FRAGMENT_TAG_COPY_DIALOG
import com.xm.zidonghua.scenarios.list.model.ScenarioListUiState
import com.xm.zidonghua.scenarios.list.sort.ScenarioSortConfig
import com.xm.zidonghua.scenarios.list.sort.labelRes
import com.xm.zidonghua.scenarios.list.sort.showScenarioSortMenu
import com.xm.zidonghua.settings.SettingsActivity

import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.radiobutton.MaterialRadioButton
import com.google.android.material.shape.MaterialShapeDrawable
import com.google.android.material.color.MaterialColors
import dagger.hilt.android.AndroidEntryPoint

import kotlinx.coroutines.launch

/**
 * Fragment displaying the list of click scenario and the creation dialog.
 * If the list is empty, it will hide the list and displays the empty list view.
 */
@AndroidEntryPoint
class ScenarioListFragment : Fragment() {

    interface Listener {
        fun configureScenario(item: ScenarioListUiState.Item.ScenarioItem)
    }

    /** ViewModel providing the scenarios data to the UI. */
    private val scenarioListViewModel: ScenarioListViewModel by viewModels()

    /** ViewBinding containing the views for this fragment. */
    private lateinit var viewBinding: FragmentScenariosBinding
    /** Adapter displaying the click scenarios as a list. */
    private lateinit var scenariosAdapter: ScenarioAdapter
    /** Search menu item and its action view. */
    private lateinit var searchMenuItem: MenuItem
    private lateinit var searchView: SearchView

    private val searchBackCallback = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = clearSearch()
    }
    /** Ignore callback loops while syncing the SearchView from state updates. */
    private var syncingSearchView = false
    /** Last known state for scenario groups. */
    private var currentGroupUiState = ScenarioGroupUiState()

    /** The current dialog being displayed. Null if not displayed. */
    private var dialog: AlertDialog? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        viewBinding = FragmentScenariosBinding.inflate(inflater, container, false)
        return viewBinding.root
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        scenariosAdapter = ScenarioAdapter(
            configureScenarioListener = { (requireActivity() as? Listener)?.configureScenario(it) },
            groupActionListener = ::onScenarioLongClicked,
            deleteScenarioListener = ::onDeleteClicked,
            copyClickedListener = ::showCopyScenarioDialog,
            runResultListener = { item ->
                viewLifecycleOwner.lifecycleScope.launch {
                    val context = context ?: return@launch
                    val (run,rules) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        com.xm.zidonghua.core.processing.domain.RecentRunStore(context).get(item.scenarioId) to scenarioListViewModel.runResultRules(item.scenarioId)
                    }
                    if (!isAdded) return@launch
                    context.showRecentRunResult(run,rules,onClear = {
                        viewLifecycleOwner.lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                            com.xm.zidonghua.core.processing.domain.RecentRunStore(context).remove(item.scenarioId)
                        }
                    }) { ruleId,actionId ->
                        com.xm.zidonghua.feature.smart.config.ui.common.RunResultNavigation.request(item.scenarioId,ruleId,actionId)
                        (requireActivity() as? Listener)?.configureScenario(item)
                    }
                }
            },
            exportClickedListener = { item -> exportScenes(listOf(item.scenarioId)) },
        )
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        viewBinding.apply {
            list.setHasFixedSize(true)
            list.itemAnimator = null
            list.adapter = scenariosAdapter

            emptyCreateButton.setOnClickListener { onCreateClicked() }
            add.setOnClickListener { onCreateClicked() }

            appBarLayout.statusBarForeground = MaterialShapeDrawable.createWithElevationOverlay(context)

            topAppBar.setOnMenuItemClickListener { onMenuItemSelected(it) }
            currentGroupTitle.setOnClickListener { showGroupSwitcherDialog() }
            val groupTitleMaxWidth = currentGroupTitle.maxWidth
            topAppBar.addOnLayoutChangeListener { toolbar, _, _, _, _, _, _, _, _ ->
                val actionsWidth = topAppBar.children.filterIsInstance<ActionMenuView>().firstOrNull()?.width ?: 0
                val available = (toolbar.width - toolbar.paddingLeft - toolbar.paddingRight -
                    topAppBar.contentInsetStart - topAppBar.contentInsetEnd - actionsWidth).coerceAtLeast(0)
                val titleWidth = minOf(groupTitleMaxWidth, available)
                if (titleWidth > 0 && currentGroupTitle.maxWidth != titleWidth) currentGroupTitle.maxWidth = titleWidth
            }
            requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, searchBackCallback)
            initSearchMenu()

            root.applySafeDrawingInsets(includeIme = true)

        }

        lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { scenarioListViewModel.uiState.collect(::updateUiState) }
                launch { scenarioListViewModel.sortConfig.collect(::updateSortButton) }
                launch { scenarioListViewModel.groupUiState.collect(::updateGroupContext) }
            }
        }
    }

    private fun initSearchMenu() {
        searchMenuItem = viewBinding.topAppBar.menu.findItem(R.id.action_search)
        searchView = searchMenuItem.actionView as SearchView

        searchView.apply {
            setIconifiedByDefault(false)
            queryHint = getString(R.string.menu_item_title_search)
            findViewById<android.widget.TextView>(androidx.appcompat.R.id.search_src_text).apply {
                setTextAppearance(com.xm.zidonghua.core.ui.R.style.AppTheme_Type_BodyLarge)
                gravity = Gravity.CENTER_VERTICAL
                includeFontPadding = false
                setPaddingRelative(paddingStart, 0, paddingEnd, 0)
                layoutParams = layoutParams.apply { height = ViewGroup.LayoutParams.MATCH_PARENT }
            }
            setOnQueryTextListener(object : SearchView.OnQueryTextListener {
                override fun onQueryTextSubmit(query: String?): Boolean = false

                override fun onQueryTextChange(newText: String?): Boolean {
                    if (syncingSearchView) return true

                    scenarioListViewModel.updateSearchQuery(newText.orEmpty())
                    return true
                }
            })
        }

        searchMenuItem.setOnActionExpandListener(object : MenuItem.OnActionExpandListener {
            override fun onMenuItemActionExpand(item: MenuItem): Boolean {
                viewBinding.toolbarTitleContainer.visibility = View.GONE
                searchBackCallback.isEnabled = true
                scenarioListViewModel.openSearch()
                return true
            }

            override fun onMenuItemActionCollapse(item: MenuItem): Boolean {
                searchView.clearFocus()
                viewBinding.toolbarTitleContainer.visibility = View.VISIBLE
                searchBackCallback.isEnabled = false
                scenarioListViewModel.closeSearch()
                return true
            }
        })
    }

    private fun showScenarioSort() {
        viewBinding.topAppBar.findViewById<View>(R.id.action_sort)?.showScenarioSortMenu(
            scenarioListViewModel.sortConfig.value.type,
            scenarioListViewModel::applyScenarioSort,
        )
    }

    private fun onMenuItemSelected(item: MenuItem): Boolean =
        when (item.itemId) {
            R.id.action_sort -> {
                showScenarioSort()
                true
            }

            R.id.action_search -> {
                if (!item.isActionViewExpanded) item.expandActionView()
                true
            }

            R.id.action_settings -> {
                startSettingsActivity()
                true
            }

            else -> false
        }

    private fun updateUiState(uiState: ScenarioListUiState?) {
        uiState ?: return

        updateMenu(uiState.menuUiState)
        viewBinding.topAppBar.menu.findItem(R.id.action_sort).apply {
            isVisible = uiState.hasAnyScenario
            isEnabled = !uiState.showLoadingState
        }
        syncSearchUi(uiState)
        updateScenarioList(uiState)
    }

    private fun updateMenu(menuState: ScenarioListUiState.Menu) {
        viewBinding.topAppBar.menu.apply {
            findItem(R.id.action_search)?.bind(menuState.searchItemState)
            findItem(R.id.action_settings)?.bind(menuState.settingsItemState)
        }
    }

    private fun syncSearchUi(uiState: ScenarioListUiState) {
        if (!uiState.menuUiState.searchItemState.visible) {
            if (searchMenuItem.isActionViewExpanded) searchMenuItem.collapseActionView()
            else if (uiState.isSearchActive) scenarioListViewModel.closeSearch()
            return
        }

        // List filtering runs asynchronously. Never apply its older input to the current search field.
        val input = scenarioListViewModel.currentSearchInput
        val shouldExpand = input.isActive
        when {
            shouldExpand && !searchMenuItem.isActionViewExpanded -> searchMenuItem.expandActionView()
            !shouldExpand && searchMenuItem.isActionViewExpanded -> searchMenuItem.collapseActionView()
        }


        val currentQuery = searchView.query?.toString().orEmpty()
        if (currentQuery == input.query) return

        syncingSearchView = true
        searchView.setQuery(input.query, false)
        syncingSearchView = false
    }

    private fun updateSortButton(config: ScenarioSortConfig) {
        val active = config != ScenarioSortConfig.DEFAULT
        viewBinding.topAppBar.menu.findItem(R.id.action_sort).apply {
            title = getString(R.string.scenario_sort_current, getString(config.type.labelRes))
            icon?.mutate()?.setTint(MaterialColors.getColor(viewBinding.topAppBar,
                if (active) androidx.appcompat.R.attr.colorPrimary
                else com.google.android.material.R.attr.colorOnSurfaceVariant))
        }
    }

    private fun updateGroupContext(groupUiState: ScenarioGroupUiState) {
        currentGroupUiState = groupUiState
        viewBinding.currentGroupTitle.apply {
            visibility = if (groupUiState.visible) View.VISIBLE else View.GONE
            text = context.getGroupFilterLabel(groupUiState.selectedFilter)
        }
    }

    /**
     * Observer upon the list of click scenarios.
     * Will update the list/empty view according to the current click scenarios.
     */
    private fun updateScenarioList(uiState: ScenarioListUiState) {
        when {
            uiState.showLoadingState -> {
                viewBinding.loading.visibility = View.VISIBLE
                viewBinding.list.visibility = View.GONE
                viewBinding.add.visibility = View.GONE
                viewBinding.layoutEmpty.visibility = View.GONE
            }

            uiState.showSearchIdleState -> {
                viewBinding.loading.visibility = View.GONE
                viewBinding.list.visibility = View.GONE
                viewBinding.add.visibility = View.GONE
                viewBinding.layoutEmpty.visibility = View.GONE
            }

            uiState.showRegularEmptyState -> {
                viewBinding.loading.visibility = View.GONE
                showCreateEmptyState(
                    title = R.string.message_empty_scenario_list,
                )
            }

            uiState.showSearchEmptyState -> {
                viewBinding.loading.visibility = View.GONE
                showActionEmptyState(
                    title = R.string.message_empty_search_scenario_list,
                    buttonText = R.string.button_text_clear_search,
                    buttonClickListener = ::clearSearch,
                )
            }

            uiState.showGroupEmptyState -> {
                viewBinding.loading.visibility = View.GONE
                showCreateEmptyState(
                    title = R.string.message_empty_group_scenario_list,
                )
            }

            uiState.showFilteredEmptyState -> {
                viewBinding.loading.visibility = View.GONE
                showActionEmptyState(
                    title = R.string.message_empty_filtered_scenario_list,
                    buttonText = R.string.button_text_clear_filters,
                    buttonClickListener = { scenarioListViewModel.selectGroupFilter(com.xm.zidonghua.scenarios.groups.ScenarioGroupFilter.Group(getString(R.string.default_group_name))) },
                )
            }

            else -> {
                viewBinding.loading.visibility = View.GONE
                viewBinding.list.visibility = View.VISIBLE
                viewBinding.add.visibility = View.VISIBLE
                viewBinding.layoutEmpty.visibility = View.GONE
            }
        }

        scenariosAdapter.submitList(uiState.listContent)
    }

    private fun showCreateEmptyState(
        @StringRes title: Int,
    ) {
        viewBinding.list.visibility = View.GONE
        viewBinding.add.visibility = View.VISIBLE
        viewBinding.layoutEmpty.visibility = View.VISIBLE
        viewBinding.emptyTextTitle.setText(title)
        viewBinding.emptyCreateButton.visibility = View.GONE
    }

    private fun showActionEmptyState(
        @StringRes title: Int,
        @StringRes buttonText: Int,
        buttonClickListener: () -> Unit,
    ) {
        viewBinding.list.visibility = View.GONE
        viewBinding.add.visibility = View.GONE
        viewBinding.layoutEmpty.visibility = View.VISIBLE
        viewBinding.emptyTextTitle.setText(title)
        viewBinding.emptyCreateButton.visibility = View.VISIBLE
        viewBinding.emptyCreateButton.setText(buttonText)
        viewBinding.emptyCreateButton.setOnClickListener { buttonClickListener() }
    }

    private fun clearSearch() {
        if (searchMenuItem.isActionViewExpanded) searchMenuItem.collapseActionView()
        else scenarioListViewModel.closeSearch()
    }

    /**
     * Show an AlertDialog from this fragment.
     * This method will ensure that only one dialog is shown at the same time.
     *
     * @param newDialog the new dialog to be shown.
     */
    private fun showDialog(newDialog: AlertDialog) {
        dialog?.let {
            Log.w(TAG, "Requesting show dialog while another one is one screen.")
            it.dismiss()
        }

        dialog = newDialog
        newDialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        newDialog.setOnDismissListener { dialog = null }
        newDialog.show()
    }

    /**
     * Called when the user clicks on the add scenario button.
     * Create and show the [dialog]. Upon Ok press, creates the scenario.
     */
    private fun onCreateClicked() {
        ScenarioCreationDialog.newInstance(
            (currentGroupUiState.selectedFilter as? ScenarioGroupFilter.Group)?.name,
        )
            .show(requireActivity().supportFragmentManager, ScenarioCreationDialog.FRAGMENT_TAG)
    }

    /**
     * Called when the user clicks on the delete button of a scenario.
     * Create and show the [dialog]. Upon Ok press, delete the scenario.
     *
     * @param item the scenario to delete.
     */
    private fun onDeleteClicked(item: ScenarioListUiState.Item.ScenarioItem) {
        showDialog(MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.dialog_title_delete_scenario)
            .setMessage(resources.getString(R.string.message_delete_scenario, item.displayName))
            .setPositiveButton(R.string.product_delete) { _: DialogInterface, _: Int ->
                val appContext = requireContext().applicationContext
                lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                    com.xm.zidonghua.core.processing.domain.RecentRunStore(appContext).remove(item.scenarioId)
                }
                scenarioListViewModel.deleteScenario(item)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .create())
    }

    private fun onScenarioLongClicked(item: ScenarioListUiState.Item.ScenarioItem) {
        ScenarioCreationDialog.newEditInstance(
            scenarioId = item.scenarioId,
            initialName = item.displayName,
            initialGroupName = item.groupName,
        ).show(requireActivity().supportFragmentManager, ScenarioCreationDialog.FRAGMENT_TAG)
    }

    private fun showCopyScenarioDialog(scenarioItem: ScenarioListUiState.Item.ScenarioItem.Valid) {
        ScenarioCopyDialog
            .newInstance(
                scenarioId = scenarioItem.scenarioId,
                defaultName = scenarioItem.displayName,
            )
            .show(requireActivity().supportFragmentManager, FRAGMENT_TAG_COPY_DIALOG)
    }

    private fun startSettingsActivity() {
        requireContext().startActivity(Intent(context, SettingsActivity::class.java))
    }

    private fun showGroupSwitcherDialog() {
        val entries = buildGroupFilterEntries(currentGroupUiState)
        val selectedGroupName = (currentGroupUiState.selectedFilter as? ScenarioGroupFilter.Group)?.name
            ?.takeUnless { it == getString(R.string.default_group_name) }
        val dialogBinding = DialogManageGroupsBinding.inflate(layoutInflater)
        listOf(dialogBinding.buttonNew, dialogBinding.buttonRename, dialogBinding.buttonDelete, dialogBinding.buttonCancel)
            .forEach { TooltipCompat.setTooltipText(it, it.contentDescription) }
        val buttonToEntry = linkedMapOf<Int, GroupFilterEntry>()

        entries.forEach { entry ->
            val radioButton = (layoutInflater.inflate(
                R.layout.item_group_option, dialogBinding.groupOptions, false,
            ) as MaterialRadioButton).apply {
                id = View.generateViewId()
                text = entry.label
            }
            buttonToEntry[radioButton.id] = entry
            dialogBinding.groupOptions.addView(radioButton)

            if (entry.filter == currentGroupUiState.selectedFilter) {
                dialogBinding.groupOptions.check(radioButton.id)
            }
        }

        val groupDialog = MaterialAlertDialogBuilder(requireContext())
            .setView(dialogBinding.root)
            .create()

        dialogBinding.groupOptions.setOnCheckedChangeListener { _, checkedId ->
            val selectedEntry = buttonToEntry[checkedId] ?: return@setOnCheckedChangeListener
            groupDialog.dismiss()
            scenarioListViewModel.selectGroupFilter(selectedEntry.filter)
        }

        dialogBinding.buttonNew.setOnClickListener {
            groupDialog.dismiss()
            showGroupNameDialog(
                title = R.string.dialog_title_create_group,
                onConfirm = { groupName ->
                    val result = scenarioListViewModel.createGroup(groupName)
                    if (result == ScenarioGroupSaveResult.SUCCESS) {
                        scenarioListViewModel.selectGroupFilter(
                            ScenarioGroupFilter.Group(groupName.normalizeGroupName()),
                        )
                    }
                    result
                },
            )
        }
        dialogBinding.buttonRename.setOnClickListener {
            val groupName = selectedGroupName ?: return@setOnClickListener
            groupDialog.dismiss()
            showGroupNameDialog(
                title = R.string.dialog_title_rename_group,
                initialValue = groupName,
                onConfirm = { newName -> scenarioListViewModel.renameGroup(groupName, newName) },
            )
        }
        dialogBinding.buttonRename.isEnabled = selectedGroupName != null
        dialogBinding.buttonDelete.setOnClickListener {
            val groupName = selectedGroupName ?: return@setOnClickListener
            groupDialog.dismiss()
            showDeleteGroupDialog(groupName)
        }
        dialogBinding.buttonDelete.isEnabled = selectedGroupName != null
        dialogBinding.buttonCancel.setOnClickListener { groupDialog.dismiss() }

        showDialog(groupDialog)
    }

    private fun buildGroupFilterEntries(groupUiState: ScenarioGroupUiState): List<GroupFilterEntry> =
        buildList {
            groupUiState.groups.forEach { groupName ->
                add(GroupFilterEntry(groupName, ScenarioGroupFilter.Group(groupName)))
            }
        }

    private fun showDeleteGroupDialog(groupName: String) {
        val fallbackGroupName = currentGroupUiState.groups.firstOrNull { it != groupName }
            ?: getString(R.string.default_group_name)
        showDialog(
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.dialog_title_delete_group)
                .setMessage(getString(R.string.message_delete_group, groupName, fallbackGroupName))
                .setPositiveButton(R.string.product_delete) { _: DialogInterface, _: Int ->
                    scenarioListViewModel.deleteGroup(groupName)
                }
                .setNegativeButton(android.R.string.cancel, null)
                .create(),
        )
    }

    private fun showGroupNameDialog(
        @StringRes title: Int,
        initialValue: String = "",
        onConfirm: suspend (String) -> ScenarioGroupSaveResult,
    ) {
        val dialogBinding = DialogGroupNameBinding.inflate(layoutInflater).apply {
            groupNameLayout.setRequiredField(true)
            inputGroupName.setText(initialValue)
            inputGroupName.setSelection(inputGroupName.text?.length ?: 0)
            fun validateName() {
                groupNameLayout.validationError = getString(com.xm.zidonghua.core.ui.R.string.input_field_error_required)
                    .takeIf { inputGroupName.text.isNullOrBlank() }
            }
            validateName()
            inputGroupName.doAfterTextChanged { validateName() }
        }

        val newDialog = MaterialAlertDialogBuilder(requireContext())
            .setTitle(title)
            .setView(dialogBinding.root)
            .setPositiveButton(R.string.product_ui_save, null)
            .setNegativeButton(android.R.string.cancel, null)
            .create()

        newDialog.setOnShowListener {
            newDialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                dialogBinding.groupNameLayout.validationError = null
                viewLifecycleOwner.lifecycleScope.launch {
                    val result = onConfirm(dialogBinding.inputGroupName.text?.toString().orEmpty())
                    if (result == ScenarioGroupSaveResult.SUCCESS) {
                        newDialog.dismiss()
                    } else {
                        dialogBinding.groupNameLayout.validationError = getString(result.toErrorMessageRes())
                    }
                }
            }
        }

        showDialog(newDialog)
    }

}

private fun MenuItem.bind(state: ScenarioListUiState.Menu.Item) {
    isVisible = state.visible
    isEnabled = state.enabled
    icon = icon?.mutate()?.apply {
        alpha = state.iconAlpha
    }
}

private fun ScenarioGroupSaveResult.toErrorMessageRes(): Int =
    when (this) {
        ScenarioGroupSaveResult.SUCCESS -> android.R.string.ok
        ScenarioGroupSaveResult.EMPTY_NAME -> R.string.message_group_name_empty
        ScenarioGroupSaveResult.DUPLICATE_NAME -> R.string.message_group_name_duplicate
        ScenarioGroupSaveResult.TOO_LONG -> R.string.message_group_name_too_long
    }

private fun android.content.Context.getGroupFilterLabel(filter: ScenarioGroupFilter): String =
    when (filter) {
        ScenarioGroupFilter.All -> getString(R.string.default_group_name)
        ScenarioGroupFilter.Ungrouped -> getString(R.string.default_group_name)
        is ScenarioGroupFilter.Group -> filter.name
    }

private fun String.normalizeGroupName(): String =
    trim().replace("\\s+".toRegex(), " ")

private data class GroupFilterEntry(
    val label: String,
    val filter: ScenarioGroupFilter,
)

/** Tag for logs. */
private const val TAG = "ScenarioListFragment"
