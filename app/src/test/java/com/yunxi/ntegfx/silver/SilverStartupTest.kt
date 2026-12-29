package com.yunxi.ntegfx.silver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SilverStartupTest {
    @get:Rule val folder = TemporaryFolder()

    private fun write(path: String, contents: String) = File(folder.root, path).apply {
        checkNotNull(parentFile).mkdirs()
        writeText(contents)
    }

    private fun commands() = silverStartupCommands(folder.root)

    @Test fun displaySwitchWorksWithoutConsoleOrEngineFilesAndStopsOnRestore() {
        assertTrue(commands().isEmpty())
        val file = write(SILVER_PROFILE, silverProfiles("2780"))
        assertEquals(listOf("r.Mobile.DesiredResX 2780"), commands())
        file.writeText(silverProfiles("2560"))
        assertEquals(listOf("r.Mobile.DesiredResX 2560"), commands())
        assertTrue(file.delete())
        assertTrue(commands().isEmpty())
    }

    @Test fun profileSupersedesLegacyWidthAndEngineButNotExplicitCommands() {
        write(SILVER_ENGINE, SilverGraphics.render(null, mapOf(SilverOption.SCALE to 125), 2880)!!)
        write(SILVER_PROFILE, silverProfiles("3200"))
        val cfg = write(SILVER_CONSOLE_FILE, "# old\nfps=120\nres=1920\ncmd=r.VSync 0\n")
        assertEquals(listOf("t.MaxFPS 120", "r.VSync 0", "r.Mobile.DesiredResX 3200",
            "r.ScreenPercentage 125", "r.SecondaryScreenPercentage.GameViewport 125"), commands())
        cfg.writeText("cmd=R.Mobile.DesiredResX=2240\nres=1920\ncmd=R.SecondaryScreenPercentage.GameViewport 85\n")
        assertEquals(listOf("R.Mobile.DesiredResX=2240", "R.SecondaryScreenPercentage.GameViewport 85",
            "r.ScreenPercentage 125"), commands())
    }

    @Test fun invalidFilesAreIsolatedAndForeignProfilesAreIgnored() {
        write(SILVER_CONSOLE_FILE, "fps=9\nres=1920\nres=9000\ncmd=\n")
        write(SILVER_ENGINE, "; NteGfx.Silver.begin file\n[SystemSettings]\nr.ScreenPercentage=70")
        for (contents in listOf(silverProfiles("3200") + "; custom\n", silverProfiles("0"),
            silverProfiles("99999"), silverProfiles("10"), silverProfiles("3200") + "x".repeat(1024))) {
            write(SILVER_PROFILE, contents)
            assertEquals(listOf("r.Mobile.DesiredResX 1920"), commands())
        }
        write(SILVER_PROFILE, silverProfiles("2880"))
        assertEquals(listOf("r.Mobile.DesiredResX 2880"), commands())
    }

    @Test fun menuReceivesBothSavedPercentagesAndNoUnrequestedWidth() {
        write(SILVER_ENGINE, SilverGraphics.render(null, mapOf(SilverOption.SCALE to 85))!!)
        val commands = commands()
        assertEquals(listOf("r.ScreenPercentage 85", "r.SecondaryScreenPercentage.GameViewport 85"), commands)
        assertEquals((85 shl 8) or (85 shl 17), SilverMenuConfig.profile(commands))
    }

    @Test fun widthSurvivesMenuChangesWithoutAlteringFpsOrPercentageBits() {
        val base = listOf("t.MaxFPS 144", "r.ScreenPercentage 130", "r.SecondaryScreenPercentage.GameViewport 85")
        for (width in listOf(0, 319, 320, 2780, 4096, 16384, 16385)) {
            val profile = SilverMenuConfig.nativeProfile(base + "R.Mobile.DesiredResX=$width")
            for (mask in 0..7) {
                val result = SilverMenuConfig.withNativeFeatures(profile, mask)
                assertEquals(if (width in 320..16384) width.toLong() else 0L, result ushr 32)
                assertEquals(SilverMenuConfig.withFeatures(SilverMenuConfig.profile(base), mask), result.toInt())
            }
        }
    }
}
