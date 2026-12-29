package com.yunxi.ntegfx.wuwa

import java.io.File
import java.util.zip.ZipFile
import kotlin.math.abs
import kotlin.math.roundToInt

/** Static SFXColorChanger parameters. Commands, shader programs and caches are never loaded. */
internal data class PcFx(val hue: Float, val saturation: Float, val value: Float) {
    companion object {
        private val assignment = Regex(
            """(?i)(?:persist\s+)?global\s+\$(hue|saturation|value|brightness)\s*=\s*(.*)""")
        private val decimal = Regex("""[+-]?(?:\d+(?:\.\d*)?|\.\d+)""")

        fun read(file: File): PcFx = ZipFile(file).use { zip ->
            require(zip.size() in 1..2048)
            val entry = zip.entries().asSequence().single {
                !it.isDirectory && it.name.replace('\\','/').substringAfterLast('/').equals("ColorSetting.ini",true)
            }
            val path=entry.name.replace('\\','/')
            require(path.split('/').none { it.isBlank() || it==".." || it=="." || ':' in it })
            parse(WwmiMeshReader.read(zip,entry,65536,"effect").array().decodeToString(throwOnInvalidSequence=true))
        }

        fun parse(ini: String): PcFx {
            var constants=false
            val numbers=mutableMapOf<String, Float>()
            for (raw in ini.removePrefix("\uFEFF").lineSequence()) {
                val s=raw.substringBefore(';').trim()
                if (s.startsWith('[')) {
                    constants=s.equals("[Constants]",true)
                    continue
                }
                if (!constants) continue
                val match=assignment.matchEntire(s) ?: continue
                val key=match.groupValues[1].lowercase()
                val token=match.groupValues[2].trim()
                require(key !in numbers && token.length<=16 && decimal.matches(token))
                numbers[key]=token.toFloat()
            }
            val h=numbers.getValue("hue")
            val s=numbers.getValue("saturation")
            val v=numbers.getValue("value")
            require(h in -360f..360f && s in 0f..4f && v in 0f..4f)
            // This atlas is opaque. Reject presets that need an alpha multiplier.
            require(numbers.getValue("brightness")==1f)
            return PcFx(h,s,v)
        }
    }

    // Android atlas stores reversed R and B for the mobile material.
    fun shadeBgr(pixel: Int): Int {
        val r=pixel and 255
        val g=(pixel ushr 8) and 255
        val b=(pixel ushr 16) and 255
        val peak=maxOf(r,g,b)
        if (peak==0) return pixel
        val range=(peak-minOf(r,g,b)).toFloat()
        val sector=when {
            range==0f -> 0f
            peak==r -> (g-b)/range
            peak==g -> 2f+(b-r)/range
            else -> 4f+(r-g)/range
        }
        val h=(sector+hue/60f+12f)%6f
        val top=peak*value
        val chroma=top*minOf(1f,range/peak*saturation)
        val x=chroma*(1-abs(h%2f-1))
        val low=top-chroma
        val hi=top.roundToInt().coerceIn(0,255)
        val mid=(low+x).roundToInt().coerceIn(0,255)
        val lo=low.roundToInt().coerceIn(0,255)
        val rgb=when (h.toInt()) {
            0 -> hi or (mid shl 8) or (lo shl 16)
            1 -> mid or (hi shl 8) or (lo shl 16)
            2 -> lo or (hi shl 8) or (mid shl 16)
            3 -> lo or (mid shl 8) or (hi shl 16)
            4 -> mid or (lo shl 8) or (hi shl 16)
            else -> hi or (lo shl 8) or (mid shl 16)
        }
        return (pixel and -0x1000000) or rgb
    }
}
