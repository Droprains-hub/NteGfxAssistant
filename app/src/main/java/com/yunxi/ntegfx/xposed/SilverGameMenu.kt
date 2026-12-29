package com.yunxi.ntegfx.xposed

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.yunxi.ntegfx.silver.SilverControls
import com.yunxi.ntegfx.silver.SilverMenuConfig

internal class SilverSettingsNative {
    external fun start(saved: Int, profile: Long): Boolean
    external fun configure(profile: Long)
    external fun read(): Int
}

/** Called only from the game Activity's main thread. The engine owns the actual controls. */
internal class SilverGameMenu private constructor(
    private val native: SilverSettingsNative,
    private val prefs: SharedPreferences,
    private var saved: Int,
    private var profile: Long,
    private val readControls: () -> SilverControls,
) {
    private val handler = Handler(Looper.getMainLooper())
    private val display = UnityDisplayRate(TAG, strictFrameRate = true, preferSupportedTarget = true)
    private var state = WAITING
    private var active = false
    private var rawProfile = 0L
    private val poll = object : Runnable {
        override fun run() {
            if (!active) return
            configure(readControls())
            sync()
            if (state != UNAVAILABLE) handler.postDelayed(this, 400L)
        }
    }

    // Keep the raw file value separate. Polling a masked profile would lose its FPS
    // permanently when switching from the in-game menu back to a manual cap.
    private fun configure(controls: SilverControls, force: Boolean = false) {
        val updated = controls.profile(rawProfile)
        if (!force && updated == profile) return
        profile = updated
        native.configure(profile)
        display.request(SilverMenuConfig.displayTarget(state, profile.toInt()))
    }

    fun resume(activity: Activity, commands: List<String>) {
        if (state == UNAVAILABLE) return
        active = true
        rawProfile = SilverMenuConfig.nativeProfile(commands)
        configure(readControls(), force = true)
        display.onActivityResumed(activity)
        handler.removeCallbacks(poll)
        handler.post(poll)
    }

    fun pause(activity: Activity) {
        if (!active) return
        active = false
        handler.removeCallbacks(poll)
        native.configure(WAITING.toLong())
        sync()
        display.onActivityPaused(activity)
    }

    fun refresh(commands: List<String>, controls: SilverControls) {
        if (!active || state == UNAVAILABLE) return
        rawProfile = SilverMenuConfig.nativeProfile(commands)
        configure(controls)
        sync()
    }

    private fun sync() {
        val value = native.read()
        if (value == state || value == WAITING) return
        if (!SilverMenuConfig.valid(value)) {
            state = UNAVAILABLE
            display.request(null)
            return
        }
        state = value
        if (saved != value) {
            saved = value
            prefs.edit().putInt(PREFERENCE, value).apply()
        }
        display.request(SilverMenuConfig.displayTarget(value, profile.toInt()))
    }

    companion object {
        private const val TAG = "NteGfxSilver"
        private const val WAITING = -1
        private const val UNAVAILABLE = -2
        private const val PREFERENCE = "selection_v1"

        fun create(
            activity: Activity, module: ApplicationInfo, commands: List<String>,
            readControls: () -> SilverControls,
        ): SilverGameMenu? =
            runCatching {
                UnityNativeLoader.load(module, "libsilver_settings.so")
                val native = SilverSettingsNative()
                val prefs = activity.getSharedPreferences("ntegfx_silver_menu", Context.MODE_PRIVATE)
                val saved = prefs.getInt(PREFERENCE, 0).takeIf(SilverMenuConfig::valid) ?: 0
                val profile = readControls().profile(SilverMenuConfig.nativeProfile(commands))
                if (!native.start(saved, profile)) return null
                SilverGameMenu(native, prefs, saved, profile, readControls)
            }.onFailure {
                Log.w(TAG, "Native graphics menu unavailable. Keeping existing console settings.", it)
            }.getOrNull()
    }
}
