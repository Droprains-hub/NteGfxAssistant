package com.yunxi.ntegfx.wuwa

import java.io.DataInputStream
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.zip.ZipFile

internal enum class DdsFormat(val code: Int) {
    BC1(1), BC2(2), BC3(3), BC4(4), BC5(5), BC7(7), RGBA8(8), BGRA8(9), BGRX8(10), RGBX8(11);

    fun byteCount(width: Int, height: Int): Int = when (this) {
        RGBA8, BGRA8, BGRX8, RGBX8 -> width * height * 4
        else -> {
            val blockSize = if (this == BC1 || this == BC4) 8 else 16
            ((width + 3) / 4) * ((height + 3) / 4) * blockSize
        }
    }
}

internal data class DdsTexture(val width: Int, val height: Int, val format: DdsFormat, val blocks: ByteArray) {
    companion object {
        fun read(input: InputStream): DdsTexture {
            val stream = DataInputStream(input)
            val header = ByteBuffer.allocate(128).order(ByteOrder.LITTLE_ENDIAN)
            stream.readFully(header.array())
            require(header.getInt(0) == 0x20534444 && header.getInt(4) == 124 && header.getInt(76) == 32)
            val width = header.getInt(16)
            val height = header.getInt(12)
            require(width in 1..4096 && height in 1..4096 && header.getInt(112) and 0x20fe00 == 0)
            val code = String(header.array(), 84, 4, Charsets.US_ASCII)
            val format = if (header.getInt(80) and 0x40 != 0) {
                require(header.getInt(88) == 32 && header.getInt(96) == 0xff00)
                val alpha = header.getInt(80) and 1 != 0
                require(!alpha || header.getInt(104) == 0xff000000.toInt())
                when (header.getInt(92) to header.getInt(100)) {
                    0xff to 0xff0000 -> if (alpha) DdsFormat.RGBA8 else DdsFormat.RGBX8
                    0xff0000 to 0xff -> if (alpha) DdsFormat.BGRA8 else DdsFormat.BGRX8
                    else -> error("Unsupported channel masks")
                }
            } else when (code) {
                "DXT1" -> DdsFormat.BC1
                "DXT3" -> DdsFormat.BC2
                "DXT5" -> DdsFormat.BC3
                "ATI1", "BC4U" -> DdsFormat.BC4
                "ATI2", "BC5U" -> DdsFormat.BC5
                "DX10" -> {
                    val dx10 = ByteBuffer.allocate(20).order(ByteOrder.LITTLE_ENDIAN)
                    stream.readFully(dx10.array())
                    require(dx10.getInt(4) == 3 && dx10.getInt(8) and 4 == 0 && dx10.getInt(12) == 1)
                    when (dx10.getInt(0)) {
                        28, 29 -> DdsFormat.RGBA8
                        87, 91 -> DdsFormat.BGRA8
                        88, 93 -> DdsFormat.BGRX8
                        71, 72 -> DdsFormat.BC1
                        74, 75 -> DdsFormat.BC2
                        77, 78 -> DdsFormat.BC3
                        80 -> DdsFormat.BC4
                        83 -> DdsFormat.BC5
                        98, 99 -> DdsFormat.BC7
                        else -> error("Unsupported DXGI format")
                    }
                }
                else -> error("Unsupported FourCC")
            }
            val size = format.byteCount(width, height)
            if (header.getInt(8) and 8 != 0) require(header.getInt(20) == size / height)
            val blocks = ByteArray(size)
            stream.readFully(blocks)
            return DdsTexture(width, height, format, blocks)
        }
    }
}

internal data class WwmiIndex(
    val configs: List<String>,
    val textures: List<String>,
    val buffers: Int,
    val missing: List<String>,
)

internal class WwmiLibrary(private val folder: File) {
    fun archives(): List<File> = folder.listFiles().orEmpty()
        .filter { it.isFile && it.extension == "zip" }
        .sortedByDescending { it.lastModified() }

    // Only copy the original ZIP. No archive path becomes a filesystem destination.
    fun importZip(name: String, source: InputStream): File = importZip(name, source, null)

