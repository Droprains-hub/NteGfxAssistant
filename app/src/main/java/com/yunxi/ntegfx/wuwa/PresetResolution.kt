package com.yunxi.ntegfx.wuwa

import java.io.IOException

/** 仅用于鸣潮文件预设。高级方案仍使用自己的渲染精度。 */
enum class PresetResolution(val scale: String) {
    LOW("1.5"), MEDIUM("2.5"), HIGH("3.5");

    companion object {
        private val option = Regex("""(?i)(?<!\S)-mcsf=(\S*)""")

        fun fromScale(value: String?): PresetResolution =
            entries.firstOrNull { it.scale == value } ?: MEDIUM
    }

    /** 从通过校验的模板生成启动参数，保留其他开关、间距和换行。 */
    @Throws(IOException::class)
    fun commandLine(template: String): String {
        val value = option.findAll(template).singleOrNull()?.groups?.get(1)
        if (value == null || value.value.toFloatOrNull()?.isFinite() != true) {
            throw IOException("鸣潮启动参数中的 -mcsf 缺失、重复或无效")
        }
        return template.replaceRange(value.range, scale)
    }
}
