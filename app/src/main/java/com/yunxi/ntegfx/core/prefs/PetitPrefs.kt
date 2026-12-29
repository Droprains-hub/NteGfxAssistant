package com.yunxi.ntegfx.core.prefs

import com.yunxi.ntegfx.data.GameVersionNotice
import android.content.Context
import com.yunxi.ntegfx.core.root.RootFileOperator
import com.yunxi.ntegfx.core.root.Shell
import java.io.ByteArrayOutputStream
import java.io.File

/** 星布谷地 PlayerPrefs 的现场状态。 */
data class PetitPrefsState(
    val exists: Boolean = false,
    /** 设置表里 key=20 的原始枚举值（0/1）。 */
    val rawValue: Int? = null,
    /** 原始值换算出的帧率（30/60）；没写这一项时为 null。 */
    val fps: Int? = null,
    val backupExists: Boolean = false,
    val error: String? = null,
)

data class PetitWriteResult(
    val success: Boolean,
    val message: String,
    val fps: Int? = null,
)

/**
 * 星布谷地 60 帧的 PlayerPrefs 写入。
 *
 * 游戏把设置序列化在：
 *
 *     /data/data/<包名>/shared_prefs/<包名>.v2.playerprefs.xml
 *     <string name="GeneralLocalData_22_v1">%7B..."SaveDataItems":[{"key":20,"value":0}...]%7D</string>
 *
 * `SaveDataItems` 是 `{key,value}` 数组，帧率项是 key=20：0=30 帧，1=60 帧。
 * 实测 1.0.0 的初始文件里没有 key 20（默认 30），所以这里同时支持「替换已有值」和
 * 「往数组里插入新项」两种写法。
 *
 * 写入纪律：游戏必须关闭；第一次写前备份原 XML；只改 key 20，其他字节保持语义；
 * 保留原文件 uid/gid/mode 与 SELinux 上下文；写后回读校验。
 */
class PetitPrefs(private val context: Context) {

    private val ops = RootFileOperator()
    private val backupDir = File(context.filesDir, "petit").apply { mkdirs() }

    fun xmlPath(pkg: String) = "/data/data/$pkg/shared_prefs/$pkg.v2.playerprefs.xml"

    private fun backupFile(pkg: String) = File(backupDir, "$pkg.playerprefs.xml")

    private fun stagedFile(pkg: String) = File(backupDir, "$pkg.playerprefs.new.xml")

    fun isGameRunning(pkg: String): Boolean = ops.isProcessRunning(pkg)

    fun state(pkg: String): PetitPrefsState {
        val raw = readRaw(pkg)
            ?: return PetitPrefsState(backupExists = backupFile(pkg).isFile, error = "read_failed")
        if (!raw.exists) {
            return PetitPrefsState(backupExists = backupFile(pkg).isFile, error = "no_file")
        }
        val blob = findBlob(raw.content)
            ?: return PetitPrefsState(
                exists = true,
                backupExists = backupFile(pkg).isFile,
                error = "no_blob",
            )
        val value = key20Value(blob.decoded)
        return PetitPrefsState(
            exists = true,
            rawValue = value,
            fps = when (value) {
                1 -> 60
                0 -> 30
                else -> null
            },
            backupExists = backupFile(pkg).isFile,
            error = null,
        )
    }

    /** 60 帧 = 1，30 帧 = 0。 */
    @Synchronized
    fun write(pkg: String, fps: Int): PetitWriteResult {
        val target = when (fps) {
            60 -> 1
            30 -> 0
            else -> return PetitWriteResult(false, "PlayerPrefs 只支持 30 / 60 帧")
        }
        if (isGameRunning(pkg)) return PetitWriteResult(false, "游戏正在运行，请先完全退出游戏")

        val raw = readRaw(pkg) ?: return PetitWriteResult(false, "读取设置文件失败")
        if (!raw.exists) return PetitWriteResult(false, "未找到设置文件，请先启动一次游戏")
        val blob = findBlob(raw.content)
            ?: return PetitWriteResult(false, GameVersionNotice.ZH)

        if (key20Value(blob.decoded) == target) return PetitWriteResult(true, "已写入", fps)
        val updatedJson = modifyKey20(blob.decoded, target)
            ?: return PetitWriteResult(false, "数据结构异常，设置失败")
        val updatedXml = replaceBlob(raw.content, blob, encodePercent(updatedJson))

        val backup = backupFile(pkg)
        val createdBackup = !backup.isFile
        if (createdBackup) {
            runCatching { backup.writeText(raw.content) }
                .onFailure { return PetitWriteResult(false, "备份设置文件失败：${it.message}") }
        }

        if (!writeRaw(pkg, updatedXml, raw)) {
            if (createdBackup) runCatching { backup.delete() }
            return PetitWriteResult(false, "写入失败，请确认 Root 权限")
        }

        val verify = state(pkg)
        return when {
            verify.rawValue == target -> PetitWriteResult(true, "已写入", fps)
            else -> PetitWriteResult(false, "数据异常，校验未通过", verify.fps)
        }
    }

