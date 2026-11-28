package com.xm.zidonghua.feature.smart.config.ui.recording

import android.view.View
import android.view.ViewGroup
import com.google.android.material.navigation.NavigationBarView
import com.xm.zidonghua.core.common.overlays.dialog.implementation.navbar.*
import com.xm.zidonghua.core.ui.bindings.dialogs.*
import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.feature.smart.config.ui.scenario.rules.RuleListContent

/** Review the current recording draft using the ordinary rule list and editors. */
class RecordingRulesDialog : NavBarDialog(R.style.ScenarioConfigTheme) {
    override fun inflateMenu(navBarView: NavigationBarView) {
        navBarView.menu.add(0, R.id.page_rules, 0, R.string.rules_title)
            .setIcon(com.xm.zidonghua.core.ui.R.drawable.ic_screen_event)
    }
    override fun onCreateView(): ViewGroup = super.onCreateView().also {
        topBarBinding.dialogTitle.setText(R.string.recording_review_rules)
        topBarBinding.setBackNavigation()
        topBarBinding.setButtonVisibility(DialogNavigationButton.SAVE, View.GONE)
        topBarBinding.setButtonVisibility(DialogNavigationButton.DELETE, View.GONE)
    }
    override fun onCreateContent(navItemId: Int) = RuleListContent(context.applicationContext)
    override fun back() { if (listActions.consumeSelectionBack()) return; super.back() }
    override fun onDialogButtonPressed(buttonType: DialogNavigationButton) { if (buttonType == DialogNavigationButton.DISMISS || buttonType == DialogNavigationButton.SAVE) back() }
}
