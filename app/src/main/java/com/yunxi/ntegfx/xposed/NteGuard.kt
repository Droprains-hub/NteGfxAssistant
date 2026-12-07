package com.yunxi.ntegfx.xposed

import android.app.Application
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import com.yunxi.ntegfx.BuildConfig
import java.io.File

/** 在游戏主进程内记录模块心跳并显示免费的使用提示。 */
internal object NteGuard {

    private const val TAG = "NteGfxGuard"

    val PACKAGES = setOf(
        "com.hottagames.yh.laohu",
        "com.hottagames.yh.bilibili",
        "tw.com.iwplay.nte",
        "com.hottagames.nte",
        "com.pwrd.yh.laohu",
    )

    fun run(pkg: String) {
        if (!isMainProcess(pkg)) return

        val files = File("/data/user/0/$pkg/files")
        val dir = File(files, "ntegfx").apply { mkdirs() }
        heartbeat(dir, pkg)

        scheduleToasts()
    }

    private fun heartbeat(dir: File, pkg: String) {
        runCatching {
            File(dir, "module.txt").writeText(
                buildString {
                    appendLine("ts=${System.currentTimeMillis()}")
                    appendLine("pid=${android.os.Process.myPid()}")
                    appendLine("pkg=$pkg")
                    appendLine("versionCode=${BuildConfig.VERSION_CODE}")
                    appendLine("versionName=${BuildConfig.VERSION_NAME}")
                },
            )
        }
    }

    private fun scheduleToasts() {
        Thread({
            Thread.sleep(10_000L)
            toast("免费资源，禁止倒卖")
        }, "ntegfx-toast").apply { isDaemon = true }.start()
    }

    private fun toast(text: String) {
        val handler = Handler(Looper.getMainLooper())
        var tries = 0
        val runnable = object : Runnable {
            override fun run() {
                val app = runCatching {
                    Class.forName("android.app.ActivityThread")
                        .getMethod("currentApplication")
                        .invoke(null) as? Application
                }.getOrNull()
                if (app == null) {
                    if (tries++ < 100) handler.postDelayed(this, 50L)
                    return
                }
                runCatching { Toast.makeText(app, text, Toast.LENGTH_LONG).show() }
            }
        }
        handler.post(runnable)
    }

    private fun isMainProcess(pkg: String): Boolean = runCatching {
        val raw = File("/proc/self/cmdline").readBytes().toString(Charsets.UTF_8)
        raw.substringBefore('\u0000') == pkg
    }.getOrDefault(false)

    fun log(message: String) {
        runCatching { Log.i(TAG, message) }
    }
}