    // The outfit picker may validate one of the preconverted packages before it is cached.
    fun importZip(name: String, source: InputStream, importOutfit: ((File, PcSelection) -> Unit)?): File {
        check(folder.mkdirs() || folder.isDirectory)
        val temp = File.createTempFile("import-", ".part", folder)
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(65536)
            var total = 0L
            temp.outputStream().use { out ->
                while (true) {
                    val length = source.read(buffer)
                    if (length < 0) break
                    total += length
                    require(total <= 512L * 1024 * 1024)
                    digest.update(buffer, 0, length)
                    out.write(buffer, 0, length)
                }
            }
            val id = digest.digest().joinToString("") { "%02x".format(it) }
            if (importOutfit == null) archives().firstOrNull { it.name.startsWith("${id}_") }?.let { return it }
            if(id==PcSea.ARCHIVE) PcSea.normalize(temp)
            val candidate = if (importOutfit != null) PcWinter.candidate(temp) else null
            if (candidate != null && importOutfit != null) importOutfit(temp, candidate) else inspect(temp)
            val title = name.substringAfterLast('/').substringAfterLast('\\').substringBeforeLast('.')
                .filterNot { it.isISOControl() }.trim().take(54).ifBlank { "WWMI" }
            val result = File(folder, "${id}_$title.zip")
            check(temp.renameTo(result))
            return result
        } finally {
            temp.delete()
        }
    }

    fun inspect(file: File): WwmiIndex = ZipFile(file).use { zip ->
        require(zip.size() in 1..4096)
        val paths = linkedMapOf<String, String>()
        for (entry in zip.entries()) {
            if (entry.isDirectory) continue
            val path = entry.name.replace('\\', '/')
            require(path.length <= 512 && !path.startsWith('/') && ".." !in path.split('/'))
            if (path.split('/').any { it.startsWith("DISABLED", ignoreCase = true) }) continue
            require(paths.put(path.lowercase(), entry.name) == null)
        }
        val textures = paths.filterKeys { it.endsWith(".dds") }.values.sorted()
        val buffers = paths.keys.count { it.endsWith(".buf") || it.endsWith(".ib") || it.endsWith(".vb") }
        val configs = mutableListOf<String>()
        val missing = linkedSetOf<String>()
        var budget = 8 * 1024 * 1024
        for ((path, original) in paths) {
            if (!path.endsWith(".ini")) continue
            val entry = zip.getEntry(original)
            require(entry.size in 0L..minOf(2 * 1024 * 1024, budget).toLong())
            budget -= entry.size.toInt()
            val bytes = ByteArray(entry.size.toInt())
            zip.getInputStream(entry).use { DataInputStream(it).readFully(bytes) }
            val ini = bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF")
            if (!section.containsMatchIn(ini)) continue
            configs += original
            for (line in ini.lineSequence()) {
                if (!line.substringBefore('=').trim().equals("filename", true)) continue
                val ref = line.substringAfter('=').substringBefore(';').trim().trim('"').replace('\\', '/')
                if (ref.substringAfterLast('.').lowercase() !in assetExtensions) continue
                val base = path.substringBeforeLast('/', "")
                val target = File(base, ref).normalize().invariantSeparatorsPath.trimStart('/')
                if (target.lowercase() !in paths && missing.size < 100) missing += ref.take(512)
            }
        }
        require(configs.isNotEmpty() && (textures.isNotEmpty() || buffers > 0))
        WwmiIndex(configs, textures, buffers, missing.toList())
    }

    fun texture(file: File, name: String): DdsTexture = ZipFile(file).use { zip ->
        zip.getInputStream(requireNotNull(zip.getEntry(name))).use { DdsTexture.read(it) }
    }

    private companion object {
        val section = Regex("""(?im)^[ \t]*\[(TextureOverride|ShaderOverride|Resource|CommandList|CustomShader)[^\r\n\]]*]""")
        val assetExtensions = setOf("dds", "buf", "ib", "vb")
    }
}
