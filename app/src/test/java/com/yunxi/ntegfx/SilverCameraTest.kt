package com.yunxi.ntegfx

import com.yunxi.ntegfx.silver.SilverCamera
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.Callable
import java.util.concurrent.Executors

class SilverCameraTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun fixedCameraCommandsRoundTrip() {
        val modes = listOf(SilverCamera.FIXED, SilverCamera.FOLLOW)
        assertEquals(listOf("Camera Fixed", "Camera Default"), modes.map { it.command })
        for (mode in modes) {
            assertEquals(mode, SilverCamera.decode(mode.encode(99, 200), 99, 100, 200))
        }
    }

    @Test fun fieldOfViewRoundTripAndReset() {
        for (degrees in listOf(0) + (55..105)) {
            val action = SilverCamera.Fov(degrees)
            val decoded = SilverCamera.decode(action.encode(99, 200), 99, 100, 202)
            assertEquals(action, decoded)
            assertEquals("FOV $degrees", decoded?.command)
        }
    }

    @Test fun rejectUnsupportedFieldOfView() {
        for (degrees in listOf(-1, 1, 54, 106, 180, Int.MAX_VALUE)) {
            assertThrows(IllegalArgumentException::class.java) { SilverCamera.Fov(degrees) }
            assertNull(SilverCamera.decode("v1 99 200 FOV_$degrees", 99, 100, 202))
        }
        for (token in listOf("55", "FOV_055", "FOV_+55", "FOV_55.0", "FOV_90\ncmd=test")) {
            assertNull(SilverCamera.decode("v1 99 200 $token", 99, 100, 202))
        }
    }

    @Test fun staleOrForeignRequestsNeverReplay() {
        val raw = SilverCamera.FIXED.encode(99, 200)
        assertNull(SilverCamera.decode(raw, 100, 100, 204))
        assertNull(SilverCamera.decode(raw, 99, 201, 204))
        assertNull(SilverCamera.decode(raw, 99, 100, 199))
        assertNull(SilverCamera.decode(raw, 99, 100, 30200))
        assertEquals(SilverCamera.FIXED, SilverCamera.decode(raw, 99, 100, 30199))
    }

    @Test fun retiredCameraModesAreNeverDispatched() {
        for (mode in listOf("ORBIT", "ORBIT_DEFAULT", "DEBUG_TOGGLE")) {
            assertNull(SilverCamera.decode("v1 99 200 $mode", 99, 100, 202))
        }
    }

    @Test fun rejectMalformedOrExtraCommands() {
        for (bad in listOf("", "v2 99 200 FOLLOW", "v1 99 -1 FOLLOW", "v1 99 200 CUSTOM",
            "v1 99 200 FOLLOW\ncmd=test", "v1 99 200 FIXED extra", "v1 99 bad FOLLOW")) {
            assertNull(SilverCamera.decode(bad, 99, 100, 202))
        }
    }

    @Test fun repeatedResumeConsumesLockOnlyOnce() {
        val file = folder.newFile(SilverCamera.FILE_NAME)
        file.writeText(SilverCamera.FIXED.encode(99, 200))
        val executor = Executors.newFixedThreadPool(3)
        try {
            val results = executor.invokeAll(List(9) { Callable { SilverCamera.take(file, 99, 100, 202) } })
            assertEquals(listOf(SilverCamera.FIXED), results.mapNotNull { it.get() })
            assertFalse(file.exists())
            assertNull(SilverCamera.take(file, 99, 100, 205))
        } finally {
            executor.shutdownNow()
        }
    }

    @Test fun invalidFilesAreConsumedWithoutTouchingFps() {
        val fps = folder.newFile("ntegfx_silver.cfg").apply { writeText("fps=120\n") }
        val file = folder.newFile(SilverCamera.FILE_NAME)
        for (bad in listOf("x".repeat(100), "", SilverCamera.FIXED.encode(45, 100))) {
            file.writeText(bad)
            assertNull(SilverCamera.take(file, 99, 100, 204))
            assertFalse(file.exists())
        }
        assertEquals("fps=120\n", fps.readText())
    }
}
