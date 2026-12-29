package com.yunxi.ntegfx.core.lsp

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.util.Log
import com.yunxi.ntegfx.data.GenshinEngine
import com.yunxi.ntegfx.data.StarRailEngine
import com.yunxi.ntegfx.data.StarRailFrameMenu
import com.yunxi.ntegfx.data.StarRailRegion
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** The explicit broadcast only requests a one-shot Messenger. Its extras
 * cannot write settings. Android supplies the calling UID on the reply. */
class StarRailFrameReceiver : BroadcastReceiver() {
    @Suppress("DEPRECATION")
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != StarRailFrameMenu.ACTION) return
        val server = StarRailRegion.OFFICIAL
        val uid = runCatching { context.packageManager.getApplicationInfo(server.pkg, 0).uid }
            .getOrNull() ?: return
        if (Build.VERSION.SDK_INT >= 34 && sentFromUid != uid) return
        val player = runCatching { intent.getParcelableExtra<Messenger>(StarRailFrameMenu.CALLBACK) }
            .getOrNull() ?: return
        val answer = CompletableDeferred<Pair<Int, Int>>()
        val endpoint = Messenger(Handler(Looper.getMainLooper()) { message ->
            if (message.what == StarRailFrameMenu.CONFIRM && message.sendingUid == uid) {
                answer.complete(message.arg1 to message.arg2)
            }
            true
        })
        val work = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                player.send(Message.obtain(null, StarRailFrameMenu.REQUEST).apply { replyTo = endpoint })
                val (choice, expected) = withTimeoutOrNull(1800) { answer.await() } ?: return@launch
                if (!StarRailFrameMenu.contains(choice) || (expected != 0 && expected !in GenshinEngine.range))
                    return@launch
                withTimeoutOrNull(2500) { XposedServices.bound.first { it.isNotEmpty() } }
                    ?: return@launch
                val service = XposedServices.query(server.pkg)?.takeIf { it.scoped == true }?.service
                    ?: return@launch
                val prefs = service.getRemotePreferences(server.prefs)
                val saved = synchronized(StarRailFrameMenu) {
                    val values = prefs.all
                    val enabled = values[StarRailFrameMenu.ENABLED] == true
                    if (!StarRailFrameMenu.canConfirm(enabled, StarRailEngine.savedRate(values), expected, choice))
                        return@synchronized false
                    prefs.edit().putInt(GenshinEngine.FPS, choice)
                        .putBoolean(StarRailEngine.EXACT_FPS, true)
                        .putInt(StarRailFrameMenu.LAST_CHOICE, choice).commit()
                }
                if (saved) revision.update { it + 1 }
                player.send(Message.obtain(null, StarRailFrameMenu.SAVED, choice, if (saved) 1 else 0))
            } catch (e: Exception) {
                Log.w("NteGfxStarRail", "In-game FPS confirmation unavailable", e)
            } finally {
                answer.cancel()
                work.finish()
            }
        }
    }

    companion object {
        private val revision = MutableStateFlow(0L)
        internal val changes = revision.asStateFlow()

        // The game and the editor share one preference group. Saving a
        // different control must not roll back an in-game selection.
        internal fun saveSettings(
            prefs: SharedPreferences,
            edit: SharedPreferences.Editor,
            enabled: Boolean,
            newFps: Int?,
        ): Int = synchronized(StarRailFrameMenu) {
            val values = prefs.all
            val fps = newFps ?: StarRailEngine.savedRate(values)
            if (newFps != null) {
                edit.putInt(GenshinEngine.FPS, fps).putBoolean(StarRailEngine.EXACT_FPS, true)
            }
            edit.putBoolean(StarRailFrameMenu.ENABLED, enabled)
            when {
                !enabled || fps == 0 -> edit.remove(StarRailFrameMenu.LAST_CHOICE)
                StarRailFrameMenu.contains(fps) -> edit.putInt(StarRailFrameMenu.LAST_CHOICE, fps)
                values[StarRailFrameMenu.ENABLED] == true -> {
                    val previous = StarRailEngine.savedRate(values)
                    if (StarRailFrameMenu.contains(previous))
                        edit.putInt(StarRailFrameMenu.LAST_CHOICE, previous)
                }
            }
            check(edit.commit())
            fps
        }

        internal fun readRate(prefs: SharedPreferences): Int = synchronized(StarRailFrameMenu) {
            val values = prefs.all
            val rate = StarRailEngine.savedRate(values)
            if (rate > 0 && values[GenshinEngine.FPS] != rate) {
                prefs.edit().putInt(GenshinEngine.FPS, rate)
                    .putBoolean(StarRailEngine.EXACT_FPS, true).commit()
            }
            rate
        }
    }
}
