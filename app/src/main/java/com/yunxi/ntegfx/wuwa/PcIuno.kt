package com.yunxi.ntegfx.wuwa

/** A verified layout, selected by WwmiLibrary's digest of the entire input.
 * Only use the original clothing slots on this exact edition. Its two DDS
 * files are face variants and cannot be substituted for outfit textures. */
internal object PcIuno {
    private const val CROSS_101 = "e518ac2e6916d7988e958f3d75cc66fdc2444302afb1b06b900c65fda68a3079"
    fun matches(archiveName: String) = archiveName.substringBefore('_') == CROSS_101

    // ResourceTexture11 is the author's enabled makeup. ResourceTexture11d is the alternative.
    fun makeup(textures: List<String>) = textures.single {
        it.replace('\\','/').substringAfterLast('/').equals("Components-2 t=8e0e454d.dds",true)
    }

    fun convert(mesh: WwmiMeshReader.Mesh, base: ByteArray): PcGarment.Result {
        require(mesh.count==78720 && mesh.triangles==101440 && mesh.draws.size==15)
        // Original enabled outfit, including both skirt layers. Preserve game face and hair.
        val groups=linkedMapOf(3 to 3..6, 4 to 7..9, 5 to 10..12, 7 to 14..14)
        val draws=groups.values.flatten().toSet()
        val slots=groups.flatMap { (slot, range) -> range.map { slot } }.toIntArray()
        val materials=PcMaterials(draws,draws.associateWith { null },true,gameSlots=slots)
        return PcGarment.convert(mesh,base,PcSlot.OUTFIT,PcAxes.IUNO_CM,draws,materials)
    }
}
