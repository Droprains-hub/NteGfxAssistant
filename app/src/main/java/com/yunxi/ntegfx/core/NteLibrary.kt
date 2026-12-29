package com.yunxi.ntegfx.core

import android.content.pm.ApplicationInfo
import com.yunxi.ntegfx.core.root.LumenFpsPatch
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files

/** 官服、B 服、国际服共用热更检查。仅隔离可识别的旧副本，不动 APK。 */
internal object NteLibrary {
    private const val OFFICIAL = "com.hottagames.yh.laohu"
    private const val BILI = "com.hottagames.yh.bilibili"
    private const val INTL = "com.hottagames.nte"

    fun supportsHotUpdate(pkg: String) = pkg == OFFICIAL || pkg == BILI || pkg == INTL

    const val OLD_SIZE = 262_500_416L
    const val OLD_ID = "dbe793ec2d7c0db49f33e6750664e1f5ef16edf2"
    const val ID_OFFSET = 792L
    const val RELATIVE = "app_libs/HT/So/arm64-v8a/libUnreal.so"
    const val BACKUP = ".ntegfx-pre160"
    const val COPY_MARK = ".ntegfx-apk"

    private fun buildId(file: File): String =
        RandomAccessFile(file, "r").use { input ->
            input.seek(ID_OFFSET)
            val bytes = ByteArray(20)
            input.readFully(bytes)
            bytes.joinToString("") { "%02x".format(it) }
        }

    private fun matches(file: File, size: Long, id: String): Boolean =
        file.length() == size && file.canonicalFile == file.absoluteFile && buildId(file) == id

    // 硬链接仅标记助手生成的副本。游戏替换了文件时只清理标记，保留新热更库。
    internal fun retireCopy(lib: File, apk: File) {
        val mark = File(lib.path + COPY_MARK)
        if (!mark.isFile || mark.canonicalFile != mark.absoluteFile || lib.canonicalFile != lib.absoluteFile) return
        if (!lib.exists() || !Files.isSameFile(lib.toPath(), mark.toPath())) {
            mark.delete()
        } else if (apk.isFile && buildId(lib) != buildId(apk)) {
            // 热更也可能原地重写同一 inode。只处理仍带完整助手补丁的旧副本。
            val ours = RandomAccessFile(lib, "r").use { input ->
                LumenFpsPatch.builds.any { build ->
                    build.sites.all { site ->
                        val bytes = ByteArray(site.patched.length / 2)
                        input.seek(site.offset - 16L)
                        input.read(bytes) == bytes.size &&
                            bytes.joinToString("") { "%02x".format(it) } == site.patched
                    }
                }
            }
            if (!ours || lib.delete()) mark.delete()
        }
    }

    // 从桌面直接启动时，在 UE 加载前以游戏自己的身份尝试恢复。不可变锁留给助手处理。
    fun beforeLoad(info: ApplicationInfo) {
        val lib = File(info.dataDir, RELATIVE)
        val apkLib = File(info.nativeLibraryDir, "libUnreal.so")
        retireCopy(lib, apkLib)
        if (!supportsHotUpdate(info.packageName) || !matches(lib, OLD_SIZE, OLD_ID)) return
        if (!matches(apkLib, 274_267_072L, "82bb1fde3edb9aa73d7b8c51b42019508301ed7e")) return
        val backup = File(lib.path + BACKUP)
        if (!backup.exists() && backup.canonicalFile == backup.absoluteFile) lib.renameTo(backup)
    }
}
