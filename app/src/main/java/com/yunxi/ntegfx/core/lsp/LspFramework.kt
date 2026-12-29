package com.yunxi.ntegfx.core.lsp

/** Also used in game processes. Keep this check independent of the app and Android services. */
internal object LspFramework {
    const val NAME = "LSPosed"
    const val MANAGER = "org.lsposed.manager"
    const val VECTOR_ID = "zygisk_vector"
    val moduleIds = listOf("zygisk_lsposed", "lsposed", "riru_lsposed")

    @JvmStatic
    fun isSupported(name: String?): Boolean = NAME.equals(name?.trim(), ignoreCase = true)

    fun isVector(name: String?): Boolean = "Vector".equals(name?.trim(), ignoreCase = true)

    // The installer directory and module.prop must agree. Disabled or removed modules are ignored.
    val moduleProbe by lazy { buildModuleProbe() }

    private fun buildModuleProbe() = buildString {
        for (id in moduleIds + VECTOR_ID) {
            val dir = "/data/adb/modules/$id"
            appendLine("if [ -f $dir/module.prop ] && [ ! -e $dir/disable ] && [ ! -e $dir/remove ]; then")
            appendLine("  if grep -q '^id=$id[[:space:]]*$' $dir/module.prop; then echo $id; fi")
            appendLine("fi")
        }
    }

    fun enabledModule(lines: List<String>): String? =
        if (VECTOR_ID in lines) VECTOR_ID else moduleIds.firstOrNull { it in lines }
}
