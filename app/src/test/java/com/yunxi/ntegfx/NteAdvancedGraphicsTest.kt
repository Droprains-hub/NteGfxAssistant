package com.yunxi.ntegfx

import com.yunxi.ntegfx.core.config.ConfigCodec
import com.yunxi.ntegfx.data.GfxParams
import com.yunxi.ntegfx.data.ParamSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NteAdvancedGraphicsTest {
    private val legacy = listOf(
        "foliage.DensityScale=0.88", "grass.DensityScale=0.7", "r.SkeletalMeshLODRadiusScale=4",
        "r.BloomQuality=4", "r.VolumetricFog=0", "r.LumenScene.ViewDistanceOverride=8000",
    )
    private val engine = "[/Script/Engine.RendererSettings]\n[ConsoleVariables]\n" + legacy.joinToString("\n")
    private val high = GfxParams(
        shadowQuality = 3, reflectionQuality = 3, distView = 3,
        distFoliage = 3, distMeshLod = 3, distStreaming = 3,
    )

    @Test fun memorySettingsRoundTripAcrossPoolAndMipChanges() {
        assertTrue(6144 in ParamSpec.streamingPoolOptions)
        var current = engine
        for (pool in ParamSpec.streamingPoolOptions + 0) {
            for (drop in listOf(true, false)) {
                val params = GfxParams(streamingPoolMb = pool, streamingDropMips = drop, streamingMipBias = 2)
                current = ConfigCodec.buildEngine(current, params)
                val parsed = ConfigCodec.parseParams(null, null, current)
                assertEquals(pool, parsed.streamingPoolMb)
                assertEquals(drop, parsed.streamingDropMips)
                assertEquals(2, parsed.streamingMipBias)
                val keys = current.lines().filter { it.startsWith("r.Streaming.DropMips=") }
                assertEquals(listOf("r.Streaming.DropMips=" + if (drop) "1" else "0"), keys)
                if (pool == 0) assertFalse(current.contains("r.Streaming.PoolSize="))
            }
        }
    }

    @Test fun legacyFixedPoolWithMissingDropMipsPreservesOff() {
        val existing = engine + "\nr.Streaming.UseFixedPoolSize=1\nr.Streaming.PoolSize=6144\n" +
            "r.Streaming.MaxTempMemoryAllowed=32\nr.Streaming.MaxEffectiveScreenSize=1920\n"
        val parsed = ConfigCodec.parseParams(null, null, existing)
        assertEquals(6144, parsed.streamingPoolMb)
        assertFalse(parsed.streamingDropMips)
        assertTrue("r.Streaming.DropMips=0" in ConfigCodec.buildEngine(existing, parsed).lines())
        assertTrue(ConfigCodec.parseParams(null, null, engine).streamingDropMips)
    }

    @Test fun initializationAndApplyKeepRequestedFrameRateAndTextureSettings() {
        val params = GfxParams(frameRateLimit = 144, streamingPoolMb = 6144, streamingDropMips = false)
        val (game, device, initialEngine) = ConfigCodec.prepareTemplate(
            "[/Script/HTGame.HTGameUserSettings]\nFrameRateLimit=60", "[Android DeviceProfile]", engine,
            params, 1920, 1080,
        )
        val initial = ConfigCodec.parseParams(game, device, initialEngine)
        assertEquals(144, initial.frameRateLimit)
        assertEquals(6144, initial.streamingPoolMb)
        assertFalse(initial.streamingDropMips)
        val next = ConfigCodec.buildGameUserSettings(game, initial.copy(frameRateLimit = 120), 1920, 1080)
        assertEquals(120, ConfigCodec.parseParams(next, device, initialEngine).frameRateLimit)
    }

    @Test fun retiredSettingsAndLumenQualityAreUntouched() {
        val parsed = ConfigCodec.parseParams(null, null, engine)
        val initial = ConfigCodec.prepareTemplate(
            "[/Script/HTGame.HTGameUserSettings]", "[Android DeviceProfile]", engine, high, 1920, 1080,
        ).third
        for (result in listOf(initial, ConfigCodec.buildEngine(engine, parsed), ConfigCodec.buildEngine(engine, high))) {
            val lines = result.lines()
            for (key in legacy) assertEquals(key, listOf(key), lines.filter { it.substringBefore('=') == key.substringBefore('=') })
            assertFalse(result.contains("r.LightShaftQuality="))
            assertFalse(result.contains("r.Lumen.Reflections.DownsampleFactor="))
        }
    }

    @Test fun highTierWritesSeventeenKeysAndOffClearsThem() {
        val values = listOf(
            "r.Shadow.MaxResolution=8192", "r.Shadow.MaxCSMResolution=8192",
            "r.Shadow.DistanceScale=3", "r.Shadow.RadiusThreshold=0.007",
            "r.SSR.Quality=4", "r.SSGI.Quality=4", "r.ReflectionCaptureResolution=1024",
            "r.SSR.MaxRoughness=1", "r.Reflections.Denoiser.ReconstructionSamples=64",
            "r.SkyLight.CubemapMaxResolution=512", "r.VRS.SSR=0", "r.ViewDistanceScale=6",
            "foliage.LODDistanceScale=6", "grass.CullDistanceScale=6", "r.StaticMeshLODDistanceScale=0.1667",
            "wp.Runtime.HLODLoadingRangeScale=6", "wp.Runtime.GridLoadingRangeScale=6",
        )
        val applied = ConfigCodec.buildEngine(engine, high)
        val off = ConfigCodec.buildEngine(applied, GfxParams())
        for (line in values) {
            assertTrue(line, line in applied.lines())
            assertFalse(line, off.lines().any { it.startsWith(line.substringBefore('=') + "=") })
        }
    }
}
