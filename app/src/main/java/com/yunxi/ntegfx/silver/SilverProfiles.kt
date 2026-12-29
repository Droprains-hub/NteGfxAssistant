package com.yunxi.ntegfx.silver

import com.yunxi.ntegfx.data.SilverRegion

internal const val SILVER_CONSOLE_FILE = "ntegfx_silver.cfg"
internal const val SILVER_PROJECT = "UnrealGame/SilverPalace/SilverPalace"
internal const val SILVER_PROFILE = "$SILVER_PROJECT/Config/UserDeviceProfiles.ini"

internal data class SilverPaths(val region: SilverRegion) {
    val pkg = region.pkg
    val filesDir = "/sdcard/Android/data/$pkg/files"
    val project = "$filesDir/$SILVER_PROJECT"
    val saved = "$project/Saved"
    val common = "$saved/LocalCache/Common.json"
    val profile = "$filesDir/$SILVER_PROFILE"
    val consoleFile = "$filesDir/$SILVER_CONSOLE_FILE"

    val backupDir = if (region == SilverRegion.OFFICIAL) "silver-v52" else "silver-v52/$pkg"
}

// Keep this exact byte format in sync with assets/silver/silver-native.sh.
internal fun silverProfiles(width: String) =
    listOf("Android", "Android_Low", "Android_Mid", "Android_High").joinToString("") {
        "[$it DeviceProfile]\nCVars=r.Mobile.DesiredResX=$width\n"
    }

internal fun silverManagedWidth(contents: String): String? {
    val width = contents.lineSequence().drop(1).firstOrNull()?.substringAfterLast('=') ?: return null
    return width.takeIf { (it.toIntOrNull() ?: 0) > 0 && contents == silverProfiles(it) }
}

// Android reports the override after the physical size, in either orientation.
internal fun silverDisplayWidth(output: String): Int? = output.lineSequence().mapNotNull { line ->
    val pair = line.substringAfter(':', "").trim().split('x')
    if (pair.size != 2) return@mapNotNull null
    val x = pair[0].toIntOrNull() ?: return@mapNotNull null
    val y = pair[1].toIntOrNull() ?: return@mapNotNull null
    maxOf(x, y).takeIf { it in 320..16384 && minOf(x, y) > 0 }
}.lastOrNull()
