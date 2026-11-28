package com.xm.zidonghua.core.domain.model.action.intent

import android.content.Intent as AndroidIntent
import com.xm.zidonghua.core.domain.model.action.Intent

/** Simple application calls have the same entry point and task behavior as a launcher icon. */
fun Intent.toAndroidIntent(): AndroidIntent {
    val result = if (isAdvanced == false && !isBroadcast) {
        // A component without CATEGORY_LAUNCHER is not a launcher request. Some entry activities
        // finish immediately in that case. CLEAR_TOP can also destroy an application's current page.
        AndroidIntent.makeMainActivity(requireNotNull(componentName) { "No application selected" })
            .addFlags(AndroidIntent.FLAG_ACTIVITY_NEW_TASK or AndroidIntent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
    } else {
        AndroidIntent(requireNotNull(intentAction)).apply {
            flags = requireNotNull(this@toAndroidIntent.flags)
            component = componentName
            // Advanced mode exposes the same selected application. Merely opening that mode
            // must not turn its MAIN entry into a different, non-launcher request.
            if (!isBroadcast && action == AndroidIntent.ACTION_MAIN && component != null)
                addCategory(AndroidIntent.CATEGORY_LAUNCHER)
        }
    }
    extras?.forEach(result::putDomainExtra)
    return result
}
