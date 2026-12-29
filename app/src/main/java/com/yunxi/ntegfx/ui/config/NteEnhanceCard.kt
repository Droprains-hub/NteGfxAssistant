package com.yunxi.ntegfx.ui.config

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import com.yunxi.ntegfx.ui.text.DisplayText as Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.yunxi.ntegfx.core.NteEnhance
import com.yunxi.ntegfx.ui.LocalStrings
import com.yunxi.ntegfx.ui.components.NteCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// 配置卡按游戏包名隔离，切服时重新读取。
@Composable
internal fun NteEnhanceCard(channelPkg: String, installed: Boolean) {

    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val strings = LocalStrings.current
    var state by remember { mutableStateOf<NteEnhance.State?>(null) }
    var busy by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        state = withContext(Dispatchers.IO) { NteEnhance.read(channelPkg) }
    }
    val current = state ?: return

    fun persist(next: NteEnhance.State) {
        busy = true
        scope.launch {
            val result = withContext(Dispatchers.IO) { NteEnhance.write(channelPkg, next) }
            if (result.ok) state = next
            else android.widget.Toast.makeText(context, strings.display("保存失败，请检查 Root 权限"), android.widget.Toast.LENGTH_SHORT).show()
            busy = false
        }
    }

    NteCard {
        Text("特殊功能", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(10.dp))
        SwitchRow(
            title = "反虚化",
            checked = current.antiFade,
            enabled = !busy,
            onCheckedChange = { persist(current.copy(antiFade = it)) },
            onHelp = null,
        )
        SwitchRow(
            title = "隐藏 UID",
            checked = current.uidOn,
            enabled = !busy,
            onCheckedChange = { persist(current.copy(uidOn = it)) },
            onHelp = null,
        )
        if (installed) {
            NteLoginSection(channelPkg)
        }
    }
}
