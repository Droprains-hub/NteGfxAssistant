package com.yunxi.ntegfx.core.device

import android.os.Build
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * 机型级限制，目前只处理红魔（RedMagic）。
 *
 * 红魔设备上，写配置时帧率统一使用 [RED_MAGIC_FRAME_RATE]（60）。
 *
 * 判定不依赖 root：先看 [Build] 字段，再用 `getprop` 兜底（普通进程就能执行），
 * 结果进程内缓存一次。
 */
object DeviceLimit {

    /** 红魔机型统一写入的帧率。 */
    const val RED_MAGIC_FRAME_RATE = 60

    private val MARKERS = listOf("redmagic", "red magic", "red_magic", "红魔")

    /** 有些红魔 ROM 的 Build.BRAND 是 nubia，靠这些属性兜底。 */
    private val PROPS = listOf(
        "ro.product.brand",
        "ro.product.manufacturer",
        "ro.product.model",
        "ro.product.device",
        "ro.product.vendor.brand",
        "ro.product.vendor.manufacturer",
        "ro.product.odm.brand",
        "ro.product.system.brand",
        "ro.build.fingerprint",
    )

    @Volatile
    private var cached: Boolean? = null

    fun isRedMagic(): Boolean {
        cached?.let { return it }
        return detect().also { cached = it }
    }

    /** 红魔设备：用户选多少都只写 60。 */
    fun applyFrameRateLimit(frameRate: Int): Int =
        if (isRedMagic()) RED_MAGIC_FRAME_RATE else frameRate

    private fun detect(): Boolean {
        val buildFields = listOf(
            Build.BRAND,
            Build.MANUFACTURER,
            Build.MODEL,
            Build.DEVICE,
            Build.PRODUCT,
            Build.FINGERPRINT,
            Build.HARDWARE,
            Build.BOARD,
        )
        if (buildFields.any(::matches)) return true
        return PROPS.any { key -> matches(readProp(key)) }
    }

    private fun matches(value: String?): Boolean {
        if (value.isNullOrBlank()) return false
        val lower = value.lowercase(Locale.US)
        return MARKERS.any(lower::contains)
    }

    private fun readProp(key: String): String? = runCatching {
        val process = ProcessBuilder("getprop", key).redirectErrorStream(true).start()
        val text = process.inputStream.bufferedReader().use { it.readText() }
        if (!process.waitFor(1_500L, TimeUnit.MILLISECONDS)) {
            process.destroyForcibly()
            null
        } else {
            text.trim().ifEmpty { null }
        }
    }.getOrNull()
}
