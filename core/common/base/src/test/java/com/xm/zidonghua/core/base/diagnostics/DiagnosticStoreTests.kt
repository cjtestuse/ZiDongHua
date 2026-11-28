package com.xm.zidonghua.core.base.diagnostics

import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class DiagnosticStoreTests {
    @Test fun `the previous process checkpoint survives a restart and remains separate from current work`() = runTest {
        val dir = kotlin.io.path.createTempDirectory("diagnostic-checkpoint-").toFile()
        val dispatcher = StandardTestDispatcher(testScheduler)
        val now = System.currentTimeMillis()
        try {
            val first = DiagnosticStore(dir, dispatcher)
            first.recordCheckpoint("$now | OPERATION_ACTIVE | RUN=11 | PHASE=3\n".toByteArray())
            assertTrue(first.snapshot().any { it.name == "runtime-state.log" })
            first.close()
            val second = DiagnosticStore(dir, dispatcher)
            try {
                second.recordCheckpoint("$now | OPERATION_ACTIVE | RUN=22 | PHASE=1\n".toByteArray())
                val files = second.snapshot().associate { it.name to it.bytes.decodeToString() }
                assertTrue(files.getValue("runtime-previous.log").contains("RUN=11"))
                assertTrue(files.getValue("runtime-state.log").contains("RUN=22"))
                assertFalse(files.keys.any { it.endsWith(".tmp") })
                second.clear(); assertTrue(second.snapshot().isEmpty())
            } finally { second.close() }
        } finally { dir.deleteRecursively() }
    }

    private suspend fun testStore(block: suspend (DiagnosticStore, File) -> Unit) = coroutineScope {
        val dir = kotlin.io.path.createTempDirectory("diagnostics-test-").toFile()
        val store = DiagnosticStore(dir)
        try { block(store, dir) } finally { store.close(); dir.deleteRecursively() }
    }

    @Test fun `snapshot includes queued entries and clear removes persisted and queued data`() = runTest {
        testStore { store, _ ->
            store.record(DiagnosticEvent.RULE_STARTED, mapOf(DiagnosticMetric.COUNT to 12), null)
            assertTrue(store.snapshot().any { String(it.bytes).contains("RULE_STARTED | COUNT=12") })
            store.clear()
            assertTrue(store.snapshot().isEmpty())
        }
    }

    @Test fun `messages paths names and nested exception messages are never recorded`() = runTest {
        testStore { store, _ ->
            val privateText = "secret input 13800138000 /sdcard/private/screenshot.png user@example.com scene-name"
            val error = IllegalStateException(privateText, IOException(privateText)).apply {
                stackTrace = arrayOf(StackTraceElement("com.xm.zidonghua.Engine", "execute", "/private/path.kt", 42))
            }
            store.record(DiagnosticEvent.SESSION_FAILED, emptyMap(), error)
            val text = store.snapshot().joinToString { String(it.bytes) }
            assertTrue(text.contains("IllegalStateException"))
            assertTrue(text.contains("IOException"))
            assertTrue(text.contains("Engine.execute:42"))
            for (sensitive in listOf("secret input", "13800138000", "/sdcard", "user@example.com", "scene-name", "/private"))
                assertFalse(sensitive, text.contains(sensitive))
        }
    }

    @Test fun `rotation stays within the configured number and size of files`() = runTest {
        val dir = kotlin.io.path.createTempDirectory("diagnostic-rotation-").toFile()
        val store = DiagnosticStore(dir, StandardTestDispatcher(testScheduler), maxFileBytes = 2048, maxFiles = 2, queueCapacity = 256)
        try {
            repeat(100) { store.record(DiagnosticEvent.RULE_STARTED, mapOf(DiagnosticMetric.INDEX to it.toLong()), null) }
            val files = store.snapshot()
            assertTrue(files.size <= 2)
            assertTrue(files.all { it.bytes.size <= 2048 })
            assertTrue(files.joinToString { String(it.bytes) }.contains("INDEX=99"))
        } finally { store.close(); dir.deleteRecursively() }
    }

    @Test fun `bounded queue reports drops while retaining the latest events`() = runTest {
        val dir = kotlin.io.path.createTempDirectory("diagnostic-queue-").toFile()
        val store = DiagnosticStore(dir, StandardTestDispatcher(testScheduler), queueCapacity = 4)
        try {
            repeat(30) { store.record(DiagnosticEvent.RULE_STARTED, mapOf(DiagnosticMetric.INDEX to it.toLong()), null) }
            val text = store.snapshot().joinToString { String(it.bytes) }
            assertTrue(text.contains("LOG_ENTRIES_DROPPED | DROPPED=26"))
            assertTrue(text.contains("INDEX=29"))
            assertFalse(text.contains("INDEX=0\n"))
        } finally { store.close(); dir.deleteRecursively() }
    }

    @Test fun `retention removes old lines even if recent appends refreshed file timestamps`() = runTest {
        val dir = kotlin.io.path.createTempDirectory("diagnostic-age-").toFile()
        var time = 10_000L
        val store = DiagnosticStore(dir, StandardTestDispatcher(testScheduler), now = { time }, retentionMs = 1000)
        try {
            store.record(DiagnosticEvent.RULE_STARTED, emptyMap(), null)
            store.snapshot()
            time = 10_500
            store.record(DiagnosticEvent.RULE_STOPPED, emptyMap(), null)
            store.snapshot()
            time = 11_200
            val text = store.snapshot().joinToString { String(it.bytes) }
            assertFalse(text.contains("RULE_STARTED"))
            assertTrue(text.contains("RULE_STOPPED"))
        } finally { store.close(); dir.deleteRecursively() }
    }

    @Test fun `unrelated private files are excluded and not deleted by clear`() = runTest {
        testStore { store, dir ->
            val private = File(dir, "private.txt").apply { writeText("personal configuration") }
            store.record(DiagnosticEvent.APP_STARTED, emptyMap(), null)
            assertFalse(store.snapshot().any { it.name == private.name || String(it.bytes).contains("personal") })
            store.clear()
            assertTrue(private.exists())
        }
    }

    @Test fun `crash handler writes synchronously without including exception message`() = runTest {
        testStore { store, _ ->
            store.recordUnhandled(IllegalArgumentException("sensitive value"))
            val text = store.snapshot().joinToString { String(it.bytes) }
            assertTrue(text.contains("UNCAUGHT_EXCEPTION"))
            assertFalse(text.contains("sensitive value"))
        }
    }

    @Test fun `concurrent producers and snapshots keep complete bounded lines`() = runTest {
        testStore { store, _ ->
            coroutineScope {
                repeat(6) { launch(Dispatchers.Default) {
                    repeat(200) { store.record(DiagnosticEvent.RULE_STARTED, mapOf(DiagnosticMetric.INDEX to it.toLong()), null) }
                } }
            }
            val files = store.snapshot()
            assertTrue(files.isNotEmpty())
            for (attachment in files) for (line in String(attachment.bytes).lineSequence().filter(String::isNotEmpty))
                assertTrue(line, line.matches(Regex("[0-9]+ \\| [A-Z_]+(?: \\| [A-Z_]+=-?[0-9]+)*")))
        }
    }
}
