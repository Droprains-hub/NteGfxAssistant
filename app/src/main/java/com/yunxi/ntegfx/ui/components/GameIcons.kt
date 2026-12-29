package com.yunxi.ntegfx.ui.components

import androidx.annotation.DrawableRes
import com.yunxi.ntegfx.R
import com.yunxi.ntegfx.data.Channel
import com.yunxi.ntegfx.data.ChannelKind

/**
 * 游戏和区服卡片使用的游戏图标。
 */
@DrawableRes
fun Channel.gameIconRes(): Int = when (kind) {
    ChannelKind.UNITY_FPS -> R.drawable.game_azur_icon
    ChannelKind.UNITY_PREFS -> R.drawable.game_petit_icon
    ChannelKind.GENSHIN -> R.drawable.game_genshin_icon
    ChannelKind.STAR_RAIL -> R.drawable.game_star_rail_icon
    ChannelKind.ZZZ -> R.drawable.game_zzz_icon
    ChannelKind.ENDFIELD -> R.drawable.game_endfield_icon
    ChannelKind.UE_INI -> R.drawable.game_nte_icon
}
