package com.xm.zidonghua.feature.smart.config.ui.debug

import com.xm.zidonghua.core.domain.IRepository
import com.xm.zidonghua.core.domain.model.event.RuleEvent
import com.xm.zidonghua.core.processing.domain.SmartProcessingRepository
import com.xm.zidonghua.feature.smart.config.domain.EditionRepository
import javax.inject.Inject

class RuleDebugViewModelFactory @Inject constructor(
    private val edition: EditionRepository,
    private val processing: SmartProcessingRepository,
    private val scenarios: IRepository,
) {
    fun create(editorRule: RuleEvent? = null): RuleDebugViewModel =
        RuleDebugViewModel(edition, processing, scenarios, editorRule)
}
