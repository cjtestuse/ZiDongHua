package com.xm.zidonghua.recovery

import android.content.Context
import com.xm.zidonghua.core.base.diagnostics.DiagnosticLog
import java.util.concurrent.atomic.AtomicBoolean

/** Persist before Android's handler terminates the failed process; never pretend it can safely continue. */
internal class StartupCrashHandler(
    private val context: Context,
    private val previous: Thread.UncaughtExceptionHandler?,
) : Thread.UncaughtExceptionHandler {
    private val reporting = AtomicBoolean(false)
    @Volatile var userVisible = false

    override fun uncaughtException(thread: Thread, failure: Throwable) {
        try {
            if (reporting.compareAndSet(false, true)) {
                val snapshot = StartupFailure.capture(failure)
                runCatching { StartupFailureStore(context).record(snapshot) }
                runCatching { DiagnosticLog.recordUnhandled(failure) }
                // Foreground Java failures may show the isolated page immediately. If Android/OEM
                // denies the launch, the persistent marker and launcher shortcut remain available.
                if (userVisible) runCatching { StartupRecoveryActivity.open(context, snapshot.reason) }
            }
        } finally {
            if (previous != null) previous.uncaughtException(thread, failure)
            else { android.os.Process.killProcess(android.os.Process.myPid()); kotlin.system.exitProcess(10) }
        }
    }

    companion object {
        fun install(context: Context): StartupCrashHandler {
            val current = Thread.getDefaultUncaughtExceptionHandler()
            if (current is StartupCrashHandler) return current
            return StartupCrashHandler(context, current).also(Thread::setDefaultUncaughtExceptionHandler)
        }
        fun foreground(visible: Boolean) { (Thread.getDefaultUncaughtExceptionHandler() as? StartupCrashHandler)?.userVisible = visible }
    }
}
