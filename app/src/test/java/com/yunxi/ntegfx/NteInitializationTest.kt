package com.yunxi.ntegfx

import com.yunxi.ntegfx.core.config.ConfigClassifier
import com.yunxi.ntegfx.core.config.ConfigCodec
import com.yunxi.ntegfx.core.config.ConfigSchema
import com.yunxi.ntegfx.data.ConfigState
import com.yunxi.ntegfx.data.GfxParams
import org.junit.Assert.*
import org.junit.Test

class NteInitializationTest {
    private val templates = Triple(
        "[${ConfigSchema.SECTION_GAME_USER}]\nTemplateGame=1\n",
        "[Android_Test DeviceProfile]\nCVars=r.MobileContentScaleFactor=1\nTemplateDevice=1\n",
        "[${ConfigSchema.SECTION_ENGINE}]\n${ConfigSchema.KEY_MARKER}=1\nTemplateEngine=1\n",
    )

    @Test fun repairMissingEmptyOrInvalidFilesIndependently() {
        val originals = listOf(templates.first, templates.second, templates.third)
            .map { it.replace("Template", "Existing").replace("${ConfigSchema.KEY_MARKER}=1\n", "") }
        for (bad in listOf(null, "", " \n", "unparseable")) {
            for (mask in 1..7) {
                val input = originals.mapIndexed { i, text -> if (mask and (1 shl i) != 0) bad else text }
                assertEquals(ConfigState.NOT_INITIALIZED,
                    ConfigClassifier.initializationState(input[0], input[1], input[2]))
                val (game, device, engine) = ConfigCodec.prepareInitialization(
                    input[0], input[1], input[2], templates, GfxParams(), 1920, 1080, listOf("Android_Test"),
                )
                assertEquals(ConfigState.APPLIED, ConfigClassifier.initializationState(game, device, engine))
                listOf(game, device, engine).forEachIndexed { index, result ->
                    assertTrue(result.contains(if (input[index] == bad) "Template" else "Existing"))
                    assertFalse(result.contains("unparseable"))
                }
            }
        }
    }
}