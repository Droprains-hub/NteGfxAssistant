package com.yunxi.ntegfx.wuwa

import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** One game's MOD choices, including the original single-outfit preference format. */
internal class PcModProfile(private val settings: SharedPreferences) {
    private val previous get() = settings.getString("pc_id", null)?.let {
        PcBuiltIns.find(it) ?: PcSelection(it, settings.getString("pc_title", null) ?: "WWMI")
    }

    var library by mutableStateOf(PcBuiltIns.imports(listOfNotNull(previous) +
        settings.getStringSet("pc_library", emptySet()).orEmpty().mapNotNull { record ->
            val id = record.substringBefore('|')
            if (id.matches(Regex("[a-f0-9]{64}")) && '|' in record)
                PcSelection(id, record.substringAfter('|')) else null
        }))
        private set

    private val checks = mutableStateMapOf<String, PcCheck>().apply {
        for (item in library) {
            val value = settings.getString("pc_check_" + item.id, null)
            PcCheck.entries.firstOrNull { it.name == value }?.let { put(item.id, it) }
        }
    }

    val enabled get() = GameServer.MODS_AVAILABLE && settings.getBoolean("iuno_mod", false)
    val open get() = GameServer.MODS_AVAILABLE && (enabled || settings.getBoolean("mods_open", false))

    fun selection(): List<PcSelection> {
        val ids = settings.getString(PcMods.KEY, null)
        if (ids != null) return PcMods.decode(ids, library).orEmpty()
        val item = previous ?: PcBuiltIns.restore(settings.getString("mods_last", null), library)
        return PcMods.legacy(item, settings.getBoolean("iuno_mod", false), library)
    }

    fun save(items: List<PcSelection>, enabled: Boolean, open: Boolean) {
        settings.edit().writePc(items, enabled).putBoolean("mods_open", open).apply()
    }

    fun checkFor(item: PcSelection) = checks[item.id] ?: PcCheck.UNKNOWN

    fun add(item: PcSelection, result: PcCheck) {
        checks[item.id] = result
        library = PcBuiltIns.imports(listOf(item) + library)
        settings.edit().putString("pc_check_" + item.id, result.name).writeLibrary().apply()
    }

    fun remove(item: PcSelection) {
        checks.remove(item.id)
        library = library.filterNot { it.id == item.id }
        settings.edit().remove("pc_check_" + item.id).writeLibrary().apply()
    }

    private fun SharedPreferences.Editor.writeLibrary() =
        putStringSet("pc_library", library.map { it.id + "|" + it.title }.toSet())

    fun sync(active: Boolean, migrated: List<PcSelection>?) {
        val editor = settings.edit().putBoolean("iuno_mod", active)
        // Keep legacy imports available as individual choices after removing pc_id.
        if (migrated != null) editor.writeLibrary().writePc(migrated, active)
        editor.apply()
    }

    fun clear() {
        val editor = settings.edit().remove("mods_last").remove("mods_open").remove(PcMods.KEY)
            .remove("iuno_mod").remove("pc_id").remove("pc_title").remove("pc_library")
        for (id in checks.keys + library.map { it.id }) editor.remove("pc_check_" + id)
        editor.apply()
        checks.clear()
        library = emptyList()
    }
}

internal fun SharedPreferences.Editor.writePc(items: List<PcSelection>, enabled: Boolean) =
    putString(PcMods.KEY, PcMods.encode(items)).putBoolean("iuno_mod", enabled)
        .remove("pc_id").remove("pc_title").remove("mods_last")
