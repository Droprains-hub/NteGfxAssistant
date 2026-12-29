package com.yunxi.ntegfx.silver

import android.util.Log
import android.widget.Toast
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.yunxi.ntegfx.core.lsp.LspActivation
import com.yunxi.ntegfx.core.lsp.readModuleSettings
import io.github.libxposed.service.XposedService
import com.yunxi.ntegfx.data.SilverRegion
import com.yunxi.ntegfx.ui.LocalStrings
import com.yunxi.ntegfx.ui.components.ConfigColumns
import com.yunxi.ntegfx.ui.text.DisplayText as Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Only the assistant probes su. Publish the finished result on all Silver tabs, keeping
 * the three choices intact on revocation. Never treat a Shizuku binding as a Root grant.
 */
@Composable
internal fun SilverMenuRootSync(root: Boolean, checking: Boolean, service: XposedService?) {
    LaunchedEffect(service, root, checking) {
        if (checking) return@LaunchedEffect
        val current = service ?: return@LaunchedEffect
        withContext(Dispatchers.IO) {
            runCatching {
                val prefs = current.getRemotePreferences(SilverMenuConfig.GROUP)
                if (prefs.getBoolean(SilverMenuConfig.ROOT_GRANTED, false) != root) {
                    check(prefs.edit().putBoolean(SilverMenuConfig.ROOT_GRANTED, root).commit())
                }
            }.onFailure { Log.w("NteGfxSilver", "Could not sync menu authorization", it) }
        }
    }
}

/** Keep the in-game selections separate from the assistant's manual frame cap. */
@Composable
internal fun SilverMenuControls(
    paths: SilverPaths, module: LspActivation.State?, vectorDetected: Boolean,
    root: Boolean, checking: Boolean, busy: Boolean, work: (() -> String) -> Unit,
    onAccess: (DisplayAccess?, () -> Unit) -> Unit,
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val service = module?.service
    val strings = LocalStrings.current
    var revoked by remember(root, checking) { mutableStateOf(false) }
    val authorized = root && !revoked && !checking
    val locked = !checking && !authorized
    val explainRoot: () -> Unit = {
        Toast.makeText(context, SilverMenuConfig.ROOT_REQUIRED, Toast.LENGTH_SHORT).show()
    }
    val supportsMenu = paths.region == SilverRegion.OFFICIAL && !vectorDetected
    var frameFile by remember(paths, authorized) { mutableStateOf<Result<String?>?>(null) }
    val storedFps = remember(frameFile) {
        frameFile?.map { SilverFps.current(it.orEmpty()) }?.getOrNull()
    }
    var controls by remember(service, paths.pkg, authorized, supportsMenu) { mutableStateOf<SilverControls?>(null) }
    var hint by remember(service, paths.pkg, supportsMenu) { mutableStateOf("") }
    LaunchedEffect(lifecycle, module, paths.pkg, authorized, busy, supportsMenu) {
        if (!authorized || busy) return@LaunchedEffect
        val current = service
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            frameFile = withContext(Dispatchers.IO) { runCatching { paths.fpsConfig() } }
            if (!supportsMenu) {
                controls = SilverControls.FILE_ONLY
                return@repeatOnLifecycle
            }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    check(current != null) {
                        if (module?.active == true) strings.moduleServiceMissing
                        else "请在 LSPosed 中启用助手并勾选白银之城。"
                    }
                    readModuleSettings {
                        val prefs = current.getRemotePreferences(SilverMenuConfig.GROUP)
                        SilverControls.read(prefs, authorized)
                    }
                }
            }
            controls = result.getOrNull()
            hint = when {
                result.isFailure -> (result.exceptionOrNull() as? IllegalStateException)?.message
                    ?: "无法读取游戏菜单选项，请检查 LSPosed 连接。"
                module?.active == true -> "开启后，可在游戏的「设置 → 图像」中选择对应选项。"
                else -> "请在 LSPosed 作用域中勾选白银之城，重新启动游戏。"
            }
        }
    }

    @Composable fun control(title: String, flag: Int) {
        val current = service
        val frameSwitch = flag == SilverMenuConfig.FRAME_OPTIONS
        val available = !frameSwitch || controls?.canChangeFrameOptions(storedFps) == true
        SilverSwitchCard(
            title = title,
            checked = SilverMenuConfig.activeFeatures(controls?.mask ?: 0, !locked) and flag != 0,
            enabled = authorized && supportsMenu && controls != null && available && !busy,
            onLockedClick = if (locked) explainRoot else null,
        ) { enabled ->
            if (authorized && supportsMenu && current != null && available) work {
                val prefs = current.getRemotePreferences(SilverMenuConfig.GROUP)
                val before = SilverControls.read(prefs, authorized)
                val granted = SilverRoot.authorized()
                if (granted && frameSwitch && enabled &&
                    !before.canChangeFrameOptions(SilverFps.current(paths.fpsConfig().orEmpty()))
                ) return@work ""
                val after = before.toggle(flag, enabled, granted)
                if (after == null) {
                    scope.launch { revoked = true; explainRoot() }
                    prefs.edit().putBoolean(SilverMenuConfig.ROOT_GRANTED, false).commit()
                    return@work ""
                }
                check(after.save(prefs)) { "保存失败，请检查 LSPosed 连接" }
                controls = after
                ""
            }
        }
    }

    ConfigColumns(maxColumns = 2, gap = 12.dp) { column, count ->
        if (column == 0) {
            SilverDisplay(paths, root, busy, work, topGap = false, onAccess = onAccess)
            control("拓展游戏帧率选项", SilverMenuConfig.FRAME_OPTIONS)
        }
        if (column == count - 1) {
            control("禁用动态分辨率", SilverMenuConfig.FIXED_RESOLUTION)
            control("禁用跑图锁帧", SilverMenuConfig.RUNNING_FPS)
        }
    }
    if (vectorDetected || (authorized && hint.isNotEmpty())) Text(
        if (vectorDetected) strings.vectorUnsupported else hint, Modifier.padding(top = 12.dp, start = 4.dp, end = 4.dp),
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    SilverFrameLimit(authorized, busy, controls, storedFps, frameFile?.exceptionOrNull()?.message, restoreOnly = vectorDetected) { fps ->
        if (vectorDetected && fps != 0) return@SilverFrameLimit
        val file = frameFile?.takeIf { it.isSuccess } ?: return@SilverFrameLimit
        work {
            check(SilverRoot.authorized()) { "未获得 Root 授权" }
            val prefs = if (supportsMenu) checkNotNull(service).getRemotePreferences(SilverMenuConfig.GROUP) else null
            val before = prefs?.let { SilverControls.read(it, authorized) }
            if (before?.frameOptionsEnabled == true) return@work ""
            if (fps != 0) check(LspActivation.active(context, paths.pkg)) {
                "请先在 LSPosed 中启用模块并勾选白银之城"
            }
            val updated = paths.writeFps(file.getOrThrow(), fps)
            if (prefs != null && before != null) {
                val after = before.selectManual(fps)
                check(after.save(prefs)) { "保存失败，请检查 LSPosed 连接" }
                controls = after
            }
            frameFile = Result.success(updated)
            ""
        }
    }
}
