package com.xm.zidonghua.feature.backup.data

import com.xm.zidonghua.core.database.entity.*

internal fun pauseEntity(id: Long, event: Long, duration: Long = 25) = CompleteActionEntity(
    ActionEntity(id, event, name="Pause", type=ActionType.PAUSE, pauseDuration=duration), emptyList(), emptyList())
internal fun sceneEntity(id: Long, actions: List<CompleteActionEntity> = emptyList(), conditions: List<ConditionEntity> = emptyList()) = CompleteScenario(
    ScenarioEntity(id,"Scene$id",720),
    if (actions.isEmpty()) emptyList() else listOf(CompleteEventEntity(EventEntity(id * 10, id, "Rule", 1, 0), actions, conditions)),
    emptyList())
internal fun unifiedArchive(): PersonalArchive = PersonalArchive(screenWidth=1280,screenHeight=2856,
    scenarios=listOf(sceneEntity(1,listOf(CompleteActionEntity(ActionEntity(1,10,name="Call",type=ActionType.SCENE,
        targetScenarioId=2,targetScenarioName="Scene2"),emptyList(),emptyList()))),sceneEntity(2,listOf(pauseEntity(2,20)))),
    groups=BackupGroups(listOf("Group"),mapOf("scene:1" to "Group","scene:2" to "Group")))
