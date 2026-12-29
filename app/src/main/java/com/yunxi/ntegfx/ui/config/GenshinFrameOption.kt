package com.yunxi.ntegfx.ui.config

import android.app.Application
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.yunxi.ntegfx.core.root.GenshinResourceFile.Frames
import com.yunxi.ntegfx.core.root.GenshinResources
import com.yunxi.ntegfx.ui.AppViewModel
import com.yunxi.ntegfx.ui.LocalStrings
import com.yunxi.ntegfx.ui.text.DisplayText as Text
import com.yunxi.ntegfx.wuwa.PrivilegeManager
import com.yunxi.ntegfx.wuwa.PrivilegeState.ShizukuStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class GenshinAccess(app: Application) : AndroidViewModel(app) {
    val permissions = PrivilegeManager(app, false)
    var state by mutableStateOf(permissions.state)
        private set

    init { permissions.setListener { state = it } }
    override fun onCleared() = permissions.closePreservingUserService()
}

/** The resource switch shares the page's save/reset actions, but needs no module service. */
internal class GenshinFrameOption(
    private val resources: GenshinResources,
    val access: GenshinAccess,
    private val vm: AppViewModel,
) {
    private var saved by mutableStateOf<Frames?>(null)
    private var resetSize by mutableStateOf(false)
    var checked by mutableStateOf(false)
    var reading by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    var reload by mutableIntStateOf(0)
    val shizuku get() = access.permissions.takeIf { access.state.isShizukuReady }
    val ready get() = shizuku != null || vm.root.granted
    val writable get() = ready && saved != null && !reading
    val changed get() = saved?.let { checked != it.menu120 || resetSize } == true
    val canReset get() = writable && (checked || (!resetSize && saved?.canRestoreSize == true))

    fun reset() {
        if (!writable) return
        checked = false
        resetSize = saved?.canRestoreSize == true
    }

    private fun accept(value: Frames) {
        saved = value
        checked = value.menu120
        resetSize = false
        failed = false
    }

    fun invalidate() {
        saved = null
        checked = false
        resetSize = false
        failed = true
    }

    suspend fun read() {
        val manager = shizuku
        reading = true
        try {
            accept(withContext(Dispatchers.IO) { resources.read(manager) })
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            invalidate()
        } finally {
            reading = false
        }
    }

    suspend fun save(commitModule: () -> Unit) {
        check(writable)
        val manager = shizuku
        val previous = checkNotNull(saved)
        val enabled = checked
        val reset = resetSize
        accept(withContext(Dispatchers.IO) {
            resources.saveFrames(manager, previous, enabled, reset, commitModule)
        })
    }
}

@Composable
internal fun rememberGenshinFrameOption(
    vm: AppViewModel, resources: GenshinResources, busy: Boolean,
): GenshinFrameOption {
    val access: GenshinAccess = viewModel()
    val option = remember(resources, access, vm) { GenshinFrameOption(resources, access, vm) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val blocked = LocalVersionBlocked.current
    val saving by rememberUpdatedState(busy)
    LaunchedEffect(lifecycle, blocked, access) {
        if (!blocked) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            access.permissions.observeShizuku()
        }
    }
    LaunchedEffect(lifecycle, blocked, option, option.ready, option.shizuku, option.reload) {
        if (blocked || !option.ready) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            if (!saving && !option.changed) option.read()
        }
    }
    return option
}

@Composable
internal fun GenshinFrameCard(option: GenshinFrameOption, busy: Boolean, clearError: () -> Unit) {
    val strings = LocalStrings.current
    if (!option.ready && !LocalVersionBlocked.current) {
        TextButton(
            onClick = { option.access.permissions.requestShizukuOnly() },
            enabled = !busy && option.access.state.shizukuStatus != ShizukuStatus.CONNECTING,
        ) {
            Text(if (strings.english) "Check and request access" else "重新检测并申请授权")
        }
    } else if (option.failed) {
        TextButton(onClick = {
            clearError()
            option.reload++
        }, enabled = !busy && !option.reading) {
            Text(strings.tapToRetry)
        }
    }
    if (option.reading || (busy && option.changed)) LinearProgressIndicator(Modifier.fillMaxWidth())
    GenshinSwitchCard(
        if (strings.english) "Unlock 120 FPS in game (No Root)" else "解锁游戏内120帧（免 Root）",
        option.checked, option.writable && !busy,
    ) {
        option.checked = it
        clearError()
    }
}
