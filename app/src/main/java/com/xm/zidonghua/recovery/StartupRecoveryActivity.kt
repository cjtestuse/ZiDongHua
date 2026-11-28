package com.xm.zidonghua.recovery

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.xm.zidonghua.R
import com.xm.zidonghua.core.ui.utils.applySafeDrawingInsets
import kotlinx.coroutines.launch

/** Separate process and ordinary system typography: damaged app data must not block this page. */
class StartupRecoveryActivity : AppCompatActivity() {
    private val model: RecoveryViewModel by viewModels()
    private var dispatched = false
    private var resetDialog: androidx.appcompat.app.AlertDialog? = null
    private var exportDialog: androidx.appcompat.app.AlertDialog? = null
    private val createFile = registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) {
        model.fileSelected(it)
        if (it != null) exportDialog?.dismiss()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_startup_recovery)
        findViewById<View>(R.id.recovery_root).applySafeDrawingInsets()
        registerRecoveryShortcut()
        findViewById<View>(R.id.recovery_export).setOnClickListener {
            showExportDialog()
        }
        findViewById<View>(R.id.recovery_retry).setOnClickListener { model.retry() }
        findViewById<View>(R.id.recovery_reset).setOnClickListener { confirmReset() }
        val fallback = StartupFailureReason.entries.firstOrNull { it.name == intent.getStringExtra(EXTRA_REASON) }
        model.initialize(intent.getBooleanExtra(EXTRA_MANUAL, false), fallback)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                model.state.collect { state ->
                    render(state)
                    if (state.goMain && !dispatched) {
                        dispatched = true
                        try {
                            startActivity(Intent(this@StartupRecoveryActivity, StartupGateActivity::class.java)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
                            // The isolated recovery launcher is a trampoline, not another recent app.
                            finishAndRemoveTask()
                        } catch (_: Exception) { dispatched = false; model.launchFailed() }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        dispatched = false
        model.reload(intent.getBooleanExtra(EXTRA_MANUAL, false),
            StartupFailureReason.entries.firstOrNull { it.name == intent.getStringExtra(EXTRA_REASON) })
    }

    private fun render(state: RecoveryUiState) {
        findViewById<View>(R.id.recovery_progress).visibility = if (state.loading || state.operation in
            setOf(RecoveryOperation.EXPORTING, RecoveryOperation.RETRYING, RecoveryOperation.RESETTING)) View.VISIBLE else View.GONE
        findViewById<View>(R.id.recovery_content).visibility = if (state.loading || state.goMain) View.GONE else View.VISIBLE
        val enabled = !state.loading && state.operation == RecoveryOperation.IDLE
        for (id in listOf(R.id.recovery_export, R.id.recovery_retry, R.id.recovery_reset)) findViewById<View>(id).isEnabled = enabled
        findViewById<TextView>(R.id.recovery_title).setText(if (state.failure == null) R.string.recovery_title else R.string.recovery_error_title)
        findViewById<TextView>(R.id.recovery_reason).setText(state.failure?.reason?.description() ?: R.string.recovery_no_failure)
        findViewById<TextView>(R.id.recovery_detail).apply {
            text = state.failure?.let { failure -> buildString {
                append(getString(R.string.recovery_error_code, failure.reason.name))
                if (failure.errorType.isNotEmpty()) append('\n').append(failure.errorType)
            } }.orEmpty()
            visibility = if (text.isEmpty()) View.GONE else View.VISIBLE
        }
        findViewById<TextView>(R.id.recovery_status).apply {
            text = state.message?.let(::getString).orEmpty()
            visibility = if (state.message == null) View.GONE else View.VISIBLE
        }
    }

    private fun confirmReset() {
        if (resetDialog?.isShowing == true || model.state.value.operation != RecoveryOperation.IDLE) return
        resetDialog = MaterialAlertDialogBuilder(this).setTitle(R.string.recovery_reset_title)
            .setMessage(R.string.recovery_reset_confirmation)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.recovery_reset_confirm) { _, _ ->
                if (model.beginReset()) try {
                    if (!getSystemService(ActivityManager::class.java).clearApplicationUserData()) model.resetFailed()
                } catch (_: Exception) { model.resetFailed() }
            }.show()
    }

    private fun showExportDialog() {
        if (exportDialog?.isShowing == true || model.state.value.operation != RecoveryOperation.IDLE) return
        // Keep the recovery entry independent of Hilt/main-process initialization.
        val binding = com.xm.zidonghua.feature.backup.databinding.DialogBackupBinding.inflate(layoutInflater)
        binding.loading.visibility = View.GONE
        binding.textStatus.visibility = View.GONE
        binding.layoutCompatWarning.visibility = View.GONE
        binding.iconStatus.setImageResource(com.xm.zidonghua.feature.backup.R.drawable.img_save)
        binding.textFileSelection.setText(com.xm.zidonghua.feature.backup.R.string.item_title_backup_create_select_file)
        binding.textFileSelection.setOnClickListener {
            if (model.beginChoosing()) try { createFile.launch("ZiDongHua-Recovery-${System.currentTimeMillis()}.zip") }
            catch (_: Exception) { model.fileSelectionFailed() }
        }
        exportDialog = MaterialAlertDialogBuilder(this).setTitle(R.string.diagnostics_export)
            .setView(binding.root).setNegativeButton(android.R.string.cancel, null).show()
    }

    private fun registerRecoveryShortcut() {
        if (Build.VERSION.SDK_INT < 25) return
        runCatching {
            getSystemService(ShortcutManager::class.java)?.addDynamicShortcuts(listOf(
                ShortcutInfo.Builder(this, "recovery").setShortLabel(getString(R.string.recovery_shortcut))
                    .setIcon(Icon.createWithResource(this, R.mipmap.ic_launcher))
                    .setIntent(Intent(this, StartupRecoveryActivity::class.java).setAction(Intent.ACTION_VIEW)
                        .putExtra(EXTRA_MANUAL, true)).build()
            ))
        }
    }

    override fun onDestroy() { resetDialog?.dismiss(); exportDialog?.dismiss(); super.onDestroy() }

    companion object {
        private const val EXTRA_MANUAL = "recovery.manual"
        private const val EXTRA_REASON = "recovery.reason"
        internal fun open(context: Context, fallback: StartupFailureReason? = null) {
            context.startActivity(Intent(context, StartupRecoveryActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra(EXTRA_MANUAL, true).apply { fallback?.let { putExtra(EXTRA_REASON, it.name) } })
        }
    }
}

private fun StartupFailureReason.description(): Int = when (this) {
    StartupFailureReason.DATA_FORMAT -> R.string.recovery_data_format
    StartupFailureReason.DATA_CORRUPT -> R.string.recovery_data_corrupt
    StartupFailureReason.STORAGE -> R.string.recovery_storage
    StartupFailureReason.CONFIGURATION -> R.string.recovery_configuration
    StartupFailureReason.NATIVE_CRASH -> R.string.recovery_native
    StartupFailureReason.ANR -> R.string.recovery_anr
    StartupFailureReason.INTERRUPTED -> R.string.recovery_interrupted
    StartupFailureReason.UNKNOWN -> R.string.recovery_unknown
}
