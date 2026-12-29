package com.yunxi.ntegfx.wuwa

import java.io.File
import java.nio.ByteOrder
import java.util.zip.ZipFile

/** Only the reviewed wardrobe packages may skip WWMI conversion. ZIP names and compression may vary. */
internal object PcWinter {
    const val LYNAE_ID = "5d61379d9ab366dc9d9a7a17c0f38c75dd0c539b3cb462bfbdb00fceb4c1dfe9"
    const val ROVER_ID = "d19dbe8a7bd609eb4f5589dc023cfa1fcee5176726273bd86822fc30eb726d5d"

    const val XMAS_ID = "35e3a9db02d06e66506216b44c736fe6fb4ba732669dfb7b67d855baf47a3c3e"
    const val SILVER_ID = "350ae107f27085b693532f31e4e8b8277ef80d12177fd09b58b791c0c3fd4322"
    const val SNOW_ID = "3864be0a893995772ad2932a38db562f2cb2bb48737f62b5981779e5704ec325"
    private const val SNOW_BYTES = 1991352L
    private const val XMAS_BYTES = 1818144L
    private const val SILVER_BYTES = 2951200L
    val snow = PcSelection(SNOW_ID, "琳奈 · 圣诞套装（长筒袜）")
    val xmas = PcSelection(XMAS_ID, "琳奈 · 圣诞套装（短袜）")
    val silver = PcSelection(SILVER_ID, "女漂泊者 · 银发侦探")

    val builtIns = listOf(silver, xmas, snow)
    // Promote only known packages. An unrelated import may use the same display name.
    fun find(id: String?): PcSelection? = when (id) {
        ROVER_ID, SILVER_ID -> silver
        LYNAE_ID, SNOW_ID -> snow
        XMAS_ID -> xmas
        else -> null
    }

    fun prepareBuiltIn(item: PcSelection, stage: File, open: (String) -> java.io.InputStream) {
        val directory = when (item) {
            silver -> "detective"
            xmas -> "christmas_short"
            snow -> "christmas_long"
            else -> error("unknown-winter-outfit")
        }
        for (name in listOf(PcFiles.BODY, PcFiles.BODY_TEX)) {
            open("model-lab/winter/$directory/$name").use { input ->
                stage.resolve(name).outputStream().buffered().use { output -> input.copyTo(output) }
            }
        }
        stage.resolve(PcTarget.FILE).writeText(if (item == silver) "PlayerFemale|Body" else "Linnai|Body")
        check(PcFiles.fingerprint(stage) == item.id) { "winter-integrity" }
    }

    private fun variantGroup(id: String) = when (id) {
        LYNAE_ID, XMAS_ID, SNOW_ID -> 1
        ROVER_ID, SILVER_ID -> 2
        else -> 0
    }

    fun variants(a: String, b: String): Boolean {
        val group = variantGroup(a)
        return group != 0 && group == variantGroup(b)
    }

    private val outfits = mapOf(
        "Linnai|Body" to PcSelection(LYNAE_ID, "琳奈 · 圣诞全套（白色连裤袜）"),
        "PlayerFemale|Body" to PcSelection(ROVER_ID, "女漂泊者 · 女侦探"),
    )
    private val limits = mapOf(
        PcTarget.FILE to 64,
        PcFiles.BODY to 12 * 1024 * 1024,
        PcFiles.BODY_TEX to 18 * 1024 * 1024,
    )

    // A marker selects a candidate only. Never persist it before checking the staged bytes.
    fun candidate(file: File): PcSelection? = ZipFile(file).use { zip ->
        val marker = zip.getEntry(PcTarget.FILE) ?: return null
        require(zip.size() == limits.size && limits.all { (name, cap) ->
            val entry = zip.getEntry(name)
            entry != null && entry.name == name && entry.size in 1L..cap.toLong()
        }) { "winter-layout" }
        val text = WwmiMeshReader.read(zip, marker, 64, "winter").array().decodeToString()
        // Length is a cheap discriminator only. The fingerprint covers the three staged files.
        val bytes = zip.getEntry(PcFiles.BODY).size
        when {
            text == "Linnai|Body" && bytes == SNOW_BYTES -> snow
            text == "Linnai|Body" && bytes == XMAS_BYTES -> xmas
            text == "PlayerFemale|Body" && bytes == SILVER_BYTES -> silver
            else -> requireNotNull(outfits[text]) { "winter-target" }
        }
    }

    fun prepare(file: File, stage: File, item: PcSelection) {
        require(candidate(file) == item) { "winter-target" }
        ZipFile(file).use { zip ->
            for ((name, cap) in limits) {
                val data = WwmiMeshReader.read(zip, zip.getEntry(name), cap, "winter")
                if (name == PcFiles.BODY_TEX) {
                    data.order(ByteOrder.BIG_ENDIAN)
                    require(data.limit() >= 24 && data.getInt(0) == 0x89504e47.toInt() &&
                        data.getInt(12) == 0x49484452 && data.getInt(16) == 2048 && data.getInt(20) == 2048
                    ) { "winter-texture" }
                }
                stage.resolve(name).writeBytes(data.array())
            }
        }
        require(PcFiles.fingerprint(stage) == item.id) { "winter-integrity" }
    }
}
