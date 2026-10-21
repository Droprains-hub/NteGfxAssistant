package com.yunxi.ntegfx.core.config

import android.content.Context
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 配置模板解密。
 *
 * assets/config 下存放的是 AES-256-GCM 密文（由 tools/encrypt-config.mjs 生成），
 * 避免解包 APK 后直接读到明文 ini。密文格式：
 *
 *     magic(4 = "NGF1") + iv(12) + ciphertext + tag(16)
 *
 * 此历史源码快照省略了模板密钥。
 */
object ConfigCipher {

    private const val MAGIC = "NGF1"
    private const val IV_LEN = 12
    private const val TAG_BITS = 128

    private fun key(): ByteArray = error("Configuration template key is not bundled.")

    /** 读取并解密一个配置模板，返回原文。 */
    fun read(context: Context, binName: String): String {
        val raw = context.assets.open("config/$binName").use { it.readBytes() }
        check(raw.size > 4 + IV_LEN) { "配置资源损坏：$binName" }
        val magic = String(raw, 0, 4, Charsets.US_ASCII)
        check(magic == MAGIC) { "配置资源格式不匹配：$binName" }

        val iv = raw.copyOfRange(4, 4 + IV_LEN)
        val payload = raw.copyOfRange(4 + IV_LEN, raw.size) // 密文 || tag
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(key(), "AES"),
            GCMParameterSpec(TAG_BITS, iv),
        )
        val plain = cipher.doFinal(payload)
        return String(plain, Charsets.UTF_8)
    }
}
