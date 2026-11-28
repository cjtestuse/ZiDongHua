/*
 * Copyright (C) 2025 Kevin Buzeau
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
package com.xm.zidonghua.application

import android.app.Application
import android.content.Context
import android.app.ActivityManager
import android.os.Build
import android.os.Process
import com.xm.zidonghua.core.base.diagnostics.DiagnosticLog
import com.xm.zidonghua.core.base.diagnostics.DiagnosticEvent
import androidx.appcompat.app.AppCompatDelegate
import rikka.shizuku.ShizukuProvider
import com.xm.zidonghua.ComponentConfig
import com.xm.zidonghua.core.base.data.AppComponentsManager
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class ZiDongHuaApplication : Application() {

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        val processName = if (Build.VERSION.SDK_INT >= 28) Application.getProcessName()
            else getSystemService(ActivityManager::class.java).runningAppProcesses?.firstOrNull { it.pid == Process.myPid() }?.processName
        recoveryProcess = processName == base.packageName + ":recovery" || processName == base.packageName + ":ocr_validation"
        if (!recoveryProcess) com.xm.zidonghua.recovery.StartupCrashHandler.install(base)
        // This project only supports Shizuku started as ADB shell, never Sui/Root.
        ShizukuProvider.disableAutomaticSuiInitialization()
    }

    private var recoveryProcess = false

    @Inject lateinit var appComponentsManager: AppComponentsManager

    @Inject lateinit var bitmapRepository: dagger.Lazy<com.xm.zidonghua.core.bitmaps.BitmapRepository>

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (recoveryProcess) return
        DiagnosticLog.record(com.xm.zidonghua.core.base.diagnostics.DiagnosticEvent.MEMORY_PRESSURE,
            mapOf(com.xm.zidonghua.core.base.diagnostics.DiagnosticMetric.REASON to level.toLong()))
        bitmapRepository.get().trimMemory(level)
    }

    override fun onCreate() {
        super.onCreate()

        val processName = if (Build.VERSION.SDK_INT >= 28) Application.getProcessName()
            else getSystemService(ActivityManager::class.java).runningAppProcesses?.firstOrNull { it.pid == Process.myPid() }?.processName
        if (processName == null || processName == packageName) {
            DiagnosticLog.initialize(filesDir)
            DiagnosticLog.record(DiagnosticEvent.APP_STARTED)
            com.xm.zidonghua.diagnostics.DiagnosticHealthMonitor(this).start()

        }

        AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO)

        val componentConfig = ComponentConfig
        appComponentsManager.apply {
            registerOriginalAppId(componentConfig.ORIGINAL_APP_ID)
            registerAutomationService(android.content.ComponentName(packageName, componentConfig.ziDongHuaService.className))
            registerScenarioActivity(android.content.ComponentName(packageName, componentConfig.scenarioActivity.className))
        }

    }
}
