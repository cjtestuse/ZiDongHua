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
package com.xm.zidonghua.feature.smart.config.ui.common.model.action

import android.content.Context
import androidx.annotation.DrawableRes

import com.xm.zidonghua.core.domain.model.action.RunScene
import com.xm.zidonghua.feature.smart.config.R

@DrawableRes
internal fun getRunSceneIconRes(): Int =
    com.xm.zidonghua.core.ui.R.drawable.ic_recording

internal fun RunScene.getDescription(context: Context, inError: Boolean,
    sceneNames: Map<com.xm.zidonghua.core.base.identifier.Identifier, String> = emptyMap()): String {
    if (inError) return context.getString(R.string.item_error_action_invalid_generic)

    return context.getString(R.string.item_run_scene_details_text, sceneNames[targetScenarioId] ?: targetScenarioName.orEmpty())
}
