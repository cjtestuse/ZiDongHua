package com.xm.zidonghua.recovery

import android.content.Context
import com.xm.zidonghua.core.base.diagnostics.DiagnosticEvent
import com.xm.zidonghua.core.base.diagnostics.DiagnosticLog
import com.xm.zidonghua.core.database.ClickDatabase
import com.xm.zidonghua.core.domain.IRepository
import com.xm.zidonghua.core.ui.typography.InterfaceDisplaySettings
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

@EntryPoint
@InstallIn(SingletonComponent::class)
internal interface StartupEntryPoint {
    fun database(): ClickDatabase
    fun repository(): IRepository
}

/** Verify each process against the schema, applying declared upgrades without a destructive reset. */
internal object StartupReadiness {
    internal val ready = MutableStateFlow(false)
    private val mutex = Mutex()

    suspend fun prepare(context: Context): Boolean = mutex.withLock {
        if (ready.value) return@withLock true
        val store = StartupFailureStore(context)
        if (store.pending() != null) return@withLock false
        try {
            withContext(Dispatchers.IO) {
                val entry = EntryPointAccessors.fromApplication(context.applicationContext, StartupEntryPoint::class.java)
                // Open/verify the current schema and the exact list mapping used by the home screen.
                entry.database().openHelper.writableDatabase
                entry.repository().scenarioSummaries.first()
                InterfaceDisplaySettings(context).read()
            }
            ready.value = true
            true
        } catch (cancelled: CancellationException) { throw cancelled }
          catch (failure: Exception) {
            store.record(StartupFailure.capture(failure))
            DiagnosticLog.record(DiagnosticEvent.STORAGE_FAILED, failure = failure)
            false
        }
    }
}
