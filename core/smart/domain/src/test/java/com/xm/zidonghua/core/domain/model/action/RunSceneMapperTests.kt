package com.xm.zidonghua.core.domain.model.action

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.database.entity.*
import com.xm.zidonghua.core.domain.model.action.mapper.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk=[29])
class RunSceneMapperTests {
    private val macro=RunScene(Identifier(databaseId=9),Identifier(databaseId=3),"Execute",2,Identifier(databaseId=71),"Reusable")
    @Test fun `database mapping preserves target and action metadata`() {
        val entity=macro.toEntity()
        assertEquals(ActionType.SCENE,entity.type)
        assertEquals(71L,entity.targetScenarioId)
        assertEquals(macro,CompleteActionEntity(entity,emptyList(),emptyList()).toDomain())
    }
    @Test fun `clean copied action ids keep external macro database identifier`() {
        val copy=CompleteActionEntity(macro.toEntity(),emptyList(),emptyList()).toDomain(cleanIds=true) as RunScene
        assertEquals(71L,copy.targetScenarioId!!.databaseId)
        assertEquals(macro.targetScenarioId,copy.targetScenarioId)
        assertNotEquals(macro.id,copy.id)
        assertNotEquals(macro.eventId,copy.eventId)
    }
    @Test fun `unselected and invalid macro identifiers cannot save`() {
        assertFalse(macro.copy(targetScenarioId=null).isComplete())
        assertFalse(macro.copy(targetScenarioId=Identifier(tempId=71)).isComplete())
        assertFalse(macro.copy(targetScenarioName=" ").isComplete())
        assertFalse(macro.copy(name=" ").isComplete())
        assertTrue(macro.isComplete())
    }
    @Test fun `deep copy preserves null instead of literal null name`() {
        val draft=macro.copy(name=null,targetScenarioId=null,targetScenarioName=null)
        assertEquals(draft,draft.deepCopy())
        assertNull(draft.deepCopy().name)
    }
}
