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
package com.xm.zidonghua.core.common.quality.domain

import android.util.Log

import com.xm.zidonghua.core.base.Dumpable
import com.xm.zidonghua.core.base.addDumpTabulationLvl
import com.xm.zidonghua.core.base.di.Dispatcher
import com.xm.zidonghua.core.base.di.HiltCoroutineDispatchers
import com.xm.zidonghua.core.base.dumpWithTimeout
import com.xm.zidonghua.core.common.quality.data.INVALID_TIME
import com.xm.zidonghua.core.common.quality.data.QualityDataSource
import com.xm.zidonghua.core.common.quality.data.QualityMetrics

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

import java.io.PrintWriter
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class QualityMetricsMonitor @Inject constructor(
    private val qualityDataSource: QualityDataSource,
    @Dispatcher(HiltCoroutineDispatchers.IO) ioDispatcher: CoroutineDispatcher,
) : Dumpable {

    private val coroutineScopeIo: CoroutineScope =
        CoroutineScope(SupervisorJob() + ioDispatcher)

    private val currentQualityMetrics: Flow<QualityMetrics> = qualityDataSource
        .qualityMetrics()

    fun onServiceConnected() {
        coroutineScopeIo.launch {
            qualityDataSource.edit { currentMetrics ->

                var newLossCount = currentMetrics.accessibilityLossCount
                if (currentMetrics.lastServiceStartTimeMs != INVALID_TIME
                    && currentMetrics.lastScenarioStartTimeMs == INVALID_TIME) {
                    newLossCount += 1
                }

                currentMetrics.copy(
                    lastServiceStartTimeMs = System.currentTimeMillis(),
                    accessibilityLossCount = newLossCount,
                )
            }
        }
    }

    fun onServiceForegroundStart() {
        coroutineScopeIo.launch {
            qualityDataSource.edit { currentMetrics ->
                currentMetrics.copy(lastScenarioStartTimeMs = System.currentTimeMillis())
            }
        }
    }

    fun onServiceForegroundEnd() {
        coroutineScopeIo.launch {
            qualityDataSource.edit { currentMetrics ->
                currentMetrics.copy(lastScenarioStartTimeMs = INVALID_TIME)
            }
        }
    }

    fun onServiceUnbind() {
        Log.w(TAG, "Accessibility service disconnected; the cause cannot be determined from this callback.")
    }

    override fun dump(writer: PrintWriter, prefix: CharSequence) {
        writer.append(prefix).println("* QualityMetrics:")
        writer.append(prefix.addDumpTabulationLvl())
            .append("- currentQualityMetrics=${currentQualityMetrics.dumpWithTimeout()}")
            .println()
    }
}

private const val TAG = "QualityMonitor"
