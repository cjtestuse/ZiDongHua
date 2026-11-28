package com.xm.zidonghua.recovery

import org.json.JSONArray
import org.json.JSONObject

/** Fixed explanations only. Exception messages may contain configuration, filenames or input text. */
internal enum class StartupFailureReason {
    DATA_FORMAT, DATA_CORRUPT, STORAGE, CONFIGURATION, NATIVE_CRASH, ANR, INTERRUPTED, UNKNOWN;

    companion object {
        fun classify(error: Throwable): StartupFailureReason {
            val seen = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Throwable, Boolean>())
            var cause: Throwable? = error
            repeat(6) {
                val current = cause ?: return@repeat
                if (!seen.add(current)) return@repeat
                val type = current.javaClass.name
                val message = current.message.orEmpty()
                // Inspect in memory; never save messages, even for known Room errors.
                if (type.endsWith("SQLiteDatabaseCorruptException")) return DATA_CORRUPT
                if (type.endsWith("SQLiteFullException") || type.endsWith("SQLiteCantOpenDatabaseException") ||
                    current is java.io.IOException && (message.contains("ENOSPC") || message.contains("EACCES"))) return STORAGE
                if (message.contains("Room cannot verify the data integrity", true) ||
                    message.contains("migration", true) && message.contains("required", true) ||
                    message.contains("Migration didn't properly handle", true)) return DATA_FORMAT
                if (current is ClassCastException || type.endsWith("SerializationException") ||
                    type.endsWith("CorruptionException")) return CONFIGURATION
                cause = current.cause
            }
            return UNKNOWN
        }
    }
}

internal data class StartupFailure(
    val timestampMs: Long,
    val reason: StartupFailureReason,
    val errorType: String = "",
    val frames: List<String> = emptyList(),
    val exitReason: Int? = null,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("timestampMs", timestampMs); put("reason", reason.name)
        put("errorType", errorType); put("frames", JSONArray(frames))
        exitReason?.let { put("osExitReason", it) }
    }

    companion object {
        private val codeName = Regex("[A-Za-z_$][A-Za-z0-9_.$<>-]{0,180}")
        private val framePattern = Regex("[A-Za-z_$][A-Za-z0-9_.$<>-]{0,360}:-?[0-9]{1,10}")
        fun capture(error: Throwable, now: Long = System.currentTimeMillis()): StartupFailure {
            val seen = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Throwable, Boolean>())
            var root = error
            repeat(6) { root.cause?.takeIf { seen.add(it) }?.let { root = it } }
            return StartupFailure(
            timestampMs = now, reason = StartupFailureReason.classify(error),
            errorType = root.javaClass.name.takeIf(codeName::matches).orEmpty(),
            frames = root.stackTrace.take(8).mapNotNull { frame ->
                if (!codeName.matches(frame.className) || !codeName.matches(frame.methodName)) null
                else "${frame.className}.${frame.methodName}:${frame.lineNumber}"
            },
            )
        }
        fun fromJson(json: JSONObject): StartupFailure = StartupFailure(
            timestampMs = json.getLong("timestampMs").also { require(it > 0) },
            reason = StartupFailureReason.entries.firstOrNull { it.name == json.optString("reason") } ?: StartupFailureReason.UNKNOWN,
            errorType = json.optString("errorType").takeIf(codeName::matches).orEmpty(),
            frames = json.optJSONArray("frames")?.let { array -> (0 until minOf(8, array.length())).mapNotNull {
                array.optString(it).takeIf(framePattern::matches)
            } }.orEmpty(),
            exitReason = if (json.has("osExitReason")) json.optInt("osExitReason") else null,
        )
    }
}
