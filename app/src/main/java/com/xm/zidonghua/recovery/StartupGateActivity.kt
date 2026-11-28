package com.xm.zidonghua.recovery

import android.content.Intent
import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.xm.zidonghua.ComponentConfig
import com.xm.zidonghua.R
import com.xm.zidonghua.core.ui.utils.applySafeDrawingInsets
import kotlinx.coroutines.launch

/** A small main-process entry which never inflates the scene UI before its data is readable. */
class StartupGateActivity : AppCompatActivity() {
    private var dispatched = false
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_startup_gate)
        findViewById<android.view.View>(R.id.startup_root).applySafeDrawingInsets()
        findViewById<android.view.View>(R.id.startup_recovery).setOnClickListener { showRecovery() }
        lifecycleScope.launch {
            val ready = StartupReadiness.prepare(applicationContext)
            if (dispatched || isFinishing) return@launch
            dispatched = true
            if (ready) startActivity(Intent().setComponent(android.content.ComponentName(packageName,
                ComponentConfig.scenarioActivity.className)).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            else StartupRecoveryActivity.open(this@StartupGateActivity, StartupFailureReason.UNKNOWN)
            finish()
        }
    }

    private fun showRecovery() {
        if (dispatched) return
        dispatched = true
        StartupRecoveryActivity.open(this, StartupFailureReason.INTERRUPTED)
        finish()
    }
}
