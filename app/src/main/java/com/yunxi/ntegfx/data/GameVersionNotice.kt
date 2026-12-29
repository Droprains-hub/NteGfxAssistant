package com.yunxi.ntegfx.data

/** One message for unsupported game versions, including disabled feature and server entries. */
object GameVersionNotice {
    const val ZH = "尚未支持该游戏版本，请等待后续适配"
    const val EN = "This game version isn't supported yet. Please wait for a future update."

    fun text(english: Boolean): String = if (english) EN else ZH
}
