package com.yunxi.ntegfx.silver

import android.content.Intent
import android.os.SystemClock
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import com.yunxi.ntegfx.ui.text.DisplayText as Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.yunxi.ntegfx.core.lsp.LspActivation
import com.yunxi.ntegfx.ui.LocalStrings
import com.yunxi.ntegfx.ui.components.DividerThin
import com.yunxi.ntegfx.ui.components.NteCard
import com.yunxi.ntegfx.ui.config.OptionList
import com.yunxi.ntegfx.ui.config.ParamRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private fun queueCamera(paths: SilverPaths, action: SilverCamera) {
    val dir = paths.filesDir
    val path = "$dir/${SilverCamera.FILE_NAME}"
    val pid = SilverRoot.execute("pidof ${paths.pkg}").stdout.trim().toIntOrNull()
    check(pid != null && pid > 0) { "请先进入白银之城，再切回助手" }
    val request = action.encode(pid, SystemClock.elapsedRealtime())
    val result = SilverRoot.execute("""
        set -eu
        test -d $dir
        test ! -L $path
        test ! -d $path
        tmp=$(mktemp $dir/.silver-camera.XXXXXX)
        trap 'rm -f "${'$'}tmp"' EXIT
        cat > "${'$'}tmp"
        chmod 660 "${'$'}tmp"
        chown "$(stat -c '%u:%g' $dir)" "${'$'}tmp"
        test "$(pidof ${paths.pkg})" = "$pid"
        mv -f "${'$'}tmp" $path
    """.trimIndent(), request)
    check(result.ok) { "相机请求写入失败，请确认游戏仍在运行" }
}

@Composable
internal fun SilverCameraPanel(paths: SilverPaths, busy: Boolean, work: (() -> String) -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val english = LocalStrings.current.english
    var expanded by remember { mutableStateOf("") }
    var guide by remember { mutableStateOf(false) }
    var degrees by rememberSaveable { mutableIntStateOf(90) }
    val range = SilverCamera.fovRange
    val guideTitle = if (english) "Keep a photo angle" else "如何保留拍照机位"
    val actions = listOf(
        SilverCamera.FIXED to if (english) "Lock current view" else "固定当前镜头",
        SilverCamera.FOLLOW to if (english) "Restore follow camera" else "恢复跟随镜头"
    )

    fun request(action: SilverCamera) {
        expanded = ""
        work {
            check(SilverRoot.authorized()) { "未获得 Root 授权" }
            check(LspActivation.active(context, paths.pkg)) { "请先在 LSPosed 中启用模块并勾选白银之城" }
            queueCamera(paths, action)
            scope.launch(Dispatchers.Main) {
                if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@launch
                val returned = runCatching {
                    val intent = context.packageManager.getLaunchIntentForPackage(paths.pkg)
                        ?: return@runCatching false
                    context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED))
                    true
                }.getOrDefault(false)
                if (!returned) {
                    Toast.makeText(context, if (english) "Return to the game within 30 seconds" else "请在 30 秒内切回游戏", Toast.LENGTH_LONG).show()
                }
            }
            ""
        }
    }
    Spacer(Modifier.height(12.dp))
    NteCard(contentPadding = 0.dp) {
        ParamRow(if (english) "Camera lock" else "镜头锁定", if (english) "Experimental" else "实验",
            !busy, expanded == "lock", { expanded = if (expanded == "lock") "" else "lock" }, null) {
            Column {
                OptionList(actions.map { it.second }, -1, !busy) { index ->
                    request(actions[index].first)
                }
                TextButton(onClick = { guide = true }) { Text(guideTitle) }
            }
        }
        DividerThin()
        ParamRow(if (english) "Field of view" else "视野角度",
            if (expanded == "fov") "$degrees°" else "${range.first}° – ${range.last}°",
            !busy, expanded == "fov", { expanded = if (expanded == "fov") "" else "fov" }, null) {
            Column(Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
                Slider(
                    value = degrees.toFloat(),
                    onValueChange = { degrees = it.roundToInt().coerceIn(range) },
                    valueRange = range.first.toFloat()..range.last.toFloat(),
                    enabled = !busy
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(enabled = !busy, onClick = { request(SilverCamera.Fov(0)) }) {
                        Text(if (english) "Reset to default" else "恢复默认")
                    }
                    Button(enabled = !busy, onClick = { request(SilverCamera.Fov(degrees)) }) {
                        Text(if (english) "Apply $degrees°" else "应用 $degrees°")
                    }
                }
            }
        }
    }
    if (guide) {
        AlertDialog(
            onDismissRequest = { guide = false },
            title = { Text(guideTitle) },
            text = { Text(if (english)
                "In Photo mode, drag the arrows around the shutter to move the camera and swipe the scene to look around.\n\nSwitch to the assistant and lock the view. After returning to the game, wait two seconds before leaving Photo mode. Restore the follow camera to move the view again."
            else
                "在游戏拍照模式中，拖动快门外圈的箭头平移或升降镜头，滑动画面调整朝向。\n\n保持拍照模式，切回助手选择“固定当前镜头”。返回游戏后等两秒再退出拍照。需要重新转动镜头时，选择“恢复跟随镜头”。") },
            confirmButton = { TextButton(onClick = { guide = false }) { Text(if (english) "Got it" else "知道了") } }
        )
    }
}
