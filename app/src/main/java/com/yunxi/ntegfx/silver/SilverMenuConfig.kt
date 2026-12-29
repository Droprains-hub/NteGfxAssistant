package com.yunxi.ntegfx.silver

import android.content.SharedPreferences

// The file retains the user's custom number. Only one source may set t.MaxFPS.
// Turning the menu off goes back to stock, even if a pre-upgrade file still exists.
internal class SilverControls private constructor(val mask: Int, val manual: Boolean) {
    fun toggle(flag: Int, enabled: Boolean, authorized: Boolean): SilverControls? {
        val next = SilverMenuConfig.toggle(mask, flag, enabled, authorized) ?: return null
        return SilverControls(next, manual && flag != SilverMenuConfig.FRAME_OPTIONS)
    }

    fun selectManual(fps: Int): SilverControls {
        require(fps == 0 || fps in SilverFps.customRange)
        return SilverControls(mask and SilverMenuConfig.FRAME_OPTIONS.inv(), fps != 0)
    }

    fun activeFps(stored: Int): Int = if (manual) stored else 0

    val frameOptionsEnabled get() = mask and SilverMenuConfig.FRAME_OPTIONS != 0

    // Old files can retain a disabled fps line. Only an active cap locks the switch.
    // An unreadable file must never prevent turning the expansion off.
    fun canChangeFrameOptions(storedFps: Int?): Boolean =
        frameOptionsEnabled || (storedFps != null && activeFps(storedFps) == 0)

    fun profile(raw: Long): Long = SilverMenuConfig.withNativeFeatures(
        if (manual) raw else raw and 255L.inv(), mask,
    )

    fun replay(commands: List<String>): List<String> =
        if (manual) commands else commands.filterNot(SilverMenuConfig::isFrameCommand)

    fun save(prefs: SharedPreferences): Boolean = prefs.edit()
        .putInt(SilverMenuConfig.KEY, mask)
        .putBoolean(MANUAL, manual)
        .putBoolean(SilverMenuConfig.ROOT_GRANTED, true)
        .commit()

    companion object {
        private const val MANUAL = "manual_fps_enabled"
        val NONE = SilverControls(0, false)
        val FILE_ONLY = SilverControls(0, true)

        fun from(mask: Int, manual: Boolean, authorized: Boolean): SilverControls {
            if (!authorized || SilverMenuConfig.features(mask) != mask) return NONE
            return SilverControls(mask, manual && mask and SilverMenuConfig.FRAME_OPTIONS == 0)
        }

        fun read(prefs: SharedPreferences, authorized: Boolean = prefs.getBoolean(SilverMenuConfig.ROOT_GRANTED, false)) =
            from(prefs.getInt(SilverMenuConfig.KEY, 0), prefs.getBoolean(MANUAL, true), authorized)
    }
}

/**
 * Numeric bridge for the in-game graphics menu. 0 follows the original menu, 255
 * means uncapped. The user's console commands never cross the boundary as Lua source.
 */
internal object SilverMenuConfig {
    const val GROUP = "silver_menu_cn"
    const val KEY = "native_controls"
    const val ROOT_GRANTED = "direct_root_granted"
    const val ROOT_REQUIRED = "shizuku不支持，请授权root权限后重试"
    const val FRAME_OPTIONS = 1
    const val FIXED_RESOLUTION = 2
    const val RUNNING_FPS = 4
    private const val ALL = FRAME_OPTIONS or FIXED_RESOLUTION or RUNNING_FPS
    private const val FEATURE_SHIFT = 28
    const val UNLIMITED = 255
    private val caps = setOf(0, 30, 45, 60, 90, 120, 144, 165, UNLIMITED)
    private val setting = Regex("""^\s*([\w.]+)(?:\s*=\s*|\s+)(\S+)\s*$""")
    private fun number(value: String): Int? {
        val n = value.toDoubleOrNull() ?: return null
        return n.toInt().takeIf { it.toDouble() == n }
    }

    /** Bits 0..7 manual fps, 8..16 primary %, 17..25 secondary %, 26..27 reserved heights. */
    fun profile(commands: List<String>): Int {
        var manual = 0
        var primary = 0
        var secondary = 0
        var reserved = 0
        for (command in commands) {
            val (key, value) = setting.matchEntire(command)?.destructured ?: continue
            when (key.lowercase()) {
                "t.maxfps" -> manual = when (val fps = number(value) ?: -1) {
                    0 -> UNLIMITED
                    in 15..240 -> fps
                    else -> 0
                }
                "r.screenpercentage" -> primary = number(value)?.takeIf { it in 35..350 } ?: 0
                "r.secondaryscreenpercentage.gameviewport" -> secondary = number(value)?.takeIf { it in 35..350 } ?: 0
                "r.customscreenpercentage" -> reserved = reserved or 1
                "r.baseheightscreenpercentage" -> reserved = reserved or 2
            }
        }
        return manual or (primary shl 8) or (secondary shl 17) or (reserved shl 26)
    }

    // The low word stays compatible with the menu and the saved choices. Carry
    // the requested output width separately from the two render percentages.
    fun nativeProfile(commands: List<String>): Long {
        var width = 0
        for (command in commands) {
            val (key, value) = setting.matchEntire(command)?.destructured ?: continue
            if (key.equals("r.Mobile.DesiredResX", ignoreCase = true))
                width = number(value)?.takeIf { it in 320..16384 } ?: 0
        }
        return (width.toLong() shl 32) or profile(commands).toLong()
    }

    fun withNativeFeatures(profile: Long, value: Int): Long =
        (profile and -0x100000000L) or withFeatures(profile.toInt(), value).toLong()

    // Store permissions separately from the player's choices. Negative inputs indicate pause.
    fun features(value: Int): Int = value.takeIf { it in 0..ALL } ?: 0

    fun activeFeatures(value: Int, directRoot: Boolean): Int = if (directRoot) features(value) else 0

    fun toggle(value: Int, flag: Int, enable: Boolean, directRoot: Boolean): Int? {
        if (!directRoot || flag != FRAME_OPTIONS && flag != FIXED_RESOLUTION && flag != RUNNING_FPS) return null
        val current = features(value)
        return if (enable) current or flag else current and flag.inv()
    }

    fun withFeatures(profile: Int, value: Int): Int =
        (profile and ((1 shl FEATURE_SHIFT) - 1)) or (features(value) shl FEATURE_SHIFT)

    private fun expanded(profile: Int): Boolean =
        profile >= 0 && profile and (FRAME_OPTIONS shl FEATURE_SHIFT) != 0

    /** Bits 0..7 menu cap, 8 fixed resolution, 9 guard, 10..17 last assistant cap. */
    fun valid(state: Int): Boolean {
        val manual = state ushr 10
        return (state and 255) in caps && (manual == 0 || manual == UNLIMITED || manual in 15..240)
    }

    fun displayTarget(state: Int, profile: Int): Int? {
        if (profile < 0) return null
        val cap = if (expanded(profile)) {
            if (!valid(state)) return null
            state and 255
        } else profile and 255
        return when (cap) {
            UNLIMITED -> 240 // Request the highest available mode. UE receives t.MaxFPS 0.
            in 61..240 -> cap
            else -> null
        }
    }

    fun isFrameCommand(command: String): Boolean =
        command.trimStart().takeWhile { !it.isWhitespace() && it != '=' }.equals("t.MaxFPS", ignoreCase = true)
}
