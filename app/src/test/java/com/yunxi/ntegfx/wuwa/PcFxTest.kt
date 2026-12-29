package com.yunxi.ntegfx.wuwa

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Test

class PcFxTest {
    private val ini="[Constants]\r\r\npersist global \$Hue = 30\nglobal \$Saturation = 0.7\n" +
        "global \$Value = 1.0\nglobal \$Brightness = 1.0\n[Present]\nglobal \$Hue = 0"
    private fun read(vararg entries: Pair<String,String>): PcFx {
        val file=File.createTempFile("preset",".zip")
        try {
            ZipOutputStream(file.outputStream()).use { z ->
                for ((name,text) in entries) {
                    z.putNextEntry(ZipEntry(name))
                    z.write(text.toByteArray())
                    z.closeEntry()
                }
            }
            return PcFx.read(file)
        } finally { file.delete() }
    }

    @Test fun staticOnly() {
        assertEquals(PcFx(30f,.7f,1f),read("fx/ColorSetting.ini" to ini,
            "fx/code.hlsl" to "ignored", "fx/mod.ini" to "ignored"))
    }
    @Test fun rejectAmbiguityAndInvalidInput() {
        val n="ColorSetting.ini"
        assertTrue(runCatching { read(n to ini,"a/$n" to ini) }.isFailure)
        assertTrue(runCatching { read("../$n" to ini) }.isFailure)
        for (s in listOf(" ".repeat(65537)+ini,ini.replace("0.7","NaN"),ini.replace("30","361"),
                ini.replace("30","30 + 1"),ini.replace("30","30\nglobal \$Hue = 10"),
                ini.replace("Brightness = 1.0","Brightness = 0.5"),ini.replace("[Constants]","[Present]"))) {
            assertTrue(runCatching { read(n to s) }.isFailure)
        }
    }
    @Test fun mobileChannels() {
        val red=0x6f0000ff
        assertEquals(0x6f00ff00,PcFx(120f,1f,1f).shadeBgr(red))
        assertEquals(0x6fff0000,PcFx(-120f,1f,1f).shadeBgr(red))
        assertEquals(0x6f808080,PcFx(0f,0f,.5f).shadeBgr(red))
        val normal=PcFx(0f,1f,1f)
        for (i in 0..65535 step 17) {
            val pixel=i*32933
            assertEquals(pixel,normal.shadeBgr(pixel))
        }
    }
    @Test fun keepAtlasRegionsDisjoint() {
        val map=(0..15).associateWith { it.toString() }
        val mat=PcMaterials(map.keys,map,false,PcFx.parse(ini))
        for (tile in map.keys) for (f in listOf(0f,1f)) {
            assertTrue(mat.uv(tile,0,f)>.5f && mat.uv(tile,0,f)<.75f)
            assertTrue(mat.uv(tile,1,f)>0f && mat.uv(tile,1,f)<.5f)
        }
        assertTrue(runCatching { PcMaterials(map.keys,map,true,PcFx.parse(ini)) }.isFailure)
    }
    @Test fun externalPresetWhenProvided() {
        val file=System.getenv("NTE_TEST_FX") ?: return
        assertEquals(PcFx(30f,.7f,1f),PcFx.read(File(file)))
    }
}
