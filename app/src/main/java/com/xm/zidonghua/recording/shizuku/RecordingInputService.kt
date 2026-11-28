package com.xm.zidonghua.recording.shizuku

import android.content.Context
import android.os.Binder
import android.os.IBinder
import android.os.Process
import androidx.annotation.Keep

/** Created only by Shizuku, outside the application process; exposes no arbitrary shell commands. */
@Keep
class RecordingInputService @Keep constructor(private val context: Context) : IRecordingInputService.Stub() {
    private val player = AdbTouchPlayer()
    private val appUid = context.applicationInfo.uid
    private var inputProcess: java.lang.Process? = null
    private var readerThread: Thread? = null
    private var client: IRecordingInputCallback? = null
    private var clientDeath: IBinder.DeathRecipient? = null
    @Volatile private var generation = 0
    @Volatile private var failure: RecordingInputFailure? = null
    @Volatile private var details = ""

    private fun requireCaller() {
        check(Binder.getCallingUid() == appUid) { "Only the owning app can access the recorder" }
        check(isAdbShellUid(Process.myUid())) { "Only ADB shell is supported" }
    }

    override fun getUid(): Int {
        check(Binder.getCallingUid() == appUid)
        return Process.myUid()
    }

    private fun capabilities(): String {
        val process = ProcessBuilder("/system/bin/getevent", "-lp").redirectErrorStream(true).start()
        var output = ""
        val reader = Thread {
            runCatching { output = process.inputStream.bufferedReader().use { it.readText().take(262144) } }
        }.apply { isDaemon = true; start() }
        try {
            reader.join(2500)
            if (reader.isAlive) throw InputProbeException(RecordingInputFailure.PROBE_TIMEOUT)
            return output
        } finally {
            process.destroy()
            process.inputStream.close()
        }
    }

    override fun probe(): Boolean {
        requireCaller()
        failure = null
        details = "worker64Bit=${Process.is64Bit()}"
        return runCatching {
            readableDevices().isNotEmpty()
        }.getOrElse { recordFailure(it); false }
    }

    override fun getFailureReason(): String { requireCaller(); return failure?.name.orEmpty() }
    override fun getProbeDetails(): String { requireCaller(); return details }

    private fun recordFailure(error: Throwable) {
        failure = (error as? InputProbeException)?.reason ?: RecordingInputFailure.SERVICE_ERROR
        if (error is InputProbeException && error.diagnostics.isNotEmpty()) details += ";${error.diagnostics}"
        else if (error !is InputProbeException) details += ";exception=${error.javaClass.simpleName}"
        details = details.take(512)
    }

    private fun readableDevices(): List<Pair<RawTouchDevice, RawTouchState>> {
        val output = capabilities()
        val devices = parseTouchDevices(output)
        details += ";touchDevices=${devices.size};mtXY=${output.contains("ABS_MT_POSITION_X") && output.contains("ABS_MT_POSITION_Y")};mtSlot=${output.contains("ABS_MT_SLOT")};trackingId=${output.contains("ABS_MT_TRACKING_ID") }"
        if (devices.isEmpty()) throw InputProbeException(missingTouchDeviceReason(output))
        var reason = RecordingInputFailure.INPUT_STATE
        var diagnostics = ""
        val readable = devices.mapNotNull { device ->
            try {
                val state = RawTouchStateReader.read(context, device.path)
                if (state.protocol != device.protocol) throw InputProbeException(RecordingInputFailure.INPUT_STATE, "PROTOCOL_MISMATCH")
                device to state
            }
            catch (error: InputProbeException) { reason = error.reason; diagnostics = error.diagnostics; null }
        }
        if (readable.isEmpty()) throw InputProbeException(reason, diagnostics)
        details += ";protocols=${readable.map { it.first.protocol.name }.distinct().joinToString(",")};contactsKnown=${readable.all { it.second.contactsKnown }}"
        return readable
    }

    @Synchronized override fun start(width: Int, height: Int, rotation: Int, callback: IRecordingInputCallback): Boolean {
        requireCaller()
        stopInternal()
        failure = null
        details = "worker64Bit=${Process.is64Bit()}"
        if (width <= 0 || height <= 0 || rotation !in 0..3) return false
        return runCatching {
            val devices = readableDevices()
            val states = devices.associate { (device, state) -> device.path to state }
            val supported = devices.map { it.first }
            // Type B restores retained slot coordinates; type A restores held-touch status
            // and receives complete contact packets instead of querying nonexistent slots.
            val parser = RawTouchParser(supported, width, height, rotation, states)
            // The guardian also cleans up if ART is killed without running Java finally blocks.
            // It only watches this worker and its own child; callers cannot supply commands or PIDs.
            val parentPid = Process.myPid()
            val command = """
                /system/bin/getevent -lt &
                input_pid=${'$'}!
                trap 'kill "${'$'}input_pid" 2>/dev/null; wait "${'$'}input_pid" 2>/dev/null' EXIT
                trap 'exit' HUP INT TERM
                while kill -0 $parentPid 2>/dev/null && kill -0 "${'$'}input_pid" 2>/dev/null; do
                    /system/bin/sleep 0.5
                done
            """.trimIndent()
            val process = ProcessBuilder("/system/bin/sh", "-c", command).redirectErrorStream(true).start()
            inputProcess = process
            client = callback
            clientDeath = IBinder.DeathRecipient { synchronized(this) { stopInternal() } }.also {
                callback.asBinder().linkToDeath(it, 0)
            }
            val session = generation
            readerThread = Thread({
                try {
                    process.inputStream.bufferedReader().use { reader ->
                        while (session == generation) {
                            val line = reader.readLine() ?: break
                            parser.processFrames(line).forEach { frame ->
                                if (session == generation) callback.onTouch(frame.timeMs, frame.action, frame.pointers.map { it.id }.toIntArray(), frame.pointers.map { it.x }.toFloatArray(), frame.pointers.map { it.y }.toFloatArray())
                            }
                        }
                    }
                } catch (_: Exception) { /* Stopping closes the pipe. */ }
                finally {
                    synchronized(this) {
                        if (session == generation) {
                            failure = RecordingInputFailure.SERVICE_ERROR
                            runCatching { callback.onError() }
                            stopInternal()
                        }
                    }
                }
            }, "RecordingAdbInput").apply { isDaemon = true; start() }
            true
        }.getOrElse { recordFailure(it); stopInternal(); false }
    }

    @Synchronized override fun stop() { requireCaller(); stopInternal() }

    private fun stopInternal() {
        player.stop()
        generation++
        clientDeath?.let { death -> runCatching { client?.asBinder()?.unlinkToDeath(death, 0) } }
        clientDeath = null
        client = null
        inputProcess?.destroy()
        runCatching { inputProcess?.inputStream?.close() }
        inputProcess = null
        readerThread?.interrupt()
        readerThread = null
    }

    override fun play(data: android.os.ParcelFileDescriptor, width: Int, height: Int, callback: ITouchPlaybackCallback): Boolean {
        requireCaller()
        check(inputProcess == null) { "Cannot replay while input capture is active" }
        return player.start(data, width, height, callback)
    }
    override fun stopPlayback() { requireCaller(); player.stop() }

    override fun destroy() {
        check(Binder.getCallingUid() == appUid || Binder.getCallingUid() == Process.myUid())
        synchronized(this) { stopInternal() }
        kotlin.system.exitProcess(0)
    }
}
