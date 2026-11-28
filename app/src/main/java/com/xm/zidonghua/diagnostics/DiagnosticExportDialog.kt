package com.xm.zidonghua.diagnostics

import android.app.Dialog
import android.os.Bundle
import android.view.View
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.xm.zidonghua.R
import com.xm.zidonghua.feature.backup.databinding.DialogBackupBinding
import com.xm.zidonghua.feature.backup.ui.BackupDialogUiState
import com.xm.zidonghua.feature.backup.ui.renderBackupButtons
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.xm.zidonghua.feature.backup.R as BackupR

/** Same file-selection, progress and completion surface as scenario backups. */
@AndroidEntryPoint
class DiagnosticExportDialog : DialogFragment() {
    companion object { const val TAG = "DiagnosticExport" }
    private val model: DiagnosticExportViewModel by viewModels()
    private lateinit var binding: DialogBackupBinding
    private val createFile = registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) {
        model.onFileSelected(it)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { model.state.collect(::render) }
        }
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        binding = DialogBackupBinding.inflate(layoutInflater)
        binding.textFileSelection.setOnClickListener {
            if (model.beginFileSelection()) try {
                val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date())
                createFile.launch("ZiDongHua-Diagnostics-$stamp.zip")
            } catch (_: Exception) { model.fileSelectionFailed() }
        }
        return MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.diagnostics_export)
            .setView(binding.root)
            .setPositiveButton(android.R.string.ok, null)
            .setNegativeButton(android.R.string.cancel, null)
            .create().also { it.setOnShowListener { render(model.state.value) } }
    }

    private fun render(state: DiagnosticUiState) {
        val exporting = state.operation == DiagnosticExportOperation.EXPORTING
        val done = state.result == DiagnosticResult.EXPORTED
        val failed = state.result == DiagnosticResult.EXPORT_FAILED
        isCancelable = !exporting
        binding.apply {
            textFileSelection.visibility = if (exporting || done) View.GONE else View.VISIBLE
            textFileSelection.isEnabled = state.operation == DiagnosticExportOperation.IDLE
            textFileSelection.setText(BackupR.string.item_title_backup_create_select_file)
            loading.visibility = if (exporting) View.VISIBLE else View.GONE
            layoutCompatWarning.visibility = View.GONE
            iconStatus.visibility = if (exporting) View.GONE else View.VISIBLE
            iconStatus.setImageResource(when {
                done -> BackupR.drawable.img_success
                failed -> BackupR.drawable.img_error
                else -> BackupR.drawable.img_save
            })
            textStatus.visibility = View.VISIBLE
            textStatus.setText(when {
                exporting -> R.string.diagnostics_export_progress
                done -> R.string.diagnostics_exported
                failed -> R.string.diagnostics_export_failed
                else -> R.string.diagnostics_export_description
            })
        }
        (dialog as? AlertDialog)?.renderBackupButtons(BackupDialogUiState(
            binding.textFileSelection.visibility, binding.loading.visibility, binding.textStatus.visibility,
            View.GONE, binding.iconStatus.visibility, done, !done && !exporting,
        ))
    }
}
