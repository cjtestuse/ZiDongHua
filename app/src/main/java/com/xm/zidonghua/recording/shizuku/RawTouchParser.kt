package com.xm.zidonghua.recording.shizuku

/** Only ADB shell is supported, including when the installed Shizuku also offers Root. */
internal fun isAdbShellUid(uid: Int): Boolean = uid == 2000

internal data class RawAxis(val value: Int, val min: Int, val max: Int)
internal enum class RawTouchProtocol { TYPE_A, TYPE_B }
internal data class RawTouchDevice(
    val path: String, val x: RawAxis, val y: RawAxis, val slot: Int,
    val protocol: RawTouchProtocol = RawTouchProtocol.TYPE_B,
    val hasTrackingId: Boolean = true,
)
internal data class RawTouchPointer(val id: Int, val x: Float, val y: Float)
internal data class RawTouchFrame(val timeMs: Long, val action: Int, val x: Float, val y: Float,
    val pointers: List<RawTouchPointer> = listOf(RawTouchPointer(0, x, y)))

/** Discover MT touchscreens and their protocol; calibration and device numbers vary by phone. */
internal fun parseTouchDevices(capabilities: String): List<RawTouchDevice> =
    capabilities.split(Regex("(?=add device )")).mapNotNull { block ->
        if (block.contains("INPUT_PROP_POINTER")) return@mapNotNull null
        val protocol = if (block.contains("ABS_MT_SLOT")) RawTouchProtocol.TYPE_B else RawTouchProtocol.TYPE_A
        val hasTrackingId = block.contains("ABS_MT_TRACKING_ID")
        if (protocol == RawTouchProtocol.TYPE_B && !hasTrackingId) return@mapNotNull null
        val path = Regex("add device \\d+: (/dev/input/event\\d+)").find(block)?.groupValues?.get(1)
            ?: return@mapNotNull null
        fun axis(name: String): RawAxis? {
            val values = Regex("$name\\s*:\\s*value (-?\\d+), min (-?\\d+), max (-?\\d+)")
                .find(block)?.groupValues?.drop(1)?.map(String::toInt) ?: return null
            if (values[2] <= values[1]) return null
            return RawAxis(values[0], values[1], values[2])
        }
        val x = axis("ABS_MT_POSITION_X") ?: return@mapNotNull null
        val y = axis("ABS_MT_POSITION_Y") ?: return@mapNotNull null
        val slot = Regex("ABS_MT_SLOT\\s*:\\s*value (\\d+)").find(block)?.groupValues?.get(1)?.toInt() ?: 0
        RawTouchDevice(path, x, y, slot, protocol, hasTrackingId)
    }

