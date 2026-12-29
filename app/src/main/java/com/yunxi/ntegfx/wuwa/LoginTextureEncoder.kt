package com.yunxi.ntegfx.wuwa

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Rect
import java.io.File

internal object LoginTextureEncoder {
    // The Android 3.8.1 external loader consumes PNG red and blue in reverse order.
    private val bgra = floatArrayOf(
        0f, 0f, 1f, 0f, 0f,
        0f, 1f, 0f, 0f, 0f,
        1f, 0f, 0f, 0f, 0f,
        0f, 0f, 0f, 1f, 0f,
    )

    fun write(source: Bitmap, destination: File) {
        val longest = maxOf(2048, source.width, source.height)
        val width = (source.width * 2048 / longest).coerceAtLeast(1)
        val height = (source.height * 2048 / longest).coerceAtLeast(1)
        val image = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        try {
            val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = ColorMatrixColorFilter(bgra) }
            Canvas(image).drawBitmap(source, null, Rect(0, 0, width, height), paint)
            destination.outputStream().buffered().use {
                check(image.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally {
            image.recycle()
        }
    }
}
