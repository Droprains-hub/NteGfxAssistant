package com.yunxi.ntegfx.xposed

import android.app.Activity
import android.app.Application
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.MotionEvent
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import java.io.File

/** One launch, one login screen. Playback never leaves the game activity. */
internal class NteLoginPlayer : Application.ActivityLifecycleCallbacks {
    private companion object {
        const val LOGIN = 2
        const val SETTINGS = 3
    }
    private external fun poll(mode: Int, hasVideo: Boolean): Int
    private val main = Handler(Looper.getMainLooper())
    private var activity: Activity? = null
    private var audio: MediaPlayer? = null
    private var video: MediaPlayer? = null
    private var videoReady = false
    private var layer: LoginBackground? = null
    private var videoFile: File? = null
    private var dismissed = false
    private var stage = 0
    @Volatile private var closed = false

    fun run(app: Application, directory: File) {
        val lines = directory.resolve("active").readLines()
        if (lines.size != 2) return
        fun media(key: String, type: String) = key.takeIf { Regex("[0-9a-f]{64}").matches(it) }
            ?.let { directory.resolve("$type-$it") }?.takeIf { it.isFile && it.length() > 0 }
        val song = media(lines[0], "audio")
        videoFile = media(lines[1], "video")
        var mode = 0
        app.registerActivityLifecycleCallbacks(this)
        try {
            // Do not disable Wwise until Android has prepared the chosen source.
            if (song != null) {
                val player = MediaPlayer()
                runCatching {
                    player.setDataSource(song.path)
                    player.isLooping = true
                    player.prepare()
                    player.setVolume(0.65f, 0.65f)
                    player.setOnErrorListener { _, _, _ -> Log.w("NteLogin", "audio failed"); true }
                    main.post { if (closed) player.release() else audio = player }
                    mode = 4
                }.onFailure { player.release() }
            }
            if (mode == 0 && videoFile == null) return
            var last = 0
            val deadline = android.os.SystemClock.elapsedRealtime() + 120_000
            while (!closed) {
                val current = poll(mode, videoFile != null)
                if (current < 0 || current == 0 && android.os.SystemClock.elapsedRealtime() > deadline) break
                if (current != last) {
                    last = current
                    Log.i("NteLogin", "stage=$current music=$mode")
                    main.post { stage = current; sync() }
                }
                Thread.sleep(when (current) { 0 -> 220L; 1 -> 450L; else -> 250L })
            }
        } finally {
            main.post {
                closed = true
                app.unregisterActivityLifecycleCallbacks(this)
                hideVideo()
                audio?.release()
                audio = null
                activity = null
                Log.i("NteLogin", "login media stopped")
            }
        }
    }

    private fun sync() {
        val game = activity
        if (closed || stage == 0 || game == null || game.isFinishing || game.isDestroyed) return
        runCatching {
            audio?.let {
                if (!it.isPlaying) {
                    it.start()
                    Log.i("NteLogin", "local audio started session=${it.audioSessionId}")
                }
            }
            // Settings shares GameActivity with login. Keep the video position
            // and music session, but let the game handle the whole screen.
            if (stage == SETTINGS) {
                layer?.visibility = View.INVISIBLE
                if (videoReady) video?.takeIf { it.isPlaying }?.pause()
                return
            }
            val file = videoFile
            if (file != null && !dismissed && layer == null) showVideo(game, file)
            layer?.login = stage == LOGIN
            layer?.visibility = View.VISIBLE
            if (videoReady) video?.takeUnless { it.isPlaying }?.start()
        }.onFailure { hideVideo(); Log.w("NteLogin", "media playback unavailable") }
    }

    private fun hideVideo() {
        val view = layer
        layer = null
        videoReady = false
        video?.release()
        video = null
        (view?.parent as? ViewGroup)?.removeView(view)
    }

