package com.xm.zidonghua.settings.models

import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.PopupMenu
import androidx.core.view.children
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.xm.zidonghua.R
import com.xm.zidonghua.core.detectionmodels.text.*
import com.xm.zidonghua.core.detectionmodels.text.domain.*
import com.xm.zidonghua.core.ui.typography.InterfaceDisplayActivity
import com.xm.zidonghua.core.ui.utils.applySafeDrawingInsets
import com.xm.zidonghua.feature.smart.config.ui.common.formatters.getDisplayNameResId
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch

@AndroidEntryPoint
class OCRModelsActivity : InterfaceDisplayActivity() {
    private val model: OCRModelsViewModel by viewModels()
    private var activeDialog: AlertDialog? = null
    private var known = emptySet<OCRModel.Recognition>()
    private lateinit var list: LinearLayout
    private lateinit var toolbar: MaterialToolbar
    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { model.selected(it) }
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_ocr_models)
        findViewById<View>(R.id.models_root).applySafeDrawingInsets(includeIme = true)
        list = findViewById(R.id.models_list)
        toolbar = findViewById(R.id.models_toolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        toolbar.setNavigationOnClickListener { finish() }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { model.models.collect { models -> known = models; renderModels(models) } }
                launch { model.state.collect(::renderState) }
            }
        }
    }
    override fun onCreateOptionsMenu(menu: android.view.Menu): Boolean {
        menu.add(0, 1, 0, R.string.ocr_models_import).apply {
            setIcon(com.xm.zidonghua.core.ui.R.drawable.ic_add)
            setShowAsAction(android.view.MenuItem.SHOW_AS_ACTION_ALWAYS)
            isEnabled = !model.state.value.busy && model.state.value.prepared == null
        }
        return true
    }
    override fun onOptionsItemSelected(item: android.view.MenuItem): Boolean {
        if (item.itemId != 1) return super.onOptionsItemSelected(item)
        if (model.mayChoose()) try { picker.launch(arrayOf("application/zip", "application/x-zip-compressed")) }
        catch (_: Exception) { Snackbar.make(list, R.string.ocr_model_error_storage, Snackbar.LENGTH_LONG).show() }
        return true
    }

    override fun onResume() { super.onResume(); model.refresh() }
    private fun title(alphabet: OCRAlphabet) = getString(alphabet.getDisplayNameResId())
    private fun renderModels(models: Set<OCRModel.Recognition>) {
        list.removeAllViews()
        models.filter { it.state is OCRModelState.Installed }
            .sortedWith(compareBy<OCRModel.Recognition> { it.alphabet != OCRAlphabet.CHINESE_SIMPLIFIED }.thenBy { title(it.alphabet) })
            .forEach { entry ->
                val installed = entry.state as OCRModelState.Installed
                val row = layoutInflater.inflate(R.layout.item_ocr_model, list, false)
                row.findViewById<TextView>(R.id.model_name).text = title(entry.alphabet)
                row.findViewById<TextView>(R.id.model_details).text =
                    getString(if (installed.imported) R.string.ocr_model_imported else R.string.ocr_model_builtin) +
                        " · " + android.text.format.Formatter.formatFileSize(this, installed.sizeBytes)
                row.findViewById<MaterialButton>(R.id.model_more).apply {
                    visibility = if (installed.imported) View.VISIBLE else View.GONE
                    isEnabled = !model.state.value.busy
                    setOnClickListener { showActions(this, entry.alphabet) }
                }
                list.addView(row)
            }
    }
    private fun showActions(anchor: View, alphabet: OCRAlphabet) {
        val restore = alphabet in setOf(OCRAlphabet.CHINESE_SIMPLIFIED, OCRAlphabet.LATIN)
        PopupMenu(this, anchor).apply {
            menu.add(if (restore) R.string.ocr_model_restore else R.string.ocr_model_delete)
            setOnMenuItemClickListener {
                activeDialog = MaterialAlertDialogBuilder(this@OCRModelsActivity)
                    .setTitle(if (restore) R.string.ocr_model_restore else R.string.ocr_model_delete)
                    .setMessage(if (restore) R.string.ocr_model_restore_body else R.string.ocr_model_delete_body)
                    .setNegativeButton(R.string.ocr_model_cancel, null)
                    .setPositiveButton(if (restore) R.string.ocr_model_restore else R.string.ocr_model_delete) { _, _ -> model.remove(alphabet) }
                    .show()
                true
            }
            show()
        }
    }
    private fun renderState(state: ModelsUiState) {
        toolbar.menu.findItem(1)?.isEnabled = !state.busy && state.prepared == null
        findViewById<View>(R.id.models_progress).visibility = if (state.busy) View.VISIBLE else View.GONE
        findViewById<TextView>(R.id.models_status).apply {
            visibility = if (state.busy) View.VISIBLE else View.GONE
            setText(if (state.validating) R.string.ocr_model_validating else R.string.ocr_model_reading)
        }
        list.children.forEach { it.findViewById<View>(R.id.model_more).isEnabled = !state.busy }
        if (state.error != null && activeDialog?.isShowing != true) {
            val message = when (state.error) {
                ModelFailure.INVALID_ARCHIVE -> R.string.ocr_model_error_archive
                ModelFailure.INCOMPATIBLE -> R.string.ocr_model_error_compatible
                ModelFailure.BUSY -> R.string.ocr_model_error_busy
                ModelFailure.REFERENCED -> R.string.ocr_model_error_referenced
                ModelFailure.STORAGE -> R.string.ocr_model_error_storage
                ModelFailure.STALE_IMPORT -> R.string.ocr_model_error_stale
            }
            activeDialog = MaterialAlertDialogBuilder(this).setTitle(R.string.ocr_model_error_title)
                .setMessage(message).setPositiveButton(android.R.string.ok) { _, _ -> model.consumed() }
                .setOnCancelListener { model.consumed() }.show()
        }
        if (state.success) {
            Snackbar.make(list, R.string.ocr_model_success, Snackbar.LENGTH_LONG).show(); model.consumed()
        }
        val prepared = state.prepared ?: return
        if (state.busy || activeDialog?.isShowing == true) return
        if (state.alphabet == null) {
            val languages = OCRAlphabet.entries
            activeDialog = MaterialAlertDialogBuilder(this).setTitle(R.string.ocr_model_language)
                .setItems(languages.map(::title).toTypedArray()) { dialog, index ->
                    dialog.dismiss(); activeDialog = null; model.chooseLanguage(languages[index])
                }.setNegativeButton(R.string.ocr_model_cancel) { _, _ -> model.discard() }
                .setOnCancelListener { model.discard() }.show()
        } else {
            val replacing = known.any { it.alphabet == state.alphabet && it.state is OCRModelState.Installed }
            activeDialog = MaterialAlertDialogBuilder(this)
                .setTitle(getString(R.string.ocr_model_import_confirm, title(state.alphabet)))
                .setMessage(getString(R.string.ocr_model_import_body, android.text.format.Formatter.formatFileSize(this, prepared.sizeBytes)) +
                    if (replacing) getString(R.string.ocr_model_replace_body) else "")
                .setNegativeButton(R.string.ocr_model_cancel) { _, _ -> model.discard() }
                .setPositiveButton(R.string.ocr_models_import) { _, _ -> model.install() }
                .setOnCancelListener { model.discard() }.show()
        }
    }
    override fun onDestroy() { activeDialog?.dismiss(); activeDialog = null; super.onDestroy() }
}
