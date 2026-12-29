package com.yunxi.ntegfx

import com.yunxi.ntegfx.xposed.needsPad120Switch
import org.junit.Assert.*
import org.junit.Test

class Pad120SwitchTest {
    @Test fun onlyRetryTheReportedMismatch() {
        fun retry(pkg: String = "com.miHoYo.Yuanshen", model: String = "OPD2409",
                  fps: Int = 121, requested: Float = 120.00001f, active: Float = 144.00002f) =
            needsPad120Switch(pkg, model, fps, requested, active)
        assertTrue(retry())
        assertFalse(retry(active = 120f))
        assertFalse(retry(model = "PMS110"))
        assertFalse(retry(pkg = "com.other"))
        assertFalse(retry(fps = 91))
        assertFalse(retry(requested = 90f))
    }
}
