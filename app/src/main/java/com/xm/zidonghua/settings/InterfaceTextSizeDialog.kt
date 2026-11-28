package com.xm.zidonghua.settings

import android.app.Dialog
import android.os.Bundle
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.view.ContextThemeWrapper
import androidx.fragment.app.DialogFragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.xm.zidonghua.R
import com.xm.zidonghua.core.ui.typography.InterfaceDisplaySettings
import com.xm.zidonghua.core.ui.typography.InterfaceTextSize
import com.xm.zidonghua.core.ui.typography.InterfaceTextSizes
import com.xm.zidonghua.core.ui.typography.withInterfaceTextSize
import com.xm.zidonghua.databinding.DialogInterfaceTextSizeBinding
import com.xm.zidonghua.databinding.IncludeInterfaceTextSizeSectionBinding

/** Choices remain a draft through rotation; only Apply writes the preference. */
class InterfaceTextSizeDialog : DialogFragment() {
    private var binding: DialogInterfaceTextSizeBinding? = null
    private var draft = InterfaceTextSizes()
    private var rendering = false

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val saved = InterfaceDisplaySettings(requireContext()).read()
        draft = InterfaceTextSizes(
            InterfaceTextSize.fromStored(savedInstanceState?.getString(PORTRAIT), saved.portrait),
            InterfaceTextSize.fromStored(savedInstanceState?.getString(LANDSCAPE), saved.landscape),
        )
        val content = DialogInterfaceTextSizeBinding.inflate(layoutInflater).also { binding = it }
        content.portrait.textOrientation.setText(R.string.interface_text_portrait)
        content.landscape.textOrientation.setText(R.string.interface_text_landscape)
        content.portrait.choices.setOnCheckedChangeListener { _, checked ->
            if (!rendering) { draft = draft.copy(portrait = sizeForId(checked)); render() }
        }
        content.landscape.choices.setOnCheckedChangeListener { _, checked ->
            if (!rendering) { draft = draft.copy(landscape = sizeForId(checked)); render() }
        }
        render()
        return MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.interface_text_title)
            .setView(content.root)
            .setNegativeButton(android.R.string.cancel, null)
            .setNeutralButton(R.string.interface_text_restore, null)
            .setPositiveButton(R.string.interface_text_apply) { _, _ ->
                InterfaceDisplaySettings(requireContext()).write(draft)
                parentFragmentManager.setFragmentResult(RESULT, Bundle.EMPTY)
            }.create()
    }

    override fun onStart() {
        super.onStart()
        (dialog as AlertDialog).getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
            draft = InterfaceTextSizes()
            render()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString(PORTRAIT, draft.portrait.name)
        outState.putString(LANDSCAPE, draft.landscape.name)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroyView() {
        binding = null
        super.onDestroyView()
    }

    private fun render() {
        val content = binding ?: return
        rendering = true
        try {
            renderSection(content.portrait, draft.portrait, android.content.res.Configuration.ORIENTATION_PORTRAIT)
            renderSection(content.landscape, draft.landscape, android.content.res.Configuration.ORIENTATION_LANDSCAPE)
        } finally { rendering = false }
    }

    private fun renderSection(section: IncludeInterfaceTextSizeSectionBinding, size: InterfaceTextSize, orientation: Int) {
        section.choices.check(when (size) {
            InterfaceTextSize.SMALL -> R.id.size_small
            InterfaceTextSize.STANDARD -> R.id.size_standard
            InterfaceTextSize.LARGE -> R.id.size_large
        })
        val context = ContextThemeWrapper(requireContext().withInterfaceTextSize(orientation, draft), R.style.AppTheme)
        section.preview.removeAllViews()
        layoutInflater.cloneInContext(context).inflate(R.layout.include_interface_text_preview, section.preview, true)
    }

    private fun sizeForId(id: Int): InterfaceTextSize = when (id) {
        R.id.size_small -> InterfaceTextSize.SMALL
        R.id.size_large -> InterfaceTextSize.LARGE
        else -> InterfaceTextSize.STANDARD
    }

    companion object {
        const val TAG = "interface_text_size"
        const val RESULT = "interface_text_size_applied"
        private const val PORTRAIT = "draft_portrait"
        private const val LANDSCAPE = "draft_landscape"
    }
}

internal val InterfaceTextSize.labelRes: Int get() = when (this) {
    InterfaceTextSize.SMALL -> R.string.interface_text_small
    InterfaceTextSize.STANDARD -> R.string.interface_text_standard
    InterfaceTextSize.LARGE -> R.string.interface_text_large
}
