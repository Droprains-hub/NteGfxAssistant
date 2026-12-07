package com.yunxi.ntegfx.xposed

import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.Process
import java.io.File
import java.util.zip.ZipFile

internal object UnityNativeLoader {
    private const val ARM64 = "arm64-v8a"

    fun load(module: ApplicationInfo, name: String) {
        check(Process.is64Bit() && ARM64 in Build.SUPPORTED_64_BIT_ABIS) {
            "Unity graphics requires an ARM64 game process"
        }
        val paths = listOfNotNull(
            module.nativeLibraryDir?.let { File(it, name) }?.takeIf(File::isFile)?.absolutePath,
            "${module.sourceDir}!/lib/$ARM64/$name",
        )
        var failure: UnsatisfiedLinkError? = null
        for (path in paths) {
            try {
                System.load(path)
                return
            } catch (error: UnsatisfiedLinkError) {
                failure?.let(error::addSuppressed)
                failure = error
            }
        }
        throw checkNotNull(failure)
    }

    fun unitySize(game: ApplicationInfo): Long {
        val extracted = game.nativeLibraryDir?.let { File(it, "libunity.so") }
        if (extracted?.isFile == true) return extracted.length()
        val apkPaths = listOf(game.sourceDir) + game.splitSourceDirs.orEmpty()
        return apkPaths.firstNotNullOfOrNull { path ->
            runCatching {
                ZipFile(path).use { it.getEntry("lib/$ARM64/libunity.so")?.size }
            }.getOrNull()
        } ?: -1L
    }

    fun awaitUnity(native: AzurNative, target: Long, cached: Long, codeStart: Long, codeEnd: Long): Long {
        repeat(600) {
            val base = native.unityBase(target, cached, codeStart, codeEnd)
            if (base != 0L) return base
            Thread.sleep(200L)
        }
        return 0
    }
}