    /** 还原助手此前备份的值。 */
    @Synchronized
    fun restore(pkg: String): PetitWriteResult {
        val backup = backupFile(pkg)
        if (!backup.isFile) return PetitWriteResult(true, "无待还原设置")
        if (isGameRunning(pkg)) return PetitWriteResult(false, "游戏正在运行，请先完全退出游戏")

        val raw = readRaw(pkg) ?: return PetitWriteResult(false, "读取设置文件失败")
        if (!raw.exists) return PetitWriteResult(false, "未找到设置文件")
        val blob = findBlob(raw.content)
            ?: return PetitWriteResult(false, "设置表里没有 SaveDataItems")

        if (findKey20Match(blob.decoded) == null) {
            // 当前文件里已经没有 key 20：改动已经不在了（游戏重写过设置表），
            // 直接清掉备份即可，不要整文件覆盖，避免把游戏后来改的其他设置一起回滚。
            runCatching { backup.delete() }
            return PetitWriteResult(true, "已恢复原设置", 30)
        }
        val original = runCatching { findBlob(backup.readText()) }.getOrNull()
            ?: return PetitWriteResult(false, "读取备份设置失败")
        val target = key20Value(original.decoded) ?: 0
        val updatedJson = modifyKey20(blob.decoded, target)
            ?: return PetitWriteResult(false, "保存设置表结构异常，未写入")
        val updatedXml = replaceBlob(raw.content, blob, encodePercent(updatedJson))
        if (!writeRaw(pkg, updatedXml, raw)) {
            return PetitWriteResult(false, "恢复失败，请确认 Root 权限")
        }
        runCatching { backup.delete() }
        return PetitWriteResult(true, "已恢复原设置", if (target == 1) 60 else 30)
    }

    // ------------------------------------------------------------ XML / JSON

    private data class Blob(
        val match: MatchResult,
        val decoded: String,
    )

    private val stringTag = Regex(
        """<string name="[^"]*">(.*?)</string>""",
        setOf(RegexOption.DOT_MATCHES_ALL),
    )

    private val key20 = Regex(
        """"key"\s*:\s*20\s*,\s*"value"\s*:\s*(-?\d+)""",
    )

    private val key20WithPrefix = Regex(
        """("key"\s*:\s*20\s*,\s*"value"\s*:\s*)(-?\d+)""",
    )

    private fun findKey20Match(text: String): MatchResult? = key20.find(text)

    /** 找到包含 SaveDataItems 的那条 percent-encoded 设置表。 */
    private fun findBlob(xml: String): Blob? {
        for (match in stringTag.findAll(xml)) {
            val decoded = decodePercent(match.groupValues[1])
            if (decoded.contains("\"SaveDataItems\"")) {
                return Blob(match, decoded)
            }
        }
        return null
    }

    private fun replaceBlob(xml: String, blob: Blob, encoded: String): String {
        val valueGroup = blob.match.groups[1] ?: return xml
        return xml.replaceRange(valueGroup.range, encoded)
    }

    private fun key20Value(json: String): Int? =
        key20.find(json)?.groupValues?.get(1)?.toIntOrNull()

    /** 替换已有 key 20 的 value；没有这一项就插到 SaveDataItems 数组末尾。 */
    private fun modifyKey20(json: String, value: Int): String? {
        key20WithPrefix.find(json)?.let { match ->
            return json.replaceRange(match.range, match.groupValues[1] + value)
        }
        val keyIndex = json.indexOf("\"SaveDataItems\"")
        if (keyIndex < 0) return null
        val open = json.indexOf('[', keyIndex)
        if (open < 0) return null
        val close = findClosingBracket(json, open)
        if (close < 0) return null

        val inner = json.substring(open + 1, close)
        val item = if (inner.isBlank()) {
            "\n    {\n      \"key\": 20,\n      \"value\": $value\n    }\n  "
        } else {
            ",\n    {\n      \"key\": 20,\n      \"value\": $value\n    }"
        }
        return json.substring(0, close) + item + json.substring(close)
    }

    /** 从 `[` 开始找配对的 `]`，跳过字符串与转义。 */
    private fun findClosingBracket(text: String, open: Int): Int {
        var depth = 0
        var inString = false
        var escaped = false
        for (i in open until text.length) {
            val c = text[i]
            if (inString) {
                when {
                    escaped -> escaped = false
                    c == '\\' -> escaped = true
                    c == '"' -> inString = false
                }
                continue
            }
            when (c) {
                '"' -> inString = true
                '[' -> depth++
                ']' -> {
                    depth--
                    if (depth == 0) return i
                }
            }
        }
        return -1
    }

