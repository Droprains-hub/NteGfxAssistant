package com.yunxi.ntegfx.ui.config

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.yunxi.ntegfx.ui.LocalStrings
import com.yunxi.ntegfx.ui.components.NteChoiceButton

/** 蓝色星原和终末地的四个数字档与自定义始终排在同一行。 */
@Composable
internal fun FrameRateChoices(
    presets: List<Int>,
    current: Int,
    custom: Boolean,
    enabled: Boolean = true,
    onPreset: (Int) -> Unit,
    onCustom: () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val compact = maxWidth < 368.dp * scale
        val minimum = 232.dp * scale
        // 在极窄分屏或大字体下允许横向滚动，避免按钮内文字被截断。
        val row = if (maxWidth < minimum) {
            Modifier.horizontalScroll(rememberScrollState()).width(minimum)
        } else Modifier.fillMaxWidth()
        Row(row, horizontalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 8.dp)) {
            presets.forEach { fps ->
                NteChoiceButton(
                    label = fps.toString(),
                    selected = !custom && current == fps,
                    modifier = Modifier.weight(1f),
                    height = 42.dp,
                    enabled = enabled,
                    compact = compact,
                    onClick = { onPreset(fps) },
                )
            }
            NteChoiceButton(
                label = LocalStrings.current.custom,
                selected = custom,
                modifier = Modifier.weight(if (compact) 1.5f else 1.35f),
                height = 42.dp,
                enabled = enabled,
                compact = compact,
                onClick = onCustom,
            )
        }
    }
}
