package com.yunxi.ntegfx.wuwa

/** Persist the individual choices. Packed meshes are temporary render files. */
internal object PcMods {
    // Import is independent of the built-in and previously saved MOD library.
    const val IMPORT_ENABLED = false
    const val KEY = "pc_items_v2"
    val peach = PcSelection("builtin-iuno-peach", "尤诺 · 桃月流羽（测试）")
    val lucia = PcSelection("original-lucia-trial", "尤诺 · 露西亚衣装（测试）")
    val builtIns = listOf(peach, PcSea.selection, PcFrost.selection) + PcWinter.builtIns
    private val choices = builtIns + lucia

    // Read-only identifiers for migrating older selections. No accessory is selectable or packaged.
    val oldSea = PcSelection("builtin-shorekeeper-sea-pearl", "守岸人 · 澄灵海色（羽翼）")
    private val oldWings = listOf(
        PcSelection("builtin-wings-pearl", "通用 · 月白流光四翼（测试）"),
        PcSelection("builtin-wings-aurora", "通用 · 极光星羽四翼（测试）"),
        PcSelection("builtin-wings-dawn", "通用 · 绯霞花羽四翼（测试）"),
    )
    fun retired(id: String?) = id == "builtin-gold-wings" || oldWings.any { it.id == id }
    fun oldMarker(marker: String) = marker.split(';').any {
        it == "Universal|Wings" || it == "Shouanren|SeaWings" || it.endsWith("|WingBody")
    }

    fun ordered(items: List<PcSelection>): List<PcSelection> {
        val ranks = choices.map { it.id }
        return items.filterNot { retired(it.id) }.map {
            if (it.id == oldSea.id) PcSea.selection else it
        }.distinctBy { it.id }.sortedWith(compareBy<PcSelection> {
            ranks.indexOf(it.id).takeIf { n -> n >= 0 } ?: ranks.size
        }.thenBy { it.id })
    }

    fun toggle(items: List<PcSelection>, item: PcSelection): List<PcSelection> =
        if (items.any { it.id == item.id }) items.filterNot { it.id == item.id }
        else ordered(items.filterNot { PcWinter.variants(it.id, item.id) } + item)

    fun encode(items: List<PcSelection>) = ordered(items).joinToString(",") { it.id }

    fun decode(value: String, imports: List<PcSelection>): List<PcSelection>? {
        if (value.isEmpty()) return emptyList()
        val ids = value.split(',')
        if (ids.size > 3 || ids.distinct().size != ids.size) return null
        return ordered(ids.filterNot(::retired).map { id ->
            choices.find { it.id == id } ?: PcBuiltIns.restore(id, imports) ?: return null
        })
    }

    // Earlier versions saved a generated pair under one hash. Only unpack
    // unambiguous names created by the old writer, preserving unknown imports.
    fun legacyPair(item: PcSelection, imports: List<PcSelection>, nested: Boolean = false): List<PcSelection>? {
        if (" + " !in item.title) return null
        val known = (listOf(PcSea.selection, oldSea, PcFrost.selection) + oldWings + imports)
            .distinctBy { it.id }.filterNot { it.id == item.id }
        val byTitle = known.groupBy { it.title.take(56) }
        val (left, right) = known.flatMap { a ->
            val prefix = a.title.take(56) + " + "
            if (!item.title.startsWith(prefix)) emptyList()
            else byTitle[item.title.removePrefix(prefix)].orEmpty().map { b -> a to b }
        }.singleOrNull() ?: return null
        if (left == right) return null
        val rows = listOf(left, right).flatMap {
            if (nested) listOf(it) else legacyPair(it, imports, true) ?: listOf(it)
        }
        return ordered(rows).takeIf { conflict(it) == null }
    }

    fun legacy(item: PcSelection?, enabled: Boolean, imports: List<PcSelection>): List<PcSelection> =
        when {
            item != null -> legacyPair(item, imports) ?: ordered(listOf(item))
            enabled -> listOf(peach)
            else -> emptyList()
        }

    // The tablet trial predated the in-app selection. Its second route
    // must not be lost when the legacy setting only lists the first one.
    fun migrate(marker: String, previous: List<PcSelection>): List<PcSelection> {
        // A named import can use the very same role marker as a built-in.
        if (previous.any { it !in choices }) return previous
        val routes = marker.split(';')
        if (marker == "Universal|Wings") return emptyList()
        if (marker == "Shouanren|SeaWings") return listOf(PcSea.selection)
        if (PcFrost.MARKER !in routes || routes.size > 2) return previous
        val found = routes.flatMap {
            when (it) {
                PcFrost.MARKER -> listOf(PcFrost.selection)
                PcSea.MARKER -> listOf(PcSea.selection)
                "Shouanren|SeaWings" -> listOf(PcSea.selection)
                else -> return previous
            }
        }
        return ordered(found)
    }

    enum class Conflict(val zh: String, val en: String) {
        PEACH("桃月流羽需单独使用，请取消其他选项", "Peach Moon must be used alone."),
        SLOTS("最多同时选择两套服装", "Select up to two outfits."),
        IMPORT("这些 MOD 占用相同部位或无法同时使用，请调整勾选", "These MODs conflict. Change the selection.")
    }

    fun conflict(items: List<PcSelection>): Conflict? {
        if (items.any { retired(it.id) || it.id == oldSea.id }) return Conflict.IMPORT
        if (items.size <= 1) return null
        if (peach in items) return Conflict.PEACH
        if (items.size > 2) return Conflict.SLOTS
        if (PcWinter.variants(items.first().id, items.last().id)) return Conflict.IMPORT
        return null
    }

    fun pack(items: List<PcSelection>, combine: (PcSelection, PcSelection) -> PcSelection?): PcSelection? {
        if (conflict(items) != null) return null
        val rows = ordered(items)
        return if (rows.size <= 1) rows.singleOrNull() else combine(rows.first(), rows.last())
    }
}
