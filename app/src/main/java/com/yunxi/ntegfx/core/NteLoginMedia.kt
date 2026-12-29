package com.yunxi.ntegfx.core

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaCodecList
import android.net.Uri
import android.provider.OpenableColumns
import com.yunxi.ntegfx.core.root.Shell
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

internal enum class LoginKind(val prefix: String, val maxBytes: Long) {
    AUDIO("audio", 256L shl 20), VIDEO("video", 512L shl 20)
}

internal data class LoginItem(val kind: LoginKind, val id: String, val title: String, val data: File)
internal data class LoginSelection(val audio: String = "-", val video: String = "-") {
    val original get() = audio == "-" && video == "-"
    fun text() = "$audio\n$video\n"
    companion object {
        val hash = Regex("[0-9a-f]{64}")
        fun parse(text: String): LoginSelection {
            val parts = text.trimEnd('\n').split('\n')
            require(parts.size == 2)
            // Retired time-of-day selections must not discard a user's video.
            val audio = when (parts[0]) {
                "1", "2", "3" -> "-"
                else -> parts[0]
            }
            require((audio == "-" || hash.matches(audio)) && (parts[1] == "-" || hash.matches(parts[1])))
            return LoginSelection(audio, parts[1])
        }
    }
}

internal class LoginLibrary(
    private val root: File,
    private val verify: (LoginKind, File) -> Unit,
) {
    companion object {
        private val lock = Any()
    }

    fun items() = LoginKind.entries.flatMap { kind ->
        root.resolve(kind.prefix).listFiles().orEmpty().mapNotNull { dir ->
            if (!LoginSelection.hash.matches(dir.name)) return@mapNotNull null
            val file = dir.resolve("data")
            val name = dir.resolve("title")
            if (!name.isFile || !file.isFile || file.length() !in 1..kind.maxBytes) null
            else LoginItem(kind, dir.name, name.readText(), file)
        }
    }.sortedBy { it.data.lastModified() }

    fun add(kind: LoginKind, title: String, input: InputStream): LoginItem = synchronized(lock) {
        val folder = root.resolve(kind.prefix)
        check(folder.isDirectory || folder.mkdirs())
        val pending = folder.resolve(".pending")
        if (pending.exists()) check(pending.deleteRecursively())
        check(pending.mkdir())
        try {
            val file = pending.resolve("data")
            val digest = MessageDigest.getInstance("SHA-256")
            file.outputStream().buffered().use { output ->
                val buf = ByteArray(65536)
                var total = 0L
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    total += n
                    require(total <= kind.maxBytes) { "文件过大，上限为 ${kind.maxBytes shr 20} MB" }
                    digest.update(buf, 0, n)
                    output.write(buf, 0, n)
                }
                require(total > 0) { "不能导入空文件" }
            }
            val id = digest.digest().joinToString("") { "%02x".format(it) }
            items().firstOrNull { it.kind == kind && it.id == id }?.let { return@synchronized it }
            verify(kind, file)
            val safeTitle = title.substringBeforeLast('.').filterNot { it.isISOControl() }
                .trim().take(100).ifEmpty { "本地文件" }
            pending.resolve("title").writeText(safeTitle)
            val target = folder.resolve(id)
            Files.move(pending.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
            LoginItem(kind, id, safeTitle, target.resolve("data"))
        } finally {
            if (pending.exists()) pending.deleteRecursively()
        }
    }
}

internal class NteLoginMedia(private val context: Context, pkg: String) {
    private val DIR = directory(pkg)
    companion object {
        internal fun directory(pkg: String): String {
            require(com.yunxi.ntegfx.data.Channel.ofPackage(pkg)?.usesIni == true)
            return "/sdcard/Android/data/$pkg/files/ntegfx_hook/login"
        }
        private val publishLock = Any()
    }

    private val library = LoginLibrary(context.noBackupFilesDir.resolve("nte-login")) { kind, file ->
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.path)
            val formats = (0 until extractor.trackCount).map { extractor.getTrackFormat(it) }
            val decoders = MediaCodecList(MediaCodecList.REGULAR_CODECS)
            require(formats.any { format ->
                format.getString(MediaFormat.KEY_MIME)?.startsWith(kind.prefix + "/") == true &&
                    decoders.findDecoderForFormat(format) != null
            }) { "设备不支持此文件，请换用 MP3、AAC 音频或 H.264 MP4 视频" }
        } finally { extractor.release() }
    }

    fun items() = library.items()

    fun add(kind: LoginKind, uri: Uri): LoginItem {
        val resolver = context.contentResolver
        val title = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "导入文件"
        return checkNotNull(resolver.openInputStream(uri)).use { library.add(kind, title, it) }
    }

    fun read(): LoginSelection {
        val result = Shell.run("if [ -f $DIR/active ]; then cat $DIR/active; else echo off; fi")
        check(result.ok) { "读取失败，请检查 Root 授权" }
        return if (result.stdout.trim() == "off") LoginSelection() else LoginSelection.parse(result.stdout)
    }

    fun apply(next: LoginSelection) = synchronized(publishLock) {
        require(LoginSelection.parse(next.text()) == next)
        val entries = if (next.original) emptyList() else items()
        val script = buildString {
            appendLine("set -e")
            appendLine("mkdir -p $DIR")
            // Root may create both directories as 0750 on ColorOS. The game
            // needs to traverse them even when no other enhancement is enabled.
            appendLine("chmod o+x ${DIR.substringBeforeLast('/')}")
            appendLine("chmod 0755 $DIR")
            appendLine("cd $DIR")
            appendLine("trap 'rm -f .media.tmp .active.tmp' EXIT")
            val keep = mutableListOf<String>()
            for ((kind, id) in listOf(LoginKind.AUDIO to next.audio, LoginKind.VIDEO to next.video)) {
                if (!LoginSelection.hash.matches(id)) continue
                val item = entries.firstOrNull { it.kind == kind && it.id == id }
                checkNotNull(item) { "文件缺失，请重新导入或恢复原版" }
                val target = "${kind.prefix}-$id"
                keep.add(target)
                appendLine("if [ ! -f $target ] || [ \"\$(sha256sum $target | cut -d ' ' -f1)\" != $id ]; then")
                appendLine("  rm -f .media.tmp")
                appendLine("  cp ${Shell.quote(item.data.path)} .media.tmp")
                appendLine("  test \"\$(sha256sum .media.tmp | cut -d ' ' -f1)\" = $id")
                appendLine("  chmod 644 .media.tmp")
                appendLine("  mv -f .media.tmp $target")
                appendLine("fi")
            }
            if (next.original) appendLine("rm -f active") else {
                appendLine("rm -f .active.tmp")
                appendLine("printf '%s' ${Shell.quote(next.text())} > .active.tmp")
                appendLine("chmod 644 .active.tmp")
                appendLine("mv -f .active.tmp active")
            }
            appendLine("for f in audio-* video-*; do")
            keep.forEach { appendLine("  if [ \"\$f\" = '$it' ]; then continue; fi") }
            appendLine("  if echo \"\$f\" | grep -Eq '^(audio|video)-[0-9a-f]{64}$'; then rm -f \"\$f\"; fi")
            appendLine("done")
        }
        check(Shell.run(script, 120_000L).ok && read() == next) { "应用失败，请检查 Root 授权和可用空间" }
    }
}
