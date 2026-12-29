package com.yunxi.ntegfx.data

/** Only the Chinese official client has a configuration page and module scope. */
object ZenlessRegion : UnityGraphicsRegion {
    override val pkg = "com.miHoYo.Nap"
    override val labelZh = "官服"
    override val labelEn = "CN"
    override val prefs = "zenless"
}

/** Package identities for the picker. Only the official client has a settings target. */
internal enum class ZenlessClient(val pkg: String, val labelZh: String, val labelEn: String) {
    OFFICIAL(ZenlessRegion.pkg, ZenlessRegion.labelZh, ZenlessRegion.labelEn),
    BILIBILI("com.miHoYo.Nap.bilibili", "B服", "Bilibili"),
    GLOBAL("com.HoYoverse.Nap", "国际服", "Global");

    val supported get() = this == OFFICIAL

    companion object {
        fun ofPackage(pkg: String) = entries.firstOrNull { it.pkg == pkg }
    }
}
