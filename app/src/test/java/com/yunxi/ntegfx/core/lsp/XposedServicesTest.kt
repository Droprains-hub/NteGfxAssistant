package com.yunxi.ntegfx.core.lsp

import com.yunxi.ntegfx.ui.text.UiStrings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class XposedServicesTest {
    private val game = "com.example.game"
    private val other = "com.example.game.bilibili"
    private data class Provider(val name: String?, val packages: List<String>?)

    private fun query(vararg services: Provider, pkg: String = game) =
        selectService(services.toList(), pkg, { checkNotNull(it.name) }, { checkNotNull(it.packages) })

    @Test fun onlyExactLSPosedNamesPassTheModuleEntry() {
        assertTrue(LspFramework.isSupported(" LSPosed "))
        assertTrue(LspFramework.isSupported("lsposed"))
        for (name in listOf(null, "", "Xposed", "Vector", "LSPosed/Vector", "org.lsposed.manager")) {
            assertFalse(LspFramework.isSupported(name))
        }
        assertFalse(LspFramework.isVector("NotVector"))
        assertTrue(LspFramework.isVector(" vEcTor "))
    }

    @Test fun noSettingsOrScopeAccessOnRejectedProviders() {
        val lsp = Provider("LSPosed", listOf(game))
        val vector = Provider("Vector", listOf(game))
        for (providers in listOf(listOf(vector), listOf(vector, lsp), listOf(lsp, vector),
            listOf(Provider(null, listOf(game))), listOf(Provider("unknown", listOf(game))))) {
            var reads = 0
            val result = selectService(providers, game, { checkNotNull(it.name) }, {
                reads++
                listOf(game)
            })
            assertEquals(0, reads)
            assertNotNull(result) // A rejected live provider must not trigger the database fallback.
            assertNull(result?.service)
            assertNull(result?.scoped)
            assertEquals(vector in providers, result?.vectorDetected)
        }
    }

    @Test fun lsposedUsesTheCurrentClientAndTheNewestBinding() {
        val old = Provider("LSPosed", listOf(game))
        val current = Provider("LSPosed", listOf(other))
        assertNull(query())
        assertSame(current, query(current, old)?.service)
        assertEquals(false, query(current, old)?.scoped)
        assertEquals(true, query(current, pkg = other)?.scoped)
        assertEquals(false, query(Provider("LSPosed", emptyList()))?.scoped)
        assertNull(query(Provider("LSPosed", null))?.scoped)
    }

    @Test fun pickerChecksIdentityWithoutReadingAnyGameScope() {
        var reads = 0
        val service = selectService(listOf("LSPosed"), null, { it }, { reads++; listOf(game) })
        assertEquals(0, reads)
        assertEquals("LSPosed", service?.service)
        assertNull(service?.scoped)
    }

    @Test fun aDatabaseOrManagerAloneCannotIdentifyAnEnabledLoader() {
        val stale = listOf("/data/adb/lspd/config/modules_config.db", "org.lsposed.manager", "lspd")
        assertNull(LspFramework.enabledModule(stale))
        assertEquals("zygisk_lsposed", LspFramework.enabledModule(stale + "zygisk_lsposed"))
        assertEquals("zygisk_vector", LspFramework.enabledModule(stale + "zygisk_vector"))
        assertEquals("zygisk_vector", LspFramework.enabledModule(stale + "zygisk_lsposed" + "zygisk_vector"))
    }

    @Test fun ordinaryStatusAndHintsOnlyReferToLSPosed() {
        for (en in listOf(true, false)) {
            val strings = UiStrings(en)
            assertTrue(strings.vectorUnsupported.contains("Vector"))
            assertTrue(strings.vectorUnsupported.contains("LSPosed"))
            val hints = listOf(strings.rootAndLspHint, strings.lspEnableHint, strings.moduleServiceMissing)
            for (root in listOf(true, false)) for (scoped in listOf(true, false, null)) {
                val title = strings.moduleStatus("KernelSU", root, scoped)
                for (text in hints + title) {
                    assertTrue(text, "LSPosed" in text)
                    assertFalse(text, "Vector" in text)
                }
            }
        }
    }

    @Test fun remoteReadsRetryTransientFailureButNotEmptyValuesOrCancellation() = runBlocking {
        var attempts = 0
        val value = readModuleSettings {
            if (++attempts == 1) error("binder not ready")
            emptyMap<String, Int>()
        }
        assertTrue(value.isEmpty())
        assertEquals(2, attempts)
        val cancelled = runCatching {
            readModuleSettings<Unit> {
                attempts++
                throw CancellationException()
            }
        }
        assertTrue(cancelled.exceptionOrNull() is CancellationException)
        assertEquals(3, attempts)
    }
}
