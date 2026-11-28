package com.xm.zidonghua.feature.smart.config.ui.intent

import android.app.Application
import android.content.Intent
import android.net.Uri
import com.xm.zidonghua.core.android.intent.AndroidIntentApi
import android.content.res.Configuration
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import androidx.appcompat.view.ContextThemeWrapper
import androidx.test.core.app.ApplicationProvider
import com.xm.zidonghua.core.android.intent.getBroadcastReceptionIntentActions
import com.xm.zidonghua.core.android.intent.getStartActivityIntentActions
import com.xm.zidonghua.core.base.identifier.Identifier
import com.xm.zidonghua.core.domain.model.condition.TriggerCondition
import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.feature.smart.config.databinding.ItemIntentActionBinding
import com.xm.zidonghua.feature.smart.config.ui.common.dialogs.intent.ItemAction
import com.xm.zidonghua.feature.smart.config.ui.common.dialogs.intent.ItemIntentActionViewHolder
import com.xm.zidonghua.feature.smart.config.ui.common.dialogs.intent.IntentActionsSelectionViewModel
import com.xm.zidonghua.feature.smart.config.ui.common.formatters.actionText
import com.xm.zidonghua.feature.smart.config.ui.common.formatters.localizedBroadcastActionName
import com.xm.zidonghua.feature.smart.config.ui.common.formatters.localizedInvocationActionName
import com.xm.zidonghua.feature.smart.config.ui.common.model.condition.toUiTriggerCondition
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class, qualifiers = "zh-rCN-w360dp-h800dp-mdpi")
class IntentActionPresentationTests {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val context = ContextThemeWrapper(app, R.style.AppTheme)
    private val chinese = Regex("[\\p{IsHan}]")

    @Test fun `all available broadcast and invocation entries have Chinese names and useful descriptions`() {
        val newerActions = listOf("CREATE_NOTE", "SAFETY_CENTER", "MANAGE_UNUSED_APPS", "VIEW_PERMISSION_USAGE_FOR_PERIOD", "CREATE_REMINDER")
            .map { AndroidIntentApi("android.intent.action.$it", it, Uri.parse("https://developer.android.com/reference/android/content/Intent#ACTION_$it")) }
        val actions = getBroadcastReceptionIntentActions() + getStartActivityIntentActions() + newerActions
        assertEquals(121, actions.size)
        for (action in actions) {
            val text = requireNotNull(action.actionText()) { "Missing copy for ${action.helpUri.fragment}" }
            val title = context.getString(text.title)
            val summary = context.getString(text.summary)
            assertTrue(action.displayName, chinese.containsMatchIn(title))
            assertTrue(action.displayName, chinese.containsMatchIn(summary))
            assertTrue(action.displayName, summary.length >= 12)
            assertNotEquals(title, summary)
            assertTrue(action.value.isNotBlank())
        }
    }

    @Test fun `action aliases retain their distinct explanations and exact Android values`() {
        val actions = getStartActivityIntentActions()
        val view = actions.single { it.helpUri.fragment == "ACTION_VIEW" }
        val default = actions.single { it.helpUri.fragment == "ACTION_DEFAULT" }
        assertEquals(view.value, default.value)
        assertNotEquals(view.actionText(), default.actionText())
        assertEquals("查看内容", Intent.ACTION_VIEW.localizedInvocationActionName(context))
    }

    @Test fun `condition summaries are localized while custom identifiers are kept intact`() {
        val id = Identifier(databaseId = 1)
        val condition = TriggerCondition.OnBroadcastReceived(id, id, "Test", Intent.ACTION_SCREEN_ON)
        assertEquals("收到“屏幕点亮”事件", condition.toUiTriggerCondition(context, false).description)
        assertEquals("屏幕点亮", Intent.ACTION_SCREEN_ON.localizedBroadcastActionName(context))
        val custom = "example.app.CUSTOM_EVENT"
        assertEquals(custom, custom.localizedBroadcastActionName(context))
        assertEquals(custom, custom.localizedInvocationActionName(context))
        assertTrue(condition.copy(intentAction = custom).toUiTriggerCondition(context, false).description.contains(custom))
        assertEquals(Intent.ACTION_SCREEN_ON, condition.intentAction)
    }

