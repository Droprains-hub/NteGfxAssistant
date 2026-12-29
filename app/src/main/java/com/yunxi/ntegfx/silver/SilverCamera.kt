package com.yunxi.ntegfx.silver

import java.io.File

/** Only explicit, short-lived camera requests. Never replay these with graphics settings. */
internal sealed class SilverCamera(val name: String, val command: String) {
    object FIXED : SilverCamera("FIXED", "Camera Fixed")
    object FOLLOW : SilverCamera("FOLLOW", "Camera Default")
    data class Fov(val degrees: Int) : SilverCamera("FOV_$degrees", "FOV $degrees") {
        init { require(degrees == 0 || degrees in fovRange) }
    }

    fun encode(pid: Int, elapsed: Long): String {
        require(pid > 0 && elapsed >= 0)
        return "v1 $pid $elapsed $name"
    }

    companion object {
        const val FILE_NAME = "ntegfx_silver_camera.req"
        const val TTL_MS = 30_000L
        val fovRange = 55..105

        fun decode(raw: String, pid: Int, started: Long, now: Long): SilverCamera? {
            val fields = raw.split(' ')
            if (fields.size != 4 || fields[0] != "v1" || pid <= 0 || fields[1] != pid.toString()) return null
            val sent = fields[2].toLongOrNull() ?: return null
            if (started < 0 || sent !in started..now || now - sent >= TTL_MS) return null
            return when (val token = fields[3]) {
                FIXED.name -> FIXED
                FOLLOW.name -> FOLLOW
                else -> {
                    val degrees = token.removePrefix("FOV_").toIntOrNull() ?: return null
                    if (token != "FOV_$degrees" || (degrees != 0 && degrees !in fovRange)) return null
                    Fov(degrees)
                }
            }
        }

        // A rename takes ownership of this particular request before reading it. A newer
        // request can arrive while this one is being read and must not be deleted.
        @Synchronized
        fun take(file: File, pid: Int, started: Long, now: Long): SilverCamera? {
            if (!file.isFile) return null
            val claimed = File(file.parentFile, file.name + ".consuming")
            if (!file.renameTo(claimed)) return null
            return try {
                if (claimed.length() !in 1L..96L) null
                else decode(claimed.readText(), pid, started, now)
            } finally {
                claimed.delete()
            }
        }
    }
}
