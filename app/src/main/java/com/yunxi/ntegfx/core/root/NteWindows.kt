package com.yunxi.ntegfx.core.root

/** Complete, instruction-aligned windows. Keep the overlap even on short pipe reads. */
internal class NteWindows(patterns: Collection<String>) {
    private val signatures = patterns.distinct().associateWith { hex ->
        hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    }
    private val width = signatures.values.first().size
    private val candidates = signatures.entries.groupBy { it.value.first() }
    private val hits = mutableMapOf<String, Int>()
    private var buffer = ByteArray(2 * width)
    private var carry = 0
    private var total = 0
    private var ambiguous = false

    init { require(width >= 4 && signatures.values.all { it.size == width }) }

    fun feed(bytes: ByteArray, count: Int): Boolean {
        if (ambiguous || count > Int.MAX_VALUE - total) return false
        val n = carry + count
        if (buffer.size < n) buffer = buffer.copyOf(count + width)
        bytes.copyInto(buffer, carry, 0, count)
        val base = total - carry
        var i = -base and 3
        while (i <= n - width) {
            val group = candidates[buffer[i]]
            if (group != null) for ((key, sig) in group) {
                if (buffer[i+1] != sig[1]) continue
                var j = 2
                while (j < width && sig[j] == buffer[i+j]) j++
                if (j == width && hits.put(key, base+i) != null) {
                    ambiguous = true
                    return false
                }
            }
            i += 4
        }
        total += count
        carry = minOf(n, width-1)
        buffer.copyInto(buffer, 0, n-carry, n)
        return true
    }

    fun finish(size: Long) = hits.toMap().takeIf { !ambiguous && total.toLong() == size }

    fun read(path: String, size: Long): Map<String, Int>? {
        if (size !in width.toLong()..Int.MAX_VALUE.toLong()) return null
        val src = Shell.quote(path)
        val ok = Shell.runBinary("test -f $src && test ! -L $src && cat $src", 180_000L, ::feed)
        return if (ok) finish(size) else null
    }
}
