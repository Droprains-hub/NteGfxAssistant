package com.yunxi.ntegfx.domain

import android.content.Context
import com.yunxi.ntegfx.core.root.AnfPatcher
import com.yunxi.ntegfx.data.ApplyProgress
import com.yunxi.ntegfx.data.ApplyResult
import com.yunxi.ntegfx.data.ApplyStage
import com.yunxi.ntegfx.data.Channel
import com.yunxi.ntegfx.data.ChannelKind
import com.yunxi.ntegfx.data.ConfigSnapshot
import com.yunxi.ntegfx.data.ConfigState
import com.yunxi.ntegfx.data.GameVersionNotice
import com.yunxi.ntegfx.data.GameVersionRule
import com.yunxi.ntegfx.data.GfxParams
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 公开源码只查询安装信息。缺少专用配置支持时，所有相关操作在访问游戏文件前返回。 */
@Suppress("UNUSED_PARAMETER")
class GfxRepository(private val context: Context) {
    private val unavailable = "公开版未提供此游戏的配置读写功能"
    private fun unsupported() = ApplyResult(false, unavailable, ApplyStage.VERIFY_ENV)

    fun isInstalled(channel: Channel, pkg: String = channel.pkg): Boolean = runCatching {
        context.packageManager.getPackageInfo(pkg, 0)
    }.isSuccess

    fun gameVersion(channel: Channel, pkg: String = channel.pkg): String? = runCatching {
        context.packageManager.getPackageInfo(pkg, 0).versionName
    }.getOrNull()

    fun gameUid(channel: Channel, pkg: String = channel.pkg): Int? = runCatching {
        context.packageManager.getApplicationInfo(pkg, 0).uid
    }.getOrNull()

    suspend fun repairBeforeLaunch(channel: Channel): Boolean = false

    fun screenSize(): Pair<Int, Int> {
        val metrics = context.resources.displayMetrics
        val long = maxOf(metrics.widthPixels, metrics.heightPixels)
        val short = minOf(metrics.widthPixels, metrics.heightPixels)
        return long to short
    }

    // ------------------------------------------------------------ 检测

    suspend fun detect(
        channel: Channel,
        rootGranted: Boolean,
        pkg: String = channel.pkg,
    ): ConfigSnapshot = withContext(Dispatchers.IO) {
        val installed = isInstalled(channel, pkg)
        val version = gameVersion(channel, pkg)
        val requiresConfig = channel.kind == ChannelKind.UE_INI
        ConfigSnapshot(
            channel = channel,
            installed = installed,
            state = if (requiresConfig) ConfigState.UNKNOWN else ConfigState.ORIGINAL,
            gameVersion = version,
            ownerUid = gameUid(channel, pkg),
            detail = when {
                !requiresConfig -> null
                installed && !GameVersionRule.NTE.allows(version, pkg) -> GameVersionNotice.ZH
                else -> unavailable
            },
        )
    }

    suspend fun clearAbnormalConfig(channel: Channel): ApplyResult = unsupported()

    suspend fun initialize(
        channel: Channel,
        params: GfxParams,
        onProgress: (ApplyProgress) -> Unit,
    ): ApplyResult = unsupported()

    suspend fun apply(
        channel: Channel,
        prev: GfxParams?,
        target: GfxParams,
        onProgress: (ApplyProgress) -> Unit,
    ): ApplyResult = unsupported()

    suspend fun reset(channel: Channel, ownerUid: Int?): ApplyResult = unsupported()

    suspend fun anfStatus(channel: Channel) = AnfPatcher.Status(
        AnfPatcher.State.UNSUPPORTED_BUILD, "", detail = unavailable,
    )

    suspend fun patchAnf(channel: Channel): ApplyResult = unsupported()

    suspend fun restoreAnfPatch(channel: Channel): ApplyResult = unsupported()
}
