package com.yunxi.ntegfx

import com.yunxi.ntegfx.core.NteLoginMedia
import com.yunxi.ntegfx.core.config.ConfigCodec
import com.yunxi.ntegfx.data.Channel
import com.yunxi.ntegfx.data.GfxParams
import com.yunxi.ntegfx.xposed.NteGuard
import org.junit.Assert.*
import org.junit.Test

class NteCompatibilityTest {
    @Test fun oneWindowScaleAcrossRepeatedApplications() {
        val params = GfxParams(renderScale = 0.5f, forceLumen = true, unlockLumenFps = true)
        val secondary = "r.SecondaryScreenPercentage.GameViewport"
        val old = "[Android_Test DeviceProfile]\r\nCVars=r.MobileContentScaleFactor=1\r\n" +
            "+CVars=r.LargeScreenScaleFactorDeviation=0.15\r\nCVars=$secondary=50\r\nCVars=r.ScreenPercentage=50\r\n"
        val device = ConfigCodec.buildDeviceProfiles(old,params)
        assertEquals(device, ConfigCodec.buildDeviceProfiles(device,params))
        assertEquals(1,device.lines().count { it == "CVars=r.LargeScreenScaleFactorDeviation=0" })
        assertTrue("r.MobileContentScaleFactor=0.5" in device)
        assertTrue("r.ScreenPercentage=100" in device)
        assertFalse(secondary in device)
        val engine = ConfigCodec.buildEngine("[ConsoleVariables]\n$secondary=50\n[SystemSettings]\n$secondary=50\n",params)
        assertFalse(secondary in engine)
        val gus = ConfigCodec.buildGameUserSettings(null,params,2880,1800)
        assertTrue("MobileRes=100.000000" in gus)
        assertTrue("ScreenPercentage=100" in gus)
    }

    @Test fun distinctMediaFoldersMatchModulePackages() {
        val packages = listOf(Channel.OFFICIAL.pkg, Channel.BILI.pkg, Channel.INTL.pkg)
        assertEquals(NteGuard.PACKAGES, packages.toSet())
        val dirs = packages.map { NteLoginMedia.directory(it) }
        assertEquals(packages.size,dirs.toSet().size)
        packages.zip(dirs).forEach { (pkg,dir) -> assertTrue(dir.endsWith("/$pkg/files/ntegfx_hook/login")) }
        assertThrows(IllegalArgumentException::class.java) { NteLoginMedia.directory("com.example.other") }
    }
}
