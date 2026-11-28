package com.xm.zidonghua.core.settings.domain

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** A local gift, independent of permissions, recording mode, scenes and backups. */
@Singleton
class RecordingAccess @Inject constructor(@ApplicationContext context: Context) {
    private val preferences = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
    private val mutableEnabled = MutableStateFlow(preferences.getBoolean(ENABLED, false))
    val enabled: StateFlow<Boolean> = mutableEnabled.asStateFlow()
    private val writeLock = Mutex()

    /** Publish only after the one-way activation has actually been persisted. */
    suspend fun enable(): Boolean = withContext(Dispatchers.IO) {
        writeLock.withLock {
            val saved = preferences.getBoolean(ENABLED, false) || preferences.edit().putBoolean(ENABLED, true).commit()
            if (saved) mutableEnabled.value = true
            else preferences.edit().remove(ENABLED).commit() // Undo the in-memory edit if the disk write failed.
            saved
        }
    }

    companion object {
        private const val FILE = "recording_access"
        private const val ENABLED = "enabled"

        /** Synchronous cached preference read avoids a locked/unlocked flash on cold start. */
        fun isEnabled(context: Context): Boolean =
            context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(ENABLED, false)
    }
}
