package com.yunxi.ntegfx

import com.yunxi.ntegfx.core.config.ConfigCodec
import com.yunxi.ntegfx.core.config.IniDocument
import com.yunxi.ntegfx.data.GfxParams
import com.yunxi.ntegfx.data.ParamKey
import com.yunxi.ntegfx.ui.text.UiStrings
import org.junit.Assert.*
import org.junit.Test

class LumenQualityTest {
    private val base = GfxParams(forceLumen = true)
    private val device = "[Android_A DeviceProfile]\nCVars=r.Vulkan.UseMobileLumenShaderPlatform=1"
    private val renderer = "/Script/Engine.RendererSettings"
    private val cv = "ConsoleVariables"
    private val seed = "[$renderer]\nr.Color.Min=0\n[$cv]\nUnrelated=42\n"
    private val keys = listOf(
        "r.LumenScene.ViewDistanceOverride", "r.Lumen.TraceDistanceScale",
        "r.Lumen.Reflections.DownsampleFactor", "r.Lumen.Reflections.MaxRoughnessToTrace",
        "r.Lumen.Reflections.ScreenSpaceReconstruction.NumSamples",
        "r.Lumen.IrradianceFieldGather.GridResolution",
        "r.Lumen.IrradianceFieldGather.NumProbesToTraceBudget",
        "r.LumenScene.SurfaceCache.CardMaxResolution",
    )
    private val common = listOf(
        "r.Lumen.Reflections.Allow", "r.Lumen.Reflections.ScreenTraces",
        "r.Lumen.Reflections.SampleSceneColorAtHit", "r.Lumen.Reflections.ScreenSpaceReconstruction",
        "r.Lumen.Reflections.Temporal",
    )
    private val values = listOf(
        "12500 1 2 0.38 2 56 240 256",
        "20000 1.5 2 0.42 3 64 400 512",
        "30000 2.25 1 0.5 4 72 600 512",
    )

    private fun parse(engine: String) = ConfigCodec.parseParams(null, device, engine)

    private val enabled = base.copy(lumenEnhanced = true)
    private fun checkEnhanced(text: String) {
        assertTrue(parse(text).lumenEnhanced)
        val doc = IniDocument.parse(text)
        val expected = common.associateWith { "1" } + mapOf(
            keys[2] to "1", keys[3] to "1.0", keys[4] to "8", keys[7] to "1024",
        )
        expected.forEach { (key, value) ->
            assertEquals(key, value, doc.get(key, cv))
            assertEquals(1, doc.keysIn(cv).count { it.equals(key, true) })
        }
        assertEquals("1", doc.get("r.ReflectionMethod", renderer))
    }

    @Test fun upgradesPreviousEnhancementAndRestoresOriginal() {
        val original = seed + keys[3] + "=0.35\n"
        val previous = ConfigCodec.buildEngine(original, enabled)
            .replace("MaxRoughnessToTrace=1.0", "MaxRoughnessToTrace=0.5")
            .replace("NumSamples=8", "NumSamples=4")
            .replace("CardMaxResolution=1024", "CardMaxResolution=512")
        assertFalse(parse(previous).lumenEnhanced)
        val upgraded = ConfigCodec.buildEngine(previous, enabled)
        checkEnhanced(upgraded)
        assertEquals("0.35", IniDocument.parse(ConfigCodec.buildEngine(upgraded, base)).get(keys[3], cv))
    }

    @Test fun bothPaths() {
        val engine = ConfigCodec.buildEngine(null, enabled)
        checkEnhanced(engine)
        checkEnhanced(ConfigCodec.buildEngine(engine, enabled))
        checkEnhanced(ConfigCodec.prepareTemplate("", device, seed, enabled, 2780, 1264).third)
        for (i in listOf(0, 1, 5, 6)) assertFalse(engine.contains(keys[i]))
    }

    @Test fun restoresOriginalAndMissingKeys() {
        val original = seed + keys[2] + "=3\n"
        val engine = ConfigCodec.buildEngine(original, enabled)
        for (params in listOf(base, GfxParams(), enabled.copy(forceLumen = false))) {
            val off = ConfigCodec.buildEngine(engine, params)
            assertFalse(parse(off).lumenEnhanced)
            assertEquals("3", IniDocument.parse(off).get(keys[2], cv))
            assertFalse(off.contains(keys[4]))
        }
    }

    @Test fun migratesEachOldTierWithoutKeepingProbeOverrides() {
        for (tier in values) {
            val old = seed + "; NteGfx.LumenQuality\n" +
                (common.drop(1).associateWith { "1" } + keys.zip(tier.split(' '))).entries.joinToString("\n") { "${it.key}=${it.value}" } +
                "\n; NteGfx.LumenQuality.Previous ${keys[0]}=123\n; NteGfx.LumenQuality.Previous ${keys[2]}=3\n"
            assertTrue(parse(old).lumenEnhanced)
            val migrated = ConfigCodec.buildEngine(old, enabled)
            checkEnhanced(migrated)
            assertEquals("123", IniDocument.parse(migrated).get(keys[0], cv))
            assertFalse(migrated.contains(keys[5]))
            assertFalse(migrated.contains("NteGfx.LumenQuality"))
            val restored = ConfigCodec.buildEngine(migrated, base)
            assertEquals("3", IniDocument.parse(restored).get(keys[2], cv))
        }
    }

    @Test fun rejectsBrokenSettings() {
        val text = ConfigCodec.buildEngine(seed, enabled)
        assertFalse(parse(text.replace("r.ReflectionMethod=1", "r.ReflectionMethod=2")).lumenEnhanced)
        assertFalse(parse(text.replace("r.Lumen.Reflections.Temporal=1", "")).lumenEnhanced)
        assertFalse(parse(text + "[$cv]\nr.Lumen.Reflections.Temporal=0\n").lumenEnhanced)
    }

    @Test fun independentOfSsrFrameRateAndWaterOrGlassSettings() {
        val custom = seed + "r.Water.SingleLayer.Reflection=3\nr.Lumen.TranslucencyReflections.FrontLayer.Allow=0\n"
        val params = base.copy(unlockLumenFps = true, reflectionQuality = 2)
        val enabled = params.copy(lumenEnhanced = true)
        val diff = enabled.diffFrom(params).single()
        assertEquals(ParamKey.LUMEN_ENHANCED, diff.key)
        assertTrue(UiStrings(false).diffLine(diff).contains("关 → 开"))
        val before = ConfigCodec.buildEngine(custom, params)
        val after = ConfigCodec.buildEngine(before, enabled)
        assertEquals(before, ConfigCodec.buildEngine(after, params))
        assertEquals(ConfigCodec.buildDeviceProfiles(device, params), ConfigCodec.buildDeviceProfiles(device, enabled))
        assertTrue(after.contains("r.Water.SingleLayer.Reflection=3"))
        assertTrue(after.contains("r.Lumen.TranslucencyReflections.FrontLayer.Allow=0"))
        assertTrue(after.contains("r.SSR.Quality=4"))
    }
}

