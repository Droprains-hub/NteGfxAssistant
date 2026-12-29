package com.yunxi.ntegfx

import android.app.Application
import com.yunxi.ntegfx.core.log.Logx
import com.yunxi.ntegfx.core.lsp.XposedServices

class NteGfxApp : Application() {

    override fun onCreate() {
        super.onCreate()
        Logx.init(this)
        XposedServices.register()
        Logx.i(Logx.Module.UI, "应用启动", "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
    }
}
