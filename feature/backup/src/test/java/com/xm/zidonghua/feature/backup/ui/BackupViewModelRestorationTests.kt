package com.xm.zidonghua.feature.backup.ui

import android.app.Application
import android.graphics.Point
import android.net.Uri
import android.view.View
import androidx.test.core.app.ApplicationProvider
import com.xm.zidonghua.core.display.config.DisplayConfig
import com.xm.zidonghua.core.display.config.DisplayConfigManager
import com.xm.zidonghua.feature.backup.domain.Backup
import com.xm.zidonghua.feature.backup.domain.BackupRepository
import io.mockk.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.test.resetMain
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[29],application=Application::class)
class BackupViewModelRestorationTests {
    @Test fun `recreating the dialog retains running and completed export state instead of resetting to file selection`()=runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        try {
            val finish=CompletableDeferred<Unit>()
            val repository=mockk<BackupRepository>()
            every {repository.createScenarioBackup(any(),listOf(42L),any(),false)} returns flow {
                emit(Backup.Loading(0,1));finish.await();emit(Backup.Completed(1,0,false))
            }
            val display=mockk<DisplayConfigManager> {every {displayConfig} returns DisplayConfig(Point(1280,2856),1,0,emptyMap())}
            val context=ApplicationProvider.getApplicationContext<Application>()
            val model=BackupViewModel(repository,display)
            model.initialize(context,false)
            model.startBackup(context,Uri.EMPTY,false,listOf(42L))
            val running=withTimeout(5000) {model.backupState.first {it?.loadingVisibility==View.VISIBLE}}
            model.initialize(context,false);assertSame(running,model.backupState.value)
            finish.complete(Unit)
            val completed=withTimeout(5000) {model.backupState.first {it?.dialogOkButtonEnabled==true}}
            model.initialize(context,false);assertSame(completed,model.backupState.value)
            verify(exactly=1) {repository.createScenarioBackup(any(),listOf(42L),any(),false)}
        } finally {Dispatchers.resetMain()}
    }
}
