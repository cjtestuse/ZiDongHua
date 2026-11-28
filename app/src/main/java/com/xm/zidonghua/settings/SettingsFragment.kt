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
package com.xm.zidonghua.settings

import com.xm.zidonghua.core.ui.typography.InterfaceDisplaySettings
import com.xm.zidonghua.core.ui.typography.InterfaceDisplayActivity
import com.xm.zidonghua.core.common.quality.ui.RuntimeCompatibilityDialog

import com.xm.zidonghua.feature.backup.ui.BackupDialogFragment
import com.xm.zidonghua.scenarios.export.exportScenes
import android.os.Bundle
import android.content.Intent
import android.net.Uri
import com.xm.zidonghua.core.base.extensions.sensitiveTextClip
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import com.xm.zidonghua.recording.shizuku.RecordingInputFailure
import com.xm.zidonghua.recording.shizuku.ShizukuRecordingController
import com.xm.zidonghua.recording.shizuku.ShizukuRecordingStatus
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import com.google.android.material.snackbar.Snackbar
import com.xm.zidonghua.diagnostics.DiagnosticExportViewModel
import com.xm.zidonghua.diagnostics.DiagnosticExportOperation
import com.xm.zidonghua.diagnostics.DiagnosticResult
import androidx.fragment.app.Fragment
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle

import com.xm.zidonghua.R
import com.xm.zidonghua.legal.LegalDocument
import com.xm.zidonghua.legal.LegalDocumentActivity
import com.xm.zidonghua.core.ui.bindings.fields.setChecked
import com.xm.zidonghua.core.ui.bindings.fields.setDescription
import com.xm.zidonghua.core.ui.bindings.fields.setOnClickListener
import com.xm.zidonghua.core.ui.bindings.fields.setTitle
import com.xm.zidonghua.databinding.FragmentSettingsBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder

import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.combine

@AndroidEntryPoint
class SettingsFragment : Fragment() {
    @javax.inject.Inject lateinit var recordingAccess: com.xm.zidonghua.core.settings.domain.RecordingAccess

    private val viewModel: SettingsViewModel by viewModels()
    private val diagnosticsViewModel: DiagnosticExportViewModel by viewModels()
    private var clearDiagnosticsDialog: AlertDialog? = null
    private var _viewBinding: FragmentSettingsBinding? = null
    private val viewBinding: FragmentSettingsBinding get() = checkNotNull(_viewBinding)
    private var exportDialog: AlertDialog? = null
    private var shizukuFailureDialog: AlertDialog? = null
    private var shizukuSelfTestDialog: AlertDialog? = null


    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _viewBinding = FragmentSettingsBinding.inflate(inflater, container, false)
        return viewBinding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        childFragmentManager.setFragmentResultListener(com.xm.zidonghua.scenarios.export.GroupedExportDialog.RESULT, viewLifecycleOwner) { _, result ->
            result.getLongArray(com.xm.zidonghua.scenarios.export.GroupedExportDialog.IDS)?.let { exportScenes(it.toList()) }
        }

        viewBinding.fieldInterfaceTextSize.apply {
            setTitle(getString(R.string.interface_text_title))
            setOnClickListener {
                if (!parentFragmentManager.isStateSaved &&
                    parentFragmentManager.findFragmentByTag(InterfaceTextSizeDialog.TAG) == null)
                    InterfaceTextSizeDialog().show(parentFragmentManager, InterfaceTextSizeDialog.TAG)
            }
        }
        updateInterfaceTextSizeSummary()
        updateRecordingAccess()
        viewBinding.fieldSupport.apply {
            setTitle(getString(R.string.support_entry))
            setDescription(null)
            setOnClickListener { startActivity(Intent(requireContext(), com.xm.zidonghua.support.SupportActivity::class.java)) }
        }
        parentFragmentManager.setFragmentResultListener(InterfaceTextSizeDialog.RESULT, viewLifecycleOwner) { _, _ ->
            updateInterfaceTextSizeSummary()
            (activity as? InterfaceDisplayActivity)?.refreshInterfaceTextSize()
        }

        viewBinding.fieldForceEntireScreen.apply {
            setTitle(requireContext().getString(R.string.field_force_entire_screen_title))
            setDescription(requireContext().getString(R.string.field_force_entire_screen_desc))
            setOnClickListener(viewModel::toggleForceEntireScreenCapture)
            separator.visibility = View.GONE
            root.setOnClickListener { viewModel.toggleForceEntireScreenCapture() }
        }

        viewBinding.fieldRuntimeCompatibility.apply {
            setTitle(getString(com.xm.zidonghua.core.common.quality.R.string.runtime_compatibility_title))
            setDescription(getString(R.string.runtime_compatibility_summary))
            setOnClickListener { RuntimeCompatibilityDialog.show(parentFragmentManager) }
        }

