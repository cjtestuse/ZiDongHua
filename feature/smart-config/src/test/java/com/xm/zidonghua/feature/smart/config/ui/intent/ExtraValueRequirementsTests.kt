package com.xm.zidonghua.feature.smart.config.ui.intent

import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.model.action.intent.IntentExtra
import com.xm.zidonghua.feature.smart.config.domain.EditionRepository
import com.xm.zidonghua.feature.smart.config.domain.model.EditedElementState
import com.xm.zidonghua.feature.smart.config.domain.model.IEditionState
import com.xm.zidonghua.feature.smart.config.ui.action.intent.extras.ExtraConfigModel
import com.xm.zidonghua.feature.smart.config.ui.action.intent.extras.ExtraValueInputState
import io.mockk.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class ExtraValueRequirementsTests {
    private fun model(value:Any?):ExtraConfigModel {
        val id=Identifier(tempId=1)
        val extra=IntentExtra<Any>(id,id,"key",value)
        val state=mockk<IEditionState> { every {editedIntentExtraState} returns flowOf(EditedElementState<IntentExtra<out Any>>(extra,true,extra.isComplete())) }
        return ExtraConfigModel(mockk<EditionRepository> {
            every {editionState} returns state
            every {isEditingIntentExtra} returns flowOf(true)
        })
    }
    @Test fun `unset boolean is distinguished from an explicit false and true without creating a default value`()=runTest {
        assertFalse((model(null).valueInputState.first() as ExtraValueInputState.BooleanInputTypeSelected).isSet)
        for(value in listOf(false,true)) {
            assertTrue((model(value).valueInputState.first() as ExtraValueInputState.BooleanInputTypeSelected).isSet)
        }
    }
    @Test fun `empty string stays an intentional valid value rather than becoming a required number`()=runTest {
        val state=model("").valueInputState.first() as ExtraValueInputState.TextInputTypeSelected
        assertTrue(state.value is String);assertEquals("",state.valueStr)
    }
}
