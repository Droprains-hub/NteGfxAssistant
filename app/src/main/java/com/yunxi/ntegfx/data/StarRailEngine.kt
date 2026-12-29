package com.yunxi.ntegfx.data

internal object StarRailEngine {
    val rates = listOf(90, 120, 144, 165)
    const val EXACT_FPS = "star_rail_exact_fps"

    // Older presets used a one-frame offset. Explicit custom entries in the
    // new editor (even 91 or 121) are already exact and must not be rounded.
    fun savedRate(values: Map<String, *>): Int {
        val rate = GenshinEngine.rate(values[GenshinEngine.FPS] as? Int ?: 0)
        return if (values[EXACT_FPS] != true && (rate == 91 || rate == 121)) rate - 1 else rate
    }

    // The frame wait and the Android pacing loop must read the same target.
    // Check their field references, independently of APK version or file identity.
    const val WAIT = 0x1c4a928L
    const val COMPARE = 0x245722cL
    const val TARGET = 0x2d00b2cL
    const val CACHE = 0x2f8e37cL
    const val MODE = 0x2f8e2dcL

    fun hasFrameFields(read: (Long) -> Int): Boolean =
        field(WAIT, WAIT + 8, read) == TARGET &&
            field(COMPARE - 16, COMPARE + 4, read) == TARGET &&
            field(COMPARE, COMPARE + 8, read) == CACHE &&
            field(0x2456ff8L, 0x2457000L, read) == MODE

    /** ARM64 page-relative address followed by a 32-bit integer or scalar load. */
    private fun field(pc: Long, load: Long, read: (Long) -> Int): Long? {
        val page = read(pc)
        val op = read(load)
        if (page and 0x9f000000.toInt() != 0x90000000.toInt()) return null
        if (op and 0xfbc00000.toInt() != 0xb9400000.toInt()) return null
        if (page and 31 != (op ushr 5 and 31)) return null
        val pages = (page shl 8 shr 13 shl 2) or (page ushr 29 and 3)
        return (pc and -4096L) + pages * 4096L + (op ushr 10 and 4095) * 4
    }

    fun shouldSetRate(requested: Int, current: Int, mode: Int): Boolean =
        requested in GenshinEngine.range && requested != current &&
            current in -1..999 && mode in 0..2
}

/** Only a real menu choice changes its selection. Custom FPS targets keep
 * the previous selection without rounding 91/121 to a menu entry. */
internal object StarRailFrameMenu {
    const val ENABLED = "star_rail_frame_menu"
    const val LAST_CHOICE = "star_rail_menu_choice"
    const val ACTION = "com.yunxi.ntegfx.action.STAR_RAIL_FRAME"
    const val CALLBACK = "frame_callback"
    const val REQUEST = 0x535201
    const val CONFIRM = 0x535202
    const val SAVED = 0x535203
    const val DISABLED = -1
    fun contains(fps: Int) = fps == 30 || fps == 60 || fps == 90 || fps == 120

    fun selection(enabled: Boolean, fps: Int, previous: Int): Int = when {
        !enabled -> DISABLED
        contains(fps) -> fps
        fps > 0 && contains(previous) -> previous
        else -> 0
    }

    fun canConfirm(enabled: Boolean, current: Int, expected: Int, choice: Int): Boolean =
        enabled && current == expected && contains(choice)
}

/** Read from the active server's remote preferences at render time. Background
 * providers may have started the process long before Unity creates a player. */
internal data class StarRailProfile(
    val fps: Int,
    val resolution: EndfieldResolution,
    val pcUi: Boolean,
    val antiFade: Boolean,
    val hideUid: Boolean,
    val menuRate: Int = StarRailFrameMenu.DISABLED,
) {
    val nativeResolution get() = resolution == EndfieldResolution.NATIVE

    // Changing layouts while a page is open can leave input bindings behind.
    // Keep the presentation selected at player startup until the next launch.
    fun withLiveSettings(latest: StarRailProfile): StarRailProfile =
        if (fps == latest.fps && resolution == latest.resolution && hideUid == latest.hideUid &&
            menuRate == latest.menuRate) this
        else copy(fps = latest.fps, resolution = latest.resolution, hideUid = latest.hideUid, menuRate = latest.menuRate)

    companion object {
        fun read(values: Map<String, *>): StarRailProfile {
            val fps = StarRailEngine.savedRate(values)
            return StarRailProfile(
                fps,
                GenshinEngine.resolution(values[GenshinEngine.RES] as? String),
                values[GenshinEngine.PC_UI] == true,
                values[GenshinEngine.ANTI_FADE] == true,
                values[GenshinCaption.ENABLED] == true,
                StarRailFrameMenu.selection(values[StarRailFrameMenu.ENABLED] == true, fps,
                    values[StarRailFrameMenu.LAST_CHOICE] as? Int ?: 0),
            )
        }
    }
}

/** The three graphics dropdowns belong to the scoped player. Use stock game
 * settings until the first successful read, without locking in a layout. */
internal class StarRailSessionProfile {
    private var loaded: StarRailProfile? = null
    private val defaults = StarRailProfile.read(emptyMap<String, Any>())
    val active: StarRailProfile get() = loaded ?: defaults

    fun update(saved: StarRailProfile): Boolean {
        val next = loaded?.withLiveSettings(saved) ?: saved
        if (next == loaded) return false
        loaded = next
        return true
    }
}

/** The field may also change during game startup and loading screens.
 * Restore only the last value actually replaced by this player. */
internal class StarRailRateOverride {
    private var replaced: Int? = null
    private var written: Int? = null
    val pending get() = written != null

    fun target(requested: Int, current: Int, mode: Int): Int? {
        if (current !in -1..999 || mode !in 0..2) return null
        if (current != written) {
            replaced = null
            written = null
        }
        if (requested == 0) {
            val restore = replaced
            replaced = null
            written = null
            return restore
        }
        if (!StarRailEngine.shouldSetRate(requested, current, mode)) return null
        if (written == null) replaced = current
        written = requested
        return requested
    }
}
