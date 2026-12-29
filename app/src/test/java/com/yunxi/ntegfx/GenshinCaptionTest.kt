package com.yunxi.ntegfx

import com.yunxi.ntegfx.data.GenshinCaption
import org.junit.Assert.assertEquals
import org.junit.Test
import com.yunxi.ntegfx.data.GenshinRegion
import com.yunxi.ntegfx.data.StarRailRegion
import com.yunxi.ntegfx.data.WatermarkTarget

class GenshinCaptionTest {
    @Test fun fixedWatermark() {
        assertEquals("UID：已隐藏", GenshinCaption.WATERMARK)
    }

    @Test fun phonePageAlreadyIncludesItsOwnUidPrefix() {
        val visible = GenshinCaption.PHONE_VALUE.replace(Regex("<[^>]+>"), "")
        assertEquals(GenshinCaption.WATERMARK, "UID" + visible)
    }

    @Test fun separateWatermarkTargetsAndPreferences() {
        val servers = GenshinRegion.entries + StarRailRegion.entries
        assertEquals(6, servers.map { it.prefs }.distinct().size)
        for (server in StarRailRegion.entries) {
            assertEquals(server, StarRailRegion.ofPackage(server.pkg))
            assertEquals(null, StarRailRegion.ofPackage(server.pkg + ":helper"))
            assertEquals("/UIRoot/AboveDialog/BetaHintDialog(Clone)/Contents/VersionText",
                WatermarkTarget.forServer(server).path)
            assertEquals("/UIRoot/Page/MobilePhoneMainPage(Clone)/Content/Content/LeftPlane/Tittle/UID/NumText",
                WatermarkTarget.forServer(server).phoneLabel)
        }
        for (server in GenshinRegion.entries) {
            val target = WatermarkTarget.forServer(server)
            assertEquals("TxtUID", target.path)
            assertEquals(null, target.phoneLabel)
            assertEquals(4000L, target.initialDelayMs)
            assertEquals(5000L, target.refreshMs(1000, true))
        }
    }

    @Test fun starRailRefreshSlowsAfterStartup() {
        val target = WatermarkTarget.STAR_RAIL
        assertEquals(500L, target.initialDelayMs)
        assertEquals(250L, target.refreshMs(59999L, true))
        assertEquals(1000L, target.refreshMs(60000L, true))
        assertEquals(500L, target.refreshMs(100L, false))
    }
}
