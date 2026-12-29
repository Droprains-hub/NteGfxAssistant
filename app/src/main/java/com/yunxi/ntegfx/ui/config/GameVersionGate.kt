package com.yunxi.ntegfx.ui.config

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.yunxi.ntegfx.data.GameVersionRule
import com.yunxi.ntegfx.ui.AppViewModel
import com.yunxi.ntegfx.ui.LocalStrings

internal val LocalVersionBlocked = compositionLocalOf { false }

@Composable
internal fun GameVersionScope(vm: AppViewModel, page: Modifier, content: @Composable () -> Unit) {
    val blocked = versionBlocked(vm)
    key(blocked) {
        CompositionLocalProvider(LocalVersionBlocked provides blocked) {
            Box(page) { content() }
        }
    }
}

@Composable
private fun versionBlocked(vm: AppViewModel): Boolean {
    val pkg = vm.activePackage
    val rule = GameVersionRule.forPackage(pkg) ?: return false
    val pm = LocalContext.current.packageManager
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    fun blocked() = !GameVersionRule.supportsInstalled(pm, pkg)
    var result by remember(pkg, rule) { mutableStateOf(blocked()) }
    LaunchedEffect(pkg, rule, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { result = blocked() }
    }
    return result
}

@Composable
internal fun VersionGate(
    modifier: Modifier = Modifier,
    gap: Dp = 0.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (!LocalVersionBlocked.current) {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(gap), content = content)
        return
    }
    val context = LocalContext.current
    val unsupported = LocalStrings.current.unsupportedGameVersion
    Box(modifier) {
        Column(
            Modifier.clearAndSetSemantics { }.focusProperties { canFocus = false }
                .graphicsLayer {
                    alpha = 0.38f
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                },
            verticalArrangement = Arrangement.spacedBy(gap),
            content = content,
        )
        Box(Modifier.matchParentSize().clickable {
            Toast.makeText(context, unsupported, Toast.LENGTH_SHORT).show()
        })
    }
}
