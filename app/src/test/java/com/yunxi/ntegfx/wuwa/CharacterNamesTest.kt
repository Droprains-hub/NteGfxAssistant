package com.yunxi.ntegfx.wuwa

import org.junit.Assert.assertEquals
import org.junit.Test

class CharacterNamesTest {
    @Test fun cameraClassesUseTheNamesShownInTheSelector() {
        mapOf(
            "BP_Feixue_C" to "绯雪",
            "BP_Qingxiao_C" to "清宵",
            "BP_Younuo_C" to "尤诺",
            "BP_Shouanren_C" to "守岸人",
        ).forEach { (pawn, display) ->
            assertEquals(display, CharacterNames.display(" $pawn "))
        }
    }

    @Test fun unknownOrMissingActorDoesNotReuseThePreviousName() {
        assertEquals("NewActor", CharacterNames.display("BP_NewActor_C"))
        assertEquals("", CharacterNames.display(null))
        assertEquals("", CharacterNames.display("  "))
    }
}