    // The original game draws progress, login actions, and the age rating.
    // Fade out the local video at these controls. No imitation of game UI.
    private class LoginBackground(game: Activity, val dismiss: () -> Unit) : FrameLayout(game) {
        var login = false
            set(value) { field = value; invalidate() }
        private val erase = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT) }
        private lateinit var bottom: Shader
        private lateinit var left: Shader
        private lateinit var right: Shader

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            if (w <= 0 || h <= 0) return
            bottom = LinearGradient(0f, h*.72f, 0f, h*.86f, 0, -1, Shader.TileMode.CLAMP)
            val colors = intArrayOf(-1, -1, 0)
            left = RadialGradient(w*.046f, h*.12f, h*.165f, colors,
                floatArrayOf(0f,.54f,1f), Shader.TileMode.CLAMP)
            right = RadialGradient(w*.925f, h*.205f, h*.32f, colors,
                floatArrayOf(0f,.63f,1f), Shader.TileMode.CLAMP)
        }

        override fun dispatchDraw(canvas: Canvas) {
            if (!::bottom.isInitialized) return
            val w = width.toFloat()
            val h = height.toFloat()
            val save = canvas.saveLayer(0f, 0f, w, h, null)
            super.dispatchDraw(canvas)
            erase.shader = bottom
            canvas.drawRect(0f, h*.72f, w, h, erase)
            if (login) {
                erase.shader = left
                canvas.drawRect(0f, 0f, w*.25f, h*.4f, erase)
                erase.shader = right
                canvas.drawRect(w*.6f, 0f, w, h*.6f, erase)
            }
            canvas.restoreToCount(save)
        }

        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            // The gear opens a temporary panel. Don't mark the video dismissed.
            if (login && event.actionMasked == MotionEvent.ACTION_DOWN &&
                event.x > width*.85f && event.y < height*.103f) return false
            if (event.actionMasked == MotionEvent.ACTION_DOWN && login &&
                (event.y > height*.86f || event.x > width*.87f && event.y < height*.42f ||
                    event.x < width*.1f && event.y < height*.2f)) {
                post { dismiss() }
                return false
            }
            return super.dispatchTouchEvent(event)
        }
    }

    private fun showVideo(game: Activity, file: File) {
        val view = LoginBackground(game) { dismissed = true; hideVideo() }
        layer = view
        val screen = TextureView(game)
        view.addView(screen, FrameLayout.LayoutParams(-1, -1))
        view.contentDescription = "自定义登录视频，点击可能进入游戏"
        view.setOnClickListener { view.dismiss() }
        screen.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(texture: SurfaceTexture, w: Int, h: Int) {
                if (layer !== view) return
                runCatching {
                    val player = MediaPlayer()
                    video = player
                    val surface = Surface(texture)
                    try { player.setSurface(surface) } finally { surface.release() }
                    player.setDataSource(file.path)
                    player.setVolume(0f, 0f)
                    player.isLooping = true
                    player.setOnErrorListener { p, _, _ ->
                        if (video === p) { dismissed = true; hideVideo() }
                        true
                    }
                    player.setOnPreparedListener { p ->
                        if (video === p) {
                            videoReady = true
                            transform(p)
                            if (stage != SETTINGS) runCatching { p.start() }.onFailure { hideVideo() }
                        }
                    }
                    player.setOnInfoListener { _, what, _ ->
                        if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START)
                            Log.i("NteLogin", "video rendering")
                        false
                    }
                    player.prepareAsync()
                }.onFailure { dismissed = true; hideVideo() }
            }
            fun transform(p: MediaPlayer) {
                if (p.videoWidth <= 0 || p.videoHeight <= 0 || screen.height == 0 || screen.width == 0) return
                val ratio = p.videoWidth.toFloat() / p.videoHeight * screen.height / screen.width
                screen.setTransform(Matrix().apply {
                    setScale(maxOf(1f, ratio), maxOf(1f, 1f / ratio), screen.width/2f, screen.height/2f)
                })
            }
            override fun onSurfaceTextureSizeChanged(t: SurfaceTexture, w: Int, h: Int) {
                video?.let { runCatching { transform(it) } }
            }
            override fun onSurfaceTextureDestroyed(t: SurfaceTexture): Boolean {
                if (layer === view) { videoReady = false; video?.release(); video = null }
                return true
            }
            override fun onSurfaceTextureUpdated(t: SurfaceTexture) = Unit
        }
        game.addContentView(view, ViewGroup.LayoutParams(-1, -1))
    }

    override fun onActivityResumed(a: Activity) {
        if (a.javaClass.name == "com.epicgames.unreal.GameActivity") {
            activity = a
            sync()
        }
    }
    override fun onActivityPaused(a: Activity) {
        if (activity !== a) return
        activity = null
        runCatching { audio?.takeIf { it.isPlaying }?.pause() }
        hideVideo()
    }
    override fun onActivityDestroyed(a: Activity) {
        if (a.javaClass.name == "com.epicgames.unreal.GameActivity") closed = true
    }
    override fun onActivityCreated(a: Activity, b: Bundle?) = Unit
    override fun onActivityStarted(a: Activity) = Unit
    override fun onActivityStopped(a: Activity) = Unit
    override fun onActivitySaveInstanceState(a: Activity, b: Bundle) = Unit
}
