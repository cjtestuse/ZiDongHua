package com.xm.zidonghua.feature.smart.config.ui.condition

import android.content.Context
import androidx.annotation.StringRes
import com.xm.zidonghua.feature.smart.config.R

/** Presentation context only. The same ConditionSet and its evaluation semantics remain shared. */
enum class ConditionPurpose(
    @param:StringRes val title: Int,
    @param:StringRes val emptyTitle: Int,
    @param:StringRes val emptyDescription: Int,
    @param:StringRes val outcome: Int,
    val required: Boolean,
) {
    START(R.string.ux_start_conditions, R.string.ux_direct_start, R.string.ux_direct_start_hint, R.string.ux_start_outcome, false),
    WAIT(R.string.ux_wait_conditions, R.string.ux_wait_empty, R.string.ux_wait_empty_hint, R.string.ux_wait_outcome, true),
    BRANCH(R.string.ux_branch_conditions, R.string.ux_branch_empty, R.string.ux_branch_empty_hint, R.string.ux_branch_outcome, true),
    END(R.string.ux_end_conditions, R.string.ux_end_empty, R.string.ux_end_empty_hint, R.string.ux_end_outcome, true);

    fun editorTitle(context: Context, @StringRes type: Int): String =
        context.getString(R.string.ux_condition_editor_title, context.getString(title), context.getString(type))
}
