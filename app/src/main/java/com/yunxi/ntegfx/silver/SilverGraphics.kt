package com.yunxi.ntegfx.silver

import com.yunxi.ntegfx.data.ParamSpec
import com.yunxi.ntegfx.data.TonePreset
import kotlin.math.roundToInt

// Numeric sliders use hundredths. Distance options use one-based indices.
// A missing entry always means "leave the game's original value alone".
internal enum class SilverOption(val keys: List<String>, val tiers: List<String> = emptyList()) {
    SCALE(listOf("r.ScreenPercentage", "r.SecondaryScreenPercentage.GameViewport", "r.MobileContentScaleFactor")),
    VIEW(listOf("r.ViewDistanceScale"), listOf("2", "4", "6", "8")),
    FOLIAGE(listOf("foliage.LODDistanceScale", "grass.CullDistanceScale"), listOf("2", "4", "6", "8")),
    DENSITY(listOf("foliage.DensityScale", "grass.densityScale"), listOf("0.72", "0.8", "0.88", "0.94", "1")),
    CULL(listOf("r.StaticMesh.CullDistanceScaleMobile", "r.InstancedStaticMeshes.CullDistanceScaleMobile"),
        listOf("2", "4", "6", "8", "10")),
    MESH(listOf("r.StaticMeshLODDistanceScale"), listOf("0.5", "0.25", "0.166667", "0.125", "0.1")),
    // Only store a comment. This is a console command, never a SystemSettings assignment.
    WORLD(listOf("; NteGfx.Silver.Grid5"), listOf("16000", "18000", "20000", "24000")),
    DARK(listOf("r.Color.Min")),
    MID(listOf("r.Color.Mid")),
    HIGH(listOf("r.Color.Max")),
    SATURATION(listOf("r.Color.OutputSaturation")),
    CONTRAST(listOf("r.Color.OutputContrast"));

    val needsRoot: Boolean get() = this == WORLD || this == SATURATION || this == CONTRAST

    val range: IntRange get() = when (this) {
        SCALE -> ParamSpec.screenPercentage(ParamSpec.RENDER_SCALE_MIN)..ParamSpec.screenPercentage(ParamSpec.RENDER_SCALE_MAX)
        DARK, SATURATION, CONTRAST -> 0..200
        MID -> 20..240
        HIGH -> 60..480
        else -> 1..tiers.size
    }

    fun values(n: Int): List<String> {
        require(n in range && (tiers.isNotEmpty() || n % 5 == 0))
        return when (this) {
            SCALE -> listOf(n.toString(), n.toString(), (n / 100f).toString())
            DENSITY -> listOf(tiers[n - 1], "1")
            else -> List(keys.size) { if (tiers.isEmpty()) (n / 100f).toString() else tiers[n - 1] }
        }
    }
}

// Losing permission or resetting the editable rows must not alter previously saved Root options.
internal fun Map<SilverOption, Int>.withSilverAccess(
    baseline: Map<SilverOption, Int>, rootGranted: Boolean,
): Map<SilverOption, Int> = if (rootGranted) this else
    filterKeys { !it.needsRoot } + baseline.filterKeys { it.needsRoot }

internal fun TonePreset.silverCurve() = mapOf(
    SilverOption.DARK to (colorMin * 100).roundToInt(),
    SilverOption.MID to (colorMid * 100).roundToInt(),
    SilverOption.HIGH to (colorMax * 100).roundToInt(),
)

internal const val SILVER_ENGINE = "$SILVER_PROJECT/Config/UserEngine.ini"

