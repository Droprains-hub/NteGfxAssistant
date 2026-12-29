package com.yunxi.ntegfx.silver

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import kotlin.math.roundToInt
import androidx.compose.ui.unit.dp
import com.yunxi.ntegfx.data.ParamSpec
import com.yunxi.ntegfx.data.TonePreset
import com.yunxi.ntegfx.silver.SilverOption.*
import com.yunxi.ntegfx.ui.LocalStrings
import com.yunxi.ntegfx.ui.components.*
import com.yunxi.ntegfx.ui.config.*
import java.util.Locale

@Composable
internal fun SilverGraphicsPanel(
    colors: Boolean,
    enabled: Boolean,
    rootGranted: Boolean,
    baseline: Map<SilverOption, Int>,
    values: Map<SilverOption, Int>,
    expanded: String,
    expand: (String) -> Unit,
    update: (Map<SilverOption, Int>) -> Unit,
) {
    val strings = LocalStrings.current
    fun label(zh: String, en: String) = if (strings.english) en else zh
    val default = label("默认", "Default")
    fun toggle(id: String) = expand(if (expanded == id) "" else id)
    fun set(key: SilverOption, n: Int?) = update(if (n == null) values - key else values + (key to n))
    fun mark(key: SilverOption) = if (values[key] == baseline[key]) "" else " ·"
    val testSuffix = label("（测试）", " (Test)")
    @Composable fun editor(key: SilverOption, name: String, value: String, content: @Composable () -> Unit) {
        val locked = key.needsRoot && !rootGranted
        ParamRow(name, value, enabled && !locked, enabled && !locked && expanded == key.name,
            { toggle(key.name) }, null, locked = locked) { content() }
    }
    @Composable fun slider(key: SilverOption, title: String, initial: Int) {
        val name = title + testSuffix
        val n = values[key] ?: initial
        val level = n / 100f
        val text = when {
            key !in values -> default
            key == SCALE -> ParamSpec.scaleLabel(level)
            else -> String.format(Locale.US, "%.2f", level)
        } + mark(key)
        editor(key, name, text) {
            Column {
                if (key == SCALE) {
                    ScaleEditor(level, enabled) { set(key, ParamSpec.screenPercentage(it)) }
                } else {
                    val range = key.range
                    FloatEditor(level, range.first / 100f..range.last / 100f,
                        (range.last - range.first) / 5 - 1, enabled) { set(key, (it * 20).roundToInt() * 5) }
                }
                TextButton(enabled = enabled, onClick = { set(key, if (key in values) null else n) }) {
                    Text(if (key in values) default else label("使用当前值", "Use current value"))
                }
            }
        }
    }
    @Composable fun tier(key: SilverOption, title: String) {
        val name = title + testSuffix
        val index = values[key] ?: 0
        val options = listOf(default) + key.tiers.indices.map { i ->
            when (i) {
                0 -> label("低", "Low")
                1 -> label("中", "Medium")
                2 -> label("高", "High")
                3 -> label("极致（谨慎）", "Extreme (Caution)")
                else -> label("极限（谨慎）", "Max (Caution)")
            }
        }
        editor(key, name, options[index] + mark(key)) {
            OptionList(options, index, enabled) { choice ->
                set(key, choice.takeIf { it > 0 })
                expand("")
            }
        }
    }
    if (!colors) {
        Spacer(Modifier.height(18.dp))
        SectionHeader(label("渲染与距离", "Rendering and distance"))
        NteCard(contentPadding = 0.dp) {
            slider(SCALE, strings.renderResolution, 100)
            DividerThin(startInset = 16.dp)
            tier(VIEW, strings.distView)
            DividerThin(startInset = 16.dp)
            tier(WORLD, label("世界分区加载范围", "Partition range"))
            DividerThin(startInset = 16.dp)
            tier(FOLIAGE, strings.distFoliage)
            DividerThin(startInset = 16.dp)
            tier(DENSITY, strings.distFoliageDensity)
            DividerThin(startInset = 16.dp)
            tier(CULL, label("物件剔除", "Object culling"))
            DividerThin(startInset = 16.dp)
            tier(MESH, label("静态模型 LOD", "Static mesh LOD"))
        }
    } else {
        Spacer(Modifier.height(18.dp))
        SectionHeader(strings.toneMapping)
        NteCard(contentPadding = 0.dp) {
            val keys = TonePreset.STANDARD.silverCurve().keys
            val current = TonePreset.entries.firstOrNull { values.filterKeys { k -> k in keys } == it.silverCurve() }
            val custom = keys.any { it in values }
            val title = if (custom) strings.tonePresetName(current) else default
            val modified = keys.any { values[it] != baseline[it] }
            ParamRow(strings.tonePreset + testSuffix, title + if (modified) " ·" else "", enabled,
                enabled && expanded == "tone", { toggle("tone") }, null) {
                OptionList(listOf(default) + TonePreset.entries.map { strings.tonePresetName(it) },
                    if (custom) current?.let { it.ordinal + 1 } ?: -1 else 0, enabled) { choice ->
                    update(if (choice == 0) values - keys else values + TonePreset.entries[choice - 1].silverCurve())
                    expand("")
                }
            }
            DividerThin(startInset = 16.dp)
            slider(DARK, strings.colorMin, 0)
            DividerThin(startInset = 16.dp)
            slider(MID, strings.colorMid, 50)
            DividerThin(startInset = 16.dp)
            slider(HIGH, strings.colorHigh, 100)
            DividerThin(startInset = 16.dp)
            slider(SATURATION, label("饱和度", "Saturation"), 100)
            DividerThin(startInset = 16.dp)
            slider(CONTRAST, label("对比度", "Contrast"), 100)
        }
    }
}
