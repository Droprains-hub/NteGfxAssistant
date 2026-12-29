package com.yunxi.ntegfx.wuwa

import android.graphics.Bitmap

internal object DdsDecoder {
    init { System.loadLibrary("wwmi_dds") }

    private external fun decode(data: ByteArray, format: Int, bitmap: Bitmap): Boolean

    fun preview(texture: DdsTexture): Bitmap {
        val bitmap = Bitmap.createBitmap(texture.width, texture.height, Bitmap.Config.ARGB_8888)
        check(decode(texture.blocks, texture.format.code, bitmap))
        return bitmap
    }
}
