package com.yunxi.ntegfx.core

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.annotation.DrawableRes
import com.yunxi.ntegfx.R

enum class LauncherIcon(@get:DrawableRes val artwork: Int, private val activityName: String) {
    A(R.drawable.app_icon, "com.yunxi.ntegfx.StickerLauncher"),
    B(R.drawable.app_icon_cat, "com.yunxi.ntegfx.MainActivity");

    private fun component(context: Context) = ComponentName(context.packageName, activityName)

    private fun isEnabled(context: Context): Boolean {
        return when (context.packageManager.getComponentEnabledSetting(component(context))) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
            PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> this == B
            else -> false
        }
    }

    fun select(context: Context) {
        val packageManager = context.packageManager
        val selected = component(context)
        val other = (if (this == A) B else A).component(context)
        val enable = PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        val disable = PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        val flags = PackageManager.DONT_KILL_APP

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.setComponentEnabledSettings(
                listOf(
                    PackageManager.ComponentEnabledSetting(selected, enable, flags),
                    PackageManager.ComponentEnabledSetting(other, disable, flags),
                ),
            )
        } else {
            // Keep a working launcher entry even if the second call is interrupted.
            val previous = packageManager.getComponentEnabledSetting(selected)
            packageManager.setComponentEnabledSetting(selected, enable, flags)
            try {
                packageManager.setComponentEnabledSetting(other, disable, flags)
            } catch (failure: RuntimeException) {
                runCatching { packageManager.setComponentEnabledSetting(selected, previous, flags) }
                    .exceptionOrNull()?.let(failure::addSuppressed)
                throw failure
            }
        }
    }

    companion object {
        fun current(context: Context): LauncherIcon {
            // Android persists the alias states across process restarts and app updates.
            val stickerEnabled = A.isEnabled(context)
            val catEnabled = B.isEnabled(context)
            val icon = if (stickerEnabled) A else B
            if (stickerEnabled == catEnabled) {
                // Recover if a legacy two-call switch was interrupted.
                icon.select(context)
            }
            return icon
        }
    }
}
