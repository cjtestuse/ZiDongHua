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
package com.xm.zidonghua.core.common.quality.ui

import android.app.Dialog
import android.os.Bundle
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.FragmentManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.xm.zidonghua.core.base.extensions.safeStartWebBrowserActivity
import com.xm.zidonghua.core.common.quality.R

/** On-demand help opened from Runtime & Compatibility settings. */
class RuntimeCompatibilityDialog : DialogFragment() {
    companion object {
        const val TAG = "RuntimeCompatibilityDialog"

        fun show(manager: FragmentManager) {
            if (manager.isStateSaved || manager.findFragmentByTag(TAG) != null) return
            // Commit immediately so repeated taps cannot enqueue duplicate dialogs.
            RuntimeCompatibilityDialog().showNow(manager, TAG)
        }
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog =
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.runtime_compatibility_title)
            .setMessage(R.string.runtime_compatibility_body)
            .setNeutralButton(R.string.runtime_device_reference) { _, _ ->
                context?.safeStartWebBrowserActivity("https://dontkillmyapp.com/")
            }
            .setPositiveButton(android.R.string.ok, null)
            .create()
}