/** Full contact frames; input is observed, never grabbed or consumed. */
internal class RawTouchParser(devices: List<RawTouchDevice>, private val width: Int,
    private val height: Int, private val rotation: Int, states: Map<String, RawTouchState> = emptyMap()) {
    private data class Slot(var x: Int, var y: Int, var trackingId: Int = -1)
    private class Device(val spec: RawTouchDevice, state: RawTouchState?) {
        var selected = state?.selectedSlot ?: spec.slot.coerceIn(0, 31)
        val slots = Array(32) { i -> state?.slots?.getOrNull(i)?.let { Slot(it.x, it.y, it.trackingId) }
            ?: Slot(spec.x.value, spec.y.value) }
        var suppressed = slots.any { it.trackingId >= 0 } || state?.contactsKnown == false
        val contacts = mutableListOf<Slot>()
        var x: Int? = null; var y: Int? = null; var tracking: Int? = null
        var touching: Boolean? = null; var separated = false; var invalid = false
        var nextAnonymousId = 0
        val previous = linkedMapOf<String, RawTouchPointer>()
        fun contact() {
            if (x != null || y != null || tracking != null) {
                if (tracking != -1) {
                    if (x == null || y == null || contacts.size >= 32) invalid = true
                    else contacts += Slot(x!!, y!!, tracking ?: 0)
                }
            }
            x = null; y = null; tracking = null
        }
        fun resetPacket() { contacts.clear(); x = null; y = null; tracking = null; separated = false; invalid = false }
    }
    private val devices = devices.associate { it.path to Device(it, states[it.path]) }
    private val eventPattern = Regex("\\[\\s*([\\d.]+)]\\s+(/dev/input/event\\d+):\\s+(EV_\\w+)\\s+(\\w+)\\s+([0-9a-fA-F]+)")
    private var activeDevice: String? = null
    fun process(line: String): RawTouchFrame? = processFrames(line).firstOrNull()
    fun processFrames(line: String): List<RawTouchFrame> {
        val match = eventPattern.find(line) ?: return emptyList()
        val (stamp, path, type, code, raw) = match.destructured
        val d = devices[path] ?: return emptyList()
        val value = raw.toLongOrNull(16)?.toInt() ?: return emptyList()
        val time = (stamp.toDoubleOrNull()?.times(1000) ?: return emptyList()).toLong()
        if (type == "EV_SYN" && code == "SYN_DROPPED") {
            d.slots.forEach { it.trackingId = -1 }; d.resetPacket(); d.touching = null
            return cancel(d, path, time)
        }
        if (d.spec.protocol == RawTouchProtocol.TYPE_A) {
            when {
                type == "EV_KEY" && code == "BTN_TOUCH" -> { d.touching = value != 0; return emptyList() }
                type == "EV_ABS" -> {
                    when (code) {
                        "ABS_MT_POSITION_X" -> d.x = value
                        "ABS_MT_POSITION_Y" -> d.y = value
                        "ABS_MT_TRACKING_ID" -> d.tracking = value
                        "ABS_PRESSURE" -> d.touching = value > 0
                    }; return emptyList()
                }
                type == "EV_SYN" && code == "SYN_MT_REPORT" -> { d.contact(); d.separated = true; return emptyList() }
            }
            if (type != "EV_SYN" || code != "SYN_REPORT") return emptyList()
            d.contact()
            if (d.invalid) { d.resetPacket(); return cancel(d, path, time) }
            if (d.contacts.isEmpty() && !d.separated && d.touching == true) return emptyList()
            d.slots.forEach { it.trackingId = -1 }
            if (d.touching != false) d.contacts.forEachIndexed { i, s -> d.slots[i] = s.copy() }
            d.resetPacket()
        } else {
            if (type == "EV_ABS") {
                if (code == "ABS_MT_SLOT") { d.selected = value.takeIf { it in 0..31 } ?: return emptyList(); return emptyList() }
                val slot = d.slots[d.selected]
                when (code) {
                    "ABS_MT_TRACKING_ID" -> slot.trackingId = value
                    "ABS_MT_POSITION_X" -> slot.x = value
                    "ABS_MT_POSITION_Y" -> slot.y = value
                }; return emptyList()
            }
            if (type != "EV_SYN" || code != "SYN_REPORT") return emptyList()
        }
        if (activeDevice != null && activeDevice != path) return emptyList()
        val contacts = d.slots.withIndex().filter { it.value.trackingId >= 0 }
        if (d.suppressed) { if (contacts.isEmpty()) d.suppressed = false; return emptyList() }
        if (contacts.size > 10) return cancel(d, path, time)
        val current = linkedMapOf<String, Pair<Float, Float>>()
        val anonymousRemaining = d.previous.toMutableMap()
        contacts.forEach { (slotIndex, slot) ->
            val xy = coordinates(d, slot)
            val key = when {
                d.spec.protocol == RawTouchProtocol.TYPE_B -> "$slotIndex:${slot.trackingId}"
                d.spec.hasTrackingId -> slot.trackingId.toString()
                else -> {
                    val nearest = anonymousRemaining.minByOrNull { (_, p) ->
                        (p.x - xy.first) * (p.x - xy.first) + (p.y - xy.second) * (p.y - xy.second)
                    }?.key
                    if (nearest != null) { anonymousRemaining.remove(nearest); nearest }
                    else "anonymous${d.nextAnonymousId++}"
                }
            }
            if (key in current) return cancel(d, path, time)
            current[key] = xy
        }
        val frames = mutableListOf<RawTouchFrame>()
        fun emit(action: Int) {
            val pointers = d.previous.values.toList()
            val primary = pointers.first()
            frames += RawTouchFrame(time, action, primary.x, primary.y, pointers)
        }
        // Update retained contacts before emitting any transition, so both hands have the same timestamp.
        var moved = false
        d.previous.toMap().forEach { (key, pointer) ->
            val xy = current[key] ?: if (d.spec.protocol == RawTouchProtocol.TYPE_B)
                coordinates(d, d.slots[key.substringBefore(':').toInt()]) else pointer.x to pointer.y
            if (pointer.x != xy.first || pointer.y != xy.second) moved = true
            d.previous[key] = pointer.copy(x = xy.first, y = xy.second)
        }
        d.previous.keys.filter { it !in current }.forEach { key ->
            val index = d.previous.keys.indexOf(key)
            emit(if (d.previous.size == 1) UP else POINTER_UP or (index shl 8))
            d.previous.remove(key)
        }
        current.forEach { (key, xy) -> if (key !in d.previous) {
            val pointerId = (0..9).first { id -> d.previous.values.none { it.id == id } }
            d.previous[key] = RawTouchPointer(pointerId, xy.first, xy.second)
            emit(if (d.previous.size == 1) DOWN else POINTER_DOWN or ((d.previous.size - 1) shl 8))
        } }
        if (frames.isEmpty() && moved && d.previous.isNotEmpty()) emit(MOVE)
        activeDevice = path.takeIf { d.previous.isNotEmpty() }
        return frames
    }
    private fun cancel(d: Device, path: String, time: Long): List<RawTouchFrame> {
        d.suppressed = true
        val pointers = d.previous.values.toList()
        d.previous.clear()
        if (activeDevice == path) activeDevice = null
        return if (pointers.isEmpty()) emptyList() else listOf(RawTouchFrame(time, CANCEL, pointers.first().x, pointers.first().y, pointers))
    }
    private fun coordinates(d: Device, slot: Slot): Pair<Float, Float> {
        val nx = (slot.x - d.spec.x.min).toFloat() / (d.spec.x.max - d.spec.x.min + 1f)
        val ny = (slot.y - d.spec.y.min).toFloat() / (d.spec.y.max - d.spec.y.min + 1f)
        val (px, py) = when (rotation) { 1 -> ny to (1f - nx); 2 -> (1f - nx) to (1f - ny); 3 -> (1f - ny) to nx; else -> nx to ny }
        return (px * width).coerceIn(0f, (width - 1).toFloat()) to (py * height).coerceIn(0f, (height - 1).toFloat())
    }
    companion object { const val DOWN = 0; const val UP = 1; const val MOVE = 2; const val CANCEL = 3; const val POINTER_DOWN = 5; const val POINTER_UP = 6 }
}
