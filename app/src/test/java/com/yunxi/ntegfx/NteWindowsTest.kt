package com.yunxi.ntegfx

import com.yunxi.ntegfx.core.root.AnfPatcher
import com.yunxi.ntegfx.core.root.LumenFpsPatch
import com.yunxi.ntegfx.core.root.NteWindows
import org.junit.Assert.*
import org.junit.Test

class NteWindowsTest {
    private fun String.bytes() = chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    @Test fun oneExactAlignedAnfSignatureAcrossShortReads() {
        for (sig in AnfPatcher.fingerprints) {
            val buf = ByteArray(12) + sig.bytes()
            val reader = NteWindows(AnfPatcher.fingerprints)
            buf.forEach { assertTrue(reader.feed(byteArrayOf(it), 1)) }
            assertEquals(mapOf(sig to 12), reader.finish(buf.size.toLong()))
            assertNull(reader.finish(3))
            assertFalse(reader.feed(buf, buf.size))
            assertNull(reader.finish(2L * buf.size))
        }
    }

    @Test fun pairedRelocationRequiresSpacingAndConsistentState() {
        for (b in LumenFpsPatch.builds) for (on in listOf(false, true)) {
            val delta = 64 - b.sites.first().offset
            val buf = ByteArray(10000)
            b.sites.forEach { it.bytes(on).bytes().copyInto(buf, it.offset + delta - 16) }
            val reader = NteWindows(LumenFpsPatch.fingerprints)
            buf.asList().chunked(17).forEach { assertTrue(reader.feed(it.toByteArray(),it.size)) }
            val hits = requireNotNull(reader.finish(buf.size.toLong()))
            val state = requireNotNull(LumenFpsPatch.relocated(hits))
            assertEquals(on,state.enabled)
            assertEquals(64,state.build.sites.first().offset)
            val first = b.sites.first()
            val mixed = hits.minus(first.bytes(on)).plus(first.bytes(!on) to 48)
            assertThrows(IllegalStateException::class.java) { LumenFpsPatch.relocated(mixed) }
            if (!on) assertNull(LumenFpsPatch.relocated(hits.plus(first.original to 52)))
        }
    }
}
