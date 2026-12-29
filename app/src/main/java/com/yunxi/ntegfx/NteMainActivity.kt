package com.yunxi.ntegfx

import android.os.Bundle
import android.os.Build
import android.os.PowerManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.yunxi.ntegfx.ui.NteApp

class NteMainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            NteApp()
        }
    }

    override fun onResume() {
        super.onResume()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val panel = display ?: return
        val mode = panel.mode
        val peak = panel.supportedModes
            .filter { it.physicalWidth == mode.physicalWidth && it.physicalHeight == mode.physicalHeight }
            .maxOfOrNull { it.refreshRate } ?: return
        // Only hint the assistant window. Android keeps control over power and display policy.
        val preferred = if (peak > 60f && !getSystemService(PowerManager::class.java).isPowerSaveMode) peak else 0f
        val attrs = window.attributes
        if (attrs.preferredRefreshRate != preferred) {
            attrs.preferredRefreshRate = preferred
            window.attributes = attrs
        }
    }
}
