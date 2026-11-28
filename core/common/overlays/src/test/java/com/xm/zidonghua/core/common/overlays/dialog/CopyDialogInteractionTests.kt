package com.xm.zidonghua.core.common.overlays.dialog

import android.app.Application
import android.view.ViewGroup
import android.view.View
import android.widget.EditText
import android.widget.TextView
import androidx.recyclerview.widget.AsyncDifferConfig
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import androidx.appcompat.view.ContextThemeWrapper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.xm.zidonghua.core.common.overlays.dialog.implementation.CopyDialog
import com.xm.zidonghua.core.ui.R
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk=[29], application=Application::class)
class CopyDialogInteractionTests {
    private class TestCopyDialog : CopyDialog(R.style.AppTheme) {
        override val titleRes = R.string.copy_selected
        override val searchHintRes = R.string.copy_selected
        override val emptyRes = R.string.copy_selected
        var copies = 0
        val queries = mutableListOf<String?>()
        var refreshCurrent: (() -> Unit)? = null
        val adapter = TestAdapter()
        fun inflate(): ViewGroup = onCreateView()
        fun select(count: Int) = setCopySelectionCount(count)
        fun render(items: List<String>, selectedCount: Int = 0, query: String? = queries.lastOrNull()) =
            submitCopyList(adapter, items, selectedCount, query)
        override fun onDialogCreated(dialog: BottomSheetDialog) = Unit
        override fun onSearchQueryChanged(newText: String?) { queries += newText; refreshCurrent?.invoke() }
        override fun onCopyClicked() { copies++ }
    }

