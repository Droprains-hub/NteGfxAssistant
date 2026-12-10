package com.yunxi.ntegfx.xposed

import android.app.Activity
import android.app.Dialog
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.util.Log
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.yunxi.ntegfx.BuildConfig
import com.yunxi.ntegfx.core.diagnostics.EndfieldFrameRateService
import com.yunxi.ntegfx.data.AzurFpsOptions
import com.yunxi.ntegfx.data.EndfieldGraphics
import com.yunxi.ntegfx.data.EndfieldOverlayPalette
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** A small control attached to Endfield's own Activity. */
internal class EndfieldFpsOverlay(private val applyFps: (Int) -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    private var publishing = false
    private var badge: TextView? = null
    private var dialog: Dialog? = null
    private var requested = 0
    private var presentedFps: Int? = null
    private var source: String? = null
    private var samplingContext: Context? = null
    private var samplingService: Messenger? = null
    private var samplePending = false
    private var generation = 0
    private var encodedPalette: String? = null
    private var palette = DEFAULT_PALETTE
    private val expireRate = Runnable {
        presentedFps = null
        refreshReading()
    }
    private val stopIdleSampling = Runnable { stopSampling() }
    private val sampleReply = Messenger(Handler(main.looper) { message ->
        if (message.what != EndfieldFrameRateService.READING) return@Handler false
        if (samplingService == null || message.arg1 != generation || badge == null) return@Handler true
        samplePending = false
        val sampleSource = message.data.getString(EndfieldFrameRateService.SOURCE)
        if (sampleSource != source) {
            source = sampleSource
            Log.i(EndfieldGraphics.DIAGNOSTIC_TAG, "Live frame rate source=${sampleSource ?: "unavailable"}")
        }
        presentedFps = message.arg2.takeIf { it >= 0 }
        refreshReading()
        main.removeCallbacks(expireRate)
        if (presentedFps != null) main.postDelayed(expireRate, 2_500)
        true
    })
    private val samplingConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, service: IBinder) {
            if (samplingContext == null || badge == null) return
            samplingService = Messenger(service)
            requestSample()
        }

        override fun onServiceDisconnected(name: ComponentName) {
            samplingService = null
            samplePending = false
        }

        override fun onNullBinding(name: ComponentName) = stopSampling()
        override fun onBindingDied(name: ComponentName) = stopSampling()
    }

    fun show(player: View, fps: Int?, appearance: String?) {
        if (fps == null && !publishing) return
        publishing = fps != null
        main.post {
            if (fps == null) {
                detach()
                return@post
            }
            val activity = generateSequence(player.context) { (it as? ContextWrapper)?.baseContext }
                .filterIsInstance<Activity>().firstOrNull() ?: return@post
            if (activity.isFinishing || activity.isDestroyed || !player.isAttachedToWindow) return@post
            val root = activity.findViewById<FrameLayout>(android.R.id.content) ?: return@post
            requested = fps
            if (encodedPalette != appearance) {
                encodedPalette = appearance
                palette = EndfieldOverlayPalette.read(appearance) ?: DEFAULT_PALETTE
                detach()
            }
            if (badge?.parent !== root) {
                detach()
                badge = attachBadge(activity, root)
            }
            refreshReading()
            if (samplingContext == null) {
                val context = activity.applicationContext
                val intent = Intent().setClassName(BuildConfig.APPLICATION_ID, EndfieldFrameRateService::class.java.name)
                val bound = runCatching {
                    context.bindService(intent, samplingConnection, Context.BIND_AUTO_CREATE or Context.BIND_IMPORTANT)
                }.getOrDefault(false)
                if (bound) samplingContext = context
            } else {
                requestSample()
            }
            main.removeCallbacks(stopIdleSampling)
            main.postDelayed(stopIdleSampling, 4_000)
        }
    }

    private fun requestSample() {
        val service = samplingService ?: return
        if (samplePending) return
        val message = Message.obtain(null, EndfieldFrameRateService.READ, generation, 0)
        message.replyTo = sampleReply
        samplePending = runCatching { service.send(message) }.isSuccess
    }

    private fun stopSampling() {
        main.removeCallbacks(stopIdleSampling)
        samplingContext?.let { runCatching { it.unbindService(samplingConnection) } }
        samplingContext = null
        samplingService = null
        samplePending = false
        generation++
    }

    private fun refreshReading() {
        val display = presentedFps?.let { "$it FPS" } ?: "— FPS"
        badge?.apply {
            if (text.toString() != display) {
                text = display
                contentDescription = localized("实时帧率设置", "Live frame rate settings") + " · $display"
            }
        }
    }

    private fun attachBadge(activity: Activity, root: FrameLayout): TextView {
        val control = text(activity, "", 13f, palette.text).apply {
            gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setPadding(dp(15), dp(9), dp(15), dp(9))
            minimumHeight = dp(44)
            elevation = dp(8).toFloat()
            background = card(this, 22, palette.surface, palette.border)
            setOnClickListener { openEditor(activity) }
            addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(view: View) = Unit
                override fun onViewDetachedFromWindow(view: View) {
                    if (badge === view) {
                        badge = null
                        stopSampling()
                        dialog?.dismiss()
                    }
                }
            })
        }
        val params = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.END or Gravity.CENTER_VERTICAL,
        ).apply { marginEnd = control.dp(16) }
        root.addView(control, params)
        enableDrag(control, root)
        return control
    }

    private fun detach() {
        main.removeCallbacks(expireRate)
        stopSampling()
        presentedFps = null
        dialog?.dismiss()
        val oldBadge = badge
        badge = null
        (oldBadge?.parent as? ViewGroup)?.removeView(oldBadge)
    }

    private fun enableDrag(view: TextView, root: FrameLayout) {
        val touchSlop = ViewConfiguration.get(view.context).scaledTouchSlop
        var startX = 0f
        var startY = 0f
        var offsetX = 0f
        var offsetY = 0f
        var dragging = false
        view.setOnTouchListener { control, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = event.rawX
                    startY = event.rawY
                    offsetX = control.x
                    offsetY = control.y
                    dragging = false
                    control.parent.requestDisallowInterceptTouchEvent(true)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - startX
                    val dy = event.rawY - startY
                    dragging = dragging || abs(dx) > touchSlop || abs(dy) > touchSlop
                    if (dragging) {
                        control.x = (offsetX + dx).coerceIn(0f, (root.width - control.width).coerceAtLeast(0).toFloat())
                        control.y = (offsetY + dy).coerceIn(0f, (root.height - control.height).coerceAtLeast(0).toFloat())
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    control.parent?.requestDisallowInterceptTouchEvent(false)
                    if (!dragging) control.performClick()
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    control.parent?.requestDisallowInterceptTouchEvent(false)
                    true
                }
                else -> false
            }
        }
    }

    private fun openEditor(activity: Activity) {
        if (dialog != null || activity.isFinishing || activity.isDestroyed) return
        val windowDialog = Dialog(activity).apply { requestWindowFeature(Window.FEATURE_NO_TITLE) }
        val panel = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(16))
            background = card(this, 20, palette.surface, palette.border)
        }
        val title = text(activity, localized("实时帧率设置", "Live frame rate settings"), 18f, palette.text)
        title.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        title.setPadding(0, 0, 0, title.dp(14))
        panel.addView(title)
        val input = EditText(activity).apply {
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_NUMBER
            filters = arrayOf(InputFilter.LengthFilter(3))
            imeOptions = EditorInfo.IME_ACTION_DONE
            setTextColor(palette.text)
            setHintTextColor(palette.supportingText)
            contentDescription = localized("目标帧率", "Target frame rate")
            hint = "${AzurFpsOptions.MIN}–${AzurFpsOptions.MAX} FPS"
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = card(this, 12, palette.input, palette.border)
            if (requested > 0) {
                setText(requested.toString())
                setSelectAllOnFocus(true)
            }
        }
        panel.addView(input, -1, -2)
        val buttons = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dp(14), 0, 0)
        }
        fun submit() {
            val value = input.text.toString().toIntOrNull()
            if (value == null || !AzurFpsOptions.isValid(value)) {
                input.error = localized("请输入有效帧率", "Enter a valid frame rate")
                return
            }
            applyFps(value)
            windowDialog.dismiss()
        }
        val follow = action(activity, localized("跟随游戏", "Game default"), false) {
            applyFps(0)
            windowDialog.dismiss()
        }
        val apply = action(activity, localized("应用", "Apply"), true, ::submit)
        buttons.addView(follow, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = follow.dp(8) })
        buttons.addView(apply)
        panel.addView(buttons)
        input.setOnEditorActionListener { _, id, _ ->
            if (id != EditorInfo.IME_ACTION_DONE) return@setOnEditorActionListener false
            submit()
            true
        }
        windowDialog.setContentView(panel)
        windowDialog.setOnDismissListener {
            dialog = null
        }
        windowDialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        windowDialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        windowDialog.show()
        val maxWidth = (activity.findViewById<View>(android.R.id.content).width - panel.dp(32))
            .coerceAtLeast(panel.dp(220))
        windowDialog.window?.setLayout(minOf(panel.dp(334), maxWidth), ViewGroup.LayoutParams.WRAP_CONTENT)
        dialog = windowDialog
    }

    private fun text(activity: Activity, value: String, size: Float, color: Int) =
        TextView(activity).apply { text = value; textSize = size; setTextColor(color) }

    private fun action(activity: Activity, label: String, primary: Boolean, onClick: () -> Unit): TextView =
        text(activity, label, 14f, if (primary) palette.onAccent else palette.text).apply {
            gravity = Gravity.CENTER
            minimumHeight = dp(44)
            setPadding(dp(16), dp(8), dp(16), dp(8))
            background = card(this, 12, if (primary) palette.accent else palette.input, if (primary) palette.accent else palette.border)
            setOnClickListener { onClick() }
        }

    private fun card(view: View, radius: Int, fill: Int, stroke: Int) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = view.dp(radius).toFloat()
        setStroke(view.dp(1), stroke)
    }

    private fun View.dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()
    private fun localized(zh: String, en: String) = if (Locale.getDefault().language == "zh") zh else en

    private companion object {
        val DEFAULT_PALETTE = EndfieldOverlayPalette(
            surface = Color.rgb(23, 21, 39),
            input = Color.rgb(38, 33, 59),
            border = Color.rgb(75, 66, 104),
            text = Color.rgb(239, 235, 251),
            supportingText = Color.rgb(186, 177, 211),
            accent = Color.rgb(196, 181, 253),
            onAccent = Color.rgb(24, 16, 50),
        )
    }
}
