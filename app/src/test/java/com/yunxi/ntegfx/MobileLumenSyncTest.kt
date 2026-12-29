package com.yunxi.ntegfx

import com.yunxi.ntegfx.core.config.ConfigCodec
import com.yunxi.ntegfx.core.config.IniDocument
import com.yunxi.ntegfx.data.GfxParams
import org.junit.Assert.*
import org.junit.Test

class MobileLumenSyncTest {
    private val section = "/Script/HTGame.HTGameUserSettings"
    private val game = "[$section]\nGIMethod=-1\nReflectionMethod=2\nbMobileLumen=True\n[Other]\nReflectionMethod=0\n"
    private val device = "[Android_A DeviceProfile]\r\n+CVars=r.DistanceFields=0\r\nCVars=r.MobileGSR.Mode=0\r\n[Other]\r\nCVars=r.DistanceFields=0\r\n"
    private val on = GfxParams(forceLumen = true)
    private val off = on.copy(forceLumen = false)

    @Test fun syncAndRestore() {
        val (g, d, _) = ConfigCodec.prepareTemplate(game, device, "", on, 1920, 1080, listOf("Android_iPA2691"))
        val again = ConfigCodec.buildGameUserSettings(g, on, 1920, 1080)
        for (source in listOf(g, again, ConfigCodec.buildGameUserSettings(game, on, 1920, 1080))) {
            val doc = IniDocument.parse(source)
            assertEquals("1", doc.get("ReflectionMethod", section))
            assertEquals("1", doc.get("GIMethod", section))
            assertEquals("0", doc.get("ReflectionMethod", "Other"))
            assertEquals(1, doc.keysIn(section).count { it == "ReflectionMethod" })
        }
        val restored = IniDocument.parse(ConfigCodec.buildGameUserSettings(again, off, 1920, 1080))
        assertEquals("2", restored.get("ReflectionMethod", section))
        assertEquals("-1", restored.get("GIMethod", section))
        val next = ConfigCodec.buildDeviceProfiles(d, on)
        for (profile in listOf("Android_A", "Android_iPA2691")) {
            assertEquals("1", ConfigCodec.readProfileCvar(next, profile, "r.DistanceFields"))
        }
        assertEquals(2, next.lines().count { it == "CVars=r.DistanceFields=1" })
        val clean = ConfigCodec.buildDeviceProfiles(next, off)
        assertTrue(clean.contains("+CVars=r.DistanceFields=0"))
        assertTrue(clean.contains("CVars=r.MobileGSR.Mode=0"))
        assertNull(ConfigCodec.readProfileCvar(clean, "Android_iPA2691", "r.DistanceFields"))
        assertFalse(clean.contains("NteGfx.LumenDistance"))
    }
}
