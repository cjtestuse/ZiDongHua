package com.xm.zidonghua.feature.smart.config.ui.common

import android.view.View
import android.view.ViewTreeObserver
import androidx.core.view.isVisible
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.xm.zidonghua.core.common.overlays.manager.OverlayManager.Companion.showAsOverlay
import com.xm.zidonghua.core.ui.databinding.IncludeDialogNavigationTopBarBinding
import com.xm.zidonghua.core.ui.validation.configurationIssues
import com.xm.zidonghua.feature.smart.config.R

internal class DraftCompletionGuide(private val binding: IncludeDialogNavigationTopBarBinding) {
    private var host: View? = null
    private val refreshCallback: () -> Unit = { refresh() }
    private var observing: ViewTreeObserver? = null
    private val changed = ViewTreeObserver.OnGlobalLayoutListener { refresh() }
    fun install() {
        if (binding.root.getTag(com.xm.zidonghua.core.ui.R.id.configuration_completion_refresh) != null) return
        binding.root.setTag(com.xm.zidonghua.core.ui.R.id.configuration_completion_refresh, refreshCallback)
        binding.completionGuide.setOnClickListener {
            val issues = binding.root.rootView.configurationIssues()
            val builder = MaterialAlertDialogBuilder(binding.root.context).setTitle(R.string.productivity_requirements)
            if (issues.isEmpty()) builder.setMessage(R.string.productivity_check_configuration)
                .setPositiveButton(android.R.string.ok,null)
            else builder.setItems(issues.map { it.label + " — " + it.reason }.toTypedArray()) { _, i -> issues[i].reveal() }
            builder.setNegativeButton(android.R.string.cancel,null).create().showAsOverlay()
        }
        binding.root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) { observe() }
            override fun onViewDetachedFromWindow(v: View) {
                observing?.takeIf { it.isAlive }?.removeOnGlobalLayoutListener(changed); observing = null
                if (host?.getTag(com.xm.zidonghua.core.ui.R.id.configuration_completion_refresh) === refreshCallback)
                    host?.setTag(com.xm.zidonghua.core.ui.R.id.configuration_completion_refresh, null)
                host = null
            }
        })
        host = binding.root.rootView
        host?.setTag(com.xm.zidonghua.core.ui.R.id.configuration_completion_refresh, refreshCallback)
        if (binding.root.isAttachedToWindow) observe()
    }
    private fun observe() { host = binding.root.rootView; host?.setTag(com.xm.zidonghua.core.ui.R.id.configuration_completion_refresh, refreshCallback); observing = binding.root.viewTreeObserver; observing?.addOnGlobalLayoutListener(changed); binding.root.post { refresh() } }
    fun refresh() {
        val incomplete = binding.buttonSave.isVisible && !binding.buttonSave.isEnabled
        val guide = binding.completionGuide
        if (!incomplete) { guide.isVisible = false; return }
        val issues = binding.root.rootView.configurationIssues()
        val text = if (issues.isEmpty()) binding.root.context.getString(R.string.productivity_check_configuration)
            else binding.root.context.getString(R.string.productivity_incomplete, issues.size, issues.take(2).joinToString(", ") { it.label })
        if (guide.text.toString() != text) guide.text = text
        guide.isVisible = true
    }
}
