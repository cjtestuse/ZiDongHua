package com.xm.zidonghua.scenarios.export

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import androidx.appcompat.view.ContextThemeWrapper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.test.core.app.ApplicationProvider
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.textview.MaterialTextView
import com.xm.zidonghua.R
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[29],application=Application::class,qualifiers="w640dp-h360dp-mdpi")
class ExportSelectionLayoutTests {
    @Test fun `short viewport keeps the fixed footer visible and lets the scene list scroll`() {
        val context=ContextThemeWrapper(ApplicationProvider.getApplicationContext<Application>(),R.style.AppTheme)
        val body=ExportSelectionContent(context).apply {orientation=LinearLayout.VERTICAL}
        body.addView(MaterialCheckBox(context).apply {text="Select all";minHeight=48},LinearLayout.LayoutParams(-1,-2))
        val model=GroupedExportSelection((1..30).map {ExportScene(it.toLong(),"Scene $it","Group")})
        val list=(LayoutInflater.from(context).inflate(R.layout.grouped_export_list,body,false) as ExportSceneList).apply {
            layoutManager=LinearLayoutManager(context);adapter=ExportSelectionAdapter(model,{})
        }
        body.addView(list,LinearLayout.LayoutParams(-1,-2))
        val footer=MaterialTextView(context).apply {setText(R.string.export_dependency_hint);setTextAppearance(R.style.AppTheme_Type_BodySmall);setPadding(0,8,0,4)}
        body.addView(footer,LinearLayout.LayoutParams(-1,-2))
        body.measure(View.MeasureSpec.makeMeasureSpec(320,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(180,View.MeasureSpec.AT_MOST))
        body.layout(0,0,body.measuredWidth,body.measuredHeight)
        assertTrue("Footer must be visible inside the dialog content",footer.bottom<=body.height)
        assertTrue(footer.height>0)
        assertTrue("A scrollable part of the list must remain usable",list.height>=48)
        assertTrue(list.height<30*48)
        assertTrue(list.isVerticalScrollBarEnabled)
        assertFalse(list.isScrollbarFadingEnabled)
        val bitmap=Bitmap.createBitmap(body.width,body.height,Bitmap.Config.ARGB_8888)
        try {body.draw(Canvas(bitmap))} finally {bitmap.recycle()}
    }
}