        viewBinding.fieldInputBlockWorkaround.apply {
            setTitle(requireContext().getString(R.string.field_input_block_workaround_title))
            setDescription(requireContext().getString(R.string.field_input_block_workaround_desc))
            setOnClickListener(viewModel::toggleInputBlockWorkaround)
            separator.visibility = View.GONE
            root.setOnClickListener { viewModel.toggleInputBlockWorkaround() }
        }

        viewBinding.fieldShizukuAuthorization.apply {
            setTitle(getString(R.string.field_shizuku_authorization))
            setOnClickListener(::showShizukuSetup)
        }
        viewBinding.fieldShizukuRecording.apply {
            setTitle(getString(R.string.field_shizuku_recording))
            setDescription(getString(R.string.shizuku_self_test_setting_desc))
            separator.visibility = View.GONE
            setOnClickListener {
                val controller = viewModel.shizukuRecording
                setChecked(controller.enabled.value)
                if (controller.status.value == ShizukuRecordingStatus.CHECKING) return@setOnClickListener
                controller.refresh()
                if (!controller.enabled.value && controller.status.value !in setOf(
                    ShizukuRecordingStatus.AUTHORIZED, ShizukuRecordingStatus.AVAILABLE,
                    ShizukuRecordingStatus.INPUT_UNAVAILABLE, ShizukuRecordingStatus.FAILED,
                )) {
                    setChecked(false)
                    showShizukuSetup()
                } else if (controller.enabled.value) controller.disable()
                else showShizukuSelfTest()
            }
        }

        viewBinding.fieldOcrModels.apply {
            setTitle(getString(R.string.ocr_models_title))
            setDescription(getString(R.string.ocr_models_setting_desc))
            setOnClickListener { startActivity(Intent(requireContext(), com.xm.zidonghua.settings.models.OCRModelsActivity::class.java)) }
        }

        viewBinding.fieldImportBackup.apply {
            setTitle(getString(R.string.field_import_backup_title))
            setDescription(getString(R.string.field_import_backup_desc))
            setOnClickListener { showBackupDialog(true) }
        }
        viewBinding.fieldExportBackup.apply {
            setTitle(getString(R.string.field_export_backup_title))
            setDescription(getString(R.string.field_export_backup_desc))
            setOnClickListener { showExportOptions() }
        }

        viewBinding.fieldExportDiagnostics.apply {
            setTitle(getString(R.string.diagnostics_export))
            setDescription(getString(R.string.diagnostics_export_description))
            setOnClickListener {
                val manager = parentFragmentManager
                if (!manager.isStateSaved && manager.findFragmentByTag(com.xm.zidonghua.diagnostics.DiagnosticExportDialog.TAG) == null)
                    com.xm.zidonghua.diagnostics.DiagnosticExportDialog().show(manager, com.xm.zidonghua.diagnostics.DiagnosticExportDialog.TAG)
            }
        }
        viewBinding.fieldClearDiagnostics.apply {
            setTitle(getString(R.string.diagnostics_clear))
            setDescription(getString(R.string.diagnostics_clear_description))
            setOnClickListener {
                if (clearDiagnosticsDialog?.isShowing == true) return@setOnClickListener
                clearDiagnosticsDialog = MaterialAlertDialogBuilder(requireContext())
                    .setTitle(R.string.diagnostics_clear)
                    .setMessage(R.string.diagnostics_clear_confirmation)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(R.string.diagnostics_clear_button) { _, _ -> diagnosticsViewModel.clear() }
                    .show()
            }
        }

