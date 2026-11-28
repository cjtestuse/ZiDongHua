package com.xm.zidonghua.feature.smart.config.ui.action.brief

import android.view.View
import android.content.res.ColorStateList
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.xm.zidonghua.core.common.overlays.base.BaseOverlay
import com.xm.zidonghua.core.domain.model.action.Action
import com.xm.zidonghua.core.domain.timing.TimingPlace
import com.xm.zidonghua.core.domain.timing.TimingLevel
import com.google.android.material.color.MaterialColors
import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.feature.smart.config.databinding.IncludeActionTimingHintBinding
import com.xm.zidonghua.feature.smart.config.domain.EditionRepository
import com.xm.zidonghua.feature.smart.config.ui.recording.RecordingEntryPoint
import dagger.hilt.EntryPoints
import kotlinx.coroutines.launch

/** All pages observe one complete draft report; render never scans an action list on the UI thread. */
internal class ActionTimingHint(
    private val binding: IncludeActionTimingHintBinding,
    private val overlay: BaseOverlay,
    private val interact: (() -> Unit) -> Unit,
    private val sceneMode: Boolean = false,
    private val edition: EditionRepository = EntryPoints.get(binding.root.context.applicationContext,
        RecordingEntryPoint::class.java).editionRepository(),
    private val onLocate: ((TimingPlace) -> Boolean)? = null,
    lifecycleOwner: androidx.lifecycle.LifecycleOwner = overlay,
) {
    init {
        edition.timingWorkspace.decisionStore(binding.root.context)
        val openReview = View.OnClickListener { interact {
            overlay.overlayManager.navigateTo(overlay.context, TimingReviewDialog(edition, onLocate), hideCurrent = true)
        } }
        binding.timingViewAll.setOnClickListener(openReview)
        binding.timingNotice.setOnClickListener(openReview)
        lifecycleOwner.lifecycleScope.launch {
            lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                edition.timingWorkspace.result.collect { result ->
                    val rule = edition.editionState.getEditedEvent()?.id
                    val pending = result?.pending.orEmpty().filter { sceneMode ||
                        (it.target.calls.firstOrNull()?.ruleId ?: it.target.ruleId) == rule }
                    binding.root.visibility = if (pending.isEmpty()) View.GONE else View.VISIBLE
                    binding.timingGapTitle.text = if (pending.isEmpty()) "" else binding.root.context.getString(
                        if (sceneMode) R.string.timing_review_count else R.string.timing_review_rule_count, pending.size)
                    if (pending.isNotEmpty()) {
                        val configurationError = pending.any { it.level == TimingLevel.CONFIGURATION }
                        val foreground = MaterialColors.getColor(binding.root, if (configurationError)
                            com.google.android.material.R.attr.colorOnErrorContainer else com.xm.zidonghua.core.ui.R.attr.colorOnWarningContainer)
                        val background = MaterialColors.getColor(binding.root, if (configurationError)
                            com.google.android.material.R.attr.colorErrorContainer else com.xm.zidonghua.core.ui.R.attr.colorWarningContainer)
                        binding.timingNotice.setCardBackgroundColor(background)
                        binding.timingGapTitle.setTextColor(foreground)
                        binding.timingWarning.imageTintList = ColorStateList.valueOf(foreground)
                        binding.timingViewAll.setTextColor(foreground)
                    }
                }
            }
        }
    }
    @Suppress("UNUSED_PARAMETER")
    fun render(actions: List<Action> = emptyList()) = edition.timingWorkspace.refresh()
}
