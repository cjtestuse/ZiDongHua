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
package com.xm.zidonghua.feature.smart.config.di

import com.xm.zidonghua.feature.smart.config.ui.action.scene.RunSceneViewModel
import com.xm.zidonghua.core.common.overlays.di.OverlayComponent
import com.xm.zidonghua.feature.smart.config.ui.mainmenu.MainMenuModel
import com.xm.zidonghua.feature.smart.config.ui.action.brief.SmartActionsBriefViewModel
import com.xm.zidonghua.feature.smart.config.ui.action.changecounter.ChangeCounterViewModel
import com.xm.zidonghua.feature.smart.config.ui.action.click.offset.ClickOffsetViewModel
import com.xm.zidonghua.feature.smart.config.ui.action.click.ClickViewModel
import com.xm.zidonghua.feature.smart.config.ui.action.intent.IntentViewModel
import com.xm.zidonghua.feature.smart.config.ui.action.intent.activities.ActivitySelectionModel
import com.xm.zidonghua.feature.smart.config.ui.action.intent.component.ComponentSelectionModel
import com.xm.zidonghua.feature.smart.config.ui.action.intent.extras.ExtraConfigModel
import com.xm.zidonghua.feature.smart.config.ui.action.intent.flags.FlagsSelectionViewModel
import com.xm.zidonghua.feature.smart.config.ui.action.notification.NotificationViewModel
import com.xm.zidonghua.feature.smart.config.ui.action.pause.PauseViewModel
import com.xm.zidonghua.feature.smart.config.ui.action.settext.SetTextViewModel
import com.xm.zidonghua.feature.smart.config.ui.action.swipe.SwipeViewModel
import com.xm.zidonghua.feature.smart.config.ui.action.system.SystemActionViewModel
import com.xm.zidonghua.feature.smart.config.ui.action.toggleevent.EventTogglesViewModel
import com.xm.zidonghua.feature.smart.config.ui.action.toggleevent.ToggleEventViewModel
import com.xm.zidonghua.feature.smart.config.ui.common.dialogs.intent.IntentActionsSelectionViewModel
import com.xm.zidonghua.feature.smart.config.ui.condition.screen.image.CaptureViewModel
import com.xm.zidonghua.feature.smart.config.ui.condition.screen.areaselector.ConditionAreaSelectorViewModel
import com.xm.zidonghua.feature.smart.config.ui.condition.screen.image.ImageConditionViewModel
import com.xm.zidonghua.feature.smart.config.ui.condition.screen.ScreenConditionCreatorViewModel
import com.xm.zidonghua.feature.smart.config.ui.condition.screen.color.ColorConditionViewModel
import com.xm.zidonghua.feature.smart.config.ui.condition.screen.color.capture.ColorCaptureViewModel
import com.xm.zidonghua.feature.smart.config.ui.condition.screen.number.NumberConditionViewModel
import com.xm.zidonghua.feature.smart.config.ui.condition.screen.selection.ScreenConditionSelectionViewModel
import com.xm.zidonghua.feature.smart.config.ui.condition.screen.text.TextConditionViewModel
import com.xm.zidonghua.feature.smart.config.ui.condition.RuleConditionsViewModel
import com.xm.zidonghua.feature.smart.config.ui.condition.trigger.broadcast.BroadcastReceivedConditionViewModel
import com.xm.zidonghua.feature.smart.config.ui.condition.trigger.counter.CounterReachedConditionViewModel
import com.xm.zidonghua.feature.smart.config.ui.condition.trigger.timer.TimerReachedConditionViewModel
import com.xm.zidonghua.feature.smart.config.ui.copy.action.ActionCopyViewModel
import com.xm.zidonghua.feature.smart.config.ui.copy.condition.ConditionCopyViewModel
import com.xm.zidonghua.feature.smart.config.ui.copy.event.EventCopyViewModel
import com.xm.zidonghua.feature.smart.config.ui.copy.fix.eventchildren.FixEventChildrenCopyViewModel
import com.xm.zidonghua.feature.smart.config.ui.copy.fix.event.FixEventsCopyViewModel
import com.xm.zidonghua.feature.smart.config.ui.counter.config.CountersConfigViewModel
import com.xm.zidonghua.feature.smart.config.ui.counter.creation.CountersCreationViewModel
import com.xm.zidonghua.feature.smart.config.ui.counter.reference.CounterReferenceViewModel
import com.xm.zidonghua.feature.smart.config.ui.counter.selection.CounterSelectionViewModel
import com.xm.zidonghua.feature.smart.config.ui.event.EventDialogViewModel
import com.xm.zidonghua.feature.smart.config.ui.scenario.ScenarioDialogViewModel
import com.xm.zidonghua.feature.smart.config.ui.scenario.config.ScenarioConfigViewModel
import com.xm.zidonghua.feature.smart.config.ui.scenario.rules.RuleListViewModel

