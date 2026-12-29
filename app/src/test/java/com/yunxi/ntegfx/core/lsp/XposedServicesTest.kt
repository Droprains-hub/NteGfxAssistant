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

    @Test fun frameworkNamesAreExactAndManagersAreNotEvidence() {
        assertEquals(XposedFramework.VECTOR, XposedFramework.fromName(" vector "))
        assertEquals(XposedFramework.LSPOSED, XposedFramework.fromName("LSPosed"))
        assertNull(XposedFramework.fromName("NotVector"))
        assertNull(XposedFramework.fromName("org.lsposed.manager"))
        assertNull(XposedFramework.fromName(null))
        assertNull(XposedFramework.fromModule("lspd"))
        assertEquals(XposedFramework.VECTOR, XposedFramework.fromModule("zygisk_vector"))
        assertEquals(XposedFramework.LSPOSED, XposedFramework.fromModule("zygisk_lsposed"))
    }

    @Test fun lateDeliveryAndDifferentClientsUseTheMatchingService() {
        val lsp = Provider("LSPosed", listOf(other))
        val vector = Provider("Vector", listOf(game))
        assertNull(query())
        assertEquals(false, query(lsp)?.scoped)
        assertSame(vector, query(lsp, vector)?.service)
        assertSame(vector, query(vector, lsp)?.service)
        assertSame(lsp, query(vector, lsp, pkg = other)?.service)
        assertEquals(false, query(vector, pkg = other)?.scoped)
    }

    @Test fun emptyScopeIsAuthoritativeInBothFrameworks() {
        for (framework in XposedFramework.entries) {
            assertEquals(false, query(Provider(framework.title, emptyList()))?.scoped)
            assertEquals(true, query(Provider(framework.title, listOf(game)))?.scoped)
        }
    }

    @Test fun nameAndScopeFailuresAreIndependent() {
        val noName = query(Provider(null, listOf(game)))
        assertEquals(true, noName?.scoped)
        assertNull(noName?.name)
        val noScope = query(Provider("Vector", null))
        assertNull(noScope?.scoped)
        assertEquals("Vector", noScope?.name)
        val ambiguous = query(Provider("LSPosed", listOf(game)), Provider("Vector", listOf(game)))
        assertNull(ambiguous?.name)
        assertEquals(true, ambiguous?.scoped)
    }

    @Test fun homeStatusOnlyNamesTheChosenFrameworkInEitherLanguage() {
        for (en in listOf(true, false)) {
            val strings = UiStrings(en)
            for (framework in listOf("Vector", "LSPosed", "Xposed")) {
                val hints = listOf(strings.rootAndLspHint(framework), strings.lspEnableHint(framework))
                for (root in listOf(true, false)) for (scoped in listOf(true, false, null)) {
                    val title = strings.moduleStatus("KernelSU", root, framework, scoped)
                    for (text in hints + title) {
                        assertTrue(text, framework in text)
                        assertFalse(text, " / " in text)
                        if (framework != "Vector") assertFalse(text, "Vector" in text)
                        if (framework != "LSPosed") assertFalse(text, "LSPosed" in text)
                    }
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