    private class TestAdapter(val work: MutableList<Runnable> = mutableListOf()) : ListAdapter<String, RecyclerView.ViewHolder>(
        AsyncDifferConfig.Builder(object : DiffUtil.ItemCallback<String>() {
            override fun areItemsTheSame(oldItem: String, newItem: String) = oldItem == newItem
            override fun areContentsTheSame(oldItem: String, newItem: String) = oldItem == newItem
        }).setBackgroundThreadExecutor { work += it }.setMainThreadExecutor { it.run() }.build()
    ) {
        fun finishDiff() { while (work.isNotEmpty()) work.removeAt(0).run() }
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder =
            object : RecyclerView.ViewHolder(TextView(parent.context)) {}
        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) = Unit
    }

    @Test fun `opening copy without a selection keeps confirmation disabled and does not submit`() {
        val context = ContextThemeWrapper(ApplicationProvider.getApplicationContext<Application>(), R.style.AppTheme)
        val dialog = TestCopyDialog().apply { this.context = context }
        val root = dialog.inflate()
        val copy = root.findViewById<MaterialButton>(R.id.button_copy)
        assertFalse(copy.isEnabled)
        copy.performClick()
        assertEquals(0, dialog.copies)
        assertEquals(copy.contentDescription.toString(),copy.text.toString())
        assertNotNull(copy.icon)
        assertEquals(context.getString(R.string.copy_selected), copy.contentDescription)
    }

    @Test fun `copy shows selected count and deselection prevents a stale submission`() {
        val context = ContextThemeWrapper(ApplicationProvider.getApplicationContext<Application>(), R.style.AppTheme)
        val dialog = TestCopyDialog().apply { this.context = context }
        val root = dialog.inflate()
        val copy = root.findViewById<MaterialButton>(R.id.button_copy)
        dialog.select(2)
        assertTrue(copy.isEnabled)
        assertEquals(copy.contentDescription.toString(),copy.text.toString())
        assertNotNull(copy.icon)
        assertEquals(context.getString(R.string.copy_selected_count, 2), copy.contentDescription)
        copy.performClick(); assertEquals(1, dialog.copies)
        dialog.select(0)
        assertFalse(copy.isEnabled)
        copy.performClick(); assertEquals(1, dialog.copies)
    }

    @Test fun `search stays blank until input and closing restores browsing without stale copy selection`() {
        val context = ContextThemeWrapper(ApplicationProvider.getApplicationContext<Application>(), R.style.AppTheme)
        val dialog = TestCopyDialog().apply { this.context = context }
        val root = dialog.inflate()
        val content = root.findViewById<View>(com.xm.zidonghua.core.common.overlays.R.id.layout_loadable_list)
        val search = root.findViewById<MaterialButton>(R.id.button_search_cancel)
        val input = root.findViewById<EditText>(R.id.search_edit)
        val copy = root.findViewById<MaterialButton>(R.id.button_copy)
        assertEquals(View.VISIBLE, content.visibility)
        assertNull(dialog.queries.lastOrNull())
        assertNull(root.findViewById<RecyclerView>(R.id.list).itemAnimator)
        dialog.render(listOf("browse"), 2)
        search.performClick()
        assertEquals("", dialog.queries.last())
        assertEquals(View.INVISIBLE, content.visibility)
        dialog.select(2) // A late state from browsing must not re-enable confirmation.
        assertFalse(copy.isEnabled)
        dialog.render(emptyList()); dialog.adapter.finishDiff()
        input.setText("needle")
        assertEquals("needle", dialog.queries.last())
        assertEquals(View.INVISIBLE, content.visibility)
        dialog.render(listOf("needle"), 1); dialog.adapter.finishDiff()
        assertEquals(View.VISIBLE, content.visibility)
        assertTrue(copy.isEnabled)
        input.setText("needle ") // Same normalized query: no new model emission is expected.
        assertEquals(View.VISIBLE, content.visibility)
        assertTrue(copy.isEnabled)
        input.setText("   ")
        assertEquals(View.INVISIBLE, content.visibility)
        assertFalse(copy.isEnabled)
        dialog.render(emptyList()); dialog.adapter.finishDiff()
        input.setText("")
        assertEquals(View.INVISIBLE, content.visibility)
        search.performClick()
        assertNull(dialog.queries.last())
        assertEquals(View.INVISIBLE, content.visibility)
        dialog.render(listOf("browse"), 2); dialog.adapter.finishDiff()
        assertEquals(View.VISIBLE, content.visibility)
        assertEquals(View.GONE, input.visibility)
        search.performClick()
        assertEquals("", dialog.queries.last())
        assertEquals(View.INVISIBLE, content.visibility)
    }

    @Test fun `an older asynchronous diff cannot reveal rows after a newer search starts`() {
        val context = ContextThemeWrapper(ApplicationProvider.getApplicationContext<Application>(), R.style.AppTheme)
        val dialog = TestCopyDialog().apply { this.context = context }
        val root = dialog.inflate()
        val content = root.findViewById<View>(com.xm.zidonghua.core.common.overlays.R.id.layout_loadable_list)
        val input = root.findViewById<EditText>(R.id.search_edit)
        val copy = root.findViewById<MaterialButton>(R.id.button_copy)
        dialog.render(listOf("browse"))
        root.findViewById<MaterialButton>(R.id.button_search_cancel).performClick()
        input.setText("old")
        dialog.render(listOf("old"), 1)
        input.setText("new")
        dialog.render(listOf("late old state"), 1, query = "old")
        dialog.adapter.finishDiff()
        assertEquals(View.INVISIBLE, content.visibility)
        assertFalse(copy.isEnabled)
        dialog.render(listOf("new"), 1); dialog.adapter.finishDiff()
        assertEquals(View.VISIBLE, content.visibility)
        assertTrue(copy.isEnabled)
    }

    @Test fun `closing search before a model emission can reuse a matching current result`() {
        val context = ContextThemeWrapper(ApplicationProvider.getApplicationContext<Application>(), R.style.AppTheme)
        val dialog = TestCopyDialog().apply { this.context = context }
        val root = dialog.inflate()
        val content = root.findViewById<View>(com.xm.zidonghua.core.common.overlays.R.id.layout_loadable_list)
        val search = root.findViewById<MaterialButton>(R.id.button_search_cancel)
        val items = listOf("browse")
        dialog.render(items)
        // The model still holds the browsing result when open/close is coalesced.
        dialog.refreshCurrent = { dialog.render(items, query = null) }
        search.performClick()
        assertEquals(View.INVISIBLE, content.visibility)
        search.performClick()
        assertEquals(View.VISIBLE, content.visibility)
        assertEquals(items, dialog.adapter.currentList)
    }
}
