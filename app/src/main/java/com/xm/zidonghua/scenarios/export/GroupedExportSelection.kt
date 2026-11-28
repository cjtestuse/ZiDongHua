package com.xm.zidonghua.scenarios.export

internal data class ExportScene(val id: Long, val name: String, val group: String)
internal data class ExportGroup(val name: String, val scenes: List<ExportScene>)
internal enum class ExportCheckState { NONE, SOME, ALL }

/** One set of IDs is authoritative for scene, group and global selection. */
internal class GroupedExportSelection(scenes: List<ExportScene>, restored: Set<Long> = emptySet()) {
    val groups = scenes.distinctBy { it.id }.groupBy { it.group }
        .entries.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.key }).map { (name, values) ->
            ExportGroup(name, values.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }))
        }
    private val ids = groups.flatMap { it.scenes }.map { it.id }.toSet()
    private val selected = restored.intersect(ids).toMutableSet()
    val totalCount: Int get() = ids.size
    val selectedCount: Int get() = selected.size
    val selectedIds: List<Long> get() = groups.flatMap { it.scenes }.map { it.id }.filter { it in selected }
    fun isSelected(id: Long) = id in selected
    fun selectedCount(group: ExportGroup) = group.scenes.count { it.id in selected }
    fun state(group: ExportGroup): ExportCheckState = state(selectedCount(group), group.scenes.size)
    val state: ExportCheckState get() = state(selectedCount, totalCount)
    fun toggleScene(id: Long) { if (id in ids && !selected.add(id)) selected.remove(id) }
    fun toggleGroup(group: ExportGroup) {
        val targets = group.scenes.map { it.id }
        if (state(group) == ExportCheckState.ALL) selected.removeAll(targets.toSet()) else selected.addAll(targets)
    }
    fun toggleAll() { if (state == ExportCheckState.ALL) selected.clear() else selected.addAll(ids) }
    private fun state(count: Int, total: Int) = when {
        count == 0 -> ExportCheckState.NONE
        count == total -> ExportCheckState.ALL
        else -> ExportCheckState.SOME
    }
}
