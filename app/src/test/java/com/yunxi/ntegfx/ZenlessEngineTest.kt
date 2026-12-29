package com.yunxi.ntegfx

import com.yunxi.ntegfx.data.GenshinCaption
import com.yunxi.ntegfx.data.GenshinEngine
import com.yunxi.ntegfx.data.GenshinResolution
import com.yunxi.ntegfx.data.ZenlessSettings
import com.yunxi.ntegfx.xposed.ZenlessController
import com.yunxi.ntegfx.xposed.ZenlessEngine
import com.yunxi.ntegfx.xposed.ZenlessFrames
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class ZenlessEngineTest {
    private class Player(val capabilities: Int = 3) : ZenlessEngine {
        var attached = 0
        val rates = mutableListOf<Int>()
        val modes = mutableListOf<Int?>()
        val requests = mutableListOf<Pair<Int, Int>>()
        var current = 1920 to 1200
        var samples = 0
        var scale = 1f
        var scaleChecks = 0
        var scaleChanges = 0
        var forced = false
        var busy = false
        var selection = 0
        var fades = 0
        var hides = 0
        val saved = mutableListOf<Int>()
        val captions = mutableListOf<Int>()

        override fun menu(selected: Int): Int {
            captions += selected
            return selection
        }
        override fun antiFade() = true.also { fades++ }
        val uidCaptions = mutableListOf<String>()
        override fun replaceUid(caption: String): Boolean {
            uidCaptions += caption
            hides++
            return true
        }

        override fun attach() = capabilities.also { attached++ }
        override fun targetRate(fps: Int): Int {
            rates += fps
            return if (forced) 45 else fps
        }
        override fun screenSize(): Long {
            samples++
            return (current.first.toLong() shl 32) or current.second.toLong()
        }
        override fun ensureRenderScale(): Float {
            scaleChecks++
            val before = scale
            if (before > 0 && before < 1f) {
                scale = 1f
                scaleChanges++
            }
            return before
        }
        override fun requestSize(width: Int, height: Int): Boolean {
            if (busy) return false
            requests += width to height
            return true
        }
        fun session(
            fps: Int = 120,
            size: Pair<Int, Int>? = 2880 to 1800,
            menu: Boolean = fps != 0,
            fade: Boolean = false,
            uid: Boolean = false,
            peak: Int = 120,
        ) = ZenlessController(this, size, menu, fade, uid, fps, peak, { saved += it }, { modes += it }, {})
    }

    @Test fun nativeIsTheOnlyResolutionAndOldFrameCapsAreIgnored() {
        assertFalse(ZenlessSettings.read(emptyMap<String, Any>()).enhanceResolution)
        val unrelated = mapOf(
            GenshinEngine.PC_UI to true, GenshinEngine.FRAME_MENU to "true",
            GenshinEngine.ANTI_FADE to 1, GenshinCaption.ENABLED to "yes",
            GenshinEngine.EFFECTS to true, GenshinEngine.RES to "K3",
        )
        for (value in listOf(-1, 0, 1000, "120", 144L, true)) {
            assertEquals(ZenlessSettings(), ZenlessSettings.read(unrelated + (GenshinEngine.FPS to value)))
        }
        for (rate in listOf(1, 30, 60, 90, 91, 120, 121, 137, 144, 165, 999)) {
            for (tier in GenshinResolution.entries) {
                val saved = mapOf(GenshinEngine.FPS to rate, GenshinEngine.RES to tier.stored)
                val settings = ZenlessSettings.read(saved)
                assertEquals(tier == GenshinResolution.NATIVE, settings.enhanceResolution)
                assertEquals(
                    if (tier == GenshinResolution.NATIVE) tier else GenshinResolution.ORIGINAL,
                    settings.resolution,
                )
            }
        }
    }

    @Test fun originalAndUnsupportedBuildsAreInert() {
        val player = Player()
        player.session(0, null).frame(0)
        assertEquals(0, player.attached)
        val unsupported = Player(0)
        val session = unsupported.session()
        listOf(0L, 1_000, 4_500, 20_000).forEach(session::frame)
        assertEquals(1, unsupported.attached)
        assertEquals(0, unsupported.samples)
        assertTrue(unsupported.rates.isEmpty() && unsupported.modes.isEmpty())
    }

    @Test fun rateRequestsRequireReadbackAndDoNotOverrideTheForce45Flag() {
        val player = Player(ZenlessController.RATE)
        val session = player.session()
        session.frame(0)
        session.frame(6_000)
        session.frame(6_020)
        session.frame(6_250)
        player.forced = true
        session.frame(6_500)
        session.frame(6_750)
        player.forced = false
        session.frame(7_000)
        assertEquals(List(5) { 120 }, player.rates)
        assertEquals(listOf(120, null, 120), player.modes)
        assertEquals(0, player.samples)
    }

    @Test fun screenOnlyRequestsPreserveGameFpsAndWaitForLandscape() {
        val player = Player(ZenlessController.SCREEN)
        val session = player.session()
        session.frame(0)
        session.frame(3_500)
        assertTrue(player.requests.isEmpty())
        player.current = 1200 to 1920
        session.frame(4_000)
        player.current = 0 to 0
        session.frame(4_250)
        player.current = 1920 to 1200
        player.busy = true
        session.frame(4_500)
        assertTrue(player.requests.isEmpty())
        player.busy = false
        session.frame(8_500)
        player.current = 2880 to 1800
        session.frame(12_500)
        assertEquals(listOf(player.current), player.requests)
        assertTrue(player.rates.isEmpty() && player.modes.isEmpty())
    }

    @Test fun cameraScaleIsCheckedEvenAtNativeOutputAndAfterSceneChanges() {
        val player = Player().apply {
            current = 2880 to 1800
            scale = 0.5f
        }
        val session = player.session(0)
        for (t in 0L until 6_000 step 250) session.frame(t)
        assertEquals(0, player.scaleChecks)
        for (t in 6_000L until 12_000 step 250) session.frame(t)
        assertEquals(3, player.scaleChecks)
        assertEquals(1, player.scaleChanges)
        assertEquals(1f, player.scale)
        player.scale = 0.75f
        session.frame(12_000)
        assertEquals(2, player.scaleChanges)
        assertEquals(1f, player.scale)
        player.scale = 1.25f
        session.frame(14_000)
        assertEquals(1.25f, player.scale)
        assertTrue(player.requests.isEmpty() && player.rates.isEmpty())
    }

    @Test fun noDimensionIsReducedEvenIfTheDisplayModeIsSmallerOrNarrower() {
        val p = Player()
        val session = p.session(0)
        session.frame(0)
        for ((index, size) in listOf(3200 to 2000, 3000 to 1600, 2700 to 1920).withIndex()) {
            p.current = size
            session.frame(6_000L + index * 4_000L)
        }
        assertEquals(3, p.scaleChecks)
        assertTrue(p.requests.isEmpty())
    }

    @Test fun otherFeaturesAndInvalidScreensNeverActivateCameraScaling() {
        val p = Player()
        val off = p.session(120, size = null, uid = true, fade = true)
        val on = p.session(0)
        off.frame(0)
        on.frame(0)
        for ((index, size) in listOf(0 to 0, 1080 to 2160, 9000 to 2000).withIndex()) {
            p.current = size
            off.frame(6_000L + index * 4_000L)
            on.frame(6_000L + index * 4_000L)
        }
        assertEquals(0, p.scaleChecks)
        assertTrue(p.requests.isEmpty())
        assertTrue(p.rates.isNotEmpty())
    }

    @Test fun resizeStopsAfterThreeAttemptsAndOnlyRestartsAfterStableOutput() {
        val player = Player()
        val session = player.session(0)
        for (t in 0L..40_000 step 250) session.frame(t)
        assertEquals(3, player.requests.size)
        player.current = 2880 to 1800
        for (t in 41_000L..52_000 step 250) session.frame(t)
        assertEquals(3, player.requests.size)
        player.current = 1920 to 1200
        session.frame(52_250)
        assertEquals(4, player.requests.size)
        assertTrue(player.rates.isEmpty())
    }

    @Test fun physicalModesTakePriorityOverScaledMetricsAndAreNeverMixed() {
        val settings = ZenlessSettings(true)
        val pkr = listOf(1080 to 2376, 1264 to 2780, 1264 to 2780)
        assertNull(ZenlessSettings().outputSize(pkr, 1080 to 2376))
        assertEquals(2780 to 1264, settings.outputSize(pkr, 1080 to 2376))
        assertEquals(2780 to 1264, settings.outputSize(pkr.reversed(), 2376 to 1080))
        assertEquals(2880 to 1800, settings.outputSize(listOf(2880 to 1800, 3000 to 1080), 1920 to 1200))
        assertEquals(2520 to 1080, settings.outputSize(listOf(1080 to 2520), 2880 to 1800))
    }

    @Test fun missingOrInvalidModesUseValidatedDisplayMetrics() {
        val settings = ZenlessSettings(true)
        assertEquals(2880 to 1800, settings.outputSize(emptyList(), 1800 to 2880))
        assertEquals(2400 to 1080, settings.outputSize(listOf(0 to 0, 9999 to 5000), 2400 to 1080))
        assertNull(settings.outputSize(listOf(1024 to -1), 0 to 0))
    }

    @Test fun legacyCapCannotForceFpsWhenEnhancingResolution() {
        val settings = ZenlessSettings.read(
            mapOf(GenshinEngine.RES to "NATIVE", GenshinEngine.FPS to 121, GenshinEngine.FRAME_MENU to true),
        )
        val player = Player()
        val session = player.session(0, settings.outputSize(listOf(1264 to 2780), 1080 to 2376))
        session.frame(0)
        session.frame(4_000)
        assertEquals(listOf(2780 to 1264), player.requests)
        assertTrue(player.rates.isEmpty() && player.modes.isEmpty())
    }

    @Test fun moduleRegistrationIsUnique() {
        val modules = File("src/main/resources/META-INF/xposed/java_init.list").readLines()
        assertEquals(1, modules.count { it == "com.yunxi.ntegfx.xposed.ZenlessGraphicsHook" })
    }

    @Test fun switchesAreIndependentAndOffByDefault() {
        val keys = listOf(GenshinEngine.RES, GenshinEngine.FRAME_MENU, GenshinEngine.ANTI_FADE, GenshinCaption.ENABLED)
        for (mask in 0..15) {
            val values = keys.mapIndexed { index, key ->
                val enabled = mask and (1 shl index) != 0
                key to if (index == 0 && enabled) "NATIVE" else enabled
            }.toMap()
            val settings = ZenlessSettings.read(values)
            assertEquals(mask != 0, settings.enabled)
            assertEquals(mask and 1 != 0, settings.enhanceResolution)
            assertEquals(mask and 2 != 0, settings.frameMenu)
            assertEquals(mask and 4 != 0, settings.antiFade)
            assertEquals(mask and 8 != 0, settings.hideUid)
        }
    }

    @Test fun menuAcceptsOnlyTheSevenRatesAndFollowsThePanelForUnlimited() {
        val allowed = listOf(30, 60, 90, 120, 144, 165, -1)
        assertEquals(allowed.sorted(), (-5..999).filter { ZenlessFrames.choice(it) != 0 })
        for (peak in listOf(60, 90, 120, 144, 165)) {
            for (value in allowed) assertEquals(if (value == -1) peak else value, ZenlessFrames.target(value, peak))
        }
        assertEquals(0, ZenlessFrames.target(-1, 0))
        assertEquals(0, ZenlessFrames.target(100, 120))
    }

    @Test fun selectionChangesImmediatelyAndPersistsValuesRatherThanIndices() {
        val p = Player()
        val ui = p.session(0, null, menu = true, peak = 144)
        ui.frame(0)
        p.selection = 1
        ui.frame(6_000)
        assertTrue(p.rates.isEmpty())
        val values = listOf(90, 120, 144, 165, -1, 30, 60)
        for ((i, choice) in values.withIndex()) {
            p.selection = choice
            ui.frame(6_040L + i * 40)
        }
        assertEquals(values, p.saved)
        assertEquals(listOf(90, 120, 144, 165, 144, 30, 60), p.rates)
        assertEquals(listOf(0, 0) + values.dropLast(1), p.captions)
        assertEquals(0, p.samples)
        assertEquals(0, p.hides + p.fades)
        val restart = Player()
        val next = restart.session(-1, null, peak = 90)
        next.frame(0)
        next.frame(6_000)
        assertEquals(listOf(-1), restart.captions)
        assertEquals(listOf(90), restart.rates)
        assertTrue(restart.saved.isEmpty())
    }

    @Test fun unavailableMenuDoesNotApplySavedRateOrDisableTheOtherFeatures() {
        val p = Player()
        p.selection = ZenlessController.UNSUPPORTED
        val ui = p.session(165, fade = true, uid = true)
        listOf(0L, 4_000, 6_000, 6_250, 8_000, 14_000).forEach(ui::frame)
        assertEquals(listOf(165), p.captions)
        assertTrue(p.rates.isEmpty() && p.saved.isEmpty())
        assertTrue(p.requests.isNotEmpty())
        assertEquals(2, p.fades)
        assertEquals(3, p.hides)
    }

    @Test fun disablingExpansionLeavesNeitherAnEngineCapNorARefreshRateVote() {
        for (uid in listOf(true, false)) {
            val p = Player()
            val session = p.session(165, null, menu = false, fade = !uid, uid = uid)
            listOf(0L, 6_000, 7_000, 8_000).forEach(session::frame)
            assertTrue(p.captions.isEmpty() && p.rates.isEmpty() && p.modes.isEmpty())
            assertEquals(0, p.samples)
            assertEquals(if (uid) 3 else 0, p.hides)
            assertEquals(if (uid) 0 else 1, p.fades)
        }
    }

    @Test fun uidAlwaysUsesTheGenshinCaptionInItsOriginalLabel() {
        val p = Player()
        val session = p.session(0, null, uid = true)
        listOf(0L, 6_000, 6_250, 6_500, 10_000).forEach(session::frame)
        assertEquals(List(3) { GenshinCaption.WATERMARK }, p.uidCaptions)
        assertEquals("UID：已隐藏", p.uidCaptions.first())
        assertTrue(p.rates.isEmpty() && p.captions.isEmpty() && p.samples == 0)
    }
}
