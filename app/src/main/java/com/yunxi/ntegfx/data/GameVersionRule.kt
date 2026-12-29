package com.yunxi.ntegfx.data

import android.content.pm.PackageManager
import com.yunxi.ntegfx.wuwa.GameServer

/** Shared by the server picker, open configuration pages and the game processes. */
internal enum class GameVersionRule(private val defaultPackage: String) {
    WUWA(GameServer.CHINA_OFFICIAL.packageName),
    NTE(Channel.OFFICIAL.pkg),
    PETIT(PetitRegion.OFFICIAL.pkg),
    GENSHIN(GenshinRegion.OFFICIAL.pkg),
    ZZZ(ZenlessRegion.pkg);

    fun allows(version: String?, packageName: String = defaultPackage): Boolean = when (this) {
        WUWA -> GameServer.supportsConfiguration(packageName, version)
        NTE -> Channel.ofPackage(packageName)?.supportedNte == true &&
            nteVersion.matches(version.orEmpty())
        PETIT -> PetitRegion.ofPackage(packageName) != null && petitVersion.matches(version.orEmpty())
        GENSHIN -> GenshinRegion.supportedPackage(packageName) != null &&
            genshinVersion.matches(version.orEmpty())
        ZZZ -> packageName == ZenlessRegion.pkg && version == "3.4.0"
    }

    fun allowsInstalled(version: String?, packageName: String, versionCode: Long): Boolean =
        allows(version, packageName) && (this != ZZZ || versionCode == 451L)

    companion object {
        private val petitVersion = Regex("""1\.0\.[0-9]+""")
        private val nteVersion = Regex("""1\.6\.[0-9]+""")
        // The Android client appends numeric build IDs, e.g. 7.3.0_49735282_49816948.
        private val genshinVersion = Regex("""7\.3\.[0-9]+(?:_[0-9]+)*""")

        fun forPackage(pkg: String): GameVersionRule? = when {
            GameServer.fromPackageName(pkg) != null -> WUWA
            PetitRegion.ofPackage(pkg) != null -> PETIT
            GenshinRegion.ofPackage(pkg) != null -> GENSHIN
            ZenlessClient.ofPackage(pkg) != null -> ZZZ
            Channel.ofPackage(pkg)?.usesIni == true -> NTE
            else -> null
        }

        @JvmStatic
        fun supportsInstalled(pm: PackageManager, pkg: String): Boolean {
            val rule = forPackage(pkg) ?: return true
            val info = runCatching { pm.getPackageInfo(pkg, 0) }.getOrNull() ?: return false
            return rule.allowsInstalled(info.versionName, pkg, info.longVersionCode)
        }
    }
}
