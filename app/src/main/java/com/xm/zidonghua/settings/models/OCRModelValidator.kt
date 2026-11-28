package com.xm.zidonghua.settings.models

import android.content.*
import android.os.*
import com.xm.zidonghua.core.detectionmodels.text.domain.OCRAlphabet
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.*
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject

class OCRModelValidator @Inject constructor(@ApplicationContext private val context: Context) {
    suspend fun validate(detect: String, recognize: String, alphabet: OCRAlphabet): Boolean {
        val bound = AtomicBoolean()
        val job = SupervisorJob()
        val worker = CoroutineScope(job + Dispatchers.IO)
        var connection: ServiceConnection? = null
        return try {
            withTimeoutOrNull(20_000) {
                withContext(Dispatchers.Main.immediate) {
                    suspendCancellableCoroutine<Boolean> { continuation ->
                        val completed = AtomicBoolean()
                        fun finish(value: Boolean) {
                            if (completed.compareAndSet(false, true)) continuation.resumeWith(Result.success(value))
                        }
                        continuation.invokeOnCancellation { completed.set(true) }
                        val callback = object : ServiceConnection {
                            override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                                worker.launch {
                                    val valid = runCatching {
                                        val data = Parcel.obtain(); val reply = Parcel.obtain()
                                        try {
                                            data.writeInterfaceToken(OCRModelValidationService.DESCRIPTOR)
                                            data.writeString(detect); data.writeString(recognize); data.writeString(alphabet.name)
                                            check(binder.transact(IBinder.FIRST_CALL_TRANSACTION, data, reply, 0))
                                            reply.readException(); reply.readInt() == 1
                                        } finally { reply.recycle(); data.recycle() }
                                    }.getOrDefault(false)
                                    finish(valid)
                                }
                            }
                            override fun onServiceDisconnected(name: ComponentName) {
                                finish(false)
                            }
                            override fun onNullBinding(name: ComponentName) { onServiceDisconnected(name) }
                            override fun onBindingDied(name: ComponentName) { onServiceDisconnected(name) }
                        }
                        connection = callback
                        try {
                            if (context.bindService(Intent(context, OCRModelValidationService::class.java), callback, Context.BIND_AUTO_CREATE)) bound.set(true)
                            else finish(false)
                        } catch (_: Exception) { finish(false) }
                    }
                }
            } ?: false
        } finally {
            withContext(NonCancellable + Dispatchers.Main.immediate) {
                if (bound.get()) connection?.let { runCatching { context.unbindService(it) } }
            }
            job.cancel()
        }
    }
}
