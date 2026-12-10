package com.yunxi.ntegfx.core.diagnostics

import android.app.Service
import android.content.Intent
import android.os.Handler
import android.os.HandlerThread
import android.os.Message
import android.os.Messenger
import android.os.SystemClock
import com.yunxi.ntegfx.core.root.Shell
import com.yunxi.ntegfx.data.EndfieldRegion
import kotlin.math.roundToInt

/** Read-only sampling runs under the assistant's existing root grant. */
class EndfieldFrameRateService : Service() {
    private data class Reading(val fps: Int, val source: String)
    private data class Session(
        var nextSample: Long = 0L,
        var reading: Reading? = null,
        var layer: String? = null,
        var nextLayerLookup: Long = 0L,
    )

    private val sessions = mutableMapOf<EndfieldRegion, Session>()
    private var nextPanelProbe = 0L
    private lateinit var worker: HandlerThread
    private lateinit var endpoint: Messenger

    override fun onCreate() {
        super.onCreate()
        worker = HandlerThread("ntegfx-present-fps").apply { start() }
        endpoint = Messenger(Handler(worker.looper, ::onRequest))
    }

    override fun onBind(intent: Intent) = endpoint.binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        stopSelf(startId)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        if (::worker.isInitialized) worker.quitSafely()
        super.onDestroy()
    }

    private fun onRequest(message: Message): Boolean {
        if (message.what != READ) return false
        val reply = message.replyTo ?: return true
        val region = packageManager.getPackagesForUid(message.sendingUid).orEmpty().asSequence()
            .mapNotNull(EndfieldRegion::ofPackage)
            .firstOrNull() ?: return true
        val sample = sample(region)
        val result = Message.obtain(null, READING, message.arg1, sample?.fps ?: -1)
        result.data.putString(SOURCE, sample?.source)
        runCatching { reply.send(result) }
        return true
    }

    private fun sample(region: EndfieldRegion): Reading? {
        val session = sessions.getOrPut(region) { Session() }
        val now = SystemClock.elapsedRealtime()
        if (now < session.nextSample) return session.reading
        session.nextSample = now + 900L

        session.reading = readGameLayer(region, session, now) ?: readPanel(now)
        return session.reading
    }

    private fun readPanel(now: Long): Reading? {
        if (now < nextPanelProbe) return null
        val result = Shell.runPlain("cat /sys/class/drm/sde-crtc-0/measured_fps", timeoutMs = 600L)
        val fps = PANEL_FPS.find(result.stdout)?.groupValues?.get(1)?.toDoubleOrNull()
            ?.takeIf { result.ok && it in 0.0..MAX_FPS }
        if (fps == null) nextPanelProbe = now + 60_000L
        return fps?.let { Reading(it.roundToInt(), "DRM presented") }
    }

    private fun readGameLayer(region: EndfieldRegion, session: Session, now: Long): Reading? {
        if (session.layer == null && now >= session.nextLayerLookup) {
            session.nextLayerLookup = now + 5_000L
            val list = Shell.runPlain("dumpsys -t 1 SurfaceFlinger --list", timeoutMs = 900L)
            if (list.ok) {
                session.layer = list.stdout.lineSequence()
                    .map { line ->
                        line.trim().removePrefix("RequestedLayerState{")
                            .substringBefore(" parentId=").removeSuffix("}")
                    }
                    .filter { "SurfaceView[${region.pkg}/" in it || "SurfaceView - ${region.pkg}/" in it }
                    .filterNot { it.startsWith("Background for ") || it.startsWith("Bounds for ") }
                    .maxByOrNull { layer -> if ("(BLAST)" in layer) 1 else 0 }
            }
        }

        val layer = session.layer ?: return null
        val result = Shell.runPlain("dumpsys -t 1 SurfaceFlinger --latency ${Shell.quote(layer)}", timeoutMs = 900L)
        val nowNanos = System.nanoTime()
        val times = if (result.ok) result.stdout.lineSequence().mapNotNull { line ->
            val columns = line.trim().split(WHITESPACE)
            // Column two is the actual presentation timestamp on the monotonic clock.
            if (columns.size == 3) columns[1].toLongOrNull()?.takeIf { it in 1L..nowNanos } else null
        }.distinct().sorted().toList() else emptyList()
        val newest = times.lastOrNull()
        if (newest == null || nowNanos - newest > 400_000_000L) {
            session.layer = null
            return null
        }
        // The history contains only 127 intervals. 750 ms fits even at 165 Hz.
        val window = times.dropWhile { it < newest - 750_000_000L }
        val interval = newest - window.first()
        if (interval < 250_000_000L) return null
        val fps = (window.size - 1) * 1_000_000_000.0 / interval
        return fps.takeIf { it in 0.0..MAX_FPS }?.let { Reading(it.roundToInt(), "SurfaceFlinger presented") }
    }

    companion object {
        internal const val READ = 1
        internal const val READING = 2
        internal const val SOURCE = "source"
        private const val MAX_FPS = 1_000.0
        private val PANEL_FPS = Regex("""(?:^|\s)fps\s*:\s*(\d+(?:\.\d+)?)(?:\s|$)""")
        private val WHITESPACE = Regex("""\s+""")
    }
}