    @Test fun `row radio and help clicks use the same underlying action without translating the saved value`() {
        val binding = ItemIntentActionBinding.inflate(LayoutInflater.from(context), FrameLayout(context), false)
        val selected = mutableListOf<Pair<String, Boolean>>()
        var helped: ItemAction? = null
        val holder = ItemIntentActionViewHolder(binding, { action, state -> selected += action to state }, { helped = it })
        val item = ItemAction(getBroadcastReceptionIntentActions().single { it.value == Intent.ACTION_SCREEN_ON }, true)
        holder.onBind(item)
        assertEquals("屏幕点亮", binding.actionName.text.toString())
        assertTrue(binding.actionDescription.text.toString().contains("不代表已经解锁"))
        assertTrue(binding.buttonState.isChecked)
        binding.root.performClick()
        binding.buttonState.performClick()
        assertEquals(listOf(Intent.ACTION_SCREEN_ON to false, Intent.ACTION_SCREEN_ON to false), selected)
        binding.btnHelp.performClick()
        assertEquals(item, helped)
        assertTrue(binding.btnHelp.contentDescription.toString().contains("屏幕点亮"))
        val other = ItemAction(getBroadcastReceptionIntentActions().single { it.value == Intent.ACTION_BATTERY_LOW }, false)
        holder.onBind(other)
        assertEquals("电量过低", binding.actionName.text.toString())
        assertFalse(binding.buttonState.isChecked)
        binding.btnHelp.performClick()
        assertEquals(other, helped)
        binding.root.performClick()
        assertEquals(Intent.ACTION_BATTERY_LOW to true, selected.last())
    }

    @Test fun `selection model still selects and clears raw action identifiers`() {
        val model = IntentActionsSelectionViewModel()
        model.setSelectedAction(" ${Intent.ACTION_SCREEN_ON} ")
        assertEquals(Intent.ACTION_SCREEN_ON, model.getSelectedAction())
        model.setActionSelectionState(Intent.ACTION_BATTERY_LOW, true)
        assertEquals(Intent.ACTION_BATTERY_LOW, model.getSelectedAction())
        model.setActionSelectionState(Intent.ACTION_BATTERY_LOW, false)
        assertNull(model.getSelectedAction())
    }

    @Test fun `Chinese explanations fit narrow screens and enlarged fonts without colliding with controls`() {
        val scale = 2f
        val configuration = Configuration(app.resources.configuration).apply { fontScale = scale; setLocale(Locale.SIMPLIFIED_CHINESE) }
        val themed = ContextThemeWrapper(app.createConfigurationContext(configuration), R.style.AppTheme)
        for (width in listOf(320, 360, 411)) {
            val binding = ItemIntentActionBinding.inflate(LayoutInflater.from(themed), FrameLayout(themed), false)
            val item = ItemAction(getBroadcastReceptionIntentActions().single { it.value == Intent.ACTION_LOCKED_BOOT_COMPLETED }, false)
            ItemIntentActionViewHolder(binding, { _, _ -> }, {}).onBind(item)
            binding.root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            binding.root.layout(0, 0, width, binding.root.measuredHeight)
            assertTrue("$width / $scale text and help overlap", binding.actionText.right <= binding.btnHelp.left)
            assertTrue("$width / $scale controls overlap", binding.btnHelp.right <= binding.buttonState.left)
            assertTrue(binding.buttonState.right <= width)
            assertTrue(binding.actionDescription.bottom <= binding.actionText.height)
            assertTrue(binding.actionText.bottom <= binding.root.height)
            assertTrue(binding.btnHelp.width >= 48)
            assertTrue(binding.buttonState.width >= 48)
        }
    }
}
