package com.yunxi.ntegfx.xposed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test

class GameVersionCheckTest {
    @Test fun earlyAndQueuedCallbacksCheckAndStartOnlyOnce() {
        val gate = GameStartupGate("game")
        val events = mutableListOf<String>()
        fun launch(pkg: String, process: String) {
            gate.startOnce(pkg, process, {
                events += "check"
                launch("game", "game")
                true
            }) { events += "start" }
        }

        launch("other", "game")
        launch("game", "game:service")
        assertEquals(emptyList<String>(), events)
        launch("game", "game")
        launch("game", "game")
        assertEquals(listOf("check", "start"), events)
    }

    @Test fun fallbackCannotBypassRejectedVersion() {
        val gate = GameStartupGate("game")
        gate.startOnce("game", "game", { false }) { error("Unsupported version") }
        gate.startOnce("game", "game", { error("Rechecked") }) { error("Retried") }
    }

    @Test fun initializationFailureDoesNotReplaceOrRetryFrameworkResult() {
        val app = Any()
        val failure = IllegalStateException("module")
        val events = mutableListOf<String>()
        val result = afterApplicationCreated(
            create = { events += "create"; app },
            onFailure = { assertSame(failure, it); events += "reported" },
        ) {
            assertSame(app, it)
            events += "initialize"
            throw failure
        }
        assertSame(app, result)
        assertEquals(listOf("create", "initialize", "reported"), events)
    }

    @Test fun frameworkExceptionPropagatesWithoutRunningModuleCallbacks() {
        val failure = IllegalArgumentException("framework")
        var calls = 0
        val thrown = assertThrows(IllegalArgumentException::class.java) {
            afterApplicationCreated<Any>(
                create = { calls++; throw failure },
                onFailure = { error("Intercepted framework exception") },
            ) { error("Initialized without Application") }
        }
        assertSame(failure, thrown)
        assertEquals(1, calls)
    }
}