import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn

@EntryPoint
@InstallIn(OverlayComponent::class)
interface ScenarioConfigViewModelsEntryPoint {
    fun ruleDebugViewModelFactory(): com.xm.zidonghua.feature.smart.config.ui.debug.RuleDebugViewModelFactory

    fun actionCopyViewModel(): ActionCopyViewModel
    fun activitySelectionViewModel(): ActivitySelectionModel
    fun broadcastReceivedConditionViewModel(): BroadcastReceivedConditionViewModel
    fun captureViewModel(): CaptureViewModel
    fun colorCaptureViewModel(): ColorCaptureViewModel
    fun colorConditionViewModel(): ColorConditionViewModel
    fun changeCounterViewModel(): ChangeCounterViewModel
    fun clickOffsetViewModel(): ClickOffsetViewModel
    fun clickViewModel(): ClickViewModel
    fun componentSelectionViewModel(): ComponentSelectionModel
    fun conditionCopyViewModel(): ConditionCopyViewModel
    fun counterCreationViewModel(): CountersCreationViewModel
    fun counterReferenceViewModel(): CounterReferenceViewModel
    fun counterSelectionViewModel(): CounterSelectionViewModel
    fun countersViewModel(): CountersConfigViewModel
    fun counterReachedConditionViewModel(): CounterReachedConditionViewModel
    fun eventCopyModel(): EventCopyViewModel
    fun eventDialogViewModel(): EventDialogViewModel
    fun eventTogglesViewModel(): EventTogglesViewModel
    fun extraConfigViewModel(): ExtraConfigModel
    fun fixEventChildrenCopyViewModel(): FixEventChildrenCopyViewModel
    fun fixEventsCopyViewModel(): FixEventsCopyViewModel
    fun flagsSelectionViewModel(): FlagsSelectionViewModel
    fun imageConditionAreaSelectorViewModel(): ConditionAreaSelectorViewModel
    fun screenConditionCreatorViewModel(): ScreenConditionCreatorViewModel
    fun imageConditionViewModel(): ImageConditionViewModel
    fun imageEventListViewModel(): RuleListViewModel
    fun intentActionsSelectionViewModel(): IntentActionsSelectionViewModel
    fun intentViewModel(): IntentViewModel
    fun mainMenuViewModel(): MainMenuModel
    fun numberConditionViewModel(): NumberConditionViewModel
    fun notificationViewModel(): NotificationViewModel
    fun pauseViewModel(): PauseViewModel
    fun scenarioConfigViewModel(): ScenarioConfigViewModel
    fun scenarioDialogViewModel(): ScenarioDialogViewModel
    fun screenConditionSelectionViewModel(): ScreenConditionSelectionViewModel
    fun setTextViewModel(): SetTextViewModel
    fun smartActionsBriefViewModel(): SmartActionsBriefViewModel
    fun swipeViewModel(): SwipeViewModel
    fun systemActionViewModel(): SystemActionViewModel
    fun textConditionViewModel(): TextConditionViewModel
    fun timerReachedConditionViewModel(): TimerReachedConditionViewModel
    fun toggleEventViewModel(): ToggleEventViewModel
    fun triggerConditionsViewModel(): RuleConditionsViewModel
    fun runSceneViewModel(): RunSceneViewModel
}
