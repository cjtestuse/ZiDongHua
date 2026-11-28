package com.xm.zidonghua.core.ui

import android.app.Application
import android.content.res.Configuration
import android.view.LayoutInflater
import android.view.View
import androidx.appcompat.view.ContextThemeWrapper
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.test.core.app.ApplicationProvider
import com.xm.zidonghua.core.ui.databinding.IncludeDialogNavigationTopBarBinding
import java.lang.invoke.MethodHandles
import java.lang.invoke.MethodType
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk=[29],application=Application::class)
class SharedEditorBindingTests {
    @Test fun `shared header keeps the root method descriptor used by compiled consumers`() {
        val context=ContextThemeWrapper(ApplicationProvider.getApplicationContext<Application>(),R.style.AppTheme)
        val binding=IncludeDialogNavigationTopBarBinding.inflate(LayoutInflater.from(context))
        // A return type is part of the JVM method descriptor. A view-only rearrangement
        // must not invalidate a consumer compiled against the original binding API.
        val getRoot=MethodHandles.publicLookup().findVirtual(IncludeDialogNavigationTopBarBinding::class.java,
            "getRoot",MethodType.methodType(ConstraintLayout::class.java))
        assertSame(binding.root,getRoot.invokeWithArguments(binding))
    }
    @Test fun `delete shares the save row without reserving a second row across phone sizes and fonts`() {
        val app=ApplicationProvider.getApplicationContext<Application>()
        for(width in listOf(320,360,427,640)) for(scale in listOf(1f,1.3f,1.6f)) {
            val config=Configuration(app.resources.configuration).apply {fontScale=scale}
            val context=ContextThemeWrapper(app.createConfigurationContext(config),R.style.AppTheme)
            val b=IncludeDialogNavigationTopBarBinding.inflate(LayoutInflater.from(context))
            b.dialogTitle.text="等待"
            b.buttonSave.visibility=View.VISIBLE;b.buttonDelete.visibility=View.VISIBLE
            b.root.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(480,View.MeasureSpec.AT_MOST))
            b.root.layout(0,0,b.root.measuredWidth,b.root.measuredHeight)
            fun rect(v:View)=android.graphics.Rect(0,0,v.width,v.height).also {b.root.offsetDescendantRectToMyCoords(v,it)}
            assertTrue("A lone delete button still consumes a separate row",b.root.height<=80)
            val delete=rect(b.buttonDelete);val save=rect(b.buttonSave);val title=rect(b.dialogTitle)
            assertTrue(title.width()>0);assertTrue(title.right<=delete.left);assertTrue(delete.right<=save.left)
            assertEquals(save.centerY(),delete.centerY())
            assertTrue(delete.width()>=48 && delete.height()>=48)
            assertTrue(b.buttonDelete.text.isNullOrBlank());assertFalse(b.buttonDelete.contentDescription.isNullOrBlank())
        }
    }
}