    private fun decodePercent(text: String): String {
        val out = ByteArrayOutputStream()
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == '%' && i + 2 < text.length) {
                val hi = hex(text[i + 1])
                val lo = hex(text[i + 2])
                if (hi >= 0 && lo >= 0) {
                    out.write((hi shl 4) or lo)
                    i += 3
                    continue
                }
            }
            out.write(c.toString().toByteArray(Charsets.UTF_8))
            i++
        }
        return out.toString(Charsets.UTF_8.name())
    }

    private fun encodePercent(text: String): String {
        val hexChars = "0123456789ABCDEF"
        val sb = StringBuilder()
        for (byte in text.toByteArray(Charsets.UTF_8)) {
            val value = byte.toInt() and 0xFF
            val c = value.toChar()
            if (c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9' || c == '-' || c == '_' || c == '.' || c == '~') {
                sb.append(c)
            } else {
                sb.append('%').append(hexChars[value shr 4]).append(hexChars[value and 0x0F])
            }
        }
        return sb.toString()
    }

    private fun hex(c: Char): Int = when (c) {
        in '0'..'9' -> c - '0'
        in 'a'..'f' -> c - 'a' + 10
        in 'A'..'F' -> c - 'A' + 10
        else -> -1
    }

    // ------------------------------------------------------------ 读 / 写

    private data class Raw(
        val exists: Boolean,
        val content: String,
        val uid: String,
        val gid: String,
        val mode: String,
        val size: Long,
    )

    private fun readRaw(pkg: String): Raw? {
        val path = Shell.quote(xmlPath(pkg))
        val script = buildString {
            appendLine("if [ -f $path ]; then")
            appendLine("  echo '@@P'")
            appendLine("  stat -c '%u|%g|%a|%s' $path 2>/dev/null || echo '@@NOSTAT'")
            appendLine("  echo '@@B'")
            appendLine("  cat $path 2>/dev/null")
            appendLine("  echo ''")
            appendLine("  echo '@@E'")
            appendLine("else")
            appendLine("  echo '@@NA'")
            appendLine("fi")
        }
        val result = Shell.run(script, timeoutMs = 30_000)
        if (result.timedOut) return null
        val out = result.stdout
        if (out.contains("@@NA")) return Raw(false, "", "", "", "", 0)
        if (!out.contains("@@P") || !out.contains("@@B")) return null

        val meta = out.substringAfter("@@P").substringBefore("@@B")
            .lines().map { it.trim() }.firstOrNull { it.count { c -> c == '|' } >= 3 }
            ?: return null
        val parts = meta.split('|')
        if (parts.size < 4) return null

        val body = out.substringAfter("@@B").substringBefore("@@E").removeSuffix("\n")
        return Raw(
            exists = true,
            content = body,
            uid = parts[0].trim(),
            gid = parts[1].trim(),
            mode = parts[2].trim(),
            size = parts[3].trim().toLongOrNull() ?: body.length.toLong(),
        )
    }

    private fun writeRaw(pkg: String, content: String, ref: Raw): Boolean {
        val uid = ref.uid.takeIf { it.isNotBlank() && it.all(Char::isDigit) }
        val gid = ref.gid.takeIf { it.isNotBlank() && it.all(Char::isDigit) }
        val mode = ref.mode.takeIf { it.isNotBlank() && it.all(Char::isDigit) }
        if (uid == null || gid == null || mode == null) return false

        val staged = stagedFile(pkg)
        val ok = runCatching {
            staged.writeText(content)
            val src = Shell.quote(staged.absolutePath)
            val dst = Shell.quote(xmlPath(pkg))
            val script = buildString {
                appendLine("src=$src")
                appendLine("dst=$dst")
                appendLine("tmp=\"\$dst.ntegfx.tmp\"")
                appendLine("cp \"\$src\" \"\$tmp\" || exit 11")
                appendLine("chown $uid:$gid \"\$tmp\" || exit 12")
                appendLine("chmod $mode \"\$tmp\" || exit 13")
                appendLine("if ! chcon --reference=\"\$dst\" \"\$tmp\" 2>/dev/null; then")
                appendLine("  chcon \$(stat -c %C \"\$dst\" 2>/dev/null) \"\$tmp\" 2>/dev/null || " +
                    "restorecon -F \"\$tmp\" 2>/dev/null || true")
                appendLine("fi")
                appendLine("mv -f \"\$tmp\" \"\$dst\" || exit 14")
                appendLine("sync || true")
            }
            Shell.run(script, timeoutMs = 30_000).ok
        }.getOrDefault(false)
        runCatching { staged.delete() }
        return ok
    }
}
