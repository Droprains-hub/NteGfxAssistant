package com.yunxi.ntegfx.core.root

import android.content.Context
import com.yunxi.ntegfx.core.root.GenshinResourceFile.Frames
import com.yunxi.ntegfx.data.GenshinRegion
import com.yunxi.ntegfx.wuwa.PrivilegeManager

@Suppress("UNUSED_PARAMETER")
internal class GenshinResources(context: Context, region: GenshinRegion) {
    companion object {
        const val AVAILABLE = false
    }

    fun read(shizuku: PrivilegeManager?): Frames = error("公开版不支持读取游戏资源")

    fun saveFrames(
        shizuku: PrivilegeManager?,
        previous: Frames,
        enabled: Boolean,
        reset: Boolean,
        commitModule: () -> Unit,
    ): Frames = error("公开版不支持修改游戏资源")
}
