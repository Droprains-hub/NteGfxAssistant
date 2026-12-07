package com.yunxi.ntegfx.xposed

import android.os.Handler
import android.os.Looper
import java.util.concurrent.atomic.AtomicBoolean

/** Apply the target again when Unity changes frame-pacing mode, even if it cached the same FPS. */
internal class UnityFrameRateController(
    private val native: AzurNative,
    private val targetAddress: Long,
    private val cachedAddress: Long,
    private val modeAddress: Long,
    private val setterAddress: Long,
    private val supportsModeZero: Boolean = false,
) {
    private data class Request(val fps: Int, val mode: Int)

    private val mainHandler = Handler(Looper.getMainLooper())
    private val pending = AtomicBoolean(false)
    @Volatile private var applied: Request? = null
    @Volatile private var failed: Request? = null

    fun reset() {
        applied = null
        failed = null
    }

    fun update(fps: Int, mode: Int, isCurrent: () -> Boolean): String? {
        if (!canApply(mode)) {
            reset()
            return "engine_not_ready"
        }

        val request = Request(fps, mode)
        if (applied == request && native.readInt(targetAddress) == fps &&
            native.readInt(cachedAddress) == fps
        ) return null

        if (pending.compareAndSet(false, true)) {
            if (!mainHandler.post {
                    try {
                        if (native.readInt(modeAddress) != mode || !canApply(mode) || !isCurrent()) return@post
                        applyOnMainThread(request)
                    } finally {
                        pending.set(false)
                    }
                }
            ) pending.set(false)
        }
        return if (failed == request) "setter_failed" else "applying"
    }

    private fun canApply(mode: Int): Boolean {
        if (mode in 1..2) return true
        // Petit can keep mode 0 after its own setter initialized a valid target.
        return supportsModeZero && mode == 0 &&
            native.readInt(targetAddress) in 1..240 && native.readInt(cachedAddress) in 1..240
    }

    private fun applyOnMainThread(request: Request) {
        val fps = request.fps
        val ok = runCatching {
            val cached = native.readInt(cachedAddress)
            // A matching cache makes the setter skip frame pacing, including after a mode change.
            if (cached == fps && !native.writeInt(cachedAddress, -1)) return@runCatching false
            val called = runCatching { native.callSetTargetFrameRate(setterAddress, fps) }.getOrDefault(false)
            if (!called && cached == fps && native.readInt(cachedAddress) == -1) {
                native.writeInt(cachedAddress, cached)
            }
            called
        }.getOrDefault(false)
        if (ok) {
            applied = request
            failed = null
        } else {
            applied = null
            failed = request
        }
    }
}
