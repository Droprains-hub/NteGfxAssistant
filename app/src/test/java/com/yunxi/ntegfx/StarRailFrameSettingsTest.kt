package com.yunxi.ntegfx

import android.content.SharedPreferences
import com.yunxi.ntegfx.core.lsp.StarRailFrameReceiver
import com.yunxi.ntegfx.data.GenshinEngine
import com.yunxi.ntegfx.data.StarRailFrameMenu
import com.yunxi.ntegfx.data.StarRailProfile
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class StarRailFrameSettingsTest {
    // Keep the same snapshot + atomic editor boundary as the LSP preferences.
    private val values = mutableMapOf<String, Any>()
    private fun editor(): SharedPreferences.Editor {
        val edits = mutableMapOf<String, Any?>()
        val type = SharedPreferences.Editor::class.java
        return Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { proxy, method, args ->
            when (method.name) {
                "putInt", "putBoolean", "remove" -> {
                    edits[args[0] as String] = args.getOrNull(1)
                    proxy
                }
                "commit" -> {
                    for ((key, value) in edits) {
                        if (value == null) values.remove(key) else values[key] = value
                    }
                    true
                }
                else -> error(method.name)
            }
        } as SharedPreferences.Editor
    }

    private val type = SharedPreferences::class.java
    private val prefs = Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, method, _ ->
        when (method.name) {
            "getAll" -> values.toMap()
            "edit" -> editor()
            else -> error(method.name)
        }
    } as SharedPreferences

    @Test fun migrateOnceThenPreserveExplicitCustomValue() {
        for (offset in listOf(91, 121)) {
            values.clear()
            values[GenshinEngine.FPS] = offset
            assertEquals(offset - 1, StarRailFrameReceiver.readRate(prefs))
            assertEquals(offset - 1, values[GenshinEngine.FPS])
            StarRailFrameReceiver.saveSettings(prefs, editor(), true, null)
            StarRailFrameReceiver.saveSettings(prefs, editor(), true, offset)
            assertEquals(offset, StarRailFrameReceiver.readRate(prefs))
            assertEquals(offset - 1, StarRailProfile.read(values).menuRate)
        }
    }

    @Test fun savingAnotherControlKeepsNewerGameConfirmation() {
        StarRailFrameReceiver.saveSettings(prefs, editor(), true, 144)
        val pending = editor().putBoolean(GenshinEngine.ANTI_FADE, true)
        values[GenshinEngine.FPS] = 90
        values[StarRailFrameMenu.LAST_CHOICE] = 90
        assertEquals(90, StarRailFrameReceiver.saveSettings(prefs, pending, true, null))
        val profile = StarRailProfile.read(values)
        assertEquals(90, profile.fps)
        assertEquals(90, profile.menuRate)
        assertEquals(true, profile.antiFade)
    }

    @Test fun disablingOnlyTheMenuKeepsTheTargetAndResetClearsIt() {
        StarRailFrameReceiver.saveSettings(prefs, editor(), true, 120)
        for (fps in listOf(144, 165, 137)) {
            StarRailFrameReceiver.saveSettings(prefs, editor(), true, fps)
            assertEquals(fps, StarRailProfile.read(values).fps)
            assertEquals(120, StarRailProfile.read(values).menuRate)
        }
        StarRailFrameReceiver.saveSettings(prefs, editor(), false, null)
        assertEquals(137, StarRailProfile.read(values).fps)
        assertEquals(StarRailFrameMenu.DISABLED, StarRailProfile.read(values).menuRate)
        assertFalse(values.containsKey(StarRailFrameMenu.LAST_CHOICE))
        StarRailFrameReceiver.saveSettings(prefs, editor(), true, 0)
        assertEquals(0, StarRailProfile.read(values).fps)
        assertEquals(0, StarRailProfile.read(values).menuRate)
    }
}
