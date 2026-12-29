package com.yunxi.ntegfx.silver

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.material3.*
import com.yunxi.ntegfx.ui.text.DisplayText as Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.yunxi.ntegfx.ui.components.NteCard
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import com.yunxi.ntegfx.wuwa.PrivilegeManager
import com.yunxi.ntegfx.wuwa.PrivilegeState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class DisplayAccess(
    private val paths: SilverPaths,
    private val manager: PrivilegeManager?,
    private val root: Boolean,
) {
    private val project = paths.project
    private val profile = paths.profile

    internal fun run(script: String, input: ByteArray? = null): String {
        val (code, output) = when {
            manager != null -> manager.execute(script, input, 15).let { it.exitCode to it.stdout }
            root -> SilverRoot.execute(script, input?.decodeToString()).let { it.code to it.stdout }
            else -> error("请先授权 Shizuku")
        }
        check(code == 0) {
            when (code) {
                2 -> "无法读取屏幕尺寸"
                3 -> "请先退出白银之城"
                4 -> "请先启动一次当前区服的白银之城"
                5 -> "检测到其他设备档案，已保留原文件"
                6 -> "画质配置已变化，请重新读取"
                7 -> "无法安全读取或写入 UserEngine.ini，已保留原文件"
                else -> "无法访问游戏目录，请检查授权"
            }
        }
        return output
    }

    fun read(): String? {
        val value = run("""
            [ -d "$project/Saved" ] || exit 4
            [ ! -L "$project/Config" ] && [ ! -L "$profile" ] || exit 5
            if [ -e "$profile" ]; then
                [ -f "$profile" ] || exit 5
                head -c 1024 "$profile"
            else
                printf absent
            fi
        """.trimIndent())
        if (value == "absent") return null
        return checkNotNull(silverManagedWidth(value)) {
            "检测到其他设备档案，已保留原文件"
        }
    }

    fun needsUpdate(width: String): Boolean {
        return silverDisplayWidth(run("wm size"))?.let { it.toString() != width } == true
    }

    fun apply(script: ByteArray): String {
        check(run("sh -s -- ${paths.pkg} ${paths.project}", script).trim() == "修改成功") { "写入未完成" }
        return checkNotNull(read()) { "写入校验失败" }
    }

    fun restore(width: String) {
        check(read() == width) { "设备档案已变化，请重新读取" }
        run("""
            pidof "${paths.pkg}" >/dev/null && exit 3
            [ ! -L "$project/Config" ] && [ ! -L "$profile" ] || exit 5
            cmp - "$profile" >/dev/null || exit 5
            rm "$profile"
        """.trimIndent(), silverProfiles(width).toByteArray())
        check(read() == null) { "恢复校验失败" }
    }
}

@Composable
internal fun SilverDisplay(
    paths: SilverPaths, root: Boolean, busy: Boolean, work: (() -> String) -> Unit, topGap: Boolean,
    onAccess: (DisplayAccess?, () -> Unit) -> Unit,
) {
    val context = LocalContext.current
    val manager = remember(context) { PrivilegeManager(context.applicationContext, false) }
    var state by remember(manager) { mutableStateOf(manager.state) }
    var pendingEnable by remember { mutableStateOf(false) }
    var width by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var reading by remember { mutableStateOf(false) }
    DisposableEffect(manager) {
        manager.setListener { state = it }
        onDispose { manager.closePreservingUserService() }
    }
    val ready = state.isShizukuReady || root
    val access = remember(paths, root, state.isShizukuReady) {
        DisplayAccess(paths, manager.takeIf { state.isShizukuReady }, root)
    }
    LaunchedEffect(access, ready) {
        // A Root-owned legacy UserEngine.ini cannot be read via the shell identity.
        val graphicsAccess = if (root) DisplayAccess(paths, null, true) else access.takeIf { ready }
        onAccess(graphicsAccess) { manager.requestShizukuOnly() }
    }
    val config = LocalConfiguration.current
    fun enable() = access.apply(context.assets.open("silver/silver-native.sh").use { it.readBytes() })
    LaunchedEffect(access, config.screenWidthDp, config.screenHeightDp) {
        if (!ready) return@LaunchedEffect
        reading = true
        try {
            val result = withContext(Dispatchers.IO) { runCatching { access.read() } }
            width = result.getOrNull()
            error = result.exceptionOrNull()?.message
            val current = width
            if (result.isSuccess && (pendingEnable || current != null)) {
                val requested = pendingEnable
                work {
                    if (requested || (current != null && access.needsUpdate(current))) width = enable()
                    ""
                }
            }
            pendingEnable = false
        } finally {
            reading = false
        }
    }
    LaunchedEffect(state) {
        if (pendingEnable && !ready && state.shizukuStatus in listOf(
                PrivilegeState.ShizukuStatus.NOT_RUNNING, PrivilegeState.ShizukuStatus.DENIED,
                PrivilegeState.ShizukuStatus.ERROR)) {
            pendingEnable = false
            error = state.detail
        }
    }
    val checked = width != null
    val enabled = !busy && !reading
    fun toggle(turnOn: Boolean) {
        error = null
        if (!ready) {
            pendingEnable = turnOn
            manager.requestShizukuOnly()
        } else {
            work {
                if (turnOn) width = enable()
                else {
                    width?.let { access.restore(it) }
                    width = null
                }
                ""
            }
        }
    }
    if (topGap) Spacer(Modifier.height(16.dp))
    SilverSwitchCard("渲染分辨率增强", checked, enabled, error, onToggle = ::toggle)
}

@Composable
internal fun SilverSwitchCard(
    title: String, checked: Boolean, enabled: Boolean, error: String? = null,
    onLockedClick: (() -> Unit)? = null, onToggle: (Boolean) -> Unit,
) {
    NteCard(contentPadding = 0.dp) {
        // A disabled switch cannot receive taps. Let its entire row explain why it is locked.
        val action = if (onLockedClick != null && !enabled) {
            Modifier.clickable(role = Role.Button, onClickLabel = "查看授权要求", onClick = onLockedClick)
        } else {
            Modifier.toggleable(checked, enabled, Role.Switch, onValueChange = onToggle)
        }
        Row(
            Modifier.fillMaxWidth().then(action)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, Modifier.weight(1f).alpha(if (enabled) 1f else 0.46f), style = MaterialTheme.typography.bodyLarge)
            Switch(
                checked = checked, onCheckedChange = null, enabled = enabled,
                colors = SwitchDefaults.colors(
                    checkedTrackColor = MaterialTheme.colorScheme.primary,
                    checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                    // The light Aurora palette uses translucent white for outline and
                    // surfaceVariant. Use the same foreground family as the label.
                    uncheckedTrackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f),
                    uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    uncheckedBorderColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.68f),
                    disabledUncheckedTrackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f),
                    disabledUncheckedThumbColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.36f),
                    disabledUncheckedBorderColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.26f),
                )
            )
        }
        error?.let { Text(it, Modifier.padding(16.dp, 8.dp), color = MaterialTheme.colorScheme.error) }
    }
}
