package com.yunxi.ntegfx.core.config

import com.yunxi.ntegfx.core.log.Logx
import com.yunxi.ntegfx.core.root.Shell
import com.yunxi.ntegfx.data.RenderScaleStatus
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.util.Locale
import kotlin.math.abs

/**
 * 从游戏日志里读出**游戏实际匹配到的机型档案名**。
 *
 * 为什么需要这一步：`DeviceProfiles.ini` 是一个「按 GPU 匹配、命中哪段执行哪段」的表。
 * 游戏的匹配规则写在它自己打包的 DeviceProfiles.ini 里（`Checking N rules from DeviceProfile
 * ini file`），选择结果只输出到日志：
 *
 *     LogAndroid: Selected Device Profile: [Android_Mali_G9xx]
 *
 * 我们模板里写的是 `Android_Mali_G925` / `Android_Immortalis_G925`，但联发科天玑 9400
 * （GPU 报 `Mali-G925-Immortalis MC12`）在这版游戏里命中的是 `Android_Mali_G9xx` ——
 * 段名对不上，整份档案一条 CVar 都不会执行，表现就是「改了分辨率没反应」。
 *
 * 所以应用配置前先把这个名字读出来，缺哪段补哪段；换机型 / 游戏换规则也能自愈。
 */
object DeviceProfileProbe {
    // 旧模板缺少这一档案，首次启动还没有日志时也需要补上。
    const val FALLBACK_PROFILE = "Android_Mali_G9xx"

    /** 日志原文：`LogAndroid: Selected Device Profile: [Android_Mali_G9xx]`。 */
    private val SELECTED = Regex("""Selected Device Profile:\s*\[([^\]]+)]""")

    /**
     * 档案选择发生在引擎启动阶段，实测日志行号稳定在 1370~1400（样本 6 份，总行数 2500~7300）。
     * 只取前 6000 行，既有 4 倍余量，又避免把整份 1~2 MB 日志拉进内存。
     */
    private const val MAX_LINES = 6_000

    private const val FILE_MARK = "@@F:"
    private val PROFILE_NAME = Regex("[A-Za-z0-9_.-]+")
    private val SCALE_PUSH = Regex(
        """Pushing Device Profile CVar: *\[\[r\.MobileContentScaleFactor:[^\]]*?-> *([^\]\s]+)\]\]""",
    )
    private const val LOG_OPEN = "Log file open,"
    private val logTime = DateTimeFormatter.ofPattern("MM/dd/uu HH:mm:ss", Locale.US)
        .withResolverStyle(ResolverStyle.STRICT)

    data class Selection(val profile: String, val scale: Float?, val startedAtSeconds: Long?)

    fun renderScaleStatus(
        selection: Selection?,
        deviceProfiles: String,
        expected: Float,
        modifiedAtSeconds: Long?,
    ): RenderScaleStatus {
        if (selection == null) return RenderScaleStatus.PENDING
        val configured = ConfigCodec.readProfileCvar(
            deviceProfiles, selection.profile, ConfigSchema.KEY_CONTENT_SCALE,
        )?.toFloatOrNull()
        if (configured == null) return RenderScaleStatus.PROFILE_MISSING
        if (!configured.isFinite() || abs(configured - expected) > 0.001f) return RenderScaleStatus.MISMATCH
        val startedAt = selection.startedAtSeconds
        val runtime = selection.scale
        if (modifiedAtSeconds == null || startedAt == null || startedAt <= modifiedAtSeconds || runtime == null) {
            return RenderScaleStatus.PENDING
        }
        return if (abs(runtime - expected) <= 0.001f) RenderScaleStatus.VERIFIED else RenderScaleStatus.MISMATCH
    }

    /** 从一段（可能是多行）文本里取最后一次选择结果。 */
    fun parse(text: String): String? = SELECTED.findAll(text)
        .mapNotNull { it.groupValues.getOrNull(1)?.trim() }
        .lastOrNull { it.matches(PROFILE_NAME) }

    fun fromEncrypted(raw: String): String? = inspectLog(raw)?.profile

    /** 同一次启动的档案名和倍率下发记录。 */
    fun inspectLog(raw: String): Selection? {
        var profile: String? = null
        var scale: Float? = null
        var startedAt: Long? = null
        fun accept(line: String) {
            val entry = line.trim().removePrefix("\uFEFF")
            if (entry.startsWith(LOG_OPEN)) {
                startedAt = runCatching {
                    LocalDateTime.parse(entry.removePrefix(LOG_OPEN).trim(), logTime)
                        .atZone(ZoneId.systemDefault()).toEpochSecond()
                }.getOrNull()
                profile = null
                scale = null
            }
            parse(entry)?.let {
                if (profile != it) scale = null
                profile = it
            }
            if (profile != null) {
                SCALE_PUSH.find(entry)?.let {
                    scale = it.groupValues[1].toFloatOrNull()?.takeIf(Float::isFinite)
                }
            }
        }

        if (parse(raw) != null) {
            raw.lineSequence().take(MAX_LINES).forEach(::accept)
        } else {
            GameIniCipher.decryptEachLine(raw, MAX_LINES) { line ->
                accept(line)
                true
            }
        }
        return profile?.let { Selection(it, scale, startedAt) }
    }

    /** 备份仅用于补段，不能证明当前配置已经生效。 */
    fun inspect(logDir: String): Selection? =
        probeLog(logDir, latestBackup = false)
            ?: probeLog(logDir, latestBackup = true)?.copy(scale = null, startedAtSeconds = null)

    fun probe(logDir: String): String? = inspect(logDir)?.profile

    private fun probeLog(logDir: String, latestBackup: Boolean): Selection? {
        val script = buildString {
            appendLine("D=${Shell.quote(logDir)}")
            if (latestBackup) {
                appendLine("F=\$(ls -t \"\$D\"/HT-backup-*.log 2>/dev/null | head -1)")
            } else {
                appendLine("F=\"\$D/HT.log\"")
            }
            appendLine("if [ -n \"\$F\" ] && [ -f \"\$F\" ]; then echo \"$FILE_MARK\$F\"; head -n $MAX_LINES \"\$F\"; fi")
        }
        val output = Shell.run(script, 25_000).stdout
        val mark = output.indexOf(FILE_MARK)
        if (mark < 0) return null
        val start = output.indexOf('\n', mark + FILE_MARK.length)
        if (start < 0) return null
        val path = output.substring(mark + FILE_MARK.length, start).trim()
        return inspectLog(output.substring(start + 1))?.also {
            Logx.i(Logx.Module.CONFIG, "机型档案", "${it.profile}（${path.substringAfterLast('/')}）")
        }
    }
}
