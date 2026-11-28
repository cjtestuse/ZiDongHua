package com.xm.zidonghua.feature.smart.config.domain

internal fun <T, K> moveSelection(items: List<T>, selected: Set<K>, destination: Int, key: (T) -> K): List<T> {
    val moving = items.filter { key(it) in selected }
    if (moving.isEmpty()) return items
    val remaining = items.filterNot { key(it) in selected }.toMutableList()
    remaining.addAll(destination.coerceIn(0, remaining.size), moving)
    return remaining
}
