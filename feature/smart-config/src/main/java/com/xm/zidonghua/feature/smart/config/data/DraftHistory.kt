package com.xm.zidonghua.feature.smart.config.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Session-only, bounded history. Never changes the saved reference used for cancel/dirty checks. */
internal class DraftHistory<T>(private val limit: Int = 10) {
    private val entries = java.util.ArrayDeque<T>()
    private val available = MutableStateFlow(false)
    val canUndo: StateFlow<Boolean> = available
    @Synchronized fun record(value: T) {
        if (entries.peekLast() == value) return
        if (entries.size == limit) entries.removeFirst()
        entries.addLast(value); available.value = true
    }
    @Synchronized fun undo(): T? = entries.pollLast().also { available.value = entries.isNotEmpty() }
    @Synchronized fun checkpoint(): List<T> = entries.toList()
    @Synchronized fun restore(checkpoint: List<T>) { entries.clear(); entries.addAll(checkpoint.takeLast(limit)); available.value = entries.isNotEmpty() }
    @Synchronized fun clear() { entries.clear(); available.value = false }
}
