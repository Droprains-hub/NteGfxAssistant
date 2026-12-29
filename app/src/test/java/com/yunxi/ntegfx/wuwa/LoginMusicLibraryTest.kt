package com.yunxi.ntegfx.wuwa

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LoginMusicLibraryTest {
    @get:Rule val folder = TemporaryFolder()
    private var conversions = 0
    private val root get() = folder.root.resolve("music")
    private fun library() = LoginMusicLibrary(root) { input, output ->
        conversions++
        val bytes = input.readBytes()
        output.writeBytes(if (bytes[0] == 0.toByte()) bytes else fixture(bytes[0]))
    }

    // One byte per packet is enough to exercise the structural validator.
    private fun fixture(value: Byte): ByteArray {
        val count = (LoginWem.SAMPLES + LoginWem.FRAME - 1) / LoginWem.FRAME
        val data = ByteBuffer.allocate(72 + count * 3 + (count and 1)).order(ByteOrder.LITTLE_ENDIAN)
        data.putInt(0x46464952).putInt(data.capacity() - 8).putInt(0x45564157).putInt(0x20746d66)
        data.putInt(36).putShort(0x3041).putShort(2).putInt(48000)
        data.putShort(38, LoginWem.FRAME.toShort())
        data.position(44)
        data.putInt(LoginWem.SAMPLES).putInt(count).putShort(0).putShort(1)
        data.putInt(0x6b656573).putInt(count * 2)
        repeat(count) { data.putShort(1) }
        data.putInt(0x61746164).putInt(count)
        repeat(count) { data.put(value) }
        return data.array()
    }

    private fun add(name: String, content: Byte) =
        library().add(name, byteArrayOf(content).inputStream())

    @Test fun appendsInOrderAndReusesAudioAfterRestart() {
        assertTrue(library().songs().isEmpty())
        val a = add("示例曲目 - 测试.mp3", 1)
        assertEquals(listOf(a), library().songs())
        val b = add("A.b.wav", 2)
        assertEquals(listOf("示例曲目 - 测试", "A.b"), library().songs().map { it.title })
        assertEquals(a, add("renamed.mp3", 1))
        assertEquals(2, conversions)
        assertEquals(listOf(a, b), library().songs())
        assertArrayEquals(fixture(1), a.checkedFile().readBytes())
        assertArrayEquals(fixture(2), b.checkedFile().readBytes())
    }

    @Test fun sameNameAndFailedImportsDoNotReplaceEarlierSongs() {
        val a = add("same.mp3", 1)
        val b = add("same.mp3", 2)
        assertNotEquals(a.audio, b.audio)
        assertThrows(IllegalStateException::class.java) { add("invalid.mp3", 0) }
        assertThrows(IllegalArgumentException::class.java) {
            library().add("empty.mp3", byteArrayOf().inputStream())
        }
        assertEquals(listOf(a, b), library().songs())
        assertEquals(2, root.listFiles()!!.size)
    }

    @Test fun reimportRepairsDamagedFileWithoutChangingOrder() {
        val a = add("one.mp3", 1)
        val b = add("two.mp3", 2)
        a.audio.writeText("broken")
        assertThrows(IllegalStateException::class.java) { a.checkedFile() }
        assertEquals(a, add("one.mp3", 1))
        assertEquals(listOf(a, b), library().songs())
        assertArrayEquals(fixture(1), a.checkedFile().readBytes())
    }

    @Test fun choicesStartWithFourOriginalsAndAppendInImportOrder() {
        val originals = listOf("Saving Light", "待梦醒启程", "远航星", "新泉之涌")
        fun choices() = LoginChoice.list(library().songs())
        assertEquals(originals, choices().map { it.title })
        add("示例曲目.mp3", 1)
        assertEquals(originals + "示例曲目", choices().map { it.title })
        add("A.wav", 2)
        val list = choices()
        assertEquals(originals + listOf("示例曲目", "A"), list.map { it.title })
        var options = WuwaOptions(loginMusicEnabled = true)
        for (index in listOf(4, 5, 4, 2, 5, 0)) {
            options = list[index].select(options)
            assertEquals(listOf(index), choices().indices.filter { list[it].matches(options) })
        }
    }

    @Test fun official4AddsTheThemeBeforeImportsAndKeepsOldCodes() {
        val song = add("fixture.wav", 1)
        val choices = LoginChoice.list(listOf(song), includeVersion4 = true)
        assertEquals(listOf("Saving Light", "待梦醒启程", "远航星", "新泉之涌", "4.0 登录曲", "fixture"),
            choices.map { it.title })
        assertEquals(LoginMusic.Track.CUSTOM, LoginMusic.Track.fromCode(5))
        assertEquals(LoginMusic.Track.VERSION_4, LoginMusic.Track.fromCode(6))
        assertEquals(850473673, choices[4].track.mediaId)
        val previous = choices.last().select(WuwaOptions(loginMusicEnabled = true))
        val theme = choices[4].select(previous)
        assertNull(theme.customId)
        assertEquals(previous, choices.last().select(theme))
        assertEquals(1, choices.count { it.matches(theme) })
        assertFalse(LoginChoice.list(listOf(song)).any { it.matches(theme) })
    }

    @Test fun switchingCustomTracksChangesDraftEvenWithSameGameFlag() {
        val a = add("one.mp3", 1)
        val b = add("two.mp3", 2)
        val applied = WuwaOptions(loginMusicEnabled = true, loginTrack = LoginMusic.Track.CUSTOM, customId = a.id)
        val draft = applied.copy(customId = b.id)
        assertEquals(applied.selectedMusic, draft.selectedMusic)
        assertNotEquals(applied, draft)
        assertNull(draft.copy(loginMusicEnabled = false).selectedMusic)
        assertEquals(listOf(a, b), library().songs())
    }
}
