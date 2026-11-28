package com.xm.zidonghua.core.ui.typography

import android.content.Context
import androidx.appcompat.app.AppCompatActivity

/** Apply UI typography before inflation, preserving normal Android recreation and saved state. */
open class InterfaceDisplayActivity : AppCompatActivity() {
    private var appliedTextSize: InterfaceTextSize? = null
    private var recreationRequested = false

    override fun attachBaseContext(newBase: Context) {
        appliedTextSize = InterfaceDisplaySettings(newBase).read()
            .forOrientation(newBase.resources.configuration.orientation)
        super.attachBaseContext(newBase.withInterfaceTextSize())
    }

    override fun onResume() {
        super.onResume()
        refreshInterfaceTextSize()
    }

    fun refreshInterfaceTextSize() {
        val selected = InterfaceDisplaySettings(this).read().forOrientation(resources.configuration.orientation)
        if (appliedTextSize != selected && !recreationRequested && !isFinishing && !isDestroyed) {
            recreationRequested = true
            // Dismiss a settings dialog before recreating its host.
            window.decorView.post { if (!isFinishing && !isDestroyed) recreate() }
        }
    }
}
