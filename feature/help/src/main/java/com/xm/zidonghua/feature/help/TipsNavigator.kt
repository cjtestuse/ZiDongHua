/*
 * Copyright (C) 2026 Kevin Buzeau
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
package com.xm.zidonghua.feature.help

import android.content.Context

import com.xm.zidonghua.core.common.overlays.manager.OverlayManager.Companion.showAsOverlay
import com.xm.zidonghua.feature.help.Tip

import javax.inject.Inject

class TipsNavigator @Inject constructor(
    private val tipsRepository: TipsRepository,
) {


    fun showTipDialog(context: Context, tip: Tip, onDismissed: (() -> Unit)? = null) {
        when (tip) {
            Tip.STOP_WITH_VOLUME_DOWN -> context.createStopWithVolumeDownTipDialog(
                tipsRepository = tipsRepository,
                onDismissed = onDismissed,
            ).showAsOverlay()

            Tip.IMAGE_CAPTURE -> context.createHelpSlideshowDialog(
                slideshowType = HelpSlideshow.Type.IMAGE_CONDITION_CAPTURE,
                onDismissed = onDismissed,
            )?.showAsOverlay()

            Tip.IMAGE_DETECTION_AREA -> context.createHelpSlideshowDialog(
                slideshowType = HelpSlideshow.Type.IMAGE_CONDITION_DETECTION_AREA,
                pageIndex = 1,
                onDismissed = onDismissed,
            )?.showAsOverlay()

            Tip.NUMBER_DETECTION_AREA -> context.createHelpSlideshowDialog(
                slideshowType = HelpSlideshow.Type.NUMBER_CONDITION_DETECTION_AREA,
                onDismissed = onDismissed,
            )?.showAsOverlay()

            Tip.TEXT_DETECTION_AREA -> context.createHelpSlideshowDialog(
                slideshowType = HelpSlideshow.Type.TEXT_CONDITION_DETECTION_AREA,
                onDismissed = onDismissed,
            )?.showAsOverlay()
        }
    }
}
@dagger.hilt.EntryPoint
@dagger.hilt.InstallIn(dagger.hilt.components.SingletonComponent::class)
interface TipsEntryPoint {
    fun tipsNavigator(): TipsNavigator
}

fun Context.getTipsNavigator(): TipsNavigator = dagger.hilt.EntryPoints.get(
    applicationContext, TipsEntryPoint::class.java,
).tipsNavigator()
