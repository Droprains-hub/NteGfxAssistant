package com.yunxi.ntegfx.wuwa

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrixColorFilter
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.net.Uri
import java.io.File

internal class LoadingBackground(private val context: Context, server: GameServer) {
    private val directory = context.noBackupFilesDir.resolve(if (server == GameServer.CHINA_OFFICIAL) "wuwa-loading" else "wuwa-loading-" + server.packageName)

    // The ordinary loading view reads PNG pixels as BGRA. The same conversion
    // reverses the packing for the local preview.
    private fun swapRedBlue(input: Bitmap): Bitmap {
        val paint = Paint().apply {
            colorFilter = ColorMatrixColorFilter(floatArrayOf(
                0f, 0f, 1f, 0f, 0f,
                0f, 1f, 0f, 0f, 0f,
                1f, 0f, 0f, 0f, 0f,
                0f, 0f, 0f, 1f, 0f,
            ))
        }
        return Bitmap.createBitmap(input.width, input.height, Bitmap.Config.ARGB_8888).also {
            Canvas(it).drawBitmap(input, 0f, 0f, paint)
        }
    }

    fun file(id: String): File {
        require(id.matches(Regex("bg-[0-9]+[.]png")))
        return directory.resolve(id)
    }

    fun prepare(uri: Uri): String {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        val bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetColorSpace(android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.SRGB))
            val size = info.size
            val longest = maxOf(size.width, size.height)
            if (longest > 2048) {
                val scale = 2048.0 / longest
                decoder.setTargetSize((size.width * scale).toInt().coerceAtLeast(1),
                    (size.height * scale).toInt().coerceAtLeast(1))
            }
        }
        try {
            check(directory.isDirectory || directory.mkdirs())
            val output = File.createTempFile("bg-", ".png", directory)
            try {
                val packed = swapRedBlue(bitmap)
                try {
                    output.outputStream().buffered().use {
                        check(packed.compress(Bitmap.CompressFormat.PNG, 100, it))
                    }
                } finally {
                    packed.recycle()
                }
                check(output.length() in 1L..(20L * 1024 * 1024))
                return output.name
            } catch (error: Throwable) {
                output.delete()
                throw error
            }
        } finally {
            bitmap.recycle()
        }
    }

    fun preview(id: String): Bitmap? {
        val options = BitmapFactory.Options().apply { inSampleSize = 4 }
        val encoded = BitmapFactory.decodeFile(file(id).path, options) ?: return null
        return try {
            swapRedBlue(encoded)
        } finally {
            encoded.recycle()
        }
    }

    fun retain(saved: String?, draft: String?) {
        directory.listFiles()?.forEach {
            if (it.name != saved && it.name != draft && it.name.startsWith("bg-")) it.delete()
        }
    }
}
