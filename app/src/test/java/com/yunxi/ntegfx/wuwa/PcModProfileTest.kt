package com.yunxi.ntegfx.wuwa

import android.content.SharedPreferences
import java.lang.reflect.Proxy
import org.junit.Assert.*
import org.junit.Test

class PcModProfileTest {
    private val stores = mutableMapOf<String, MutableMap<String, Any>>()

    // Reopen the named preferences on each switch, committing all editor changes together.
    private fun settings(server: GameServer): SharedPreferences {
        val values = stores.getOrPut(server.settingsName) { mutableMapOf() }
        val type = SharedPreferences::class.java
        return Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, method, args ->
            when (method.name) {
                "getAll" -> values.toMap()
                "contains" -> values.containsKey(args[0] as String)
                "getBoolean", "getString", "getStringSet" -> values[args[0] as String] ?: args[1]
                "edit" -> editor(values)
                else -> error(method.name)
            }
        } as SharedPreferences
    }

    private fun editor(values: MutableMap<String, Any>): SharedPreferences.Editor {
        val pending = mutableMapOf<String, Any?>()
        val type = SharedPreferences.Editor::class.java
        return Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { proxy, method, args ->
            when (method.name) {
                "putString", "putStringSet", "putBoolean", "remove" -> {
                    pending[args[0] as String] = args.getOrNull(1)
                    proxy
                }
                "apply", "commit" -> {
                    for ((key, value) in pending) {
                        if (value == null) values.remove(key) else values[key] = value
                    }
                    pending.clear()
                    true
                }
                else -> error(method.name)
            }
        } as SharedPreferences.Editor
    }

    private val cn = GameServer.CHINA_OFFICIAL
    private val bili = GameServer.CHINA_BILIBILI
    private val global = GameServer.GLOBAL
    private val custom = PcSelection("a".repeat(64), "衣装 A")
    private fun profile(server: GameServer) = PcModProfile(settings(server))

    @Test fun switchingServersKeepsSelectionsButLeavesMissingModsDisabled() {
        val pair = listOf(PcSea.selection, PcFrost.selection)
        val detective = listOf(PcWinter.silver)
        profile(cn).save(listOf(PcMods.peach), enabled = true, open = true)
        assertTrue(profile(bili).selection().isEmpty())
        assertFalse(profile(bili).open)
        profile(bili).save(pair, enabled = true, open = true)
        profile(global).save(detective, enabled = true, open = true)
        assertEquals(detective, profile(global).selection())
        assertFalse(profile(global).enabled)
        assertFalse(profile(global).open)
        assertTrue(settings(global).getBoolean("iuno_mod", false))
        assertTrue(settings(global).getBoolean("mods_open", false))

        profile(global).save(detective, enabled = false, open = false)
        assertFalse(profile(global).enabled)
        assertFalse(profile(global).open)
        assertFalse(settings(global).getBoolean("iuno_mod", true))
        assertFalse(settings(global).getBoolean("mods_open", true))
        assertEquals(detective, profile(global).selection())
        assertEquals(pair, profile(bili).selection())
        assertFalse(profile(bili).enabled)
        assertFalse(profile(bili).open)
        assertEquals(listOf(PcMods.peach), profile(cn).selection())
        assertFalse(profile(cn).enabled)
    }

    @Test fun officialSingleSelectionAndLegacyImportsStayInTheirOriginalProfile() {
        val prefs = settings(cn)
        prefs.edit().putBoolean("iuno_mod", true).apply()
        assertEquals(listOf(PcMods.peach), profile(cn).selection())
        assertFalse(profile(cn).open)
        prefs.edit().putString("mods_last", PcSea.IMPORT_ID).apply()
        assertEquals(listOf(PcSea.selection), profile(cn).selection())
        prefs.edit().putString("pc_id", custom.id).putString("pc_title", custom.title).apply()
        val old = profile(cn)
        assertEquals(listOf(custom), old.selection())
        old.sync(active = true, migrated = old.selection())
        for (key in listOf("pc_id", "pc_title", "mods_last")) assertFalse(prefs.contains(key))
        assertEquals(listOf(custom), profile(cn).selection())
        assertEquals(listOf(custom), profile(cn).library)
        for (other in listOf(bili, global)) {
            assertTrue(profile(other).library.isEmpty())
            assertTrue(profile(other).selection().isEmpty())
            assertFalse(profile(other).enabled)
        }
    }

    @Test fun resetOnlyRemovesModStateFromTheCurrentServer() {
        for (server in listOf(cn, bili, global)) {
            settings(server).edit().putBoolean("first_person", true).apply()
            profile(server).add(custom, PcCheck.SUPPORTED)
            profile(server).save(listOf(custom), enabled = true, open = true)
        }
        val selected = profile(bili)
        assertEquals(PcCheck.SUPPORTED, selected.checkFor(custom))
        selected.clear()
        assertEquals(PcCheck.UNKNOWN, selected.checkFor(custom))
        assertTrue(selected.library.isEmpty())
        assertTrue(profile(bili).selection().isEmpty())
        assertTrue(profile(bili).library.isEmpty())
        assertFalse(profile(bili).enabled)
        assertFalse(profile(bili).open)
        assertFalse(settings(bili).contains("pc_check_" + custom.id))
        assertTrue(settings(bili).getBoolean("first_person", false))
        for (other in listOf(cn, global)) {
            assertFalse(profile(other).enabled)
            assertTrue(settings(other).getBoolean("iuno_mod", false))
            assertTrue(settings(other).getBoolean("mods_open", false))
            assertFalse(profile(other).open)
            assertEquals(listOf(custom), profile(other).library)
            assertEquals(listOf(custom), profile(other).selection())
            assertEquals(PcCheck.SUPPORTED, profile(other).checkFor(custom))
        }
    }
}