internal data class SilverGraphics(
    val raw: String?,
    val original: String?,
    val selected: Map<SilverOption, Int>,
    val requestedWidth: Int? = null,
    val needsAccessRepair: Boolean = false,
) {
    val needsWidth: Boolean get() = (selected[SilverOption.SCALE] ?: 0) >= 100 && requestedWidth == null

    // Replay the startup overrides and the explicitly selected partition command only.
    fun startupCommands(manual: List<String>, displayWidth: Int? = null): List<String> = buildList {
        val reserved = manual.map { it.trimStart().takeWhile { c -> !c.isWhitespace() && c != '=' }.lowercase() }
        addAll(manual)
        val (primary, secondary) = SilverOption.SCALE.keys
        val scale = selected[SilverOption.SCALE]?.takeUnless { primary.lowercase() in reserved }
        val width = displayWidth ?: requestedWidth?.takeIf { scale != null }
        if (width != null && WIDTH.lowercase() !in reserved) add("$WIDTH $width")
        if (scale != null) {
            add("$primary $scale")
            if (secondary.lowercase() !in reserved) add("$secondary $scale")
        }
        for (option in listOf(SilverOption.SATURATION, SilverOption.CONTRAST)) {
            val n = selected[option] ?: continue
            val name = option.keys.first()
            if (name.lowercase() !in reserved) add("$name ${option.values(n).first()}")
        }
        val tier = selected[SilverOption.WORLD] ?: return@buildList
        if (GRID_COMMAND.lowercase() !in reserved) {
            add("$GRID_COMMAND -grid=5 -range=${SilverOption.WORLD.values(tier).single()}")
        }
    }

    companion object {
        private const val GRID_COMMAND = "wp.Runtime.OverrideRuntimeSpatialHashLoadingRange"
        private const val WIDTH = "r.Mobile.DesiredResX"
        private const val START = "; NteGfx.Silver.begin "
        private const val END = "; NteGfx.Silver.end"
        private const val HOLD = "; NteGfx.Silver.original "
        private const val SECTION = "[SystemSettings]"
        private const val INVALID = "画质配置已被外部修改，请检查 UserEngine.ini"
        private val header = Regex("""(?im)^[ \t]*\[([^\]\r\n]+)\][ \t]*(?:[;#][^\r\n]*)?(?:\r?\n|\z)""")
        private val entry = Regex("""(?m)^[ \t]*([\w.]+)[ \t]*=""")

        fun parse(raw: String?): SilverGraphics {
            if (raw == null) return SilverGraphics(null, null, emptyMap())
            check('\u0000' !in raw && '\uFFFD' !in raw) { "画质配置需要 UTF-8 编码" }
            val start = raw.indexOf(START)
            if (start < 0) {
                check(END !in raw && HOLD !in raw) { INVALID }
                return SilverGraphics(raw, raw, emptyMap())
            }
            val end = raw.indexOf(END, start)
            check(end > start && raw.indexOf(START, start + 1) < 0) { INVALID }
            val lines = raw.substring(start, end).lineSequence().toList()
            val mode = lines.first().removePrefix(START)
            val settings = lines.drop(1).filter { it.contains('=') }.associate {
                it.substringBefore('=') to it.substringAfter('=')
            }
            val selected = buildMap {
                for (key in SilverOption.entries) {
                    val first = settings[key.keys.first()] ?: continue
                    val value = if (key.tiers.isNotEmpty()) key.tiers.indexOf(first) + 1
                        else if (key == SilverOption.SCALE) first.toIntOrNull() ?: error(INVALID)
                        else ((first.toFloatOrNull() ?: error(INVALID)) * 100).roundToInt()
                    check(value in key.range) { INVALID }
                    put(key, value)
                }
            }
            val tail = raw.substring(end + END.length).removePrefix("\r").removePrefix("\n")
            val prefix = if (mode == "eof") raw.take(start).removeSuffix("\n").removeSuffix("\r") else raw.take(start)
            val restored = (prefix + tail).replace(HOLD, "")
            val original = if (mode == "file" && restored.isEmpty()) null else restored
            // Also checks every companion key, header, value, and any manual edits inside our block.
            val width = settings[WIDTH]?.toIntOrNull()
            check(render(original, selected, width) == raw) { INVALID }
            return SilverGraphics(raw, original, selected, width)
        }

        fun render(original: String?, selected: Map<SilverOption, Int>, width: Int? = null): String? {
            require(width == null || (width in 320..16384 && (selected[SilverOption.SCALE] ?: 0) >= 100)) { INVALID }
            if (selected.isEmpty()) return original
            val raw = original.orEmpty()
            check(START !in raw && END !in raw && HOLD !in raw) { INVALID }
            val text = raw.removePrefix("\uFEFF")
            val nl = if ("\r\n" in text) "\r\n" else "\n"
            val sections = header.findAll(text).toList()
            val target = sections.filter { it.groupValues[1].trim().equals("SystemSettings", true) }
            check(target.size <= 1) { "UserEngine.ini 存在重复的 SystemSettings 段" }
            val section = target.singleOrNull()
            val insert = section?.range?.first ?: 0
            val next = sections.firstOrNull { it.range.first > insert }?.range?.first ?: text.length
            val settings = linkedMapOf<String,String>()
            for (key in SilverOption.entries) {
                val n = selected[key] ?: continue
                settings.putAll(key.keys.zip(key.values(n)))
            }
            // UE may keep the device preset's short axis even when both percentages are 350.
            if (width != null) settings[WIDTH] = width.toString()
            val block = buildString {
                append(START).append(if (original == null) "file" else if (section == null) "section" else if (!section.value.endsWith('\n')) "eof" else "merge").append(nl)
                if (section == null) append(SECTION).append(nl)
                for ((k,v) in settings) append(k).append('=').append(v).append(nl)
                append(END).append(nl)
            }
            val bom = raw.take(raw.length - text.length)
            if (section == null) return bom + block + text
            // Keep existing spelling, whitespace, comments and ordering for exact restoration.
            val head = section.value
            val body = entry.replace(text.substring(section.range.last + 1, next)) { m ->
                if (settings.keys.any { it.equals(m.groupValues[1], true) }) HOLD + m.value else m.value
            }
            return bom + text.take(insert) + head + (if (head.endsWith('\n')) "" else nl) +
                block + body + text.substring(next)
        }
    }
}
