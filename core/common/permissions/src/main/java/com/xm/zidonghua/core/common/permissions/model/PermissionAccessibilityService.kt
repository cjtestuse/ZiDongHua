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
package com.xm.zidonghua.core.common.permissions.model

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.util.Log

/**
 * Enabling the service and binding it are separate steps. Accept the system's enabled state here;
 * scenario launchers must still wait for the actual service connection before executing actions.
 */
data class PermissionAccessibilityService(
    private val componentName: ComponentName,
    private val isServiceRunning: () -> Boolean,
    private val optional: Boolean = false,
) : Permission.Special(optional) {

    override fun isGranted(context: Context): Boolean {
        if (isServiceRunning()) return true
        return AccessibilityServiceState.read(context, componentName, false).also {
            it.record(AccessibilityStatePhase.PERMISSION_CHECK)
        }.isGranted
    }

    override fun onStartRequestFlow(context: Context): Boolean {
        val intent = accessibilitySettingsIntent(componentName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_HISTORY)

        return try {
            context.startActivity(intent)
            true
        } catch (ex: ActivityNotFoundException) {
            Log.e(TAG, "Can't find device accessibility service settings menu.")
            false
        }
    }
}

/** Without task flags, callers can await the user's return before checking the real connection. */
fun accessibilitySettingsIntent(componentName: ComponentName): Intent {
    val component = componentName.flattenToString()
    return Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        .putExtra(EXTRA_ACCESSIBILITY_FRAGMENT_ARG_KEY, component)
        .putExtra(EXTRA_SHOW_ACCESSIBILITY_FRAGMENT_ARGUMENTS,
            Bundle().apply { putString(EXTRA_ACCESSIBILITY_FRAGMENT_ARG_KEY, component) })
}

/** Intent extra bundle key for the Android settings app. */
private const val EXTRA_ACCESSIBILITY_FRAGMENT_ARG_KEY = ":settings:fragment_args_key"
/** Intent extra bundle key for the Android settings app. */
private const val EXTRA_SHOW_ACCESSIBILITY_FRAGMENT_ARGUMENTS = ":settings:show_fragment_args"
