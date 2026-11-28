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
package com.xm.zidonghua.feature.smart.config.ui.scenario

import com.xm.zidonghua.core.ui.bindings.dialogs.setActionLabel

import com.xm.zidonghua.core.ui.bindings.dialogs.setContextTitle
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import com.xm.zidonghua.core.ui.utils.EditorInteractionLock
import com.xm.zidonghua.core.base.diagnostics.DiagnosticEvent
import com.xm.zidonghua.core.base.diagnostics.DiagnosticLog
import kotlinx.coroutines.CancellationException

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle

import com.xm.zidonghua.core.ui.bindings.dialogs.DialogNavigationButton
import com.xm.zidonghua.core.ui.bindings.dialogs.setButtonEnabledState
import com.xm.zidonghua.core.common.overlays.base.viewModels
import com.xm.zidonghua.core.common.overlays.dialog.implementation.navbar.NavBarDialog
import com.xm.zidonghua.core.common.overlays.dialog.implementation.navbar.NavBarDialogContent
import com.xm.zidonghua.core.ui.bindings.dialogs.setButtonVisibility
import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.feature.smart.config.di.ScenarioConfigViewModelsEntryPoint
import com.xm.zidonghua.feature.smart.config.ui.common.dialogs.showCloseWithoutSavingDialog
import com.xm.zidonghua.feature.smart.config.ui.scenario.config.ScenarioConfigContent
import com.xm.zidonghua.feature.smart.config.ui.scenario.rules.RuleListContent

import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.navigation.NavigationBarView

import kotlinx.coroutines.launch

class ScenarioDialog(
    private val onConfigSaved: suspend () -> Boolean,
    private val onConfigDiscarded: () -> Unit,
) : NavBarDialog(R.style.ScenarioConfigTheme) {
    private var draftStatus: com.google.android.material.textview.MaterialTextView? = null
    private var saving = false
    private var canSave = false
    private var contentView: ViewGroup? = null
    private val interactionLock = EditorInteractionLock()

    /** The view model for this dialog. */
    private val viewModel: ScenarioDialogViewModel by viewModels(
        entryPoint = ScenarioConfigViewModelsEntryPoint::class.java,
        creator = { scenarioDialogViewModel() },
    )

    override fun onCreateView(): ViewGroup {
        return super.onCreateView().also {
            contentView = it
            val parent = topBarBinding.root.parent as android.widget.LinearLayout
            draftStatus = com.google.android.material.textview.MaterialTextView(context).apply {
                setText(R.string.config_unsaved)
                setTextAppearance(R.style.AppTheme_Type_LabelSmall)
                val spacing = (16 * context.resources.displayMetrics.density).toInt()
                setPadding(spacing, 0, spacing, (4 * context.resources.displayMetrics.density).toInt())
                visibility = if (viewModel.hasUnsavedModifications()) View.VISIBLE else View.GONE
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            }
            parent.addView(draftStatus, parent.indexOfChild(topBarBinding.root) + 1,
                android.widget.LinearLayout.LayoutParams(-1, -2))
            topBarBinding.buttonSave.setActionLabel(R.string.product_ui_save)
            topBarBinding.setButtonVisibility(DialogNavigationButton.SAVE, View.VISIBLE)
            topBarBinding.setContextTitle(R.string.dialog_title_scenario_config, viewModel.initialScenarioName)
        }
    }

    override fun inflateMenu(navBarView: NavigationBarView) {
        navBarView.inflateMenu(R.menu.menu_scenario_config)
        if (context.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE) {
            navBarView.menu.findItem(R.id.page_config).apply {
                contentDescription = title
                setTitle(R.string.compact_settings_label)
            }
        }
    }

    override fun onCreateContent(navItemId: Int): NavBarDialogContent = when (navItemId) {
        R.id.page_rules -> RuleListContent(context.applicationContext)
        R.id.page_config -> ScenarioConfigContent(context.applicationContext)
        else -> throw IllegalArgumentException("Unknown menu id $navItemId")
    }

    override fun onDialogCreated(dialog: BottomSheetDialog) {
        super.onDialogCreated(dialog)

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.CREATED) {
                launch { viewModel.isEditingScenario.collect(::onScenarioEditingStateChanged) }
                launch { viewModel.scenarioName.collect { topBarBinding.setContextTitle(R.string.dialog_title_scenario_config, it) } }
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { viewModel.editedScenarioHasChanged.collect { draftStatus?.visibility = if (it) View.VISIBLE else View.GONE } }
                launch { viewModel.navItemsValidity.collect(::updateContentsValidity) }
                launch { viewModel.scenarioCanBeSaved.collect(::updateSaveButtonState) }
            }
        }
    }

    override fun onDialogButtonPressed(buttonType: DialogNavigationButton) {
        if (saving) return
        when (buttonType) {
            DialogNavigationButton.SAVE -> {
                if (!canSave) return
                saving = true
                contentView?.findFocus()?.clearFocus()
                interactionLock.lock(requireNotNull(contentView), navBarView)
                topBarBinding.buttonSave.setActionLabel(R.string.editor_saving)
                listActions.setSaving(true)
                lifecycleScope.launch {
                    var saved = false
                    try {
                        saved = onConfigSaved()
                        if (!saved) showSaveFailure()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        DiagnosticLog.record(DiagnosticEvent.STORAGE_FAILED, failure = failure)
                        showSaveFailure()
                    } finally {
                        saving = false
                        interactionLock.unlock()
                        topBarBinding.buttonSave.setActionLabel(R.string.product_ui_save)
                        listActions.setSaving(false)
                        updateSaveButtonState(canSave)
                    }
                    if (saved) closeSavedEditor()
                }
            }

            DialogNavigationButton.DISMISS -> {
                back()
                return
            }

            DialogNavigationButton.DELETE -> Unit
        }
    }

    override fun back() {
        if (listActions.consumeSelectionBack()) return
        if (saving) return
        if (viewModel.hasUnsavedModifications()) {
            context.showCloseWithoutSavingDialog {
                onConfigDiscarded()
                super.back()
            }
            return
        }

        onConfigDiscarded()
        super.back()
    }

    private fun updateContentsValidity(itemsValidity: Map<Int, Boolean>) {
        itemsValidity.forEach { (itemId, isValid) ->
            setMissingInputBadge(itemId, !isValid)
        }
    }

    private fun updateSaveButtonState(isEnabled: Boolean) {
        canSave = isEnabled
        topBarBinding.setButtonEnabledState(DialogNavigationButton.SAVE, isEnabled && !saving)
        listActions.saveEnabled = isEnabled && !saving
    }

    private fun closeSavedEditor() { super.back() }
    private fun showSaveFailure() { Toast.makeText(context, R.string.editor_save_failed, Toast.LENGTH_LONG).show() }

    override fun onDestroy() {
        interactionLock.unlock()
        contentView = null
        super.onDestroy()
    }

    private fun onScenarioEditingStateChanged(isEditingScenario: Boolean) {
        if (!isEditingScenario) {
            Log.e(TAG, "Closing ScenarioDialog because there is no scenario edited")
            finish()
        }
    }
}

private const val TAG = "ScenarioDialog"
