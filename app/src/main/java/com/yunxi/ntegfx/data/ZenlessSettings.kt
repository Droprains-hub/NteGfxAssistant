package com.yunxi.ntegfx.data

internal data class ZenlessSettings(
    val enhanceResolution: Boolean = false,
    val frameMenu: Boolean = false,
    val antiFade: Boolean = false,
    val hideUid: Boolean = false,
) {
    val enabled get() = enhanceResolution || frameMenu || antiFade || hideUid
    val resolution get() = if (enhanceResolution) GenshinResolution.NATIVE else GenshinResolution.ORIGINAL

    fun outputSize(modes: List<Pair<Int, Int>>, fallback: Pair<Int, Int>): Pair<Int, Int>? {
        if (!enhanceResolution) return null
        // Keep both dimensions of one physical mode, including on portrait phones.
        return modes.asSequence()
            .mapNotNull { (w, h) -> GenshinResolution.NATIVE.dimensions(w, h) }
            .maxByOrNull { (w, h) -> w.toLong() * h }
            ?: GenshinResolution.NATIVE.dimensions(fallback.first, fallback.second)
    }

    companion object {
        // Do not turn a retired preset into a higher load or reuse the old manual frame cap.
        fun read(values: Map<String, *>) = ZenlessSettings(
            enhanceResolution = values[GenshinEngine.RES] == GenshinResolution.NATIVE.stored,
            frameMenu = values[GenshinEngine.FRAME_MENU] == true,
            antiFade = values[GenshinEngine.ANTI_FADE] == true,
            hideUid = values[GenshinCaption.ENABLED] == true,
        )
    }
}
