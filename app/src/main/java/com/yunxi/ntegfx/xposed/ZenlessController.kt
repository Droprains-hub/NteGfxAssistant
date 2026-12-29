package com.yunxi.ntegfx.xposed

import com.yunxi.ntegfx.data.GenshinCaption

/** Called exclusively after a successful Unity render on the player thread. */
internal interface ZenlessEngine {
    fun attach(): Int
    fun targetRate(fps: Int): Int
    fun screenSize(): Long
    fun requestSize(width: Int, height: Int): Boolean
    /** Previous effective scale after verified promotion to native, or zero when unavailable. */
    fun ensureRenderScale(): Float
    fun antiFade(): Boolean
    fun replaceUid(caption: String): Boolean

    /** 0 while idle, 1 while settings are open, or a newly selected FPS value. */
    fun menu(selected: Int): Int
}

internal class ZenlessController(
    private val engine: ZenlessEngine,
    private val size: Pair<Int, Int>?,
    private val frameMenu: Boolean,
    private val antiFade: Boolean,
    private val hideUid: Boolean,
    saved: Int,
    private val peakHz: Int,
    private val save: (Int) -> Unit,
    private val display: (Int?) -> Unit,
    private val report: (String) -> Unit,
) {
    private var selected = if (frameMenu) ZenlessFrames.choice(saved) else 0
    private var requestedFps = 0
    private var menuAt = 0L
    private var fadeAt = 0L
    private var fadeApplied = false
    private var uidAt = 0L
    private var uidHidden = false
    private var unsupported = false
    private var previousVoteAt = 0L
    private var capabilities: Int? = null
    private var nextCheck = 0L
    private var nextResize = 0L
    private var scaleAt = 0L
    private var previousScale: Float? = null
    private var attempts = 0
    private var previousRate = 0
    private var previousSize = 0L
    private var stableSince: Long? = null

    fun frame(now: Long) {
        if (size == null && !frameMenu && !antiFade && !hideUid) return
        val active = capabilities ?: engine.attach().also {
            capabilities = it
            nextResize = now + 4_000
            // Wait for the first scene before resolving managed Unity classes.
            menuAt = now + 6_000
            scaleAt = menuAt
            fadeAt = menuAt
            uidAt = menuAt
            report("Unity capabilities=$it menu=$frameMenu fade=$antiFade output=$size")
        }
        if (active == 0) return
        if (frameMenu && !unsupported && active and RATE != 0 && now >= menuAt) updateMenu(now)
        if (now < nextCheck) return
        nextCheck = now + 250
        if (antiFade && now >= fadeAt) {
            val applied = engine.antiFade()
            if (applied != fadeApplied) report("Unity avatar anti-fade=$applied")
            fadeApplied = applied
            fadeAt = now + if (applied) 8_000 else 1_000
        }
        if (hideUid && now >= uidAt) {
            val hidden = engine.replaceUid(GenshinCaption.WATERMARK)
            if (hidden != uidHidden) report("Unity UID caption=$hidden")
            uidHidden = hidden
            uidAt = now + if (hidden) 500 else 250
        }
        if (requestedFps > 0 && active and RATE != 0) {
            val rate = engine.targetRate(requestedFps)
            val changed = rate != previousRate
            if (changed) report("Unity target FPS=$rate requested=$requestedFps")
            if (changed || now >= previousVoteAt + 2_000) {
                display(rate.takeIf { it == requestedFps && it > 60 })
                previousVoteAt = now
                previousRate = rate
            }
        }
        val (width, height) = size ?: return
        if (active and SCREEN == 0) return
        val current = engine.screenSize()
        val w = (current ushr 32).toInt()
        val h = current.toInt()
        if (current != previousSize) {
            report("Unity output=${w}x$h requested=${width}x$height")
            previousSize = current
        }
        if (h !in 200..8192 || w !in h..8192) {
            stableSince = null
            return
        }
        // A native-size output can still contain an upscaled 3D target. A new
        // scene may replace the active pipeline without changing the surface.
        if (now >= scaleAt) {
            scaleAt = now + 2_000
            val before = engine.ensureRenderScale()
            if (before != previousScale) {
                report(when {
                    before <= 0f -> "Unity renderScale unavailable"
                    before < 1f -> "Unity renderScale=$before -> 1.0"
                    else -> "Unity renderScale=$before"
                })
                previousScale = before
            }
        }
        if (w == width && h == height) {
            // Allow a fresh attempt after a later scene change, but never resize in a loop.
            val since = stableSince ?: now.also { stableSince = it }
            if (now - since >= 10_000) attempts = 0
            return
        }
        stableSince = null
        if (now < nextResize || attempts >= 3 || width < w || height < h) return
        nextResize = now + 4_000
        if (engine.requestSize(width, height)) {
            attempts++
            report("Unity screen request #$attempts queued ${width}x$height")
        }
    }

    private fun updateMenu(now: Long) {
        val result = engine.menu(selected)
        if (result == UNSUPPORTED) {
            requestedFps = 0
            display(null)
            unsupported = true
            report("Unity graphics menu unavailable")
            return
        }
        val next = ZenlessFrames.choice(result)
        menuAt = now + if (result == 0) 350 else 33
        if (next != 0 && next != selected) {
            selected = next
            save(next)
        }
        val target = ZenlessFrames.target(selected, peakHz)
        if (target != requestedFps) {
            requestedFps = target
            nextCheck = now
        }
    }

    companion object {
        const val UNSUPPORTED = -2
        const val RATE = 1
        const val SCREEN = 2
    }
}

/** The selected cap is scoped to Zenless. Zero keeps the native choice. */
internal object ZenlessFrames {
    const val UNLIMITED = -1

    fun choice(value: Int): Int = when (value) {
        30, 60, 90, 120, 144, 165, UNLIMITED -> value
        else -> 0
    }

    fun target(selected: Int, peakHz: Int): Int =
        if (selected == UNLIMITED) peakHz.takeIf { it in 1..999 } ?: 0 else choice(selected)
}