        viewBinding.fieldUserAgreement.apply {
            setTitle(getString(R.string.legal_user_agreement))
            setOnClickListener { LegalDocumentActivity.open(requireContext(), LegalDocument.USER_AGREEMENT) }
        }
        viewBinding.fieldOpenSource.apply {
            setTitle(getString(R.string.legal_open_source))
            setOnClickListener { LegalDocumentActivity.open(requireContext(), LegalDocument.OPEN_SOURCE) }
        }
        viewBinding.fieldPrivacyPolicy.apply {
            setTitle(getString(R.string.legal_privacy_policy))
            setOnClickListener { LegalDocumentActivity.open(requireContext(), LegalDocument.PRIVACY_POLICY) }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            val binding = viewBinding
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    diagnosticsViewModel.state.collect { state ->
                        val enabled = state.operation == DiagnosticExportOperation.IDLE
                        binding.fieldExportDiagnostics.root.isEnabled = enabled
                        binding.fieldClearDiagnostics.root.isEnabled = enabled
                        binding.diagnosticsProgress.visibility = if (state.operation in setOf(DiagnosticExportOperation.EXPORTING, DiagnosticExportOperation.CLEARING)) View.VISIBLE else View.GONE
                        state.result?.let { result ->
                            val text = when (result) {
                                DiagnosticResult.EXPORTED -> R.string.diagnostics_exported
                                DiagnosticResult.CLEARED -> R.string.diagnostics_cleared
                                DiagnosticResult.EXPORT_FAILED -> R.string.diagnostics_export_failed
                                DiagnosticResult.CLEAR_FAILED -> R.string.diagnostics_clear_failed
                            }
                            Snackbar.make(binding.root, text, Snackbar.LENGTH_LONG).show()
                            diagnosticsViewModel.consumeResult(result)
                        }
                    }
                }
                launch { viewModel.isEntireScreenCaptureForced.collect(binding.fieldForceEntireScreen::setChecked) }
                launch { viewModel.isInputWorkaroundEnabled.collect(binding.fieldInputBlockWorkaround::setChecked) }
                launch { viewModel.shouldShowInputBlockWorkaround.collect(::updateInputBlockWorkaroundVisibility) }
                launch { viewModel.shouldShowEntireScreenCapture.collect(::updateForceEntireScreenVisibility) }
                launch { viewModel.shizukuRecording.enabled.collect(binding.fieldShizukuRecording::setChecked) }
                // StateFlow may conflate CHECKING and a fast failure into a single value.
                // A separate event ensures even an immediate bind error shows its dialog.
                launch { viewModel.shizukuRecording.checkFailures.collect {
                    if (com.xm.zidonghua.core.settings.domain.RecordingAccess.isEnabled(requireContext())) showShizukuFailure()
                } }
                launch { recordingAccess.enabled.collect { updateRecordingAccess() } }
                launch {
                    combine(viewModel.shizukuRecording.status, viewModel.shizukuRecording.failure, viewModel.shizukuRecording.enabled) { status, failure, enabled -> Triple(status, failure, enabled) }
                        .collect { (status, failure, enabled) ->
                        val failed = status == ShizukuRecordingStatus.INPUT_UNAVAILABLE || status == ShizukuRecordingStatus.FAILED
                        binding.textRecordingStatus.setText(when {
                            status == ShizukuRecordingStatus.CHECKING -> R.string.product_recording_checking
                            failed || (enabled && status !in setOf(ShizukuRecordingStatus.AUTHORIZED, ShizukuRecordingStatus.AVAILABLE)) -> R.string.product_recording_attention
                            enabled -> R.string.product_recording_enabled
                            else -> R.string.product_recording_standard
                        })
                        val description = getString(when {
                            failed && failure != null -> failure.descriptionRes()
                            !enabled && status in setOf(ShizukuRecordingStatus.AUTHORIZED, ShizukuRecordingStatus.AVAILABLE) -> R.string.shizuku_self_test_authorized
                            else -> status.descriptionRes()
                        })
                        binding.fieldShizukuAuthorization.setDescription(description)
                        binding.fieldShizukuRecording.setDescription(if (failed || status == ShizukuRecordingStatus.CHECKING) description else getString(R.string.shizuku_self_test_setting_desc))
                        binding.fieldShizukuRecording.toggleSwitch.isEnabled = status != ShizukuRecordingStatus.CHECKING
                        binding.fieldShizukuRecording.root.isEnabled = status != ShizukuRecordingStatus.CHECKING
                    }
                }
            }
        }
    }

    private fun updateInterfaceTextSizeSummary() {
        val sizes = InterfaceDisplaySettings(requireContext()).read()
        viewBinding.fieldInterfaceTextSize.setDescription(getString(
            R.string.interface_text_summary, getString(sizes.portrait.labelRes), getString(sizes.landscape.labelRes),
        ))
    }

    private fun updateRecordingAccess() {
        val enabled = com.xm.zidonghua.core.settings.domain.RecordingAccess.isEnabled(requireContext())
        viewBinding.sectionRecordingRecording.visibility = if (enabled) View.VISIBLE else View.GONE
    }

    override fun onDestroyView() {
        clearDiagnosticsDialog?.dismiss()
        clearDiagnosticsDialog = null
        exportDialog?.dismiss()
        exportDialog = null
        shizukuFailureDialog?.dismiss()
        shizukuFailureDialog = null
        shizukuSelfTestDialog?.dismiss()
        shizukuSelfTestDialog = null
        super.onDestroyView()
        _viewBinding = null
    }

    override fun onResume() {
        super.onResume()
        updateRecordingAccess()
        viewModel.shizukuRecording.refresh()
    }

    private fun showShizukuSetup() {
        if (!com.xm.zidonghua.core.settings.domain.RecordingAccess.isEnabled(requireContext())) return
        val controller = viewModel.shizukuRecording
        controller.refresh()
        val status = controller.status.value
        if (status == ShizukuRecordingStatus.INPUT_UNAVAILABLE || status == ShizukuRecordingStatus.FAILED) {
            showShizukuFailure()
            return
        }
        val canRequest = status == ShizukuRecordingStatus.NEED_PERMISSION
        val button = when {
            canRequest -> R.string.shizuku_request_authorization
            status == ShizukuRecordingStatus.NOT_INSTALLED -> R.string.shizuku_download_manager
            else -> R.string.shizuku_open_manager
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.field_shizuku_authorization)
            .setMessage(getString(status.descriptionRes()) + "\n\n" + getString(R.string.shizuku_setup_message))
            .setPositiveButton(button) { _, _ ->
                if (canRequest) controller.requestPermission()
                else {
                    val intent = requireContext().packageManager.getLaunchIntentForPackage(ShizukuRecordingController.MANAGER_PACKAGE)
                        ?: Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/download/"))
                    startActivity(intent)
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showShizukuFailure() {
        if (shizukuFailureDialog?.isShowing == true) return
        val controller = viewModel.shizukuRecording
        val reason = controller.failure.value ?: RecordingInputFailure.SERVICE_ERROR
        shizukuFailureDialog = MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.shizuku_enable_failed)
            .setMessage(getString(reason.descriptionRes()) + "\n\n" + getString(R.string.shizuku_failure_help))
            .setPositiveButton(R.string.shizuku_retry) { _, _ -> showShizukuSelfTest() }
            .setNeutralButton(R.string.shizuku_copy_diagnostics) { _, _ ->
                val diagnostics = recordingDiagnostics(controller)
                val clipboard = requireContext().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(sensitiveTextClip(getString(R.string.shizuku_enable_failed), diagnostics))
                Toast.makeText(requireContext(), R.string.shizuku_diagnostics_copied, Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showShizukuSelfTest() {
        if (!com.xm.zidonghua.core.settings.domain.RecordingAccess.isEnabled(requireContext())) return
        if (shizukuSelfTestDialog?.isShowing == true) return
        shizukuSelfTestDialog = MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.shizuku_self_test_title)
            .setMessage(R.string.shizuku_self_test_intro)
            .setPositiveButton(R.string.shizuku_self_test_start) { _, _ ->
                startActivity(Intent(requireContext(), RecordingSelfTestActivity::class.java))
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showExportOptions() {
        showExportDialog(MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.field_export_backup_title)
            .setItems(arrayOf(getString(R.string.field_export_all_backup_title), getString(R.string.scenario_export_select))) { _, position ->
                if (position == 0) showBackupDialog(false) else showExportSelection()
            }
            .create())
    }

    private fun showExportSelection() {
        val manager = childFragmentManager
        if (!manager.isStateSaved && manager.findFragmentByTag(com.xm.zidonghua.scenarios.export.GroupedExportDialog.TAG) == null)
            com.xm.zidonghua.scenarios.export.GroupedExportDialog().show(manager, com.xm.zidonghua.scenarios.export.GroupedExportDialog.TAG)
    }

    private fun showExportDialog(dialog: AlertDialog) {
        exportDialog?.dismiss()
        exportDialog = dialog
        dialog.setOnDismissListener { if (exportDialog === dialog) exportDialog = null }
        dialog.show()
    }

    private fun showBackupDialog(isImport: Boolean) {
        val tag = BackupDialogFragment.FRAGMENT_TAG_BACKUP_DIALOG
        if (parentFragmentManager.findFragmentByTag(tag) == null) {
            BackupDialogFragment.newInstance(
                isImport = isImport,
                exportAll = !isImport,
            ).show(parentFragmentManager, tag)
        }
    }

    private fun updateForceEntireScreenVisibility(shouldBeVisible: Boolean) {
        viewBinding.fieldForceEntireScreen.root.visibility = if (shouldBeVisible) View.VISIBLE else View.GONE
        updateRuntimeSectionVisibility()
    }

    private fun updateInputBlockWorkaroundVisibility(shouldBeVisible: Boolean) {
        viewBinding.fieldInputBlockWorkaround.root.visibility = if (shouldBeVisible) View.VISIBLE else View.GONE
        updateRuntimeSectionVisibility()
    }

    private fun updateRuntimeSectionVisibility() {
        val hasCapture = viewBinding.fieldForceEntireScreen.root.visibility == View.VISIBLE
        val hasWorkaround = viewBinding.fieldInputBlockWorkaround.root.visibility == View.VISIBLE
        // The on-demand help entry is always available, even when device workarounds are hidden.
        viewBinding.sectionRuntime.visibility = View.VISIBLE
        viewBinding.dividerForceEntireScreen.visibility = if (hasCapture) View.VISIBLE else View.GONE
        viewBinding.dividerInputBlockWorkaround.visibility = if (hasWorkaround) View.VISIBLE else View.GONE
    }

}
