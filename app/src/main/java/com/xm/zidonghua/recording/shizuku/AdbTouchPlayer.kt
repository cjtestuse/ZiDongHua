package com.xm.zidonghua.recording.shizuku

import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.InputEvent
import android.view.MotionEvent
import com.xm.zidonghua.core.base.gesture.*
import kotlinx.serialization.json.Json

/** Runs only inside the UID 2000 UserService. No root, device writes, or arbitrary commands. */
internal class AdbTouchPlayer {
    @Volatile private var thread: Thread? = null
    @Volatile private var generation = 0

    @Synchronized fun start(data: ParcelFileDescriptor, width: Int, height: Int, callback: ITouchPlaybackCallback): Boolean {
        if (thread != null || width <= 0 || height <= 0) { data.close(); return false }
        val session = ++generation
        val death = android.os.IBinder.DeathRecipient { stop() }
        callback.asBinder().linkToDeath(death, 0)
        thread = Thread({
            var success = false
            var last: TouchFrame? = null
            var downTime = 0L
            var inject: ((MotionEvent) -> Boolean)? = null
            try {
                val encoded = ParcelFileDescriptor.AutoCloseInputStream(data).use { input ->
                    val output = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        check(output.size() + count <= 16_000_000)
                        output.write(buffer, 0, count)
                    }
                    output.toString(Charsets.UTF_8.name())
                }
                val gesture = Json.decodeFromString(TouchGesture.serializer(), encoded)
                check(gesture.isValid() && gesture.strokes.all { s -> s.points.all { it.x < width && it.y < height } })
                inject = inputInjector()
                val frames = gesture.frames().iterator()
                check(frames.hasNext()) // Build the timeline before starting its monotonic clock.
                val start = SystemClock.uptimeMillis() + 25
                while (frames.hasNext()) {
                    val frame = frames.next()
                    check(session == generation && !Thread.currentThread().isInterrupted)
                    val due = start + frame.timeMs
                    while (SystemClock.uptimeMillis() < due) Thread.sleep((due - SystemClock.uptimeMillis()).coerceAtLeast(1))
                    check(session == generation && !Thread.currentThread().isInterrupted)
                    // Never flood a stalled input dispatcher with seconds of overdue events.
                    check(SystemClock.uptimeMillis() - due < 2000) { "Input dispatcher fell behind" }
                    // A stationary hold needs no synthetic heartbeat. Keep changes within a quarter pixel.
                    if (frame.maskedAction == MotionEvent.ACTION_MOVE && frame.samePositionAs(last)) continue
                    if (frame.maskedAction == MotionEvent.ACTION_DOWN) downTime = due
                    val event = frame.motionEvent(downTime, due)
                    try { check(inject(event)) } finally { event.recycle() }
                    last = frame.activeAfterDispatch()
                }
                success = true
            } catch (failure: Exception) { android.util.Log.w("RecordingAdbPlayback", "Replay failed: ${failure.javaClass.simpleName}") }
            finally {
                last?.let { frame ->
                    val cancel = frame.copy(action = MotionEvent.ACTION_CANCEL).motionEvent(downTime, SystemClock.uptimeMillis())
                    try { runCatching { inject?.invoke(cancel) } } finally { cancel.recycle() }
                }
                runCatching { callback.asBinder().unlinkToDeath(death, 0) }
                synchronized(this) { if (thread === Thread.currentThread()) thread = null }
                runCatching { callback.onFinished(success && session == generation) }
            }
        }, "RecordingAdbPlayback").apply { isDaemon = true }
        thread!!.start()
        return true
    }

    fun stop() {
        val worker = synchronized(this) { generation++; thread?.also { it.interrupt() } }
        if (worker != null && worker !== Thread.currentThread()) worker.join(2000)
        synchronized(this) { if (thread === worker && worker?.isAlive != true) thread = null }
    }

    private fun inputInjector(): (MotionEvent) -> Boolean {
        val type = runCatching { Class.forName("android.hardware.input.InputManagerGlobal") }
            .getOrElse { Class.forName("android.hardware.input.InputManager") }
        val manager = type.getDeclaredMethod("getInstance").invoke(null)
        val method = type.getDeclaredMethod("injectInputEvent", InputEvent::class.java, Int::class.javaPrimitiveType)
        return { event -> method.invoke(manager, event, 0) as Boolean }
    }
}

internal fun TouchFrame.samePositionAs(previous: TouchFrame?): Boolean = previous != null &&
        pointers.size == previous.pointers.size && pointers.zip(previous.pointers).all { (a, b) ->
            a.id == b.id && kotlin.math.abs(a.x - b.x) < .25f && kotlin.math.abs(a.y - b.y) < .25f
        }

    /** POINTER_UP includes the lifted finger in that event, but cancellation must include only survivors. */
internal fun TouchFrame.activeAfterDispatch(): TouchFrame? = when (maskedAction) {
        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> null
        MotionEvent.ACTION_POINTER_UP -> copy(action = MotionEvent.ACTION_MOVE, pointers = pointers.filterIndexed { index, _ -> index != actionIndex })
        else -> this
    }
