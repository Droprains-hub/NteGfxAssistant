package com.yunxi.ntegfx.ui.components

import androidx.annotation.DrawableRes
import com.yunxi.ntegfx.R
import com.yunxi.ntegfx.data.Channel
import com.yunxi.ntegfx.data.ChannelKind

/**
 * 区服卡片左侧的游戏图标。
 *
 * 异环的五个渠道都是同一款游戏，统一用异环图标；蓝色星原、星布谷地各自用自己安装包里的
 * 最高密度启动图（192×192），放在 drawable-nodpi 避免被系统再缩放。
 */
@DrawableRes
fun Channel.gameIconRes(): Int = when (kind) {
    ChannelKind.UNITY_FPS -> R.drawable.game_azur_icon
    ChannelKind.UNITY_PREFS -> R.drawable.game_petit_icon
    ChannelKind.ENDFIELD -> R.drawable.app_icon
    ChannelKind.UE_INI -> R.drawable.game_nte_icon
}
