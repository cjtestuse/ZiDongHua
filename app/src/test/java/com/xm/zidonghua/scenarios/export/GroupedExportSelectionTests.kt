package com.xm.zidonghua.scenarios.export

import org.junit.Assert.*
import org.junit.Test

class GroupedExportSelectionTests {
    private val scenes = listOf(ExportScene(1,"A","Work"), ExportScene(2,"B","Work"), ExportScene(3,"C","Home"))
    @Test fun `scenes are grouped with stable names and selection starts empty`() {
        val model=GroupedExportSelection(scenes.reversed())
        assertEquals(listOf("Home","Work"),model.groups.map { it.name })
        assertEquals(listOf("A","B"),model.groups.last().scenes.map { it.name })
        assertEquals(ExportCheckState.NONE,model.state)
        assertTrue(model.selectedIds.isEmpty())
    }
    @Test fun `one scene makes its group partial and a group click selects then clears the whole group`() {
        val model=GroupedExportSelection(scenes)
        val work=model.groups.last()
        model.toggleScene(1)
        assertEquals(ExportCheckState.SOME,model.state(work));assertEquals(ExportCheckState.SOME,model.state)
        model.toggleGroup(work)
        assertEquals(listOf(1L,2L),model.selectedIds);assertEquals(ExportCheckState.ALL,model.state(work))
        assertEquals(ExportCheckState.SOME,model.state)
        model.toggleGroup(work)
        assertTrue(model.selectedIds.isEmpty());assertEquals(ExportCheckState.NONE,model.state(work))
    }
    @Test fun `global selection and independent groups share one authoritative set`() {
        val model=GroupedExportSelection(scenes)
        model.toggleGroup(model.groups.first());assertEquals(listOf(3L),model.selectedIds)
        model.toggleAll();assertEquals(3,model.selectedCount);assertEquals(ExportCheckState.ALL,model.state)
        model.toggleScene(2);assertEquals(ExportCheckState.SOME,model.state(model.groups.last()))
        assertEquals(setOf(1L,3L),model.selectedIds.toSet())
        model.toggleAll();assertEquals(3,model.selectedCount)
        model.toggleAll();assertEquals(0,model.selectedCount)
    }
    @Test fun `restored selection retains IDs and discards deleted scenes without adding any`() {
        val model=GroupedExportSelection(scenes, setOf(2,3,90))
        assertEquals(setOf(2L,3L),model.selectedIds.toSet())
        assertEquals(ExportCheckState.SOME,model.state(model.groups.last()))
        model.toggleScene(90);assertEquals(2,model.selectedCount)
    }
    @Test fun `case similar group names never lose candidates and duplicate IDs never export twice`() {
        val model=GroupedExportSelection(scenes+ExportScene(4,"D","work")+scenes.first())
        model.toggleAll()
        assertEquals(4,model.totalCount);assertEquals(setOf(1L,2L,3L,4L),model.selectedIds.toSet())
        assertEquals(4,model.selectedIds.size)
    }
    @Test fun `empty selection cannot imply an all scenes request`() {
        val model=GroupedExportSelection(emptyList())
        model.toggleAll();assertEquals(ExportCheckState.NONE,model.state);assertTrue(model.selectedIds.isEmpty())
    }
}
