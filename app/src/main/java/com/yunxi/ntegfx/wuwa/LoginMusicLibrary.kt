package com.yunxi.ntegfx.wuwa

import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.Locale

internal data class ImportedSong(val id: String, val title: String, val audio: File) {
    fun checkedFile(): File = audio.also { check(LoginWem.valid(it)) }
}

internal data class LoginChoice(val track: LoginMusic.Track, val song: ImportedSong? = null) {
    val title get() = song?.title ?: track.title

    fun matches(options: WuwaOptions) = track == options.loginTrack && song?.id == options.customId

    fun select(options: WuwaOptions) = options.copy(loginTrack = track, customId = song?.id)

    companion object {
        private val originals = LoginMusic.Track.values().filterNot { it == LoginMusic.Track.CUSTOM }
            .map { LoginChoice(it) }

        fun list(songs: List<ImportedSong>, includeVersion4: Boolean = false) =
            originals.filter { includeVersion4 || it.track != LoginMusic.Track.VERSION_4 } +
                songs.map { LoginChoice(LoginMusic.Track.CUSTOM, it) }
    }
}

/** A directory becomes visible only after both the title and converted audio are ready. */
internal class LoginMusicLibrary(
    private val root: File,
    private val convert: (File, File) -> Unit = LoginAudioEncoder::convert,
) {
    private companion object {
        val entryName = Regex("[0-9]{10}-[a-f0-9]{64}")
        const val MAX_INPUT = 256L * 1024 * 1024
        val lock = Any()
    }

    private fun directories() = root.listFiles().orEmpty()
        .filter { entryName.matches(it.name) && it.isDirectory }.sortedBy { it.name }

    private fun song(dir: File): ImportedSong? {
        val title = dir.resolve("title")
        val audio = dir.resolve("track.wem")
        if (!title.isFile || !audio.isFile || audio.length() !in 1L..LoginWem.MAX_BYTES.toLong()) return null
        val name = title.readText().trim().ifEmpty { return null }
        return ImportedSong(dir.name.substringAfter('-'), name, audio)
    }

    fun songs() = directories().mapNotNull { runCatching { song(it) }.getOrNull() }

    fun add(displayName: String, input: InputStream): ImportedSong = synchronized(lock) {
        check(root.isDirectory || root.mkdirs())
        // A previous process may have been stopped in the middle of a conversion.
        val pending = root.resolve(".pending")
        if (pending.exists()) check(pending.deleteRecursively())
        check(pending.mkdir())
        try {
            val source = pending.resolve("source")
            val hash = MessageDigest.getInstance("SHA-256")
            source.outputStream().buffered().use { out ->
                val buffer = ByteArray(65536)
                var size = 0L
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    size += count
                    require(size <= MAX_INPUT)
                    hash.update(buffer, 0, count)
                    out.write(buffer, 0, count)
                }
                require(size > 0)
            }
            val id = hash.digest().joinToString("") { "%02x".format(it) }
            val entries = directories()
            val existing = entries.firstOrNull { it.name.endsWith("-$id") }
            val previous = existing?.let(::song)
            if (previous != null && LoginWem.valid(previous.audio)) return@synchronized previous

            val output = pending.resolve("track.wem")
            convert(source, output)
            check(LoginWem.valid(output))
            check(source.delete())
            val title = displayName.substringBeforeLast('.').filterNot { it.isISOControl() }
                .trim().take(200).ifBlank { displayName.take(200).trim() }
            require(title.isNotBlank())
            pending.resolve("title").writeText(title)
            val next = (entries.lastOrNull()?.name?.substringBefore('-')?.toLong() ?: 0L) + 1
            val target = existing ?: root.resolve(String.format(Locale.ROOT, "%010d-%s", next, id))
            if (existing == null) {
                Files.move(pending.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
            } else {
                // Repair a missing or invalid cache without reordering the list.
                for (name in listOf("track.wem", "title")) {
                    Files.move(pending.resolve(name).toPath(), target.resolve(name).toPath(),
                        StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                }
            }
            ImportedSong(id, title, target.resolve("track.wem"))
        } finally {
            if (pending.exists()) pending.deleteRecursively()
        }
    }
}
