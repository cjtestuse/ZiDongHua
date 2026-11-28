package com.xm.zidonghua.feature.smart.config.ui.condition.screen

import android.view.View
import androidx.appcompat.widget.TooltipCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.xm.zidonghua.core.common.overlays.dialog.OverlayDialog
import com.xm.zidonghua.core.domain.model.condition.ScreenCondition
import com.xm.zidonghua.core.ui.databinding.IncludeDialogNavigationTopBarBinding
import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.feature.smart.config.ui.debug.debugExplanation
import com.xm.zidonghua.feature.smart.config.ui.common.starters.withScreenCapture
import com.xm.zidonghua.feature.smart.config.ui.recording.RecordingEntryPoint
import com.xm.zidonghua.feature.smart.debugging.ui.dialog.live.conditiontry.TryImageConditionOverlayMenu
import dagger.hilt.EntryPoints
import kotlinx.coroutines.launch

/** Tests the live editor draft without inserting it into the parent rule. */
internal fun OverlayDialog.setupConditionTest(topBar: IncludeDialogNavigationTopBarBinding) {
    val edition = EntryPoints.get(context.applicationContext, RecordingEntryPoint::class.java).editionRepository()
    var opening = false
    fun update() { topBar.buttonDebug.isEnabled = !opening && edition.editionState.getEditedCondition<ScreenCondition>()?.isComplete() == true }
    topBar.buttonDebug.apply {
        visibility = View.VISIBLE
        setIconResource(R.drawable.ic_play_arrow)
        contentDescription = context.getString(R.string.rule_test_condition)
        TooltipCompat.setTooltipText(this, contentDescription)
        setOnClickListener {
            if (opening || !isEnabled) return@setOnClickListener
            val condition = edition.editionState.getEditedCondition<ScreenCondition>() ?: return@setOnClickListener
            val scene = edition.editionState.getScenario() ?: return@setOnClickListener
            opening = true; update()
            withScreenCapture(onCancelled = { opening = false; update() }) {
                opening = false; update()
                overlayManager.navigateTo(context, TryImageConditionOverlayMenu(scene, condition,
                    explainResult = { it.debugExplanation(context) }) { threshold ->
                    edition.editionState.getEditedCondition<ScreenCondition>()?.takeIf { it.id == condition.id }?.let {
                        edition.updateEditedCondition(it.copyCondition(threshold = threshold))
                    }
                }, hideCurrent = true)
            }
        }
    }
    lifecycleScope.launch { repeatOnLifecycle(Lifecycle.State.STARTED) {
        edition.editionState.editedScreenConditionState.collect { update() }
    } }
    update()
}
