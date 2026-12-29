package com.yunxi.ntegfx

import com.yunxi.ntegfx.wuwa.PresetResolution
import com.yunxi.ntegfx.wuwa.ConfigRepository
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class PresetResolutionTest {
    @Test fun defaultAndSavedScalesAreIndependentOfQuality() {
        assertEquals(PresetResolution.MEDIUM, PresetResolution.fromScale(null))
        assertEquals(PresetResolution.MEDIUM, PresetResolution.fromScale("invalid"))
        assertEquals(listOf("1.5", "2.5", "3.5"), PresetResolution.entries.map { it.scale })
        PresetResolution.entries.forEach { assertEquals(it, PresetResolution.fromScale(it.scale)) }
    }

    @Test fun onlyMcsfChangesAndAmbiguousCommandsAreRejected() {
        val template = "Client.uproject\t-MCSF=4.0  -DisableScreenPercentage=1 -other=4.0\r\n"
        val output = PresetResolution.LOW.commandLine(template)
        assertEquals(template.replace("MCSF=4.0", "MCSF=1.5"), output)
        assertEquals(output, PresetResolution.LOW.commandLine(output))
        for (bad in listOf("-other-mcsf=2", "-mcsf=", "-mcsf=x", "-mcsf=1 -MCSF=2")) {
            assertThrows(IOException::class.java) { PresetResolution.HIGH.commandLine(bad) }
        }
    }

    @Test fun builtInPresetsAreDisabled() {
        assertEquals(false, ConfigRepository.PRESETS_AVAILABLE)
    }
}
