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
package com.xm.zidonghua.core.base.extensions

import com.xm.zidonghua.core.base.diagnostics.*
import android.os.Build
import android.util.Log
import android.view.View
import android.view.WindowManager

import java.lang.reflect.Field


fun WindowManager.safeAddView(view: View?, params: WindowManager.LayoutParams?): Boolean = DiagnosticLog.traceSync(DiagnosticOperation.OVERLAY_WINDOW, mapOf(DiagnosticMetric.MODE to 0L), sampled = true) { diagnostic ->
        val value = run original@ {
    if (view == null || params == null) {
        diagnostic.finish(DiagnosticOutcome.REJECTED, DiagnosticReason.INVALID_CONFIGURATION)
        return@original false
    }

    return@original try {
        addView(view, params)
        true
    } catch (failure: WindowManager.BadTokenException) {
        diagnostic.finish(DiagnosticOutcome.REJECTED, DiagnosticReason.SYSTEM_REJECTED, failure)
        Log.e(TAG, "Can't add view to window manager, permission is denied !")
        false
    }

        }
        if (!value) diagnostic.finish(DiagnosticOutcome.REJECTED, DiagnosticReason.SYSTEM_REJECTED)
        value
}

fun WindowManager.safeUpdateViewLayout(view: View, params: WindowManager.LayoutParams?): Boolean = DiagnosticLog.traceSync(DiagnosticOperation.OVERLAY_WINDOW, mapOf(DiagnosticMetric.MODE to 1L), sampled = true) { diagnostic ->
        val value = run original@ {
    return@original try {
        updateViewLayout(view, params)
        true
    } catch (_: IllegalArgumentException) {
        false
    }

        }
        if (!value) diagnostic.finish(DiagnosticOutcome.REJECTED, DiagnosticReason.STALE_SESSION)
        value
}

fun WindowManager.safeRemoveView(view: View) = DiagnosticLog.traceSync(DiagnosticOperation.OVERLAY_WINDOW, mapOf(DiagnosticMetric.MODE to 2L), sampled = true) { diagnostic ->
    try {
        removeView(view)
    } catch (failure: IllegalArgumentException) { diagnostic.finish(DiagnosticOutcome.REJECTED, DiagnosticReason.STALE_SESSION, failure) }

        Unit
}

fun WindowManager.LayoutParams.disableMoveAnimations() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        setCanPlayMoveAnimation(false)
    } else {
        val wp = WindowManager.LayoutParams()
        val className = "android.view.WindowManager\$LayoutParams"
        try {
            val layoutParamsClass = Class.forName(className)
            val noAnimFlagField: Field = layoutParamsClass.getField("PRIVATE_FLAG_NO_MOVE_ANIMATION")
            layoutParamsClass.getField("privateFlags").apply {
                setInt(wp, getInt(wp) or noAnimFlagField.getInt(wp))
            }
        } catch (e: Exception) {
            Log.e(TAG, "Can't disable move animations !")
        }
    }
}

private const val TAG = "WindowManagerExt"
