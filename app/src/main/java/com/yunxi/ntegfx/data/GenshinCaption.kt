package com.yunxi.ntegfx.data

internal object GenshinCaption {
    const val DEFAULT = "已隐藏"
    const val ENABLED = "custom_uid_enabled"
    const val TEXT = "custom_uid_caption"
    const val WATERMARK = "UID：" + DEFAULT
    // The phone page draws its own UID label before the value and a clock after it.
    const val PHONE_VALUE = "<size=11>：" + DEFAULT + "</size>"
}

/** Unity may recreate the label while loading or returning to the foreground. */
internal enum class WatermarkTarget(
    val path: String,
    val initialDelayMs: Long,
    val phoneLabel: String? = null,
) {
    GENSHIN("TxtUID", 4000L),
    STAR_RAIL(
        "/UIRoot/AboveDialog/BetaHintDialog(Clone)/Contents/VersionText",
        500L,
        "/UIRoot/Page/MobilePhoneMainPage(Clone)/Content/Content/LeftPlane/Tittle/UID/NumText",
    );

    fun refreshMs(elapsedMs: Long, focused: Boolean): Long = when {
        this == GENSHIN -> 5000L
        !focused -> 500L
        elapsedMs < 60000L -> 250L
        else -> 1000L
    }

    companion object {
        fun forServer(server: UnityGraphicsRegion) =
            if (server is StarRailRegion) STAR_RAIL else GENSHIN
    }
}
